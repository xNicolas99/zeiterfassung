package io.github.xnicolas99.zeiterfassung

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDate
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Forms filled from existing entries. Nothing is written to the journal. */
@RunWith(AndroidJUnit4::class)
class SavedFormUiTest {
    @get:Rule val ui = createComposeRule()
    private val date = LocalDate.of(2026, 3, 4)

    private fun entry(kind: String, data: JSONObject) = Entry(1, "synthetic", kind, date.ms() + 8 * 3_600_000L,
        "UTC", date.ms(), "Test", "", false, data.toString(), "", "", 0, 0)

    /** Like MainActivity, the content is composed before Room delivers the journal. */
    private fun show(entry: Entry, content: @Composable (List<Entry>) -> Unit) = StateRestorationTester(ui).apply {
        setContent {
            var rows by remember { mutableStateOf(emptyList<Entry>()) }
            var opened by rememberSaveable { mutableStateOf(false) }
            LaunchedEffect(Unit) { rows = listOf(entry); opened = true }
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) { if (opened) content(rows) }
            }
        }
    }

    private fun open(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()

    @Test fun savedLimitsStayVisibleAfterRestoration() {
        val limits = entry("LIMITS", JSONObject().put("max", 8).put("geo", false))
        val state = show(limits) { LimitsPage(it) }
        ui.onNodeWithText("Arbeitstag in Stunden").assertTextContains("8")
        state.emulateSavedInstanceStateRestore()
        ui.onNodeWithText("Arbeitstag in Stunden").assertTextContains("8")
        ui.onAllNodes(isToggleable()).onLast().assertIsOff()
    }

    @Test fun clockCorrectionStaysOpenAfterRestoration() {
        val state = show(entry("START", JSONObject())) { rows -> TimelinePage(rows, date, {}, {}) }
        open("Korrigieren")
        ui.onNodeWithText("Änderungsgrund (optional)").performScrollTo().performTextReplacement("Beispiel")
        state.emulateSavedInstanceStateRestore()
        ui.onNodeWithText("Änderungsgrund (optional)").assertTextContains("Beispiel")
    }

    @Test fun vacationEditStaysOpenAfterRestoration() {
        val leave = entry("LEAVE", JSONObject().put("date", "2026-03-04").put("until", "2026-03-06")
            .put("end", LocalDate.of(2026, 3, 6).ms()).put("state", leaveStates.first()))
        val state = show(leave) { rows -> VacationPage(rows, date, {}, {}) }
        open("Status, Antrag und Anhänge")
        open("Zeitraum oder Status ändern")
        ui.onNodeWithText("Notiz zum Antrag").performScrollTo().performTextReplacement("Beispielantrag")
        state.emulateSavedInstanceStateRestore()
        ui.onNodeWithText("Notiz zum Antrag").assertTextContains("Beispielantrag")
    }
}
