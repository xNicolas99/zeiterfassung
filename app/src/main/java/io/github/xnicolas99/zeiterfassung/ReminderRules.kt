package io.github.xnicolas99.zeiterfassung

import java.time.LocalDate

internal enum class Nudge(val title: String, val default: Boolean = false, val page: String = "Heute") {
    CLOCK("Schnellaktionen bei laufender Arbeit", true),
    START("Arbeitsbeginn vergessen"),
    END("Feierabend vergessen"),
    BREAK("Pause läuft seit einer Stunde"),
    TASK("Stündliche Tätigkeitsdokumentation", page = "Tätigkeiten"),
    INCOMPLETE("Unvollständiger Vortag", page = "Zeitachse"),
    TARGET("Tagessoll erreicht"),
    WARNING("Auffällige Arbeitszeiten", page = "Kalender"),
    BACKUP("Ausstehende Datensicherung", page = "Sicherung"),
    UPDATE("Neue App-Version", true, "Updates");

    val key get() = "reminder:$name"
    val notificationId get() = 9000 + ordinal
}

internal data class ReminderCandidate(val type: Nudge, val text: String, val token: String, val at: Long? = null)

internal fun dueReminders(
    today: LocalDate, hour: Int, startHour: Int, endHour: Int,
    status: String, worked: Long, target: Long, credit: Long, hasStart: Boolean,
    pauseMs: Long?, yesterdayOpen: Boolean, hasWarnings: Boolean, backupDue: Boolean,
    dayType: String = "Arbeitstag"
): List<ReminderCandidate> = buildList {
    fun due(type: Nudge, message: String, token: String = today.toString(), at: Long? = null) {
        add(ReminderCandidate(type, message, token, at))
    }
    val dayOff = dayType == "Arbeitsfrei" || dayType == "Freizeitausgleich"
    if (!dayOff && status == "OFF" && !hasStart && target > credit && hour in startHour until endHour) {
        due(Nudge.START, "Hast du schon mit der Arbeit begonnen?")
    }
    if (status != "OFF") {
        if (hour >= endHour) due(Nudge.END, "Arbeitest du noch oder hast du schon Feierabend?")
        if (status == "BREAK" && pauseMs != null) {
            due(Nudge.BREAK, "Bist du noch in der Pause?", pauseMs.toString())
        }
        if (status == "WORK" && worked >= 3600) {
            due(Nudge.TASK, "Woran hast du in der vergangenen Stunde gearbeitet?", "$today-${worked / 3600}")
        }
        if (target > credit && worked + credit >= target) due(Nudge.TARGET, "Dein Tagessoll ist erreicht.")
    }
    if (yesterdayOpen && hour >= startHour) {
        due(Nudge.INCOMPLETE, "Bitte prüfe den letzten Arbeitstag.", at = today.minusDays(1).ms())
    }
    if (hasWarnings) due(Nudge.WARNING, "Bitte prüfe die Hinweise für heute. Sie dienen nur zur Orientierung.")
    if (backupDue && hour in startHour until endHour) due(Nudge.BACKUP, "Deine Arbeitszeiten warten auf eine Sicherung.")
}
