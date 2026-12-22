package io.github.xnicolas99.zeiterfassung

import android.app.Activity
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.app.ActivityOptionsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GeoControlsUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun cancellingPermissionKeepsCoordinatesAndShowsNextStepAboveAddress() {
        val cancelled = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?
                ) {
                    dispatchResult(requestCode, Activity.RESULT_CANCELED, null)
                }
            }
        }
        ui.setContent {
            val host = LocalContext.current
            val denied = remember(host) {
                object : ContextWrapper(host) {
                    override fun checkSelfPermission(permission: String) = PackageManager.PERMISSION_DENIED
                }
            }
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides cancelled, LocalContext provides denied) {
                Column(Modifier.verticalScroll(rememberScrollState())) { PlaceEditor(null, emptyList()) {} }
            }
        }
        ui.onNodeWithText("Breitengrad").performScrollTo().performTextReplacement("0.001")
        ui.onNodeWithText("Aktuellen Standort verwenden").performScrollTo().performClick()
        val feedback = ui.onNodeWithText("Für diese Funktion ist der genaue Standort erforderlich.")
        feedback.performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Standortberechtigung prüfen").assertHasClickAction()
        ui.onNodeWithText("0.001").assertExists()
        ui.onNodeWithText("Ort auf Karte wählen").assertHasClickAction()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun mapCenterSupportsKeyboardAndAccessibilityWithoutOpeningOnlineMap() {
        var choices = 0
        lateinit var input: InputModeManager
        ui.setContent {
            input = LocalInputModeManager.current
            Column { MapCenterAction { choices++ } }
        }
        // The preceding tap can leave Android in touch mode. A Material button
        // needs keyboard mode before it can receive keyboard focus.
        ui.runOnIdle { check(input.requestInputMode(InputMode.Keyboard)) }
        val button = ui.onNodeWithText("Kartenmitte als Arbeitsort übernehmen")
        button.assertHasClickAction().performSemanticsAction(SemanticsActions.RequestFocus)
        button.assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        ui.runOnIdle { assertEquals(1, choices) }
        button.performSemanticsAction(SemanticsActions.OnClick)
        ui.runOnIdle { assertEquals(2, choices) }
    }

    @Test fun setupLinksEachNotificationChannelSeparately() {
        ui.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) { Diagnostics(emptyList()) {} }
        }
        for (title in listOf("Erinnerungen", "Zeiterfassung", "Ankunft und Abfahrt")) {
            ui.onNodeWithText("Kanal „$title“ öffnen").performScrollTo().assertHasClickAction()
        }
    }
}
