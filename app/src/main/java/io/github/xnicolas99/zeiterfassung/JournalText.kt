package io.github.xnicolas99.zeiterfassung

/** Preserve the existing UTF-16 limits without cutting through a surrogate pair. */
internal fun String.limitUtf16(maxUnits: Int): String {
    val end = minOf(length, maxUnits)
    return substring(0, if (end > 0 && this[end - 1].isHighSurrogate()) end - 1 else end)
}

private fun String.isWellFormedUtf16(): Boolean {
    var i = 0
    while (i < length) {
        val c = this[i++]
        if (c.isHighSurrogate()) {
            if (i == length || !this[i++].isLowSurrogate()) return false
        } else if (c.isLowSurrogate()) return false
    }
    return true
}

// An invalid UTF-16 sequence can be replaced differently by SQLite and UTF-8
// encoding. Refuse the new row before hashing or inserting it into the journal.
internal fun Entry.requireValidText() {
    require(id.isWellFormedUtf16() && kind.isWellFormedUtf16() && zone.isWellFormedUtf16() &&
        source.isWellFormedUtf16() && reason.isWellFormedUtf16() && payload.isWellFormedUtf16()) {
        "Der Eintrag enthält ein unvollständiges Zeichen. Bitte die Eingabe prüfen."
    }
}
