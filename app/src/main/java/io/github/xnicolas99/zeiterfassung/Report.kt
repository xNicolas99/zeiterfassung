package io.github.xnicolas99.zeiterfassung

import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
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
) {
    val filename: String get() = "WorkLog-${kind.name}-$from-${to}_$now.${kind.extension}"
}

internal fun Long.reportDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate()
internal fun Long?.reportTime(): String = this?.let {
    DateTimeFormatter.ofPattern("HH:mm:ss").format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))
} ?: "–"

internal fun Entry.eligibleAttachment(from: LocalDate, to: LocalDate): Boolean =
    kind == "FILE" && !deleted && !str("link").startsWith("private-") && date() in from..to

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
    val files = current.filter {
        options.kind == ReportKind.ARCHIVE && it.id in options.selected &&
            it.eligibleAttachment(options.from, options.to)
    }

    private fun relevant(e: Entry): Boolean = when (e.kind) {
        "LEAVE" -> e.date() <= options.to && e.leaveEnd() >= options.from
        "TASK" -> e.at < untilMs && (e.num("end").takeIf { it > 0L } ?: options.now) > startMs
        "GEO" -> e.at < untilMs && (e.at >= startMs || e.num("end") >= startMs)
        else -> e.date() in options.from..options.to
    }

    val tasks = current.filter { it.kind == "TASK" && relevant(it) }.sortedBy { it.at }
    val locations = current.filter {
        options.kind.detailed && options.geo && it.kind == "GEO" && relevant(it)
    }.sortedBy { it.at }
    val history: List<Entry> by lazy {
        val allowed = all.filter { it.kind in reportKinds || (options.geo && it.kind == "GEO") }
        val ids = allowed.filter { relevant(it) }.mapTo(mutableSetOf()) { it.id }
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
        .put("events", JSONArray().apply { for (event in history) put(event.json()) })
        .put("attachments", JSONArray().apply { for (file in files) put(file.json()) })

    fun table() = sequence {
        yield(listOf("Datum", "Tag", "Beginn", "Ende", "Brutto (s)", "Pause (s)", "Netto (s)", "Soll (s)",
            "Anrechnung (s)", "Korrektur (s)", "Saldo (s)", "Art", "Feiertag"))
        for (d in days) yield(listOf(
            d.date.toString(), d.date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.GERMAN),
            d.start.reportTime(), d.end.reportTime(), d.gross.toString(), d.pause.toString(), d.net.toString(),
            d.target.toString(), d.credit.toString(), d.adjustment.toString(), d.delta.toString(), d.type, d.holiday
        ))
    }
}

internal fun csvCell(value: String): String {
    val prefix = if (value.trimStart().firstOrNull() in listOf('=', '+', '-', '@') && value.toLongOrNull() == null) "'" else ""
    return "\"" + prefix + value.replace("\"", "\"\"") + "\""
}

internal fun Report.writeCsv(dest: OutputStream) {
    val writer = dest.bufferedWriter()
    writer.write("\uFEFF")
    for (row in table()) writer.write(row.joinToString(";", transform = ::csvCell) + "\r\n")
    writer.flush()
}

private fun String.xml() = filter { it >= ' ' }.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

/** Minimal Office Open XML with numeric seconds and explicit inline strings, never formulas. */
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
        </Types>""")
    item("_rels/.rels", """<Relationships xmlns="$schema/package/2006/relationships">
        <Relationship Id="rId1" Type="$relation/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
    item("xl/workbook.xml", """<workbook xmlns="$sheet" xmlns:r="$relation"><sheets>
        <sheet name="Arbeitszeiten" sheetId="1" r:id="rId1"/></sheets></workbook>""")
    item("xl/_rels/workbook.xml.rels", """<Relationships xmlns="$schema/package/2006/relationships">
        <Relationship Id="rId1" Type="$relation/worksheet" Target="worksheets/sheet1.xml"/></Relationships>""")
    zip.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
    val out = zip.bufferedWriter()
    out.write("""<worksheet xmlns="$sheet"><cols><col min="1" max="13" width="18" customWidth="1"/></cols><sheetData>""")
    for ((i, row) in table().withIndex()) {
        out.write("""<row r="${i+1}">""")
        for ((j, cell) in row.withIndex()) {
            val ref = ('A' + j).toString() + (i + 1)
            if (i > 0 && j in 4..10) out.write("""<c r="$ref"><v>$cell</v></c>""")
            else out.write("""<c r="$ref" t="inlineStr"><is><t>${cell.xml()}</t></is></c>""")
        }
        out.write("</row>")
    }
    out.write("</sheetData></worksheet>")
    out.flush()
    zip.closeEntry()
    zip.finish()
}
