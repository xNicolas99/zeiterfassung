package io.github.xnicolas99.zeiterfassung

import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.time.*
import java.util.UUID

private const val PROJECT = "PROJECT"
private const val CATEGORY = "CATEGORY"
private const val TEMPLATE = "TEMPLATE"

internal data class TaskOption(
    val id: String, val name: String, val company: String = "", val client: String = "", val seq: Long? = null
)

// Stable IDs mean that renaming or retiring a built-in does not mutate historical task snapshots.
private val defaultCategories = mapOf(
    "it" to "IT-Support", "tech" to "Technischer Support", "dev" to "Softwareentwicklung",
    "field" to "Außendienst", "shop" to "Werkstatt", "accounting" to "Buchhaltung",
    "admin" to "Verwaltung", "travel" to "Dienstreise", "project" to "Projektarbeit",
    "other" to "Sonstiges"
)

internal fun taskOptions(rows: List<Entry>, kind: String): List<TaskOption> {
    val items = mutableMapOf<String, TaskOption>()
    if (kind == CATEGORY) defaultCategories.forEach { (key, name) ->
        val id = "category-$key"
        items[id] = TaskOption(id, name)
    }
    rows.filter { it.kind == kind }.forEach { row ->
        if (row.deleted) items.remove(row.id)
        else items[row.id] = TaskOption(row.id, row.str("name"), row.str("company"), row.str("client"), row.seq)
    }
    return items.values.sortedBy { it.name.lowercase() }
}

internal data class TaskPeriod(val task: Entry, val from: Long, val until: Long)

internal fun taskPeriods(rows: List<Entry>, from: Long, until: Long, now: Long,
    timerNow: (Entry) -> Long = { now }): List<TaskPeriod> =
    rows.active().asSequence().filter { it.kind == "TASK" }.mapNotNull { event ->
        val a = maxOf(from, event.at)
        val b = minOf(until, event.num("end").takeUnless { it == 0L } ?: timerNow(event))
        if (a < b) TaskPeriod(event, a, b) else null
    }.sortedBy { it.from }.toList()

/** Union inside one report bucket. Durations use real instants even on 23/25-hour days. */
internal fun uniqueTaskMs(periods: List<TaskPeriod>): Long {
    var end = Long.MIN_VALUE
    var total = 0L
    for (period in periods.sortedBy { it.from }) {
        if (period.until > end) {
            total += period.until - maxOf(end, period.from)
            end = period.until
        }
    }
    return total
}

internal fun taskBreakdown(periods: List<TaskPeriod>, key: String) =
    periods.groupBy { it.task.str(key).ifBlank { "Ohne Zuordnung" } }
        .mapValues { uniqueTaskMs(it.value) }.toList().sortedByDescending { it.second }

internal fun taskChange(
    data: JSONObject,
    from: Long,
    end: Long,
    now: Long,
    edited: Entry? = null,
    reason: String = "",
    timer: Boolean = false
): Change {
    require(listOf("project","category","text","ticket","company","client").any { data.optString(it).isNotBlank() }) {
        "Bitte eine Tätigkeit beschreiben oder zuordnen."
    }
    require(if (timer) from == now && end == 0L else from < end && end <= now) {
        "Bitte Beginn und Ende in der richtigen Reihenfolge und nicht in der Zukunft angeben."
    }
    return Change("TASK", from, JSONObject(data.toString()).put("end",end), edited?.id ?: UUID.randomUUID().toString(),
        source = when {
            edited != null -> "Korrektur"
            timer -> "Live"
            else -> "Manuell"
        }, reason = reason.trim(), expected = edited?.seq)
}

internal fun Entry.taskName() = listOf(str("project"),str("category"),str("ticket"),str("text"),str("company"),str("client"))
    .firstOrNull { it.isNotBlank() } ?: "Tätigkeit"

internal fun Entry.taskOn(date: LocalDate, now: Long): Boolean =
    kind == "TASK" && at < date.plusDays(1).ms() && (num("end").takeUnless { it == 0L } ?: now) > date.ms()

internal fun stopTask(entry: Entry, reading: ClockReading, useTimer: Boolean?): Change {
    require(entry.seq == reading.seq && entry.kind == "TASK" && entry.num("end") == 0L) {
        "Der Timer wurde bereits geändert."
    }
    val end = reading.selected(useTimer)
    require(end > entry.at) { "Gerätezeit prüfen oder die Endzeit nachtragen." }
    val data = JSONObject(entry.payload).put("end",end)
    if (reading.deviates) data.put("wallTime",reading.wall).put("timerTime",reading.timer)
    return Change("TASK",entry.at,data,entry.id,"Live",reading.reason(useTimer),expected = entry.seq)
}

internal fun localTaskTime(time: LocalDateTime, original: Long?, zone: ZoneId = ZoneId.systemDefault()): Long {
    val prior = original?.let { Instant.ofEpochMilli(it).atZone(zone) }
    if (original != null && prior?.toLocalDateTime() == time) return original
    val offsets = zone.rules.getValidOffsets(time)
    require(offsets.size == 1) { "Die eingegebene Zeit fehlt oder ist durch die Zeitumstellung doppelt belegt." }
    return time.toInstant(offsets.single()).toEpochMilli()
}

@Composable
private fun TaskTimer(entry: Entry, edit: () -> Unit) {
    val ctx = LocalContext.current
    val writer = rememberWriter()
    val boot = remember { Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, -1) }
    var pending by rememberSaveable(entry.seq) { mutableStateOf<ClockReading?>(null) }
    val current by produceState(ctx.clockReading(entry), entry.seq) {
        while (true) {
            value = ctx.clockReading(entry)
            delay(1000)
        }
    }
    fun stop(reading: ClockReading, useTimer: Boolean?) {
        pending = null
        writer.save("Timer beendet") { revise(listOf(stopTask(entry,reading,useTimer))) }
    }
    pending?.let { reading ->
        ClockChoiceDialog(reading, { stop(reading,it) }, { pending = null })
    }
    Panel(entry.taskName()) {
        val elapsed = ((current.timer-entry.at) / 1000).coerceAtLeast(0)
        Text("${duration(elapsed)}:${(elapsed % 60).toString().padStart(2, '0')}", style = MaterialTheme.typography.headlineMedium)
        Hint("Timer seit ${stamp(entry.at)}")
        if (entry.boot != boot || current.deviates)
            Hint("Neustart oder Uhrzeitänderung erkannt. Bitte Endzeit prüfen.")
        Button({
            val reading = ctx.clockReading(entry)
            if (reading.deviates) pending = reading else stop(reading,null)
        },enabled = !writer.saving, modifier = Modifier.fillMaxWidth()) { Text("Timer beenden") }
        TextButton(edit) { Text("Endzeit nachtragen oder stornieren") }
    }
}

@Composable
fun TasksPage(rows: List<Entry>, date: LocalDate) {
    val ctx = LocalContext.current
    val current = remember(rows) { rows.active() }
    val templates = current.filter { it.kind == TEMPLATE }
    val running = current.filter { it.kind == "TASK" && it.num("end") == 0L }
    val writer = rememberWriter()
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var manage by rememberSaveable { mutableStateOf<String?>(null) }
    var day by rememberSaveable(date) { mutableStateOf(date) }
    val editingId = editing
    val manager = manage
    if (editingId != null) {
        val original = current.find { it.id == editingId }
        if (editingId.isBlank() || original != null) key(editingId) {
            TaskEditor(rows, day, original) { editing = null }
        } else Action("Zurück zu den Tätigkeiten") { editing = null }
        return
    }
    if (manager != null) {
        ManageOptions(rows, manager) { manage = null }
        return
    }
    running.forEach { task -> key(task.id) { TaskTimer(task) { editing = task.id } } }
    Panel("Tätigkeiten") {
        Hint("Timer und Einträge dokumentieren Projekte unabhängig von den gebuchten Arbeitszeiten. Pausen stoppen den Tätigkeits-Timer nicht.")
        Button({ editing = "" }, Modifier.fillMaxWidth()) { Text("Tätigkeit erfassen") }
        val reminder = Nudge.TASK
        var enabled by remember { mutableStateOf(prefs(ctx).getBoolean(reminder.key, false)) }
        Toggle("Nach jeder Arbeitsstunde erinnern", enabled) {
            enabled = it
            prefs(ctx).edit().putBoolean(reminder.key, it).apply()
            scheduleReminders(ctx)
        }
        Action("Projekte und Kunden verwalten") { manage = PROJECT }
        Action("Kategorien verwalten") { manage = CATEGORY }
    }
    if (templates.isNotEmpty()) Panel("Schnellvorlagen") {
        templates.forEach { template ->
            Text(template.str("name"), fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth()) {
                TextButton({
                    writer.save("Timer gestartet") {
                        val now = System.currentTimeMillis()
                        val payload = JSONObject(template.payload).apply { remove("name") }
                        revise(listOf(taskChange(payload, now, 0, now, timer = true)))
                    }
                }, enabled = !writer.saving) { Text("Starten") }
                TextButton({ editing = template.id }) { Text("Eintragen") }
                TextButton({
                    writer.save("Vorlage entfernt") {
                        revise(listOf(Change(TEMPLATE, id = template.id, deleted = true, expected = template.seq)))
                    }
                }) { Text("Entfernen") }
            }
        }
    }
    Panel("Tagesprotokoll") {
        DateField("Auswahl", day) { day = it }
        val tasks = remember(rows, day) {
            taskPeriods(rows,day.ms(),day.plusDays(1).ms(),System.currentTimeMillis()).filter { it.task.num("end") != 0L }
        }
        if (tasks.isEmpty()) Hint("Keine abgeschlossenen Tätigkeiten an diesem Tag.")
        tasks.forEach { (entry, _, _) ->
            HorizontalDivider()
            Text(entry.taskName(),fontWeight = FontWeight.Medium)
            Hint("${stamp(entry.at)} – ${stamp(entry.num("end"))}")
            val details = listOf("project","category","company","client","ticket","text").map { entry.str(it) }
                .filter { it.isNotBlank() && it != entry.taskName() }
            if (details.isNotEmpty()) Text(details.joinToString(" · "))
            TextButton({ editing = entry.id }) { Text("Bearbeiten") }
        }
    }
    TaskStats(rows,day,day)
}

@Composable
private fun TaskEditor(rows: List<Entry>, date: LocalDate, seed: Entry?, close: () -> Unit) {
    val writer = rememberWriter()
    val edited = seed?.takeIf { it.kind == "TASK" }
    val profile = rows.active().lastOrNull { it.kind == "PROFILE" }
    val options = remember(rows) { taskOptions(rows, PROJECT) }
    val categories = remember(rows) { taskOptions(rows, CATEGORY) }
    var project by rememberSaveable { mutableStateOf(seed?.str("project").orEmpty()) }
    var category by rememberSaveable { mutableStateOf(seed?.str("category").orEmpty()) }
    var company by rememberSaveable { mutableStateOf(seed?.str("company") ?: profile?.str("company").orEmpty()) }
    var client by rememberSaveable { mutableStateOf(seed?.str("client").orEmpty()) }
    var ticket by rememberSaveable { mutableStateOf(seed?.str("ticket").orEmpty()) }
    var text by rememberSaveable { mutableStateOf(seed?.str("text").orEmpty()) }
    var reason by rememberSaveable { mutableStateOf("") }
    var templateName by rememberSaveable { mutableStateOf("") }
    val fallbackEnd = remember(date) {
        if (date == LocalDate.now()) LocalDateTime.now().withNano(0).withSecond(0)
        else date.atTime(12,0)
    }
    val originalEnd = edited?.num("end")?.takeIf { it != 0L }
    var from by rememberSaveable { mutableStateOf(edited?.at?.local()?.toLocalDateTime() ?: fallbackEnd.minusHours(1)) }
    var to by rememberSaveable { mutableStateOf(originalEnd?.local()?.toLocalDateTime() ?: fallbackEnd) }
    var minutes by rememberSaveable { mutableStateOf("60") }
    var byDuration by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    fun payload() = JSONObject().put("project",project.trim()).put("category",category.trim())
        .put("company",company.trim()).put("client",client.trim()).put("ticket",ticket.trim()).put("text",text.trim())
    fun save(timer: Boolean) {
        writer.save(if (timer) "Timer gestartet" else "Tätigkeit gespeichert", close) {
            val now = System.currentTimeMillis()
            val start = if (timer) now else localTaskTime(from, edited?.at)
            val end = when {
                timer -> 0L
                byDuration -> {
                    val count = minutes.trim().toIntOrNull()
                    require(count != null && count > 0) { "Bitte eine positive Dauer in Minuten eingeben." }
                    start + count * 60_000L
                }
                else -> localTaskTime(to, originalEnd)
            }
            revise(listOf(taskChange(payload(),start,end,now,edited,reason,timer)))
        }
    }
    Panel(if (edited == null) "Neue Tätigkeit" else "Tätigkeit bearbeiten") {
        if (options.isNotEmpty()) Choice("Projekt übernehmen",project,options.map { it.name }) { name ->
            project = name
            val choice = options.first { it.name == name }
            company = choice.company
            client = choice.client
        }
        Field("Projekt",project) { project = it }
        if (categories.isNotEmpty()) Choice("Kategorie auswählen",category,categories.map { it.name }) { category = it }
        Field("Kategorie",category) { category = it }
        Field("Unternehmen",company) { company = it }
        Field("Kunde",client) { client = it }
        Field("Ticketnummer",ticket) { ticket = it }
        Field("Beschreibung",text) { text = it }
        if (edited == null) Button({ save(true) }, Modifier.fillMaxWidth(), enabled = !writer.saving) { Text("Timer jetzt starten") }
    }
    Panel("Zeitraum eintragen") {
        DateField("Von", from.toLocalDate()) { from = it.atTime(from.toLocalTime()) }
        TimeField("Beginn",from.toLocalTime()) { from = from.toLocalDate().atTime(it) }
        Toggle("Dauer in Minuten angeben",byDuration) { byDuration = it }
        if (byDuration) Field("Minuten",minutes) { minutes = it }
        else {
            DateField("Bis",to.toLocalDate()) { to = it.atTime(to.toLocalTime()) }
            TimeField("Ende",to.toLocalTime()) { to = to.toLocalDate().atTime(it) }
        }
        if (edited != null) Field("Änderungsgrund (optional)",reason) { reason = it }
        Button({ save(false) }, Modifier.fillMaxWidth(), enabled = !writer.saving) { Text("Tätigkeit speichern") }
        TextButton(close) { Text("Abbrechen") }
        if (edited != null) TextButton({ confirm = true }) { Text("Tätigkeit stornieren") }
    }
    Panel("Als Schnellvorlage speichern") {
        Field("Name der Vorlage",templateName) { templateName = it }
        Action("Vorlage speichern") {
            writer.save("Vorlage gespeichert", close) {
                val now = System.currentTimeMillis()
                require(templateName.isNotBlank()) { "Bitte der Vorlage einen Namen geben." }
                val data = taskChange(payload(), now, 0L, now, timer = true).data
                data.remove("end")
                put(TEMPLATE, data = data.put("name",templateName.trim()))
            }
        }
    }
    if (confirm && edited != null) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Tätigkeit stornieren?") },
        text = { Text("Der ursprüngliche Eintrag bleibt in der Änderungshistorie.") },
        confirmButton = {
            TextButton({
                writer.save("Tätigkeit storniert", close) {
                    revise(listOf(Change("TASK", edited.at, id = edited.id, source = "Storno",
                        reason = reason, deleted = true, expected = edited.seq)))
                }
            }) { Text("Stornieren") }
        },
        dismissButton = { TextButton({ confirm = false }) { Text("Abbrechen") } }
    )
}

@Composable
private fun ManageOptions(rows: List<Entry>, kind: String, close: () -> Unit) {
    val writer = rememberWriter()
    val project = kind == PROJECT
    val options = remember(rows, kind) { taskOptions(rows,kind) }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val editing = options.find { it.id == chosen }
    var name by rememberSaveable { mutableStateOf("") }
    var company by rememberSaveable { mutableStateOf("") }
    var client by rememberSaveable { mutableStateOf("") }
    fun choose(item: TaskOption?) {
        chosen = item?.id
        name = item?.name.orEmpty()
        company = item?.company.orEmpty()
        client = item?.client.orEmpty()
    }
    Panel(if (project) "Projekte" else "Kategorien") {
        Hint("Änderungen gelten für die künftige Auswahl. Bestehende Einträge und Vorlagen behalten ihre Bezeichnungen.")
        Field(if (project) "Projektname" else "Kategorie",name) { name = it }
        if (project) {
            Field("Unternehmen",company) { company = it }
            Field("Kunde",client) { client = it }
        }
        Action(if (editing != null) "Änderung speichern" else "Hinzufügen") {
            writer.save("Gespeichert", { choose(null) }) {
                require(name.isNotBlank() && options.none { it.id != chosen && it.name.equals(name.trim(),true) }) {
                    "Bitte eine neue, eindeutige Bezeichnung eingeben."
                }
                val data = JSONObject().put("name",name.trim()).put("company",company.trim()).put("client",client.trim())
                revise(listOf(Change(kind, data = data, id = chosen ?: UUID.randomUUID().toString(), expected = editing?.seq)))
            }
        }
        if (editing != null) TextButton({ choose(null) }) { Text("Bearbeitung verwerfen") }
        TextButton(close) { Text("Zurück zu den Tätigkeiten") }
        options.forEach { item ->
            HorizontalDivider()
            Text(item.name, fontWeight = FontWeight.Medium)
            if (item.company.isNotBlank() || item.client.isNotBlank())
                Hint(listOf(item.company, item.client).filter { it.isNotBlank() }.joinToString(" · "))
            Row {
                TextButton({ choose(item) }) { Text("Bearbeiten") }
                TextButton({
                    writer.save("Aus der Auswahl entfernt", { choose(null) }) {
                        revise(listOf(Change(kind, id = item.id, deleted = true, expected = item.seq)))
                    }
                }) { Text("Entfernen") }
            }
        }
    }
}

@Composable
fun TaskStats(rows: List<Entry>, from: LocalDate, to: LocalDate) {
    val dimensions = mapOf("Projekt" to "project", "Kategorie" to "category", "Unternehmen" to "company", "Kunde" to "client")
    var label by rememberSaveable { mutableStateOf("Projekt") }
    val ctx = LocalContext.current
    val periods = remember(rows,from,to) {
        taskPeriods(rows,from.ms(),to.plusDays(1).ms(),System.currentTimeMillis()) { ctx.clockReading(it).timer }
    }
    Panel("Tätigkeitszeiten") {
        if (periods.isEmpty()) Hint("Keine Tätigkeiten im gewählten Zeitraum.")
        else {
            val total = uniqueTaskMs(periods)
            PairLine("Dokumentiert",duration(total / 1000))
            Choice("Gruppierung",label,dimensions.keys.toList()) { label = it }
            taskBreakdown(periods, dimensions.getValue(label)).forEach { (name, ms) ->
                PairLine(name,duration(ms/1000))
                LinearProgressIndicator(progress = { ms.toFloat()/total }, modifier = Modifier.fillMaxWidth().height(6.dp))
            }
            if (periods.any { it.task.num("end") == 0L }) Hint("Einschließlich laufender Timer beim Öffnen dieser Ansicht.")
            if (total < periods.sumOf { it.until-it.from }) {
                Hint("Parallele Zeiten zählen insgesamt und je Gruppe nur einmal. Die Summe aller Gruppen kann deshalb höher sein.")
            }
        }
    }
}
