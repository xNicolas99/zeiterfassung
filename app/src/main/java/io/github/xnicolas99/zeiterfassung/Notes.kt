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
import androidx.compose.runtime.saveable.rememberSaveable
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
    .trim().trim('.').limitUtf16(180).ifEmpty { "Dokument" }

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

internal fun checkedFile(context: Context, entry: Entry): File {
    require(entry.kind == "FILE" && !entry.str("link").startsWith("private-"))
    val hash = entry.str("sha256")
    require(hash.matches(Regex("[a-f0-9]{64}")))
    val file = File(attachments(context), hash)
    check(file.inputStream().use { it.reportDigest() } == hash)
    return file
}

/** Hides a wrongly assigned document. The file and its first entry stay in the journal and in backups. */
internal fun cancelDocument(file: Entry) = Change("FILE", file.at, JSONObject(file.payload), file.id,
    "Storno", "Anhang storniert", deleted = true, expected = file.seq)

/** Call only after explicit consent to share with an external viewer. */
internal suspend fun openDocument(context: Context, file: Entry) {
    require(file.str("mime") in allowedTypes)
    val target = withContext(Dispatchers.IO) { checkedFile(context, file) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.attachments", target,
        displayFilename(file.str("name")))
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, file.str("mime"))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, "Anhang öffnen"))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Attach(rows: List<Entry>, date: LocalDate, link: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by rememberSaveable { mutableStateOf<Long?>(null) }
    var importDay by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var importLink by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Entry?>(null) }
    var cancel by remember { mutableStateOf<Entry?>(null) }
    val writer = rememberWriter()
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
        val target = importDay
        val relation = importLink
        importDay = null
        importLink = null
        if (uri != null) perform("Import fehlgeschlagen. Dateityp, Größe und freien Speicher prüfen.") {
            require(target != null && relation != null && relation == link)
            withContext(Dispatchers.IO) { importDocument(context, uri, target, relation) }
            context.tell("Anhang importiert")
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { response ->
        val seq = selected
        selected = null
        val uri = response.data?.data
        if (uri != null && response.resultCode == Activity.RESULT_OK) {
            perform("Kopieren fehlgeschlagen. Bitte unvollständige Kopie am Ziel löschen.") {
                withContext(Dispatchers.IO) {
                    val file = ledger(context).rows().active().single { it.seq == seq && it.str("link") == link }
                    copyVersion(context, checkedFile(context, file), uri)
                }
                context.tell("Kopie geprüft")
            }
        }
    }
    Hint("Nur zulässige eigene Dateien bis 64 MiB. Originale bleiben auch nach einem Storno und in verschlüsselten Sicherungen erhalten.")
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    Action("Dokument oder Foto hinzufügen") {
        if (!busy) {
            importDay = date
            importLink = link
            picker.launch(allowedTypes)
        }
    }
    for (file in files) {
        val name = displayFilename(file.str("name"))
        val mime = file.str("mime")
        HorizontalDivider()
        Text(name)
        Hint("Importiert ${stamp(file.recorded)}\nSHA-256 · ${file.str("sha256")}")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                enabled = !busy && mime in allowedTypes,
                onClick = { confirm = file }
            ) { Text("Öffnen") }
            TextButton(
                enabled = !busy && mime in allowedTypes,
                onClick = {
                    selected = file.seq
                    save.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = mime
                        putExtra(Intent.EXTRA_TITLE, name)
                    })
                }
            ) { Text("Kopie speichern") }
            TextButton(enabled = !busy && !writer.saving, onClick = { cancel = file }) { Text("Stornieren") }
        }
    }
    cancel?.let { file ->
        AlertDialog(
            onDismissRequest = { cancel = null }, title = { Text("Anhang stornieren?") },
            text = { Text("„${displayFilename(file.str("name"))}“ verschwindet aus Listen und neuen Berichten. Die Datei bleibt im App-Speicher, im Journal und in Sicherungen erhalten.") },
            dismissButton = { TextButton({ cancel = null }) { Text("Abbrechen") } },
            confirmButton = {
                TextButton({
                    cancel = null
                    writer.save("Storniert") { revise(listOf(cancelDocument(file))) }
                }) { Text("Stornieren") }
            }
        )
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
                        openDocument(context,file)
                    }
                }) { Text("App wählen") }
            }
        )
    }
}

internal fun noteSections(rows: List<Entry>, date: LocalDate?): Map<String, String> {
    val clocks = rows.clocks()
    val result = linkedMapOf("" to "Ganzer Tag")
    var start: Entry? = null
    fun include(begin: Entry, end: Entry?) {
        if (date != null && (begin.at >= date.plusDays(1).ms() ||
                (end?.at ?: System.currentTimeMillis()) <= date.ms())) return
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

class NoteGuard {
    internal var changed = false
    internal var pending by mutableStateOf<(() -> Unit)?>(null)

    fun leave(action: () -> Unit) {
        if (changed) pending = action else action()
    }
}

internal fun noteTitle(note: Entry, sections: Map<String, String>): String {
    val id = note.str("section")
    if (id.isEmpty()) return "Tagesnotiz"
    return sections[id] ?: "Früherer Abschnitt · ${note.str("sectionLabel")}"
}

@Composable
fun NotesPage(rows: List<Entry>, date: LocalDate, guard: NoteGuard = remember { NoteGuard() }) {
    var day by rememberSaveable(date) { mutableStateOf(date) }
    var editingSeq by rememberSaveable(day) { mutableStateOf<Long?>(null) }
    val edit = rows.firstOrNull { it.seq == editingSeq && it.kind == "NOTE" }
    var body by rememberSaveable(day) { mutableStateOf("") }
    var reason by rememberSaveable(day) { mutableStateOf("") }
    var section by rememberSaveable(day) { mutableStateOf("") }
    var cancel by remember(day) { mutableStateOf<Entry?>(null) }
    val sections = remember(rows, day) { noteSections(rows, day) }
    val notes = remember(rows, day) { rows.active().filter { it.kind == "NOTE" && it.date() == day } }
    val labels = remember(rows, day) {
        // A correction may move a referenced shift outside the note's original day.
        if (notes.any { it.str("section") !in sections }) noteSections(rows,null) else sections
    }
    val writer = rememberWriter()
    val dirty = body != edit?.str("text").orEmpty() || reason.isNotEmpty() ||
        section != edit?.str("section").orEmpty()
    SideEffect { guard.changed = dirty }
    DisposableEffect(guard) {
        onDispose { guard.changed = false; guard.pending = null }
    }
    fun reset() {
        editingSeq = null
        body = ""
        reason = ""
        section = ""
    }
    guard.pending?.let { action ->
        AlertDialog(
            onDismissRequest = { guard.pending = null },
            title = { Text("Entwurf verwerfen?") },
            text = { Text("Die Änderungen an deiner Notiz wurden noch nicht gespeichert.") },
            dismissButton = { TextButton({ guard.pending = null }) { Text("Weiter bearbeiten") } },
            confirmButton = { TextButton({
                guard.pending = null
                reset()
                guard.changed = false
                action()
            }) { Text("Verwerfen") } }
        )
    }
    Panel(if (editingSeq == null) "Neue Notiz" else "Notiz korrigieren") {
        DateField("Arbeitstag", day) { next -> if (next != day) guard.leave { day = next } }
        Choice("Zuordnung", labels[section] ?: "Früherer Abschnitt", sections.values.toList()) { choice ->
            section = sections.entries.first { it.value == choice }.key
        }
        Field("Tätigkeit, Ticket oder Besonderheit", body) { body = it.limitUtf16(16000) }
        if (edit != null) Field("Änderungsgrund (optional)", reason) { reason = it }
        Hint("Alle Fassungen bleiben erhalten. Keine vertraulichen Daten ohne Erlaubnis übernehmen.")
        Button(
            enabled = body.isNotBlank() && !writer.saving && (editingSeq == null || edit != null),
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                val editing = edit
                val payload = JSONObject().put("text", body.trim()).put("date", day.toString())
                    .put("section", section).put("sectionLabel", labels[section] ?: editing?.str("sectionLabel"))
                val change = if (editing == null) Change("NOTE", day.ms(), payload)
                else Change("NOTE", editing.at, payload, editing.id, "Korrektur", reason, expected = editing.seq)
                writer.save(after = { reset() }) { revise(listOf(change)) }
            }
        ) { Text("Notiz speichern") }
        if (edit != null) Action("Bearbeitung abbrechen") { guard.leave { reset() } }
    }

    for (note in notes.asReversed()) {
        Panel(noteTitle(note, labels)) {
            Text(note.str("text"))
            Hint("${stamp(note.recorded)} · ${note.source}")
            Row {
                TextButton({
                    guard.leave {
                        editingSeq = note.seq
                        body = note.str("text")
                        reason = ""
                        section = note.str("section")
                    }
                }) { Text("Bearbeiten") }
                TextButton({
                    if (note.id == edit?.id) guard.leave { cancel = note } else cancel = note
                }) { Text("Stornieren") }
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
