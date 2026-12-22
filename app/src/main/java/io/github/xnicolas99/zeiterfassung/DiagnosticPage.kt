package io.github.xnicolas99.zeiterfassung

import android.app.Activity
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate

private const val ALL_AREAS = "Alle Bereiche"
private enum class LogConfirmation { CLEAR, DISABLE }

// Only enum metadata and timestamps from the captured list enter this file.
private fun diagnosticText(lines: List<DiagnosticLine>) = buildString {
    appendLine("WorkLog · Diagnoseprotokoll")
    appendLine("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · Android API ${Build.VERSION.SDK_INT}")
    appendLine()
    appendLine("Zeitpunkt (UTC) | Bereich | Code | Meldung")
    for ((time, event) in lines) {
        appendLine("${Instant.ofEpochMilli(time)} | ${event.area} | ${event.name} | ${event.label}")
    }
}

@Composable
fun DiagnosticPage(go: (String) -> Unit) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(diagnosticsEnabled(context)) }
    var lines by remember { mutableStateOf(emptyList<DiagnosticLine>()) }
    var confirm by remember { mutableStateOf<LogConfirmation?>(null) }
    var area by remember(enabled) { mutableStateOf(ALL_AREAS) }
    var limit by remember(area, enabled) { mutableIntStateOf(15) }
    fun reload() {
        enabled = diagnosticsEnabled(context)
        lines = if (enabled) diagnostics(context) else emptyList()
    }
    LifecycleResumeEffect(Unit) {
        reload()
        onPauseOrDispose { }
    }

    Panel("Technische Meldungen") {
        Text("Hilft bei Problemen mit Arbeitsorten, Updates und Sicherungen. WorkLog speichert nur Zeitpunkt und Ereignistyp auf diesem Gerät.")
        Hint("Bis zu 150 Meldungen aus den letzten sieben Tagen. Zeitpunkte können deinen Tagesablauf verraten. Kein automatischer Versand und keine Aufnahme in Datensicherungen.")
        Toggle("Diagnoseprotokoll aktivieren", enabled) { on ->
            if (on) {
                setDiagnosticsEnabled(context, true)
                diagnose(context, DiagnosticEvent.ENABLED)
                reload()
                if (!enabled) context.tell("Das Protokoll konnte nicht aktiviert werden.")
            } else confirm = LogConfirmation.DISABLE
        }
        if (enabled) Hint("Beim Ausschalten werden alle lokalen Diagnosemeldungen gelöscht.")
    }

    if (enabled) {
        LocationCheck(go) {
            area = "Standort"
            reload()
        }
        val areas = remember { listOf(ALL_AREAS) + DiagnosticEvent.entries.map { it.area }.distinct().sorted() }
        val filtered = remember(lines, area) {
            if (area == ALL_AREAS) lines else lines.filter { it.event.area == area }
        }
        Panel("Verlauf · ${filtered.size} von ${lines.size}") {
            Choice("Bereich", area, areas) { area = it }
            Action("Aktualisieren") { reload() }
            if (filtered.isEmpty()) {
                Hint(if (lines.isEmpty()) "Noch keine Meldungen." else "Keine Meldungen für diesen Bereich.")
            } else {
                Hint("Neueste zuerst · Ortszeit")
                for (line in filtered.take(limit)) {
                    HorizontalDivider()
                    Hint("${stamp(line.time)} · ${line.event.area}")
                    Text(line.event.label)
                }
                if (filtered.size > limit) Action("Ältere Meldungen anzeigen") { limit += 15 }
            }
        }
        if (filtered.isNotEmpty()) DiagnosticExport(filtered, area)
        if (lines.isNotEmpty()) {
            TextButton(
                onClick = { confirm = LogConfirmation.CLEAR },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Gesamtes Protokoll löschen", color = MaterialTheme.colorScheme.error) }
        }
    }

    confirm?.let { choice ->
        val disable = choice == LogConfirmation.DISABLE
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (disable) "Ausschalten und löschen?" else "Gesamtes Protokoll löschen?") },
            text = {
                Text("Alle lokalen Diagnosemeldungen aus sämtlichen Bereichen werden gelöscht. " +
                    (if (disable) "Die Aufzeichnung endet. " else "Die Aufzeichnung bleibt aktiv. ") +
                    "Zeitbuchungen und bereits gespeicherte Textdateien bleiben erhalten.")
            },
            dismissButton = { TextButton({ confirm = null }) { Text("Abbrechen") } },
            confirmButton = {
                TextButton({
                    confirm = null
                    if (disable) setDiagnosticsEnabled(context, false) else clearDiagnostics(context)
                    reload()
                    if (disable && enabled) context.tell("Das Protokoll konnte nicht ausgeschaltet werden.")
                }) { Text(if (disable) "Ausschalten und löschen" else "Alle Meldungen löschen") }
            }
        )
    }
}

@Composable
private fun LocationCheck(go: (String) -> Unit, onResult: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    Panel("Standort prüfen") {
        Hint("Der Test fragt einmalig über Google Play-Dienste den Standort ab, sofern bereits erlaubt. WorkLog zeichnet dabei weder Koordinaten noch Arbeitszeit auf.")
        OutlinedButton(
            enabled = !checking, modifier = Modifier.fillMaxWidth(),
            onClick = {
                checking = true
                result = ""
                scope.launch {
                    try {
                        result = if (currentFix(context, background = false) != null)
                            "Standort verfügbar." else "Kein gültiger Messwert. Prüfe die Meldungen unten."
                        onResult()
                    } finally {
                        checking = false
                    }
                }
            }
        ) { Text(if (checking) "Prüfung läuft …" else "Standort einmal testen") }
        if (result.isNotEmpty()) Text(result)
        Link("Arbeitsorte und Berechtigungen", Icons.Rounded.LocationOn) { go("Standorte") }
    }
}

@Composable
private fun DiagnosticExport(filtered: List<DiagnosticLine>, area: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Never persist the snapshot in a saved state bundle. Do not silently substitute
    // a new list if the system recreates the Activity while the picker is open.
    var pending by remember { mutableStateOf<List<DiagnosticLine>?>(null) }
    var saving by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { response ->
        val snapshot = pending
        pending = null
        val uri = response.data?.data
        if (response.resultCode == Activity.RESULT_OK && uri != null) {
            if (snapshot == null || !diagnosticsEnabled(context)) {
                context.tell("Bitte die Auswahl prüfen und den Export erneut starten.")
            } else {
                saving = true
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            require(uri.scheme == "content")
                            require(uri.authority?.substringAfterLast('@') != "${context.packageName}.attachments")
                            checkNotNull(context.contentResolver.openOutputStream(uri, "wt"))
                                .bufferedWriter(Charsets.UTF_8).use { it.write(diagnosticText(snapshot)) }
                        }
                        context.tell("Diagnoseprotokoll gespeichert")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        context.tell("Datei konnte nicht gespeichert werden. Speicherort und Zugriffsrechte prüfen.")
                    } finally {
                        saving = false
                    }
                }
            }
        }
    }

    Panel("Als Textdatei speichern") {
        val count = if (filtered.size == 1) "1 Meldung" else "${filtered.size} Meldungen"
        Text("$area · $count einschließlich aller eingeklappten Einträge dieses Filters")
        Hint("Die unverschlüsselte TXT-Datei enthält App-Version, Android-API, UTC-Zeitpunkte, Bereiche, Codes und Meldungen. Wähle einen geschützten Ordner und prüfe die Datei vor dem Teilen.")
        Button(
            enabled = pending == null && !saving, modifier = Modifier.fillMaxWidth(),
            onClick = {
                pending = filtered.toList()
                try {
                    picker.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "text/plain"
                        putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                        putExtra(Intent.EXTRA_TITLE, "WorkLog-Diagnose-${LocalDate.now()}.txt")
                    })
                } catch (_: Exception) {
                    pending = null
                    context.tell("Dateiauswahl derzeit nicht verfügbar.")
                }
            }
        ) { Text(if (saving) "Datei wird gespeichert …" else "Auswahl als TXT speichern") }
    }
}
