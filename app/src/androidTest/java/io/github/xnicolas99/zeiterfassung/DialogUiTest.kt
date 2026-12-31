package io.github.xnicolas99.zeiterfassung

import android.util.TypedValue
import android.view.View
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate
import java.time.LocalTime
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DialogUiTest {
    @get:Rule val ui = createComposeRule()
    private val date = LocalDate.of(2026, 3, 4)

    /** Background brightness of the platform dialog behind the field. */
    private fun brightness(field: String): Float {
        ui.onNodeWithText(field).performClick()
        var result = -1f
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val dialog = WindowInspector.getGlobalWindowViews().single { it.findViewById<View>(android.R.id.button1) != null }
            val color = TypedValue()
            assertTrue(dialog.context.theme.resolveAttribute(android.R.attr.colorBackground, color, true))
            result = Color(if (color.resourceId != 0) dialog.context.getColor(color.resourceId) else color.data).luminance()
            dialog.findViewById<View>(android.R.id.button2).performClick()
        }
        ui.waitForIdle()
        return result
    }

    private fun showFields(dark: Boolean) = ui.setContent {
        MaterialTheme(if (dark) darkColorScheme() else lightColorScheme()) {
            Column {
                DateField("Tag", date) {}
                TimeField("Zeit", LocalTime.of(8, 0)) {}
            }
        }
    }

    @Test fun pickersAreDarkInTheDarkTheme() {
        showFields(dark = true)
        assertTrue(brightness("Tag  ·  04.03.2026") < 0.2f)
        assertTrue(brightness("Zeit  ·  08:00") < 0.2f)
    }

    @Test fun pickersAreLightInTheLightTheme() {
        showFields(dark = false)
        assertTrue(brightness("Tag  ·  04.03.2026") > 0.8f)
        assertTrue(brightness("Zeit  ·  08:00") > 0.8f)
    }

    @Test fun documentIsOnlyCancelledAfterConfirmation() {
        val file = Entry(1, "synthetic", "FILE", date.ms(), "UTC", date.ms(), "Test", "", false,
            JSONObject().put("name", "beispiel.pdf").put("mime", "application/pdf").put("sha256", "a".repeat(64))
                .put("date", date.toString()).put("link", "").toString(), "", "", 0, 0)
        ui.setContent {
            MaterialTheme { Column(Modifier.verticalScroll(rememberScrollState())) { Attach(listOf(file), date, "") } }
        }
        ui.onNodeWithText("Stornieren").performScrollTo().performClick()
        ui.onNodeWithText("Anhang stornieren?").assertExists()
        ui.onNodeWithText("„beispiel.pdf“", substring = true).assertExists()
        ui.onNodeWithText("Abbrechen").performClick()
        ui.onNodeWithText("Anhang stornieren?").assertDoesNotExist()
        ui.onNodeWithText("beispiel.pdf").assertExists()
    }

    @Test fun accountBookingIsOnlyCancelledAfterConfirmation() {
        val booking = Entry(1, "synthetic", "ADJUST", date.ms(), "UTC", date.ms(), "Test", "Beispielgrund", false,
            JSONObject().put("seconds", 16_200).put("type", "Übertrag").put("date", date.toString()).toString(), "", "", 0, 0)
        ui.setContent {
            MaterialTheme { Column(Modifier.verticalScroll(rememberScrollState())) { AccountPage(listOf(booking), date) } }
        }
        ui.onNodeWithText("Stornieren").performScrollTo().performClick()
        ui.onNodeWithText("Storno bestätigen").assertExists()
        ui.onNodeWithText("Übertrag vom 04.03.2026 über +04:30", substring = true).assertExists()
        ui.onNodeWithText("Abbrechen").performClick()
        ui.onNodeWithText("Storno bestätigen").assertDoesNotExist()
    }
}
