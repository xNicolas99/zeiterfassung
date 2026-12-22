package io.github.xnicolas99.zeiterfassung

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDate
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun open(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()

    @Test fun payoutKeepsDirectionAcrossRecreation() {
        ui.onNodeWithText("Optionen").performClick()
        open("Zeitkonto & Überträge")
        open("Übertrag")
        ui.onNodeWithText("Auszahlung").performClick()
        ui.onNodeWithText("Stunden (z. B. 4:30)").performScrollTo().performTextReplacement("2")
        ui.onNodeWithText("Begründung").performTextReplacement("Beispiel")
        ui.activityRule.scenario.recreate()
        ui.onNodeWithText("Auszahlung").assertExists()
        ui.onNodeWithText("Beispiel").assertExists()
        ui.onNodeWithText("−02:00").assertExists()
    }

    @Test fun weekDraftSurvivesDateChangeAndRecreation() {
        ui.onNodeWithText("Optionen").performClick()
        ui.onNodeWithText("Wochenstunden  ·",substring=true).performScrollTo().performClick()
        ui.onNodeWithText("Wochenstunden").performTextReplacement("31")
        if (LocalDate.now().dayOfWeek.value != 1) open("Ab Wochenbeginn übernehmen")
        ui.onNodeWithContentDescription("Montag").assertIsOn()
        ui.activityRule.scenario.recreate()
        ui.onNodeWithText("31:00").assertExists()
        ui.onNodeWithContentDescription("Samstag").assertIsOff()
    }

    @Test fun annualReportAndBackKeepSelection() {
        ui.onNodeWithText("Statistik").performClick()
        open("Jahr")
        ui.onNodeWithContentDescription("Zurückblättern").performClick()
        val year = LocalDate.now().year - 1
        open("Bericht erstellen")
        ui.onNodeWithText("01.01.$year – 31.12.$year").assertExists()
        ui.onNodeWithContentDescription("Zurück").performClick()
        ui.onNodeWithText(year.toString()).assertExists()
    }

    @Test fun vacationOpensMatchingYearAndReport() {
        ui.onNodeWithText("Optionen").performClick()
        open("Urlaub")
        ui.onNodeWithContentDescription("Folgejahr").performClick()
        open("Zum PDF-Export")
        val year = LocalDate.now().year + 1
        ui.onNodeWithText("01.01.$year – 31.12.$year").assertExists()
        ui.onNodeWithText("Urlaubsnachweis").assertIsSelected()
    }
}
