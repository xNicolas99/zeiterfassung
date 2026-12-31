package io.github.xnicolas99.zeiterfassung

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import org.json.JSONObject

private val periods = listOf("Tag","Woche","Monat","Jahr")
private fun span(date: LocalDate, period: String): Pair<LocalDate,LocalDate> = when (period) {
    "Woche" -> date.minusDays(date.dayOfWeek.value-1L).let { it to it.plusDays(6) }
    "Monat" -> date.withDayOfMonth(1) to date.withDayOfMonth(date.lengthOfMonth())
    "Jahr" -> date.withDayOfYear(1) to date.withDayOfYear(date.lengthOfYear())
    else -> date to date
}

private fun label(date: LocalDate) = date.format(DateTimeFormatter.ofPattern("EEE, dd.MM.", Locale.GERMAN))
private fun monthName(date: LocalDate) = date.month.getDisplayName(TextStyle.FULL,Locale.GERMAN)

@Composable
private fun PeriodBar(period: String, date: LocalDate, choose: (LocalDate) -> Unit, switch: (String) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth < 308.dp * LocalDensity.current.fontScale) 2 else 4
        Column {
            for (labels in periods.chunked(columns)) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    labels.forEach { key ->
                        FilterChip(period == key,{ switch(key) },{ Text(key) },Modifier.weight(1f))
                    }
                }
            }
        }
    }
    fun shift(n: Long) = when (period) {
        "Woche" -> date.plusWeeks(n)
        "Monat" -> date.plusMonths(n)
        "Jahr" -> date.plusYears(n)
        else -> date.plusDays(n)
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.SpaceBetween) {
        IconButton({ choose(shift(-1)) }) { Icon(Icons.Rounded.ChevronLeft,"Zurückblättern") }
        val span = span(date,period)
        Text(when (period) {
            "Monat" -> "${monthName(date)} ${date.year}"
            "Woche" -> "${span.first.format(germanDate).take(6)} – ${span.second.format(germanDate)}"
            "Jahr" -> date.year.toString()
            else -> date.format(germanDate)
        },modifier = Modifier.weight(1f),textAlign = TextAlign.Center,
            fontWeight = FontWeight.Bold,style = MaterialTheme.typography.titleMedium)
        IconButton({ choose(shift(1)) }) { Icon(Icons.Rounded.ChevronRight,"Weiterblättern") }
    }
}

@Composable
private fun MonthGrid(rows: List<Entry>,data: List<Day>,date: LocalDate,choose: (LocalDate) -> Unit) {
    val first = data.first().date.dayOfWeek.value - 1
    val leaves = rows.active().filter { it.kind == "LEAVE" && it.str("state") in leaveStates.take(4) }
    val colors = MaterialTheme.colorScheme
    Column {
        Row { weekdays.forEach { Box(Modifier.weight(1f),contentAlignment = Alignment.Center) { Hint(it) } } }
        repeat((first + data.size + 6) / 7) { week ->
            Row {
                repeat(7) { i ->
                    val item = data.getOrNull(7 * week + i - first)
                    val selected = item?.date == date
                    val off = item != null && (item.holiday.isNotEmpty() || item.type == "Krankheit" ||
                        leaves.any { it.covers(item.date) })
                    val color = when {
                        selected -> colors.primary
                        off -> colors.tertiaryContainer
                        item?.start != null -> colors.primaryContainer
                        else -> colors.surface
                    }
                    val text = when {
                        selected -> colors.onPrimary
                        off -> colors.onTertiaryContainer
                        item?.start != null -> colors.onPrimaryContainer
                        item?.target == 0L -> colors.onSurfaceVariant
                        else -> colors.onSurface
                    }
                    Box(Modifier.weight(1f).height(44.dp).padding(2.dp).clip(RoundedCornerShape(12.dp))
                        .background(color).clickable(enabled = item != null) { item?.let { choose(it.date) } },
                        contentAlignment = Alignment.Center) {
                        if (item != null) {
                            Text(item.date.dayOfMonth.toString(),color = text,fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                            if (item.date == LocalDate.now()) Box(Modifier.align(Alignment.BottomCenter).padding(4.dp)
                                .size(4.dp).background(text,CircleShape))
                        }
                    }
                }
            }
        }
    }
    Hint("Markiert sind Arbeitstage mit Buchungen, Urlaub, Krankheit und Feiertage. Der Punkt zeigt heute.")
}

@Composable
private fun periodTime(rows: List<Entry>): Long {
    val context = LocalContext.current
    val running = remember(rows) { rows.clocks().lastOrNull()?.takeUnless { it.kind == "END" } }
    fun read() = context.clockReading(running).timer
    var time by remember(rows) { mutableLongStateOf(read()) }
    LifecycleResumeEffect(rows) {
        time = read()
        onPauseOrDispose { }
    }
    LaunchedEffect(rows) {
        while (true) {
            delay(if (running == null) 60_000L else 5_000L)
            time = read()
        }
    }
    return time
}

internal fun Day.compTime() = if (type == "Freizeitausgleich")
    (target - credit - net).coerceAtLeast(0L) else 0L

@Composable
fun CalendarPage(rows: List<Entry>, date: LocalDate, choose: (LocalDate) -> Unit, go: (String) -> Unit,
                 period: String, switch: (String) -> Unit) {
    val bounds = span(date,period)
    val time = periodTime(rows)
    val data = remember(rows,bounds,time) { days(rows,bounds.first,bounds.second,time) }
    val current = data.first { it.date == date }
    Panel("") {
        PeriodBar(period,date,choose,switch)
        when (period) {
            "Monat" -> MonthGrid(rows,data,date,choose)
            "Jahr" -> data.groupBy { it.date.month }.values.forEach { month ->
                TextButton({ choose(month.first().date); switch("Monat") }) {
                    PairLine(monthName(month.first().date),"${duration(month.sumOf { it.net })} h")
                }
            }
            "Woche" -> data.forEach { d ->
                TextButton({ choose(d.date) }) {
                    PairLine(label(d.date),"${duration(d.net)} / ${duration(d.target)}")
                }
            }
        }
        DateField("Ausgewählt",date,choose)
    }
    Panel(current.holiday.ifEmpty { label(date) + " · " + current.type }) {
        PairLine("Ist / Soll","${duration(current.net)} / ${duration(current.target)}")
        PairLine("Anrechnung",duration(current.credit))
        PairLine("Differenz",signed(current.delta))
        rows.active().filter { it.kind == "LEAVE" && it.covers(date) }.forEach { Text("Urlaub · ${it.str("state")}") }
        warnings(rows,date,time).forEach { Hint("Orientierung · $it") }
        Link("Zeitachse & Korrekturen",Icons.Rounded.Timeline) { go("Zeitachse") }
        Link("Zeit nachtragen",Icons.Rounded.MoreTime) { go("Eintrag") }
        Link("Urlaub planen",Icons.Rounded.BeachAccess) { go("Urlaub") }
        Link("Tätigkeiten",Icons.Rounded.TaskAlt) { go("Tätigkeiten") }
        Link("Notizen & Anhänge",Icons.AutoMirrored.Rounded.NoteAdd) { go("Notizen") }
    }
    key(date) { DayType(rows,date) }
}

/** Preselection only. The stored entry carries the choice of the user. */
internal fun creditsTarget(type: String) = type in setOf("Krankheit","Feiertag","Berufsschule","Arbeitsfrei")

@Composable
private fun DayType(rows: List<Entry>,date: LocalDate) {
    val writer = rememberWriter()
    val old = rows.active().lastOrNull { it.kind == "ABSENCE" && it.date() == date }
    var type by rememberSaveable(old?.seq) { mutableStateOf(old?.str("type") ?: "Arbeitstag") }
    var credit by rememberSaveable(old?.seq) { mutableStateOf(old?.flag("credit") == true) }
    Panel("Tagesart") {
        Choice("Auswahl",type,listOf("Arbeitstag","Krankheit","Feiertag","Freizeitausgleich","Berufsschule",
            "Arbeitsfrei","Dienstreise","Homeoffice")) {
            type = it
            credit = creditsTarget(it)
        }
        if (type != "Arbeitstag") Toggle("Tagessoll anrechnen",credit) { credit = it }
        Hint("Ohne Anrechnung zählt das offene Tagessoll als Minus. So baut Freizeitausgleich Stunden ab. „Arbeitstag“ nimmt eine manuelle Tagesart zurück. Urlaub separat planen.")
        Action("Tagesart speichern") {
            writer.save {
                if (type == "Arbeitstag" && old == null) return@save
                put("ABSENCE",date.ms(),JSONObject().put("type",type).put("credit",credit).put("date",date.toString()),
                    old?.id ?: "absence-$date",if (old != null) "Korrektur" else "Manuell",deleted=type=="Arbeitstag")
            }
        }
    }
}

@Composable
private fun Bars(title: String, values: List<Pair<String,Long>>,signedValues: Boolean = false) {
    if (values.isEmpty()) return
    val largest = values.maxOf { abs(it.second) }.coerceAtLeast(1)
    Panel(title) {
        values.forEach { (key,n) ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PairLine(key, if (signedValues) signed(n) else duration(n))
                Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth((abs(n).toFloat() / largest).coerceIn(0f,1f)).clip(CircleShape)
                        .background(if (n < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary))
                }
            }
        }
    }
}

fun workGroups(rows: List<Entry>,from: Long,until: Long,key: String,now: Long = System.currentTimeMillis()): List<Pair<String,Long>> {
    val clocks = rows.clocks()
    val sums = mutableMapOf<String,Long>()
    var name = ""
    for ((i,e) in clocks.withIndex()) {
        if (e.kind == "START") name = e.str(key).ifBlank { "Ohne Zuordnung" }
        if (e.kind != "START" && e.kind != "RESUME") continue
        val seconds = (minOf(until,clocks.getOrNull(i+1)?.at ?: now) - maxOf(e.at,from)).coerceAtLeast(0)
        if (seconds > 0) sums[name] = sums.getOrDefault(name,0L) + seconds
    }
    return sums.map { it.key to it.value / 1000 }.sortedByDescending { it.second }
}

internal data class AccountPeriod(
    val from: LocalDate, val until: LocalDate,
    val earnedMinusTarget: Long, val timeOff: Long, val payouts: Long, val otherAdjustments: Long
) {
    val movement get() = earnedMinusTarget + payouts + otherAdjustments
}

/** Balance without today, whose full target counts from midnight. Null if the period has no such difference. */
internal fun AccountPeriod.untilYesterday(previous: Long, data: List<Day>, account: LocalDate, today: LocalDate): Long? =
    if (until != today || account >= today) null
    else previous + movement - data.filter { it.date == today }.sumOf { it.delta }

// The selected calendar period may include days before the account opened and future days.
// Only include the intersection in every component of the account, including manual entries.
internal fun accountPeriod(
    rows: List<Entry>, data: List<Day>, accountStart: LocalDate, today: LocalDate
): AccountPeriod? {
    val counted = data.filter { it.date in accountStart..today }
    if (counted.isEmpty()) return null
    val from = counted.first().date
    val until = counted.last().date
    val payouts = rows.active().filter {
        it.kind == "ADJUST" && it.date() in from..until && it.str("type") == "Auszahlung"
    }.sumOf { it.num("seconds") }
    return AccountPeriod(from, until, counted.sumOf { it.net + it.credit - it.target },
        counted.sumOf { it.compTime() }, payouts, counted.sumOf { it.adjustment } - payouts)
}

@Composable
fun AnalysisPage(rows: List<Entry>, date: LocalDate, choose: (LocalDate) -> Unit, go: (String) -> Unit,
                 period: String, switch: (String) -> Unit) {
    val time = periodTime(rows)
    val (from,to) = span(date,period)
    val now = time.local().toLocalDate()
    val account = accountStart(rows,now)
    val data = remember(rows,from,to,time) { days(rows,from,to,time) }
    val activity = remember(rows,data,account,now) { accountPeriod(rows,data,account,now) }
    val prev = key(account,from,rows,now,activity != null) {
        produceState<Long?>(null) {
            if (activity != null) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    days(rows,account,from.minusDays(1),time).sumOf { it.delta }
                }
            }
        }
    }.value
    val worked = data.sumOf { it.net }
    val credit = data.sumOf { it.credit }
    val target = data.sumOf { it.target }
    Panel("") {
        PeriodBar(period,date,choose,switch)
        Text("Gesamter Zeitraum", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Hint("Auch Tage vor Kontobeginn und zukünftige Tage zählen hier mit.")
        Meter("Haben / Soll",data)
        PairLine("Soll",duration(target))
        PairLine("Ist · gearbeitet",duration(worked))
        PairLine("Anrechnung",duration(credit))
        PairLine("Haben · Ist + Anrechnung",duration(worked+credit))
        PairLine("Differenz zum Soll",signed(worked+credit-target))
        PairLine("Brutto",duration(data.sumOf { it.gross }))
        PairLine("Pausen",duration(data.sumOf { it.pause }))
        Link("Wochenstunden ändern",Icons.Rounded.DateRange) { go("Arbeitszeitmodell") }
    }
    Panel("Überstundenkonto") {
        if (activity == null) {
            Hint(if (to < account) "Dieser Zeitraum liegt vor dem Kontobeginn am ${account.format(germanDate)}."
                else "Für diesen Zeitraum gibt es noch keine Kontotage. Das Konto reicht bis heute.")
        } else {
            Hint("Kontobewegung vom ${activity.from.format(germanDate)} bis ${activity.until.format(germanDate)}")
            PairLine("Haben minus Soll",signed(activity.earnedMinusTarget))
            PairLine("Davon Freizeitausgleich",duration(activity.timeOff))
            PairLine("Auszahlung",signed(activity.payouts))
            PairLine("Überträge & Korrekturen",signed(activity.otherAdjustments))
            PairLine("Kontobewegung",signed(activity.movement))
            PairLine("Stand bis ${activity.until.format(germanDate)}",prev?.let { signed(it + activity.movement) } ?: "…")
            prev?.let { activity.untilYesterday(it,data,account,now) }?.let { PairLine("Stand bis gestern",signed(it)) }
            Hint("Kontobeginn am ${account.format(germanDate)}. Der Stand enthält das volle Soll bis zum angezeigten Stichtag.")
        }
        Link("Übertrag oder Auszahlung",Icons.Rounded.AccountBalanceWallet) { go("Konto") }
    }
    val grouped = when (period) {
        "Jahr" -> data.groupBy { monthName(it.date) }
        "Monat" -> data.groupBy { "KW " + it.date.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR) }
        else -> data.groupBy { label(it.date) }
    }
    Bars("Arbeitszeit",grouped.map { it.key to it.value.sumOf { d -> d.net } })
    Bars("Pausen",grouped.map { it.key to it.value.sumOf { d -> d.pause } })
    if (prev != null && activity != null) {
        var running: Long = prev
        Bars("Zeitkonto im Verlauf",grouped.mapNotNull { (k,v) ->
            val part = v.filter { it.date in activity.from..activity.until }
            if (part.isEmpty()) null else { running += part.sumOf { it.delta }; k to running }
        },true)
    }
    Bars("Arbeitsorte",workGroups(rows,from.ms(),to.plusDays(1).ms(),"place",time))
    Bars("Unternehmen",workGroups(rows,from.ms(),to.plusDays(1).ms(),"company",time))
    TaskStats(rows,from,to)
    LeaveSummary(rows,date.year)
    Action("Bericht erstellen") { go("Export") }
}
