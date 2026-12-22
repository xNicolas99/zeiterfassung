package io.github.xnicolas99.zeiterfassung

import org.junit.Assert.*
import org.junit.Test

class JournalUnicodeTest {
    private val emoji = "\uD83D\uDCC4"

    @Test fun filenameKeepsCompletePairsAndDropsSplitEmoji() {
        val prefix = "a".repeat(178)
        assertEquals(prefix + emoji,displayFilename(prefix + emoji + ".pdf"))
        assertEquals(prefix + "b",displayFilename(prefix + "b" + emoji + ".pdf"))
        assertEquals("Dokument",displayFilename("\uD83D"))
    }

    @Test fun notesKeepTheSameUtf16Limit() {
        val prefix = "N".repeat(15_998)
        assertEquals(prefix + emoji,(prefix + emoji + "!").limitUtf16(16_000))
        assertEquals(prefix + "!",(prefix + "!" + emoji).limitUtf16(16_000))
        assertEquals("",emoji.limitUtf16(1))
        assertEquals("",emoji.limitUtf16(0))
        assertEquals("abc","abc".limitUtf16(8))
    }

    @Test fun malformedJournalTextIsRejectedEvenAwayFromTheLimit() {
        val entry = Entry(1,"id","NOTE",0,"UTC",0,"Test",emoji,false,
            "{\"text\":\"$emoji\"}","","",0,1)
        entry.requireValidText()
        for (invalid in listOf("A\uD83DB","C\uDCC4D","\uD83D","\uDCC4")) {
            assertThrows(IllegalArgumentException::class.java) { entry.copy(reason=invalid).requireValidText() }
            assertThrows(IllegalArgumentException::class.java) {
                entry.copy(payload="{\"text\":\"$invalid\"}").requireValidText()
            }
        }
    }
}
