package io.github.xnicolas99.zeiterfassung

import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.TimePicker
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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

    @Test fun limitDraftSurvivesRecreation() {
        ui.onNodeWithText("Optionen").performClick()
        open("Arbeitszeithinweise")
        ui.onNodeWithText("Arbeitstag in Stunden").performScrollTo().performTextReplacement("8")
        ui.onAllNodes(isToggleable()).onFirst().performScrollTo().performClick().assertIsOff()
        ui.activityRule.scenario.recreate()
        ui.onNodeWithText("Arbeitstag in Stunden").assertTextContains("8")
        ui.onAllNodes(isToggleable()).onFirst().assertIsOff()
    }

    @Test fun vacationDraftsSurviveRecreation() {
        ui.onNodeWithText("Optionen").performClick()
        open("Urlaub")
        open("Urlaub planen")
        ui.onNodeWithText("Notiz zum Antrag").performScrollTo().performTextReplacement("Beispielantrag")
        ui.onNode(isToggleable()).performScrollTo().performClick()
        open("Anspruch und Übertrag ändern")
        ui.onNodeWithText("Vertragliche Tage").performScrollTo().performTextReplacement("30")
        ui.activityRule.scenario.recreate()
        ui.onNodeWithText("Notiz zum Antrag").assertTextContains("Beispielantrag")
        ui.onNode(isToggleable()).assertIsOn()
        ui.onNodeWithText("Vertragliche Tage").assertTextContains("30")
    }

    @Test fun manualTimesSurviveRecreation() {
        ui.onNodeWithContentDescription("Zeit nachtragen").performClick()
        pickHour("Beginn  ·  08:00", 6)
        pickHour("Ende  ·  16:00", 14)
        ui.activityRule.scenario.recreate()
        ui.onNodeWithText("Beginn  ·  06:00").assertExists()
        ui.onNodeWithText("Ende  ·  14:00").assertExists()
    }

    /** Uses the platform dialog behind the field. */
    private fun pickHour(field: String, hour: Int) {
        open(field)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val dialog = WindowInspector.getGlobalWindowViews().first { it.timePicker() != null }
            dialog.timePicker()!!.hour = hour
            dialog.findViewById<View>(android.R.id.button1).performClick()
        }
        ui.waitForIdle()
    }

    private fun View.timePicker(): TimePicker? = this as? TimePicker ?: (this as? ViewGroup)?.let { group ->
        (0 until group.childCount).firstNotNullOfOrNull { group.getChildAt(it).timePicker() }
    }
}
