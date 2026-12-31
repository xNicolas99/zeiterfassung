package io.github.xnicolas99.zeiterfassung

import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.math.RoundingMode
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal enum class ReportKind(val title: String, val extension: String = "pdf") {
    COMPACT("Arbeitszeitnachweis"),
    DETAILS("Dokumentation"),
    VACATION("Urlaubsnachweis"),
    OVERTIME("Überstundenkonto"),
    TASKS("Tätigkeitsnachweis"),
    MONTH("Monatsabschluss"),
    YEAR("Jahresabschluss"),
    CSV("Tageswerte · CSV", "csv"),
    EXCEL("Tageswerte · Excel", "xlsx"),
    JSON("Dokumentation · JSON", "json"),
    ARCHIVE("Signiertes Archiv", "zip");

    val detailed get() = this == DETAILS || this == JSON || this == ARCHIVE
    val settlement get() = this == MONTH || this == YEAR
    val document get() = extension == "pdf"
}

internal data class ReportOptions(
    val kind: ReportKind, val from: LocalDate, val to: LocalDate,
    val name: String = "", val employer: String = "",
    val geo: Boolean = false, val map: Boolean = false,
    val selected: Set<String> = emptySet(), val now: Long = System.currentTimeMillis()
) : java.io.Serializable {
    val filename: String get() = "WorkLog-${kind.name}-$from-${to}_$now.${kind.extension}"
}

internal fun Long.reportDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate()
internal fun Long?.reportTime(): String = this?.let {
    DateTimeFormatter.ofPattern("HH:mm:ss").format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))
} ?: "–"

internal fun List<Entry>.leaveHistory(from: LocalDate, to: LocalDate): List<Entry> {
    val affected = filter { it.kind == "LEAVE" && it.date() <= to && it.leaveEnd() >= from }
        .mapTo(hashSetOf()) { it.id }
    return filter { it.kind == "LEAVE" && it.id in affected }
}

internal data class ReportAttachment(val file: Entry, val leave: Entry?) {
    val assignment: String get() = if (leave != null)
        "Urlaub ${leave.date().format(germanDate)} – ${leave.leaveEnd().format(germanDate)} · ${leave.str("state")} · Nr. ${leave.seq}"
    else "Arbeitstag ${file.date().format(germanDate)}"
    val label: String get() = "${file.str("name")} · ${file.num("size")} Byte\n$assignment · Anhang Nr. ${file.seq}"
}

internal fun reportAttachments(current: List<Entry>, from: LocalDate, to: LocalDate): List<ReportAttachment> {
    val requests = current.filter { it.kind == "LEAVE" }.associateBy { it.id }
    return current.mapNotNull { file ->
        if (file.kind != "FILE" || file.deleted) return@mapNotNull null
        val link = file.str("link")
        if (link.startsWith("private-")) return@mapNotNull null
        val request = requests[link]
        val visible = if (request != null) request.date() <= to && request.leaveEnd() >= from
            else link.isBlank() && file.date() in from..to
        if (visible) ReportAttachment(file, request) else null
    }
}

internal data class ReportShift(
    val events: List<Entry>, val from: Long, val until: Long, val netMs: Long
) {
    val start get() = events.first().at
    val end get() = events.last().takeIf { it.kind == "END" }?.at
}

// Keep each overlapping shift intact for the timeline, but count only the selected interval.
private fun shiftContext(rows: List<Entry>, from: Long, until: Long, now: Long): List<ReportShift> {
    val result = mutableListOf<ReportShift>()
    val shift = mutableListOf<Entry>()
    fun include() {
        if (shift.isEmpty()) return
        val left = maxOf(from, shift.first().at)
        val right = minOf(until, shift.last().takeIf { it.kind == "END" }?.at ?: now)
        if (right <= left) return
        val net = shift.indices.sumOf { i ->
            val e = shift[i]
            if (e.kind == "START" || e.kind == "RESUME")
                (minOf(shift.getOrNull(i+1)?.at ?: now, right) - maxOf(e.at, left)).coerceAtLeast(0L)
            else 0L
        }
        result += ReportShift(shift.toList(), left, right, net)
    }
    for (event in rows.clocks()) {
        shift += event
        if (event.kind == "END") {
            include()
            shift.clear()
        }
    }
    include()
    return result
}

private val reportKinds = setOf(
    "TIME", "ACCOUNT", "START", "PAUSE", "RESUME", "END", "NOTE", "TASK", "LEAVE", "ABSENCE", "ENTITLEMENT", "ADJUST", "MODEL"
)

internal class Report(val all: List<Entry>, val options: ReportOptions) {
    init {
        require(options.from <= options.to && verifyChain(all))
    }
    val startMs = options.from.ms()
    val untilMs = options.to.plusDays(1).ms()
    val current = all.active()
    val days: List<Day> = days(all, options.from, options.to, options.now)
    val documents = if (options.kind == ReportKind.ARCHIVE)
        reportAttachments(current, options.from, options.to).filter { it.file.id in options.selected }
        else emptyList()
    val files = documents.map { it.file }
    val changes = current.filter { it.kind == "ADJUST" && it.date() in options.from..options.to }
        .sortedBy { it.date() }
    val shifts by lazy { shiftContext(all, startMs, untilMs, options.now) }
    fun contextOnly(e: Entry) = e.kind in clockKinds && e.at !in startMs until untilMs

    private fun relevant(e: Entry): Boolean = when (e.kind) {
        "LEAVE" -> e.date() <= options.to && e.leaveEnd() >= options.from
        "TASK" -> e.at < untilMs && (e.num("end").takeIf { it > 0L } ?: options.now) > startMs
        "GEO" -> e.at < untilMs && (e.at >= startMs ||
            (e.str("event") == "VISIT" && e.num("end") > startMs))
        else -> e.date() in options.from..options.to
    }

    val tasks = current.filter { it.kind == "TASK" && relevant(it) }.sortedBy { it.at }
    val locations = current.filter {
        options.kind.detailed && options.geo && it.kind == "GEO" && relevant(it)
    }.sortedBy { it.at }
    val history: List<Entry> by lazy {
        val allowed = all.filter { it.kind in reportKinds || (options.geo && it.kind == "GEO") }
        val ids = allowed.filter { relevant(it) }.mapTo(mutableSetOf()) { it.id }
        for (shift in shifts) shift.events.mapTo(ids) { it.id }
        if (options.kind.detailed) allowed.filter { it.id in ids } else emptyList()
    }

    fun json(): JSONObject = JSONObject()
        .put("schemaVersion", 1)
        .put("type", "Private Arbeitszeitdokumentation")
        .put("created", options.now)
        .put("from", options.from.toString()).put("to", options.to.toString())
        .put("zone", ZoneId.systemDefault().id).put("name", options.name).put("employer", options.employer)
        .put("chainHead", all.lastOrNull()?.hash.orEmpty())
        .put("days", JSONArray().apply {
            for (d in days) put(JSONObject().apply {
                put("date", d.date.toString())
                put("start", d.start ?: JSONObject.NULL)
                put("end", d.end ?: JSONObject.NULL)
                put("grossSeconds", d.gross)
                put("pauseSeconds", d.pause)
                put("netSeconds", d.net)
                put("targetSeconds", d.target)
                put("creditSeconds", d.credit)
                put("adjustmentSeconds", d.adjustment)
                put("deltaSeconds", d.delta)
                put("type", d.type)
                put("holiday", d.holiday)
            })
        })
        .put("events", JSONArray().apply { for (event in history) put(event.json().apply {
            if (contextOnly(event)) put("contextOnly", true)
        }) })
        .put("shifts", JSONArray().apply {
            for (shift in shifts) put(JSONObject().put("start",shift.start)
                .put("end",shift.end ?: JSONObject.NULL)
                .put("countedFrom",shift.from).put("countedUntil",shift.until)
                .put("netMillis",shift.netMs).put("eventSeq",JSONArray(shift.events.map { it.seq })))
        })
        .put("attachments", JSONArray().apply { for (file in files) put(file.json()) })

    fun table() = sequence {
        yield(listOf("Datum", "Tag", "Beginn", "Ende", "Brutto (s)", "Pause (s)", "Netto (s)", "Soll (s)",
            "Anrechnung (s)", "Korrektur (s)", "Saldo (s)", "Art", "Feiertag", "Brutto (h)", "Pause (h)", "Netto (h)",
            "Soll (h)", "Anrechnung (h)", "Korrektur (h)", "Saldo (h)"))
        for (d in days) yield(listOf(
            d.date.toString(), d.date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.GERMAN),
            d.start.reportTime(), d.end.reportTime(), d.gross.toString(), d.pause.toString(), d.net.toString(),
            d.target.toString(), d.credit.toString(), d.adjustment.toString(), d.delta.toString(), d.type, d.holiday
        ) + listOf(d.gross, d.pause, d.net, d.target, d.credit, d.adjustment, d.delta).map { it.decimalHours() })
    }
}

/** Seconds stay the exact value. Hours are rounded to two places for reading and calculating. */
private fun Long.decimalHours() =
    toBigDecimal().divide(3600.toBigDecimal(), 2, RoundingMode.HALF_UP).toPlainString().replace('.', ',')

private val plainNumber = Regex("-?\\d+(,\\d+)?")

internal fun csvCell(value: String): String {
    val prefix = if (value.trimStart().firstOrNull() in listOf('=', '+', '-', '@') && !plainNumber.matches(value)) "'" else ""
    return "\"" + prefix + value.replace("\"", "\"\"") + "\""
}

internal fun Report.writeCsv(dest: OutputStream) {
    val writer = dest.bufferedWriter()
    writer.write("\uFEFF")
    for (row in table()) writer.write(row.joinToString(";", transform = ::csvCell) + "\r\n")
    writer.flush()
}

private fun String.xml() = filter { it >= ' ' }.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

/** Minimal Office Open XML with numeric seconds and hours and explicit inline strings, never formulas. */
internal fun Report.writeExcel(dest: OutputStream) {
    val zip = ZipOutputStream(dest)
    fun item(name: String, value: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(value.toByteArray())
        zip.closeEntry()
    }
    val schema = "http://schemas.openxmlformats.org"
    val relation = "$schema/officeDocument/2006/relationships"
    val sheet = "$schema/spreadsheetml/2006/main"
    val mime = "application/vnd.openxmlformats-officedocument.spreadsheetml"
    item("[Content_Types].xml", """<Types xmlns="$schema/package/2006/content-types">
        <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
        <Default Extension="xml" ContentType="application/xml"/>
        <Override PartName="/xl/workbook.xml" ContentType="$mime.sheet.main+xml"/>
        <Override PartName="/xl/worksheets/sheet1.xml" ContentType="$mime.worksheet+xml"/>
        <Override PartName="/xl/styles.xml" ContentType="$mime.styles+xml"/>
        </Types>""")
    item("_rels/.rels", """<Relationships xmlns="$schema/package/2006/relationships">
        <Relationship Id="rId1" Type="$relation/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
    item("xl/workbook.xml", """<workbook xmlns="$sheet" xmlns:r="$relation"><sheets>
        <sheet name="Arbeitszeiten" sheetId="1" r:id="rId1"/></sheets></workbook>""")
    item("xl/_rels/workbook.xml.rels", """<Relationships xmlns="$schema/package/2006/relationships">
        <Relationship Id="rId1" Type="$relation/worksheet" Target="worksheets/sheet1.xml"/>
        <Relationship Id="rId2" Type="$relation/styles" Target="styles.xml"/></Relationships>""")
    // Style 1 shows hours with two places. The cells keep the full value.
    item("xl/styles.xml", """<styleSheet xmlns="$sheet"><fonts count="1"><font><sz val="11"/><name val="Calibri"/></font></fonts>
        <fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills>
        <borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
        <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
        <cellXfs count="2"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
        <xf numFmtId="2" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/></cellXfs>
        <cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles></styleSheet>""")
    zip.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
    val out = zip.bufferedWriter()
    out.write("""<worksheet xmlns="$sheet"><cols><col min="1" max="20" width="18" customWidth="1"/></cols><sheetData>""")
    for ((i, row) in table().withIndex()) {
        out.write("""<row r="${i+1}">""")
        for ((j, cell) in row.withIndex()) {
            val ref = ('A' + j).toString() + (i + 1)
            if (i > 0 && j in 4..10) out.write("""<c r="$ref"><v>$cell</v></c>""")
            else if (i > 0 && j > 12) out.write("""<c r="$ref" s="1"><v>${row[j - 9].toLong() / 3600.0}</v></c>""")
            else out.write("""<c r="$ref" t="inlineStr"><is><t>${cell.xml()}</t></is></c>""")
        }
        out.write("</row>")
    }
    out.write("</sheetData></worksheet>")
    out.flush()
    zip.closeEntry()
    zip.finish()
}
