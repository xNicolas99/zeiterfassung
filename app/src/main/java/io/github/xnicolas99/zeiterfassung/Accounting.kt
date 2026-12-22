package io.github.xnicolas99.zeiterfassung

import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs

val germanDate: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMAN)
private val dateTime = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss", Locale.GERMAN)
fun Long.local() = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault())
fun LocalDate.ms() = atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
fun stamp(ms: Long): String = dateTime.format(ms.local())
fun duration(seconds: Long): String = (if (seconds < 0) "−" else "") +
    String.format(Locale.ROOT,"%02d:%02d", abs(seconds) / 3600, abs(seconds) / 60 % 60)

val clockKinds = setOf("START","PAUSE","RESUME","END")
fun List<Entry>.clocks() = active().filter { it.kind in clockKinds }.sortedBy { it.at }
fun status(rows: List<Entry>) = when (rows.clocks().lastOrNull()?.kind) {
    "START", "RESUME" -> "WORK"
    "PAUSE" -> "BREAK"
    else -> "OFF"
}

fun validateClocks(rows: List<Entry>) {
    var state = "OFF"
    for (row in rows.clocks()) {
        state = when {
            row.kind == "START" && state == "OFF" -> "WORK"
            row.kind == "END" && state != "OFF" -> "OFF"
            row.kind == "PAUSE" && state == "WORK" -> "BREAK"
            row.kind == "RESUME" && state == "BREAK" -> "WORK"
            else -> throw IllegalArgumentException("Widersprüchliche Buchung am ${stamp(row.at)}. Bitte Zeitfolge prüfen.")
        }
    }
}

fun drift(first: Entry, last: Entry): Boolean = first.boot >= 0 && first.boot == last.boot &&
    abs((last.recorded - first.recorded) - (last.elapsed - first.elapsed)) > 60_000

fun liveNow(last: Entry?, now: Long, elapsed: Long, boot: Int): Long =
    if (last == null || boot == -1 || last.boot != boot || elapsed < last.elapsed) now
    else last.recorded + elapsed - last.elapsed

data class Day(
    val date: LocalDate, val start: Long?, val end: Long?, val gross: Long, val pause: Long,
    val net: Long, val target: Long, val credit: Long, val adjustment: Long,
    val type: String, val holiday: String
) {
    val delta get() = net + credit - target + adjustment
}

val states = listOf("SH","HH","HB","NI","MV","BE","BB","SN","ST","TH","NW","HE","RP","SL","BW","BY")
private fun easter(y: Int): LocalDate {
    val a = y % 19; val b = y / 100; val c = y % 100
    val h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30
    val l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7
    val v = h + l - 7 * ((a + 11 * h + 22 * l) / 451) + 114
    return LocalDate.of(y,v / 31,v % 31 + 1)
}

fun holiday(date: LocalDate, state: String): String {
    val y = date.year
    val md = date.monthValue * 100 + date.dayOfMonth
    val offset = date.toEpochDay() - easter(y).toEpochDay()
    return when {
        md == 101 -> "Neujahr"
        md == 106 && state in setOf("BW","BY","ST") -> "Heilige Drei Könige"
        md == 308 && ((state == "BE" && y >= 2019) || (state == "MV" && y >= 2023)) -> "Frauentag"
        offset == -2L -> "Karfreitag"
        offset == 0L && state == "BB" -> "Ostersonntag"
        offset == 1L -> "Ostermontag"
        md == 501 -> "Tag der Arbeit"
        md == 508 && state == "BE" && y in setOf(2020,2025) -> "Tag der Befreiung"
        offset == 39L -> "Christi Himmelfahrt"
        offset == 49L && state == "BB" -> "Pfingstsonntag"
        offset == 50L -> "Pfingstmontag"
        offset == 60L && state in setOf("BW","BY","HE","NW","RP","SL") -> "Fronleichnam"
        md == 815 && state == "SL" -> "Mariä Himmelfahrt"
        md == 920 && state == "TH" && y >= 2019 -> "Weltkindertag"
        md == 1003 -> "Tag der Deutschen Einheit"
        md == 1031 && (y == 2017 || state in setOf("BB","MV","SN","ST","TH") ||
            (y >= 2018 && state in setOf("SH","HH","HB","NI"))) -> "Reformationstag"
        md == 1101 && state in setOf("BW","BY","NW","RP","SL") -> "Allerheiligen"
        state == "SN" && date == LocalDate.of(y,11,23).with(TemporalAdjusters.previous(DayOfWeek.WEDNESDAY)) -> "Buß- und Bettag"
        md == 1225 -> "1. Weihnachtstag"
        md == 1226 -> "2. Weihnachtstag"
        else -> ""
    }
}

val workModels = listOf("Kalender", "Monatsmittel", "Festes Monatssoll")
val weekdays = listOf("Mo","Di","Mi","Do","Fr","Sa","So")
val standardHours = listOf(8,8,8,8,8,0,0).map { it * 3600L }
data class Model(val state: String, val mode: String, val schedule: List<Long>, val fixed: Long) {
    fun target(date: LocalDate): Long {
        val daily = schedule[date.dayOfWeek.value - 1]
        if (mode == workModels.first() || daily == 0L) return daily
        val total = if (mode == workModels[1]) schedule.sum() * 52 / 12 else fixed
        // Distribute seconds by weekday weight using cumulative integer quotients. No rounding drift.
        var monthWeight = 0L
        var before = 0L
        for (i in 1..date.lengthOfMonth()) {
            val weight = schedule[date.withDayOfMonth(i).dayOfWeek.value - 1]
            monthWeight += weight
            if (i < date.dayOfMonth) before += weight
        }
        return total * (before + daily) / monthWeight - total * before / monthWeight
    }
}

fun Entry?.model() = Model(this?.str("state") ?: "SH", this?.str("mode") ?: workModels.first(),
    weekdays.mapIndexed { i,k -> this?.num(k) ?: standardHours[i] },this?.num("fixed") ?: 624000)
fun Entry.date() = str("date").takeIf { it.isNotBlank() }?.let(LocalDate::parse) ?: at.local().toLocalDate()
fun Entry.leaveEnd() = str("until").takeIf { it.isNotBlank() }?.let(LocalDate::parse) ?: num("end").local().toLocalDate()
fun Entry.covers(d: LocalDate) = d >= date() && d <= leaveEnd()
val leaveStates = listOf("Geplant","Beantragt","Genehmigt","Genommen","Abgelehnt","Storniert")

private class Book(rows: List<Entry>, val now: Long) {
    val groups = rows.active().groupBy { it.kind }
    val clocks = rows.clocks()
    val models = groups["MODEL"].orEmpty().sortedBy { it.date() }
    val absences = groups["ABSENCE"].orEmpty().associateBy { it.date() }
    val changes = groups["ADJUST"].orEmpty().groupBy { it.date() }
    val leave = groups["LEAVE"].orEmpty().filter { it.str("state") in leaveStates.take(4) }
    fun model(d: LocalDate) = models.lastOrNull { it.date() <= d }.model()
    fun calculate(d: LocalDate): Day {
        val from = d.ms()
        val until = d.plusDays(1).ms()
        var start: Long? = null
        var end: Long? = null
        var gross = 0L
        var pause = 0L
        var index = clocks.binarySearchBy(from) { it.at }
        if (index < 0) index = -index - 1
        while (index > 0 && clocks[index - 1].at == from) index--
        index = (index - 1).coerceAtLeast(0)
        while (index < clocks.size) {
            val e = clocks[index++]
            if (e.at >= until) break
            if (e.kind == "END") continue
            val next = clocks.getOrNull(index)
            val a = maxOf(e.at,from)
            val b = minOf(next?.at ?: now,until)
            if (b < a || (b == a && e.at < from)) continue
            if (start == null) start = a
            end = if (next != null) b else null
            gross += b - a
            if (e.kind == "PAUSE") pause += b - a
        }
        val model = model(d)
        val target = model.target(d)
        val holiday = holiday(d,model.state)
        val absence = absences[d]
        val vacation = leave.lastOrNull { it.str("state") in leaveStates.slice(2..3) && it.covers(d) }
        val type = when {
            holiday.isNotBlank() -> "Feiertag"
            absence != null -> absence.str("type")
            vacation != null -> "Urlaub"
            target == 0L -> "Arbeitsfrei"
            else -> "Arbeitstag"
        }
        val credit = when {
            holiday.isNotBlank() -> target
            absence != null -> if (absence.flag("credit")) target else 0
            vacation != null -> if (vacation.flag("half")) target / 2 else target
            else -> 0
        }
        return Day(d,start,end,gross / 1000,pause / 1000,(gross - pause) / 1000,target,credit,
            changes[d].orEmpty().sumOf { it.num("seconds") },type,holiday)
    }
}

fun day(rows: List<Entry>, date: LocalDate, now: Long = System.currentTimeMillis()) = Book(rows,now).calculate(date)
fun days(rows: List<Entry>, from: LocalDate, to: LocalDate, now: Long = System.currentTimeMillis()): List<Day> {
    val book = Book(rows,now)
    return (from.toEpochDay()..to.toEpochDay()).map { book.calculate(LocalDate.ofEpochDay(it)) }
}

fun accountStart(rows: List<Entry>, today: LocalDate): LocalDate {
    val current = rows.active()
    return current.lastOrNull { it.kind == "ACCOUNT" }?.date()
        ?: current.filter { it.kind in setOf("START","ADJUST","ABSENCE") && it.date() <= today }
            .minOfOrNull { it.date() } ?: today
}

data class Vacation(val base: Double, val extra: Double, val carry: Double, val planned: Double,
                    val requested: Double, val approved: Double, val taken: Double) {
    val remaining get() = base + extra + carry - approved - taken
}

fun vacation(rows: List<Entry>, year: Int): Vacation {
    val book = Book(rows, System.currentTimeMillis())
    val entitlement = book.groups["ENTITLEMENT"]?.lastOrNull { it.date().year == year }
    val counts = DoubleArray(4)
    val january = LocalDate.of(year,1,1)
    for (n in 0 until january.lengthOfYear()) {
        val d = january.plusDays(n.toLong())
        val e = book.leave.lastOrNull { it.covers(d) } ?: continue
        val model = book.model(d)
        if (model.target(d) > 0 && holiday(d,model.state).isEmpty() && book.absences[d] == null) {
            counts[leaveStates.indexOf(e.str("state"))] += if (e.flag("half")) 0.5 else 1.0
        }
    }
    return Vacation(entitlement?.amount("days") ?: 24.0, entitlement?.amount("extra") ?: 0.0,
        entitlement?.amount("carry") ?: 0.0,counts[0],counts[1],counts[2],counts[3])
}

fun warnings(rows: List<Entry>, date: LocalDate): List<String> = buildList {
    val d = day(rows,date)
    val daily = rows.active()
    val limits = daily.lastOrNull { it.kind == "LIMITS" }
    fun limit(k: String, fallback: Long) = limits?.num(k) ?: fallback
    fun enabled(k: String) = limits?.flag(k,true) != false
    val clocks = rows.clocks()
    if (enabled("long") && d.net > limit("max",10) * 3600) add("Ungewöhnlich langer Arbeitstag")
    if (enabled("break") && ((d.net > 6 * 3600 && d.pause < limit("short",30) * 60) ||
            (d.net > 9 * 3600 && d.pause < limit("extended",45) * 60))) add("Pausenzeiten prüfen")
    if (enabled("rest") && d.start != null) {
        val prev = clocks.lastOrNull { it.at < date.ms() }
        if (prev?.kind == "END" && d.start - prev.at < limit("min",11) * 3600000) add("Kurze Ruhezeit")
    }
    if (enabled("open") && d.start != null && d.end == null && date < LocalDate.now()) add("Arbeitsende fehlt")
    if (enabled("conflict")) {
        if (d.net > 0 && d.credit > 0 && d.credit >= d.target) add("Arbeit und volle Anrechnung am selben Tag")
        if (rows.zipWithNext().any { (a,b) -> drift(a,b) && b.recorded.local().toLocalDate() == date })
            add("Gerätezeit ist gesprungen. Zeitangaben prüfen.")
    }
    if (enabled("geo") && d.start != null) {
        val arrival = daily.firstOrNull { it.kind == "GEO" && it.date() == date && it.str("event") in setOf("ENTER","VISIT") }
        if (arrival != null && abs(arrival.at - d.start) > limit("difference",30) * 60000) add("Ankunft weicht vom Arbeitsbeginn ab")
    }
}
