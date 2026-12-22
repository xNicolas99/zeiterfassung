package io.github.xnicolas99.zeiterfassung

import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.BackHandler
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

@Composable
fun WorkLogScreen(rows: List<Entry>, request: Intent?) {
    val context = LocalContext.current
    val options = prefs(context)
    var theme by remember { mutableStateOf(options.getString("theme","System") ?: "System") }
    val night = theme == "Dunkel" || (theme == "System" && isSystemInDarkTheme())
    var page by rememberSaveable { mutableStateOf(request?.getStringExtra("page") ?: "Heute") }
    var selected by rememberSaveable { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    var stack by rememberSaveable { mutableStateOf(listOf<String>()) }
    val date = LocalDate.ofEpochDay(selected)
    val choose: (LocalDate) -> Unit = { selected = it.toEpochDay() }
    val go: (String) -> Unit = { target ->
        if (target != page) {
            if (page == "Heute") choose(LocalDate.now())
            stack = stack + page
            page = target
        }
    }
    fun back() {
        page = stack.lastOrNull() ?: "Heute"
        stack = stack.dropLast(1)
    }
    BackHandler(page != "Heute") { back() }
    var lastIntent by rememberSaveable { mutableLongStateOf(0L) }
    LaunchedEffect(request) {
        if (request != null) {
            val at = request.getLongExtra("at",0L)
            if (at != 0L && lastIntent != at) { choose(at.local().toLocalDate()); lastIntent = at }
            request.getStringExtra("page")?.let { page = it; request.removeExtra("page") }
        }
    }
    MaterialTheme(colorScheme = if (night) dark else light) {
        Scaffold(bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface,tonalElevation = 0.dp) {
                tabs.entries.forEach { (name,icon) ->
                    NavigationBarItem(selected = page == name, onClick = {
                        if (page == "Heute" || name == "Heute") choose(LocalDate.now())
                        stack = emptyList()
                        page = name
                    }, icon = { Icon(icon,name) }, label = {
                        Text(when(name) { "Auswertungen" -> "Statistik"; "Einstellungen" -> "Optionen"; else -> name },
                            fontSize = 11.sp,maxLines = 1, overflow = TextOverflow.Ellipsis)
                    })
                }
            }
        }) { pad ->
            Box(Modifier.fillMaxSize().padding(pad).imePadding(),contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp,vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (page !in tabs) IconButton(::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack,"Zurück") }
                        Column(Modifier.weight(1f)) {
                            if (page == "Heute") {
                                Text(LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d. MMMM",Locale.GERMANY)),
                                    style = MaterialTheme.typography.titleLarge,fontWeight = FontWeight.Bold)
                                Hint("WorkLog  ·  Heute")
                            } else Text(page,style = MaterialTheme.typography.headlineSmall,fontWeight = FontWeight.Bold)
                        }
                        if (page == "Heute") {
                            IconButton({ go("Eintrag") }) { Icon(Icons.Rounded.AddCircleOutline,"Zeit nachtragen") }
                        }
                        if (page != "Export") IconButton({ go("Export") }) { Icon(Icons.Rounded.IosShare,"Export") }
                    }
                    key(page) {
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                            .padding(start = 16.dp,end = 16.dp,top = 4.dp,bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            when (page) {
                                "Heute" -> Today(rows,go)
                                "Kalender" -> CalendarPage(rows,date,choose,go)
                                "Zeitachse" -> TimelinePage(rows,date,choose,go)
                                "Eintrag" -> ManualPage(rows,date,::back)
                                "Auswertungen" -> AnalysisPage(rows,date,choose,go)
                                "Konto" -> AccountPage(rows,date)
                                "Arbeitszeitmodell" -> ModelPage(rows)
                                "Hinweise" -> LimitsPage(rows)
                                "Profil" -> ProfilePage(rows,go)
                                "Diagnose" -> Diagnostics(rows,go)
                                "Diagnoseprotokoll" -> DiagnosticPage(go)
                                "Urlaub" -> VacationPage(rows,date,go)
                                "Standorte" -> LocationPage(rows)
                                "Tätigkeiten" -> TasksPage(rows,date)
                                "Notizen" -> NotesPage(rows,date)
                                "Erinnerungen" -> ReminderPage()
                                "Updates" -> UpdatePage()
                                "Sicherung" -> BackupPage(rows)
                                "Export" -> ExportPage(rows,date)
                                else -> SettingsPage(rows,go,theme) {
                                    theme = it
                                    options.edit().putString("theme",it).apply()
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
private fun Today(rows: List<Entry>, go: (String) -> Unit) {
    val writer = rememberWriter()
    val context = LocalContext.current
    val state = remember(rows) { status(rows) }
    val clock = remember(rows) { rows.clocks() }
    val boot = remember { Settings.Global.getInt(context.contentResolver,Settings.Global.BOOT_COUNT,-1) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(rows) {
        while (true) {
            now = liveNow(if (state == "OFF") null else clock.lastOrNull(),
                System.currentTimeMillis(),SystemClock.elapsedRealtime(),boot)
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
    val previous by produceState<Long?>(null,rows,today) {
        value = withContext(Dispatchers.Default) {
            days(rows,accountStart(rows,today),today.minusDays(1)).sumOf { it.delta }
        }
    }
    val profile = rows.active().lastOrNull { it.kind == "PROFILE" }
    val openStart = if (state == "OFF") null else clock.lastOrNull { it.kind == "START" }
    val start = openStart ?: profile
    val shownStart = openStart?.at ?: daily.start
    var editingStart by rememberSaveable { mutableStateOf(false) }
    val place = start?.str("place").orEmpty().ifBlank { start?.str("mode").orEmpty().ifBlank { "Arbeitsort wählen" } }
    fun punch(kind: String) {
        val at = System.currentTimeMillis()
        writer.save("") { clock(kind,at) }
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
                "Pause" to duration(daily.pause),"Zeitkonto" to (previous?.let { signed(it + daily.delta) } ?: "…"))
                .forEach { (key,value) ->
                    Column(Modifier.weight(1f),horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(key,color = pale,fontSize = 12.sp)
                        Text(value,color = Color.White,fontWeight = FontWeight.Bold,fontSize = 18.sp)
                    }
                }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button({ punch(when(state) { "WORK" -> "PAUSE"; "BREAK" -> "RESUME"; else -> "START" }) },
                Modifier.weight(1f).heightIn(min = 54.dp), enabled = !writer.saving,
                colors = ButtonDefaults.buttonColors(containerColor = accent,contentColor = ink),
                contentPadding = PaddingValues(8.dp)) {
                Icon(if (state == "WORK") Icons.Rounded.Pause else Icons.Rounded.PlayArrow,null)
                Text(when(state) { "WORK" -> "Pause beginnen"; "BREAK" -> "Pause beenden"; else -> "Arbeit beginnen" },
                    fontWeight = FontWeight.Bold)
            }
            if (state != "OFF") Button({ punch("END") },Modifier.weight(.85f).heightIn(min = 54.dp),
                enabled = !writer.saving,contentPadding = PaddingValues(6.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(.15f),contentColor = Color.White)) {
                Icon(Icons.Rounded.Stop,null)
                Text("Feierabend")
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
    val alerts = remember(rows,now/60_000) { warnings(rows,today) }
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
