package io.github.xnicolas99.zeiterfassung

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.*
import java.math.RoundingMode
import org.json.JSONObject
import kotlinx.coroutines.*

@Composable
fun SettingsPage(rows: List<Entry>,go: (String) -> Unit,theme: String,change: (String) -> Unit) {
    val context = LocalContext.current
    val current = rows.active().filter { it.kind == "MODEL" && it.date() <= LocalDate.now() }.maxByOrNull { it.date() }.model()
    Panel("Arbeitszeit") {
        Link("Wochenstunden  ·  ${duration(current.schedule.sum())}",Icons.Rounded.DateRange) { go("Arbeitszeitmodell") }
        Link("Zeitkonto & Überträge",Icons.Rounded.AccountBalanceWallet) { go("Konto") }
        Link("Unternehmen & Arbeitsart",Icons.Rounded.WorkOutline) { go("Profil") }
        Link("Arbeitsorte & Import",Icons.Rounded.Place) { go("Standorte") }
        Link("Tätigkeiten & Projekte",Icons.Rounded.TaskAlt) { go("Tätigkeiten") }
        Link("Urlaub",Icons.Rounded.BeachAccess) { go("Urlaub") }
        Link("Erinnerungen",Icons.Rounded.NotificationsNone) { go("Erinnerungen") }
        Link("Arbeitszeithinweise",Icons.Rounded.Info) { go("Hinweise") }
    }
    Panel("Daten & Sicherheit") {
        Link("Sicherung & Wiederherstellung",Icons.Rounded.CloudSync) { go("Sicherung") }
        Link("Berichte & Export",Icons.Rounded.IosShare) { go("Export") }
        var result by remember { mutableStateOf("") }
        val scope = rememberCoroutineScope()
        Action("Integrität prüfen") {
            scope.launch {
                val ok = withContext(Dispatchers.Default) { verifyChain(rows) }
                result = if (ok) "Hash-Kette intakt · ${rows.size} Einträge" else "Fehler in der Hash-Kette"
            }
        }
        if (result.isNotEmpty()) Text(result)
        Hint("Eine lokale Prüfung erkennt viele Änderungen, ist aber kein rechtsverbindlicher Nachweis. Bewahre signierte Exporte getrennt auf.")
        val p = prefs(context)
        var locked by remember { mutableStateOf(p.getBoolean("lock",false)) }
        DisposableEffect(p) {
            val l = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _,_ -> locked = p.getBoolean("lock",false) }
            p.registerOnSharedPreferenceChangeListener(l)
            onDispose { p.unregisterOnSharedPreferenceChangeListener(l) }
        }
        Toggle("Biometrie oder Gerätesperre",locked) { (context as? MainActivity)?.setLock(it) }
        Hint("Bei aktivem Schutz sind die Schnellbuchungen außerhalb der App gesperrt.")
    }
    Panel("WorkLog  ·  ${BuildConfig.VERSION_NAME}") {
        Choice("Darstellung",theme,listOf("System","Hell","Dunkel"),change)
        Link("Einrichtung & HyperOS",Icons.Rounded.PhoneAndroid) { go("Diagnose") }
        Link("Updates",Icons.Rounded.SystemUpdate) { go("Updates") }
        Link("Diagnoseprotokoll", Icons.Rounded.BugReport) { go("Diagnoseprotokoll") }
    }
}

fun readHours(input: String, max: Int = 744): Long {
    val value = input.trim().replace(',','.')
    val seconds = if (Regex("[0-9]{1,4}:[0-5][0-9]").matches(value)) {
        value.substringBefore(':').toLong()*3600 + value.substringAfter(':').toLong()*60
    } else {
        require(Regex("[0-9]{1,4}([.][0-9]{1,4})?").matches(value)) { "Stunden als 37,5 oder 37:30 eintragen." }
        (value.toBigDecimal() * 3600.toBigDecimal()).setScale(0,RoundingMode.HALF_UP).toLong()
    }
    require(seconds <= max * 3600L) { "Maximal $max Stunden eintragen." }
    return seconds
}

fun distribute(weekly: Long, selected: List<Boolean>): List<Long> {
    val n = selected.count { it }
    require(n > 0) { "Mindestens einen Arbeitstag wählen." }
    require(weekly in 1..n * 86400L) { "Wochenstunden passen nicht zu den gewählten Tagen." }
    var i = 0L
    return selected.map {
        if (!it) 0L else { i++; weekly * i / n - weekly * (i-1) / n }
    }
}

@Composable
fun ModelPage(rows: List<Entry>) {
    val writer = rememberWriter()
    val models = rows.active().filter { it.kind == "MODEL" }.sortedBy { it.date() }
    var date by remember { mutableStateOf(LocalDate.now()) }
    Panel("Sollzeit festlegen") {
        DateField("Gültig ab",date) { date = it }
        if (date.dayOfWeek != DayOfWeek.MONDAY) {
            TextButton({ date = date.minusDays(date.dayOfWeek.value - 1L) }) {
                Text("Ab Wochenbeginn übernehmen")
            }
        }
        val record = models.lastOrNull { it.date() <= date }
        val model = record.model()
        key(date,record?.seq) {
            var weekly by rememberSaveable { mutableStateOf(duration(model.schedule.sum())) }
            var selected by remember { mutableStateOf(model.schedule.map { it > 0 }) }
            var custom by remember { mutableStateOf(model.schedule.filter { it > 0 }.distinct().size > 1) }
            var values by remember { mutableStateOf(model.schedule.map { duration(it) }) }
            var mode by remember { mutableStateOf(model.mode) }
            var state by remember { mutableStateOf(model.state) }
            var fixed by remember { mutableStateOf(duration(model.fixed)) }
            var approve by remember { mutableStateOf(false) }
            fun plan() = if (custom) values.map { readHours(it,24) } else distribute(readHours(weekly,168),selected)
            if (!custom) {
                Field("Wochenstunden",weekly) { weekly = it }
                Hint("Zum Beispiel 37,5 oder 37:30. Wähle die regulären Arbeitstage.")
                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
                    weekdays.forEachIndexed { i,label ->
                        Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                            Text(label)
                            Checkbox(selected[i],{ checked -> selected = selected.toMutableList().apply { set(i,checked) } },
                                Modifier.width(34.dp))
                        }
                    }
                }
            }
            Toggle("Pro Wochentag einzeln festlegen",custom) { checked ->
                if (checked) runCatching { plan() }.getOrNull()?.let { values = it.map(::duration) }
                else runCatching { plan() }.getOrNull()?.let {
                    selected = it.map { s -> s > 0 }
                    weekly = duration(it.sum())
                }
                custom = checked
            }
            if (custom) weekdays.forEachIndexed { i,k ->
                Field("$k · Stunden",values[i]) { v -> values = values.toMutableList().apply { set(i,v) } }
            }
            Choice("Berechnung",mode,workModels) { mode = it }
            if (mode == workModels[2]) Field("Feste Monatsstunden",fixed) { fixed = it }
            Choice("Bundesland",state,states) { state = it }
            val preview = runCatching { plan() }.getOrNull()
            if (preview != null) {
                PairLine("Wochensoll",duration(preview.sum()))
                if (!custom) PairLine("Je Arbeitstag",duration(preview.max()))
                PairLine("Monatsmittel",duration(preview.sum()*52/12))
            }
            val historic = date < LocalDate.now() || record?.date() == date
            if (historic) Toggle("Änderung ab ${date.format(germanDate)} bestätigen",approve) { approve = it }
            Hint("Änderungen wirken bis zum nächsten Modell. Vergangene Tage davor bleiben unverändert.")
            Action("Arbeitszeitmodell speichern") {
                writer.save {
                    val schedule = plan()
                    require(schedule.sum() > 0) { "Mindestens einen Arbeitstag wählen." }
                    require(!historic || approve) { "Bitte Änderung bestätigen." }
                    val monthly = if (mode == workModels[2]) readHours(fixed) else model.fixed
                    val obj = JSONObject().put("mode",mode).put("state",state).put("fixed",monthly).put("date",date.toString())
                    weekdays.forEachIndexed { i,k -> obj.put(k,schedule[i]) }
                    put("MODEL",date.ms(),obj,record?.takeIf { it.date() == date }?.id ?: "model-$date",
                        if (historic) "Korrektur" else "Manuell")
                }
            }
        }
    }
    Panel("Verlauf") {
        Hint("Standard · SH · Montag bis Freitag je 8 Stunden")
        rows.filter { it.kind == "MODEL" }.asReversed().forEach {
            Text("Ab ${it.date().format(germanDate)} · ${duration(it.model().schedule.sum())} h · ${it.model().mode}")
            Hint("Gespeichert ${stamp(it.recorded)} · ${it.model().state}")
        }
    }
}

val workModes = listOf("Arbeit","Dienstfahrt","Außendienst","Homeoffice","Bereitschaftszeit","Dienstreise")
@Composable
fun ProfilePage(rows: List<Entry>,go: (String) -> Unit) {
    val editor = rememberWriter()
    val active = rows.active()
    val profile = active.lastOrNull { it.kind == "PROFILE" }
    var company by rememberSaveable { mutableStateOf(profile?.str("company").orEmpty()) }
    var place by rememberSaveable { mutableStateOf(profile?.str("place").orEmpty()) }
    var mode by rememberSaveable { mutableStateOf(profile?.str("mode") ?: workModes.first()) }
    Panel("Nächster Arbeitsabschnitt") {
        val companies = rows.map { it.str("company") }.filter { it.isNotBlank() }.distinct()
        if (companies.isNotEmpty()) Choice("Bisherige Unternehmen",company,companies) { company = it }
        Field("Unternehmen",company) { company = it }
        val places = active.filter { it.kind == "PLACE" }
        if (places.isNotEmpty()) Choice("Arbeitsort",place,listOf("") + places.map { it.str("name") }) { value ->
            place = value
            places.find { it.str("name") == value }?.str("company")?.ifBlank { null }?.let { company = it }
        }
        Field("Ortsbezeichnung",place) { place = it }
        Choice("Arbeitsart",mode,workModes) { mode = it }
        Hint("Gilt ab dem nächsten Beginn, auch im Widget. Wechsle den Abschnitt mit Feierabend und erneutem Start.")
        Action("Als Vorgabe speichern") {
            editor.save { put("PROFILE",data=JSONObject().put("company",company).put("place",place).put("mode",mode),id="profile") }
        }
        Link("Arbeitsorte verwalten",Icons.Rounded.Place) { go("Standorte") }
    }
}

@Composable
fun AccountPage(rows: List<Entry>, date: LocalDate) {
    val writer = rememberWriter()
    var start by remember(rows) { mutableStateOf(accountStart(rows,LocalDate.now())) }
    var selected by remember { mutableStateOf(date) }
    var type by remember { mutableStateOf("Übertrag") }
    var amount by rememberSaveable { mutableStateOf("") }
    var negative by remember { mutableStateOf(false) }
    var reason by rememberSaveable { mutableStateOf("") }
    Panel("Fortlaufendes Zeitkonto") {
        DateField("Kontobeginn",start) { start = it }
        Hint("Ohne Festlegung gilt die erste Buchung. Ab Beginn zählen auch Tage ohne erfasste Arbeit. Frühere Einträge bleiben im Journal.")
        Action("Kontobeginn festlegen") {
            writer.save { put("ACCOUNT",start.ms(),JSONObject().put("date",start.toString()),"account") }
        }
    }
    Panel("Saldo buchen") {
        DateField("Buchungstag",selected) { selected = it }
        Choice("Buchungsart",type,listOf("Übertrag","Auszahlung","Korrektur")) { type = it }
        Field("Stunden (z. B. 4:30)",amount) { amount = it }
        if (type != "Auszahlung") Toggle("Vom Konto abziehen",negative) { negative = it }
        Field("Begründung",reason) { reason = it }
        Action("Buchen") {
            writer.save(after = { amount = ""; reason = "" }) {
                val delta = readHours(amount,9999) * (if (type == "Auszahlung" || negative) -1 else 1)
                require(delta != 0L && reason.isNotBlank()) { "Stunden und Begründung angeben." }
                put("ADJUST",selected.ms(),JSONObject().put("seconds",delta).put("type",type)
                    .put("date",selected.toString()),reason=reason)
            }
        }
        Hint("Anfangssaldo als Übertrag am Kontobeginn erfassen. Freizeitausgleich im Kalender buchen.")
    }
    Panel("Kontobewegungen") {
        rows.active().filter { it.kind == "ADJUST" }.sortedByDescending { it.at }.forEach { e ->
            PairLine("${e.date().format(germanDate)} · ${e.str("type")}",signed(e.num("seconds")))
            Hint(e.reason)
            TextButton({ writer.save { put(e.kind,e.at,JSONObject(e.payload),e.id,"Storno","Kontobuchung aufgehoben",true) } }) {
                Text("Stornieren")
            }
        }
    }
}

@Composable
fun LimitsPage(rows: List<Entry>) {
    val writer = rememberWriter()
    val current = rows.active().lastOrNull { it.kind == "LIMITS" }
    val switches = mapOf("long" to "Lange Arbeitstage","break" to "Kurze Pausen","rest" to "Kurze Ruhezeiten",
        "open" to "Offene Tage","conflict" to "Widersprüche und Zeitwechsel","geo" to "Abweichende Ankunft")
    val fields = mapOf("max" to ("Arbeitstag in Stunden" to 10),"short" to ("Pause über 6 h in Minuten" to 30),
        "extended" to ("Pause über 9 h in Minuten" to 45),"min" to ("Ruhe in Stunden" to 11),
        "difference" to ("Abweichung in Minuten" to 30))
    val on = remember { mutableStateMapOf<String,Boolean>().apply { switches.keys.forEach { put(it,current?.flag(it,true) != false) } } }
    val values = remember { mutableStateMapOf<String,String>().apply {
        fields.forEach { (k,f) -> put(k,current?.num(k)?.toString() ?: f.second.toString()) }
    } }
    Panel("Unverbindliche Orientierung") {
        Text("Keine Rechtsprüfung. Die Hinweise ändern keine Zeitbuchung. Besondere Regeln und Ausnahmen bitte selbst prüfen.")
        switches.forEach { (key,label) -> Toggle(label,on.getValue(key)) { on[key] = it } }
        fields.forEach { (key,field) -> Field(field.first,values.getValue(key)) { values[key] = it } }
        Action("Grenzen speichern") {
            writer.save {
                val obj = JSONObject()
                on.forEach { (k,v) -> obj.put(k,v) }
                values.forEach { (k,v) ->
                    require(v.toIntOrNull() in 1..1440) { "Bitte ganze Werte von 1 bis 1440 angeben." }
                    obj.put(k,v.toInt())
                }
                put("LIMITS",data=obj,id="limits")
            }
        }
    }
}

@Composable
fun Diagnostics(rows: List<Entry>, go: (String) -> Unit) {
    val ctx = LocalContext.current
    var revision by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { revision++ }
    LifecycleResumeEffect(Unit) { revision++; onPauseOrDispose { } }
    Panel("1  ·  Arbeitswoche") {
        Text("Lege Wochenstunden, Arbeitstage und das Bundesland für Feiertage fest.")
        Action("Arbeitszeitmodell öffnen") { go("Arbeitszeitmodell") }
    }
    key(revision) {
        val notifications = ctx.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == true
        val battery = ctx.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(ctx.packageName) == true
        Panel("2  ·  Systemzugriff") {
            PairLine("Benachrichtigungen",if (notifications) "Erlaubt" else "Gesperrt")
            PairLine("Gerätestandort",if (ctx.locationOn()) "Ein" else "Aus")
            PairLine("Präziser Standort",if (ctx.canLocate(false)) "Erlaubt" else "Fehlt")
            PairLine("Im Hintergrund",if (ctx.canLocate(true)) "Erlaubt" else "Fehlt")
            if (prefs(ctx).getBoolean("systemEventError",false))
                Hint("Eine Systemmeldung konnte nicht verarbeitet werden. Uhrzeit und Standortstatus prüfen.")
            PairLine("Akkuoptimierung",if (battery) "Ausgenommen" else "Aktiv")
            Hint("GPS ist optional. Fehlende Freigaben können Lücken verursachen. Die Zeiterfassung funktioniert auch offline.")
            if (!notifications && Build.VERSION.SDK_INT >= 33) Action("Benachrichtigungen erlauben") {
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            Action("Orte und Berechtigungen") { go("Standorte") }
            Action("Erinnerungen auswählen") { go("Erinnerungen") }
            Link("Diagnoseprotokoll", Icons.Rounded.BugReport) { go("Diagnoseprotokoll") }
        }
    }
    Panel("3  ·  Xiaomi HyperOS") {
        Text("Erlaube bei Bedarf den Hintergrund-Autostart für WorkLog und wähle unter Akku die Option „Keine Beschränkungen“. Prüfe nach einem Neustart, ob Erinnerungen ankommen.")
        Action("App-Info öffnen") {
            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:${ctx.packageName}")))
        }
    }
    Panel("4  ·  Daten sichern") {
        Text("Bewahre Sicherung und Passwort getrennt außerhalb des Geräts auf.")
        Action("Sicherung einrichten") { go("Sicherung") }
        Hint("${rows.size} Protokolleinträge · Android ${Build.VERSION.RELEASE} · ${ZoneId.systemDefault().id}")
        Action("Einrichtung abschließen") {
            prefs(ctx).edit().putBoolean("setup",true).apply()
            go("Heute")
        }
    }
}
