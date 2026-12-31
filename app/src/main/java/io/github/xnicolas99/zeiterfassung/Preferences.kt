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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.*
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
    val seconds = if (Regex("[0-9]{1,4}:[0-5][0-9](:[0-5][0-9])?").matches(value)) {
        val parts = value.split(':').map(String::toLong)
        parts[0]*3600 + parts[1]*60 + parts.getOrElse(2) { 0L }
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

internal fun editableHours(seconds: Long): String =
    duration(seconds) + if (seconds % 60 == 0L) "" else ":%02d".format(java.util.Locale.ROOT,kotlin.math.abs(seconds % 60))

internal fun Model.validateTargets() {
    val week = schedule.sum()
    require(week > 0) { "Mindestens einen Arbeitstag wählen." }
    if (mode == workModels.first()) return
    val month = if (mode == workModels[1]) week * 52 / 12 else fixed
    // Every weekday occurs at least four times, with equality in a 28-day February.
    require(month > 0 && month * schedule.max() <= 86400L * 4 * week) {
        "Das Monatssoll muss positiv sein und auch im Februar auf höchstens 24 Stunden pro Tag passen. Mehr Arbeitstage wählen oder das Soll reduzieren."
    }
}

internal data class ModelDraft(
    val weekly: String, val selected: List<Boolean>, val custom: Boolean,
    val values: List<String>, val mode: String, val state: String, val fixed: String
) : java.io.Serializable {
    fun schedule() = if (custom) values.map { readHours(it,24) } else distribute(readHours(weekly,168),selected)
    fun model(): Model = Model(state,mode,schedule(),if (mode == workModels[2]) readHours(fixed) else runCatching { readHours(fixed) }.getOrDefault(624000L)).also { it.validateTargets() }

    fun individual(enabled: Boolean): ModelDraft {
        val plan = schedule()
        return if (enabled) copy(custom = true, values = plan.map(::editableHours))
        else copy(custom = false, selected = plan.map { it > 0 }, weekly = editableHours(plan.sum()))
    }
}

internal fun Entry?.modelDraft(): ModelDraft {
    val model = model()
    val schedule = model.schedule
    val selected = schedule.map { it > 0 }
    // Older versions saved only seconds. Check the exact distribution including its remainder.
    val uneven = schedule.sum() > 0 && distribute(schedule.sum(),selected) != schedule
    return ModelDraft(editableHours(schedule.sum()),selected,uneven || this?.flag("custom") == true,
        schedule.map(::editableHours),model.mode,model.state,editableHours(model.fixed))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelPage(rows: List<Entry>) {
    val writer = rememberWriter()
    val models = rows.active().filter { it.kind == "MODEL" }.sortedBy { it.date() }
    var date by rememberSaveable { mutableStateOf(LocalDate.now()) }
    var draft by rememberSaveable { mutableStateOf<ModelDraft?>(null) }
    val record = models.lastOrNull { it.date() <= date }
    val initial = remember(record) { record.modelDraft() }
    val form = draft ?: initial
    var approve by rememberSaveable(date) { mutableStateOf(false) }
    var changedDate by rememberSaveable { mutableStateOf(false) }
    fun setDate(value: LocalDate) {
        if (value != date) {
            changedDate = draft != null
            date = value
        }
    }
    Panel("Sollzeit festlegen") {
        DateField("Gültig ab",date,::setDate)
        if (date.dayOfWeek != DayOfWeek.MONDAY) {
            TextButton({ setDate(date.minusDays(date.dayOfWeek.value - 1L)) }) {
                Text("Ab Wochenbeginn übernehmen")
            }
        }
        if (changedDate && draft != null) {
            Hint("Dein Entwurf bleibt erhalten. Bisher gültig ab dem gewählten Datum sind ${initial.weekly} Stunden pro Woche.")
            TextButton({ draft = null; changedDate = false; approve = false }) { Text("Gespeichertes Modell laden") }
        }
        if (!form.custom) {
            Field("Wochenstunden",form.weekly) { draft = form.copy(weekly = it) }
            Hint("Zum Beispiel 37,5 oder 37:30. Wähle die regulären Arbeitstage.")
            FlowRow(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceEvenly) {
                weekdays.forEachIndexed { i,label ->
                    val checked = form.selected[i]
                    val weekday = DayOfWeek.of(i+1).getDisplayName(java.time.format.TextStyle.FULL,java.util.Locale.GERMAN)
                    Column(Modifier.widthIn(min = 48.dp).heightIn(min = 64.dp)
                        .toggleable(checked, role = Role.Checkbox) { value ->
                            draft = form.copy(selected = form.selected.mapIndexed { j,old -> if (i == j) value else old })
                        }.semantics { contentDescription = weekday }.padding(4.dp),
                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                        Text(label,Modifier.clearAndSetSemantics { })
                        Checkbox(checked,null)
                    }
                }
            }
        }
        Toggle("Pro Wochentag einzeln festlegen",form.custom) { enabled ->
            draft = runCatching { form.individual(enabled) }.getOrElse { form.copy(custom = enabled) }
        }
        if (form.custom) weekdays.forEachIndexed { i,k ->
            Field("$k · Stunden",form.values[i]) { v ->
                draft = form.copy(values = form.values.mapIndexed { j,old -> if (i == j) v else old })
            }
        }
        Choice("Berechnung",form.mode,workModels) { draft = form.copy(mode = it) }
        if (form.mode == workModels[2]) Field("Feste Monatsstunden",form.fixed) { draft = form.copy(fixed = it) }
        Choice("Bundesland",form.state,states) { draft = form.copy(state = it) }
        val preview = runCatching { form.model() }
        preview.onSuccess { model ->
            PairLine("Wochensoll",editableHours(model.schedule.sum()))
            if (!form.custom) PairLine("Je Arbeitstag",editableHours(model.schedule.max()))
            PairLine("Monatsmittel",duration(model.schedule.sum()*52/12))
        }.onFailure { Text(it.message ?: "Bitte Eingaben prüfen.",color = MaterialTheme.colorScheme.error) }
        val historic = date < LocalDate.now() || record?.date() == date
        if (historic) Toggle("Änderung ab ${date.format(germanDate)} bestätigen",approve) { approve = it }
        Hint("Änderungen wirken bis zum nächsten Modell. Vergangene Tage davor bleiben unverändert.")
        Button(enabled = preview.isSuccess && !writer.saving, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), onClick = {
            val effective = date
            val confirmed = approve
            writer.save(after = {
                if (form == draft && date == effective) { draft = null; changedDate = false }
                approve = false
            }) {
                val model = form.model()
                require(!historic || confirmed) { "Bitte Änderung bestätigen." }
                val obj = JSONObject().put("mode",model.mode).put("state",model.state).put("fixed",model.fixed)
                    .put("custom",form.custom).put("date",effective.toString())
                weekdays.forEachIndexed { i,k -> obj.put(k,model.schedule[i]) }
                put("MODEL",effective.ms(),obj,record?.takeIf { it.date() == effective }?.id ?: "model-$effective",
                    if (historic) "Korrektur" else "Manuell")
            }
        }) { Text("Arbeitszeitmodell speichern") }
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
    var startDraft by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val start = startDraft ?: accountStart(rows,LocalDate.now())
    var selected by rememberSaveable { mutableStateOf(date) }
    var type by rememberSaveable { mutableStateOf("Übertrag") }
    var amount by rememberSaveable { mutableStateOf("") }
    var negative by rememberSaveable { mutableStateOf(false) }
    var reason by rememberSaveable { mutableStateOf("") }
    var cancel by remember { mutableStateOf<Entry?>(null) }
    Panel("Fortlaufendes Zeitkonto") {
        DateField("Kontobeginn",start) { startDraft = it }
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
        val sign = if (type == "Auszahlung" || negative) -1 else 1
        val deltaPreview = runCatching { readHours(amount,9999) * sign }.getOrNull()
        if (deltaPreview != null) PairLine("Kontobewegung",(if (deltaPreview > 0) "+" else "") + editableHours(deltaPreview))
        Action("Buchen") {
            writer.save(after = { amount = ""; reason = "" }) {
                val delta = readHours(amount,9999) * sign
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
            TextButton({ cancel = e }) { Text("Stornieren") }
        }
    }
    cancel?.let { e ->
        AlertDialog(onDismissRequest = { cancel = null },title = { Text("Storno bestätigen") },
            text = { Text("${e.str("type")} vom ${e.date().format(germanDate)} über ${signed(e.num("seconds"))} h zurücknehmen? " +
                "Der bisherige Stand bleibt im Journal.") },
            confirmButton = { TextButton({
                cancel = null
                writer.save { put(e.kind,e.at,JSONObject(e.payload),e.id,"Storno","Kontobuchung aufgehoben",true) }
            }) { Text("Stornieren") } },dismissButton = { TextButton({ cancel = null }) { Text("Abbrechen") } })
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
    // Restored before Room delivers the journal. Never rebuild the form from an empty list.
    var on by rememberSaveable { mutableStateOf(switches.mapValues { current?.flag(it.key,true) != false }) }
    var values by rememberSaveable { mutableStateOf(fields.mapValues { (k,f) -> (current?.num(k) ?: f.second).toString() }) }
    Panel("Unverbindliche Orientierung") {
        Text("Keine Rechtsprüfung. Die Hinweise ändern keine Zeitbuchung. Besondere Regeln und Ausnahmen bitte selbst prüfen.")
        switches.forEach { (key,label) -> Toggle(label,on.getValue(key)) { on = on + (key to it) } }
        fields.forEach { (key,field) -> Field(field.first,values.getValue(key)) { values = values + (key to it) } }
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
            PairLine("Benachrichtigungen der App",if (notifications) "Erlaubt" else "Gesperrt")
            for ((id, title) in workLogChannels) {
                val importance = ctx.getSystemService(NotificationManager::class.java)?.getNotificationChannel(id)?.importance
                PairLine(title, when {
                    !notifications -> "App gesperrt"
                    importance == null -> "Noch nicht eingerichtet"
                    channelAllowed(importance) -> "Erlaubt"
                    else -> "Kanal gesperrt"
                })
                TextButton(onClick = { ctx.openNotificationChannel(id) }) { Text("Kanal „$title“ öffnen") }
            }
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
