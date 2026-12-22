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
    @Test fun oldPendingUpdateCannotResetAnUnresolvedClockJump() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(ctx,JournalDb::class.java).build()
        try {
            val store = Ledger(db,ctx)
            val hour = 3_600_000L
            val start = System.currentTimeMillis() / 1000 * 1000 - 5*hour
            store.clock("START",start)
            val initial = store.rows()
            val seq = initial.single().seq
            // Legacy app wrote this window after the wall clock moved forward.
            val pending = InstallWindow(1,5,seq,start+3*hour,3*hour,1)
            val end = pending.start+60_000
            val finish = ClockReading(start+5*hour,start+4*hour,seq)
            val rejected = runCatching { store.applyUpdatePause(pending,end) { finish } }
            assertTrue(rejected.exceptionOrNull() is IllegalArgumentException)
            assertEquals(initial,store.rows())
            assertTrue(runCatching { store.clock("END",reading=finish) }.isFailure)
            assertEquals(initial,store.rows())
            store.clock("END",reading=finish,useTimer=true)
            val rows = store.rows()
            assertEquals(listOf("START","END"),rows.clocks().map { it.kind })
            assertTrue(verifyChain(rows))
            assertEquals(14_400L,days(rows,rows.first().date(),rows.last().date()).sumOf { it.net })
        } finally {
            db.close()
        }
    }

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
            store.applyUpdatePause(window, window.start + 5_000) { ctx.clockReading(it) }
            store.applyUpdatePause(window, window.start + 5_000) { ctx.clockReading(it) }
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
