package io.github.xnicolas99.zeiterfassung

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class NoteTest {
    @Test fun sectionCrossingMidnightIsAvailableOnBothDays() {
        val date = LocalDate.of(2026,1,7)
        val start = Entry(1, "a", "START", date.ms() - 3_600_000, "UTC", 0, "Manuell", "", false, "{}", "", "", 0, 1)
        val rows = listOf(start, start.copy(seq = 2, id = "b", kind = "END", at = date.ms() + 1_000))
        assertTrue(noteSections(rows, date.minusDays(1)).containsKey("a"))
        assertTrue(noteSections(rows, date).containsKey("a"))
        assertFalse(noteSections(rows, date.plusDays(1)).containsKey("a"))
    }

    @Test fun untrustedDisplayNamesCannotProvidePathsOrBidiControls() {
        assertEquals("a.pdf", displayFilename("../name/a\u202e.pdf"))
        assertEquals("Dokument", displayFilename(".."))
        assertEquals("image.png", displayFilename("file\\image.png"))
    }
}
