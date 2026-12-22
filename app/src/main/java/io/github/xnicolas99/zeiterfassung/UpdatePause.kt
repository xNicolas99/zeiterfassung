package io.github.xnicolas99.zeiterfassung

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.abs

internal const val UPDATE_PAUSE_NOTICE = "updatePauseNotice"
private const val PENDING = "installWindowV1"
private val windowLock = Mutex()

// Android can kill the old process before either the success callback or the
// replacement broadcast. Only a verified package change can create a pause.
internal data class InstallWindow(
    val session: Int, val target: Long, val clockSeq: Long,
    val start: Long, val elapsed: Long, val boot: Int
) {
    val key get() = "installation-$target-$session"

    fun encode(): String = JSONObject().put("session",session).put("target",target)
        .put("clock",clockSeq).put("start",start).put("elapsed",elapsed).put("boot",boot).toString()

    companion object {
        fun parse(raw: String) = with(JSONObject(raw)) {
            InstallWindow(getInt("session"), getLong("target"), getLong("clock"),
                getLong("start"), getLong("elapsed"), getInt("boot"))
        }
    }

    // Reject ambiguous times (e.g. clock change, reboot or a forgotten Android dialog).
    fun matches(code: Long, installedAt: Long, now: Long, uptime: Long, currentBoot: Int) =
        code == target && boot == currentBoot && boot >= 0 && uptime >= elapsed &&
            installedAt <= now && installedAt - start in 1L..(15 * 60_000L) &&
            abs((now - start) - (uptime - elapsed)) <= 2_000
}

internal fun updatePauseChanges(rows: List<Entry>, window: InstallWindow, installedAt: Long): List<Change> {
    val pauseId = window.key + "-pause"
    val resumeId = window.key + "-resume"
    // A restart after the DB commit and before clearing the marker must not replay
    // either event, even if the user later corrected or cancelled this pause.
    if (rows.any { it.id == pauseId || it.id == resumeId }) return emptyList()
    require(installedAt > window.start)
    val clocks = rows.clocks()
    val before = clocks.lastOrNull { it.at <= window.start }
    require(before != null && before.seq == window.clockSeq &&
        (before.kind == "START" || before.kind == "RESUME"))
    require(clocks.none { it.at > window.start && it.at <= installedAt })
    val data = JSONObject().put("mode","Update-Pause")
    return listOf(
        Change("PAUSE", window.start, data, pauseId, "App-Update"),
        Change("RESUME", installedAt, data, resumeId, "App-Update")
    )
}

private fun Context.bootCount() = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)

internal fun canPauseForUpdate(last: Entry, reading: ClockReading): Boolean =
    (last.kind == "START" || last.kind == "RESUME") && last.seq == reading.seq &&
        last.at <= reading.wall && !reading.deviates

// A previous app version may already have saved the window after a clock
// jump. Recheck its exact source row, using any local anchor from a restore.
// The write transaction still revalidates the sequence and the whole interval.
internal suspend fun Ledger.applyUpdatePause(
    window: InstallWindow, installedAt: Long, read: (Entry) -> ClockReading
) {
    val source = rows().firstOrNull { it.seq == window.clockSeq }
    require(source != null && canPauseForUpdate(source,read(source)))
    updatePause(window,installedAt)
}

internal suspend fun rememberInstallation(ctx: Context, session: Int, target: Long) = withContext(Dispatchers.IO) {
    windowLock.withLock {
        require(session >= 0 && ctx.packageName == APP_ID && target > BuildConfig.VERSION_CODE)
        val last = ledger(ctx).rows().clocks().lastOrNull()
        val editor = prefs(ctx).edit().remove(UPDATE_PAUSE_NOTICE).remove(PENDING)
        if (last != null && (last.kind == "START" || last.kind == "RESUME")) {
            val reading = ctx.clockReading(last)
            if (canPauseForUpdate(last,reading)) {
                val window = InstallWindow(session, target, last.seq, reading.wall,
                    SystemClock.elapsedRealtime(), ctx.bootCount())
                editor.putString(PENDING, window.encode())
            } else {
                editor.putString(UPDATE_PAUSE_NOTICE,
                    "Uhrzeit weicht vom Timer ab. Keine automatische Update-Pause. Bitte die Zeitachse prüfen.")
                diagnose(ctx, DiagnosticEvent.UPDATE_PAUSE_SKIPPED)
            }
        }
        // Must survive process replacement as soon as the system prompt is shown.
        check(editor.commit())
    }
}

internal suspend fun cancelInstallation(ctx: Context, session: Int) = withContext(Dispatchers.IO) {
    windowLock.withLock {
        val settings = prefs(ctx)
        val raw = settings.getString(PENDING, null) ?: return@withLock
        if (InstallWindow.parse(raw).session == session) settings.edit().remove(PENDING).commit()
    }
}

internal suspend fun reconcileInstallation(ctx: Context) = withContext(Dispatchers.IO) {
    try {
        windowLock.withLock {
            val settings = prefs(ctx)
            val raw = settings.getString(PENDING, null) ?: return@withLock
            val window = InstallWindow.parse(raw)
            val pm = ctx.packageManager
            val pkg = pm.getPackageInfo(ctx.packageName, 0)
            if (pkg.longVersionCode < window.target) {
                // In the old process the system may still be awaiting confirmation.
                if (pm.packageInstaller.getSessionInfo(window.session) == null)
                    settings.edit().remove(PENDING).commit()
                return@withLock
            }
            val end = pkg.lastUpdateTime
            val applied = if (window.matches(pkg.longVersionCode, end, System.currentTimeMillis(),
                    SystemClock.elapsedRealtime(), ctx.bootCount())) {
                try {
                    ledger(ctx).applyUpdatePause(window, end) { ctx.clockReading(it) }
                    true
                } catch (_: IllegalArgumentException) {
                    // A clock disagreement or conflicting manual booking takes priority.
                    false
                }
            } else false
            val notice = if (applied) "Update-Pause · ${stamp(window.start)} – ${stamp(end)}"
                else "Update-Zeitraum unklar. Keine automatische Pause gebucht. Bitte die Zeitachse prüfen."
            check(settings.edit().remove(PENDING).putString(UPDATE_PAUSE_NOTICE, notice).commit())
            diagnose(ctx, if (applied) DiagnosticEvent.UPDATE_PAUSE_APPLIED else DiagnosticEvent.UPDATE_PAUSE_SKIPPED)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // Leave the marker available for a retry on the next launch.
        prefs(ctx).edit().putString(UPDATE_PAUSE_NOTICE,
            "Update-Pause konnte nicht geprüft werden. WorkLog erneut öffnen und Zeitachse prüfen.").apply()
        diagnose(ctx, DiagnosticEvent.UPDATE_PAUSE_FAILED)
    }
}
