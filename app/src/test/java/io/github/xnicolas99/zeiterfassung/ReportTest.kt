package io.github.xnicolas99.zeiterfassung

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class ReportTest {
    @get:Rule val folder = TemporaryFolder()

    private val date = LocalDate.of(2026, 3, 10)
    private val now = date.ms() + 13 * 3600000L

    private fun events(vararg items: Pair<String, String>): List<Entry> = buildList {
        for ((kind, data) in items) {
            val row = Entry(size + 1L, "id$size", kind, now, "Europe/Berlin", now, "Manuell", "",
                false, data, lastOrNull()?.hash.orEmpty(), "", 42L, 3)
            add(row.copy(hash = row.digest()))
        }
    }

    @Test fun privateLocationFilesAndUnselectedDocumentsNeverAppearInReports() {
        val rows = events(
            "FILE" to """{"name":"import.gpx","link":"private-location-import"}""",
            "FILE" to """{"name":"nicht-gewaehlt.jpg"}""",
            "FILE" to """{"name":"beantragt.pdf"}""",
            "GEO" to """{"accuracy":5,"place":"Standortmessung"}""",
            "NOTE" to """{"text":"Tagesnotiz"}"""
        )
        val options = ReportOptions(ReportKind.ARCHIVE, date, date, selected = setOf("id0", "id2"))
        val result = Report(rows, options).json().toString()
        assertTrue("beantragt.pdf" in result && "Tagesnotiz" in result)
        assertFalse("nicht-gewaehlt" in result || "import.gpx" in result || "Standortmessung" in result)
        assertTrue("Standortmessung" in Report(rows, options.copy(geo = true)).json().toString())
        assertFalse("beantragt.pdf" in Report(rows, options.copy(kind = ReportKind.JSON)).json().toString())
    }

    private fun details(kind: String, data: String) = events(kind to data).single().reportDetails().split("   ·   ").toSet()

    @Test fun historyNamesEveryKindInGerman() {
        val names = listOf("TIME", "ACCOUNT", "START", "PAUSE", "RESUME", "END", "NOTE", "TASK", "LEAVE", "ABSENCE",
            "ENTITLEMENT", "ADJUST", "MODEL", "GEO").associateWith { events(it to "{}").single().reportLabel() }
        assertEquals("Systemzeit oder Zeitzone geändert", names["TIME"])
        assertEquals("Kontobeginn", names["ACCOUNT"])
        for ((kind, name) in names) assertNotEquals(kind, name)
    }

    @Test fun historyShowsClockAndTaskFieldsReadably() {
        assertEquals(setOf("Ort Büro", "Art Arbeit"),
            details("START", """{"place":"Büro","mode":"Arbeit","company":"","placeId":"4f1c"}"""))
        assertEquals(setOf("Projekt Beispiel", "Ende offen"), details("TASK", """{"project":"Beispiel","end":0}"""))
        assertEquals(setOf("Projekt Beispiel", "Ende ${stamp(now)}", "Gerätezeit ${stamp(now)}", "Timerzeit ${stamp(now)}"),
            details("TASK", """{"project":"Beispiel","end":$now,"wallTime":$now,"timerTime":$now}"""))
        assertEquals(setOf("Text Notiz", "Datum 10.03.2026", "Abschnitt Vormittag"),
            details("NOTE", """{"text":"Notiz","date":"2026-03-10","section":"7a","sectionLabel":"Vormittag"}"""))
        assertEquals(setOf("Zeitkorrektur −90 s"), details("START", """{"timerOffset":-90000}"""))
    }

    @Test fun historyShowsSystemAndAccountFieldsReadably() {
        assertEquals(setOf("Änderung Zeitzone"), details("TIME", """{"action":"android.intent.action.TIMEZONE_CHANGED"}"""))
        assertEquals(setOf("Änderung Uhrzeit"), details("TIME", """{"action":"android.intent.action.TIME_SET"}"""))
        assertEquals(setOf("Datum 01.03.2026"), details("ACCOUNT", """{"date":"2026-03-01"}"""))
        assertEquals(setOf("Stunden −04:30", "Art Auszahlung"), details("ADJUST", """{"seconds":-16200,"type":"Auszahlung"}"""))
        assertEquals(setOf("Stunden +04:30:05"), details("ADJUST", """{"seconds":16205}"""))
        assertEquals(setOf("Art Krankheit", "Tagessoll angerechnet ja"), details("ABSENCE", """{"type":"Krankheit","credit":true}"""))
        assertEquals(setOf("Datum 01.01.2026", "Tage 30", "Zusätzlich 2,5", "Übertrag 0"),
            details("ENTITLEMENT", """{"date":"2026-01-01","days":30.0,"extra":2.5,"carry":0}"""))
        assertEquals(setOf("Von 04.03.2026", "Bis 06.03.2026", "Halbtags nein", "Status Geplant"),
            details("LEAVE", """{"date":"2026-03-04","until":"2026-03-06","end":$now,"half":false,"state":"Geplant"}"""))
    }

    @Test fun historyShowsTheWorkingTimeModelReadably() {
        assertEquals(setOf("Berechnung Kalender", "Bundesland SH", "Einzelwerte nein", "Mo 08:00", "Fr 06:30"),
            details("MODEL", """{"mode":"Kalender","state":"SH","fixed":624000,"custom":false,"Mo":28800,"Fr":23400}"""))
        assertEquals(setOf("Berechnung Festes Monatssoll", "Monatssoll 173:20"),
            details("MODEL", """{"mode":"Festes Monatssoll","fixed":624000}"""))
    }

    @Test fun historyShowsLocationFieldsReadably() {
        assertEquals(setOf("Ort Büro", "Ereignis Ankunft", "Breite 54.1", "Länge 9.2", "Erkennungslücke ja"),
            details("GEO", """{"placeId":"4f1c","place":"Büro","event":"ENTER","lat":54.1,"lon":9.2,"gapBefore":true}"""))
    }

    @Test fun spreadsheetUsesEscapingAndNumericCells() {
        val report = Report(events("ABSENCE" to """{"type":"=Test<&>"}"""), ReportOptions(ReportKind.EXCEL, date, date))
        val bytes = ByteArrayOutputStream()
        report.writeExcel(bytes)
        val entries = mutableListOf<String>()
        ZipInputStream(bytes.toByteArray().inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries.add(entry.name)
                val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(zip.readBytes().inputStream())
                if (entry.name.endsWith("sheet1.xml")) {
                    assertEquals(2, document.getElementsByTagName("row").length)
                    assertEquals(0, document.getElementsByTagName("f").length)
                    assertEquals(7, document.getElementsByTagName("v").length)
                    assertTrue(document.documentElement.textContent.contains("=Test<&>"))
                }
            }
        }
        assertEquals(5, entries.size)
        val csv = ByteArrayOutputStream()
        report.writeCsv(csv)
        assertTrue(csv.toString("UTF-8").contains("\"'=Test<&>\""))
        assertEquals("\"-123\"", csvCell("-123"))
    }

    @Test fun fullBackupIncludesOriginalAttachmentAndFailsOnContentMismatch() {
        val source = folder.newFolder()
        val data = ByteArray(125_000) { (it % 127).toByte() }
        val hash = data.inputStream().reportDigest()
        val file = File(source, hash)
        file.writeBytes(data)
        val rows = events("FILE" to """{"link":"private-location-import","sha256":"$hash"}""")
        val key = "Synthetische Prüfdatei".toCharArray()
        fun backup() = ByteArrayOutputStream().also {
            PortableBackup.write(it, key, Snapshot(rows, JSONObject()), source)
        }.toByteArray()
        val staging = folder.newFolder()
        val result = PortableBackup.read(backup().inputStream(), key, staging)
        assertEquals(rows, result.rows)
        assertArrayEquals(data, File(staging, hash).readBytes())
        file.writeText("Anderer Inhalt")
        assertThrows(IllegalArgumentException::class.java) {
            PortableBackup.read(backup().inputStream(), key)
        }
    }

    @Test fun tamperingAndUnsafePathsAreRejected() {
        val rows = events("NOTE" to """{"text":"Original"}""")
        assertThrows(IllegalArgumentException::class.java) {
            Report(listOf(rows.first().copy(reason = "Manipuliert")), ReportOptions(ReportKind.JSON, date, date))
        }
        assertThrows(IllegalArgumentException::class.java) {
            events("FILE" to """{"sha256":"../../other"}""").fileIds()
        }
    }
}
