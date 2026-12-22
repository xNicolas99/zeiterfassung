package io.github.xnicolas99.zeiterfassung

import android.Manifest.permission.*
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.location.Geocoder
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.*
import org.json.JSONObject
import java.time.*
import java.util.UUID
import kotlin.math.*

@Composable
fun LocationPage(rows: List<Entry>) {
    val context = LocalContext.current
    val settings = prefs(context)
    val places = remember(rows) { workplaces(rows) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(settings) {
        val change = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
        settings.registerOnSharedPreferenceChangeListener(change)
        onDispose { settings.unregisterOnSharedPreferenceChangeListener(change) }
    }
    LifecycleResumeEffect(Unit) {
        revision++
        registerPlaces(context)
        onPauseOrDispose { }
    }
    val decision = remember(rows, revision) { currentFence(context, rows) }
    val proposal = decision.proposal
    if (proposal != null) {
        LaunchedEffect(proposal.id) {
            delay((proposal.at + FENCE_TTL - System.currentTimeMillis()).coerceAtLeast(1L))
            revision++
        }
        if (settings.getString(SNOOZED_FENCE, null) != proposal.id) {
            key(proposal.id) { ConfirmLocation(proposal) }
        } else Hint("Standorthinweis verschoben. Die Erinnerung erscheint frühestens nach 15 Minuten.")
    } else decision.reason?.let { Hint(it) }
    if (editing != null) {
        PlaceEditor(places.find { it.id == editing }, places) { editing = null }
    } else {
        Panel("Meine Arbeitsorte") {
            if (places.isEmpty()) Text("Lege einen Ort an, um Besuche zu erkennen oder historische Standorte zuzuordnen.")
            places.forEach { place ->
                ListItem(
                    headlineContent = { Text(place.name) },
                    supportingContent = {
                        Text(listOf(place.company, place.type, "${place.radius} m", if (!place.enabled) "Inaktiv" else "")
                            .filter { it.isNotBlank() }.joinToString(" · "))
                    },
                    trailingContent = { TextButton(onClick = { editing = place.id }) { Text("Ändern") } }
                )
            }
            Action("Arbeitsort hinzufügen") { editing = "" }
            if (places.isNotEmpty()) GeoMap(places.map { Pin(it.lat, it.lon, it.name) })
        }
    }
    key(revision) { LocationSettings() }
    ImportPage(places, rows)
    PrivateTracking(revision)
}

@Composable
private fun ConfirmLocation(geo: Entry) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val start = geo.str("event") == "ENTER"
    var edit by rememberSaveable { mutableStateOf(false) }
    var time by rememberSaveable { mutableStateOf(stamp(geo.at).substringAfter(' ')) }
    val zoned = Instant.ofEpochMilli(geo.at).atZone(ZoneId.systemDefault())
    var epochDay by rememberSaveable { mutableLongStateOf(zoned.toLocalDate().toEpochDay()) }
    val date = LocalDate.ofEpochDay(epochDay)
    fun confirm(at: Long) {
        scope.launch {
            runCatching { confirmFence(ctx, geo, at) }
                .onFailure { ctx.tell(it.message ?: "Bitte Zeitachse prüfen.") }
        }
    }
    Panel(geo.str("place")) {
        Text(if (start) "Arbeitsbeginn bestätigen?" else "Arbeitsende bestätigen?")
        Text("Geschätzte Zeit · ${stamp(geo.at)}")
        if (JSONObject(geo.payload).optBoolean("uncertain")) Text("Unsichere Messung. Bitte Uhrzeit prüfen.")
        Action("Erkannte Uhrzeit bestätigen") { confirm(geo.at) }
        Action(if (start) "Jetzt starten" else "Jetzt beenden") { confirm(System.currentTimeMillis()) }
        Action("Andere Uhrzeit eintragen") { edit = !edit }
        if (edit) {
            DateField("Datum", date) { epochDay = it.toEpochDay() }
            Field("Uhrzeit (HH:mm oder HH:mm:ss)", time) { time = it }
            Button(onClick = {
                val at = runCatching {
                    val local = LocalDateTime.of(date, LocalTime.parse(time.trim()))
                    val offset = zoned.zone.rules.getValidOffsets(local).single()
                    local.toInstant(offset).toEpochMilli()
                }.getOrNull()
                if (at == null) ctx.tell("Ungültige oder mehrdeutige Ortszeit.") else confirm(at)
            }) { Text("Zeit bestätigen") }
        }
        TextButton(onClick = { dismissFence(ctx, geo.id, true) }) { Text("Später erinnern") }
        TextButton(onClick = { dismissFence(ctx, geo.id) }) { Text("Ignorieren") }
    }
}

@Composable
@Suppress("DEPRECATION")
internal fun PlaceEditor(place: Workplace?, places: List<Workplace>, close: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf(place?.name.orEmpty()) }
    var company by rememberSaveable { mutableStateOf(place?.company.orEmpty()) }
    var type by rememberSaveable { mutableStateOf(place?.type.orEmpty()) }
    var lat by rememberSaveable { mutableStateOf(place?.lat?.toString().orEmpty()) }
    var lon by rememberSaveable { mutableStateOf(place?.lon?.toString().orEmpty()) }
    var radius by rememberSaveable { mutableStateOf((place?.radius ?: 125).toString()) }
    var enabled by rememberSaveable { mutableStateOf(place?.enabled ?: true) }
    var address by rememberSaveable { mutableStateOf("") }
    var info by remember { mutableStateOf("") }
    var locationInfo by rememberSaveable { mutableStateOf("") }
    var deleting by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    fun setPoint(latitude: Double, longitude: Double) {
        lat = latitude.toString()
        lon = longitude.toString()
    }
    fun save(remove: Boolean) {
        if (busy) return
        val latitude = lat.decimal()
        val longitude = lon.decimal()
        val meters = radius.toIntOrNull()
        if (!remove && (latitude == null || latitude !in -90.0..90.0 || longitude == null ||
                longitude !in -180.0..180.0 || meters == null || meters !in 10..50000 || name.isBlank())) {
            info = "Bitte Name, gültige Koordinaten und Radius zwischen 10 und 50.000 m angeben."
            return
        }
        if (!remove && enabled && places.count { it.enabled && it.id != place?.id } >= 100) {
            info = "Google Play-Dienste unterstützen maximal 100 aktive Bereiche. Deaktiviere die Erkennung für diesen Ort."
            return
        }
        busy = true
        scope.launch {
            runCatching {
                val payload = if (remove) JSONObject() else JSONObject()
                    .put("name", name.trim()).put("company", company.trim()).put("type", type.trim())
                    .put("lat", latitude).put("lon", longitude).put("radius", meters).put("enabled", enabled)
                ledger(ctx).put("PLACE", data = payload, id = place?.id ?: UUID.randomUUID().toString(),
                    source = if (place != null) "Korrektur" else "Manuell", deleted = remove)
                registerPlaces(ctx)
            }.onSuccess { close() }.onFailure { info = "Arbeitsort konnte nicht gespeichert werden." }
            busy = false
        }
    }
    fun locate() {
        busy = true
        locationInfo = "Standort wird ermittelt …"
        scope.launch {
            val p = currentFix(ctx, false)
            if (p != null) {
                setPoint(p.lat, p.lon)
                locationInfo = p.accuracy?.let { "Genauigkeit ± ${it.roundToInt()} m" } ?: "Genauigkeit unbekannt"
            } else locationInfo = "Kein aktueller Standort. Prüfe Standortdienst, Berechtigung und Google Play-Dienste."
            busy = false
        }
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (ctx.canLocate(false)) locate() else {
            diagnose(ctx, DiagnosticEvent.GEO_FINE_MISSING)
            locationInfo = "Für diese Funktion ist der genaue Standort erforderlich."
        }
    }
    Panel(if (place == null) "Neuer Arbeitsort" else "Arbeitsort bearbeiten") {
        Field("Bezeichnung", name) { name = it }
        Field("Unternehmen (optional)", company) { company = it }
        Field("Art, z. B. Homeoffice oder Niederlassung", type) { type = it }
        Field("Radius in Metern", radius) { radius = it }
        Toggle("Diesen Ort bei der Erkennung verwenden", enabled) { enabled = it }
        Action("Aktuellen Standort verwenden") {
            if (!busy) {
                if (ctx.canLocate(false)) locate()
                else request.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION))
            }
        }
        if (locationInfo.isNotBlank()) {
            Text(locationInfo, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (!ctx.canLocate(false)) {
                Action("Standortberechtigung prüfen") {
                    ctx.openGeoSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
                }
            } else if (!ctx.locationOn()) Action("Gerätestandort aktivieren") {
                ctx.openGeoSettings(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
        }
        Field("Adresse suchen", address) { address = it }
        Text("Bei der Suche geht die Adresse an den Geocoding-Dienst des Geräts.", style = MaterialTheme.typography.bodySmall)
        Action("Adresse nachschlagen") {
            if (address.isNotBlank() && !busy) {
                busy = true
                info = "Suche läuft …"
                scope.launch {
                    val found = withContext(Dispatchers.IO) {
                        runCatching { Geocoder(ctx).getFromLocationName(address.trim(), 1)?.firstOrNull() }.getOrNull()
                    }
                    if (found != null && found.hasLatitude() && found.hasLongitude()) {
                        setPoint(found.latitude, found.longitude)
                        info = found.getAddressLine(0) ?: "Treffer bitte prüfen."
                    } else {
                        diagnose(ctx, DiagnosticEvent.GEO_ADDRESS_FAILED)
                        info = "Kein Treffer oder Geocoder nicht verfügbar."
                    }
                    busy = false
                }
            }
        }
        Field("Breitengrad", lat) { lat = it }
        Field("Längengrad", lon) { lon = it }
        val a = lat.decimal()
        val b = lon.decimal()
        val pins = if (a != null && a in -90.0..90.0 && b != null && b in -180.0..180.0)
            listOf(Pin(a, b, name)) else emptyList()
        GeoMap(pins, ::setPoint)
        if (info.isNotBlank()) Text(info)
        Button(onClick = { save(false) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Ort speichern") }
        TextButton(onClick = close) { Text("Abbrechen") }
        if (place != null) TextButton(onClick = { deleting = true }) { Text("Arbeitsort entfernen") }
        if (deleting) AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Arbeitsort entfernen?") },
            text = { Text("Die Erkennung für diesen Ort endet. Bisherige Daten bleiben im Änderungsprotokoll.") },
            confirmButton = { TextButton(onClick = { save(true) }) { Text("Entfernen") } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Abbrechen") } }
        )
    }
}

private fun String.decimal() = trim().replace(',', '.').toDoubleOrNull()

@Composable
private fun LocationSettings() {
    val ctx = LocalContext.current
    val settings = prefs(ctx)
    val ready = ctx.canLocate(true)
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        when {
            grants[ACCESS_FINE_LOCATION] == false -> diagnose(ctx, DiagnosticEvent.GEO_FINE_MISSING)
            Build.VERSION.SDK_INT >= 29 && grants[ACCESS_BACKGROUND_LOCATION] == false ->
                diagnose(ctx, DiagnosticEvent.GEO_BACKGROUND_MISSING)
            Build.VERSION.SDK_INT >= 33 && grants[POST_NOTIFICATIONS] == false ->
                diagnose(ctx, DiagnosticEvent.GEO_NOTIFY_BLOCKED)
        }
        registerPlaces(ctx)
    }
    fun change(key: String, value: Boolean) {
        settings.edit().putBoolean(key, value).apply()
        if (!value && key == "geofencing") interruptDetection(ctx)
        else if (!value) clearFenceAlerts(ctx)
        if (key == "geofencing") registerPlaces(ctx)
    }
    Panel("Standorterkennung") {
        Text("WorkLog nutzt auf Wunsch deinen genauen Standort im Hintergrund, auch bei geschlossener App. Google Play-Dienste melden Besuche. Nur du kannst Arbeit bestätigen.")
        Toggle("Arbeitsorte automatisch erkennen", settings.getBoolean("geofencing", false)) { change("geofencing", it) }
        Toggle("Erinnerung bei Ankunft", settings.getBoolean("locEnter", true)) { change("locEnter", it) }
        Toggle("Erinnerung beim Verlassen", settings.getBoolean("locExit", true)) { change("locExit", it) }
        when {
            !ctx.canLocate(false) -> Action("Genauen Standort freigeben") {
                request.launch(arrayOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION))
            }
            !ready && Build.VERSION.SDK_INT == 29 -> Action("Standort im Hintergrund erlauben") {
                request.launch(arrayOf(ACCESS_BACKGROUND_LOCATION))
            }
            !ready -> {
                Text("Unter Berechtigungen → Standort bitte „Immer zulassen“ wählen.")
                Action("App-Berechtigungen öffnen") {
                    ctx.openGeoSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
                }
            }
            else -> Text("Genauer Standort im Hintergrund freigegeben")
        }
        if (!ctx.canLocate(false)) TextButton(onClick = {
            ctx.openGeoSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
        }) { Text("Berechtigungen in Android prüfen") }
        if (!ctx.locationOn()) Action("Gerätestandort aktivieren") {
            ctx.openGeoSettings(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        }
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            Action("Benachrichtigungen erlauben") { request.launch(arrayOf(POST_NOTIFICATIONS)) }
        val health = settings.getString("geoHealth", null)
        if (health != null) Text("$health · ${stamp(settings.getLong("geoCheck", 0))}", style = MaterialTheme.typography.bodySmall)
        Action("Registrierung erneuern") { registerPlaces(ctx) }
    }
}

private fun Context.openGeoSettings(intent: Intent) {
    runCatching { startActivity(intent) }.onFailure { tell("Einstellungen bitte manuell öffnen.") }
}

@Composable
private fun PrivateTracking(revision: Int) {
    val ctx = LocalContext.current
    val settings = prefs(ctx)
    val scope = rememberCoroutineScope()
    val enabled = remember(revision) { settings.getBoolean("privateTrack", false) }
    var minutes by rememberSaveable { mutableStateOf(settings.getInt("trackMinutes", 60).toString()) }
    var days by rememberSaveable { mutableStateOf(settings.getInt("trackDays", 7).toString()) }
    fun apply(active: Boolean) {
        val interval = minutes.toIntOrNull()
        val retention = days.toIntOrNull()
        if (active && (interval == null || interval !in 15..1440 || retention == null || retention !in 1..90)) {
            ctx.tell("Intervall 15–1440 Minuten und Aufbewahrung 1–90 Tage angeben.")
            return
        }
        val editor = settings.edit().putBoolean("privateTrack", active)
        if (active) {
            editor.putInt("trackMinutes", interval!!).putInt("trackDays", retention!!)
            if (!enabled) editor.putLong("trackStarted", System.currentTimeMillis())
        } else {
            editor.remove("trackAttempt").remove("trackGap").remove("trackStarted")
        }
        editor.apply()
        registerPlaces(ctx)
        scope.launch(Dispatchers.IO) {
            runCatching { PrivateTrace.samples(ctx) }.onFailure {
                diagnose(ctx, DiagnosticEvent.GEO_TRACE_FAILED)
                ctx.tell("Aufbewahrungsfrist konnte nicht angewendet werden.")
            }
        }
    }
    Panel("Erweiterte Aufzeichnung") {
        Text("Auch außerhalb der Arbeit werden einzelne Positionsmessungen lokal abgelegt. Das kostet Akku. Diese private Spur ist von Exporten und Sicherungen ausgeschlossen. Ausschalten löscht sie.")
        Field("Intervall in Minuten (15–1440)", minutes) { minutes = it }
        Field("Aufbewahrung in Tagen (1–90)", days) { days = it }
        Toggle("Private Standortspur speichern", enabled, ::apply)
        if (enabled) {
            Action("Intervall und Frist anwenden") { apply(true) }
            val attempt = settings.getLong("trackAttempt", 0)
            val limit = settings.getInt("trackMinutes", 60) * 120_000L
            val gap = settings.getBoolean("trackGap", false) || System.currentTimeMillis() - attempt > limit
            Text(when {
                !ctx.canLocate(true) -> "Hintergrundstandort fehlt."
                attempt == 0L -> "Noch keine Messung."
                gap -> "Messlücke · letzter Versuch ${stamp(attempt)}"
                else -> "Letzter Versuch ${stamp(attempt)}"
            })
            Text("Android und HyperOS können Messungen und die Löschung abgelaufener Messpunkte verzögern.")
        }
    }
}
