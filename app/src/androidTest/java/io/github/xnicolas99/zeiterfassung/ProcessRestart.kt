package io.github.xnicolas99.zeiterfassung

import android.os.Bundle
import android.os.Parcel
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.DatePicker
import android.widget.TimePicker
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate

/**
 * Rebuilds a page from its saved state. The state passes through a real parcel, as it does when
 * Android ends the process. Turning the device uses the same state. A class that cannot be
 * written fails here.
 */
internal class ProcessRestart(private val ui: ComposeContentTestRule) {
    private var registry by mutableStateOf(SaveableStateRegistry(null) { true })
    private var shown by mutableStateOf(true)

    fun setContent(content: @Composable () -> Unit) = ui.setContent {
        CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
            if (shown) content()
        }
    }

    fun restart() {
        val saved = ui.runOnIdle { registry.performSave() }
        ui.runOnIdle { shown = false }
        ui.waitForIdle()
        ui.runOnIdle {
            registry = SaveableStateRegistry(parcel(saved)) { true }
            shown = true
        }
        ui.waitForIdle()
    }

    private fun parcel(saved: Map<String, List<Any?>>): Map<String, List<Any?>> {
        val bundle = Bundle()
        saved.forEach { (key, values) -> write(bundle, key, values) }
        val parcel = Parcel.obtain()
        val bytes = try {
            parcel.writeBundle(bundle)
            parcel.marshall()
        } finally {
            parcel.recycle()
        }
        // Android rejects a transaction of about one megabyte.
        check(bytes.size < 200_000) { "Saved state is too large: ${bytes.size}" }
        val copy = Parcel.obtain()
        try {
            copy.unmarshall(bytes, 0, bytes.size)
            copy.setDataPosition(0)
            val restored = checkNotNull(copy.readBundle(javaClass.classLoader))
            return saved.keys.associateWith { read(restored, it) }
        } finally {
            copy.recycle()
        }
    }

    /** Same storage as Compose uses for the activity. */
    @Suppress("UNCHECKED_CAST")
    private fun write(bundle: Bundle, key: String, values: List<Any?>) =
        bundle.putParcelableArrayList(key, ArrayList(values) as ArrayList<android.os.Parcelable?>)

    @Suppress("DEPRECATION")
    private fun read(bundle: Bundle, key: String): List<Any?> =
        checkNotNull(bundle.getParcelableArrayList<android.os.Parcelable>(key)) as List<Any?>
}

/** The activity shows its content only after Room has delivered the journal. */
internal fun ComposeTestRule.awaitJournal() = waitUntil(20_000L) {
    onAllNodesWithContentDescription("Journal wird geladen").fetchSemanticsNodes().isEmpty()
}

/** Uses the platform dialog behind the field. */
internal fun ComposeTestRule.pickDate(field: String, date: LocalDate) = pick(field) { view ->
    (view as? DatePicker)?.updateDate(date.year, date.monthValue - 1, date.dayOfMonth) != null
}

internal fun ComposeTestRule.pickHour(field: String, hour: Int) = pick(field) { view ->
    (view as? TimePicker)?.let { it.hour = hour } != null
}

private fun ComposeTestRule.pick(field: String, change: (View) -> Boolean) {
    onNodeWithText(field).performScrollTo().performClick()
    fun apply(view: View): Boolean = change(view) ||
        view is ViewGroup && (0 until view.childCount).any { apply(view.getChildAt(it)) }
    InstrumentationRegistry.getInstrumentation().runOnMainSync {
        val dialog = WindowInspector.getGlobalWindowViews().first(::apply)
        dialog.findViewById<View>(android.R.id.button1).performClick()
    }
    waitForIdle()
}
