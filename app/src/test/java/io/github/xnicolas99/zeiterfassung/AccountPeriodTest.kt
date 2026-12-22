package io.github.xnicolas99.zeiterfassung

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class AccountPeriodTest {
    private val today = LocalDate.of(2026,12,22)
    private val hour = 3600L

    private fun entry(id: String, kind: String, date: LocalDate, type: String = "", seconds: Long = 0, atHour: Int = 0): Entry {
        val payload = JSONObject().put("date",date.toString()).put("type",type).put("seconds",seconds)
        val time = date.ms() + atHour * 3_600_000L
        return Entry(1,id,kind,time,"Europe/Berlin",time,"Manuell","",false,payload.toString(),"","",0,0)
    }

    @Test fun fullYearAndAccountSinceFirstShiftHaveSeparateTotals() {
        val rows = listOf(entry("s","START",today,atHour = 8),entry("e","END",today,atHour = 16))
        val data = days(rows, today.withDayOfYear(1),today.withDayOfYear(365))
        val period = requireNotNull(accountPeriod(rows,data,accountStart(rows,today),today))
        assertEquals(2088 * hour,data.sumOf { it.target })
        assertEquals(64 * hour,data.sumOf { it.net + it.credit })
        assertEquals(today,period.from)
        assertEquals(today,period.until)
        assertEquals(0L,period.movement)
    }

    @Test fun adjustmentsAndTimeOffUseSameBoundariesAsAccountMovement() {
        val start = today.minusDays(1)
        val rows = listOf(
            entry("account","ACCOUNT",start),
            entry("old","ADJUST",start.minusDays(3),"Auszahlung",-hour),
            entry("old-day","ABSENCE",start.minusDays(3),"Freizeitausgleich"),
            entry("open","ADJUST",start,"Übertrag",4*hour),
            entry("paid","ADJUST",today,"Auszahlung",-2*hour),
            entry("day","ABSENCE",today,"Freizeitausgleich"),
            entry("future","ADJUST",today.plusDays(1),"Korrektur",hour),
            entry("future-day","ABSENCE",today.plusDays(6),"Freizeitausgleich")
        )
        val data = days(rows, today.withDayOfMonth(1),today.withDayOfMonth(31))
        val period = requireNotNull(accountPeriod(rows,data,accountStart(rows,today),today))
        assertEquals(start,period.from)
        assertEquals(today,period.until)
        assertEquals(8 * hour,period.timeOff)
        assertEquals(-2 * hour,period.payouts)
        assertEquals(4 * hour,period.otherAdjustments)
        assertEquals(-14 * hour,period.movement)
        assertEquals(data.filter { it.date in start..today }.sumOf { it.delta },period.movement)
        val dayOnly = requireNotNull(accountPeriod(rows,data.filter { it.date == today },start,today))
        assertEquals(-10 * hour,dayOnly.movement)
        assertEquals(0L,dayOnly.otherAdjustments)
        assertNull(accountPeriod(rows,data.filter { it.date > today },start,today))
        assertNull(accountPeriod(rows,data.filter { it.date < start },start,today))
    }
}
