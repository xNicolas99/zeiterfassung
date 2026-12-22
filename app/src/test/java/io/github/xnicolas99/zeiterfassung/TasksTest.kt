package io.github.xnicolas99.zeiterfassung

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class TasksTest {
    private val date = LocalDate.of(2026, 2, 4)
    private val start = date.ms()
    private val hour = 3_600_000L
    private val now = start + 48 * hour
    private fun task(id: String, from: Int, to: Int?, project: String = "") = Entry(
        id.toLong(),id,"TASK",start + from * hour,"UTC",now,"Manuell","",false,
        JSONObject().put("project",project).put("category","Test")
            .put("end",to?.let { start + it * hour } ?: 0L).toString(),"","",0L,0)

    @Test fun overlappingAndNestedTasksDoNotAddWork() {
        val rows = listOf(task("1",9,12,"A"),task("2",11,15,"B"),task("3",12,13,"B"))
        val periods = taskPeriods(rows,start,now,now)
        assertEquals(6*hour,uniqueTaskMs(periods.reversed()))
        assertEquals(listOf("B" to 4*hour,"A" to 3*hour),taskBreakdown(periods,"project"))
        assertEquals(listOf("Test" to 6*hour),taskBreakdown(periods,"category"))
        assertEquals(0L,day(rows,date).net)
        assertEquals("OFF",status(rows))
    }

    @Test fun clipTimerAtReportBoundaries() {
        val rows = listOf(task("1",22,null))
        val next = start + 24*hour
        val end = next + 3*hour
        assertEquals(2*hour,uniqueTaskMs(taskPeriods(rows,start,next,end)))
        assertEquals(3*hour,uniqueTaskMs(taskPeriods(rows,next,now,end)))
        assertEquals(0L,uniqueTaskMs(taskPeriods(rows,end,now,end)))
    }

    @Test fun aCorrectedOrCancelledTaskDoesNotCountTwice() {
        val first = task("1",8,15)
        val edited = task("1",9,12)
        val cancelled = edited.copy(deleted=true)
        assertEquals(3*hour, uniqueTaskMs(taskPeriods(listOf(first,edited),start,now,now)))
        assertEquals(0L, uniqueTaskMs(taskPeriods(listOf(first,edited,cancelled),start,now,now)))
    }

    @Test fun taskValidationAndRevision() {
        val original = task("1",9,10)
        val description = JSONObject().put("text","Beispiel")
        val edited = taskChange(description,start,start+hour,now,original,"Nachtrag")
        assertEquals(original.id,edited.id)
        assertEquals(original.seq,edited.expected)
        assertEquals("Korrektur",edited.source)
        assertEquals("Nachtrag",edited.reason)
        assertEquals("Live",taskChange(description,now,0L,now,timer=true).source)
        assertThrows(IllegalArgumentException::class.java) { taskChange(description,now,now+1L,now) }
        assertThrows(IllegalArgumentException::class.java) { taskChange(description,start,start,now) }
        assertThrows(IllegalArgumentException::class.java) { taskChange(JSONObject(),start,start+hour,now) }
    }

    @Test fun categoriesCanBeRemovedAndRenamedWithoutChangingOldTasks() {
        val preset = taskOptions(emptyList(),"CATEGORY").first()
        val previous = task("1",9,12)
        val renamed = previous.copy(id=preset.id,kind="CATEGORY",
            payload=JSONObject().put("name","Testkategorie").toString())
        assertTrue(taskOptions(listOf(previous,renamed),"CATEGORY").any { it.name=="Testkategorie" })
        assertFalse(taskOptions(listOf(renamed,renamed.copy(deleted=true)),"CATEGORY").any { it.id==preset.id })
        assertEquals("Test",previous.str("category"))
    }

    @Test fun missingOrAmbiguousTimeFailsInsteadOfSilentlyShifting() {
        val zone = ZoneId.of("Europe/Berlin")
        val gap = LocalDateTime.of(2026,3,29,2,30)
        val repeated = LocalDateTime.of(2026,10,25,2,30)
        assertThrows(IllegalArgumentException::class.java) { localTaskTime(gap,null,zone) }
        assertThrows(IllegalArgumentException::class.java) { localTaskTime(repeated,null,zone) }
        val original = repeated.atZone(zone).withLaterOffsetAtOverlap().toInstant().toEpochMilli()
        assertEquals(original,localTaskTime(repeated,original,zone))
    }
}
