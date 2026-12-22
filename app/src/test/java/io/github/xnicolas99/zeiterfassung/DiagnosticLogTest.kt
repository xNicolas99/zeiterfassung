package io.github.xnicolas99.zeiterfassung

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class DiagnosticLogTest {
    private val first = DiagnosticEvent.entries.first()
    private val last = DiagnosticEvent.entries.last()
    private var now = 1_800_000_000_000L
    private var raw: String? = null
    private fun store() = DiagnosticStore({ raw }, { raw = it }, { now })

    @Test fun optInIsExplicitAndDisableErasesTheHistory() {
        val log = store()
        assertFalse(log.enabled())
        log.lines(first)
        log.clear()
        assertNull(raw)
        log.setEnabled(true)
        log.lines(first)
        log.setEnabled(true)
        assertEquals("$now:${first.name}", raw)
        log.clear()
        assertTrue(log.enabled())
        assertTrue(log.lines().isEmpty())
        log.lines(last)
        log.setEnabled(false)
        assertNull(raw)
        log.lines(first)
        assertFalse(log.enabled())
        log.setEnabled(true)
        assertTrue(log.lines().isEmpty())
    }

    @Test fun newestFirstEvenWithinOneMillisecondAndAtMost150Lines() {
        val log = store()
        log.setEnabled(true)
        val start = now
        repeat(160) {
            log.lines(first)
            now++
        }
        assertEquals((159 downTo 10).map { start + it }, log.lines().map { it.time })
        log.lines(first)
        log.lines(last)
        assertEquals(listOf(last, first), log.lines().take(2).map { it.event })
        assertEquals(150, raw!!.lines().size)
    }

    @Test fun expiryBoundaryClockRollbackAndMalformedDataArePruned() {
        val age = TimeUnit.DAYS.toMillis(7)
        raw = listOf(
            "${now + 1}:${last.name}", "$now:unknown event", "invalid",
            "$now:${first.name}:details", "${now - age + 1}:${first.name}",
            "${now - age}:${last.name}", "0:${last.name}"
        ).joinToString("\n")
        val log = store()
        assertEquals(listOf(DiagnosticLine(now - age + 1, first)), log.lines())
        assertEquals("${now - age + 1}:${first.name}", raw)
        now++
        assertTrue(log.lines().isEmpty())
        assertEquals("", raw)
    }

    @Test fun concurrentCallbacksDoNotLoseEntriesOrReactivateAfterDisable() {
        val log = store()
        log.setEnabled(true)
        val ready = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(4)
        try {
            val tasks = List(4) {
                pool.submit {
                    ready.await()
                    val other = store()
                    repeat(30) { other.lines(first) }
                }
            }
            ready.countDown()
            tasks.forEach { it.get(10, TimeUnit.SECONDS) }
            assertEquals(120, log.lines().size)
            val callbacks = List(20) { pool.submit { store().lines(last) } }
            log.setEnabled(false)
            callbacks.forEach { it.get(10, TimeUnit.SECONDS) }
            assertNull(raw)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun inaccessiblePreferencesFailClosedWithoutPropagatingExceptions() {
        val broken = DiagnosticStore({ error("read") }, { error("write") })
        assertFalse(broken.enabled())
        assertTrue(broken.lines(first).isEmpty())
        broken.setEnabled(true)
        broken.setEnabled(false)
        broken.clear()
        val full = DiagnosticStore({ "" }, { error("write") })
        assertTrue(full.lines(last).isEmpty())
    }
}
