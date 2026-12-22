package io.github.xnicolas99.zeiterfassung

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

/** Synthetic observations only. No provider, real addresses, or actual clock involved. */
class GeoRecoveryTest {
    private val date = LocalDate.of(2025, 1, 7)
    private val hour = 3_600_000L
    private val start = date.ms() + 7 * hour
    private val now = start + 9 * hour
    private val location = Workplace("a", "Ort A", 0.0, 0.0, 125)
    private fun row(seq: Int, kind: String, time: Long, data: JSONObject = JSONObject(), id: String = "row$seq") =
        Entry(seq.toLong(), id, kind, time, "UTC", time, "Geofence", "", false, data.toString(), "", "", time, 2)
    private fun place(seq: Int, id: String, enabled: Boolean = true) = row(seq, "PLACE", start - hour,
        JSONObject().put("name", "Ort " + id.uppercase()).put("lat", 0).put("lon", 0)
            .put("radius", 125).put("enabled", enabled), id)
    private fun signal(seq: Int, at: Long, event: String, id: String = "a", gap: Boolean = false) =
        row(seq, "GEO", at, JSONObject().put("placeId", id).put("event", event)
            .put("gapBefore", gap).put("uncertain", gap))
    private val a = place(1, "a")
    private val enter = signal(2, start, "ENTER")
    private val shift = row(3, "START", start, JSONObject().put("placeId", "a").put("place", "Ort A"))
    private val exit = signal(4, start + 3 * hour, "EXIT")

    @Test fun missedExitLeavesFirstVisitOpenAndSecondVisitSeparate() {
        val later = start + 6 * hour
        assertTrue(acceptFence("ENTER", start, "ENTER", later))
        assertFalse(acceptFence("ENTER", start, "ENTER", start + 1000))
        assertTrue(acceptFence("ENTER", start, "ENTER", start + 1000, interrupted = true))
        val gap = fenceGap(enter, "ENTER", later, false)
        assertTrue(gap)
        val second = signal(3, later, "ENTER", gap = gap)
        val end = signal(4, start + 8 * hour, "EXIT")
        val visits = presence(listOf(enter, second, end), date)
        assertEquals(2, visits.size)
        assertNull(visits.first().until)
        assertEquals(2 * hour, visits.last().until!! - visits.last().entry.at)
    }

    @Test fun interruptionsAndRebootsPreventInventingDurations() {
        assertTrue(fenceGap(enter, "EXIT", exit.at, true))
        for (end in listOf(exit.copy(boot = 3), exit.copy(at = start + 25 * hour),
            signal(4, exit.at, "EXIT", gap = true))) {
            assertFalse(linkedVisit(enter, end))
            assertTrue(presence(listOf(enter, end), date).all { it.until == null })
        }
        assertTrue(linkedVisit(enter, exit))
    }

    @Test fun placeMustStillBeActiveAndUnchanged() {
        for (revision in listOf(place(3, "a", false), place(3, "a"), a.copy(seq = 3, deleted = true))) {
            val result = fenceDecision(listOf(a, enter, revision), now)
            assertNull(result.proposal)
            assertNotNull(result.reason)
        }
        assertNull(fenceDecision(listOf(a, enter), now, interruptedAt = start + 1).proposal)
    }

    @Test fun historicalEntriesDoNotWithdrawAnOpenArrival() {
        val today = listOf(a, enter)
        val yesterday = listOf(row(3, "START", start - 24 * hour), row(4, "END", start - 20 * hour))
        assertEquals(enter, fenceDecision(today + yesterday, now).proposal)
        assertNull(fenceDecision(today + shift, now).proposal)
        assertNull(fenceDecision(today, now, skip = enter.id).proposal)
        assertNull(fenceDecision(today, start + FENCE_TTL).proposal)
    }

    @Test fun exitNeedsDwellAndCorrectWorkplaceAndCannotDisplaceAnotherNotice() {
        assertNull(fenceDecision(listOf(a, shift, exit), now).proposal)
        val b = place(5, "b")
        val otherArrival = signal(6, start + 4 * hour, "ENTER", "b")
        val otherExit = signal(7, start + 6 * hour, "EXIT", "b")
        val working = listOf(a, enter, shift)
        assertNull(fenceDecision(working + listOf(b, otherArrival, otherExit), now).proposal)
        assertEquals(exit, fenceDecision(working + listOf(exit, b, otherExit), now).proposal)
        val legacy = shift.copy(payload = """{"place":"Ort A"}""")
        assertTrue(matchesShift(legacy, location, listOf(location)))
        assertFalse(matchesShift(legacy, location, listOf(location, location.copy(id = "b"))))
        assertFalse(matchesShift(null, location, listOf(location)))
    }

    @Test fun uncertainSnoozedVisitCanOnlyBeReviewedInApp() {
        val uncertain = signal(2, start, "ENTER", gap = true)
        val proposal = fenceDecision(listOf(a, uncertain), now).proposal!!
        assertFalse(allowFenceActions(proposal, false))
        assertFalse(allowFenceActions(enter, true))
        assertTrue(allowFenceActions(enter, false))
    }

    @Test fun accuracyAppliesToSemanticTakeoutAndTimelineAsWellAsPoints() {
        val takeout = """{"timelineObjects":[{"placeVisit":{"location":{"latitudeE7":0,"longitudeE7":0,
            "accuracy":999},"duration":{"startTimestampMs":$start,"endTimestampMs":${start + hour}}}}]}"""
        val timeline = """[{"startTime":$start,"endTime":${start + hour},"visit":{"topCandidate":{
            "placeLocation":{"latLng":"0,0","accuracyMeters":999}}}}]"""
        val line = """{"type":"LineString","coordinates":[[0,0],[0,0]],"accuracy":999,
            "times":[$start,${start+600_000}]}"""
        for (example in listOf(takeout, timeline, line)) {
            assertTrue(LocationImport(listOf(location), now).read(example).visits.isEmpty())
            assertEquals(1, LocationImport(listOf(location), now).read(example.replace("999", "125")).visits.size)
        }
    }

    @Test fun gpxTrackSegmentsNeverBridgeEvenShortGaps() {
        fun point(at: Long) = """<trkpt lat="0" lon="0"><time>$at</time></trkpt>"""
        val first = point(start)
        val last = point(start + 1_200_000)
        fun read(boundary: String) = LocationImport(listOf(location), now)
            .read("<gpx><trk><trkseg>$first$boundary$last</trkseg></trk></gpx>")
        val split = read("</trkseg><trkseg>")
        assertEquals(2, split.samples)
        assertTrue(split.visits.isEmpty())
        assertEquals(1, read("").visits.size)
    }

    @Test fun importOrderDoesNotChangeArrivalWarningAndMidnightIsExclusive() {
        val work = listOf(shift, row(4, "END", start + 3 * hour))
        fun visit(seq: Int, at: Long, end: Long) = row(seq, "GEO", at,
            JSONObject().put("event", "VISIT").put("end", end)).copy(source = "Import")
        val early = visit(5, start, start + hour)
        val late = visit(6, start + 2 * hour, start + 3 * hour)
        val warning = "Ankunft weicht vom Arbeitsbeginn ab"
        assertTrue(warning in warnings(work + late, date))
        assertFalse(warning in warnings(work + early + late, date))
        assertFalse(warning in warnings(work + late + early, date))
        val tomorrow = date.plusDays(1)
        val midnight = listOf(visit(7, tomorrow.ms() - hour, tomorrow.ms()))
        assertEquals(1, presence(midnight, date).size)
        assertTrue(presence(midnight, tomorrow).isEmpty())
    }

    @Test fun explicitDaysOffSuppressStartOnlyWithoutChangingBalance() {
        for (type in listOf("Arbeitsfrei", "Freizeitausgleich", "Homeoffice")) {
            val day = day(listOf(row(1, "ABSENCE", start, JSONObject().put("type", type).put("credit", false))), date, now)
            assertEquals(-28_800L, day.delta)
            val due = dueReminders(date, 9, 9, 18, "OFF", day.net, day.target, day.credit,
                false, null, false, false, true, day.type)
            assertEquals(type == "Homeoffice", due.any { it.type == Nudge.START })
            assertTrue(due.any { it.type == Nudge.BACKUP })
        }
    }

    @Test fun channelDisabledOrUnavailableDoesNotCountAsAllowed() {
        assertFalse(channelAllowed(null))
        assertFalse(channelAllowed(0))
        assertTrue(channelAllowed(3))
    }
}
