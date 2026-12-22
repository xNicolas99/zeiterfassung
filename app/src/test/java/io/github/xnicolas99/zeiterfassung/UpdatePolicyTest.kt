package io.github.xnicolas99.zeiterfassung

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CancellationException

class UpdatePolicyTest {
    private val digest = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val published = PublishedRelease("v1.10.0", 3, "Hinweise")
    private val target = VerifiedMetadata(published, 42, digest)
    private fun release() = JSONObject()
        .put("tag_name", published.tag)
        .put("body", published.notes)
        .put("draft", false)
        .put("prerelease", false)
        .put("assets", JSONArray(listOf("update.json", "WorkLog.apk", "WorkLog.apk.sha256").map {
            JSONObject().put("name", it).put("state", "uploaded").put("size", 3)
                .put("browser_download_url", published.directory + it)
        }))

    private fun metadata() = JSONObject().put("schemaVersion", 1)
        .put("applicationId", APP_ID).put("apkAsset", "WorkLog.apk")
        .put("sha256", digest).put("versionName", "1.10.0")
        .put("versionCode", 42).put("sizeBytes", 3)

    @Test fun replacementDoesNotLeaveAStaleUpgradeOffer() {
        val old = "22.12.2026 08:42:00 · Eine neue Version ist verfügbar."
        assertEquals(old, updateCheckNotice(old, target, 41))
        assertEquals("Die zuletzt gefundene Version ist bereits installiert.", updateCheckNotice(old, target, 42))
        assertFalse(updateCheckNotice(old, target, 43)!!.contains(UPDATE_AVAILABLE_NOTICE))
        assertEquals("Fehler beim Abruf", updateCheckNotice("Fehler beim Abruf", target, 42))
        assertNull(updateCheckNotice(null, null, 42))
    }

    @Test fun missingManifestHasItsOwnStatus() {
        val index = release()
        index.getJSONArray("assets").remove(0)
        assertThrows(MissingManifest::class.java) { parseRelease(index) }
    }

    @Test fun stableReleaseOnly() {
        assertEquals(published, parseRelease(release()))
        for (field in listOf("draft", "prerelease")) {
            assertThrows(IllegalArgumentException::class.java) { parseRelease(release().put(field, true)) }
        }
        for (tag in listOf("v1.10.0-beta", "1.10.0", "v01.2.3", "v1.2.3/../abc")) {
            assertThrows(IllegalArgumentException::class.java) { parseRelease(release().put("tag_name", tag)) }
        }
    }

    @Test fun onlyExpectedPublishedAssetsFromThisRepository() {
        for (change in listOf("state" to "pending", "size" to MAX_APK + 1,
            "browser_download_url" to "https://github.com/xNicolas99/another-repo/releases/download/v1.10.0/WorkLog.apk",
            "browser_download_url" to published.apkUrl.replace("https", "http"),
            "name" to "update.json")) {
            val bad = release()
            bad.getJSONArray("assets").getJSONObject(1).put(change.first, change.second)
            assertThrows(IllegalArgumentException::class.java) { parseRelease(bad) }
        }
        val missing = release()
        missing.getJSONArray("assets").remove(2)
        assertThrows(IllegalArgumentException::class.java) { parseRelease(missing) }
    }

    @Test fun malformedManifestNeverOffersDownload() {
        for (change in listOf("schemaVersion" to 2, "applicationId" to "other", "apkAsset" to "other.apk",
            "sizeBytes" to 4, "sizeBytes" to "3", "sha256" to digest.uppercase(), "sha256" to digest.take(30),
            "versionName" to "1.10.1", "versionCode" to 0, "versionCode" to "42",
            "versionCode" to 41.9, "versionCode" to 2_100_000_001L)) {
            assertThrows(IllegalArgumentException::class.java) {
                parseMetadata(published, metadata().put(change.first, change.second))
            }
        }
    }

    @Test fun compareCodesNotVersionStrings() {
        assertEquals(target, parseMetadata(published, metadata()))
        assertTrue(target.isNewer(41))
        assertFalse(target.isNewer(42))
        assertFalse(target.isNewer(43))
    }

    @Test fun packageSignatureAndActualVersionMustAllMatch() {
        fun verify(packageName: String = APP_ID, cert: String = "publisher", code: Long = 42,
                   installed: Long = 12, name: String = target.version) {
            validateIdentity(target, installed, APP_ID, setOf("publisher"), code, name, packageName, setOf(cert))
        }
        verify()
        assertThrows(IllegalArgumentException::class.java) { verify(packageName = "$APP_ID.debug") }
        assertThrows(IllegalArgumentException::class.java) { verify(cert = "unknown") }
        assertThrows(IllegalArgumentException::class.java) { verify(code = 43) }
        assertThrows(IllegalArgumentException::class.java) { verify(installed = 42) }
        assertThrows(IllegalArgumentException::class.java) { verify(name = "1.9.9") }
        assertThrows(IllegalArgumentException::class.java) {
            validateIdentity(target, 1, APP_ID, emptySet(), 42, target.version, APP_ID, emptySet())
        }
    }

    @Test fun copyAndVerifyChecksEveryByte() {
        val out = ByteArrayOutputStream()
        val progress = mutableListOf<Int>()
        copyVerified("abc".byteInputStream(), out, target) { progress.add(it) }
        assertEquals("abc", out.toString())
        assertEquals(100, progress.last())
        for (data in listOf("", "ab", "abcd", "abcde", "abb")) {
            assertThrows(IllegalArgumentException::class.java) {
                copyVerified(data.byteInputStream(), null, target)
            }
        }
    }

    @Test fun cancellationAndConnectionFailurePropagate() {
        assertThrows(CancellationException::class.java) {
            copyVerified("abc".byteInputStream(), null, target) { throw CancellationException() }
        }
        assertThrows(IOException::class.java) {
            val offline = object : InputStream() {
                override fun read(): Int = throw IOException()
            }
            copyVerified(offline, null, target)
        }
    }
}
