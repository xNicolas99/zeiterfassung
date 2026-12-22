package io.github.xnicolas99.zeiterfassung

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.time.LocalDate
import java.util.zip.ZipInputStream

@RunWith(AndroidJUnit4::class)
class ExportIntegrationTest {
    @Test fun nativeA4PagesAndKeystoreSignatureVerifyIndependently() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val from = LocalDate.of(2026, 3, 1)
        val rows = mutableListOf<Entry>()
        fun add(kind: String, seconds: Long, data: JSONObject = JSONObject()) {
            val seq = rows.size + 1L
            val time = from.plusDays(1).ms() + seconds * 1000
            val event = Entry(seq, "fixture-$seq", kind, time, "UTC", time,
                "Manuell", "", false, data.toString(), rows.lastOrNull()?.hash.orEmpty(), "", 1, 1)
            rows.add(event.copy(hash = event.digest()))
        }
        add("START", 8 * 3600 + 17L)
        add("PAUSE", 12 * 3600L)
        add("RESUME", 12 * 3600 + 1800L)
        add("END", 16 * 3600 + 1817L)
        add("NOTE", 17 * 3600L, JSONObject().put("text", "Testnotiz ".repeat(500)))
        val report = Report(rows, ReportOptions(ReportKind.ARCHIVE, from, from.plusDays(40),
            name = "Synthetische Testdaten", employer = "Beispielbetrieb"))
        val out = ByteArrayOutputStream()
        report.writeArchive(out, context.cacheDir)
        if (InstrumentationRegistry.getArguments().getString("worklogProof") == "yes") {
            File(context.cacheDir, "proof.zip").writeBytes(out.toByteArray())
            File(context.cacheDir, "proof.xlsx").outputStream().use { report.writeExcel(it) }
        }
        val files = mutableMapOf<String, ByteArray>()
        ZipInputStream(out.toByteArray().inputStream()).use { zip ->
            while (true) {
                val name = zip.nextEntry?.name ?: break
                files[name] = zip.readBytes()
            }
        }
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(files.getValue("public.der")))
        val manifest = files.getValue("manifest.json")
        val signature = Signature.getInstance("SHA256withECDSA")
        signature.initVerify(key)
        signature.update(manifest)
        assertTrue(signature.verify(files.getValue("manifest.sig")))
        val hashes = JSONObject(String(manifest, Charsets.UTF_8)).getJSONObject("sha256")
        for (name in hashes.keys()) assertEquals(hashes.getString(name), files.getValue(name).inputStream().reportDigest())
        val pdf = File.createTempFile("proof", ".pdf", context.cacheDir)
        try {
            pdf.writeBytes(files.getValue("nachweis.pdf"))
            PdfRenderer(ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
                assertTrue(renderer.pageCount >= 3)
                for (i in 0 until renderer.pageCount) renderer.openPage(i).use {
                    assertEquals(595, it.width)
                    assertEquals(842, it.height)
                }
            }
        } finally {
            pdf.delete()
        }
    }
}
