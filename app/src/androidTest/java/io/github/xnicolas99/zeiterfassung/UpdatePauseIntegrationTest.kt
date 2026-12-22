package io.github.xnicolas99.zeiterfassung

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UpdatePauseIntegrationTest {
    @Test fun manualStartCorrectionAndUpdateRemainOneAuditableShift() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(ctx, JournalDb::class.java).build()
        try {
            val store = Ledger(db, ctx)
            val now = System.currentTimeMillis() / 1000 * 1000
            store.workStart(now - 300_000, null, "")
            val first = store.rows().single()
            store.workStart(now - 600_000, first.seq, "Test")
            val current = store.rows().last()
            val window = InstallWindow(1, 4, current.seq, now - 60_000, 1_000, 1)
            store.updatePause(window, window.start + 5_000)
            store.updatePause(window, window.start + 5_000)
            val rows = store.rows()
            assertTrue(verifyChain(rows))
            assertEquals(4, rows.size)
            assertEquals(first, rows.first())
            assertEquals(first.id, current.id)
            assertEquals("Korrektur", current.source)
            assertEquals("WORK", status(rows))
            assertEquals(listOf("START", "PAUSE", "RESUME"), rows.clocks().map { it.kind })
            val days = days(rows, current.date(), now.local().toLocalDate(), now)
            assertEquals(595L, days.sumOf { it.net })
            assertEquals(5L, days.sumOf { it.pause })
            store.clock("END", now)
            assertEquals("OFF", status(store.rows()))
        } finally {
            db.close()
        }
    }
}
