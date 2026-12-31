package io.github.xnicolas99.zeiterfassung

import android.content.Intent
import android.content.res.Configuration
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.*

private val mint = Color(0xFF96F2CB)
private val ink = Color(0xFF102C29)
private val teal = Color(0xFF096958)
private val pale = Color(0xFFD4F5E7)
private val light = lightColorScheme(primary = teal, onPrimary = Color.White, primaryContainer = pale,
    onPrimaryContainer = ink, secondaryContainer = pale, onSecondaryContainer = teal,
    background = Color(0xFFF2F6F4), surface = Color.White, onSurface = ink, onBackground = ink,
    onSurfaceVariant = Color(0xFF526762), outline = Color(0xFF728580), outlineVariant = Color(0xFFDEE8E4),
    surfaceContainer = Color.White)
private val dark = darkColorScheme(primary = mint, onPrimary = ink, primaryContainer = teal,
    onPrimaryContainer = Color.White, secondaryContainer = Color(0xFF184B42), onSecondaryContainer = mint,
    background = Color(0xFF091714), surface = Color(0xFF132623), onSurface = Color(0xFFECFAF4),
    onSurfaceVariant = Color(0xFFB4CBC4), surfaceContainer = Color(0xFF132623))
private val tabs = linkedMapOf("Heute" to Icons.Rounded.Schedule,"Kalender" to Icons.Rounded.CalendarMonth,
    "Zeitachse" to Icons.Rounded.Timeline,"Auswertungen" to Icons.Rounded.BarChart,
    "Einstellungen" to Icons.Rounded.Settings)

private data class Route(
    val page: String, val date: LocalDate = LocalDate.now(),
    val period: String = when (page) {
        "Auswertungen" -> "Woche"
        "Urlaub" -> "Jahr"
        "Zeitachse" -> "Tag"
        else -> "Monat"
    },
    val scroll: Int = 0, val report: ReportKind = ReportKind.COMPACT
) : java.io.Serializable

@Composable
private fun MainTabs(page: String, short: Boolean, select: (String) -> Unit) {
    val font = LocalDensity.current.fontScale
    Surface(color = MaterialTheme.colorScheme.surface) {
        BoxWithConstraints(Modifier.fillMaxWidth().navigationBarsPadding()) {
            val compact = maxWidth < 345.dp * font && !short
            val groups = tabs.entries.chunked(if (compact) 3 else 5)
            Column {
                for (group in groups) {
                    Row(Modifier.fillMaxWidth().selectableGroup()) {
                        group.forEach { (name,icon) ->
                            val current = page == name
                            val title = when(name) {
                                "Auswertungen" -> "Statistik"
                                "Einstellungen" -> "Optionen"
                                else -> name
                            }
                            Column(Modifier.weight(1f).selectable(current, role = Role.Tab, onClick = { select(name) })
                                .heightIn(min = if (short) 48.dp else if (compact) 56.dp else 72.dp)
                                .padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center) {
                                val color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                Box(Modifier.background(if (current) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                    CircleShape).padding(horizontal = 14.dp, vertical = 3.dp)) {
                                    Icon(icon, if (short) title else null, tint = color)
                                }
                                if (!short) Text(title, fontSize = 12.sp, color = color, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun darkTheme(theme: String, system: Boolean) = theme == "Dunkel" || (theme == "System" && system)

/**
 * The app theme can differ from the system. Bar icons need contrast to what the app draws behind them.
 * The first call stays registered and runs again after configuration changes, so it reads the current choice.
 */
internal fun ComponentActivity.applySystemBars() {
    val transparent = android.graphics.Color.TRANSPARENT
    val style = SystemBarStyle.auto(transparent,transparent) { resources ->
        darkTheme(prefs(this).getString("theme","System") ?: "System",
            resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
    }
    enableEdgeToEdge(style,style)
}

/** Pages take their defaults from the journal. Without it they would show and save an empty state. */
@Composable
fun WorkLogApp(rows: List<Entry>?, request: Intent?, onRequestDone: () -> Unit) {
    if (rows != null) WorkLogScreen(rows,request,onRequestDone) else Loading()
}

@Composable
private fun Loading() {
    val theme = prefs(LocalContext.current).getString("theme","System") ?: "System"
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(300); slow = true }
    MaterialTheme(colorScheme = if (darkTheme(theme,isSystemInDarkTheme())) dark else light) {
        Surface(Modifier.fillMaxSize().semantics { contentDescription = "Journal wird geladen" },
            color = MaterialTheme.colorScheme.background) {
            // Usually Room answers within a few frames. An indicator would only flicker.
            if (slow) Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
    }
}

@Composable
fun WorkLogScreen(rows: List<Entry>, request: Intent?, onRequestDone: () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current as? ComponentActivity
    val options = prefs(context)
    var theme by remember { mutableStateOf(options.getString("theme","System") ?: "System") }
    val night = darkTheme(theme,isSystemInDarkTheme())
    var route by rememberSaveable { mutableStateOf(Route("Heute")) }
    var stack by rememberSaveable { mutableStateOf(listOf<Route>()) }
    val page = route.page
    val date = route.date
    val scroll = key(page) { rememberScrollState(route.scroll) }
    val guard = remember { NoteGuard() }
    val choose: (LocalDate) -> Unit = { route = route.copy(date = it) }
    val switch: (String) -> Unit = { route = route.copy(period = it) }
    val go: (String) -> Unit = { target ->
        if (target != page) guard.leave {
            val anchor = if (page == "Heute") LocalDate.now() else route.date
            stack = stack + route.copy(scroll = scroll.value)
            route = if (target == "Export") Route(target,anchor,route.period,
                report = if (page == "Urlaub") ReportKind.VACATION else ReportKind.COMPACT)
            else Route(target,anchor)
        }
    }
    fun back() {
        guard.leave {
            route = stack.lastOrNull() ?: Route("Heute")
            stack = stack.dropLast(1)
        }
    }
    BackHandler(page != "Heute") { back() }
    var lastIntent by rememberSaveable { mutableLongStateOf(0L) }
    LaunchedEffect(request) {
        if (request != null) {
            onRequestDone()
            val at = request.getLongExtra("at",0L)
            val target = request.getStringExtra("page")
            val fresh = at != 0L && lastIntent != at
            if (target != null || fresh) guard.leave {
                val anchor = if (fresh) at.local().toLocalDate() else route.date
                if (fresh) lastIntent = at
                if (target != null) {
                    stack = emptyList()
                    route = Route(target,anchor)
                } else choose(anchor)
            }
        }
    }
    val short = LocalConfiguration.current.screenHeightDp < 420
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    MaterialTheme(colorScheme = if (night) dark else light) {
        Scaffold(bottomBar = {
            if (!keyboard) MainTabs(page,short) { name ->
                if (page != name) guard.leave {
                    val anchor = if (page == "Heute" || name == "Heute") LocalDate.now() else route.date
                    stack = emptyList()
                    route = Route(name,anchor)
                }
            }
        }) { pad ->
            Box(Modifier.fillMaxSize().padding(pad).imePadding(),contentAlignment = Alignment.TopCenter) {
                val headerScrolls = short || keyboard
                Column(Modifier.widthIn(max = 720.dp).fillMaxWidth()
                    .then(if (headerScrolls) Modifier.verticalScroll(scroll) else Modifier)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp,vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (page !in tabs) IconButton(::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack,"Zurück") }
                        Column(Modifier.weight(1f)) {
                            if (page == "Heute") {
                                TodayTitle()
                                Hint("WorkLog  ·  Heute")
                            } else Text(page,style = if (short || LocalDensity.current.fontScale > 1.2f) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,fontWeight = FontWeight.Bold)
                        }
                        if (page == "Heute") {
                            IconButton({ go("Eintrag") }) { Icon(Icons.Rounded.AddCircleOutline,"Zeit nachtragen") }
                        }
                        if (page != "Export") IconButton({ go("Export") }) { Icon(Icons.Rounded.IosShare,"Export") }
                    }
                    key(page) {
                        Column(Modifier.fillMaxWidth().then(if (headerScrolls) Modifier else Modifier.verticalScroll(scroll))
                            .padding(start = 16.dp,end = 16.dp,top = 4.dp,bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            when (page) {
                                "Heute" -> Today(rows,go)
                                "Kalender" -> CalendarPage(rows,date,choose,go,route.period,switch)
                                "Zeitachse" -> TimelinePage(rows,date,choose,go)
                                "Eintrag" -> ManualPage(rows,date,::back)
                                "Auswertungen" -> AnalysisPage(rows,date,choose,go,route.period,switch)
                                "Konto" -> AccountPage(rows,date)
                                "Arbeitszeitmodell" -> ModelPage(rows)
                                "Hinweise" -> LimitsPage(rows)
                                "Profil" -> ProfilePage(rows,go)
                                "Diagnose" -> Diagnostics(rows,go)
                                "Diagnoseprotokoll" -> DiagnosticPage(go)
                                "Urlaub" -> VacationPage(rows,date,choose) { go("Export") }
                                "Standorte" -> LocationPage(rows)
                                "Tätigkeiten" -> TasksPage(rows,date)
                                "Notizen" -> NotesPage(rows,date,guard)
                                "Erinnerungen" -> ReminderPage()
                                "Updates" -> UpdatePage()
                                "Sicherung" -> BackupPage(rows)
                                "Export" -> ExportPage(rows,date,route.report,PeriodChoice.entries.first { it.title == route.period })
                                else -> SettingsPage(rows,go,theme) {
                                    theme = it
                                    options.edit().putString("theme",it).apply()
                                    activity?.applySystemBars()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TodayTitle() {
    val lifecycle = LocalLifecycleOwner.current
    var today by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                today = LocalDate.now()
                delay(15_000)
            }
        }
    }
    Text(today.format(DateTimeFormatter.ofPattern("EEEE, d. MMMM",Locale.GERMANY)),
        style = MaterialTheme.typography.titleLarge,fontWeight = FontWeight.Bold)
}

@Composable
private fun Today(rows: List<Entry>, go: (String) -> Unit) {
    val writer = rememberWriter()
    val context = LocalContext.current
    val state = remember(rows) { status(rows) }
    val clock = remember(rows) { rows.clocks() }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(rows) {
        while (true) {
            now = context.clockReading(if (state == "OFF") null else clock.lastOrNull()).timer
            delay(if (state == "OFF") 15_000 else 1000)
        }
    }
    val today = now.local().toLocalDate()
    val daily = remember(rows,today,now) { day(rows,today,now) }
    val month = today.withDayOfMonth(1)
    val monday = today.minusDays(today.dayOfWeek.value - 1L)
    val totals = remember(rows,today) {
        days(rows,minOf(month,monday),maxOf(today.withDayOfMonth(today.lengthOfMonth()),monday.plusDays(6)))
    }
    val account = remember(rows,today) { accountStart(rows,today) }
    val previous by produceState<Long?>(null,rows,today) {
        value = withContext(Dispatchers.Default) {
            days(rows,account,today.minusDays(1)).sumOf { it.delta }
        }
    }
    val profile = rows.active().lastOrNull { it.kind == "PROFILE" }
    val openStart = if (state == "OFF") null else clock.lastOrNull { it.kind == "START" }
    val start = openStart ?: profile
    val shownStart = openStart?.at ?: daily.start
    var editingStart by rememberSaveable { mutableStateOf(false) }
    val place = start?.str("place").orEmpty().ifBlank { start?.str("mode").orEmpty().ifBlank { "Arbeitsort wählen" } }
    var choice by rememberSaveable { mutableStateOf<Pair<String,ClockReading>?>(null) }
    fun savePunch(kind: String, reading: ClockReading, timer: Boolean?) {
        writer.save("") { clock(kind,reading = reading,useTimer = timer) }
    }
    fun punch(kind: String) {
        val reading = context.clockReading(if (state == "OFF") null else clock.lastOrNull())
        if (reading.deviates) choice = kind to reading else savePunch(kind,reading,null)
    }
    choice?.let { (kind,reading) ->
        ClockChoiceDialog(reading, { useTimer ->
            choice = null
            savePunch(kind,reading,useTimer)
        }, { choice = null })
    }
    val accent = if (state == "BREAK") Color(0xFFFFCE83) else mint
    val progress by animateFloatAsState(if (daily.target == 0L) 0f else
        (daily.net.toFloat() / daily.target).coerceIn(0f,1f),label = "Tagessoll")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
        .background(Brush.linearGradient(listOf(Color(0xFF123834),Color(0xFF075A4D))))
        .padding(18.dp),horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.background(Color.White.copy(alpha=.12f), CircleShape).padding(10.dp,6.dp),
                verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(8.dp).background(accent,CircleShape))
                Text(when(state) { "WORK" -> "In Arbeit"; "BREAK" -> "In Pause"; else -> if (daily.start != null) "Beendet" else "Bereit" },
                    color = Color.White,fontWeight = FontWeight.SemiBold,fontSize = 13.sp)
            }
            Spacer(Modifier.weight(1f))
            Icon(Icons.Rounded.Place,null,tint = accent,modifier = Modifier.size(17.dp))
            Text(place,Modifier.widthIn(max = 155.dp).clickable { go("Profil") }.padding(4.dp),
                maxLines = 1,overflow = TextOverflow.Ellipsis,color = Color.White,fontSize = 13.sp)
        }
        Box(Modifier.padding(top = 6.dp).size(208.dp),contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().padding(10.dp)) {
                val pen = Stroke(10.dp.toPx(),cap = StrokeCap.Round)
                drawArc(Color.White.copy(.16f),135f,270f,false,style=pen)
                drawArc(accent,135f,270f*progress,false,style=pen)
                for (i in 0..48) {
                    val angle = (135 + i * 270.0 / 48) * PI / 180
                    val unit = Offset(cos(angle).toFloat(),sin(angle).toFloat())
                    val r = size.width / 2 - 13.dp.toPx()
                    drawLine(Color.White.copy(if (i % 6 == 0) .75f else .3f),
                        center + unit*r,center + unit*(r - (if (i % 6 == 0) 7 else 3).dp.toPx()),1.dp.toPx())
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("NETTO HEUTE",fontSize = 11.sp,letterSpacing = 1.4.sp,color = pale)
                Text(duration(daily.net),fontSize = 39.sp,fontWeight = FontWeight.SemiBold,color = Color.White,letterSpacing = (-1).sp)
                Text("Soll  ${duration(daily.target)}",fontSize = 14.sp,color = accent)
            }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 16.dp),horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("Beginn" to (shownStart?.let { stamp(it).substring(11,16) } ?: "–:–"),
                "Pause" to duration(daily.pause),"Zeitkonto" to (previous?.let { signed(currentBalance(account,daily,it)) } ?: "…"))
                .forEach { (key,value) ->
                    Column(Modifier.weight(1f),horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(key,color = pale,fontSize = 12.sp)
                        Text(value,color = Color.White,fontWeight = FontWeight.Bold,fontSize = 18.sp)
                    }
                }
        }
        // The balance above already owes today's full target. Show where the account stood before it.
        previous?.takeIf { account < today }?.let {
            Text("Zeitkonto bis gestern  ·  ${signed(it)}",Modifier.fillMaxWidth().padding(bottom = 16.dp),
                color = Color.White,fontSize = 13.sp,textAlign = TextAlign.Center)
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stackButtons = state != "OFF" && maxWidth < 290.dp * LocalDensity.current.fontScale
            @Composable fun primary(modifier: Modifier) {
                Button({ punch(when(state) { "WORK" -> "PAUSE"; "BREAK" -> "RESUME"; else -> "START" }) },
                    modifier.heightIn(min = 54.dp),enabled = !writer.saving,
                    colors = ButtonDefaults.buttonColors(containerColor = accent,contentColor = ink),
                    contentPadding = PaddingValues(8.dp)) {
                    Icon(if (state == "WORK") Icons.Rounded.Pause else Icons.Rounded.PlayArrow,null)
                    Spacer(Modifier.width(4.dp))
                    Text(when(state) { "WORK" -> "Pause beginnen"; "BREAK" -> "Pause beenden"; else -> "Arbeit beginnen" },
                        fontWeight = FontWeight.Bold)
                }
            }
            @Composable fun finish(modifier: Modifier) {
                Button({ punch("END") },modifier.heightIn(min = 54.dp), enabled = !writer.saving,
                    contentPadding = PaddingValues(6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(.15f),contentColor = Color.White)) {
                    Icon(Icons.Rounded.Stop,null)
                    Spacer(Modifier.width(4.dp))
                    Text("Feierabend")
                }
            }
            if (stackButtons) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                primary(Modifier.fillMaxWidth())
                finish(Modifier.fillMaxWidth())
            } else Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                primary(Modifier.weight(1f))
                if (state != "OFF") finish(Modifier.weight(.85f))
            }
        }
        TextButton(
            onClick = { editingStart = true },
            enabled = !writer.saving,
            colors = ButtonDefaults.textButtonColors(contentColor = pale)
        ) {
            Icon(Icons.Rounded.MoreTime, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (state == "OFF") "Arbeitsbeginn nachtragen" else "Arbeitsbeginn ändern")
        }
    }
    if (editingStart) WorkStartDialog(openStart, writer) { editingStart = false }
    Panel("Fortschritt") {
        fun updated(period: List<Day>) = period.map { if (it.date == today) daily else it }
        Meter("Woche", updated(totals.filter { it.date in monday..monday.plusDays(6) }))
        Meter("Monat", updated(totals.filter { it.date.month == today.month }))
    }
    val alerts = remember(rows,now/60_000) { warnings(rows,today,now) }
    if (alerts.isNotEmpty() || abs(now-System.currentTimeMillis()) > 60_000) Panel("Zur Orientierung") {
        alerts.forEach { Text(it) }
        if (abs(now-System.currentTimeMillis()) > 60_000) Text("Systemzeit weicht vom laufenden Timer ab.")
        Link("Hinweise anpassen",Icons.Rounded.Info) { go("Hinweise") }
    }
    var setup by remember { mutableStateOf(!prefs(context).getBoolean("setup",false)) }
    if (setup) Panel("WorkLog einrichten") {
        Text("Voreingestellt sind 40 Stunden von Montag bis Freitag und die Feiertage in Schleswig-Holstein.")
        Action("Einrichtung starten") { go("Diagnose") }
        TextButton({ setup = false; prefs(context).edit().putBoolean("setup",true).apply() }) { Text("Ausblenden") }
    }
    Panel("Schnellzugriff") {
        Link("Tätigkeiten",Icons.Rounded.TaskAlt) { go("Tätigkeiten") }
        Link("Notizen",Icons.Rounded.EditNote) { go("Notizen") }
        Link("Urlaub",Icons.Rounded.BeachAccess) { go("Urlaub") }
        Link("Zeit nachtragen",Icons.Rounded.MoreTime) { go("Eintrag") }
    }
}

fun signed(seconds: Long) = (if (seconds > 0) "+" else "") + duration(seconds)

@Composable
fun Meter(label: String, data: List<Day>) {
    val done = data.sumOf { it.net + it.credit }
    val total = data.sumOf { it.target }
    PairLine(label,"${duration(done)} / ${duration(total)}")
    LinearProgressIndicator(progress = { if (total > 0) (done.toFloat()/total).coerceIn(0f,1f) else 0f },
        modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
        color = MaterialTheme.colorScheme.primary,trackColor = MaterialTheme.colorScheme.surfaceVariant)
}

internal fun currentBalance(start: LocalDate, today: Day, previous: Long) =
    if (today.date < start) 0L else previous + today.delta

@Composable
internal fun ClockChoiceDialog(reading: ClockReading, choose: (Boolean) -> Unit, cancel: () -> Unit) {
    AlertDialog(onDismissRequest = cancel, title = { Text("Uhrzeit prüfen") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Die Gerätezeit hat sich gegenüber dem laufenden Timer verschoben. Welche Zeit soll für diese Buchung gelten?")
            Action("Timer · ${stamp(reading.timer)}") { choose(true) }
            Action("Gerätezeit · ${stamp(reading.wall)}") { choose(false) }
        }
    },confirmButton = { TextButton(cancel) { Text("Abbrechen") } })
}
