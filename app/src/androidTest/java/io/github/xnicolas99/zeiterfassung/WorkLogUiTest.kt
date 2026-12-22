package io.github.xnicolas99.zeiterfassung

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkLogUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun weekAndModelAreReachableWithoutPermissions() {
        ui.onNodeWithText("Statistik").performClick()
        ui.onNodeWithText("Ist · gearbeitet").assertExists()
        ui.onNodeWithText("Haben · Ist + Anrechnung").assertExists()
        ui.onNodeWithText("Wochenstunden ändern").performScrollTo().performClick()
        ui.onNodeWithText("Arbeitszeitmodell").assertExists()
        ui.onNodeWithText("Wochenstunden").performTextReplacement("37,5")
        ui.onNodeWithText("07:30").assertExists()
        ui.onNodeWithText("162:30").assertExists()
    }

    /** Opt in only on a fresh disposable emulator. Leaves all test journal versions intact. */
    @Test fun liveStartBreakResumeFinishAndReopen() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("worklogUi") == "yes")
        val store = ledger(ui.activity)
        Assume.assumeTrue(runBlocking { store.rows().isEmpty() })
        fun await(text: String) {
            ui.waitUntil(90000L) { ui.onAllNodes(hasText(text) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        }
        for (caption in listOf("Arbeit beginnen","Pause beginnen","Pause beenden","Feierabend")) {
            await(caption)
            ui.onNodeWithText(caption).performScrollTo().performClick()
            // The finish action is visible both during a break and after resuming.
            if (caption == "Pause beenden") await("Pause beginnen")
        }
        await("Arbeit beginnen")
        ui.activityRule.scenario.recreate()
        await("Arbeit beginnen")
        val rows = runBlocking { store.rows() }
        Assert.assertEquals(listOf("START","PAUSE","RESUME","END"),rows.clocks().map { it.kind })
        Assert.assertTrue(verifyChain(rows))
    }
}
