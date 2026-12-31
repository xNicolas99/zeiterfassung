package io.github.xnicolas99.zeiterfassung

import android.Manifest.permission.*
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.provider.Settings
import android.util.AtomicFile
import androidx.work.*
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofenceStatusCodes
import com.google.android.gms.location.GeofencingEvent
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

internal fun Context.canLocate(background: Boolean) =
    checkSelfPermission(ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
        (!background || Build.VERSION.SDK_INT < 29 ||
            checkSelfPermission(ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED)

internal fun Context.locationOn() = getSystemService(LocationManager::class.java)?.isLocationEnabled == true

// Inspect only at the point of use. The UI also reads permission state during recomposition.
private fun Context.locationBlocker(background: Boolean): DiagnosticEvent? = when {
    !canLocate(false) -> DiagnosticEvent.GEO_FINE_MISSING
    background && !canLocate(true) -> DiagnosticEvent.GEO_BACKGROUND_MISSING
    !locationOn() -> DiagnosticEvent.GEO_PROVIDER_OFF
    else -> null
}

// Never pass provider messages, request IDs, or unrecognized values into the diagnostic log.
private fun diagnoseFenceFailure(ctx: Context, phase: DiagnosticEvent, status: Int?) {
    diagnose(ctx, phase)
    val cause = when (status) {
        GeofenceStatusCodes.GEOFENCE_NOT_AVAILABLE -> DiagnosticEvent.GEO_UNAVAILABLE
        GeofenceStatusCodes.GEOFENCE_TOO_MANY_GEOFENCES -> DiagnosticEvent.GEO_TOO_MANY
        GeofenceStatusCodes.GEOFENCE_TOO_MANY_PENDING_INTENTS -> DiagnosticEvent.GEO_TOO_MANY_INTENTS
        GeofenceStatusCodes.GEOFENCE_INSUFFICIENT_LOCATION_PERMISSION -> DiagnosticEvent.GEO_PERMISSION_INSUFFICIENT
        GeofenceStatusCodes.GEOFENCE_REQUEST_TOO_FREQUENT -> DiagnosticEvent.GEO_TOO_FREQUENT
        else -> return
    }
    diagnose(ctx, cause)
}

private val geoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private val eventLock = Mutex()
private val registrationLock = Mutex()
internal const val CHANNEL = "workplace"
internal const val SNOOZED_FENCE = "snoozedFence"
private const val POSTED_FENCE = "postedFence"
private const val INTERRUPTED = "geoInterruptedAt"
private const val ACTIVE_FENCES = "activeFenceIds"
private const val FENCE_MARKERS = "activeFenceMarkers"
private const val TRACK = "private-track"
private const val NOTICE = 45021
private const val ACTION = "io.github.xnicolas99.zeiterfassung.GEOFENCE"

internal fun interruptDetection(ctx: Context) {
    prefs(ctx).edit().putLong(INTERRUPTED, System.currentTimeMillis()).apply()
    clearFenceAlerts(ctx)
}

private fun Location.fix() = PointFix(latitude, longitude, time, accuracy.takeIf { hasAccuracy() }?.toDouble())

@SuppressLint("MissingPermission")
internal suspend fun currentFix(context: Context, background: Boolean): PointFix? {
    val token = CancellationTokenSource()
    return try {
        context.locationBlocker(background)?.let {
            diagnose(context, it)
            return null
        }
        val request = CurrentLocationRequest.Builder()
            .setPriority(if (background) Priority.PRIORITY_BALANCED_POWER_ACCURACY else Priority.PRIORITY_HIGH_ACCURACY)
            .setMaxUpdateAgeMillis(30_000).setDurationMillis(30_000).build()
        val fix = LocationServices.getFusedLocationProviderClient(context)
            .getCurrentLocation(request, token.token).await()?.fix()
        when {
            fix == null -> {
                diagnose(context, DiagnosticEvent.GEO_FIX_EMPTY)
                null
            }
            !fix.valid() || System.currentTimeMillis() - fix.time !in 0L..60_000L -> {
                diagnose(context, DiagnosticEvent.GEO_FIX_INVALID)
                null
            }
            else -> {
                // A background attempt reports success only after persistence in TrackWorker.
                if (!background) diagnose(context, DiagnosticEvent.GEO_FIX_OK)
                fix
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        diagnose(context, DiagnosticEvent.GEO_FIX_FAILED)
        null
    } finally {
        token.cancel()
    }
}

internal const val LOCATION_SWITCH = "location-switch"
internal const val LOCATION_CHECK = "location-check"

/**
 * Google Play services drops all geofences while the device location is off. Android announces the switch
 * only to running apps and does not guarantee a change signal for the setting. The signal therefore gives
 * a quick renewal, and a regular check covers a missed one as long as location is off.
 */
@Suppress("DEPRECATION") // The replacement is the broadcast that only reaches running apps.
internal fun watchLocation(ctx: Context, active: Boolean, off: Boolean = false) {
    val wm = WorkManager.getInstance(ctx)
    if (active) {
        val changed = Constraints.Builder()
            .addContentUriTrigger(Settings.Secure.getUriFor(Settings.Secure.LOCATION_MODE), false)
            .setTriggerContentUpdateDelay(1, TimeUnit.SECONDS)
            .setTriggerContentMaxDelay(10, TimeUnit.SECONDS).build()
        wm.enqueueUniqueWork(LOCATION_SWITCH, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<LocationWatchWorker>().setConstraints(changed).build())
    } else wm.cancelUniqueWork(LOCATION_SWITCH)
    if (active && off) {
        wm.enqueueUniquePeriodicWork(LOCATION_CHECK, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<LocationWatchWorker>(15, TimeUnit.MINUTES)
                .setInitialDelay(15, TimeUnit.MINUTES).addTag(LOCATION_CHECK).build())
    } else wm.cancelUniqueWork(LOCATION_CHECK)
}

/** Only renews the registration. Presence at a workplace still needs its own signal and confirmation. */
class LocationWatchWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (LOCATION_CHECK !in tags || applicationContext.locationOn()) registerPlaces(applicationContext)
        return Result.success()
    }
}

/** Enqueue durable work, including after device boot when a receiver may exit immediately. */
fun registerPlaces(context: Context) {
    val wm = WorkManager.getInstance(context)
    val settings = prefs(context)
    wm.enqueueUniqueWork("place-registration", ExistingWorkPolicy.REPLACE,
        OneTimeWorkRequestBuilder<RegisterPlacesWorker>().build())
    if (settings.getBoolean("privateTrack", false)) {
        val minutes = settings.getInt("trackMinutes", 60).coerceIn(15, 1440)
        wm.enqueueUniquePeriodicWork(TRACK, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<TrackWorker>(minutes.toLong(), TimeUnit.MINUTES).build())
    } else {
        wm.cancelUniqueWork(TRACK)
        val app = context.applicationContext
        geoScope.launch {
            runCatching { PrivateTrace.samples(app) }.onFailure { diagnose(app, DiagnosticEvent.GEO_TRACE_FAILED) }
        }
    }
}

internal fun FencePlan.requests(): List<GeofencingRequest> = buildList {
    fun include(places: List<Workplace>, trigger: Int) {
        if (places.isEmpty()) return
        add(GeofencingRequest.Builder()
            .setInitialTrigger(trigger)
            .addGeofences(places.map {
                Geofence.Builder().setRequestId(it.id)
                    .setCircularRegion(it.lat, it.lon, it.radius.toFloat())
                    .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_DWELL or Geofence.GEOFENCE_TRANSITION_EXIT)
                    .setLoiteringDelay(120_000).setExpirationDuration(Geofence.NEVER_EXPIRE).build()
            }).build())
    }
    include(renewed, 0)
    include(initial, GeofencingRequest.INITIAL_TRIGGER_DWELL)
}

class RegisterPlacesWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    @SuppressLint("MissingPermission", "MutableImplicitPendingIntent")
    override suspend fun doWork(): Result = registrationLock.withLock {
        val ctx = applicationContext
        val settings = prefs(ctx)
        fun report(message: String) {
            settings.edit().putString("geoHealth", message).putLong("geoCheck", System.currentTimeMillis()).apply()
        }
        try {
            val enabled = settings.getBoolean("geofencing", false)
            val previous = settings.getStringSet(ACTIVE_FENCES, emptySet()).orEmpty()
            val plan = planFences(if (enabled) ledger(ctx).rows() else emptyList(), previous,
                settings.getStringSet(FENCE_MARKERS, null),
                Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, -1),
                settings.getLong(INTERRUPTED, 0L), now = System.currentTimeMillis())
            // Watch before checking the switch below. A change in between then starts another renewal.
            watchLocation(ctx, plan.ids.isNotEmpty())
            if (enabled && plan.ids.isEmpty()) diagnose(ctx, DiagnosticEvent.GEO_NO_PLACES)
            if (previous.isEmpty() && plan.ids.isEmpty()) {
                report(if (enabled) "Keine aktiven Arbeitsorte" else "Ausgeschaltet")
                return@withLock Result.success()
            }
            val client = LocationServices.getGeofencingClient(ctx)
            val stale = previous - plan.ids
            if (stale.isNotEmpty()) client.removeGeofences(stale.toList()).await()
            if (plan.ids.isEmpty()) {
                settings.edit().remove(ACTIVE_FENCES).remove(FENCE_MARKERS).apply()
                report(if (enabled) "Keine aktiven Arbeitsorte" else "Ausgeschaltet")
                return@withLock Result.success()
            }
            ctx.locationBlocker(true)?.let { blocker ->
                interruptDetection(ctx)
                diagnose(ctx, blocker)
                val off = blocker == DiagnosticEvent.GEO_PROVIDER_OFF
                if (off) watchLocation(ctx, true, off = true)
                report(if (off) "Gerätestandort deaktiviert. Die Registrierung folgt nach dem Einschalten"
                    else "Genauer Standort im Hintergrund fehlt")
                return@withLock Result.success()
            }
            // Google Play services adds the transition extras. The explicit receiver is not exported.
            val pending = PendingIntent.getBroadcast(ctx, 71, Intent(ctx, FenceReceiver::class.java).setAction(ACTION),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            for (request in plan.requests()) client.addGeofences(request, pending).await()
            settings.edit().putStringSet(ACTIVE_FENCES, plan.ids).putStringSet(FENCE_MARKERS, plan.markers).apply()
            report("${plan.ids.size} Arbeitsorte bei Google Play-Diensten registriert")
            diagnose(ctx, DiagnosticEvent.GEO_REGISTERED)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            interruptDetection(ctx)
            diagnoseFenceFailure(ctx, DiagnosticEvent.GEO_REGISTRATION_FAILED, (e as? ApiException)?.statusCode)
            report("Registrierung fehlgeschlagen. Berechtigungen und Google Play-Dienste prüfen.")
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}

private fun BroadcastReceiver.receiveAsync(ctx: Context, block: suspend () -> Unit) {
    val pending = goAsync()
    geoScope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            diagnose(ctx, DiagnosticEvent.GEO_EVENT_FAILED)
            prefs(ctx).edit().putString("geoHealth", "Standortaktion fehlgeschlagen. Zeitachse prüfen.").apply()
        } finally {
            pending.finish()
        }
    }
}

class FenceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val received = System.currentTimeMillis()
        if (intent.action != ACTION || !prefs(context).getBoolean("geofencing", false)) return
        val report = GeofencingEvent.fromIntent(intent) ?: return diagnose(context, DiagnosticEvent.GEO_EVENT_IGNORED)
        if (report.hasError()) {
            interruptDetection(context)
            diagnoseFenceFailure(context, DiagnosticEvent.GEO_EVENT_FAILED, report.errorCode)
            prefs(context).edit().putString("geoHealth", "Standortdienst unterbrochen (${report.errorCode})")
                .putLong("geoCheck", received).apply()
            registerPlaces(context)
            return
        }
        val transition = when (report.geofenceTransition) {
            Geofence.GEOFENCE_TRANSITION_DWELL -> "ENTER"
            Geofence.GEOFENCE_TRANSITION_EXIT -> "EXIT"
            else -> return diagnose(context, DiagnosticEvent.GEO_EVENT_IGNORED)
        }
        val fix = report.triggeringLocation?.fix()
        val at = fix?.time?.takeIf { it in 1..received } ?: received
        val targets = report.triggeringGeofences.orEmpty().map { it.requestId }
        receiveAsync(context) {
            eventLock.withLock {
                val log = ledger(context)
                val rows = log.rows()
                val active = rows.active()
                val allPlaces = workplaces(rows)
                val places = allPlaces.filter { it.enabled && it.id in targets }
                val shift = if (status(rows) == "OFF") null else rows.clocks().lastOrNull { it.kind == "START" }
                val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
                val recorded = mutableSetOf<String>()
                if (places.isEmpty()) diagnose(context, DiagnosticEvent.GEO_EVENT_IGNORED)
                for (p in places) {
                    if (!prefs(context).getBoolean("geofencing", false)) break
                    if (!context.canLocate(true)) {
                        interruptDetection(context)
                        diagnose(context, if (context.canLocate(false)) DiagnosticEvent.GEO_BACKGROUND_MISSING
                            else DiagnosticEvent.GEO_FINE_MISSING)
                        break
                    }
                    val last = active.lastOrNull { it.kind == "GEO" && it.source == "Geofence" && it.str("placeId") == p.id }
                    val recent = last?.at ?: 0L
                    val interrupted = last != null && (last.boot != boot ||
                        recent < prefs(context).getLong(INTERRUPTED, 0L) ||
                        active.any { it.kind == "PLACE" && it.id == p.id && it.seq > last.seq })
                    if (!acceptFence(last?.str("event"), recent, transition, at, interrupted)) {
                        diagnose(context, if (at < recent) DiagnosticEvent.GEO_EVENT_LATE else DiagnosticEvent.GEO_EVENT_IGNORED)
                        if (at < recent) {
                            prefs(context).edit().putString("geoHealth", "Verspätete Messung verworfen. Zeitachse prüfen.")
                                .putLong("geoCheck", received).apply()
                        }
                        continue
                    }
                    val gap = fenceGap(last, transition, at, interrupted)
                    val uncertain = gap || uncertainFence(p, fix, received, recent) ||
                        (transition == "EXIT" && (last?.flag("uncertain") == true || !matchesShift(shift, p, allPlaces))) ||
                        (fix != null && if (transition == "ENTER") p.distance(fix) > p.radius else p.distance(fix) < p.radius)
                    val data = JSONObject().put("placeId", p.id).put("place", p.name).put("company", p.company)
                        .put("event", transition).put("received", received).put("estimated", true)
                        .put("uncertain", uncertain).put("gapBefore", gap)
                    if (fix != null && fix.valid()) {
                        data.put("lat", fix.lat).put("lon", fix.lon).put("measured", fix.time)
                        fix.accuracy?.takeIf { it.isFinite() }?.let { data.put("accuracy", it) }
                    }
                    val geo = log.put("GEO", at, data, source = "Geofence")
                    recorded.add(geo.id)
                    diagnose(context, if (uncertain) DiagnosticEvent.GEO_EVENT_UNCERTAIN else DiagnosticEvent.GEO_EVENT_OK)
                }
                if (recorded.isNotEmpty()) {
                    val updated = log.rows()
                    reconcileFenceAlerts(context, updated)
                    val proposal = pendingFence(context, updated)
                    if (proposal != null && proposal.id in recorded && !proposal.flag("uncertain")) {
                        askToClock(context, proposal, updated)
                    } else diagnose(context, DiagnosticEvent.GEO_NOTICE_SKIPPED)
                }
            }
        }
    }
}

private fun Entry.starting() = str("event") == "ENTER"

internal fun clearFenceAlerts(ctx: Context) {
    prefs(ctx).edit().remove(POSTED_FENCE).remove(SNOOZED_FENCE).apply()
    ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTICE)
    WorkManager.getInstance(ctx).cancelUniqueWork("fence-snooze")
}

internal fun currentFence(ctx: Context, rows: List<Entry>): FenceDecision {
    val settings = prefs(ctx)
    if (!settings.getBoolean("geofencing", false)) return FenceDecision()
    return fenceDecision(rows, System.currentTimeMillis(), settings.getString("skipFence", "").orEmpty(),
        settings.getLong(INTERRUPTED, 0L))
}

internal fun pendingFence(ctx: Context, rows: List<Entry>) = currentFence(ctx, rows).proposal

internal fun reconcileFenceAlerts(ctx: Context, rows: List<Entry>) {
    val settings = prefs(ctx)
    val id = settings.getString(POSTED_FENCE, null) ?: settings.getString(SNOOZED_FENCE, null) ?: return
    // A previous emission from Room may still be in flight while an alert is being posted.
    if (rows.any { it.id == id } && pendingFence(ctx, rows)?.id != id) clearFenceAlerts(ctx)
}

private fun askToClock(ctx: Context, geo: Entry, rows: List<Entry>) {
    val start = geo.starting()
    val settings = prefs(ctx)
    if (!settings.getBoolean(if (start) "locEnter" else "locExit", true) ||
        pendingFence(ctx, rows)?.id != geo.id) {
        return diagnose(ctx, DiagnosticEvent.GEO_NOTICE_SKIPPED)
    }
    val manager = ctx.getSystemService(NotificationManager::class.java)
    if ((Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) ||
        manager == null || !manager.areNotificationsEnabled()) {
        return diagnose(ctx, DiagnosticEvent.GEO_NOTIFY_BLOCKED)
    }
    manager.createNotificationChannel(NotificationChannel(CHANNEL, "Ankunft und Abfahrt", NotificationManager.IMPORTANCE_DEFAULT))
    if (!channelAllowed(manager.getNotificationChannel(CHANNEL)?.importance)) {
        return diagnose(ctx, DiagnosticEvent.GEO_NOTIFY_BLOCKED)
    }
    val open = PendingIntent.getActivity(ctx, 451,
        Intent(ctx, MainActivity::class.java).putExtra("page", "Standorte").putExtra("at", geo.at)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    fun act(action: String) = PendingIntent.getBroadcast(ctx, geo.seq.toInt(),
        Intent(ctx, FenceActionReceiver::class.java).setAction(action).putExtra("id", geo.id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val hhmm = stamp(geo.at).substringAfter(' ').take(5)
    val message = if (start)
        "Du bist gegen $hhmm Uhr an deinem Arbeitsort angekommen. Möchtest du deine Arbeitszeit starten?"
    else "Du hast deinen Arbeitsort verlassen. Möchtest du deine Arbeitszeit beenden?"
    val locked = settings.getBoolean("lock", false)
    val text = when {
        locked -> "WorkLog zum Prüfen öffnen"
        geo.flag("uncertain") -> "Unsichere Messung. Bitte Ort und Uhrzeit in WorkLog prüfen."
        else -> message
    }
    val builder = Notification.Builder(ctx, CHANNEL)
        .setContentTitle(if (locked) "WorkLog" else geo.str("place"))
        .setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
        .setVisibility(Notification.VISIBILITY_SECRET)
        .setSmallIcon(android.R.drawable.ic_menu_mylocation).setContentIntent(open)
        .setDeleteIntent(act("ignore")).setAutoCancel(true)
        .setTimeoutAfter((geo.at + FENCE_TTL - System.currentTimeMillis()).coerceAtLeast(1L))
    if (allowFenceActions(geo, locked)) {
        builder.addAction(Notification.Action.Builder(null, "$hhmm bestätigen", act("detected")).build())
        builder.addAction(Notification.Action.Builder(null, if (start) "Jetzt starten" else "Jetzt beenden", act("now")).build())
    }
    if (!locked) builder.addAction(Notification.Action.Builder(null, "Weitere Optionen", open).build())
    manager.notify(NOTICE, builder.build())
    settings.edit().putString(POSTED_FENCE, geo.id).apply()
    diagnose(ctx, DiagnosticEvent.GEO_NOTICE_POSTED)
}

internal fun dismissFence(ctx: Context, id: String, later: Boolean = false) {
    val settings = prefs(ctx)
    val posted = settings.getString(POSTED_FENCE, null)
    if (posted != null && posted != id) return
    settings.edit().remove(POSTED_FENCE).remove(SNOOZED_FENCE).apply()
    ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTICE)
    val wm = WorkManager.getInstance(ctx)
    if (later) {
        settings.edit().putString(SNOOZED_FENCE, id).apply()
        wm.enqueueUniqueWork("fence-snooze", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<FenceReminderWorker>().setInitialDelay(15, TimeUnit.MINUTES)
                .setInputData(workDataOf("id" to id)).build())
        ctx.tell("Erinnerung frühestens in 15 Minuten")
    } else {
        prefs(ctx).edit().putString("skipFence", id).apply()
        wm.cancelUniqueWork("fence-snooze")
    }
}

class FenceReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val settings = prefs(applicationContext)
        val id = inputData.getString("id") ?: return Result.success()
        if (settings.getString(SNOOZED_FENCE, null) != id) return Result.success()
        val rows = ledger(applicationContext).rows()
        settings.edit().remove(SNOOZED_FENCE).apply()
        pendingFence(applicationContext, rows)?.takeIf { it.id == id }?.let {
            askToClock(applicationContext, it, rows)
        }
        return Result.success()
    }
}

internal suspend fun confirmFence(ctx: Context, geo: Entry, at: Long) {
    val log = ledger(ctx)
    val decision = currentFence(ctx, log.rows())
    require(decision.proposal?.id == geo.id) { decision.reason ?: "Hinweis ist nicht mehr aktuell." }
    require(at <= System.currentTimeMillis()) { "Zeitpunkt liegt in der Zukunft." }
    log.clock(if (geo.starting()) "START" else "END", at, "Standort bestätigt",
        geo.str("place"), geo.str("company"), placeId = geo.str("placeId"))
    dismissFence(ctx, geo.id)
}

class FenceActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        if (intent.action == "ignore") return dismissFence(context, id)
        if (prefs(context).getBoolean("lock", false)) return
        receiveAsync(context) {
            val rows = ledger(context).rows()
            val decision = currentFence(context, rows)
            val geo = decision.proposal
            if (geo == null || geo.id != id || !allowFenceActions(geo, prefs(context).getBoolean("lock", false))) {
                reconcileFenceAlerts(context, rows)
                context.tell(decision.reason ?: "Hinweis bitte unter Standorte prüfen.")
                return@receiveAsync
            }
            try {
                when (intent.action) {
                    "detected" -> confirmFence(context, geo, geo.at)
                    "now" -> confirmFence(context, geo, System.currentTimeMillis())
                }
            } catch (_: IllegalArgumentException) {
                context.tell("Zeitkonflikt. Bitte in WorkLog unter „Heute“ prüfen.")
            }
        }
    }
}

/** Private opt-in trace, expiring independently of the append-only work log. */
internal object PrivateTrace {
    @Synchronized
    fun samples(ctx: Context, append: PointFix? = null, clear: Boolean = false): List<PointFix> {
        val file = AtomicFile(File(ctx.noBackupFilesDir, "local-trace"))
        if (clear || !prefs(ctx).getBoolean("privateTrack", false)) {
            file.delete()
            return emptyList()
        }
        val days = prefs(ctx).getInt("trackDays", 7).coerceIn(1, 90)
        val now = System.currentTimeMillis()
        // A rapid off/on sequence must not bring a previous private trace back.
        val from = maxOf(now - days * 86_400_000L, prefs(ctx).getLong("trackStarted", 0L))
        val old = try {
            file.openRead().bufferedReader().useLines { lines ->
                lines.map {
                    val fields = it.split(',')
                    PointFix(fields[0].toDouble(), fields[1].toDouble(), fields[2].toLong(), fields[3].toDoubleOrNull())
                }.toList()
            }
        } catch (_: java.io.FileNotFoundException) {
            emptyList()
        }
        val fresh = (old + listOfNotNull(append)).filter { it.time in from..now }.distinctBy { it.time }.takeLast(8640)
        if (fresh.size != old.size || append != null) {
            val stream = file.startWrite()
            try {
                val writer = stream.bufferedWriter()
                fresh.forEach { writer.write("${it.lat},${it.lon},${it.time},${it.accuracy}\n") }
                writer.flush()
                file.finishWrite(stream)
            } catch (e: Exception) {
                file.failWrite(stream)
                throw e
            }
        }
        return fresh
    }
}

class TrackWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        if (!prefs(ctx).getBoolean("privateTrack", false)) {
            PrivateTrace.samples(ctx)
            return@withContext Result.success()
        }
        val point = currentFix(ctx, true)
        val snapshot = runCatching { PrivateTrace.samples(ctx, point) }
        val recorded = point != null && snapshot.getOrNull()?.contains(point) == true
        when {
            snapshot.isFailure -> diagnose(ctx, DiagnosticEvent.GEO_TRACE_FAILED)
            recorded -> diagnose(ctx, DiagnosticEvent.GEO_TRACE_OK)
            point != null -> diagnose(ctx, DiagnosticEvent.GEO_TRACE_SKIPPED)
            // currentFix already recorded the reason if no sample was available.
        }
        if (prefs(ctx).getBoolean("privateTrack", false)) {
            prefs(ctx).edit().putBoolean("trackGap", !recorded).putLong("trackAttempt", System.currentTimeMillis()).apply()
        }
        Result.success()
    }
}
