package io.github.xnicolas99.zeiterfassung

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.view.View
import android.widget.RemoteViews
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationCompat
import androidx.work.*
import kotlinx.coroutines.*
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

private const val QUICK = "quick_clock"
private const val NOTICES = "work_notices"
private const val POLL = "worklog-reminders"

internal val workLogChannels = mapOf(NOTICES to "Erinnerungen", QUICK to "Zeiterfassung", CHANNEL to "Ankunft und Abfahrt")

private fun Context.ensureChannel(id: String): NotificationChannel? {
    val nm = manager()
    if (nm.getNotificationChannel(id) == null) {
        nm.createNotificationChannel(NotificationChannel(id, workLogChannels.getValue(id),
            if (id == QUICK) NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_DEFAULT))
    }
    return nm.getNotificationChannel(id)
}

internal fun Context.openNotificationChannel(id: String) {
    runCatching {
        ensureChannel(id)
        startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName).putExtra(Settings.EXTRA_CHANNEL_ID, id))
    }.onFailure { tell("Bitte die Kanäle in den Android-Benachrichtigungseinstellungen prüfen.") }
}

internal fun channelAllowed(importance: Int?) = importance != null && importance != NotificationManager.IMPORTANCE_NONE

private fun Context.enabled(type: Nudge) = prefs(this).getBoolean(type.key, type.default)
private fun Context.locked() = prefs(this).getBoolean("lock", false)
private fun Context.manager() = getSystemService(NotificationManager::class.java)!!
private fun Context.canNotify() = (Build.VERSION.SDK_INT < 33 ||
    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
    manager().areNotificationsEnabled()

private fun Context.openPage(nudge: Nudge, at: Long? = null): PendingIntent {
    val intent = Intent(this, MainActivity::class.java).putExtra("page", nudge.page)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    if (at != null) intent.putExtra("at", at)
    return PendingIntent.getActivity(this, nudge.notificationId, intent,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

private fun Context.punch(kind: String, widget: Boolean): PendingIntent = PendingIntent.getBroadcast(
    this, if (widget) 1 else 2,
    Intent(this, ClockReceiver::class.java).setAction(kind).putExtra("widget", widget),
    PendingIntent.FLAG_IMMUTABLE
)

private fun Context.notification(channel: String, nudge: Nudge, message: String, at: Long? = null): NotificationCompat.Builder {
    val clock = channel == QUICK
    return NotificationCompat.Builder(this, channel)
        .setSmallIcon(R.drawable.ic_worklog_status)
        .setContentTitle("WorkLog")
        .setContentText(message)
        .setStyle(NotificationCompat.BigTextStyle().bigText(message))
        .setVisibility(NotificationCompat.VISIBILITY_SECRET)
        .setContentIntent(openPage(nudge, at))
        .setAutoCancel(!clock)
        .setOnlyAlertOnce(clock)
}

@SuppressLint("MissingPermission")
internal fun Context.remind(candidate: ReminderCandidate) {
    val type = candidate.type
    val tokenKey = "lastNotice:${type.name}"
    if (!enabled(type) || !canNotify() || prefs(this).getString(tokenKey, "") == candidate.token) return
    if (!channelAllowed(ensureChannel(NOTICES)?.importance)) return
    val message = if (locked()) "Öffne WorkLog für deine Erinnerung." else candidate.text
    manager().notify(type.notificationId, notification(NOTICES, type, message, candidate.at).build())
    prefs(this).edit().putString(tokenKey, candidate.token).apply()
}

private data class ButtonAction(val kind: String, val text: String)
private fun nextAction(state: String) = when (state) {
    "WORK" -> ButtonAction("PAUSE", "Pause")
    "BREAK" -> ButtonAction("RESUME", "Weiter")
    else -> ButtonAction("START", "Arbeit beginnen")
}

@SuppressLint("MissingPermission")
fun refreshClock(context: Context, rows: List<Entry>) = with(context) {
    reconcileFenceAlerts(context, rows)
    val locked = locked()
    val state = status(rows)
    val action = nextAction(state)
    val label = when {
        locked -> "WorkLog"
        state == "WORK" -> "WorkLog  ·  In Arbeit"
        state == "BREAK" -> "WorkLog  ·  Pause"
        else -> "WorkLog  ·  Frei"
    }
    val open = openPage(Nudge.CLOCK)
    val widgetManager = AppWidgetManager.getInstance(this)
    val component = ComponentName(this, WorkLogWidget::class.java)
    if (widgetManager.getAppWidgetIds(component).isNotEmpty()) {
        val widget = RemoteViews(packageName, R.layout.worklog_widget).apply {
            setTextViewText(R.id.widget_open, label)
            setOnClickPendingIntent(R.id.widget_open, open)
            setTextViewText(R.id.widget_action, if (locked) "App entsperren" else action.text)
            setOnClickPendingIntent(R.id.widget_action, if (locked) open else punch(action.kind, widget = true))
            setViewVisibility(R.id.widget_end, if (locked || state == "OFF") View.GONE else View.VISIBLE)
            setOnClickPendingIntent(R.id.widget_end, if (locked) open else punch("END", widget = true))
        }
        widgetManager.updateAppWidget(component, widget)
    }
    if (!locked && state != "OFF" && enabled(Nudge.CLOCK) && canNotify() &&
        channelAllowed(ensureChannel(QUICK)?.importance)) {
        val message = if (state == "WORK") "Arbeitszeit läuft" else "Pause läuft"
        manager().notify(Nudge.CLOCK.notificationId, notification(QUICK, Nudge.CLOCK, message)
            .addAction(0, action.text, punch(action.kind, widget = false))
            .addAction(0, "Feierabend", punch("END", widget = false))
            .setOngoing(true).setShowWhen(false).build())
    } else {
        manager().cancel(Nudge.CLOCK.notificationId)
    }
    if (state != "BREAK") manager().cancel(Nudge.BREAK.notificationId)
    if (state != "OFF") manager().cancel(Nudge.START.notificationId)
    if (state == "OFF") manager().cancel(Nudge.END.notificationId)
}

private fun BroadcastReceiver.async(context: Context, block: suspend () -> Unit) {
    val token = goAsync()
    CoroutineScope(Dispatchers.IO).launch {
        try {
            block()
        } catch (_: Exception) {
            diagnose(context, DiagnosticEvent.CLOCK_FAILED)
            context.tell("Bitte öffne WorkLog und prüfe den Eintrag.")
        } finally {
            token.finish()
        }
    }
}

class ClockReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val kind = intent.action ?: return
        val at = System.currentTimeMillis()
        if (kind !in listOf("START", "PAUSE", "RESUME", "END") || context.locked()) return
        async(context) {
            val db = ledger(context)
            val source = if (intent.getBooleanExtra("widget", false)) "Live · Widget" else "Live · Benachrichtigung"
            try {
                db.clock(kind, at = at, source = source)
            } catch (_: IllegalArgumentException) {
                diagnose(context, DiagnosticEvent.CLOCK_FAILED)
                context.tell("Buchung fehlgeschlagen. Bitte in WorkLog unter „Heute“ prüfen.")
            }
            refreshClock(context, db.rows())
        }
    }
}

class WorkLogWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        async(context) { refreshClock(context, ledger(context).rows()) }
    }
}

fun scheduleReminders(context: Context) {
    scheduleUpdates(context)
    val wm = WorkManager.getInstance(context)
    if (Nudge.entries.any { it != Nudge.UPDATE && it != Nudge.CLOCK && context.enabled(it) }) {
        wm.enqueueUniquePeriodicWork(POLL, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ReminderWorker>(15, TimeUnit.MINUTES).build())
    } else wm.cancelUniqueWork(POLL)
}

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        if (!ctx.canNotify()) return@withContext Result.success()
        val p = prefs(ctx)
        val rows = ledger(ctx).rows()
        val state = status(rows)
        val clock = rows.clocks().lastOrNull()
        val ms = ctx.clockReading(clock?.takeIf { state != "OFF" }).timer
        val now = ms.local()
        val today = now.toLocalDate()
        val d = day(rows, today, ms)
        val pause = clock?.takeIf { it.kind == "PAUSE" }?.at
        val yesterday = day(rows, today.minusDays(1), ms)
        val backupDue = rows.isNotEmpty() && ms - p.getLong("lastBackup", rows.first().recorded) >= 86400000
        val reminders = dueReminders(today, now.hour, p.getInt("noticeStart", 9), p.getInt("noticeEnd", 18),
            state, d.net, d.target, d.credit, d.start != null, pause?.takeIf { ms - it >= 3600000 },
            yesterday.start != null && yesterday.end == null,
            ctx.enabled(Nudge.WARNING) && warnings(rows, today, ms).isNotEmpty(), backupDue, d.type)
        reminders.forEach { ctx.remind(it.copy(at = it.at ?: ms)) }
        Result.success()
    }
}

@Composable
fun ReminderPage() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = prefs(ctx)
    Panel("Mitteilungen") {
        Text("Unter Diagnose kannst du die Android-Berechtigungen prüfen. Hintergrundmeldungen können sich im Energiesparmodus verzögern.")
        for (type in Nudge.entries) {
            var on by remember(type) { mutableStateOf(ctx.enabled(type)) }
            Toggle(type.title, on) { value ->
                on = value
                p.edit().putBoolean(type.key, on).apply()
                if (!on) ctx.manager().cancel(type.notificationId)
                scheduleReminders(ctx)
                if (type == Nudge.CLOCK) scope.launch { refreshClock(ctx, ledger(ctx).rows()) }
            }
        }
        Text("Hinweise zur Ankunft und zum Verlassen kannst du unter Standorte ändern.")
    }
    Panel("Übliche Arbeitszeiten") {
        var start by remember { mutableIntStateOf(p.getInt("noticeStart", 9)) }
        var end by remember { mutableIntStateOf(p.getInt("noticeEnd", 18)) }
        Text("An den Beginn erinnern ab $start Uhr")
        Slider(start.toFloat(), { start = it.roundToInt().coerceAtMost(end - 1) },
            valueRange = 0f..22f, steps = 21,
            onValueChangeFinished = { p.edit().putInt("noticeStart", start).apply() })
        Text("An Feierabend erinnern ab $end Uhr")
        Slider(end.toFloat(), { end = it.roundToInt().coerceAtLeast(start + 1) },
            valueRange = 1f..23f, steps = 21,
            onValueChangeFinished = { p.edit().putInt("noticeEnd", end).apply() })
        Text("Die Zeiten dienen nur der Erinnerung. Für Nachtschichten empfiehlt es sich, die beiden Hinweise auszuschalten.")
    }
}
