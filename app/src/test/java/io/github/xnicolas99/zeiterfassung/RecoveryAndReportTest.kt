package io.github.xnicolas99.zeiterfassung

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyPair
import java.time.LocalDate
import java.time.ZoneId
import java.util.TimeZone

class RecoveryAndReportTest {
    @get:Rule val folder = TemporaryFolder()
    private val date = LocalDate.of(2026, 3, 2)
    private val hour = 3600000L
    private val events = mutableListOf<Entry>()
    private val bytes = "Synthetischer Anhang".toByteArray()
    private val hash = bytes.inputStream().use { it.reportDigest() }

    private fun record(kind: String, at: Long, payload: JSONObject = JSONObject(),
                       id: String = "row-${events.size}"): Entry {
        val e = Entry(events.size + 1L, id, kind, at, ZoneId.systemDefault().id, at, "Manuell", "",
            false, payload.toString(),events.lastOrNull()?.hash.orEmpty(),"",0,1)
        return e.copy(hash = e.digest()).also { events += it }
    }

    private fun attach(day: LocalDate, link: String = "") = record("FILE", day.ms(), JSONObject()
        .put("link",link).put("name","Test.pdf").put("sha256",hash)
        .put("size",bytes.size).put("date",day.toString()))

    @Test fun compatibleRecoveryRequiresExactConsentAndPreservesDamagedFile() {
        attach(date)
        val dir = folder.newFolder()
        val staging = folder.newFolder()
        val quarantine = folder.newFolder()
        val live = File(dir,hash)
        live.writeBytes(bytes)
        val out = ByteArrayOutputStream()
        val settings = ReminderHours(5,16).save(JSONObject())
        val pass = "Synthetischer Test".toCharArray()
        PortableBackup.write(out, pass, Snapshot(events,settings), dir)
        live.writeText("Defekt")
        val preview = repairPlan(events,dir)
        assertEquals("Test.pdf",preview.single().name)
        val data = PortableBackup.read(out.toByteArray().inputStream(),pass,staging)
        assertEquals(ReminderHours(5,16),reminderHours(data.settings))
        fun recover(plan: List<Repair>) = restoreFiles(data.rows,plan,staging,dir,quarantine)
        assertThrows(IllegalStateException::class.java) { recover(emptyList()) }
        live.writeText("Neuer Schaden")
        assertThrows(IllegalStateException::class.java) { recover(preview) }
        assertEquals("Neuer Schaden", live.readText())
        recover(repairPlan(data.rows,dir))
        assertEquals("Neuer Schaden",quarantine.listFiles()!!.single().readText())
        assertArrayEquals(bytes,live.readBytes())
        assertTrue(repairPlan(data.rows,dir).isEmpty())
        recover(emptyList())
    }

    @Test fun missingOrBrokenStagingCannotReplaceLocalData() {
        attach(date)
        val dir = folder.newFolder()
        val staging = folder.newFolder()
        val live = File(dir,hash).apply { writeText("Lokal") }
        File(staging,hash).writeText("Falsches Original")
        assertThrows(IllegalStateException::class.java) {
            restoreFiles(events,repairPlan(events,dir),staging,dir,folder.newFolder())
        }
        assertEquals("Lokal",live.readText())
    }

    @Test fun legacyHoursRemainUnknownAndInvalidHoursAreRejected() {
        assertNull(reminderHours(JSONObject()))
        assertThrows(IllegalArgumentException::class.java) {
            reminderHours(JSONObject().put("noticeStart",17).put("noticeEnd",9))
        }
    }

    @Test fun damagedAttachmentProducesNoExternalZipBytes() {
        val id = attach(date).id
        val dir = folder.newFolder()
        File(dir,hash).writeText("Falsche Datei")
        val report = Report(events,ReportOptions(ReportKind.ARCHIVE,date,date,selected = setOf(id)))
        val out = ByteArrayOutputStream()
        // A placeholder, never used. Preflight must fail before PDF rendering or signing.
        assertThrows(IllegalStateException::class.java) { report.writeArchive(out,dir,KeyPair(null,null)) }
        assertEquals(0,out.size())
    }

    @Test fun movementFollowsBookingDayAfterTravel() {
        val previous = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
            record("ADJUST",date.ms(),JSONObject().put("seconds",3600).put("date",date.toString()))
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
            fun forDay(d: LocalDate) = Report(events,ReportOptions(ReportKind.OVERTIME,d,d))
            assertTrue(forDay(date.minusDays(1)).changes.isEmpty())
            assertEquals(3600L,forDay(date).changes.single().num("seconds"))
            assertEquals(3600L,forDay(date).days.single().adjustment)
        } finally { TimeZone.setDefault(previous) }
    }

    @Test fun correctedLeaveRetainsHistoryButAttachmentFollowsCurrentDates() {
        val old = LocalDate.of(2025,12,22)
        val moved = LocalDate.of(2026,1,5)
        fun leave(day: LocalDate) = record("LEAVE",day.ms(),JSONObject().put("state","Genehmigt")
            .put("date",day.toString()).put("until",day.toString()),"leave")
        val original = leave(old)
        attach(old,"leave")
        val revised = leave(moved)
        attach(moved)
        assertEquals(listOf(original,revised),events.leaveHistory(old,old))
        assertTrue(reportAttachments(events.active(),old,old).isEmpty())
        val docs = reportAttachments(events.active(),moved,moved)
        assertEquals(2,docs.size)
        assertNotEquals(docs[0].label,docs[1].label)
        assertTrue(docs.first().label.contains("05.01.2026"))
        assertTrue(docs.first().label.contains("Byte"))
        assertEquals(revised,docs.first().leave)
    }

    @Test fun visitsEndExclusivelyButPointAtMidnightStartsNewReport() {
        val midnight = date.ms()
        val previous = date.minusDays(1)
        val visit = record("GEO",midnight-hour,JSONObject().put("event","VISIT").put("end",midnight))
        val point = record("GEO",midnight,JSONObject().put("event","ENTER"))
        val spans = record("GEO",midnight-hour,JSONObject().put("event","VISIT").put("end",midnight+1))
        fun report(day: LocalDate) = Report(events,ReportOptions(ReportKind.DETAILS,day,day,geo=true))
        assertEquals(listOf(visit,spans),report(previous).locations)
        assertEquals(listOf(spans,point),report(date).locations)
        assertEquals(listOf(point,spans),report(date).history)
    }

    @Test fun overnightShiftContextClipsBreakAndKeepsUnrelatedNotesPrivate() {
        val next = date.plusDays(1)
        val midnight = next.ms()
        record("NOTE",midnight-hour)
        record("START",midnight-2*hour)
        record("PAUSE",midnight-hour/2)
        record("RESUME",midnight+hour/2)
        record("END",midnight+2*hour)
        for (day in listOf(date,next)) {
            val r = Report(events,ReportOptions(ReportKind.DETAILS,day,day))
            assertEquals(5400L,r.days.single().net)
            assertEquals(5400000L,r.shifts.single().netMs)
            assertEquals(4,r.history.count { it.kind in clockKinds })
            assertEquals(2,r.history.count(r::contextOnly))
            assertEquals(5400000L,r.json().getJSONArray("shifts").getJSONObject(0).getLong("netMillis"))
            if (day == next) assertFalse(r.history.any { it.kind == "NOTE" })
        }
    }

    @Test fun currentLabelFollowsEndAndCorrectionWithoutRewritingHistory() {
        val start = record("START",date.ms()+8*hour)
        val label = noteSections(events,date).getValue(start.id)
        val note = record("NOTE",date.ms(),JSONObject().put("section",start.id).put("sectionLabel",label))
        record("END",date.ms()+16*hour)
        record("START",date.ms()+9*hour,id=start.id)
        val current = noteTitle(note,noteSections(events,date))
        assertTrue(current.contains("09:00:00") && current.contains("16:00:00"))
        assertTrue(note.str("sectionLabel").contains("offen"))
        assertTrue(verifyChain(events))
    }
}
