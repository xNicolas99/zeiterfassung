package io.github.xnicolas99.zeiterfassung

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.time.*

@Composable
fun ManualPage(rows: List<Entry>, date: LocalDate, back: () -> Unit) {
    val writer = rememberWriter()
    val current = rows.active()
    val profile = current.lastOrNull { it.kind == "PROFILE" }
    var mode by rememberSaveable { mutableStateOf(profile?.str("mode") ?: "Arbeit") }
    var company by rememberSaveable { mutableStateOf(profile?.str("company").orEmpty()) }
    var place by rememberSaveable { mutableStateOf(profile?.str("place").orEmpty()) }
    var kind by rememberSaveable { mutableStateOf("Arbeitsabschnitt") }
    var from by rememberSaveable { mutableStateOf(date) }
    var until by rememberSaveable { mutableStateOf(date) }
    var start by rememberSaveable { mutableStateOf(LocalTime.of(8,0)) }
    var end by rememberSaveable { mutableStateOf(LocalTime.of(16,0)) }
    val pause = kind == "Pause" || kind == "Arbeitsunterbrechung"
    Panel("Zeit nachtragen") {
        Choice("Buchung",kind,listOf("Arbeitsabschnitt","Pause","Arbeitsunterbrechung","Offener Beginn","Arbeitsende")) { kind = it }
        DateField("Datum",from) { from = it; until = it }
        TimeField(if (kind == "Arbeitsende") "Ende" else "Beginn",start) { start = it }
        if (kind == "Arbeitsabschnitt" || pause) {
            DateField("Bis",until) { until = it }
            TimeField("Ende",end) { end = it }
        }
        if (pause) {
            Hint("Innerhalb eines Arbeitsabschnitts. Der Zeitraum wird von der Nettozeit abgezogen.")
        } else if (kind != "Arbeitsende") {
            Choice("Arbeitsart",mode,workModes) { mode = it }
            Field("Unternehmen",company) { company = it }
            val places = current.filter { it.kind == "PLACE" }.map { it.str("name") }
            if (places.isNotEmpty()) Choice("Arbeitsort wählen",place,places) { place = it }
            Field("Ort",place) { place = it }
            Hint("Pausen anschließend einzeln nachtragen. Es erfolgt kein pauschaler Abzug.")
        }
        Action("Zeit speichern") {
            writer.save(after=back) {
                val a = localTaskTime(from.atTime(start),null)
                when (kind) {
                    "Arbeitsende" -> manualContinuation(a)
                    "Offener Beginn" -> {
                        require(a <= System.currentTimeMillis()) { "Zeitpunkt liegt in der Zukunft." }
                        put("START",a,
                            JSONObject().put("place",place).put("company",company).put("mode",mode))
                    }
                    else -> {
                        val b = localTaskTime(until.atTime(end),null)
                        if (!pause) shift(a,b,place,company,mode)
                        else manualContinuation(a,b,kind == "Arbeitsunterbrechung")
                    }
                }
            }
        }
    }
}

private fun Entry.title() = when (kind) {
    "START" -> "Arbeitsbeginn"
    "END" -> "Feierabend"
    "PAUSE" -> when (str("mode")) {
        "Update-Pause" -> "Update-Pause beginnt"
        "Arbeitsunterbrechung" -> "Arbeitsunterbrechung"
        else -> "Pausenbeginn"
    }
    "RESUME" -> if (str("mode") == "Update-Pause") "Update-Pause endet" else "Weiterarbeit"
    "TASK" -> "Tätigkeit · " + taskName()
    "GEO" -> when (str("event")) { "ENTER" -> "Ankunft"; "EXIT" -> "Verlassen"; else -> "Aufenthalt" } + " · geschätzt"
    "TIME" -> "Systemzeit oder Zeitzone geändert"
    "ABSENCE", "ADJUST" -> str("type")
    "LEAVE" -> "Urlaub · ${str("state")}"
    "NOTE" -> "Notiz"
    "FILE" -> "Anhang"
    "MODEL" -> "Arbeitszeitmodell"
    "ENTITLEMENT" -> "Urlaubsanspruch"
    else -> kind
}

@Composable
private fun Correction(rows: List<Entry>,event: Entry,close: () -> Unit) {
    val writer = rememberWriter()
    val original = event.at.local()
    var date by rememberSaveable { mutableStateOf(original.toLocalDate()) }
    var time by rememberSaveable { mutableStateOf(original.toLocalTime()) }
    var reason by rememberSaveable { mutableStateOf("") }
    var company by rememberSaveable { mutableStateOf(event.str("company")) }
    var place by rememberSaveable { mutableStateOf(event.str("place")) }
    var mode by rememberSaveable { mutableStateOf(event.str("mode").ifEmpty { "Arbeit" }) }
    var cancel by remember { mutableStateOf(false) }
    DateField("Datum",date) { date = it }
    TimeField("Zeit",time) { time = it }
    if (event.kind == "START") {
        Choice("Arbeitsart",mode,workModes) { mode = it }
        Field("Unternehmen",company) { company = it }
        Field("Ort",place) { place = it }
    }
    Field("Änderungsgrund (optional)",reason) { reason = it }
    Action("Korrektur speichern") {
        writer.save(after=close) {
            val changed = localTaskTime(date.atTime(time),event.at)
            require(changed <= System.currentTimeMillis()) { "Zeitpunkt liegt in der Zukunft." }
            val obj = JSONObject(event.payload)
            if (event.kind == "START") {
                if (event.str("place") != place) obj.remove("placeId")
                obj.put("place",place).put("company",company).put("mode",mode)
            }
            revise(listOf(Change(event.kind,changed,obj,event.id,"Korrektur",reason,expected=event.seq)))
        }
    }
    val clocks = rows.clocks()
    val i = clocks.indexOf(event)
    val part = if (event.kind == "PAUSE" || event.kind == "RESUME") {
        val a = if (event.kind == "PAUSE") i else i-1
        clocks.drop(a).take(if (clocks.getOrNull(a+1)?.kind == "RESUME") 2 else 1)
    } else {
        val a = clocks.take(i+1).indexOfLast { it.kind == "START" }
        clocks.drop(a).take(1) + clocks.drop(a+1).takeWhile { it.kind != "START" }
    }
    OutlinedButton({ cancel = true }) { Text(if (event.kind in listOf("PAUSE","RESUME")) "Pause stornieren" else "Abschnitt stornieren") }
    if (event.kind == "END") TextButton({
        writer.save(after=close) {
            revise(listOf(Change(event.kind,event.at,JSONObject(event.payload),event.id,"Storno",reason,true,event.seq)))
        }
    }) { Text("Nur Ende zurücknehmen") }
    if (cancel) AlertDialog(onDismissRequest = { cancel = false },title = { Text("Storno bestätigen") },
        text = { Text("${part.size} Buchungen ab ${stamp(part.first().at)} zurücknehmen? Der bisherige Stand bleibt im Journal.") },
        confirmButton = { TextButton({
            cancel = false
            writer.save(after=close) { revise(part.map { Change(it.kind,it.at,JSONObject(it.payload),it.id,"Storno",reason,true,it.seq) }) }
        }) { Text("Stornieren") } },dismissButton = { TextButton({ cancel = false }) { Text("Abbrechen") } })
}

@Composable
fun TimelinePage(rows: List<Entry>, date: LocalDate, choose: (LocalDate) -> Unit, go: (String) -> Unit) {
    DateField("Zeitachse",date,choose)
    val visible = setOf("START","END","PAUSE","RESUME","NOTE","TASK","ABSENCE","GEO","TIME","FILE","ADJUST","LEAVE")
    val events = remember(rows,date) {
        val now = System.currentTimeMillis()
        val others = rows.active().filter {
            it.kind !in clockKinds && it.kind in visible && !it.str("link").startsWith("private-") &&
                when (it.kind) {
                    "TASK" -> it.taskOn(date, now)
                    "LEAVE" -> it.covers(date)
                    else -> it.date() == date
                }
        }
        (rows.clocks().filter { it.date() == date } + others).sortedBy { it.at }
    }
    var editing by rememberSaveable(date) { mutableStateOf<String?>(null) }
    Panel("Tagesverlauf") {
        if (events.isEmpty()) Text("Für diesen Tag liegen keine Ereignisse vor.")
        events.forEach { event ->
            key(event.seq) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stamp(event.at).takeLast(8),fontWeight = FontWeight.Medium)
                    Box(Modifier.padding(top = 6.dp).size(9.dp).background(
                        if (event.kind == "GEO") MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary,CircleShape))
                    Column(Modifier.weight(1f)) {
                        Text(event.title(),fontWeight = FontWeight.Bold)
                        val detail = listOf("mode","place","company","text","name","ticket","client")
                            .filterNot { it == "mode" && event.str(it) == "Update-Pause" }
                            .map { event.str(it) }.filter { it.isNotBlank() && (event.kind != "TASK" || it != event.taskName()) }
                        if (detail.isNotEmpty()) Text(detail.joinToString(" · "))
                        if (event.kind == "TASK") {
                            val end = event.num("end")
                            if (event.at < date.ms()) Hint("Fortsetzung vom ${stamp(event.at)}")
                            if ((if (end == 0L) System.currentTimeMillis() else end) > date.plusDays(1).ms())
                                Hint("Geht über Mitternacht hinaus")
                            Hint(if (end == 0L) "Läuft" else "Bis ${stamp(end)}")
                        }
                        Hint("${event.source} · ${event.zone}\nErfasst ${stamp(event.recorded)}")
                        if (event.reason.isNotBlank()) Hint(event.reason)
                        if (event.kind in clockKinds) TextButton({ editing = if (editing == event.id) null else event.id }) {
                            Text(if (editing == event.id) "Schließen" else "Korrigieren")
                        }
                    }
                }
                if (editing == event.id) Correction(rows,event) { editing = null }
                HorizontalDivider()
            }
        }
        Link("Zeit nachtragen",Icons.Rounded.MoreTime) { go("Eintrag") }
        Link("Tätigkeiten",Icons.Rounded.TaskAlt) { go("Tätigkeiten") }
        Link("Notizen & Anhänge",Icons.Rounded.EditNote) { go("Notizen") }
    }
    LocationTimeline(rows,date)
    Panel("Änderungsprotokoll") {
        val related = rows.filter { it.date() == date || it.recorded.local().toLocalDate() == date }.map { it.id }.toSet()
        val revisions = rows.filter { it.id in related }.groupBy { it.id }.filterValues { it.size > 1 }
        if (revisions.isEmpty()) Hint("Keine Änderungen für diesen Tag.")
        revisions.values.forEach { history ->
            Text(history.first().title(),fontWeight = FontWeight.Bold)
            history.forEach { e ->
                Text("#${e.seq} · ${stamp(e.at)} · ${if (e.deleted) "Storno" else e.source}")
                Hint("Erfasst ${stamp(e.recorded)} · ${e.reason}\n${e.payload}")
            }
        }
    }
}
