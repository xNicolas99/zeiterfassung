package io.github.xnicolas99.zeiterfassung

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate

private const val ATTACHMENT_LIMIT = 64L * 1024 * 1024
private val allowedTypes = arrayOf(
    "application/pdf", "image/jpeg", "image/png", "image/webp", "image/heic", "image/heif",
    "text/plain", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/vnd.oasis.opendocument.text", "application/vnd.oasis.opendocument.spreadsheet"
)

internal fun displayFilename(value: String): String = value.substringAfterLast('/').substringAfterLast('\\')
    .filterNot { it.isISOControl() || it.category == CharCategory.FORMAT }
    .trim().trim('.').take(180).ifEmpty { "Dokument" }

internal suspend fun importDocument(context: Context, uri: Uri, date: LocalDate, link: String) {
    require(uri.scheme == "content" && !link.startsWith("private-"))
    val resolver = context.contentResolver
    val mime = resolver.getType(uri)
    require(mime in allowedTypes) { "Dieses Dateiformat wird nicht unterstützt." }
    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    }.orEmpty()
    val folder = attachments(context)
    val temporary = File.createTempFile("inbox", ".part", folder)
    try {
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        checkNotNull(resolver.openInputStream(uri)).use { input ->
            temporary.outputStream().use { out ->
                val block = ByteArray(65536)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(block)
                    if (n < 0) break
                    size += n
                    require(size <= ATTACHMENT_LIMIT) { "Die Datei ist größer als 64 MiB." }
                    digest.update(block, 0, n)
                    out.write(block, 0, n)
                }
                out.fd.sync()
            }
        }
        require(size > 0) { "Die Datei ist leer." }
        val hash = digest.digest().asHex()
        val target = File(folder, hash)
        if (target.exists()) check(target.inputStream().use { it.reportDigest() } == hash)
        else check(temporary.renameTo(target))
        val data = JSONObject().put("sha256", hash).put("name", displayFilename(name))
            .put("date", date.toString()).put("mime", mime).put("size", size).put("link", link)
        ledger(context).put("FILE", date.ms(), data, source = "Import")
    } finally {
        temporary.delete()
    }
}

private fun checkedFile(context: Context, entry: Entry): File {
    require(entry.kind == "FILE" && !entry.str("link").startsWith("private-"))
    val hash = entry.str("sha256")
    require(hash.matches(Regex("[a-f0-9]{64}")))
    val file = File(attachments(context), hash)
    check(file.inputStream().use { it.reportDigest() } == hash)
    return file
}

@Composable
fun Attach(rows: List<Entry>, date: LocalDate, link: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf<Entry?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Entry?>(null) }
    val files = remember(rows, date, link) {
        rows.active().filter {
            it.kind == "FILE" && it.str("link") == link &&
                (link.isNotEmpty() || it.date() == date) && !link.startsWith("private-")
        }
    }

    fun perform(failure: String, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                context.tell(failure)
            } finally { busy = false }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) perform("Import fehlgeschlagen. Dateityp, Größe und freien Speicher prüfen.") {
            withContext(Dispatchers.IO) { importDocument(context, uri, date, link) }
            context.tell("Anhang importiert")
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { response ->
        val file = selected
        selected = null
        val uri = response.data?.data
        if (file != null && uri != null && response.resultCode == Activity.RESULT_OK) {
            perform("Prüfung oder Kopieren fehlgeschlagen") {
                withContext(Dispatchers.IO) { copyVersion(context, checkedFile(context, file), uri) }
                context.tell("Kopie geprüft")
            }
        }
    }
    Hint("Nur zulässige eigene Dateien bis 64 MiB. Originale bleiben auch in verschlüsselten Sicherungen erhalten.")
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    Action("Dokument oder Foto hinzufügen") { if (!busy) picker.launch(allowedTypes) }
    for (file in files) {
        val name = displayFilename(file.str("name"))
        val mime = file.str("mime")
        HorizontalDivider()
        Text(name)
        Hint("Importiert ${stamp(file.recorded)}\nSHA-256 · ${file.str("sha256")}")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                enabled = !busy && mime in allowedTypes,
                onClick = { confirm = file }
            ) { Text("Öffnen") }
            TextButton(
                enabled = !busy && mime in allowedTypes,
                onClick = {
                    selected = file
                    save.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = mime
                        putExtra(Intent.EXTRA_TITLE, name)
                    })
                }
            ) { Text("Kopie speichern") }
        }
    }
    confirm?.let { file ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("In anderer App öffnen?") },
            text = { Text("Die ausgewählte App darf diese Datei lesen und kann eine Kopie behalten.") },
            dismissButton = { TextButton({ confirm = null }) { Text("Abbrechen") } },
            confirmButton = {
                TextButton({
                    confirm = null
                    perform("Datei nicht verfügbar oder Integritätsprüfung fehlgeschlagen") {
                        val target = withContext(Dispatchers.IO) { checkedFile(context, file) }
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.attachments", target,
                            displayFilename(file.str("name")))
                        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, file.str("mime"))
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        context.startActivity(Intent.createChooser(intent, "Anhang öffnen"))
                    }
                }) { Text("App wählen") }
            }
        )
    }
}

internal fun noteSections(rows: List<Entry>, date: LocalDate): Map<String, String> {
    val clocks = rows.clocks()
    val result = linkedMapOf("" to "Ganzer Tag")
    var start: Entry? = null
    fun include(begin: Entry, end: Entry?) {
        if (begin.at >= date.plusDays(1).ms() || (end?.at ?: System.currentTimeMillis()) <= date.ms()) return
        result[begin.id] = "${stamp(begin.at)} – ${end?.let { stamp(it.at) } ?: "offen"} · Nr. ${begin.seq}"
    }
    for (row in clocks) {
        if (row.kind == "START") start = row
        if (row.kind == "END") {
            start?.let { include(it, row) }
            start = null
        }
    }
    start?.let { include(it, null) }
    return result
}

@Composable
fun NotesPage(rows: List<Entry>, date: LocalDate) {
    var day by remember(date) { mutableStateOf(date) }
    var edit by remember(day) { mutableStateOf<Entry?>(null) }
    var body by remember(day) { mutableStateOf("") }
    var reason by remember(day) { mutableStateOf("") }
    var section by remember(day) { mutableStateOf("") }
    var cancel by remember(day) { mutableStateOf<Entry?>(null) }
    val sections = remember(rows, day) { noteSections(rows, day) }
    val notes = remember(rows, day) { rows.active().filter { it.kind == "NOTE" && it.date() == day } }
    val writer = rememberWriter()
    fun reset() {
        edit = null
        body = ""
        reason = ""
        section = ""
    }
    Panel(if (edit == null) "Neue Notiz" else "Notiz korrigieren") {
        DateField("Arbeitstag", day) { day = it }
        Choice("Zuordnung", sections[section] ?: "Früherer Abschnitt", sections.values.toList()) { choice ->
            section = sections.entries.first { it.value == choice }.key
        }
        Field("Tätigkeit, Ticket oder Besonderheit", body) { body = it.take(16000) }
        if (edit != null) Field("Änderungsgrund (optional)", reason) { reason = it }
        Hint("Alle Fassungen bleiben erhalten. Keine vertraulichen Daten ohne Erlaubnis übernehmen.")
        Button(
            enabled = body.isNotBlank() && !writer.saving, modifier = Modifier.fillMaxWidth(),
            onClick = {
                val editing = edit
                val payload = JSONObject().put("text", body.trim()).put("date", day.toString())
                    .put("section", section).put("sectionLabel", sections[section] ?: editing?.str("sectionLabel"))
                val change = if (editing == null) Change("NOTE", day.ms(), payload)
                else Change("NOTE", editing.at, payload, editing.id, "Korrektur", reason, expected = editing.seq)
                writer.save(after = { reset() }) { revise(listOf(change)) }
            }
        ) { Text("Notiz speichern") }
        if (edit != null) Action("Bearbeitung abbrechen") { reset() }
    }

    for (note in notes.asReversed()) {
        Panel(note.str("sectionLabel").ifEmpty { "Tagesnotiz" }) {
            Text(note.str("text"))
            Hint("${stamp(note.recorded)} · ${note.source}")
            Row {
                TextButton({
                    edit = note
                    body = note.str("text")
                    reason = ""
                    section = note.str("section")
                }) { Text("Bearbeiten") }
                TextButton({ cancel = note }) { Text("Stornieren") }
            }
        }
    }
    Panel("Anhänge zum Arbeitstag") { Attach(rows, day, "") }
    cancel?.let { note ->
        AlertDialog(
            onDismissRequest = { cancel = null }, title = { Text("Notiz stornieren?") },
            text = { Text("Die ursprüngliche Fassung bleibt in der Änderungshistorie erhalten.") },
            dismissButton = { TextButton({ cancel = null }) { Text("Abbrechen") } },
            confirmButton = {
                TextButton({
                    cancel = null
                    writer.save("Storniert", after = { if (edit?.id == note.id) reset() }) {
                        revise(listOf(Change("NOTE", note.at, JSONObject(note.payload), note.id,
                            "Storno", deleted = true, expected = note.seq)))
                    }
                }) { Text("Stornieren") }
            }
        )
    }
}
