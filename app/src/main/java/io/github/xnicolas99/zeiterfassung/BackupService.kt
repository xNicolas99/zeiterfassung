package io.github.xnicolas99.zeiterfassung

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.work.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.security.KeyStore
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

private const val VAULT = "WorkLog.Backup.1"
private const val SECRET = "recovery"
private const val DAV = "webdav"
private const val DAILY = "encrypted-daily"
private const val UPLOAD = "encrypted-upload"
private val backupLock = Mutex()

/** Keystore wraps automation secrets only. The portable files never depend on this device. */
internal class BackupVault(context: Context) {
    private val store = context.getSharedPreferences(VAULT, Context.MODE_PRIVATE)

    @Synchronized private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return ks.getKey(VAULT, null) as? SecretKey ?: KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(VAULT,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).build())
                generateKey()
            }
    }

    private fun save(name: String, value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(name.toByteArray())
        val sealed = cipher.iv + cipher.doFinal(value.toByteArray())
        check(store.edit().putString(name, Base64.getEncoder().encodeToString(sealed)).commit())
    }

    private fun read(name: String): String {
        val bytes = Base64.getDecoder().decode(checkNotNull(store.getString(name, null)))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD(name.toByteArray())
        return String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
    }

    val configured get() = store.contains(SECRET)
    val cloud get() = store.contains(DAV)
    fun passphrase() = read(SECRET).toCharArray()
    fun remember(passphrase: String) {
        require(passphrase.trim().length >= 12)
        save(SECRET, passphrase)
    }

    fun configure(url: String, user: String, password: String) {
        validateServer(url)
        require(user.isNotBlank() && ':' !in user && password.isNotBlank())
        save(DAV, JSONObject().put("url", url).put("user", user).put("password", password).toString())
    }

    fun forgetPassphrase() = store.edit().remove(SECRET).apply()
    fun forgetDav() = store.edit().remove(DAV).apply()

    /** WebDAV PUT to a unique file. Never follow redirects with credentials. */
    fun upload(file: File) {
        val cfg = JSONObject(read(DAV))
        val server = cfg.getString("url")
        validateServer(server)
        val credentials = cfg.getString("user") + ":" + cfg.getString("password")
        val url = URI(server.trimEnd('/') + "/" + file.name).toURL()
        val conn = url.openConnection() as HttpsURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 20_000
            conn.readTimeout = 60_000
            conn.requestMethod = "PUT"
            conn.setRequestProperty("Authorization", "Basic " + Base64.getEncoder().encodeToString(credentials.toByteArray()))
            conn.setRequestProperty("Content-Type", "application/octet-stream")
            conn.setRequestProperty("If-None-Match", "*")
            conn.setFixedLengthStreamingMode(file.length())
            conn.doOutput = true
            conn.outputStream.use { dest -> file.inputStream().use { it.copyTo(dest) } }
            val code = conn.responseCode
            if (code !in setOf(200, 201, 204)) throw UploadRejected(code)
        } finally {
            conn.disconnect()
        }
    }
}

internal fun validateServer(url: String) {
    val uri = URI(url)
    require(uri.scheme == "https" && !uri.host.isNullOrEmpty() &&
        uri.userInfo == null && uri.query == null && uri.fragment == null)
}

private fun String.isPortableFlag() = startsWith("reminder:") || this == "updateDaily" || this == "updateWifi"

private fun backupSettings(context: Context) = JSONObject().apply {
    val options = prefs(context)
    for ((k, v) in options.all) {
        if ((k == "theme" && v is String) || (k.isPortableFlag() && v is Boolean)) put(k, v)
    }
    for (nudge in Nudge.entries) put(nudge.key, options.getBoolean(nudge.key, nudge.default))
    ReminderHours(options.getInt("noticeStart",9),options.getInt("noticeEnd",18)).save(this)
}

internal fun backupVersions(context: Context): List<File> =
    File(context.noBackupFilesDir, "versions").listFiles().orEmpty()
        .filter { it.isFile && it.name.startsWith("WorkLog-") && it.extension == "wlb" }
        .sortedByDescending { it.lastModified() }

internal suspend fun createVersion(context: Context, password: CharArray): File = withContext(Dispatchers.IO) {
    try {
        backupLock.withLock {
            val snapshot = Snapshot(ledger(context).rows(), backupSettings(context))
            val folder = File(context.noBackupFilesDir, "versions").apply { mkdirs() }
            val temp = File(folder, "writing.part")
            val result = File(folder, "WorkLog-${snapshot.created}-${UUID.randomUUID()}.wlb")
            try {
                temp.outputStream().use { out ->
                    PortableBackup.write(out, password, snapshot, attachments(context))
                    out.fd.sync()
                }
                val checked = temp.inputStream().use { PortableBackup.read(it, password) }
                check(checked.rows == snapshot.rows && checked.created == snapshot.created &&
                    reminderHours(checked.settings) == reminderHours(snapshot.settings))
                check(temp.renameTo(result))
                val config = prefs(context)
                config.edit().putLong("lastBackup", snapshot.created).apply()
                // Prune only older private versions after successfully verifying a new one.
                val days = config.getInt("backupDays", 30).coerceIn(1, 3650)
                val cutoff = snapshot.created - TimeUnit.DAYS.toMillis(days.toLong())
                backupVersions(context).filter { it != result && it.lastModified() < cutoff }
                    .forEach { it.delete() }
                result
            } finally {
                temp.delete()
            }
        }
    } finally {
        password.fill('\u0000')
    }
}

internal suspend fun copyVersion(context: Context, file: File, uri: Uri) = withContext(Dispatchers.IO) {
    require(uri.scheme == "content")
    val resolver = context.contentResolver
    checkNotNull(resolver.openOutputStream(uri, "wt")).use { out ->
        file.inputStream().use { it.copyTo(out) }
    }
    check(file.inputStream().use { it.reportDigest() } ==
        checkNotNull(resolver.openInputStream(uri)).use { it.reportDigest() })
}

internal data class BackupPreview(
    val created: Long, val records: Int, val files: Int, val head: String?, val compatible: Boolean,
    val repairs: List<Repair>, val hours: ReminderHours?, val openShift: Long?, val runningTasks: Int
)

/**
 * The picker, decryption and preview are cancellable. Once a confirmed restore
 * starts publishing files, finish it even if the initiating screen goes away.
 * The caller holds backupLock and runs on Dispatchers.IO throughout.
 */
internal suspend fun commitRestore(
    data: Snapshot,
    preferences: SharedPreferences,
    installData: suspend () -> Unit,
    reschedule: () -> Unit
) {
    val hours = reminderHours(data.settings)
    currentCoroutineContext().ensureActive()
    withContext(NonCancellable) {
        installData()
        val edit = preferences.edit()
        for (key in data.settings.keys()) {
            val value = data.settings.opt(key)
            if (key == "theme" && value is String) edit.putString(key, value)
            if (key.isPortableFlag() && value is Boolean) edit.putBoolean(key, value)
        }
        hours?.let {
            edit.putInt("noticeStart",it.start).putInt("noticeEnd",it.end)
        }
        check(edit.putLong("lastRestore",System.currentTimeMillis()).commit())
        hours?.let {
            check(preferences.getInt("noticeStart",-1) == it.start && preferences.getInt("noticeEnd",-1) == it.end)
        }
        reschedule()
    }
}

internal suspend fun inspectBackup(
    context: Context,
    source: () -> InputStream,
    password: CharArray,
    confirmed: BackupPreview? = null
): BackupPreview = withContext(Dispatchers.IO) {
    try {
        backupLock.withLock {
            val staging = File(context.noBackupFilesDir, "restore-staging")
            staging.deleteRecursively()
            try {
                if (confirmed != null) check(staging.mkdirs())
                val data = source().use {
                    PortableBackup.read(it, password, if (confirmed != null) staging else null)
                }
                val current = ledger(context).rows()
                val compatible = current.size <= data.rows.size && current.indices.all { data.rows[it] == current[it] }
                val clocks = data.rows.clocks()
                val open = if (clocks.lastOrNull()?.kind == "END") null else clocks.lastOrNull { it.kind == "START" }?.at
                val preview = BackupPreview(data.created, data.rows.size, data.rows.fileIds().size,
                    data.rows.lastOrNull()?.hash, compatible,
                    if (compatible) repairPlan(data.rows, attachments(context)) else emptyList(),
                    reminderHours(data.settings), open,
                    data.rows.active().count { it.kind == "TASK" && it.num("end") == 0L })
                if (confirmed != null) {
                    check(preview == confirmed && preview.compatible)
                    val app = context.applicationContext
                    commitRestore(data, prefs(app), installData = {
                        restoreFiles(data.rows, confirmed.repairs, staging, attachments(app),
                            File(app.noBackupFilesDir, "restore-quarantine"))
                        ledger(app).restore(data.rows)
                    }, reschedule = {
                        scheduleReminders(app)
                        registerPlaces(app)
                    })
                }
                preview
            } finally {
                staging.deleteRecursively()
            }
        }
    } finally {
        password.fill('\u0000')
    }
}

suspend fun prepareUpdateBackup(context: Context): Boolean = withContext(Dispatchers.IO) {
    try {
        createVersion(context, BackupVault(context).passphrase())
        true
    } catch (_: Exception) {
        false
    }
}

fun scheduleBackup(context: Context) {
    val manager = WorkManager.getInstance(context)
    if (prefs(context).getBoolean("dailyBackup", false)) {
        manager.enqueueUniquePeriodicWork(DAILY, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<DailyBackupWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiresStorageNotLow(true).build()).build())
    } else {
        manager.cancelUniqueWork(DAILY)
        manager.cancelUniqueWork(UPLOAD)
    }
}

/** The server answered, but did not store the file. */
internal class UploadRejected(val code: Int) : IllegalStateException("HTTP $code")

internal enum class UploadState(val text: String) {
    WAITING("Lokal geprüft, Upload ausstehend"),
    DONE("Lokal geprüft und hochgeladen"),
    PRESENT("Lokal geprüft, Datei liegt bereits auf dem Server"),
    RETRY("Lokal geprüft, WebDAV nicht erreichbar. Weiterer Versuch folgt."),
    FAILED("Lokal geprüft, WebDAV fehlgeschlagen. Ziel und Zugang prüfen.")
}

/** Repeats only what can recover without the user. Wrong credentials must not be sent again and again. */
internal fun uploadState(send: () -> Unit): UploadState = try {
    send()
    UploadState.DONE
} catch (e: UploadRejected) {
    when {
        // The name is unique, so an earlier attempt stored the file and only its answer was lost.
        e.code == 412 -> UploadState.PRESENT
        e.code in setOf(408, 423, 429) || e.code >= 500 -> UploadState.RETRY
        else -> UploadState.FAILED
    }
} catch (_: IOException) {
    UploadState.RETRY
} catch (_: Exception) {
    UploadState.FAILED
}

internal fun uploadRequest(name: String) = OneTimeWorkRequestBuilder<BackupUploadWorker>()
    .setInputData(workDataOf("name" to name))
    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES).build()

class DailyBackupWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val config = prefs(ctx)
        if (!config.getBoolean("dailyBackup", false)) return@withContext Result.success()
        val vault = BackupVault(ctx)
        val file = try {
            createVersion(ctx, vault.passphrase())
        } catch (_: Exception) {
            diagnose(ctx, DiagnosticEvent.DAILY_FAILED)
            config.edit().putString("backupResult", "Lokale Sicherung fehlgeschlagen").apply()
            return@withContext Result.failure()
        }
        val cloud = vault.cloud
        config.edit().putString("backupResult", if (cloud) UploadState.WAITING.text else "Lokal geprüft").apply()
        // Each version is complete. A newer one replaces an upload that is still waiting.
        if (cloud) WorkManager.getInstance(ctx)
            .enqueueUniqueWork(UPLOAD, ExistingWorkPolicy.REPLACE, uploadRequest(file.name))
        Result.success()
    }
}

/** Waits for a connection, so a daily backup made offline still reaches the server. */
class BackupUploadWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val vault = BackupVault(ctx)
        val file = backupVersions(ctx).firstOrNull { it.name == inputData.getString("name") }
        if (!vault.cloud || file == null) {
            prefs(ctx).edit().putString("backupResult", "Lokal geprüft, Upload entfallen").apply()
            return@withContext Result.success()
        }
        val state = uploadState { vault.upload(file) }
        // A newer version or the user has ended this upload while it was running.
        ensureActive()
        prefs(ctx).edit().putString("backupResult", state.text).apply()
        when (state) {
            UploadState.DONE, UploadState.PRESENT -> Result.success()
            else -> {
                diagnose(ctx, DiagnosticEvent.CLOUD_FAILED)
                if (state == UploadState.RETRY) Result.retry() else Result.failure()
            }
        }
    }
}
