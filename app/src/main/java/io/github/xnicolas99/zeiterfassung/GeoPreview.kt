package io.github.xnicolas99.zeiterfassung

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import org.json.JSONException
import org.json.JSONObject
import org.xml.sax.SAXException
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate
import java.util.BitSet
import kotlin.math.roundToInt

private data class Preview(
    val bytes: ByteArray,
    val result: ImportPreview,
    val places: List<Workplace>,
    val mime: String
) {
    /** Changes with the file, the workplaces and every rule that decides about the visits. */
    val digest = MessageDigest.getInstance("SHA-256").run {
        update(bytes)
        digest(result.visits.joinToString("\n") { it.key }.toByteArray()).asHex()
    }
}

private fun load(ctx: Context, uri: Uri, places: List<Workplace>): Preview {
    require(uri.scheme == "content") { "Datei bitte über den Android-Dateidialog öffnen." }
    val bytes = requireNotNull(ctx.contentResolver.openInputStream(uri)) { "Datei lässt sich nicht öffnen." }.use { input ->
        val output = ByteArrayOutputStream()
        val block = ByteArray(16384)
        while (true) {
            val read = input.read(block)
            if (read < 0) break
            require(output.size() + read <= 8 * 1024 * 1024) { "Maximal 8 MiB je Datei. Bitte in kleinere Zeiträume aufteilen." }
            output.write(block, 0, read)
        }
        output.toByteArray()
    }
    val raw = String(bytes, Charsets.UTF_8)
    val result = LocationImport(places, System.currentTimeMillis()).read(raw)
    val mime = if (raw.trim().removePrefix("\uFEFF").trimStart().startsWith("<")) "application/gpx+xml" else "application/json"
    return Preview(bytes, result, places, mime)
}

private suspend fun importVisits(ctx: Context, preview: Preview, selected: Set<String>, original: Boolean): Int {
    val log = ledger(ctx)
    val history = log.rows()
    require(workplaces(history) == preview.places) { "Orte wurden geändert. Bitte Datei erneut einlesen." }
    val ids = history.map { it.id }.toSet()
    val visits = preview.result.visits.filter { it.key in selected && it.key !in ids }
    val received = System.currentTimeMillis()
    val changes = visits.map { (place, fix, end) ->
        val data = JSONObject().put("placeId", place.id).put("place", place.name)
            .put("company", place.company).put("event", "VISIT").put("received", received)
            .put("measured", fix.time).put("lat", fix.lat).put("lon", fix.lon).put("estimated", true)
            .put("uncertain", true).put("end", end)
        fix.accuracy?.let { data.put("accuracy", it) }
        Change("GEO", fix.time, data, Visit(place, fix, end).key, "Import")
    }.toMutableList()
    if (original) {
        val hash = MessageDigest.getInstance("SHA-256").digest(preview.bytes).asHex()
        val folder = attachments(ctx)
        val file = File(folder, hash)
        if (file.exists()) {
            check(file.inputStream().use { it.reportDigest() } == hash) { "Die gespeicherte Originaldatei ist beschädigt." }
        } else {
            val tmp = File.createTempFile("geo", ".part", folder)
            try {
                tmp.outputStream().use { it.write(preview.bytes); it.fd.sync() }
                check(tmp.renameTo(file)) { "Originaldatei konnte nicht gespeichert werden." }
            } finally {
                tmp.delete()
            }
        }
        val suffix = if (preview.mime == "application/json") "json" else "gpx"
        val data = JSONObject().put("sha256", hash).put("name", "Standortimport.$suffix")
            .put("mime", preview.mime).put("size",preview.bytes.size).put("link", "private-location-import")
        if ("geo-file-$hash" !in ids) changes.add(Change("FILE", received, data, "geo-file-$hash", "Import"))
    }
    if (changes.isNotEmpty()) log.revise(changes)
    return visits.size
}

@Composable
internal fun ImportPage(places: List<Workplace>, rows: List<Entry>) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<Preview?>(null) }
    // The file is read again after a restart. Thousands of visits would exceed the limit for saved state,
    // so the ticks are bits in the order of the visits and only count for exactly the same visits.
    var source by rememberSaveable { mutableStateOf<Uri?>(null) }
    var contents by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf(BitSet()) }
    var original by rememberSaveable { mutableStateOf(false) }
    var info by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var attempt by remember { mutableIntStateOf(0) }
    fun discard() {
        preview = null
        source = null
        contents = ""
    }
    suspend fun read(uri: Uri) {
        busy = true
        info = "Datei wird lokal geprüft …"
        try {
            val loaded = withContext(Dispatchers.IO) { load(ctx, uri, places) }
            if (loaded.digest != contents) {
                contents = loaded.digest
                selected = BitSet()
                original = false
                page = 0
            }
            preview = loaded
            info = ""
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            diagnose(ctx, DiagnosticEvent.GEO_IMPORT_FAILED)
            discard()
            info = when (e) {
                is JSONException -> "Ungültiges JSON. Erwartet wird ein einzelner UTF-8-Export."
                is SAXException -> "GPX ist fehlerhaft oder enthält externe Datenquellen."
                is IllegalArgumentException -> e.message ?: "Ungültige Standortdatei."
                else -> "Datei nicht lesbar. Bitte Format und Zugriffsrechte prüfen."
            }
        }
        // Not reached when cancelled. The newer attempt is still busy then.
        busy = false
    }
    // Choosing a file, even the same one again, ends an earlier attempt.
    LaunchedEffect(source, attempt) { source?.let { read(it) } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            discard()
            source = uri
            attempt++
        }
    }
    Panel("Standorte importieren") {
        Text("Timeline, Google Takeout, GPX oder GeoJSON mit Zeitstempeln. Maximal 8 MiB je Datei. Importierte Aufenthalte musst du in der Zeitachse separat als Arbeitszeit bestätigen.")
        if (places.isEmpty()) Text("Bitte zuerst einen Arbeitsort anlegen.")
        else if (!busy) Action("Standortdatei auswählen") { open.launch(arrayOf("*/*")) }
        if (info.isNotBlank()) Text(info)
        val draft = preview
        if (draft != null) {
            val result = draft.result
            val available = remember(rows, draft) {
                val known = rows.mapTo(hashSetOf()) { it.id }
                result.visits.withIndex().filter { it.value.key !in known }
            }
            Text("${available.size} neue Aufenthalte · ${result.visits.size - available.size} bereits vorhanden")
            Text("${result.samples} Einzelmessungen · ${result.invalid} ungültige Datensätze")
            if (result.visits.isEmpty()) Text("Keine sicheren Zuordnungen. Prüfe Format, Zeitangaben und Radien. Einzelmessungen müssen über mindestens zwei Minuten zusammenpassen.")
            if (available.isNotEmpty()) {
                if (available.any { it.value.fix.accuracy == null }) {
                    Text("Für manche Aufenthalte fehlt die Genauigkeit. Bitte Ort und Zeit vor der Übernahme prüfen.")
                }
                Toggle("Alle neuen Aufenthalte auswählen", selected.cardinality() == available.size) { yes ->
                    selected = BitSet().apply { if (yes) available.forEach { set(it.index) } }
                }
                available.drop(page * 10).take(10).forEach { (index, v) ->
                    Toggle("${v.place.name} · ${stamp(v.fix.time)} bis ${stamp(v.end)}", selected[index]) {
                        selected = (selected.clone() as BitSet).apply { set(index, it) }
                    }
                }
                if (page > 0) Action("Vorherige Aufenthalte") { page-- }
                if ((page + 1) * 10 < available.size) Action("Weitere Aufenthalte") { page++ }
                Toggle("Unveränderte Originaldatei mit SHA-256 aufbewahren", original) { original = it }
                if (original) Text("Das Original kann private Wege enthalten. Es bleibt dauerhaft im App-Speicher und in vollständigen verschlüsselten Sicherungen.")
                if (!selected.isEmpty && !busy) Action("${selected.cardinality()} Aufenthalte importieren") {
                    // Capture consent at the tap, never from mutable UI state on the I/O thread.
                    val ids = result.visits.filterIndexed { index, _ -> selected[index] }.mapTo(hashSetOf()) { it.key }
                    val retainOriginal = original
                    busy = true
                    scope.launch {
                        try {
                            val count = withContext(Dispatchers.IO) { importVisits(ctx, draft, ids, retainOriginal) }
                            info = "$count Aufenthalte importiert. Keine Arbeit gebucht."
                            discard()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            diagnose(ctx, DiagnosticEvent.GEO_IMPORT_FAILED)
                            info = "Import fehlgeschlagen. Prüfe Speicherplatz und lade die Vorschau erneut."
                        } finally {
                            busy = false
                        }
                    }
                }
            }
            if (!busy) Action("Vorschau verwerfen") { discard() }
        }
    }
}

internal data class Presence(val entry: Entry, val exit: Entry?, val until: Long?)

/** Pair only recorded transitions at one workplace. A missing measurement stays missing. */
internal fun presence(rows: List<Entry>, date: LocalDate): List<Presence> {
    val from = date.ms()
    val until = date.plusDays(1).ms()
    val pending = mutableMapOf<String, Entry>()
    val visits = mutableListOf<Presence>()
    rows.active().filter { it.kind == "GEO" }.sortedBy { it.at }.forEach { entry ->
        val key = entry.str("placeId")
        when (entry.str("event")) {
            "VISIT" -> visits.add(Presence(entry, null, entry.num("end")))
            "ENTER" -> pending.put(key, entry)?.let { visits.add(Presence(it, null, null)) }
            "EXIT" -> {
                val start = pending.remove(key)
                if (start != null && linkedVisit(start, entry)) {
                    visits.add(Presence(start, entry, entry.at))
                } else {
                    if (start != null) visits.add(Presence(start, null, null))
                    visits.add(Presence(entry, null, null))
                }
            }
        }
    }
    pending.values.forEach { visits.add(Presence(it, null, null)) }
    return visits.filter { it.entry.at < until && (it.until?.let { end -> end > from } ?: (it.entry.at >= from)) }
        .sortedBy { it.entry.at }
}

@Composable
fun LocationTimeline(rows: List<Entry>, date: LocalDate) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val visits = remember(rows, date) { presence(rows, date) }
    var confirm by remember(date) { mutableStateOf<Presence?>(null) }
    if (visits.isNotEmpty()) Panel("Standortereignisse") {
        Text("Alle Zeitangaben sind Schätzungen. Ein Aufenthalt allein belegt keine Arbeitszeit.")
        val pins = mutableListOf<Pin>()
        val clocks = remember(rows) { rows.clocks() }
        visits.forEach { visit ->
            val start = visit.entry
            val end = visit.until
            HorizontalDivider()
            Text(start.str("place"), style = MaterialTheme.typography.titleMedium)
            listOfNotNull(start, visit.exit).forEach { geo ->
                val event = when (geo.str("event")) {
                    "ENTER" -> "Ankunft"
                    "EXIT" -> "Verlassen"
                    else -> "Import"
                }
                Text("$event · ${stamp(geo.at)}")
                val accuracy = geo.str("accuracy").toDoubleOrNull()?.let { "± ${it.roundToInt()} m" }
                    ?: "Genauigkeit unbekannt"
                val measurement = if (geo.num("measured") > 0) "Messung ${stamp(geo.num("measured"))}" else "Messzeit fehlt"
                Text("$measurement · $accuracy\nEmpfang ${stamp(geo.num("received"))}", style = MaterialTheme.typography.bodySmall)
                if (geo.flag("uncertain") && geo.source != "Import") Text("Unsichere oder verspätete Messung")
                if (geo.flag("gapBefore")) Text("Erkennungslücke vor diesem Ereignis. Vorherigen Aufenthalt prüfen.")
                if (geo.str("lat").isNotBlank() && geo.str("lon").isNotBlank())
                    pins.add(Pin(geo.amount("lat"), geo.amount("lon"), "$event · ${stamp(geo.at)}"))
            }
            if (end == null) {
                Text("Gegenereignis fehlt. Aufenthaltsdauer unbekannt.")
            } else {
                if (start.source == "Import") Text("Bis ${stamp(end)}")
                val seconds = (end - start.at) / 1000
                if (seconds > 86_400 || (visit.exit != null && visit.exit.boot != start.boot)) {
                    Text("Langer Abstand oder Geräteneustart. Zwischen den Ereignissen können Messungen fehlen.")
                }
                Text("Geschätzter Aufenthalt · ${duration(seconds)}")
                val overlap = clocks.windowed(2).filter { it[0].kind in setOf("START", "RESUME") }
                    .sumOf { pair -> (minOf(end, pair[1].at) - maxOf(start.at, pair[0].at)).coerceAtLeast(0L) }
                val last = clocks.lastOrNull()
                val running = if (last != null && last.kind in setOf("START", "RESUME"))
                    (end - maxOf(last.at, start.at)).coerceAtLeast(0L) else 0L
                val worked = (overlap + running) / 1000
                Text("Davon Arbeitszeit ${duration(worked)} · Differenz ${duration(seconds - worked)}")
                if (worked == 0L && start.source == "Import") Action("Als mögliche Arbeitszeit prüfen") { confirm = visit }
            }
        }
        if (pins.isNotEmpty()) GeoMap(pins)
    }
    val chosen = confirm
    if (chosen != null) {
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text("Arbeitszeit bestätigen?") },
            text = { Text("${chosen.entry.str("place")}\n${stamp(chosen.entry.at)} bis ${stamp(chosen.until!!)}\n\nDamit buchst du die gesamte Anwesenheit ohne Pausen. Bei Abweichungen bitte die korrekten Zeiten im Kalender eintragen.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    scope.launch {
                        runCatching {
                            ledger(ctx).shift(chosen.entry.at, chosen.until!!, chosen.entry.str("place"),
                                chosen.entry.str("company"), source = "Import bestätigt")
                        }.onSuccess { ctx.tell("Arbeitszeit erfasst") }
                            .onFailure { ctx.tell(it.message ?: "Zeitkonflikt. Bitte im Kalender prüfen.") }
                    }
                }) { Text("Arbeitszeit erfassen") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Abbrechen") } })
    }
    if (prefs(ctx).getBoolean("privateTrack", false)) TraceTimeline(date)
}

@Composable
private fun TraceTimeline(date: LocalDate) {
    val ctx = LocalContext.current
    val points by produceState<List<PointFix>?>(null, date) {
        value = withContext(Dispatchers.IO) {
            runCatching { PrivateTrace.samples(ctx).filter { it.time in date.ms() until date.plusDays(1).ms() } }
                .onFailure { diagnose(ctx, DiagnosticEvent.GEO_TRACE_FAILED) }
                .getOrNull()
        }
    }
    Panel("Private Spur") {
        val samples = points.orEmpty()
        if (samples.isEmpty()) Text("Keine Messpunkte für diesen Tag verfügbar.")
        else {
            val limit = prefs(ctx).getInt("trackMinutes", 60) * 120_000L
            val gaps = samples.zipWithNext().count { (a, b) -> b.time - a.time > limit }
            Text("${samples.size} Messpunkte · $gaps Lücken über ${limit / 60_000} Minuten zwischen Messungen")
            Text("${stamp(samples.first().time)} bis ${stamp(samples.last().time)}")
            GeoMap(samples.map { Pin(it.lat, it.lon, stamp(it.time)) })
        }
    }
}
