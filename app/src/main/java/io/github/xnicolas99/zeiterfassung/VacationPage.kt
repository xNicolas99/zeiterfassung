package io.github.xnicolas99.zeiterfassung

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

private fun Double.asDays() = toString().removeSuffix(".0").replace('.', ',')

@Composable
fun LeaveSummary(rows: List<Entry>, year: Int) {
    val counts = remember(rows, year) { vacation(rows, year) }
    val total = counts.base + counts.extra + counts.carry
    Panel("Urlaub · $year") {
        Text("${counts.remaining.asDays()} Tage verfügbar", style = MaterialTheme.typography.headlineSmall)
        LinearProgressIndicator(
            progress = { if (total > 0) ((total - counts.remaining) / total).toFloat().coerceIn(0f,1f) else 0f },
            modifier = Modifier.fillMaxWidth()
        )
        PairLine("Anspruch gesamt", total.asDays())
        Hint("${counts.base.asDays()} Vertrag · ${counts.extra.asDays()} zusätzlich · ${counts.carry.asDays()} Übertrag")
        PairLine("Genommen", counts.taken.asDays())
        PairLine("Genehmigt", counts.approved.asDays())
        PairLine("Beantragt", counts.requested.asDays())
        PairLine("Geplant", counts.planned.asDays())
        Hint("Genehmigte und genommene Tage mindern den verfügbaren Anspruch. Nach allen offenen Anträgen und Plänen blieben ${(counts.remaining-counts.requested-counts.planned).asDays()} Tage.")
    }
}

private fun Entry.description(): String = if (kind == "ENTITLEMENT") {
    "Anspruch ${date().year} · ${amount("days").asDays()} Tage + ${amount("extra").asDays()} zusätzlich + ${amount("carry").asDays()} Übertrag"
} else {
    val range = if (date() == leaveEnd()) date().format(germanDate)
        else "${date().format(germanDate)} – ${leaveEnd().format(germanDate)}"
    "$range · ${str("state")}" + if (flag("half")) " · halbtags" else ""
}

@Composable
private fun EntitlementForm(rows: List<Entry>, year: Int) {
    val current = rows.active().lastOrNull { it.kind == "ENTITLEMENT" && it.date().year == year }
    val writer = rememberWriter()
    val ctx = LocalContext.current
    var editing by rememberSaveable(year) { mutableStateOf(false) }
    if (!editing) {
        Action("Anspruch und Übertrag ändern") { editing = true }
        return
    }
    var base by rememberSaveable { mutableStateOf(current?.amount("days")?.asDays() ?: "24") }
    var extra by rememberSaveable { mutableStateOf(current?.amount("extra")?.asDays() ?: "0") }
    var carry by rememberSaveable { mutableStateOf(current?.amount("carry")?.asDays() ?: "0") }
    var reason by rememberSaveable { mutableStateOf("") }
    val prior = remember(rows, year) { vacation(rows, year - 1) }
    Panel("Jahresanspruch $year") {
        Field("Vertragliche Tage", base) { base = it }
        Field("Zusätzliche Tage", extra) { extra = it }
        Field("Übernommene Tage", carry) { carry = it }
        Hint("${year-1} verbleiben rechnerisch ${prior.remaining.asDays()} Tage. Das Vorjahr bleibt erhalten. Trage einen vereinbarten Übertrag hier einmalig ein.")
        Field("Grund oder Herkunft des Übertrags", reason) { reason = it }
        Action("Jahresanspruch speichern") {
            val values = listOf(base, extra, carry).map { it.trim().replace(',', '.').toDoubleOrNull() }
            if (values.any { it == null || !it.isFinite() || it < 0 || it * 2 % 1 != 0.0 }) {
                ctx.tell("Ganze oder halbe Tage ab 0 eingeben.")
            } else if (reason.isBlank() && (current != null || values[2] != 0.0)) {
                ctx.tell("Bitte Änderung oder Übertrag begründen.")
            } else {
                writer.save(after = { editing = false }) {
                    val date = LocalDate.of(year, 1, 1)
                    val data = JSONObject().put("date", date.toString()).put("days", values[0])
                        .put("extra", values[1]).put("carry", values[2])
                    revise(listOf(Change("ENTITLEMENT", date.ms(), data,
                        id = current?.id ?: UUID.randomUUID().toString(),
                        source = if (current == null) "Manuell" else "Korrektur",
                        reason = reason.trim(), expected = current?.seq)))
                }
            }
        }
        TextButton({ editing = false }) { Text("Abbrechen") }
    }
}

@Composable
private fun LeaveForm(rows: List<Entry>, initialDate: LocalDate, current: Entry?, close: (LocalDate?) -> Unit) {
    val writer = rememberWriter()
    val ctx = LocalContext.current
    var start by rememberSaveable { mutableStateOf(current?.date() ?: initialDate) }
    var end by rememberSaveable { mutableStateOf(current?.leaveEnd() ?: start) }
    var state by rememberSaveable { mutableStateOf(current?.str("state") ?: leaveStates.first()) }
    var half by rememberSaveable { mutableStateOf(current?.flag("half") == true) }
    var text by rememberSaveable { mutableStateOf(current?.str("text").orEmpty()) }
    var reason by rememberSaveable { mutableStateOf("") }
    val counts = remember(rows, start, end, half) {
        if (start <= end) requiredLeave(rows, start, end, half) else emptyMap()
    }
    Panel(if (current == null) "Urlaub planen" else "Urlaub bearbeiten") {
        DateField("Von", start) {
            if (start == end || it > end) end = it
            start = it
        }
        DateField("Bis einschließlich", end) { end = it }
        Choice("Status", state, leaveStates) { state = it }
        Toggle("Pro Arbeitstag einen halben Tag", half) { half = it }
        if (counts.isEmpty()) Text("Das Ende liegt vor dem Beginn.", color = MaterialTheme.colorScheme.error)
        for ((year, value) in counts) {
            PairLine("Bedarf $year", "${value.asDays()} Tage")
        }
        Hint("Freie Wochentage und gesetzliche Feiertage sind bereits ausgenommen.")
        Field("Notiz zum Antrag", text) { text = it }
        if (current != null) Field("Änderungsgrund (optional)", reason) { reason = it }
        Action(if (current == null) "Urlaub eintragen" else "Änderung speichern") {
            if (end < start) {
                ctx.tell("Das Ende liegt vor dem Beginn.")
            } else {
                writer.save(after = { close(start) }) {
                    val data = JSONObject().put("date", start.toString()).put("until", end.toString())
                        .put("end", end.ms()).put("half", half).put("state", state).put("text", text.trim())
                    revise(listOf(Change("LEAVE", start.ms(), data, id = current?.id ?: UUID.randomUUID().toString(),
                        source = if (current == null) "Manuell" else "Korrektur",
                        reason = reason.trim(), expected = current?.seq)))
                }
            }
        }
        TextButton({ close(null) }) { Text("Abbrechen") }
    }
}

@Composable
fun VacationPage(rows: List<Entry>, date: LocalDate, choose: (LocalDate) -> Unit, onExport: () -> Unit) {
    val year = date.year
    var planning by rememberSaveable(date) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        IconButton({ choose(date.minusYears(1)); planning = false }) { Icon(Icons.Rounded.ChevronLeft, "Vorjahr") }
        Text(year.toString(), style = MaterialTheme.typography.titleLarge)
        IconButton({ choose(date.plusYears(1)); planning = false }) { Icon(Icons.Rounded.ChevronRight, "Folgejahr") }
    }
    LeaveSummary(rows, year)
    if (planning) {
        LeaveForm(rows, date.withYear(year), null) {
            planning = false
            if (it != null) choose(it)
        }
    } else {
        Button({ planning = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text("Urlaub planen")
        }
    }
    key(year) { EntitlementForm(rows, year) }
    val history = remember(rows, year) {
        val jan = LocalDate.of(year, 1, 1)
        (rows.leaveHistory(jan, jan.plusYears(1).minusDays(1)) +
            rows.filter { it.kind == "ENTITLEMENT" && it.date().year == year }).sortedBy { it.seq }
    }
    val selected = remember(rows, year) {
        rows.active().filter { it.kind == "LEAVE" && year in it.date().year..it.leaveEnd().year }
            .sortedBy { it.date() }
    }
    Panel("Urlaubszeiträume") {
        if (selected.isEmpty()) Hint("Für $year sind keine Zeiträume eingetragen.")
        for (entry in selected) key(entry.id, entry.seq) {
            var expanded by rememberSaveable { mutableStateOf(false) }
            var editing by rememberSaveable { mutableStateOf(false) }
            OutlinedCard(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(entry.description(), style = MaterialTheme.typography.titleSmall)
                    Hint(if (expanded) "Schließen" else "Status, Antrag und Anhänge")
                }
            }
            if (expanded) {
                val note = entry.str("text")
                if (note.isNotBlank()) Text(note)
                if (editing) LeaveForm(rows, entry.date(), entry) { editing = false }
                else Action("Zeitraum oder Status ändern") { editing = true }
                Attach(rows, entry.date(), entry.id)
            }
        }
    }
    Panel("Urlaubsnachweis") {
        Hint("Wähle im Export den Urlaubsnachweis für ein Jahr oder einen eigenen Zeitraum.")
        Action("Zum PDF-Export") { onExport() }
    }
    if (history.isNotEmpty()) Panel("Verlauf $year") {
        val latest = history.associateBy { it.id }
        val first = history.asReversed().associateBy { it.id }
        for (entry in history.asReversed()) {
            val version = if (latest[entry.id] == entry) "Aktuell" else "Frühere Fassung"
            Hint("Nr. ${first[entry.id]?.seq} · $version")
            Text(entry.description())
            Hint("${stamp(entry.recorded)} · ${entry.source}" + if (entry.reason.isBlank()) "" else " · ${entry.reason}")
        }
    }
}
