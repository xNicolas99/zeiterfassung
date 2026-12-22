package io.github.xnicolas99.zeiterfassung

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters.previousOrSame

internal enum class PeriodChoice(val title: String) {
    DAY("Tag"), WEEK("Woche"), MONTH("Monat"), YEAR("Jahr"), CUSTOM("Von – bis"), ALL("Alle Daten")
}

private fun chooseFile(name: String): Intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
    addCategory(Intent.CATEGORY_OPENABLE)
    type = when (name.substringAfterLast('.')) {
        "pdf" -> "application/pdf"
        "zip" -> "application/zip"
        "json" -> "application/json"
        "csv" -> "text/csv"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        else -> "application/octet-stream"
    }
    putExtra(Intent.EXTRA_TITLE, name)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExportPage(rows: List<Entry>, date: LocalDate,
                        initialKind: ReportKind = ReportKind.COMPACT, initialPeriod: PeriodChoice = PeriodChoice.MONTH) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var kind by rememberSaveable { mutableStateOf(initialKind) }
    var period by rememberSaveable { mutableStateOf(initialPeriod) }
    var anchor by rememberSaveable { mutableStateOf(date) }
    var end by rememberSaveable { mutableStateOf(date) }
    var name by rememberSaveable { mutableStateOf("") }
    var employer by rememberSaveable { mutableStateOf("") }
    var geo by rememberSaveable { mutableStateOf(false) }
    var map by rememberSaveable { mutableStateOf(false) }
    var selection by rememberSaveable { mutableStateOf(emptySet<String>()) }
    var pending by rememberSaveable { mutableStateOf<ReportOptions?>(null) }
    var reissue by rememberSaveable { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<Entry?>(null) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    val bounds = remember(rows) {
        val dates = rows.flatMap { e ->
            listOfNotNull(e.date(), when (e.kind) {
                "LEAVE" -> e.leaveEnd()
                "GEO","TASK" -> e.num("end").takeIf { it > 0 }?.reportDate()
                else -> null
            })
        }
        val today = LocalDate.now()
        (dates.minOrNull() ?: today) to maxOf(dates.maxOrNull() ?: today, today)
    }
    val chosen = when (kind) {
        ReportKind.MONTH -> PeriodChoice.MONTH
        ReportKind.YEAR -> PeriodChoice.YEAR
        else -> period
    }
    val monday = anchor.with(previousOrSame(DayOfWeek.MONDAY))
    val (from, to) = when (chosen) {
        PeriodChoice.DAY -> anchor to anchor
        PeriodChoice.WEEK -> monday to monday.plusDays(6)
        PeriodChoice.MONTH -> anchor.withDayOfMonth(1) to anchor.withDayOfMonth(anchor.lengthOfMonth())
        PeriodChoice.YEAR -> anchor.withDayOfYear(1) to anchor.withDayOfYear(anchor.lengthOfYear())
        PeriodChoice.CUSTOM -> anchor to end
        PeriodChoice.ALL -> bounds
    }
    val documents = remember(rows, from, to) { reportAttachments(rows.active(), from, to) }
    val chosenDocuments = documents.filter { it.file.id in selection }
    val settlements = remember(rows) {
        rows.active().filter { it.kind == "FILE" && it.str("link") == "private-settlement" }.asReversed()
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { response ->
        val uri = response.data?.data
        val request = pending
        val existing = reissue
        pending = null
        reissue = null
        if (response.resultCode == Activity.RESULT_OK && uri != null) {
            busy = true
            scope.launch {
                try {
                    if (existing != null) {
                        val hash = existing
                        require(hash.matches(Regex("[a-f0-9]{64}")))
                        val file = File(attachments(context), hash)
                        withContext(Dispatchers.IO) { check(file.inputStream().use { it.reportDigest() } == hash) }
                        copyVersion(context, file, uri)
                    } else {
                        writeReport(context, checkNotNull(request).copy(now = System.currentTimeMillis()), uri)
                    }
                    notice = "Datei gespeichert"
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    notice = "Ausgabe fehlgeschlagen. Prüfe Anhänge und Speicherplatz. Am Speicherort kann eine unvollständige Datei mit lesbaren Daten liegen. Bitte prüfen und ggf. löschen."
                } finally {
                    busy = false
                }
                context.tell(notice)
            }
        }
    }

    Panel("Dokument und Format") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (choice in ReportKind.entries) {
                FilterChip(kind == choice, {
                    kind = choice
                    selection = emptySet()
                    geo = false
                    map = false
                }, { Text(choice.title) })
            }
        }
        if (kind.document) Text("PDF · DIN A4")
        if (kind.settlement) Text("Jeder Abschluss erhält eine eigene Version. Die unveränderte PDF bleibt zusätzlich in der App gespeichert.")
    }

    Panel("Zeitraum") {
        if (!kind.settlement) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (choice in PeriodChoice.entries) FilterChip(period == choice, {
                    period = choice
                    selection = emptySet()
                }, { Text(choice.title) })
            }
        }
        if (chosen != PeriodChoice.ALL) DateField(if (chosen == PeriodChoice.CUSTOM) "Von" else "Bezugsdatum", anchor) {
            anchor = it
            if (end < it) end = it
            selection = emptySet()
        }
        if (chosen == PeriodChoice.CUSTOM) DateField("Bis einschließlich", end) {
            end = it
            selection = emptySet()
        }
        Text(if (to < from) "Das Enddatum liegt vor dem Beginn." else "${from.format(germanDate)} – ${to.format(germanDate)}")
        if (kind == ReportKind.VACATION) Text("Anspruch und Verbrauch je vollem Kalenderjahr, Antragsverlauf im gewählten Zeitraum.")
        if (kind.document || kind.detailed) {
            Field("Name (optional)", name) { name = it }
            Field("Arbeitgeber (optional)", employer) { employer = it }
            Text("Angaben für den Dokumentkopf. Die Auswahl umfasst alle Unternehmen.")
        }
    }

    if (kind.detailed) {
        Panel("Inhalt und Datenschutz") {
            Text("Enthält auch Notizen und die Änderungshistorie betroffener Einträge. Ortsnamen aus Buchungen bleiben sichtbar. Standortmessungen nur auf Wunsch.")
            Hint("Schichten über Mitternacht enthalten auch die zugehörigen Buchungen außerhalb des Zeitraums.")
            Toggle("Arbeitsbezogene Standortereignisse", geo) { geo = it }
            if (geo && kind != ReportKind.JSON) Toggle("Koordinatenskizze im PDF", map) { map = it }
            if (kind == ReportKind.ARCHIVE) {
                Text("Das signierte ZIP enthält PDF, JSON, CSV und nur ausdrücklich gewählte Anhänge.")
                val fingerprint by produceState<String?>(null) {
                    value = withContext(Dispatchers.IO) {
                        runCatching { signerFingerprint() }.getOrNull()
                    }
                }
                fingerprint?.let { Hint("SHA-256 des Signaturschlüssels auf diesem Gerät\n$it") }
                for (document in documents) {
                    val file = document.file
                    Toggle(document.label, file.id in selection) {
                        selection = if (it) selection + file.id else selection - file.id
                    }
                    TextButton({ preview = file }) { Text("Vorschau · Nr. ${file.seq}") }
                }
            }
        }
    }

    Panel("Datei erstellen") {
        if (kind == ReportKind.ARCHIVE) {
            Text("Im ZIP enthalten · PDF, JSON, CSV und Signatur")
            Text(if (geo) "Mit Standortereignissen" else "Ohne Standortereignisse")
            Text("Ausgewählte Anhänge · ${chosenDocuments.size}")
            chosenDocuments.forEach { Text(it.label) }
        }
        Text("Exporte sind unverschlüsselt. Wähle einen geschützten Speicherort.")
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (notice.isNotBlank()) Text(notice)
        Button(
            enabled = !busy && from <= to && chosenDocuments.size == selection.size, modifier = Modifier.fillMaxWidth(),
            onClick = {
                val options = ReportOptions(kind, from, to, name, employer, geo, map, selection)
                pending = options
                reissue = null
                save.launch(chooseFile(options.filename))
            }
        ) { Text("${kind.extension.uppercase()} speichern") }
    }
    if (settlements.isNotEmpty()) Panel("Abschlussstände") {
        var count by remember { mutableIntStateOf(5) }
        settlements.take(count).forEach { version ->
            val toDate = version.str("to").takeIf { it.isNotBlank() }?.let(LocalDate::parse) ?: version.date()
            Text("${version.str("report")} · ${toDate.format(germanDate)}")
            Text("Stand ${stamp(version.recorded)} · Nr. ${version.seq}")
            Action("Original erneut speichern") {
                if (!busy) {
                    pending = null
                    reissue = version.str("sha256")
                    save.launch(chooseFile(version.str("name")))
                }
            }
        }
        if (settlements.size > count) Action("Ältere Stände anzeigen") { count += 10 }
    }
    preview?.let { AttachmentPreview(it) { preview = null } }
}
