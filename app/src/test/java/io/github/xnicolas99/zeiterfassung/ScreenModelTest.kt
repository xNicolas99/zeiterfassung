package io.github.xnicolas99.zeiterfassung

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ScreenModelTest {
    @Test fun exactHoursSurviveReopeningAndSwitchingEditor() {
        for ((hours,n) in listOf("38" to 7, "37:31" to 5, "37:31:17" to 5)) {
            val plan = distribute(readHours(hours),List(7) { it < n })
            val data = JSONObject().put("mode","Kalender").put("state","SH").put("fixed",624000)
            weekdays.forEachIndexed { index,day -> data.put(day,plan[index]) }
            val legacy = Entry(1,"id","MODEL",0,"UTC",0,"Manuell","",false,data.toString(),"","",0,0)
            val draft = legacy.modelDraft()
            assertFalse(draft.custom)
            assertEquals(plan,draft.schedule())
            assertEquals(plan,draft.individual(true).schedule())
            assertEquals(plan,draft.individual(true).individual(false).schedule())
            val explicit = legacy.copy(payload = data.put("custom",true).toString())
            assertTrue(explicit.modelDraft().custom)
        }
        assertEquals("−00:00:15",editableHours(-15))
        assertThrows(IllegalArgumentException::class.java) { readHours("00:59:60") }
    }

    @Test fun shortMonthsAndWeightedModelsCannotExceedOneDay() {
        val fixed = Model("SH",workModels.last(),listOf(1L,0,0,0,0,0,0),96*3600L)
        fixed.validateTargets()
        assertThrows(IllegalArgumentException::class.java) { fixed.copy(fixed = 173*3600L).validateTargets() }
        assertThrows(IllegalArgumentException::class.java) { fixed.copy(fixed = 96*3600L+1).validateTargets() }
        val invalid = Model("SH",workModels[1],listOf(86400L,0,0,0,0,0,0),0)
        assertThrows(IllegalArgumentException::class.java) { invalid.validateTargets() }
        null.modelDraft().copy(weekly = "37,5").model()
    }

    @Test fun balanceRespectsStartAndPartialTimeOff() {
        val date = LocalDate.of(2026,6,9)
        val day = Day(date,null,null,14400,0,14400,28800,0,0,"Freizeitausgleich","")
        assertEquals(14400L,day.compTime())
        assertEquals(0L,day.copy(credit = 28800).compTime())
        assertEquals(0L,day.copy(net = 30000).compTime())
        assertEquals(0L,day.copy(type = "Arbeitstag").compTime())
        assertEquals(0L,currentBalance(date.plusDays(1),day,0))
        assertEquals(-14400L,currentBalance(date,day,0))
    }
}
