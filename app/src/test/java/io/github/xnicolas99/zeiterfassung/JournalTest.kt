package io.github.xnicolas99.zeiterfassung

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import java.time.*
import java.util.TimeZone

class JournalTest {
    private val date = LocalDate.of(2026,6,9)
    private fun events(vararg pairs: Pair<String,Long>): List<Entry> {
        val history = mutableListOf<Entry>()
        for ((key,ms) in pairs) {
            val seq = history.size + 1L
            val row = Entry(seq,seq.toString(),key,ms,ZoneId.systemDefault().id,ms,"Live","",false,
                "{}",history.lastOrNull()?.hash.orEmpty(),"",seq*100,1)
            history.add(row.copy(hash=row.digest()))
        }
        return history
    }
    private fun times(vararg args: Pair<String,Int>) = events(*args.map { it.first to date.ms()+it.second*1000L }.toTypedArray())

    @Test fun multipleShiftsAndBreaksPreserveSeconds() {
        val rows = times("START" to 123,"PAUSE" to 246,"RESUME" to 300,"PAUSE" to 367,"RESUME" to 967,
            "END" to 1400,"START" to 2000,"END" to 4101)
        validateClocks(rows)
        val d = day(rows,date)
        assertEquals(3378,d.gross)
        assertEquals(654,d.pause)
        assertEquals(2724,d.net)
        assertEquals("00:45",duration(d.net))
        assertEquals("OFF",status(rows))
    }

    @Test fun noImplicitBreaksOrAutomaticHours() {
        val rows = times("START" to 0,"GEO" to 120,"TASK" to 300,"END" to 36001)
        assertEquals(0,day(rows,date).pause)
        assertEquals(36001,day(rows,date).net)
        assertTrue(warnings(rows,date).size >= 2)
        assertEquals(0,day(times("GEO" to 1,"TASK" to 2),date).net)
    }

    @Test fun shiftOverMidnightDuringPause() {
        val rows = times("START" to 82800,"PAUSE" to 85800,"RESUME" to 87000,"END" to 91500)
        val pair = days(rows,date,date.plusDays(1))
        assertEquals(listOf(3000L,4500L),pair.map { it.net })
        assertEquals(listOf(600L,600L),pair.map { it.pause })
    }

    @Test fun openBreakStopsNetCounterAndRestartRebuildsState() {
        val rows = times("START" to 10,"PAUSE" to 20)
        val restored = rows.map { parseEntry(JSONObject(it.json().toString())) }
        assertEquals(rows,restored)
        assertEquals("BREAK",status(restored))
        val current = day(restored,date,date.ms()+100000)
        assertEquals(10,current.net)
        assertEquals(80,current.pause)
        assertNull(current.end)
        assertTrue(verifyChain(restored))
    }

    @Test fun daylightSavingUsesInstantBoundaries() {
        val original = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
            for ((day,expected) in listOf(LocalDate.of(2025,3,30) to 23L, LocalDate.of(2025,10,26) to 25L)) {
                val rows = events("START" to day.ms(),"END" to day.plusDays(1).ms())
                assertEquals(expected*3600,day(rows,day).net)
                assertEquals(0,day(rows,day.plusDays(1)).net)
            }
        } finally { TimeZone.setDefault(original) }
    }

    @Test fun liveTimeIgnoresClockJumpButFallsBackAfterRestart() {
        val first = times("START" to 5).first()
        val later = first.copy(recorded=first.recorded + 100000L,elapsed = first.elapsed+2000)
        assertTrue(drift(first,later))
        assertEquals(first.recorded + 2000,liveNow(first,later.recorded,later.elapsed,1))
        assertEquals(later.recorded,liveNow(first,later.recorded,later.elapsed,2))
        assertFalse(drift(first,later.copy(boot=2)))
    }

    @Test fun chainDetectsEditedPayloadReorderingAndMissingRows() {
        val rows = times("START" to 23,"PAUSE" to 100,"END" to 150)
        assertTrue(verifyChain(rows))
        assertFalse(verifyChain(rows.reversed()))
        assertFalse(verifyChain(rows.drop(1)))
        assertFalse(verifyChain(rows.dropLast(1) + rows.last().copy(payload = "{\"mode\":\"Homeoffice\"}")))
        assertFalse(verifyChain(rows.dropLast(1) + rows.last().copy(boot=7)))
        assertFalse(verifyChain(rows.dropLast(1) + rows.last().copy(reason="geändert")))
    }

    @Test fun correctionAndCancellationUseLatestVersion() {
        val rows = times("START" to 5,"END" to 15)
        val correction = rows.last().copy(seq=3,at=date.ms()+19000,source="Korrektur",previous=rows.last().hash)
        val changed = rows + correction.copy(hash=correction.digest())
        assertTrue(verifyChain(changed))
        assertEquals(14,day(changed,date).net)
        assertEquals(10,day(rows,date).net)
        assertEquals("WORK", status(changed+correction.copy(deleted=true)))
    }

    @Test fun invalidOrderCannotSilentlyCloseAnotherShift() {
        for (pairs in listOf(times("END" to 3),times("START" to 2,"START" to 3),
            times("START" to 3,"RESUME" to 4),times("PAUSE" to 2,"END" to 3))) {
            assertThrows(IllegalArgumentException::class.java) { validateClocks(pairs) }
        }
    }

    @Test fun partTimeWeekIncludesCreditOnce() {
        val start = LocalDate.of(2026,5,11)
        val schedule = distribute(readHours("37,5"),listOf(true,true,true,true,true,false,false))
        val data = JSONObject().put("mode","Kalender").put("state","SH")
        weekdays.forEachIndexed { index,k -> data.put(k,schedule[index]) }
        val model = events("MODEL" to start.ms()).first().copy(payload = data.toString(),id = "plan")
        val shift = events("START" to start.ms()+28800000,"END" to start.ms()+55800000)
        val week = days(shift + model,start,start.plusDays(6))
        assertEquals(135000,week.sumOf { it.target })
        assertEquals(27000,week.sumOf { it.net })
        assertEquals(27000,week.sumOf { it.credit })
        assertEquals(-81000,week.sumOf { it.delta })
    }
}
