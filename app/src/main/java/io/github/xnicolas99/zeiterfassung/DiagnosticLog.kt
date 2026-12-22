package io.github.xnicolas99.zeiterfassung

import android.content.Context

data class DiagnosticLine(val time: Long, val event: DiagnosticEvent)

/**
 * The dedicated preference is absent until opt-in. An empty string means enabled
 * with no entries. No exception messages, user input, labels or identifiers.
 *
 * The app's callbacks, activities and workers share one process. Serialize their
 * read-modify-write cycles, including clear/disable, across all context wrappers.
 * SharedPreferences.apply updates memory immediately and persists asynchronously.
 */
internal class DiagnosticStore(
    private val read: () -> String?,
    private val write: (String?) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private companion object {
        val lock = Any()
        const val LIMIT = 150
        const val LIFETIME_MS = 7L * 24 * 60 * 60 * 1000
        val events = DiagnosticEvent.entries.associateBy { it.name }
    }

    private inline fun <T> safely(fallback: T, action: () -> T): T = try {
        synchronized(lock) { action() }
    } catch (_: Exception) {
        // Diagnostics must never block a booking or recursively log their own failure.
        fallback
    }

    fun enabled(): Boolean = safely(false) { read() != null }

    fun setEnabled(enabled: Boolean) = safely<Unit>(Unit) {
        if (!enabled) write(null)
        else if (read() == null) write("")
    }

    fun clear() = safely<Unit>(Unit) {
        if (read() != null) write("")
    }

    // Purge expired, future-dated and unrecognized records on every read or append.
    fun lines(append: DiagnosticEvent? = null): List<DiagnosticLine> = safely(emptyList()) {
        val raw = read() ?: return@safely emptyList()
        val now = clock()
        val retained = buildList<DiagnosticLine> {
            if (append != null && now > 0) add(DiagnosticLine(now, append))
            for (line in raw.lineSequence().take(LIMIT)) {
                if (size == LIMIT) break
                val time = line.substringBefore(':').toLongOrNull() ?: continue
                if (time <= 0 || time > now || now - time >= LIFETIME_MS) continue
                val event = events[line.substringAfter(':', "")] ?: continue
                add(DiagnosticLine(time, event))
            }
        }
        val clean = retained.joinToString("\n") { "${it.time}:${it.event.name}" }
        if (clean != raw) write(clean)
        retained
    }
}

private fun diagnosticStore(context: Context): DiagnosticStore {
    fun local() = context.getSharedPreferences("private_diagnostics", Context.MODE_PRIVATE)
    val key = "opt_in_records"
    return DiagnosticStore(
        read = { local().getString(key, null) },
        write = { value ->
            val editor = local().edit()
            if (value == null) editor.remove(key) else editor.putString(key, value)
            editor.apply()
        }
    )
}

fun diagnose(context: Context, event: DiagnosticEvent) {
    diagnosticStore(context).lines(event)
}

fun diagnostics(context: Context): List<DiagnosticLine> = diagnosticStore(context).lines()
fun clearDiagnostics(context: Context) = diagnosticStore(context).clear()
fun diagnosticsEnabled(context: Context): Boolean = diagnosticStore(context).enabled()
fun setDiagnosticsEnabled(context: Context, enabled: Boolean) = diagnosticStore(context).setEnabled(enabled)
