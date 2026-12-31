package io.github.xnicolas99.zeiterfassung

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class WorkModelTest {
    private val hour = 3600L
    private val jan = LocalDate.of(2026, 1, 1)
    private fun entry(id: String, kind: String, date: LocalDate, payload: JSONObject = JSONObject(), shift: Int = 0): Entry {
        val at = date.ms() + shift * 3_600_000L
        return Entry(1, id, kind, at, "Europe/Berlin", at, "Manuell", "", false,
            payload.put("date", date.toString()).toString(), "", "", 0, 0)
    }

    private fun model(date: LocalDate, mode: String, plan: List<Long> = standardHours, fixed: Long = 0): Entry {
        val payload = JSONObject().put("mode", mode).put("state", "SH").put("fixed", fixed)
        weekdays.forEachIndexed { index, day -> payload.put(day, plan[index]) }
        return entry("model-$date", "MODEL", date, payload)
    }

    @Test fun germanDecimalAndHourMinuteInputsHaveTheSameMeaning() {
        assertEquals(135000L, readHours(" 37,5 "))
        assertEquals(readHours("37:30"), readHours("37.5"))
        assertEquals(624000L, readHours("173:20"))
        assertEquals(27L, readHours("0,0075"))
        assertEquals(60L, readHours("0:01"))
        assertEquals(0L, readHours("0"))
    }

    @Test fun malformedOrImpossibleHoursAreRejected() {
        for (invalid in listOf("", "10:60", "8:3", "-5", "1.2.3", "7,50123", "NaN", "24:01", "25", "1e2")) {
            assertThrows(IllegalArgumentException::class.java) { readHours(invalid, 24) }
        }
        assertEquals(24 * hour, readHours("24", 24))
    }

    @Test fun distributionPreservesSecondsAndSelectedWeekdays() {
        val regular = listOf(true, true, true, true, true, false, false)
        assertEquals(standardHours, distribute(readHours("40"), regular))
        val selected = listOf(true, false, true, false, false, false, true)
        val custom = distribute(100001, selected)
        assertEquals(listOf(33333L,0L,33334L,0L,0L,0L,33334L), custom)
        assertEquals(100001L, custom.sum())
        assertThrows(IllegalArgumentException::class.java) { distribute(0, regular) }
        assertThrows(IllegalArgumentException::class.java) { distribute(1, List(7) { false }) }
        assertThrows(IllegalArgumentException::class.java) { distribute(73 * hour, selected) }
    }

    @Test fun regionalAndMovingHolidaysAreDateSensitive() {
        fun holidayOn(date: String, state: String) = holiday(LocalDate.parse(date), state)
        for (state in states) {
            assertEquals("Karfreitag", holidayOn("2026-04-03", state))
            assertEquals("Ostermontag", holidayOn("2026-04-06", state))
            assertEquals("Christi Himmelfahrt", holidayOn("2026-05-14", state))
            assertEquals("Pfingstmontag", holidayOn("2026-05-25", state))
            assertEquals("Reformationstag", holidayOn("2017-10-31", state))
        }
        assertEquals("", holidayOn("2016-10-31", "SH"))
        assertEquals("Reformationstag", holidayOn("2018-10-31", "SH"))
        assertEquals("", holidayOn("2025-11-19", "SH"))
        assertEquals("Buß- und Bettag", holidayOn("2025-11-19", "SN"))
        assertEquals("", holidayOn("2018-03-08", "BE"))
        assertEquals("Frauentag", holidayOn("2019-03-08", "BE"))
        assertEquals("", holidayOn("2026-06-04", "SH"))
        assertEquals("Fronleichnam", holidayOn("2026-06-04", "NW"))
    }

    @Test fun berlinObservesItsSingleHolidays() {
        for ((date, name) in listOf("2020-05-08" to "Tag der Befreiung", "2025-05-08" to "Tag der Befreiung",
                "2028-06-17" to "Jahrestag des 17. Juni 1953")) {
            val day = LocalDate.parse(date)
            assertEquals(name, holiday(day, "BE"))
            for (state in states - "BE") assertEquals("", holiday(day, state))
        }
        assertEquals("", holiday(LocalDate.of(2027, 6, 17), "BE"))
        assertEquals("", holiday(LocalDate.of(2029, 6, 17), "BE"))
    }

    @Test fun onlyWorkAndTimeOffLeaveTheTargetOpenByDefault() {
        for (type in listOf("Krankheit", "Feiertag", "Berufsschule", "Arbeitsfrei")) assertTrue(type, creditsTarget(type))
        for (type in listOf("Arbeitstag", "Freizeitausgleich", "Dienstreise", "Homeoffice"))
            assertFalse(type, creditsTarget(type))
    }

    @Test fun calendarYearSeparatesWeekdayTargetsFromHolidayCredits() {
        val year = days(emptyList(), jan, jan.plusYears(1).minusDays(1))
        assertEquals(365, year.size)
        assertEquals(261 * 8 * hour, year.sumOf { it.target })
        assertEquals(7 * 8 * hour, year.sumOf { it.credit })
        assertEquals(0L, year.sumOf { it.net })
        assertEquals(-254 * 8 * hour, year.sumOf { it.delta })
        assertEquals(20 * 8 * hour, year.filter { it.date.monthValue == 2 }.sumOf { it.target })
        assertEquals(23 * 8 * hour, year.filter { it.date.monthValue == 7 }.sumOf { it.target })
    }

    @Test fun averageMonthlyTargetIsExactAcrossLeapYear() {
        val start = LocalDate.of(2024, 1, 1)
        val year = days(listOf(model(start, "Monatsmittel")), start, start.plusYears(1).minusDays(1))
        assertEquals(366, year.size)
        for (month in year.groupBy { it.date.month }.values) {
            assertEquals("173:20", duration(month.sumOf { it.target }))
            assertEquals(624000L, month.sumOf { it.target })
            assertTrue(month.filter { it.date.dayOfWeek.value > 5 }.all { it.target == 0L })
        }
        assertEquals(2080 * hour, year.sumOf { it.target })
    }

    @Test fun fixedMonthUsesCustomWeightsAndProducesNoRoundingDrift() {
        val plan = listOf(4L, 8L, 0L, 4L, 0L, 0L, 0L).map { it * hour }
        val fixed = readHours("73:17")
        val schedule = model(jan, "Festes Monatssoll", plan, fixed)
        val year = days(listOf(schedule), jan, jan.plusYears(1).minusDays(1))
        for (month in year.groupBy { it.date.month }.values) {
            assertEquals(fixed, month.sumOf { it.target })
            val monday = month.first { it.date.dayOfWeek.value == 1 }.target
            val tuesday = month.first { it.date.dayOfWeek.value == 2 }.target
            assertTrue(kotlin.math.abs(2 * monday - tuesday) <= 2L)
        }
    }

    @Test fun laterScheduleDoesNotRewriteHistory() {
        val start = LocalDate.of(2025, 1, 1)
        val july = start.withMonth(7)
        val partTime = model(july, "Kalender", standardHours.map { it / 2 })
        val before = days(emptyList(), start, july.minusDays(1))
        val after = days(listOf(partTime), start, july.minusDays(1))
        assertEquals(before, after)
        val full = days(listOf(partTime), start, start.withDayOfYear(365))
        assertEquals((129L * 8 + 132L * 4) * hour, full.sumOf { it.target })
    }

    @Test fun accountCarriesOverNewYearAndRespectsPayoutAndCompensatoryLeave() {
        val dec = jan.minusDays(1)
        val fri = jan.plusDays(1)
        val monday = jan.plusDays(4)
        val opening = entry("a", "ADJUST", dec, JSONObject().put("type","Übertrag").put("seconds", 12 * hour))
        val payout = entry("p", "ADJUST", fri, JSONObject().put("type","Auszahlung").put("seconds", -2 * hour))
        val compensatory = entry("f", "ABSENCE", fri, JSONObject().put("type","Freizeitausgleich").put("credit", false))
        val ill = entry("k", "ABSENCE", monday, JSONObject().put("type","Krankheit").put("credit", true))
        val rows = listOf(opening, entry("s", "START", dec, shift = 8), entry("e", "END", dec, shift = 17),
            payout, compensatory, ill)
        val result = days(rows, accountStart(rows, monday), monday)
        assertEquals(dec, result.first().date)
        assertEquals(9 * hour, result.sumOf { it.net })
        assertEquals(16 * hour, result.sumOf { it.credit })
        assertEquals(10 * hour, result.sumOf { it.adjustment })
        assertEquals(3 * hour, result.sumOf { it.delta })
        val canceled = rows + payout.copy(deleted = true)
        assertEquals(5 * hour, days(canceled, dec, monday).sumOf { it.delta })
        val revised = rows + entry("account", "ACCOUNT", jan)
        assertEquals(jan, accountStart(revised, monday))
        assertEquals(-10 * hour, days(revised, jan, monday).sumOf { it.delta })
    }

    @Test fun absenceAndPublicHolidayNeverDoubleCredit() {
        val sick = entry("sick", "ABSENCE", jan, JSONObject().put("type","Krankheit").put("credit", true))
        val result = day(listOf(sick), jan)
        assertEquals("Feiertag", result.type)
        assertEquals(8 * hour, result.credit)
        assertEquals(0L, result.net)
        assertEquals(0L, result.delta)
    }
}
