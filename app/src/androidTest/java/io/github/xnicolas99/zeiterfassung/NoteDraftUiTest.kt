package io.github.xnicolas99.zeiterfassung

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NoteDraftUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Before fun loaded() = ui.awaitJournal()

    @Test fun draftSurvivesRecreationAndDiscardNeedsConfirmation() {
        val text = "Synthetische Notiz zum Testen"
        ui.onNodeWithText("Zeitachse").performClick()
        ui.onNodeWithText("Notizen & Anhänge").performScrollTo().performClick()
        ui.onNodeWithText("Tätigkeit, Ticket oder Besonderheit").performScrollTo().performTextReplacement(text)
        ui.waitForIdle()
        ui.activityRule.scenario.recreate()
        ui.awaitJournal()
        ui.waitUntil(20000L) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Notiz speichern").assertIsEnabled()

        ui.onNodeWithContentDescription("Zurück").performClick()
        ui.onNodeWithText("Entwurf verwerfen?").assertExists()
        ui.onNodeWithText("Weiter bearbeiten").performClick()
        ui.onNodeWithText(text).assertExists()
        ui.onNodeWithContentDescription("Zurück").performClick()
        ui.onNodeWithText("Verwerfen").performClick()
        ui.onNodeWithText("Notizen & Anhänge").assertExists()
        ui.onNodeWithText(text).assertDoesNotExist()
    }
}
