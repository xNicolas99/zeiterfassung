package io.github.xnicolas99.zeiterfassung

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class UpdatePauseTest {
    private val date = LocalDate.of(2026, 6, 9)
    private val eight = date.ms() + 8 * 3_600_000L
    private val start = eight + 50 * 60_000L + 1_000L
    private val end = start + 5_000L
    private val window = InstallWindow(12, 4, 1, start, 20_000L, 3)

    private fun entry(seq: Long, at: Long, kind: String, id: String = "row-$seq") =
        Entry(seq, id, kind, at, "UTC", at, "Live", "", false, "{}", "", "", 1, 3)

    private val work = listOf(entry(1, eight, "START"))

    @Test fun jumpBeforeThePromptBlocksAPauseEvenIfTheInstallIntervalMatches() {
        val hour = 3_600_000L
        val clock = work.single().copy(elapsed=hour)
        val prompt = window.copy(start=eight + 3*hour,elapsed=3*hour)
        assertTrue(prompt.matches(4,prompt.start+60_000,prompt.start+65_000,prompt.elapsed+65_000,3))
        for (event in listOf(clock,clock.copy(kind="RESUME"))) {
            val jumped = clockReading(event,prompt.start,prompt.elapsed,3)
            assertEquals(eight+2*hour,jumped.timer)
            assertFalse(canPauseForUpdate(event,jumped))
            assertFalse(canPauseForUpdate(event,clockReading(event,eight+hour,prompt.elapsed,3)))
            assertThrows(IllegalArgumentException::class.java) { jumped.selected(null) }
            val regular = clockReading(event,eight+2*hour,prompt.elapsed,3)
            assertTrue(canPauseForUpdate(event,regular))
            assertFalse(canPauseForUpdate(event,regular.copy(seq=2)))
            assertFalse(canPauseForUpdate(event.copy(kind="PAUSE"),regular))
        }
    }

    @Test fun localRestoreAnchorTakesPrecedenceOverForeignUptime() {
        val source = work.single().copy(elapsed=3_600_000)
        val basis = ClockBasis(eight + 3_600_000,21_600_000,3)
        val local = clockReading(source,basis.wall,basis.elapsed,3,basis)
        assertTrue(canPauseForUpdate(source,local))
        assertFalse(canPauseForUpdate(source,clockReading(source,basis.wall+120_000,basis.elapsed,3,basis)))
    }

    private fun append(history: List<Entry>, w: InstallWindow, until: Long): List<Entry> {
        val added = updatePauseChanges(history, w, until)
        return history + added.mapIndexed { i, c ->
            entry(history.size + 1L + i, c.at, c.kind, c.id).copy(payload = c.data.toString(), source = c.source)
        }
    }

    @Test fun fiveSecondsWithoutFinishingOrRestartingTheShift() {
        assertEquals(window, InstallWindow.parse(window.encode()))
        val rows = append(work, window, end)
        validateClocks(rows)
        assertEquals(listOf("START", "PAUSE", "RESUME"), rows.clocks().map { it.kind })
        assertEquals(listOf(start, end), rows.drop(1).map { it.at })
        assertTrue(rows.drop(1).all { it.source == "App-Update" && it.str("mode") == "Update-Pause" })
        val day = day(rows, date, eight + 3_600_000)
        assertEquals("WORK", status(rows))
        assertEquals(eight, day.start)
        assertNull(day.end)
        assertEquals(5L, day.pause)
        assertEquals(3595L, day.net)
        assertEquals(rows, append(rows, window, end))
    }

    @Test fun noPauseOnWrongVersionRebootClockChangeOrUncertainInterval() {
        val now = end + 300_000
        val elapsed = window.elapsed + now - start
        assertTrue(window.matches(4, end, now, elapsed, 3))
        assertFalse(window.matches(3, end, now, elapsed, 3))
        assertFalse(window.matches(5, end, now, elapsed, 3))
        assertFalse(window.matches(4, start, now, elapsed, 3))
        assertFalse(window.matches(4, end, now, elapsed, 4))
        assertFalse(window.matches(4, end, now, elapsed - 10_000, 3))
        assertFalse(window.matches(4, now + 1, now, elapsed, 3))
        assertFalse(window.matches(4, start + 3_600_000, start + 3_600_001, window.elapsed + 3_600_001, 3))
    }

    @Test fun existingBreakAndClockActionsTakePrecedence() {
        for (history in listOf(emptyList(), work + entry(2, start - 10, "PAUSE"),
            work + entry(2, start, "END"), work + entry(2, end, "PAUSE"),
            work + entry(2, start + 1, "END"), listOf(entry(2, eight, "START")))) {
            assertThrows(IllegalArgumentException::class.java) { append(history, window, end) }
        }
        val onBreak = work + entry(2, start - 10, "PAUSE")
        assertThrows(IllegalArgumentException::class.java) { append(onBreak, window.copy(clockSeq = 2), end) }
        assertEquals("BREAK", status(onBreak))
    }

    @Test fun delayedRecoveryUsesPackageTimeEvenAfterAnotherBooking() {
        val rows = work + entry(2, eight + 3_600_000, "END")
        val recovered = append(rows, window, end)
        validateClocks(recovered)
        assertEquals("OFF", status(recovered))
        assertEquals(3595L, day(recovered, date).net)
    }

    @Test fun midnightAndPriorBreakAreAccountedForExactlyOnce() {
        val midnight = date.plusDays(1).ms()
        val rows = work + entry(2, start, "PAUSE") + entry(3, end, "RESUME")
        val result = append(rows, window.copy(clockSeq = 3, start = midnight - 2000), midnight + 3000)
        validateClocks(result)
        assertEquals(7L, day(result, date, midnight + 10_000).pause)
        assertEquals(3L, day(result, date.plusDays(1), midnight + 10_000).pause)
        assertEquals("WORK", status(result))
    }
}
