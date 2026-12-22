package io.github.xnicolas99.zeiterfassung

internal const val FENCE_TTL = 12 * 60 * 60_000L
private const val MAX_VISIT = 24 * 60 * 60_000L

internal data class FencePlan(
    val renewed: List<Workplace>, val initial: List<Workplace>, val markers: Set<String>
) {
    val ids = (renewed + initial).mapTo(mutableSetOf()) { it.id }
}

/** Initial dwell applies to a whole Play services request, so split mixed updates by place. */
internal fun planFences(
    rows: List<Entry>, previousIds: Set<String>, previousMarkers: Set<String>?, boot: Int, interruptedAt: Long,
    now: Long
): FencePlan {
    val active = rows.active()
    val places = workplaces(rows).filter { it.enabled }.take(100)
    val revisions = active.filter { it.kind == "PLACE" }.associate { it.id to it.seq }
    // Registration proves the region was configured, not that anyone is still inside.
    // Include departures so that the last signal closes any earlier arrival at this place.
    val lastSignals = active.asSequence()
        .filter { it.kind == "GEO" && it.source == "Geofence" }
        .associateBy { it.str("placeId") }
    val markers = mutableSetOf<String>()
    val (renewed, initial) = places.partition { place ->
        val revision = revisions.getValue(place.id)
        // Journal sequence numbers are unique, including for edits under the same place ID.
        val marker = "$boot:$interruptedAt:$revision"
        markers.add(marker)
        val last = lastSignals[place.id]
        // Versions before registration markers saved just the IDs. The same open-visit
        // checks apply both on upgrade and on every subsequent registration.
        place.id in previousIds && (previousMarkers == null || marker in previousMarkers) &&
            last != null && last.str("event") == "ENTER" && last.seq > revision &&
            boot >= 0 && last.boot == boot && last.at >= interruptedAt && now - last.at in 0L..MAX_VISIT
    }
    return FencePlan(renewed, initial, markers)
}

internal fun fenceGap(last: Entry?, transition: String, at: Long, interrupted: Boolean): Boolean {
    val arrival = last?.takeIf { it.str("event") == "ENTER" }
    return if (transition == "EXIT") arrival == null || interrupted || at - arrival.at > MAX_VISIT
    else arrival != null
}

/** Reboots, disabled detection and long gaps leave two separate observations. */
internal fun linkedVisit(entry: Entry?, exit: Entry): Boolean =
    entry != null && entry.str("event") == "ENTER" && exit.str("event") == "EXIT" &&
        entry.str("placeId") == exit.str("placeId") && !exit.flag("gapBefore") &&
        exit.boot == entry.boot && exit.at - entry.at in 1L..MAX_VISIT

internal fun matchesShift(start: Entry?, place: Workplace, places: List<Workplace>): Boolean {
    if (start == null) return false
    val id = start.str("placeId")
    if (id.isNotBlank()) return id == place.id
    // Older and manually started shifts only contain display names. Require an unambiguous match.
    val name = start.str("place")
    val company = start.str("company")
    return name.isNotBlank() && places.singleOrNull {
        it.name == name && (company.isBlank() || it.company == company)
    }?.id == place.id
}

internal data class FenceDecision(val proposal: Entry? = null, val reason: String? = null)

/** Apply the same rules in the receiver, UI, reminder worker and immediately before a booking. */
internal fun fenceDecision(
    rows: List<Entry>, now: Long, skip: String = "", interruptedAt: Long = 0L
): FenceDecision {
    val active = rows.active()
    val signals = active.asReversed().filter { it.kind == "GEO" && it.source == "Geofence" }
    if (signals.isEmpty()) return FenceDecision()
    val places = workplaces(rows)
    val clocks = rows.clocks()
    val shift = if (clocks.lastOrNull()?.kind == "END") null else clocks.lastOrNull { it.kind == "START" }
    // A drive past B must not invalidate an outstanding departure reminder for A.
    val geo = if (shift == null) signals.first() else signals.firstOrNull { signal ->
        places.any { it.id == signal.str("placeId") && matchesShift(shift, it, places) }
    } ?: signals.first()
    if (geo.id == skip || now - geo.at !in 0L until FENCE_TTL) return FenceDecision()
    val id = geo.str("placeId")
    val place = places.firstOrNull { it.id == id && it.enabled }
    if (place == null || active.any { it.kind == "PLACE" && it.id == id && it.seq > geo.seq }) {
        return FenceDecision(reason = "Standorthinweis verworfen. Der Arbeitsort wurde geändert, deaktiviert oder entfernt.")
    }
    if (geo.at < interruptedAt) return FenceDecision(reason = "Standorthinweis verworfen. Die Erkennung war unterbrochen.")
    if (clocks.any { it.at >= geo.at && (it.kind == "START" || it.kind == "END") }) {
        return FenceDecision(reason = "Standorthinweis erledigt. Für diesen Zeitraum liegt bereits eine Zeitbuchung vor.")
    }
    if (geo.str("event") == "ENTER") return FenceDecision(geo.takeIf { shift == null })
    if (shift == null) return FenceDecision()
    val arrival = signals.firstOrNull { it.seq < geo.seq && it.str("placeId") == id }
    if (!matchesShift(shift, place, places) || !linkedVisit(arrival, geo)) {
        return FenceDecision(reason = "Abfahrt ohne passenden Aufenthalt am aktuellen Arbeitsort. Bitte die Zeitachse prüfen.")
    }
    return FenceDecision(geo)
}

internal fun allowFenceActions(geo: Entry, locked: Boolean) = !locked && !geo.flag("uncertain")
