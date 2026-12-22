package io.github.xnicolas99.zeiterfassung

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ClockBoundaryTest {
    private val date = LocalDate.of(2026, 6, 9)
    private val hour = 3_600_000L
    private fun at(h: Int) = date.ms() + h * hour

    private fun row(seq: Long, kind: String, h: Int, data: JSONObject = JSONObject()) =
        Entry(seq, "row-$seq", kind, at(h), "Europe/Berlin", at(h), "Live", "", false,
            data.toString(), "", "", hour, 1)

    private fun change(rows: List<Entry>, kind: String, reading: ClockReading, choice: Boolean? = null) =
        newClockChange(rows,kind,reading.selected(choice),"Live","","","",reading,choice)

    @Test fun adjacentSectionsAndFinalPauseAreIndependentOfInsertionOrder() {
        val later = listOf(row(1,"START",12),row(2,"END",16))
        val earlier = listOf(row(3,"START",8),row(4,"END",12))
        val pause = listOf(row(5,"PAUSE",14),row(6,"RESUME",16))
        for (history in listOf(later + earlier, earlier + later)) {
            validateClocks(history)
            assertEquals(28_800L,day(history,date).net)
            val rows = history + pause
            validateClocks(rows)
            assertEquals(listOf("START","END","START","PAUSE","RESUME","END"),rows.clocks().map { it.kind })
            assertEquals("OFF",status(rows))
            assertEquals(21_600L,day(rows,date).net)
            assertEquals(7_200L,day(rows,date).pause)
        }
    }

    @Test fun minimumDurationAppliesToCorrectionsAndPreservesLegacyHistory() {
        val shift = listOf(row(1,"START",8),row(2,"END",16))
        val zero = shift + row(3,"END",8).copy(id = "row-2")
        assertThrows(IllegalArgumentException::class.java) { validateClocks(zero,2) }
        assertThrows(IllegalArgumentException::class.java) {
            validateClocks(shift + row(3,"PAUSE",10) + row(4,"RESUME",10))
        }
        validateClocks(zero + row(4,"START",9),3)
        assertEquals("OFF",status(zero))
        assertThrows(IllegalArgumentException::class.java) {
            validateClocks(shift + row(3,"START",14) + row(4,"END",17))
        }
    }

    @Test fun restIsMeasuredFromLastEndToEveryActualStart() {
        for (end in listOf(at(0)-60_000, at(0), at(2))) {
            val rows = listOf(row(1,"START",-8),row(2,"END",0).copy(at=end),
                row(3,"START",8),row(4,"END",14))
            assertTrue("Kurze Ruhezeit" in warnings(rows,date))
        }
        val rested = listOf(row(1,"START",-8),row(2,"END",0),row(3,"START",11))
        assertFalse("Kurze Ruhezeit" in warnings(rested,date))
    }

    @Test fun newDefaultsApplyOnlyOnTheNextStart() {
        val a = JSONObject().put("place","A").put("company","Firma A")
            .put("mode","Homeoffice").put("placeId","A1")
        val b = JSONObject().put("place","B").put("company","Firma B").put("mode","Dienstreise")
        val rows = mutableListOf(row(1,"START",8,a),row(2,"PROFILE",9,b))
        for ((i,kind) in listOf("PAUSE","RESUME","END").withIndex()) {
            val time = at(10+i)
            val data = change(rows,kind,ClockReading(time,time,rows.clocks().last().seq)).data
            for (key in listOf("place","company","mode","placeId")) assertEquals(a.getString(key),data.getString(key))
            rows.add(row(3L+i,kind,10+i,data))
        }
        val reading = ClockReading(at(13), at(13), null)
        assertEquals("Firma B",change(rows,"START",reading).data.getString("company"))
        val geofence = newClockChange(rows,"START",at(13),"Standort bestätigt","C","","C1",reading,null)
        assertEquals("C1",geofence.data.getString("placeId"))
        assertEquals("",geofence.data.getString("company"))
    }

    @Test fun clockJumpRequiresExplicitSelectionAlsoForTasksAndQuickActions() {
        val start = row(1,"START",8)
        val rows = listOf(start)
        val reading = clockReading(start, at(12),3*hour,1)
        assertTrue(reading.deviates)
        assertEquals(at(10),reading.timer)
        assertThrows(IllegalArgumentException::class.java) {
            newClockChange(rows,"END",at(12),"Widget","","","",reading,null)
        }
        assertThrows(IllegalArgumentException::class.java) {
            change(rows + row(2,"PAUSE",9),"END",reading,true)
        }
        for (timer in listOf(true,false)) {
            val end = change(rows,"END",reading,timer)
            assertEquals(if (timer) at(10) else at(12),end.at)
            assertTrue(end.reason.contains(stamp(at(10))) && end.reason.contains(stamp(at(12))))
            val task = start.copy(kind="TASK")
            assertThrows(IllegalArgumentException::class.java) { stopTask(task,reading,null) }
            assertEquals(end.at,stopTask(task,reading,timer).data.getLong("end"))
        }
        val pause = change(rows,"PAUSE",reading,true)
        val paused = row(2,"PAUSE",10,pause.data).copy(recorded=at(12),elapsed=3*hour)
        assertEquals(at(11),clockReading(paused,at(13),4*hour,1).timer)
    }

    @Test fun restoredTimersUseTheNewDevicesUptimeEvenWithSameBootCount() {
        val basis = ClockBasis(at(9),6*hour,1)
        val rows = listOf(row(1,"START",6),row(2,"END",7),row(3,"START",8),row(4,"TASK",8),
            row(5,"PAUSE",9),row(6,"TASK",8,JSONObject().put("end",at(9))))
        assertEquals(listOf(3L,5L,4L), timersToBind(rows,0).map { it.seq })
        assertTrue(timersToBind(rows,6).isEmpty())
        for (kind in listOf("START","TASK","PAUSE","RESUME")) {
            val imported = row(1,kind,8)
            assertEquals(at(9),clockReading(imported,at(9),6*hour,1,basis).timer)
            assertEquals(at(10),clockReading(imported,at(12),7*hour,1,basis).timer)
            assertEquals(at(12),clockReading(imported,at(12),hour,2,basis).timer)
        }
    }

    @Test fun timelineIncludesBothTaskDaysAndDescriptiveFallbacks() {
        for (key in listOf("ticket","client")) {
            val task = row(1,"TASK",23,JSONObject().put("end",at(25)).put(key,"Beispiel"))
            assertEquals("Beispiel",task.taskName())
            assertTrue(task.taskOn(date,at(30)))
            assertTrue(task.taskOn(date.plusDays(1),at(30)))
            assertFalse(task.taskOn(date.plusDays(2),at(30)))
        }
        assertFalse(row(1,"TASK",23,JSONObject().put("end",at(24))).taskOn(date.plusDays(1),at(30)))
        assertTrue(row(1,"TASK",23).taskOn(date.plusDays(1),at(25)))
    }
}
