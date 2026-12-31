package io.github.xnicolas99.zeiterfassung

import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkInfo
import androidx.work.WorkManager
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The watch only renews the registration. It never creates a visit or a booking. */
@RunWith(AndroidJUnit4::class)
class LocationWatchIntegrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val work = WorkManager.getInstance(context)

    @After fun stop() = watchLocation(context, false)

    private fun last(name: String) = work.getWorkInfosForUniqueWork(name).get().lastOrNull()
    private fun waiting(name: String) = last(name)?.state == WorkInfo.State.ENQUEUED

    @Test fun locationIsOnlyWatchedWhilePlacesAreRegistered() {
        watchLocation(context, true)
        assertTrue(waiting(LOCATION_SWITCH))
        assertFalse(waiting(LOCATION_CHECK))
        watchLocation(context, true, off = true)
        assertTrue(waiting(LOCATION_SWITCH))
        assertTrue(waiting(LOCATION_CHECK))
        // Location is back. The regular check would only cost battery.
        watchLocation(context, true)
        assertFalse(waiting(LOCATION_CHECK))
        watchLocation(context, false)
        assertFalse(waiting(LOCATION_SWITCH))
        assertFalse(waiting(LOCATION_CHECK))
    }

    /** Opt in only on a disposable emulator. Changes the device location switch for a moment. */
    @Test fun switchingTheDeviceLocationRenewsTheRegistration() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("worklogUi") == "yes")
        assumeTrue(Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish")
        fun switch(on: Boolean) {
            val output = InstrumentationRegistry.getInstrumentation().uiAutomation
                .executeShellCommand("cmd location set-location-enabled $on")
            ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() }
        }
        val before = context.locationOn()
        try {
            for (on in listOf(!before, before)) {
                val started = System.currentTimeMillis()
                watchLocation(context, true)
                val watch = checkNotNull(last(LOCATION_SWITCH)).id
                switch(on)
                val deadline = started + 90_000
                // The renewal may already have replaced or ended the watch that started it.
                while (work.getWorkInfoById(watch).get()?.state == WorkInfo.State.ENQUEUED ||
                    prefs(context).getLong("geoCheck", 0) < started) {
                    assertTrue("No renewal after switching location to $on", System.currentTimeMillis() < deadline)
                    Thread.sleep(250)
                }
                assertEquals(on, context.locationOn())
            }
        } finally {
            switch(before)
        }
    }
}
