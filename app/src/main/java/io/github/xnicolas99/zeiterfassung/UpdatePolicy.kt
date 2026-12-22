package io.github.xnicolas99.zeiterfassung

import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

internal const val APP_ID = "io.github.xnicolas99.zeiterfassung"
internal const val REPOSITORY = "xNicolas99/zeiterfassung"
internal const val MAX_APK = 200L * 1024 * 1024
private const val APK = "WorkLog.apk"
private const val INDEX = "update.json"
private val stableVersion = Regex("""(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)""")

internal data class PublishedRelease(val tag: String, val size: Long, val notes: String) {
    val directory get() = "https://github.com/$REPOSITORY/releases/download/$tag/"
    val manifestUrl get() = directory + INDEX
    val apkUrl get() = directory + APK
}

internal data class VerifiedMetadata(
    val release: PublishedRelease,
    val code: Long,
    val sha256: String
) {
    val version: String get() = release.tag.substring(1)
    fun isNewer(installedCode: Long): Boolean = code > installedCode
}

// Refuse type coercion, duplicate assets, external URLs and unpublished assets.
private fun JSONObject.positive(key: String, maximum: Long): Long {
    val value = get(key)
    require(value is Int || value is Long)
    return getLong(key).also { require(it in 1..maximum) }
}

internal const val UPDATE_AVAILABLE_NOTICE = "Eine neue Version ist verfügbar."

// 1.0.0 stored a timestamp and the rendered message across package replacements.
internal fun updateCheckNotice(last: String?, target: VerifiedMetadata?, installedCode: Long): String? {
    if (last == null || !last.endsWith(" · $UPDATE_AVAILABLE_NOTICE") ||
        target == null || target.isNewer(installedCode)) return last
    return if (target.code == installedCode) "Die zuletzt gefundene Version ist bereits installiert."
        else "Die installierte Version ist neuer als die zuletzt gefundene Version."
}

internal class MissingManifest : IllegalArgumentException()

internal fun parseRelease(json: JSONObject): PublishedRelease {
    require(json.get("draft") == false && json.get("prerelease") == false)
    val tag = json.getString("tag_name")
    require(tag.startsWith("v") && tag.length < 65 && stableVersion.matches(tag.drop(1)))
    val assets = json.getJSONArray("assets")
    val expected = mapOf(APK to MAX_APK, INDEX to 16384L, "$APK.sha256" to 1024L)
    if ((0 until assets.length()).none { assets.getJSONObject(it).optString("name") == INDEX }) {
        throw MissingManifest()
    }
    require(assets.length() == expected.size)
    val byName = (0 until assets.length()).map { assets.getJSONObject(it) }.associateBy { it.getString("name") }
    require(byName.keys == expected.keys)
    val release = PublishedRelease(tag, byName.getValue(APK).positive("size", MAX_APK), json.optString("body").take(20000))
    byName.forEach { (name, asset) ->
        asset.positive("size", expected.getValue(name))
        require(asset.getString("state") == "uploaded")
        require(asset.getString("browser_download_url") == release.directory + name)
    }
    return release
}

internal fun parseMetadata(release: PublishedRelease, json: JSONObject): VerifiedMetadata {
    require(json.positive("schemaVersion", 1) == 1L)
    require(json.getString("applicationId") == APP_ID)
    require(json.getString("apkAsset") == APK)
    require(json.positive("sizeBytes", MAX_APK) == release.size)
    require("v" + json.getString("versionName") == release.tag)
    val sha = json.getString("sha256")
    require(sha.matches(Regex("[0-9a-f]{64}")))
    return VerifiedMetadata(release, json.positive("versionCode", 2_100_000_000L), sha)
}

internal fun validateIdentity(
    target: VerifiedMetadata, installedCode: Long, installedPackage: String, installedSigners: Set<String>,
    archiveCode: Long, archiveVersion: String?, archivePackage: String, archiveSigners: Set<String>
) {
    require(target.isNewer(installedCode) && archiveCode == target.code && archiveVersion == target.version)
    require(archivePackage == APP_ID && archivePackage == installedPackage)
    require(installedSigners.isNotEmpty() && installedSigners == archiveSigners)
}

internal fun copyVerified(
    source: InputStream,
    destination: OutputStream?,
    target: VerifiedMetadata,
    onProgress: (Int) -> Unit = {}
) {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val n = source.read(buffer)
        if (n < 0) break
        total += n
        require(total <= target.release.size)
        destination?.write(buffer, 0, n)
        digest.update(buffer, 0, n)
        onProgress((100 * total / target.release.size).toInt())
    }
    require(total == target.release.size)
    require(digest.digest().joinToString("") { "%02x".format(it) } == target.sha256)
}
