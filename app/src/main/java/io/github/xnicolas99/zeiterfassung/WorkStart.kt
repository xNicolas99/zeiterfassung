package io.github.xnicolas99.zeiterfassung

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreTime
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

private const val START_CHANGED = "Der Arbeitsabschnitt hat sich geändert. Bitte öffne den Dialog erneut."

/** Recheck the open section and its neighbours in the ledger write transaction. */
internal fun workStartChange(
    rows: List<Entry>, at: Long, expectedStartSeq: Long?, reason: String, now: Long
): Change {
    val clocks = rows.clocks()
    val lastEnd = clocks.indexOfLast { it.kind == "END" }
    val current = clocks.getOrNull(lastEnd + 1)
    require(current?.seq == expectedStartSeq && (current == null || current.kind == "START")) { START_CHANGED }
    require(at <= now) { "Der Arbeitsbeginn liegt in der Zukunft." }
    require(lastEnd < 0 || at >= clocks[lastEnd].at) {
        "Der vorherige Abschnitt endete erst am ${stamp(clocks[lastEnd].at)}."
    }

    if (current == null) {
        val profile = rows.active().lastOrNull { it.kind == "PROFILE" }
        val data = JSONObject().put("place", profile?.str("place").orEmpty())
            .put("company", profile?.str("company").orEmpty())
            .put("mode", profile?.str("mode").orEmpty().ifBlank { "Arbeit" })
        return Change("START", at, data, source = "Manuell", reason = reason.trim())
    }

    require(at != current.at) { "Der Arbeitsbeginn ist unverändert." }
    val firstPause = clocks.getOrNull(lastEnd + 2)
    require(firstPause == null || at < firstPause.at) { "Der Beginn muss vor der ersten Pause liegen." }
    return Change("START", at, JSONObject(current.payload), id = current.id,
        source = "Korrektur", reason = reason.trim(), expected = current.seq)
}

@Composable
internal fun WorkStartDialog(openStart: Entry?, writer: Writer, close: () -> Unit) {
    // Keep the original revision across recomposition, including clock actions from the widget.
    val expected = rememberSaveable { openStart?.seq ?: 0L }.takeIf { it > 0 }
    val initialAt = rememberSaveable { openStart?.at ?: System.currentTimeMillis() }
    val zone = rememberSaveable { ZoneId.systemDefault().id }
    val correcting = expected != null
    val stale = expected != openStart?.seq
    var date by rememberSaveable { mutableStateOf(initialAt.local().toLocalDate()) }
    var time by rememberSaveable { mutableStateOf(initialAt.local().toLocalTime()) }
    var reason by rememberSaveable { mutableStateOf("") }
    val selected = date.atTime(time)
    val unchanged = correcting && selected == initialAt.local().toLocalDateTime()

    AlertDialog(
        onDismissRequest = { if (!writer.saving) close() },
        icon = { Icon(Icons.Rounded.MoreTime, null) },
        title = { Text(if (correcting) "Arbeitsbeginn ändern" else "Arbeitsbeginn nachtragen") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (correcting) {
                    Text("Bisheriger Beginn · ${stamp(initialAt)}")
                    Hint("Du änderst den laufenden Abschnitt. Pausen und frühere Fassungen bleiben erhalten.")
                } else {
                    Text("Die Arbeitszeit läuft ab dem gewählten Zeitpunkt. Bei einer Nachtschicht kannst du den Vortag wählen.")
                }
                DateField("Datum", date) { date = it }
                TimeField("Uhrzeit", time) { time = it }
                if (correcting) Field("Änderungsgrund (optional)", reason) { reason = it }
                if (stale && !writer.saving) Text(START_CHANGED, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(enabled = !writer.saving && !stale && !unchanged, onClick = {
                val note = reason
                writer.save("Arbeitsbeginn gespeichert", after = close) {
                    require(zone == ZoneId.systemDefault().id) { "Zeitzone geändert. Bitte öffne den Dialog erneut." }
                    val at = localTaskTime(selected, initialAt.takeIf { correcting })
                    workStart(at, expected, note)
                }
            }) { Text("Beginn speichern") }
        },
        dismissButton = { TextButton(onClick = close, enabled = !writer.saving) { Text("Abbrechen") } }
    )
}
