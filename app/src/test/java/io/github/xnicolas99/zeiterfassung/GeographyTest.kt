package io.github.xnicolas99.zeiterfassung

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/** All measurements are synthetic points close to the intersection of 0° N and 0° E. */
class GeographyTest {
    private val point = Workplace("id", "Beispiel", 0.0001, -0.0001, 125)
    private val now = Instant.parse("2026-01-02T00:00:00Z").toEpochMilli()
    private val start = Instant.parse("2025-03-30T00:30:00Z").toEpochMilli()
    private fun read(raw: String) = LocationImport(listOf(point), now).read(raw)
    private fun expected(preview: ImportPreview, millis: Long = 600_000L) {
        val single = preview.visits.single()
        assertEquals(start, single.fix.time)
        assertEquals(start + millis, single.end)
        assertEquals("id", single.place.id)
        assertEquals(0, preview.invalid)
    }

    @Test fun androidTimelineAndOffsetAcrossDst() {
        expected(read("""{"semanticSegments":[{"startTime":"2025-03-30T01:30:00+01:00",
            "endTime":"2025-03-30T03:30:00+02:00","visit":{"topCandidate":{"placeLocation":{
            "latLng":"0.0001°, -0.0001°"}}}}]}"""), 3_600_000L)
    }

    @Test fun arrayTimelineVisitAndOffsetPoints() {
        expected(read("""[{"startTime":"2025-03-30T00:30:00Z","endTime":"2025-03-30T00:40:00Z",
            "visit":{"topCandidate":{"placeLocation":"geo:0.0001,-0.0001"}}}]"""))
        expected(read("""[{"startTime":"2025-03-30T00:30:00Z","timelinePath":[
            {"point":"geo:0,0","durationMinutesOffsetFromStartTime":"0"},
            {"point":"geo:0,0","durationMinutesOffsetFromStartTime":10}]}]"""))
    }

    @Test fun takeoutMillisecondsAndSemanticHistory() {
        expected(read("""{"locations":[{"timestampMs":"$start","latitudeE7":1000,"longitudeE7":-1000},
            {"timestampMs":"${start+600_000}","latitudeE7":1000,"longitudeE7":-1000}]}"""))
        expected(read("""{"timelineObjects":[{"placeVisit":{"location":{"latitudeE7":1000,"longitudeE7":-1000},
            "duration":{"startTimestamp":"2025-03-30T00:30:00Z","endTimestamp":"2025-03-30T00:40:00Z"}}}]}"""))
    }

    @Test fun geoJsonLineAndPointOrderAndDuplicates() {
        expected(read("""{"type":"FeatureCollection","features":[
            {"type":"Feature","properties":{"coordTimes":["2025-03-30T00:30:00Z","2025-03-30T00:40:00Z"]},
            "geometry":{"type":"LineString","coordinates":[[-0.0001,0.0001],[-0.0001,0.0001]]}},
            {"type":"Feature","properties":{"time":"2025-03-30T00:30:00Z","endTime":"2025-03-30T00:40:00Z"},
            "geometry":{"type":"Point","coordinates":[-0.0001,0.0001]}}]}"""))
    }

    @Test fun malformedGeoJsonPointIsFlaggedInsteadOfCreatingAVisit() {
        val result = read("""{"type":"Feature","properties":{"time":"2025-03-30T00:30:00Z",
            "endTime":"2025-03-30T00:40:00Z"},"geometry":{"type":"Point","coordinates":[[0,0]]}}""")
        assertTrue(result.visits.isEmpty())
        assertEquals(1, result.invalid)
    }

    @Test fun gpxTrackUsesTimestampedPoints() {
        expected(read("""<gpx xmlns="http://www.topografix.com/GPX/1/1"><trk><trkseg>
            <trkpt lat="0.0001" lon="-0.0001"><time>2025-03-30T00:30:00Z</time></trkpt>
            <trkpt lat="0.0001" lon="-0.0001"><time>2025-03-30T00:40:00Z</time></trkpt>
            </trkseg></trk></gpx>"""))
    }

    @Test fun rejectsDtdWithoutResolvingEntities() {
        assertThrows(IllegalArgumentException::class.java) { read("<!DOCTYPE gpx><gpx/>") }
    }

    @Test fun noInferredVisitAcrossGapOrIsolatedPoint() {
        val result = read("""{"locations":[{"timestampMs":"$start","latitudeE7":0,"longitudeE7":0},
            {"timestampMs":"${start+5000}","latitudeE7":0,"longitudeE7":0},
            {"timestampMs":"${start+600000}","latitudeE7":0,"longitudeE7":0,"accuracy":999},
            {"timestampMs":"${start+3600000}","latitudeE7":0,"longitudeE7":0},
            {"timestampMs":"${start+3700000}","latitudeE7":999999999,"longitudeE7":0},
            {"latitudeE7":0,"longitudeE7":0}]}""")
        assertTrue(result.visits.isEmpty())
        assertEquals(2, result.invalid)
    }

    @Test fun multipleVisitsWithDepartures() {
        val data = listOf(0 to 0, 5 to 0, 10 to 90000, 15 to 0, 20 to 0)
        val locations = data.joinToString { (minute, x) ->
            """{"timestampMs":"${start+minute * 60_000}","latitudeE7":$x,"longitudeE7":0}"""
        }
        val result = read("""{"locations":[$locations]}""")
        assertEquals(2, result.visits.size)
        assertEquals(2, result.visits.map { it.key }.distinct().size)
    }

    @Test fun missingImpreciseAndDelayedFixesAreMarked() {
        val fix = PointFix(0.0, 0.0, start, 10.0)
        assertTrue(uncertainFence(point, null, now, 0))
        assertTrue(uncertainFence(point, fix.copy(accuracy = null), start, 0))
        assertTrue(uncertainFence(point, fix.copy(accuracy = 200.0), start, 0))
        assertTrue(uncertainFence(point, fix, now, 0))
        assertTrue(uncertainFence(point, fix, start, start - 60_000L))
        assertFalse(uncertainFence(point, fix, start + 10_000L, start - 180_000L))
    }

    @Test fun duplicateAndOutOfOrderGeofenceTransitions() {
        assertFalse(acceptFence("ENTER", start, "ENTER", start + 60_000))
        assertTrue(acceptFence("ENTER", start, "ENTER", now))
        assertFalse(acceptFence("ENTER", now, "EXIT", start))
        assertTrue(acceptFence("ENTER", start, "EXIT", now))
        assertTrue(acceptFence(null, 0, "ENTER", now))
    }

    @Test fun presencePairsAcrossMidnightAndNeverCrossesPlaces() {
        val date = LocalDate.of(2025, 1, 1)
        val midnight = date.plusDays(1).ms()
        fun entry(seq: Long, time: Long, event: String, place: String) =
            Entry(seq, seq.toString(), "GEO", time, "UTC", now, "Geofence", "", false,
                JSONObject().put("event", event).put("placeId", place).toString(), "", "", 0L, 0)
        val rows = listOf(entry(1, midnight-60_000, "ENTER", "a"),
            entry(2, midnight, "EXIT", "b"), entry(3, midnight+600_000, "EXIT", "a"))
        assertEquals(midnight+600_000, presence(rows, date).single().until)
        assertEquals(2, presence(rows, date.plusDays(1)).size)
        assertEquals("OFF", status(rows))
    }
}
