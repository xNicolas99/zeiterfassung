package io.github.xnicolas99.zeiterfassung

import android.app.Activity
import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Bundle
import androidx.core.content.IntentCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val installationMutex = Mutex()

private fun Context.recordInstallStatus(text: String) {
    prefs(this).edit().putString(DOWNLOAD_NOTICE, text).apply()
}

// PackageInstaller supplies EXTRA_STATUS and, when needed, the system's confirmation screen.
private fun Context.installCallback(session: Int): PendingIntent {
    val result = Intent(this, InstallResultActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
    val options = ActivityOptions.makeBasic()
    if (Build.VERSION.SDK_INT >= 36) {
        options.setPendingIntentCreatorBackgroundActivityStartMode(
            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE)
    } else if (Build.VERSION.SDK_INT >= 35) {
        @Suppress("DEPRECATION")
        options.setPendingIntentCreatorBackgroundActivityStartMode(
            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
    }
    return PendingIntent.getActivity(this, session, result, mutable or PendingIntent.FLAG_CANCEL_CURRENT,
        options.toBundle())
}

internal suspend fun installUpdate(ctx: Context, target: VerifiedMetadata) = withContext(Dispatchers.IO) {
    installationMutex.withLock {
        val pm = ctx.packageManager
        require(ctx.packageName == APP_ID && pm.canRequestPackageInstalls())
        require(target == prefs(ctx).cachedUpdate())
        val file = ctx.updateApk(target)
        val installer = pm.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(APP_ID)
        params.setSize(target.release.size)
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                ctx.verifyApk(file, target)
                session.openWrite("base.apk", 0, target.release.size).use { stream ->
                    file.inputStream().use { copyVerified(it, stream, target) }
                    session.fsync(stream)
                }
                currentCoroutineContext().ensureActive()
                if (!prepareUpdateBackup(ctx)) {
                    ctx.recordInstallStatus("Sicherung fehlgeschlagen. Prüfe freien Speicher und das gespeicherte Passwort unter Sicherung.")
                    installer.abandonSession(id)
                    return@withLock
                }
                currentCoroutineContext().ensureActive()
                require(target == prefs(ctx).cachedUpdate())
                ctx.recordInstallStatus("Bitte bestätige die Installation im Android-Dialog.")
                session.commit(ctx.installCallback(id).intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }
}

class InstallResultActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val prompt = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                runCatching { startActivity(requireNotNull(prompt)) }.onFailure {
                    recordInstallStatus("Android konnte die Bestätigung nicht öffnen. Bitte erneut versuchen.")
                }
            }
            PackageInstaller.STATUS_SUCCESS -> recordInstallStatus("Installation abgeschlossen.")
            PackageInstaller.STATUS_FAILURE_ABORTED -> recordInstallStatus("Installation abgebrochen.")
            else -> recordInstallStatus("Android konnte die Aktualisierung nicht installieren. Die bisherige Version bleibt erhalten.")
        }
        finish()
    }
}
