package io.github.xnicolas99.zeiterfassung

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.util.TimeZone

class OvernightWarningTest {
    private val date = LocalDate.of(2026,6,9)
    private val next = date.plusDays(1)
    private val missingBreak = "Pausenzeiten prüfen"
    private val tooLong = "Ungewöhnlich langer Arbeitstag"
    private val wrongArrival = "Ankunft weicht vom Arbeitsbeginn ab"

    private fun at(h: Int, m: Int = 0) = date.ms() + (h * 60L + m) * 60_000
    private fun rows(vararg events: Pair<String,Long>) = events.mapIndexed { i,(kind,instant) ->
        Entry(i+1L,"event-$i",kind,instant,"UTC",instant,"Live","",false,
            "{}","","",instant-date.ms(),1)
    }

    @Test fun missingBreakVisibleOnBothDaysWithoutChangingDailyNet() {
        val work = rows("START" to at(18),"END" to at(28))
        for (day in listOf(date,next)) assertTrue(missingBreak in warnings(work,day))
        assertEquals(6*3600L,day(work,date).net)
        assertEquals(4*3600L,day(work,next).net)
        assertFalse(tooLong in warnings(work,next))
    }

    @Test fun priorEveningBreakCountsForTheWholeShift() {
        val work = rows("START" to at(20),"PAUSE" to at(23),"RESUME" to at(23,45),"END" to at(30,30))
        for (day in listOf(date,next)) assertFalse(missingBreak in warnings(work,day))
        assertEquals(45*60L,day(work,date).pause)
        assertEquals(0L,day(work,next).pause)
    }

    @Test fun longShiftWithBreakAcrossMidnightWarnsOnlyAboutDuration() {
        val work = rows("START" to at(20),"PAUSE" to at(23,30),"RESUME" to at(24,30),"END" to at(33))
        for (day in listOf(date,next)) {
            assertTrue(tooLong in warnings(work,day))
            assertFalse(missingBreak in warnings(work,day))
        }
    }

    @Test fun arrivalComparesWithNextRealStartAndIgnoresMidnightCarry() {
        val work = rows("START" to at(22),"END" to at(30),"GEO" to at(45,58),"START" to at(46))
            .map { if (it.kind == "GEO") it.copy(payload = """{"event":"ENTER"}""") else it }
        assertFalse(wrongArrival in warnings(work,next,at(47)))
        assertFalse(wrongArrival in warnings(work.dropLast(1),next,at(47)))
        assertTrue(wrongArrival in warnings(work.dropLast(1) + work.last().copy(at=at(47)),next,at(48)))
    }

    @Test fun arrivalDuringThePreviousShiftIsNotAnArrivalForTheNextShift() {
        val work = rows("START" to at(22),"GEO" to at(25),"END" to at(30),
            "GEO" to at(45,58),"START" to at(46),"END" to at(47),"GEO" to at(47,45))
            .map { if (it.kind == "GEO") it.copy(payload = """{"event":"ENTER"}""") else it }
        assertFalse(wrongArrival in warnings(work,next))
        assertFalse(wrongArrival in warnings(work.filter { it.at != at(45,58) },next))
        assertTrue(wrongArrival in warnings(work.map {
            if (it.at == at(45,58)) it.copy(at = at(45)) else it
        },next))
    }

    @Test fun laterReentryDoesNotHideTheFirstArrivalOfTheDay() {
        val work = rows("GEO" to at(8),"GEO" to at(9,55),"START" to at(10),"END" to at(14))
            .map { if (it.kind == "GEO") it.copy(payload = """{"event":"ENTER"}""") else it }
        assertTrue(wrongArrival in warnings(work,date,at(15)))
        assertFalse(wrongArrival in warnings(work.drop(1),date,at(15)))
    }

    @Test fun adjacentSectionsAndShortGapsStillRequireABreakAndCountTowardsTheLimit() {
        for (split in listOf(
            rows("START" to at(8),"END" to at(14),"START" to at(14),"END" to at(20)),
            rows("START" to at(7),"END" to at(12),"START" to at(12,10),"END" to at(18))
        )) {
            val notices = warnings(split,date,at(21))
            assertEquals(1,notices.count { it == tooLong })
            assertEquals(1,notices.count { it == missingBreak })
        }
    }

    @Test fun lunchGapSatisfiesBreakRequirementWithoutBecomingARecordedPause() {
        val split = rows("START" to at(8),"END" to at(12),"START" to at(13),"END" to at(17))
            .map { when (it.at) {
                at(8) -> it.copy(payload = """{"company":"A"}""")
                at(13) -> it.copy(payload = """{"company":"B"}""")
                else -> it
            } }
        val notices = warnings(split,date,at(18))
        assertFalse(tooLong in notices)
        assertFalse(missingBreak in notices)
        assertFalse("Kurze Ruhezeit" in notices)
        assertEquals(8*3600L,day(split,date).net)
        assertEquals(0L,day(split,date).pause)
    }

    @Test fun pauseClosedByEndAndGapUntilRestartCountOnceEach() {
        fun split(restart: Long) = rows("START" to at(8),"PAUSE" to at(11,50),"END" to at(12),
            "START" to restart,"END" to at(17))
        val enough = split(at(12,20))
        assertFalse(missingBreak in warnings(enough,date,at(18)))
        assertTrue(missingBreak in warnings(split(at(12,19)),date,at(18)))
        assertEquals(10*60L,day(enough,date).pause)
        assertEquals(510*60L,day(enough,date).net)
    }

    @Test fun shortGapAcrossMidnightWarnsOnBothDays() {
        val split = rows("START" to at(18),"END" to at(23,55),"START" to at(24,5),"END" to at(30))
        for (day in listOf(date,next)) {
            val notices = warnings(split,day,at(31))
            assertTrue(tooLong in notices)
            assertTrue(missingBreak in notices)
        }
    }

    @Test fun configuredRestSeparatesWorkdaysExactlyAtTheThreshold() {
        val limits = rows("LIMITS" to at(16)).single().copy(id="limits",seq=5,
            payload = """{"min":3,"max":10,"short":30,"extended":45}""")
        fun split(restart: Long) =
            rows("START" to at(18),"END" to at(24),"START" to restart,"END" to at(33)) + limits
        for (day in listOf(date,next)) {
            val joined = warnings(split(at(26,59)),day,at(34))
            assertTrue(tooLong in joined)
            assertFalse(missingBreak in joined)
            val separated = warnings(split(at(27)),day,at(34))
            assertFalse(tooLong in separated)
            assertFalse(missingBreak in separated)
        }
    }

    @Test fun anEndAtMidnightIsExclusive() {
        val ended = rows("START" to at(12),"END" to at(24))
        assertTrue(tooLong in warnings(ended,date))
        assertFalse(tooLong in warnings(ended,next))
        assertFalse(missingBreak in warnings(ended,next))
    }

    @Test fun openShiftAndOpenPauseUseSuppliedTimerAndConfiguredThresholds() {
        val open = rows("START" to at(20))
        assertFalse(missingBreak in warnings(open,next,at(26)))
        assertTrue(missingBreak in warnings(open,next,at(26,1)))
        val paused = rows("START" to at(20),"PAUSE" to at(27))
        assertTrue(missingBreak in warnings(paused,next,at(27,29)))
        assertFalse(missingBreak in warnings(paused,next,at(27,30)))
        val custom = JSONObject().put("short",40).put("max",6)
        val limits = rows("LIMITS" to at(18)).single().copy(id="limits",seq=3,payload=custom.toString())
        val notices = warnings(paused + limits,next,at(27,30))
        assertTrue(missingBreak in notices)
        assertTrue(tooLong in notices)
        val disabled = limits.copy(payload=custom.put("break",false).put("long",false).toString())
        val muted = warnings(paused + disabled,next,at(27,30))
        assertFalse(missingBreak in muted)
        assertFalse(tooLong in muted)
    }

    @Test fun daylightSavingUsesElapsedInstantsForOvernightWarnings() {
        val original = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
            for ((night, expected) in listOf(LocalDate.of(2026,3,29) to false, LocalDate.of(2026,10,25) to true)) {
                val work = rows("START" to night.ms()-3_600_000L,
                    "END" to night.plusDays(1).ms()-18*3_600_000L)
                // 23:00–06:00 local lasts six hours in spring and eight in autumn.
                assertEquals(expected,missingBreak in warnings(work,night))
            }
        } finally { TimeZone.setDefault(original) }
    }
}
