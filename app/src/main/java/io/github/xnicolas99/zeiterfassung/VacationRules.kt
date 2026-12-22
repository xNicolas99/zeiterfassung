package io.github.xnicolas99.zeiterfassung

import java.time.LocalDate

/** Validate the active projection inside the same transaction as the proposed ledger revision. */
fun validateVacation(rows: List<Entry>) {
    val active = rows.active()
    val counted = mutableListOf<Entry>()
    val entitlements = mutableSetOf<Int>()
    val absences = mutableSetOf<LocalDate>()
    for (e in active) {
        when (e.kind) {
            "LEAVE" -> {
                require(e.str("state") in leaveStates) { "Unbekannter Urlaubsstatus." }
                require(e.date() <= e.leaveEnd()) { "Das Ende liegt vor dem Beginn." }
                if (e.str("state") in leaveStates.take(4)) counted.add(e)
            }
            "ENTITLEMENT" -> {
                require(entitlements.add(e.date().year)) { "Der Jahresanspruch wurde bereits angelegt." }
                for (field in listOf("days", "extra", "carry")) {
                    val value = e.amount(field, Double.NaN)
                    require(value.isFinite() && value >= 0.0 && value * 2 % 1 == 0.0) {
                        "Gib den Anspruch in ganzen oder halben Tagen an."
                    }
                }
            }
            "ABSENCE" -> absences.add(e.date())
        }
    }
    counted.sortBy { it.date() }
    for ((i, period) in counted.withIndex()) {
        val start = period.date()
        val end = period.leaveEnd()
        require(i == 0 || start > counted[i - 1].leaveEnd()) {
            "Ab ${germanDate.format(start)} überschneiden sich zwei Urlaubszeiträume."
        }
        val collision = absences.firstOrNull { it in start..end }
        require(collision == null) { "Am ${germanDate.format(collision)} überschneiden sich Urlaub und eine andere Tagesart." }
    }
}

internal fun requiredLeave(
    rows: List<Entry>, start: LocalDate, end: LocalDate, half: Boolean
): Map<Int, Double> {
    require(start <= end)
    val models = rows.active().filter { it.kind == "MODEL" }.sortedBy { it.date() }
    val result = mutableMapOf<Int, Double>()
    for (n in start.toEpochDay()..end.toEpochDay()) {
        val date = LocalDate.ofEpochDay(n)
        val model = models.lastOrNull { it.date() <= date }.model()
        val working = model.target(date) > 0 && holiday(date, model.state).isEmpty()
        val amount = if (!working) 0.0 else if (half) 0.5 else 1.0
        result[date.year] = result.getOrDefault(date.year, 0.0) + amount
    }
    return result
}
