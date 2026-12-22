package io.github.xnicolas99.zeiterfassung

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ReminderRulesTest {
    private val today = LocalDate.of(2026, 3, 5)
    private fun due(state: String = "OFF", hours: Int = 0, time: Int = 12, target: Long = 28800,
                    credit: Long = 0, start: Boolean = state != "OFF", pause: Long? = null,
                    oldOpen: Boolean = false) =
        dueReminders(today, time, 9, 18, state, hours * 3600L, target, credit, start, pause,
            oldOpen, hasWarnings = false, backupDue = false)

    @Test fun noShiftPromptOnFreeDaysLeaveOrClosedShifts() {
        assertTrue(due(target = 0).isEmpty())
        assertTrue(due(credit = 28800).isEmpty())
        assertTrue(due(start = true).isEmpty())
        assertTrue(due(time = 8).isEmpty())
        assertTrue(due(time = 18).isEmpty())
        assertEquals(Nudge.START, due().single().type)
    }

    @Test fun tasksOncePerWorkedHourAndNeverDuringBreak() {
        assertTrue(due("WORK").isEmpty())
        assertEquals(Nudge.TASK, due("WORK", 1).single().type)
        assertEquals(due("WORK", 1), due("WORK", 1, 13))
        assertNotEquals(due("WORK", 1), due("WORK", 2))
        assertTrue(due("BREAK", 1).isEmpty())
        assertEquals(Nudge.BREAK, due("BREAK", 1, pause = 42).single().type)
    }

    @Test fun endTimeTargetAndPreviousDay() {
        assertEquals(setOf(Nudge.END, Nudge.TASK, Nudge.TARGET), due("WORK", 4, 18, credit = 14400).map { it.type }.toSet())
        assertEquals(today.minusDays(1).ms(), due(start = true, oldOpen = true).single().at)
    }
}
