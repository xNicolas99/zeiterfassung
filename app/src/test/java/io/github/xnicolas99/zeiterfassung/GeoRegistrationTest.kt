package io.github.xnicolas99.zeiterfassung

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class GeoRegistrationTest {
    private val date = LocalDate.of(2026, 6, 8)
    private fun at(hour: Int) = date.ms() + hour * 3_600_000L
    private fun row(seq: Long, kind: String, data: JSONObject, hour: Int = 8, id: String = "row$seq") =
        Entry(seq, id, kind, at(hour), "UTC", at(hour), if (kind == "GEO") "Geofence" else "Live",
            "", false, data.toString(), "", "", hour * 3_600_000L, 3)
    private fun place(seq: Long, id: String, name: String, radius: Int = 125) =
        row(seq, "PLACE", JSONObject().put("name", name).put("company", "Test")
            .put("lat", 0).put("lon", 0).put("radius", radius), 7, id)
    private val office = place(1, "a", "Büro")
    private val arrival = row(2, "GEO", JSONObject().put("event", "ENTER").put("placeId", "a"))
    private val registered = planFences(listOf(office), emptySet(), null, 3, 0)

    @Test fun reopeningAtNoonPreservesTheMorningVisitAndTheDeparturePrompt() {
        assertEquals(listOf("a"), registered.initial.map { it.id })
        val start = row(3, "START", JSONObject().put("placeId", "a"))
        val morning = listOf(office, arrival, start)
        val noon = planFences(morning, registered.ids, registered.markers, 3, 0)
        assertTrue(noon.initial.isEmpty())
        assertEquals("a", noon.renewed.single().id)
        // A genuine dwell after a missed exit must still start a new visit.
        assertTrue(acceptFence("ENTER", arrival.at, "ENTER", at(12)))
        val exit = row(4, "GEO", JSONObject().put("event", "EXIT").put("placeId", "a"), 16)
        val full = morning + exit
        val visit = presence(full, date).single()
        assertEquals(at(8), visit.entry.at)
        assertEquals(at(16), visit.until!!)
        assertFalse(fenceGap(arrival, "EXIT", exit.at, false))
        assertEquals(exit, fenceDecision(full, at(16)).proposal)
        assertTrue(allowFenceActions(exit, false))
    }

    @Test fun rebootInterruptionAndEditedLocationRearmOnlyAsNeeded() {
        fun plan(rows: List<Entry>, boot: Int = 3, interruption: Long = 0) =
            planFences(rows, registered.ids, registered.markers, boot, interruption)
        val rows = listOf(office, arrival)
        assertTrue(plan(rows, boot = 4).renewed.isEmpty())
        assertTrue(plan(rows, boot = -1).renewed.isEmpty())
        val resumed = plan(rows, interruption = at(11))
        assertEquals("a", resumed.initial.single().id)
        assertTrue(planFences(rows, resumed.ids, resumed.markers, 3, at(11)).initial.isEmpty())
        val changed = place(3, "a", "Büro", 300)
        assertEquals(300, plan(rows + changed).initial.single().radius)
        assertTrue(plan(rows + changed.copy(deleted = true)).ids.isEmpty())
        val extra = place(3, "b", "Lager")
        val both = plan(rows + extra)
        assertEquals("a", both.renewed.single().id)
        assertEquals("b", both.initial.single().id)
        assertEquals(2, both.markers.size)
    }

    @Test fun upgradingFromIdsOnlyRequiresAnUninterruptedOpenVisit() {
        fun upgrade(rows: List<Entry>, boot: Int = 3, interruption: Long = 0) =
            planFences(rows, setOf("a"), null, boot, interruption)
        val rows = listOf(office, arrival)
        assertTrue(upgrade(rows).initial.isEmpty())
        assertTrue(upgrade(rows, boot = 4).renewed.isEmpty())
        assertTrue(upgrade(rows, interruption = at(9)).renewed.isEmpty())
        assertTrue(upgrade(listOf(office)).renewed.isEmpty())
        assertTrue(upgrade(rows + place(3, "a", "Büro", 230)).renewed.isEmpty())
    }

    @Test fun geofenceStartUsesProfileModeOnlyAtAnUnambiguousMatchingWorkplace() {
        val profile = row(2, "PROFILE", JSONObject().put("place", "Daheim")
            .put("company", "Test").put("mode", "Homeoffice"))
        fun begin(rows: List<Entry>, id: String, label: String, company: String = "Test") =
            newClockChange(rows, "START", at(8), "Standort bestätigt", label, company, id,
                ClockReading(at(8), at(8), null), null).data
        val rows = listOf(office, profile)
        val start = begin(rows, "a", "Büro")
        assertEquals("Arbeit", start.getString("mode"))
        assertEquals("a", start.getString("placeId"))
        assertEquals("Test", start.getString("company"))
        assertEquals("Büro", start.getString("place"))
        val home = rows + place(3, "b", "Daheim")
        assertEquals("Homeoffice", begin(home, "b", "Daheim").getString("mode"))
        assertEquals("Arbeit", begin(home, "b", "Daheim", "Andere").getString("mode"))
        val ambiguous = home + place(4, "c", "Daheim")
        assertEquals("Arbeit", begin(ambiguous, "b", "Daheim").getString("mode"))
        val manual = newClockChange(rows, "START", at(8), "Live", "", "", "",
            ClockReading(at(8), at(8), null), null)
        assertEquals("Homeoffice", manual.data.getString("mode"))
        val end = newClockChange(rows + row(3, "START", start), "END", at(16),
            "Standort bestätigt", "Büro", "Test", "a", ClockReading(at(16), at(16), 3), null)
        assertEquals("Arbeit", end.data.getString("mode"))
    }
}
