package io.github.xnicolas99.zeiterfassung

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.time.*

fun Context.tell(message: String) {
    Handler(Looper.getMainLooper()).post { Toast.makeText(applicationContext,message,Toast.LENGTH_LONG).show() }
}

@Composable
fun Panel(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title.isNotBlank()) Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
fun Field(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), label = { Text(label) },
        shape = RoundedCornerShape(14.dp))
}

@Composable
fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked,role = Role.Switch,onValueChange = onChange), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 8.dp))
        Switch(checked, null)
    }
}

@Composable
fun Action(label: String, onClick: () -> Unit) {
    FilledTonalButton(onClick, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(label) }
}

/** The activity theme is always light. In the dark app theme, platform dialogs need a dark context. */
@Composable
private fun dialogContext(): Context {
    val context = LocalContext.current
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return remember(context,dark) {
        if (dark) ContextThemeWrapper(context,android.R.style.Theme_Material_NoActionBar) else context
    }
}

@Composable
fun DateField(label: String, date: LocalDate, onChange: (LocalDate) -> Unit) {
    val context = dialogContext()
    OutlinedButton({
        DatePickerDialog(context, { _,y,m,d -> onChange(LocalDate.of(y,m+1,d)) },
            date.year,date.monthValue-1,date.dayOfMonth).show()
    }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Icon(Icons.Rounded.CalendarMonth,null)
        Spacer(Modifier.width(10.dp))
        Text("$label  ·  ${date.format(germanDate)}")
    }
}

@Composable
fun TimeField(label: String, time: LocalTime, onChange: (LocalTime) -> Unit) {
    val context = dialogContext()
    OutlinedButton({
        TimePickerDialog(context, { _,h,m -> onChange(LocalTime.of(h,m)) },time.hour,time.minute,true).show()
    }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Icon(Icons.Rounded.Schedule,null)
        Spacer(Modifier.width(10.dp))
        Text("$label  ·  ${time.withNano(0)}")
    }
}

@Composable
fun Choice(label: String, selected: String, options: List<String>, change: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedCard(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(12.dp),verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Hint(label)
                    Text(selected.ifEmpty { "Keine Auswahl" },fontWeight = FontWeight.Medium)
                }
                Icon(Icons.Rounded.ArrowDropDown,null)
            }
        }
        DropdownMenu(open, { open = false }) {
            options.distinct().forEach {
                DropdownMenuItem({ Text(it.ifEmpty { "Keine Auswahl" }) }, { change(it); open = false })
            }
        }
    }
}

@Composable
fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PairLine(label: String, value: String) {
    // Measure both texts at their natural width. Move the value below the label
    // before a long duration can squeeze the label down to individual letters.
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, Modifier.padding(end = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Link(label: String, icon: ImageVector, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon,null,tint = MaterialTheme.colorScheme.primary)
        Text(label,Modifier.weight(1f),fontWeight = FontWeight.Medium)
        Icon(Icons.Rounded.ChevronRight,null,tint = MaterialTheme.colorScheme.outline)
    }
}

class Writer(val context: Context, private val scope: CoroutineScope) {
    var saving by mutableStateOf(false)
    fun save(success: String = "Gespeichert", after: () -> Unit = {}, block: suspend Ledger.() -> Unit) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { ledger(context).block() }
                if (success.isNotBlank()) context.tell(success)
                after()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                diagnose(context, if (e is IllegalArgumentException) DiagnosticEvent.SAVE_REJECTED else DiagnosticEvent.SAVE_FAILED)
                context.tell(if (e is IllegalArgumentException || e is IllegalStateException)
                    e.message ?: "Bitte Eingaben prüfen." else "Speichern fehlgeschlagen. Speicher und Berechtigungen prüfen.")
            } finally { saving = false }
        }
    }
}

@Composable
fun rememberWriter(): Writer {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    return remember(context,scope) { Writer(context,scope) }
}
