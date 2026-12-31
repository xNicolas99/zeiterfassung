package io.github.xnicolas99.zeiterfassung

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationUiTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val deviceZone = TimeZone.getDefault()

    @After fun restoreZone() = TimeZone.setDefault(deviceZone)

    private fun notification() = Intent(ApplicationProvider.getApplicationContext<Context>(), MainActivity::class.java)
        .putExtra("page", "Sicherung")

    private fun title() = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMANY))

    /** Moves the local date without touching the device clock. One of the two zones always has another date. */
    private fun changeDate() {
        val today = LocalDate.now()
        TimeZone.setDefault(TimeZone.getTimeZone(
            listOf("Etc/GMT+12", "Pacific/Kiritimati").first { LocalDate.now(ZoneId.of(it)) != today }))
    }

    @Test fun notificationTargetIsNotReopenedAfterRecreation() {
        ActivityScenario.launch<MainActivity>(notification()).use { scenario ->
            ui.awaitJournal()
            ui.onNodeWithText("Sicherung").assertExists()
            ui.onNodeWithText("Statistik").performClick()
            scenario.recreate()
            ui.awaitJournal()
            ui.onNodeWithText("Ist · gearbeitet").assertExists()
        }
    }

    @Test fun repeatedNotificationOpensItsTargetAgain() {
        ActivityScenario.launch<MainActivity>(notification()).use { scenario ->
            ui.awaitJournal()
            ui.onNodeWithText("Statistik").performClick()
            scenario.recreate()
            ui.awaitJournal()
            scenario.onActivity {
                InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, notification())
            }
            ui.onNodeWithText("Sicherung").assertExists()
        }
    }

    @Test fun todayTitleChangesWhileOpen() {
        ActivityScenario.launch(MainActivity::class.java).use {
            ui.awaitJournal()
            ui.onNodeWithText(title()).assertExists()
            changeDate()
            ui.mainClock.advanceTimeBy(20_000)
            ui.onNodeWithText(title()).assertExists()
        }
    }

    @Test fun todayTitleIsCurrentAfterReturning() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            ui.awaitJournal()
            ui.onNodeWithText(title()).assertExists()
            scenario.moveToState(Lifecycle.State.CREATED)
            changeDate()
            scenario.moveToState(Lifecycle.State.RESUMED)
            ui.onNodeWithText(title()).assertExists()
        }
    }

    @Test fun systemBarIconsFollowTheAppTheme() {
        val options = prefs(ApplicationProvider.getApplicationContext())
        val before = options.getString("theme", null)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                ui.awaitJournal()
                fun assertDarkIcons(expected: Boolean) = scenario.onActivity {
                    // Some configuration changes reach the views without recreating the activity.
                    it.window.decorView.dispatchConfigurationChanged(it.resources.configuration)
                    val bars = WindowCompat.getInsetsController(it.window, it.window.decorView)
                    assertEquals(expected, bars.isAppearanceLightStatusBars)
                    assertEquals(expected, bars.isAppearanceLightNavigationBars)
                }
                fun choose(old: String, new: String) {
                    ui.onNodeWithText(old).performScrollTo().performClick()
                    ui.onNodeWithText(new).performClick()
                    ui.waitForIdle()
                }
                ui.onNodeWithText("Optionen").performClick()
                choose(before ?: "System", "Dunkel")
                assertDarkIcons(false)
                scenario.recreate()
                ui.awaitJournal()
                ui.waitForIdle()
                assertDarkIcons(false)
                choose("Dunkel", "Hell")
                assertDarkIcons(true)
            }
        } finally {
            options.edit().putString("theme", before).commit()
        }
    }
}
