package io.github.xnicolas99.zeiterfassung

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream

class PortableBackupTest {
    @get:Rule val folder = TemporaryFolder()

    private val secret = "Reine Prüfdatei 123".toCharArray()
    private fun encrypted(): ByteArray {
        val settings = JSONObject().put("theme", "SYSTEM").put("multi", "ä".repeat(90_000))
        return ByteArrayOutputStream().also {
            PortableBackup.write(it, secret, Snapshot(emptyList(), settings, 123), folder.root)
        }.toByteArray()
    }

    @Test fun roundTripIsIndependentOfDeviceAndUsesFreshSalt() {
        val bytes = encrypted()
        assertFalse(bytes.contentEquals(encrypted()))
        assertFalse(bytes.decodeToString().contains("SYSTEM"))
        val data = PortableBackup.read(bytes.inputStream(), secret)
        assertEquals(123L, data.created)
        assertEquals("SYSTEM", data.settings.getString("theme"))
        assertEquals("ä".repeat(90_000), data.settings.getString("multi"))
    }

    @Test fun wrongPasswordDamagedAndTruncatedFilesFailClosed() {
        val bytes = encrypted()
        assertThrows(Exception::class.java) {
            PortableBackup.read(bytes.inputStream(), "falsche Passphrase".toCharArray())
        }
        for (invalid in listOf(
            bytes.copyOf().apply { this[100] = (this[100].toInt() xor 1).toByte() },
            bytes.copyOf(bytes.size - 20),
            bytes + 0.toByte()
        )) assertThrows(Exception::class.java) { PortableBackup.read(invalid.inputStream(), secret) }
    }

    @Test fun uploadRejectsPlainHttpInlineCredentialsAndQueries() {
        validateServer("https://example.invalid:8443/dav/test/")
        for (bad in listOf("http://example.invalid/", "https://name@example.invalid/", "https://example.invalid/?p=a")) {
            assertThrows(IllegalArgumentException::class.java) { validateServer(bad) }
        }
    }
}
