package io.github.xnicolas99.zeiterfassung

import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import org.json.JSONObject
import java.io.OutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.cos

internal fun Report.writePdf(dest: OutputStream) {
    val document = PdfDocument()
    try {
        ReportPdf(this, document).render(dest)
    } finally {
        document.close()
    }
}

private val descriptions = mapOf(
    "START" to "Arbeitsbeginn", "END" to "Feierabend", "PAUSE" to "Pausenbeginn",
    "RESUME" to "Pausenende", "NOTE" to "Notiz", "TASK" to "Tätigkeit", "LEAVE" to "Urlaub",
    "ABSENCE" to "Tagesart", "ENTITLEMENT" to "Urlaubsanspruch", "MODEL" to "Arbeitszeitmodell",
    "ADJUST" to "Kontobewegung", "GEO" to "Standort", "ACCOUNT" to "Kontobeginn",
    "TIME" to "Systemzeit oder Zeitzone geändert"
)

private val fieldLabels = mapOf(
    "place" to "Ort", "company" to "Unternehmen", "text" to "Text", "mode" to "Art", "project" to "Projekt",
    "client" to "Kunde", "ticket" to "Ticket", "category" to "Kategorie", "state" to "Status", "type" to "Art",
    "end" to "Ende", "received" to "Empfangen", "measured" to "Messung", "accuracy" to "Genauigkeit (m)",
    "event" to "Ereignis", "estimated" to "Geschätzt", "uncertain" to "Unsicher", "seconds" to "Stunden",
    "date" to "Datum", "until" to "Bis", "half" to "Halbtags", "credit" to "Tagessoll angerechnet",
    "days" to "Tage", "extra" to "Zusätzlich", "carry" to "Übertrag", "sectionLabel" to "Abschnitt",
    "wallTime" to "Gerätezeit", "timerTime" to "Timerzeit", "timerOffset" to "Zeitkorrektur", "action" to "Änderung",
    "fixed" to "Monatssoll", "custom" to "Einzelwerte", "lat" to "Breite", "lon" to "Länge",
    "gapBefore" to "Erkennungslücke"
)

internal fun Entry.reportLabel() = descriptions[kind] ?: kind

internal fun Entry.reportDetails(): String {
    val obj = JSONObject(payload)
    // Internal references and values without effect stay in the machine-readable export.
    fun hidden(key: String) = when (key) {
        "placeId", "section" -> true
        "fixed" -> str("mode") != workModels[2]
        "end" -> kind == "LEAVE" && str("until").isNotBlank()
        else -> str(key).isBlank()
    }
    return obj.keys().asSequence().filterNot(::hidden).joinToString("   ·   ") { key ->
        val name = when {
            kind == "MODEL" && key == "mode" -> "Berechnung"
            kind == "MODEL" && key == "state" -> "Bundesland"
            kind == "LEAVE" && key == "date" -> "Von"
            else -> fieldLabels[key] ?: key
        }
        val value = when (key) {
            "end", "received", "measured", "wallTime", "timerTime" ->
                num(key).takeIf { it > 0L }?.let(::stamp) ?: "offen"
            "date", "until" -> LocalDate.parse(str(key)).format(germanDate)
            "event" -> when (str(key)) {
                "ENTER" -> "Ankunft"
                "EXIT" -> "Verlassen"
                "VISIT" -> "Aufenthalt"
                else -> str(key)
            }
            "action" -> when (str(key)) {
                Intent.ACTION_TIMEZONE_CHANGED -> "Zeitzone"
                Intent.ACTION_TIME_CHANGED -> "Uhrzeit"
                else -> str(key)
            }
            "seconds" -> (if (num(key) > 0) "+" else "") + editableHours(num(key))
            "timerOffset" -> "${num(key) / 1000} s".replace('-', '−')
            "fixed", in weekdays -> editableHours(num(key))
            "days", "extra", "carry" -> str(key).removeSuffix(".0").replace('.', ',')
            else -> if (obj.opt(key) is Boolean) (if (flag(key)) "ja" else "nein") else str(key)
        }
        "$name $value"
    }
}

private class ReportPdf(private val report: Report, private val pdf: PdfDocument) {
    private val opts = report.options
    private val ink = Color.rgb(19, 42, 59)
    private val accent = Color.rgb(1, 106, 98)
    private val muted = Color.rgb(73, 99, 110)
    private val wash = Color.rgb(240, 246, 245)
    private val line = Color.rgb(207, 220, 223)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val regular = Typeface.create("sans-serif", Typeface.NORMAL)
    private val strong = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val label = DateTimeFormatter.ofPattern("EE dd.MM.yy", Locale.GERMAN)
    private lateinit var page: PdfDocument.Page
    private lateinit var canvas: Canvas
    private var pageNo = 0
    private var y = 0f

    private fun style(size: Float, color: Int, bold: Boolean = false) {
        paint.color = color
        paint.textSize = size
        paint.typeface = if (bold) strong else regular
    }

    private fun text(value: String, x: Float, baseline: Float, size: Float, color: Int = ink,
                     bold: Boolean = false, right: Boolean = false, width: Float = 523f) {
        style(size, color, bold)
        if (paint.measureText(value) > width) paint.textSize = size * width / paint.measureText(value)
        canvas.drawText(value, if (right) x - paint.measureText(value) else x, baseline, paint)
    }

    private fun rect(l: Float, t: Float, r: Float, b: Float, color: Int) {
        paint.color = color
        canvas.drawRect(l, t, r, b, paint)
    }

    private fun nextPage() {
        if (pageNo > 0) pdf.finishPage(page)
        page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, ++pageNo).create())
        canvas = page.canvas
        rect(36f, 27f, 60f, 31f, accent)
        text("WorkLog", 36f, 48f, 14f, accent, true)
        text("PRIVATE ARBEITSZEITDOKUMENTATION", 559f, 46f, 8f, muted, true, true)
        val title = if (opts.kind == ReportKind.ARCHIVE) "Dokumentation" else opts.kind.title
        text(title, 36f, 83f, 22f, ink, true, width = 315f)
        text("${opts.from.format(germanDate)} – ${opts.to.format(germanDate)}", 559f, 82f, 10f, ink, true, true)
        rect(36f, 789f, 559f, 790f, line)
        text("Erstellt am ${stamp(opts.now)}   ·   Privater Nachweis", 36f, 807f, 8f, muted)
        text("Seite $pageNo", 559f, 807f, 8f, muted, true, true)
        y = 101f
    }

    private fun fit(height: Float) {
        if (y + height > 775f) nextPage()
    }

    private fun heading(value: String) {
        fit(52f)
        text(value, 36f, y + 18f, 12f, accent, true)
        y += 28f
    }

    private fun paragraph(value: String, bold: Boolean = false, color: Int = ink) {
        if (value.isBlank()) return
        val normalized = value.replace('\t', ' ').replace('\r', ' ')
        for (part in normalized.split('\n')) {
            var start = 0
            while (start < part.length) {
                fit(14f)
                style(9.2f, color, bold)
                val count = paint.breakText(part, start, part.length, true, 520f, null).coerceAtLeast(1)
                var end = (start + count).coerceAtMost(part.length)
                if (end < part.length) {
                    val space = part.lastIndexOf(' ', end)
                    if (space > start) end = space + 1
                }
                canvas.drawText(part, start, end, 36f, y + 10f, paint)
                y += 13f
                start = end
            }
        }
        y += 3f
    }

    private fun totals() {
        val ds = report.days
        val summary = listOf("NETTO" to ds.sumOf { it.net }, "SOLL" to ds.sumOf { it.target },
            "ANGERECHNET" to ds.sumOf { it.credit }, "TAGESDIFFERENZEN" to ds.sumOf { it.delta })
        fit(66f)
        rect(36f, y, 559f, y + 51f, ink)
        summary.forEachIndexed { index, (title, raw) ->
            val x = 48f + index * 129f
            text(title, x, y + 17f, 7.5f, Color.rgb(188, 225, 219), true)
            text(duration(raw), x, y + 38f, 15f, Color.WHITE, true, width = 115f)
        }
        y += 63f
        if (opts.kind == ReportKind.OVERTIME || opts.kind.settlement)
            paragraph("Die Übersicht umfasst den gesamten Zeitraum einschließlich geplanter Tage. Das Zeitkonto folgt nach der Tabelle.", color = muted)
        paragraph("Brutto ${duration(ds.sumOf { it.gross })}   ·   Pause ${duration(ds.sumOf { it.pause })}   ·   Kontobuchungen ${duration(ds.sumOf { it.adjustment })}", true)
        paragraph("Dauer in Stunden und Minuten. Die Summe wird vor der Anzeige sekundengenau berechnet. Beginn und Ende zeigen den ersten und letzten Zeitpunkt je Tag.", color = muted)
    }

    private fun dailyTable() {
        val columns = listOf(36, 114, 173, 232, 280, 332, 383, 435, 491, 559)
        fun row(values: List<String>, header: Boolean, stripe: Boolean) {
            if (header || stripe) rect(36f, y, 559f, y + 19f, if (header) accent else wash)
            values.forEachIndexed { i, value ->
                val x = if (i == 0) 41f else columns[i+1] - 5f
                text(value, x, y + 13f, 8.6f, if (header) Color.WHITE else ink,
                    header || i == 8, i != 0, columns[i+1] - columns[i] - 10f)
            }
            y += 19f
        }
        for ((i, d) in report.days.withIndex()) {
            val info = listOf(d.type.takeUnless { it == "Arbeitstag" }.orEmpty(), d.holiday)
                .filter { it.isNotBlank() }.distinct().joinToString(" · ")
            val height = if (info.isEmpty()) 19f else 35f
            if (i == 0 || y + height > 775f) {
                fit(height + 19f)
                row(listOf("Datum", "Beginn", "Ende", "Pause", "Netto", "Soll", "Anger.", "Konto", "Saldo"), true, false)
            }
            row(listOf(d.date.format(label), d.start.reportTime(), d.end.reportTime(), duration(d.pause),
                duration(d.net), duration(d.target), duration(d.credit), duration(d.adjustment), duration(d.delta)), false, i % 2 == 0)
            if (info.isNotBlank()) paragraph(info, color = muted)
        }
    }

    private fun account() {
        heading("Kontobewegungen")
        val changes = report.changes
        if (changes.isEmpty()) paragraph("Keine manuellen Kontobuchungen im Zeitraum.")
        for (e in changes) {
            paragraph("${e.date().format(germanDate)}   ·   ${e.str("type")}   ·   ${duration(e.num("seconds"))}   ${e.reason}")
        }
        val today = opts.now.reportDate()
        val first = accountStart(report.all, today)
        val sum = report.days.filter { it.date in first..today }.sumOf { it.delta }
        val previous = if (first < opts.from) {
            days(report.all, first, minOf(today, opts.from.minusDays(1)), opts.now).sumOf { it.delta }
        } else 0L
        paragraph("Kontobeginn ${first.format(germanDate)} · Nur bis einschließlich ${today.format(germanDate)} berücksichtigt", color = muted)
        paragraph("Übertrag ${duration(previous)}   ·   Periodensaldo ${duration(sum)}   ·   Endstand ${duration(previous + sum)}", true)
    }

    private fun vacationReport() {
        for (year in opts.from.year..opts.to.year) {
            val stats = vacation(report.all, year)
            heading("Urlaub $year · Gesamtjahr in Tagen")
            with(stats) {
                paragraph("Anspruch $base   ·   Zusätzlich $extra   ·   Übertrag $carry   ·   Verbleibend $remaining".replace('.', ','), true)
                paragraph("Geplant $planned   ·   Beantragt $requested   ·   Genehmigt $approved   ·   Genommen $taken".replace('.', ','))
            }
        }
        heading("Verlauf der Urlaubsanträge")
        val requests = report.all.leaveHistory(opts.from, opts.to)
        val first = requests.asReversed().associateBy { it.id }
        val latest = requests.associateBy { it.id }
        if (requests.isEmpty()) paragraph("Keine Anträge im Zeitraum.")
        for (e in requests) {
            val end = e.leaveEnd().format(germanDate)
            val state = if (e.deleted) "Storniert" else e.str("state")
            val half = if (JSONObject(e.payload).optBoolean("half")) " · halbtags" else ""
            fit(36f)
            paragraph("${e.date().format(germanDate)} – $end   ·   $state$half", true)
            val status = if (latest[e.id] == e) "Aktuell" else "Frühere Fassung"
            paragraph("Antrag Nr. ${first[e.id]?.seq} · $status · ${stamp(e.recorded)} · ${e.source}   ${e.reason}", color = muted)
        }
    }

    private fun activities() {
        heading("Tätigkeiten")
        paragraph("Tätigkeitszeiten sind unabhängig von der Arbeitszeit. Überschneidungen sind möglich.", color = muted)
        if (report.tasks.isEmpty()) paragraph("Keine Tätigkeiten im Zeitraum.")
        for (task in report.tasks) {
            val end = task.num("end").takeIf { it > 0 } ?: opts.now
            val seconds = (minOf(end, report.untilMs) - maxOf(task.at, report.startMs)).coerceAtLeast(0L) / 1000
            fit(38f)
            paragraph("${stamp(task.at)}   ·   ${duration(seconds)} im Zeitraum   ·   ${task.str("project")}", true)
            paragraph(task.reportDetails())
        }
    }

    private fun timeline() {
        if (report.shifts.isNotEmpty()) {
            heading("Arbeitsabschnitte")
            for (shift in report.shifts) {
                val context = if (shift.events.any(report::contextOnly)) " · mit Kontext außerhalb des Zeitraums" else ""
                paragraph("${stamp(shift.start)} – ${shift.end?.let(::stamp) ?: "offen"}$context", true)
                paragraph("Im Zeitraum ${stamp(shift.from)} – ${stamp(shift.until)} · netto ${duration(shift.netMs / 1000)} h")
            }
        }
        heading("Ereignisse und Änderungen")
        paragraph("Alle Versionen betroffener Einträge in zeitlicher Reihenfolge. Eine Stornierung bewahrt das Original. Standortdaten sind Schätzungen und keine Arbeitsbestätigung.", color = muted)
        val history = report.history
        val versions = history.groupBy { it.id }.mapValues { it.value.first().seq }
        for (e in history.sortedWith(compareBy({ it.at }, { it.seq }))) {
            fit(49f)
            val action = when {
                e.deleted -> "Storno"
                versions[e.id] != e.seq -> "Korrektur"
                else -> "Original"
            }
            val date = if (e.kind == "ADJUST") e.date().format(germanDate) else stamp(e.at)
            val context = if (report.contextOnly(e)) "Kontext · " else ""
            paragraph("$context$date   ·   ${e.reportLabel()}   ·   $action   ·   Nr. ${e.seq} / ${versions[e.id]}", true)
            paragraph("Erfasst ${stamp(e.recorded)}   ·   ${e.source}   ·   Ursprungszone ${e.zone}   ${e.reason}", color = muted)
            paragraph(e.reportDetails())
            y += 5f
        }
    }

    private fun locationMap() {
        val points = report.locations.mapNotNull {
            val obj = JSONObject(it.payload)
            val lat = obj.optDouble("lat")
            val lon = obj.optDouble("lon")
            if (lat in -90.0..90.0 && lon in -180.0..180.0) Triple(it.str("place"), lat, lon) else null
        }
        if (points.isEmpty()) return
        fit(260f)
        heading("Arbeitsorte · Koordinatenskizze")
        val north = points.maxOf { it.second }
        val south = points.minOf { it.second }
        val west = points.minOf { it.third }
        val east = points.maxOf { it.third }
        val stretch = cos(Math.toRadians((north + south) / 2))
        val scale = minOf(450 / maxOf(0.0001, (east - west) * stretch), 145 / maxOf(0.0001, north - south))
        rect(36f, y, 559f, y + 193f, wash)
        text("N ↑", 45f, y + 16f, 9f, ink, true)
        val names = points.map { it.first }.distinct()
        val labelled = mutableSetOf<String>()
        for ((name, lat, lon) in points) {
            val x = 298f + ((lon - (east + west) / 2) * stretch * scale).toFloat()
            val py = y + 97f - ((lat - (north + south) / 2) * scale).toFloat()
            paint.color = accent
            canvas.drawCircle(x, py, 3f, paint)
            if (labelled.add(name)) text((names.indexOf(name) + 1).toString(), x + 5, py - 4, 9f, ink, true)
        }
        y += 203f
        paragraph(names.mapIndexed { i, name -> "${i+1}  $name" }.joinToString("      "), color = muted)
    }

    fun render(dest: OutputStream) {
        nextPage()
        paragraph(listOf(opts.name, opts.employer).filter { it.isNotBlank() }.joinToString("   ·   "), true)
        when (opts.kind) {
            ReportKind.VACATION -> vacationReport()
            ReportKind.TASKS -> activities()
            else -> {
                totals()
                dailyTable()
                if (opts.kind == ReportKind.OVERTIME || opts.kind.settlement) account()
                if (opts.kind.detailed) {
                    activities()
                    timeline()
                    if (opts.geo && opts.map) locationMap()
                }
            }
        }
        if (report.files.isNotEmpty()) {
            heading("Beigefügte Dokumente im Archiv")
            for (document in report.documents) {
                val file = document.file
                fit(36f)
                paragraph("${document.label} · ${stamp(file.recorded)}", true)
                paragraph("SHA-256   ${file.str("sha256")}", color = muted)
            }
        }
        if (opts.kind.detailed || opts.kind.settlement) {
            heading("Prüfstand")
            paragraph("Lokale Hash-Kette geprüft · ${report.all.size} Einträge · SHA-256 des letzten Eintrags", true)
            paragraph(report.all.lastOrNull()?.hash ?: "Leeres Protokoll")
            paragraph("Die lokale Prüfung belegt weder die Richtigkeit noch die Vollständigkeit der Daten gegenüber Dritten.", color = muted)
        }
        pdf.finishPage(page)
        pdf.writeTo(dest)
    }
}
