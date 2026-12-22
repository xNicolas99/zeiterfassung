package io.github.xnicolas99.zeiterfassung

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class WorkStartTest {
    private val date = LocalDate.of(2026, 6, 9)
    private fun at(hour: Int) = date.ms() + hour * 3_600_000L
    private val now = at(16)

    private fun row(seq: Long, kind: String, hour: Int, data: JSONObject = JSONObject()) =
        Entry(seq, "event-$seq", kind, at(hour), ZoneId.systemDefault().id, now, "Live", "", false,
            data.toString(), "", "", seq, 1)

    private fun Change.applied(seq: Long) = row(seq, kind, 0, data)
        .copy(at = at, id = id, reason = reason, source = source)

    @Test fun manualStartUsesCurrentProfileAndOpensOneRunningSection() {
        val profile = row(1, "PROFILE", 6, JSONObject().put("place", "Ort A")
            .put("company", "Firma A").put("mode", "Homeoffice"))
        val start = workStartChange(listOf(profile), at(8), null, "", now)
        assertEquals("Manuell", start.source)
        assertEquals("START", start.kind)
        assertEquals("Ort A", start.data.getString("place"))
        assertEquals("Firma A", start.data.getString("company"))
        assertEquals("Homeoffice", start.data.getString("mode"))
        assertNull(start.expected)
        val booked = listOf(profile, start.applied(2))
        assertEquals("WORK", status(booked))
        assertEquals(8 * 3600L, day(booked, date, now).net)
        assertThrows(IllegalArgumentException::class.java) { workStartChange(booked, at(8), null, "", now) }
        assertEquals("Arbeit", workStartChange(emptyList(), now, null, "", now).data.getString("mode"))
    }

    @Test fun correctionPreservesCurrentSectionAndItsFirstPauseDuringSplitShift() {
        val metadata = JSONObject().put("place", "Ort B").put("company", "Firma B")
            .put("mode", "Außendienst").put("extra", "Beispiel")
        val rows = listOf(row(1, "START", 6), row(2, "END", 8), row(3, "START", 10, metadata),
            row(4, "PAUSE", 11), row(5, "RESUME", 12), row(6, "PAUSE", 14))
        val change = workStartChange(rows, at(9), 3L, "  Beginn vergessen  ", now)
        assertEquals("Korrektur", change.source)
        assertEquals("Beginn vergessen", change.reason)
        assertEquals(rows[2].id, change.id)
        assertEquals(3L, change.expected)
        assertEquals(metadata.length(), change.data.length())
        for (key in metadata.keys()) assertEquals(metadata.get(key), change.data.get(key))
        val updated = rows + change.applied(7)
        validateClocks(updated)
        assertEquals("BREAK", status(updated))
        assertEquals(listOf(at(6), at(9)), updated.clocks().filter { it.kind == "START" }.map { it.at })
        assertEquals(6 * 3600L, day(updated, date, now).net)
        assertEquals(3 * 3600L, day(updated, date, now).pause)
        for (invalid in listOf(at(7), at(10), at(11), at(13), at(17))) {
            assertThrows(IllegalArgumentException::class.java) { workStartChange(rows, invalid, 3L, "", now) }
        }
        assertThrows(IllegalArgumentException::class.java) { workStartChange(rows, at(9), 1L, "", now) }
        assertThrows(IllegalArgumentException::class.java) { workStartChange(updated, at(8), 3L, "", now) }
        assertEquals(7L, workStartChange(updated, at(8), 7L, "", now).expected)
    }

    @Test fun changedOrEndedSectionCannotBeReopenedThroughStaleDialog() {
        val closed = listOf(row(1, "START", 6), row(2, "END", 8))
        assertThrows(IllegalArgumentException::class.java) { workStartChange(closed, at(9), 1L, "", now) }
        val restarted = closed + row(3, "START", 10)
        assertThrows(IllegalArgumentException::class.java) { workStartChange(restarted, at(9), 1L, "", now) }
        assertThrows(IllegalArgumentException::class.java) { workStartChange(restarted, at(9), null, "", now) }
        assertThrows(IllegalArgumentException::class.java) { workStartChange(closed, at(7), null, "", now) }
        assertThrows(IllegalArgumentException::class.java) { workStartChange(closed, now + 1, null, "", now) }
        assertEquals(at(8), workStartChange(closed, at(8), null, "", now).at)
    }

    @Test fun correctionAcrossMidnightUsesOpenStartAndPreservesMilliseconds() {
        val rows = listOf(row(1, "START", 1), row(2, "PAUSE", 2), row(3, "RESUME", 3))
        val revised = at(-1) + 12345L
        val change = workStartChange(rows, revised, 1L, "", now)
        assertEquals(revised, change.at)
        val updated = rows + change.applied(4)
        validateClocks(updated)
        assertEquals("WORK", status(updated))
        assertEquals(revised, updated.clocks().first().at)
        assertEquals(3587L, day(updated, date.minusDays(1), now).net)
        assertEquals(15 * 3600L, day(updated, date, now).net)
    }

    @Test fun nonexistentAndAmbiguousManualTimesAreRejected() {
        val zone = ZoneId.of("Europe/Berlin")
        for (time in listOf(LocalDateTime.of(2026, 3, 29, 2, 30), LocalDateTime.of(2026, 10, 25, 2, 30))) {
            assertThrows(IllegalArgumentException::class.java) { localTaskTime(time, null, zone) }
        }
    }
}
