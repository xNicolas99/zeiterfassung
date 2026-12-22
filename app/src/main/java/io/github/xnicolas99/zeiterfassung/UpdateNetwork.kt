package io.github.xnicolas99.zeiterfassung

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.work.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

private const val ENDPOINT = "https://api.github.com/repos/$REPOSITORY/releases/latest"
private const val PERIODIC = "worklog-github-latest"
internal const val FETCH = "worklog-github-check"
internal const val DOWNLOAD = "worklog-apk-download"
private const val METADATA = "updateManifest"
private const val RELEASE = "updateRelease"
private const val ETAG = "updateETag"
internal const val CHECK_NOTICE = "updateCheckStatus"
internal const val DOWNLOAD_NOTICE = "updateDownloadStatus"
internal const val DAILY_UPDATES = "updateDaily"
internal const val WIFI = "updateWifi"
internal const val AUTO = "updateAutoDownload"
internal const val SUPPRESSED = "updateSkipAuto"
internal const val PERCENT = "percent"
private val checkMutex = Mutex()
private val downloadMutex = Mutex()

private class HttpProblem(val status: Int) : IOException()
private class WifiUnavailable : IOException()

private fun <T> request(
    url: String, etag: String? = null, network: Network? = null,
    handle: (HttpsURLConnection) -> T
): T {
    var target = URI.create(url)
    repeat(4) {
        val address = target.toURL()
        val conn = (network?.openConnection(address) ?: address.openConnection()) as HttpsURLConnection
        conn.instanceFollowRedirects = false
        conn.useCaches = false
        conn.connectTimeout = 12_000
        conn.readTimeout = 25_000
        conn.setRequestProperty("User-Agent", "WorkLog-Android")
        conn.setRequestProperty("Accept-Encoding", "identity")
        if (etag != null) conn.setRequestProperty("If-None-Match", etag)
        try {
            when (val status = conn.responseCode) {
                200, 304 -> return handle(conn)
                301, 302, 303, 307, 308 -> {
                    require(url != ENDPOINT)
                    val redirect = URI.create(conn.getHeaderField("Location") ?: error("Missing location"))
                    require(redirect.scheme == "https" && redirect.port in setOf(-1, 443) &&
                        redirect.userInfo == null && redirect.host in setOf(
                            "release-assets.githubusercontent.com", "objects.githubusercontent.com",
                            "github-releases.githubusercontent.com"
                        ))
                    target = redirect
                }
                else -> throw HttpProblem(status)
            }
        } finally {
            conn.disconnect()
        }
    }
    error("Redirect limit")
}

private fun HttpsURLConnection.boundedJson(maxBytes: Int): JSONObject {
    require(responseCode == 200 && contentLengthLong <= maxBytes)
    val bytes = ByteArrayOutputStream()
    inputStream.use { stream ->
        val buffer = ByteArray(8192)
        while (true) {
            val n = stream.read(buffer)
            if (n == -1) break
            require(bytes.size() + n <= maxBytes)
            bytes.write(buffer, 0, n)
        }
    }
    return JSONObject(bytes.toString("UTF-8"))
}

internal fun SharedPreferences.cachedUpdate(): VerifiedMetadata? = runCatching {
    val pub = parseRelease(JSONObject(getString(RELEASE, null) ?: return null))
    parseMetadata(pub, JSONObject(getString(METADATA, null) ?: return null))
}.getOrNull()

private fun inspectRelease(p: SharedPreferences): VerifiedMetadata? {
    val prior = p.cachedUpdate()
    return try {
        request(ENDPOINT, prior?.let { p.getString(ETAG, null) }) { conn ->
            if (conn.responseCode == 304) return@request requireNotNull(prior)
            val index = conn.boundedJson(256 * 1024)
            val release = parseRelease(index)
            val manifest = try {
                request(release.manifestUrl) { it.boundedJson(16384) }
            } catch (e: HttpProblem) {
                if (e.status == 404 || e.status == 410) throw MissingManifest()
                throw e
            }
            val metadata = parseMetadata(release, manifest)
            val change = p.edit().putString(RELEASE, index.toString()).putString(METADATA, manifest.toString())
                .putString(ETAG, conn.getHeaderField("ETag"))
            if (prior?.sha256 != metadata.sha256) change.remove(DOWNLOAD_NOTICE)
            change.apply()
            metadata
        }
    } catch (e: Exception) {
        // Keep the last known release while offline. Retire revoked or malformed publications.
        if (e is IOException && (e !is HttpProblem || e.status !in listOf(404, 410))) throw e
        p.edit().remove(RELEASE).remove(METADATA).remove(ETAG).remove(DOWNLOAD_NOTICE).apply()
        if (e is HttpProblem) null else throw e
    }
}

private val Context.updateDir get() = File(cacheDir, "updates")

internal fun Context.updateApk(target: VerifiedMetadata) =
    File(updateDir, "${target.sha256}.apk")

private fun Context.wifiNetwork(): Network? {
    if (!prefs(this).getBoolean(WIFI, true)) return null
    val cm = getSystemService(ConnectivityManager::class.java)!!
    val route = cm.activeNetwork ?: throw WifiUnavailable()
    val caps = cm.getNetworkCapabilities(route) ?: throw WifiUnavailable()
    if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) throw WifiUnavailable()
    return route
}

@Suppress("DEPRECATION")
internal fun Context.verifyApk(file: File, target: VerifiedMetadata) {
    val pm = packageManager
    val installed = pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
    val archive = requireNotNull(pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES))
    fun PackageInfo.signers() = requireNotNull(signingInfo).apkContentsSigners.orEmpty().map { it.toCharsString() }.toSet()
    validateIdentity(target, installed.longVersionCode, installed.packageName, installed.signers(),
        archive.longVersionCode, archive.versionName, archive.packageName, archive.signers())
}

private fun Context.downloadApk(
    target: VerifiedMetadata, progress: (Int) -> Unit
) {
    require(packageName == APP_ID && target.isNewer(BuildConfig.VERSION_CODE.toLong()))
    // Pin each redirect to the selected Wi-Fi network. Losing it must never move a transfer to cellular.
    val route = wifiNetwork()
    val destination = updateApk(target)
    check(updateDir.isDirectory || updateDir.mkdirs())
    updateDir.listFiles()?.filter { it != destination && it.extension == "apk" }?.forEach { it.delete() }
    val tmp = File.createTempFile("worklog-", ".apk", updateDir)
    try {
        request(target.release.apkUrl, network = route) { conn ->
            require(conn.responseCode == 200)
            require(conn.contentLengthLong == -1L || conn.contentLengthLong == target.release.size)
            conn.inputStream.use { stream ->
                tmp.outputStream().use { out ->
                    var last = -1
                    copyVerified(stream, out, target) {
                        if (it != last) {
                            if (wifiNetwork()?.let { active -> active != route } == true) throw WifiUnavailable()
                            last = it
                        }
                        progress(it)
                    }
                    out.fd.sync()
                }
            }
        }
        verifyApk(tmp, target)
        progress(100)
        require(prefs(this).cachedUpdate() == target)
        check(tmp.renameTo(destination))
    } finally {
        tmp.delete()
    }
}

internal fun scheduleUpdates(context: Context) {
    val wm = WorkManager.getInstance(context)
    if (!prefs(context).getBoolean(DAILY_UPDATES, true)) {
        wm.cancelUniqueWork(PERIODIC)
        return
    }
    val job = PeriodicWorkRequestBuilder<UpdateCheckWorker>(1, TimeUnit.DAYS)
        .addTag(PERIODIC)
        .setInitialDelay(1, TimeUnit.DAYS)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES).build()
    wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, job)
}

internal fun checkNow(context: Context) {
    WorkManager.getInstance(context).enqueueUniqueWork(
        FETCH, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<UpdateCheckWorker>().build())
}

internal fun downloadUpdate(context: Context, target: VerifiedMetadata, auto: Boolean) {
    val job = OneTimeWorkRequestBuilder<ApkDownloadWorker>()
        .setInputData(workDataOf("hash" to target.sha256, "auto" to auto))
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES).build()
    WorkManager.getInstance(context).enqueueUniqueWork(DOWNLOAD, ExistingWorkPolicy.KEEP, job)
}

private fun Throwable.forUser(download: Boolean) = when (this) {
    is MissingManifest -> "Stabile Version gefunden, aber die Update-Datei update.json fehlt. Bitte später erneut prüfen."
    is WifiUnavailable -> "Für den Download ist WLAN erforderlich."
    is HttpProblem -> when (status) {
        403, 429 -> "GitHub hat den Zugriff begrenzt. Bitte später erneut versuchen."
        else -> "GitHub ist nicht verfügbar (HTTP $status)."
    }
    is IOException -> "Verbindung oder Dateizugriff fehlgeschlagen. Bitte erneut versuchen."
    else -> if (download) "Download verworfen. Prüfsumme, Größe, Version, Paket oder Signatur ungültig."
        else "Die Release-Daten sind unvollständig oder ungültig."
}

private fun CoroutineWorker.backgroundCheck() =
    PERIODIC in tags || (this is ApkDownloadWorker && inputData.getBoolean("auto", false))

class UpdateCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val p = prefs(ctx)
        checkMutex.withLock {
            try {
                val target = inspectRelease(p)
                val available = target != null && target.isNewer(BuildConfig.VERSION_CODE.toLong())
                val status = when {
                    target == null -> "Bei GitHub ist keine stabile Version verfügbar."
                    available -> "Eine neue Version ist verfügbar."
                    else -> "Keine neuere Version verfügbar."
                }
                p.edit().putString(CHECK_NOTICE, stamp(System.currentTimeMillis()) + " · " + status).apply()
                if (target != null && available) {
                    ctx.remind(ReminderCandidate(Nudge.UPDATE, "WorkLog ${target.version} ist verfügbar.", target.code.toString()))
                    if (ctx.packageName == APP_ID && p.getBoolean(AUTO, false) &&
                        p.getString(SUPPRESSED, null) != target.sha256 && !ctx.updateApk(target).isFile) {
                        downloadUpdate(ctx, target, true)
                    }
                }
                diagnose(ctx, when {
                    target == null -> DiagnosticEvent.UPDATE_NO_RELEASE
                    available -> DiagnosticEvent.UPDATE_AVAILABLE
                    else -> DiagnosticEvent.UPDATE_CURRENT
                })
                Result.success()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                p.edit().putString(CHECK_NOTICE, e.forUser(false)).apply()
                if (backgroundCheck() && e is IOException && runAttemptCount < 3) return@withLock Result.retry()
                diagnose(ctx, if (e is MissingManifest) DiagnosticEvent.UPDATE_NO_MANIFEST else DiagnosticEvent.UPDATE_CHECK_FAILED)
                Result.success()
            }
        }
    }
}

class ApkDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val p = prefs(ctx)
        downloadMutex.withLock {
            val target = p.cachedUpdate()
            if (target == null || target.sha256 != inputData.getString("hash")) return@withLock Result.failure()
            if (inputData.getBoolean("auto", false) &&
                (!p.getBoolean(AUTO, false) || p.getString(SUPPRESSED, null) == target.sha256)) return@withLock Result.success()
            try {
                val worker = currentCoroutineContext()
                var last = -1
                ctx.downloadApk(target) { percent ->
                    worker.ensureActive()
                    if (percent > last) {
                        setProgressAsync(workDataOf(PERCENT to percent))
                        last = percent
                    }
                }
                p.edit().putString(DOWNLOAD_NOTICE, "APK geprüft. Bereit zur Installation.").apply()
                diagnose(ctx, DiagnosticEvent.UPDATE_DOWNLOAD_READY)
                Result.success()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                p.edit().putString(DOWNLOAD_NOTICE, e.forUser(true)).apply()
                if (backgroundCheck() && e is IOException && runAttemptCount < 3) return@withLock Result.retry()
                diagnose(ctx, DiagnosticEvent.UPDATE_DOWNLOAD_FAILED)
                Result.failure()
            }
        }
    }
}
