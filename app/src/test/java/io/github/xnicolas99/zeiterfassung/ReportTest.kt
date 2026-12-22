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
