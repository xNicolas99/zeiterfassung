package io.github.xnicolas99.zeiterfassung

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class VacationRulesTest {
    private val last = LocalDate.of(2025, 12, 31)
    private val second = LocalDate.of(2026, 1, 2)
    private val sixth = LocalDate.of(2026, 1, 6)

    private fun entry(id: String, kind: String, d: LocalDate, payload: JSONObject) =
        Entry(1, id, kind, d.ms(), "Europe/Berlin", d.ms(), "Manuell", "", false,
            payload.put("date", d.toString()).toString(), "", "", 0, 0)
    private fun leave(
        id: String = "one", from: LocalDate = last, to: LocalDate = sixth,
        state: String = "Genehmigt", half: Boolean = false
    ) = entry(id, "LEAVE", from, JSONObject().put("until", to.toString())
        .put("end", to.ms()).put("state", state).put("half", half))

    @Test fun crossYearAndRegionalHolidayFollowHistoricalModel() {
        val data = JSONObject().put("state", "BY").put("mode", "Kalender")
        weekdays.forEachIndexed { index, key -> data.put(key, standardHours[index]) }
        data.put("Fr", 0)
        val rows = listOf(leave(), entry("model", "MODEL", second, data))
        validateVacation(rows)
        assertEquals(mapOf(2025 to 1.0, 2026 to 1.0), requiredLeave(rows, last, sixth, false))
        assertEquals(1.0, vacation(rows, 2025).approved, 0.0)
        assertEquals(1.0, vacation(rows, 2026).approved, 0.0)
        assertEquals(3.0, vacation(listOf(leave()), 2026).approved, 0.0)
        assertEquals("Feiertag", day(rows, sixth).type)
        assertEquals(28800L, day(rows, sixth).credit)
    }

    @Test fun onlyLatestStateCountsAndHalfDaysCreditHalfTarget() {
        val plan = leave(state = "Geplant", half = true)
        val pending = leave(state = "Beantragt", half = true)
        val used = leave(state = "Genommen", half = true)
        val changed = listOf(plan, pending, used)
        validateVacation(changed)
        assertEquals(1.5, vacation(listOf(plan), 2026).planned, 0.0)
        assertEquals(24.0, vacation(listOf(plan, pending), 2026).remaining, 0.0)
        assertEquals(1.5, vacation(changed, 2026).taken, 0.0)
        assertEquals(22.5, vacation(changed, 2026).remaining, 0.0)
        assertEquals(14400L, day(changed, second).credit)
        assertEquals(0L, day(changed, second).net)
        for (state in listOf("Storniert","Abgelehnt")) {
            val result = changed + leave(state = state)
            assertEquals(24.0, vacation(result, 2026).remaining, 0.0)
            assertEquals(0L, day(result, second).credit)
        }
    }

    @Test fun collisionIncludingEndpointsIsRejectedUntilCancellation() {
        val next = leave(id = "two", from = sixth, to = sixth.plusDays(2))
        val absent = entry("ab", "ABSENCE", second, JSONObject().put("type", "Krankheit"))
        assertThrows(IllegalArgumentException::class.java) { validateVacation(listOf(next, leave())) }
        assertThrows(IllegalArgumentException::class.java) { validateVacation(listOf(leave(), absent)) }
        assertThrows(IllegalArgumentException::class.java) { validateVacation(listOf(leave(from = second, to = last))) }
        assertThrows(IllegalArgumentException::class.java) { validateVacation(listOf(leave(state = "Fehler"))) }
        validateVacation(listOf(leave(), leave(state = "Storniert"), next, absent))
    }

    @Test fun explicitEntitlementsOnlyAffectSelectedYear() {
        fun entitlement(id: String, carry: Double) = entry(id, "ENTITLEMENT", second.withDayOfYear(1),
            JSONObject().put("days", 26).put("extra", 1.5).put("carry", carry))
        val rows = listOf(entitlement("year", 2.0), entitlement("year", 3.5), leave())
        validateVacation(rows)
        assertEquals(28.0, vacation(rows, 2026).remaining, 0.0)
        assertEquals(23.0, vacation(rows, 2025).remaining, 0.0)
        assertEquals(24.0, vacation(rows, 2027).remaining, 0.0)
        assertThrows(IllegalArgumentException::class.java) { validateVacation(rows + entitlement("other", 2.0)) }
        assertThrows(IllegalArgumentException::class.java) { validateVacation(rows + entitlement("year", -1.0)) }
        assertThrows(IllegalArgumentException::class.java) { validateVacation(rows + entitlement("year", 2.3)) }
    }
}
