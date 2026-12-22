package io.github.xnicolas99.zeiterfassung

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AnnualStatisticsUiTest {
    @get:Rule val ui = createComposeRule()

    private fun screen(width: Int, fontScale: Float, content: @Composable () -> Unit) {
        ui.setContent {
            // Reproduce the app's outer inset and Panel padding on any emulator.
            val density = LocalDensity.current.density.coerceAtMost(2.5f)
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize()) {
                        Column(Modifier.width(width.dp).testTag("statistics").verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                            content()
                        }
                    }
                }
            }
        }
    }

    private fun layout(text: String, node: SemanticsNodeInteraction = ui.onNodeWithText(text)): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        // Compare the actual lines with the measured Compose node. The semantics
        // text layout can be reconstructed independently of the measured size.
        val size = node.fetchSemanticsNode().size
        assertTrue("$text needs visible space", size.width > 0 && size.height > 0)
        return results.single().also { result ->
            assertEquals(text.length, result.getLineEnd(result.lineCount - 1))
            for (line in 0 until result.lineCount) {
                val left = result.getLineLeft(line)
                val right = result.getLineRight(line)
                val bottom = result.getLineBottom(line)
                val info = "$text line $line ($left..$right, bottom $bottom) inside $size"
                assertFalse(info, result.isLineEllipsized(line))
                assertTrue(info, left >= -1f && right <= size.width + 1f && bottom <= size.height + 1f)
            }
        }
    }

    private fun capture(fileName: String) {
        if (InstrumentationRegistry.getArguments().getString("worklogUi") == "yes") {
            val bitmap = ui.onNodeWithTag("statistics").captureToImage().asAndroidBitmap()
            val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
            File(cache, fileName).outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        }
    }

    private fun checkMonthLabels() {
        for (month in listOf("September", "Dezember")) {
            val label = ui.onAllNodesWithText(month)[0]
            label.performScrollTo().assertIsDisplayed()
            assertEquals(1, layout(month, label).lineCount)
        }
    }

    @Test fun annualStatisticsKeepLabelAndHoursIntactAt320DpAndLargeText() {
        val date = LocalDate.of(2026, 1, 1)
        val year = days(emptyList(), date, date.plusYears(1).minusDays(1))
        val value = "${duration(year.sumOf { it.net + it.credit })} / ${duration(year.sumOf { it.target })}"
        screen(320, 1.5f) { AnalysisPage(emptyList(), date, {}, {}, "Jahr", {}) }
        val label = ui.onNodeWithText("Haben / Soll")
        val hours = ui.onNodeWithText(value)
        hours.performScrollTo().assertIsDisplayed()
        label.assertIsDisplayed()
        ui.onNodeWithText("Gesamter Zeitraum").assertExists()
        capture("ui-annual.png")
        assertEquals(1, layout("Haben / Soll").lineCount)
        assertEquals(1, layout(value).lineCount)
        assertTrue(hours.getUnclippedBoundsInRoot().top >= label.getUnclippedBoundsInRoot().bottom)
        checkMonthLabels()
    }

    @Test fun annualBarsKeepMonthNamesIntactAt320DpAndDoubleTextSize() {
        screen(320, 2f) { AnalysisPage(emptyList(), LocalDate.of(2026, 1, 1), {}, {}, "Jahr", {}) }
        checkMonthLabels()
        capture("ui-annual-bars.png")
    }

    @Test fun veryLargeTextKeepsLabelReadable() {
        screen(320, 2f) { Panel("") { PairLine("Haben / Soll", "56:00 / 2088:00") } }
        assertEquals(1, layout("Haben / Soll").lineCount)
        val hours = layout("56:00 / 2088:00")
        assertEquals(0, hours.getLineForOffset(4))
        assertEquals(hours.lineCount - 1, hours.getLineForOffset(8))
    }

    @Test fun normalWidthKeepsHoursBesideLabel() {
        screen(360, 1f) { Panel("") { PairLine("Haben / Soll", "56:00 / 2088:00") } }
        val label = ui.onNodeWithText("Haben / Soll").getUnclippedBoundsInRoot()
        val hours = ui.onNodeWithText("56:00 / 2088:00").getUnclippedBoundsInRoot()
        assertEquals(label.top, hours.top)
        assertTrue(label.right < hours.left)
    }

    @Test fun longValuesWrapWithoutTruncatingEitherDuration() {
        val value = "123456789:59 / 987654321:59"
        screen(320, 1.5f) { Panel("") { PairLine("Haben / Soll", value) } }
        assertEquals(1, layout("Haben / Soll").lineCount)
        val hours = layout(value)
        assertTrue(hours.lineCount > 1)
        assertEquals(0, hours.getLineForOffset(value.indexOf(' ') - 1))
        assertEquals(hours.lineCount - 1, hours.getLineForOffset(value.lastIndexOf(' ') + 1))
    }
}
