package io.github.xnicolas99.zeiterfassung

import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.Settings
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
private fun activeWork(name: String): WorkInfo? {
    val manager = WorkManager.getInstance(LocalContext.current)
    val list by remember(name) { manager.getWorkInfosForUniqueWorkFlow(name) }.collectAsState(emptyList())
    return list.firstOrNull { !it.state.isFinished }
}

@Composable
fun UpdatePage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = prefs(context)
    val checking = activeWork(FETCH) != null
    val download = activeWork(DOWNLOAD)
    var changing by remember { mutableIntStateOf(0) }
    var installing by remember { mutableStateOf(false) }
    DisposableEffect(p) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> changing++ }
        p.registerOnSharedPreferenceChangeListener(listener)
        onDispose { p.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val target = remember(changing) { p.cachedUpdate() }
    val lastCheck = remember(changing) { p.getString(CHECK_NOTICE, null) }
    val lastDownload = remember(changing) { p.getString(DOWNLOAD_NOTICE, null) }
    Panel("App-Version") {
        Text("Installiert · ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        if (context.packageName != APP_ID) {
            Text("Testversion mit eigener Paket-ID. Produktive Updates lassen sich nur über die signierte Ausgabe installieren.")
        }
        Text(lastCheck ?: "Bei der Prüfung wird eine Verbindung zu GitHub hergestellt.")
        if (checking) {
            LinearProgressIndicator()
            Text("Suche nach stabilen Versionen …")
        } else if (!installing) Action("Auf Updates prüfen") { checkNow(context) }
    }
    if (target != null && target.isNewer(BuildConfig.VERSION_CODE.toLong())) {
        Panel("Verfügbar · ${target.version}") {
            Text(target.release.notes.ifBlank { "Keine Versionshinweise vorhanden." })
            Text("WorkLog.apk · ${target.release.size / 1024} KiB")
            if (context.packageName == APP_ID) {
                val file = context.updateApk(target)
                if (download != null) {
                    val progress = download.progress.getInt(PERCENT, 0)
                    LinearProgressIndicator(progress = { progress / 100f })
                    Text(if (download.state == WorkInfo.State.RUNNING) "Download · $progress %" else "Download wartet")
                    Action("Abbrechen") {
                        p.edit().putString(SUPPRESSED, target.sha256)
                            .putString(DOWNLOAD_NOTICE, "Download abgebrochen.").apply()
                        WorkManager.getInstance(context).cancelUniqueWork(DOWNLOAD)
                    }
                } else if (installing) {
                    Text("Prüfe APK und erstelle eine verschlüsselte Sicherung …")
                    LinearProgressIndicator()
                } else {
                    lastDownload?.let { Text(it) }
                    if (file.exists() && file.length() == target.release.size) {
                        Text("Unter Sicherung muss das Passwort für automatische Sicherungen gespeichert sein. Android verlangt eine Freigabe für diese Quelle und die Bestätigung der Installation.")
                        Action("Installation vorbereiten") {
                            if (!context.packageManager.canRequestPackageInstalls()) {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                        Uri.parse("package:${context.packageName}")))
                                }.onFailure { context.tell("Öffne in Android die Freigabe für unbekannte Apps.") }
                            } else {
                                installing = true
                                scope.launch {
                                    try {
                                        installUpdate(context, target)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        p.edit().putString(DOWNLOAD_NOTICE, "Prüfung oder Installation fehlgeschlagen. Bitte erneut herunterladen.").apply()
                                    } finally {
                                        installing = false
                                    }
                                }
                            }
                        }
                    }
                    Action(if (file.exists()) "Erneut herunterladen" else "Update herunterladen") {
                        p.edit().remove(SUPPRESSED).remove(DOWNLOAD_NOTICE).apply()
                        downloadUpdate(context, target, false)
                    }
                }
            }
        }
    }
    Panel("Automatik") {
        var daily by remember { mutableStateOf(p.getBoolean(DAILY_UPDATES, true)) }
        Toggle("Täglich bei GitHub prüfen", daily) {
            daily = it
            p.edit().putBoolean(DAILY_UPDATES, it).apply()
            scheduleUpdates(context)
        }
        if (context.packageName == APP_ID) {
            var auto by remember { mutableStateOf(p.getBoolean(AUTO, false)) }
            var wifi by remember { mutableStateOf(p.getBoolean(WIFI, true)) }
            Toggle("Automatisch herunterladen", auto) {
                auto = it
                p.edit().putBoolean(AUTO, it).apply()
            }
            Toggle("Nur über WLAN herunterladen", wifi) {
                wifi = it
                p.edit().putBoolean(WIFI, it).apply()
            }
        }
        Text("Die Prüfung sendet keine Arbeitsdaten. Den Hinweis auf neue Versionen kannst du unter Erinnerungen ausschalten.")
    }
}
