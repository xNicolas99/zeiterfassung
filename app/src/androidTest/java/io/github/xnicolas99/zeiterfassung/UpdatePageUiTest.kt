package io.github.xnicolas99.zeiterfassung

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class UpdatePageUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Before fun loaded() = ui.awaitJournal()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val installed = context.packageManager.getPackageInfo(context.packageName, 0)

    private fun openUpdates() {
        ui.onNodeWithText("Optionen").performClick()
        ui.onNodeWithText("Updates").performScrollTo().performClick()
        ui.onNodeWithText("Installiert · ${installed.versionName} (${installed.longVersionCode})")
            .performScrollTo().assertIsDisplayed()
        // Verify the manual action without starting an online check.
        ui.onNodeWithText("Auf Updates prüfen").performScrollTo()
            .assertIsDisplayed().assertIsEnabled().assertHasClickAction()
    }

    @Test fun optionsShowInstalledVersionAndManualCheck() {
        openUpdates()
        ui.onNodeWithText("Täglich bei GitHub prüfen").assertExists()
    }

    /** Pass worklogUi=yes only on a disposable Android emulator with synthetic data. */
    @Test fun testAppShowsNewStableVersionWithoutOfferingInstallation() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("worklogUi") == "yes")
        assumeTrue(context.packageName == "$APP_ID.debug")
        assumeTrue(Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish")
        openUpdates()
        screenshot("ui-updates.png")

        val current = installed.versionName!!.substringBefore('-')
        val next = current.substringBeforeLast('.') + "." + (current.substringAfterLast('.').toInt() + 1)
        val release = PublishedRelease("v$next", 8L * 1024 * 1024, "Testdaten · Neue stabile Version")
        val assets = JSONArray()
        for (name in listOf("WorkLog.apk", "WorkLog.apk.sha256", "update.json")) {
            assets.put(JSONObject().put("name", name).put("state", "uploaded")
                .put("size", if (name == "WorkLog.apk") release.size else 100L)
                .put("browser_download_url", release.directory + name))
        }
        val index = JSONObject().put("tag_name", release.tag).put("body", release.notes)
            .put("draft", false).put("prerelease", false).put("assets", assets)
        val manifest = JSONObject().put("schemaVersion", 1).put("applicationId", APP_ID)
            .put("versionName", release.tag.drop(1)).put("versionCode", installed.longVersionCode + 1)
            .put("apkAsset", "WorkLog.apk").put("sizeBytes", release.size).put("sha256", "a".repeat(64))
        val p = prefs(context)
        val oldRelease = p.getString("updateRelease", null)
        val oldManifest = p.getString("updateManifest", null)
        try {
            ui.runOnIdle {
                p.edit().putString("updateRelease", index.toString())
                    .putString("updateManifest", manifest.toString()).apply()
            }
            ui.onNodeWithText("Verfügbar · $next").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText(release.notes).performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("WorkLog.apk · 8192 KiB").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("Update herunterladen").assertDoesNotExist()
            ui.onNodeWithText("Installation vorbereiten").assertDoesNotExist()
            screenshot("ui-update-available.png")
        } finally {
            p.edit().putString("updateRelease", oldRelease).putString("updateManifest", oldManifest).apply()
        }
    }

    private fun screenshot(name: String) {
        ui.waitForIdle()
        val activity = ui.activity
        ui.waitUntil(20_000L) { ui.runOnUiThread { activity.hasWindowFocus() } }
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            File(context.cacheDir, name).outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            bitmap.recycle()
        }
    }
}
