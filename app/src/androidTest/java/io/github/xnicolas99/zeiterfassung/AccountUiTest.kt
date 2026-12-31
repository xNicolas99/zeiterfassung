package io.github.xnicolas99.zeiterfassung

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDate
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Synthetic entries only. Nothing is written to the journal. */
@RunWith(AndroidJUnit4::class)
class AccountUiTest {
    @get:Rule val ui = createComposeRule()
    private val today = LocalDate.now()

    private fun entry(id: String, kind: String, date: LocalDate, data: JSONObject = JSONObject()) =
        Entry(1, id, kind, date.ms(), "UTC", date.ms(), "Test", "", false, data.put("date", date.toString()).toString(), "", "", 0, 0)

    /** A holiday has no open target, so the account until yesterday is exactly the carry-over. */
    private fun rows(start: LocalDate) = listOf(entry("account", "ACCOUNT", start),
        entry("free", "ABSENCE", start, JSONObject().put("type", "Feiertag").put("credit", true)),
        entry("carry", "ADJUST", start, JSONObject().put("type", "Übertrag").put("seconds", 9_000)))

    private fun waitFor(text: String) = ui.waitUntil(5_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test fun todayShowsTheBalanceUntilYesterday() {
        ui.setContent { WorkLogScreen(rows(today.minusDays(1)), null) {} }
        waitFor("Zeitkonto bis gestern  ·  +02:30")
    }

    @Test fun statisticsShowTheBalanceUntilYesterday() {
        ui.setContent {
            MaterialTheme { Column(Modifier.verticalScroll(rememberScrollState())) {
                AnalysisPage(rows(today.minusDays(1)), today, {}, {}, "Tag", {})
            } }
        }
        waitFor("Stand bis gestern")
        ui.onNodeWithText("+02:30").assertExists()
    }

    @Test fun accountStartingTodayHasNoBalanceUntilYesterday() {
        ui.setContent { WorkLogScreen(rows(today), null) {} }
        ui.onNodeWithText("Fortschritt").assertExists()
        ui.waitForIdle()
        ui.onNodeWithText("Zeitkonto bis gestern", substring = true).assertDoesNotExist()
    }
}
