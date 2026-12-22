package io.github.xnicolas99.zeiterfassung

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.json.JSONObject

internal data class Repair(val hash: String, val damagedHash: String, val name: String)

internal fun repairPlan(rows: List<Entry>, folder: File): List<Repair> {
    val names = rows.filter { it.kind == "FILE" }.associateBy { it.str("sha256") }
    return rows.fileIds().mapNotNull { hash ->
        val file = File(folder, hash)
        if (!file.exists()) return@mapNotNull null
        val actual = file.inputStream().use { it.reportDigest() }
        if (actual == hash) null else Repair(hash, actual, displayFilename(names.getValue(hash).str("name")))
    }
}

/** Replacement needs explicit consent for the exact bytes seen during preview.
 * The old file survives even if storage fills before the atomic rename. */
internal fun restoreFiles(rows: List<Entry>, repairs: List<Repair>, staging: File, target: File, quarantine: File) {
    val confirmed = repairs.associateBy { it.hash }
    for (hash in rows.fileIds()) {
        val live = File(target, hash)
        val actual = if (live.exists()) live.inputStream().use { it.reportDigest() } else null
        if (actual == hash) continue
        val recovered = File(staging, hash)
        check(recovered.inputStream().use { it.reportDigest() } == hash)
        if (actual != null) {
            check(confirmed[hash]?.damagedHash == actual)
            check(quarantine.isDirectory || quarantine.mkdirs())
            val isolated = File.createTempFile("$hash-", ".damaged", quarantine)
            isolated.outputStream().use { output ->
                live.inputStream().use { it.copyTo(output) }
                output.fd.sync()
            }
            check(isolated.inputStream().use { it.reportDigest() } == actual)
        }
        Files.move(recovered.toPath(), live.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        check(live.inputStream().use { it.reportDigest() } == hash)
    }
}

internal data class ReminderHours(val start: Int, val end: Int) {
    init { require(start in 0..22 && end in (start + 1)..23) }
    fun save(settings: JSONObject): JSONObject = settings.put("noticeStart",start).put("noticeEnd",end)
}

internal fun reminderHours(settings: JSONObject): ReminderHours? {
    if (!settings.has("noticeStart") && !settings.has("noticeEnd")) return null
    return ReminderHours(settings.getInt("noticeStart"),settings.getInt("noticeEnd"))
}
