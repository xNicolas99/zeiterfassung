package io.github.xnicolas99.zeiterfassung

import org.json.JSONArray
import org.json.JSONObject
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import java.time.Instant
import javax.xml.parsers.SAXParserFactory
import kotlin.math.*

internal data class PointFix(val lat: Double, val lon: Double, val time: Long, val accuracy: Double? = null) {
    fun valid() = lat in -90.0..90.0 && lon in -180.0..180.0 && time > 0L
}

internal data class Workplace(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val radius: Int,
    val company: String = "",
    val enabled: Boolean = true,
    val type: String = ""
) {
    fun distance(fix: PointFix): Double {
        val rad = PI / 180
        val h = sin((lat - fix.lat) * rad / 2).pow(2) +
            cos(lat * rad) * cos(fix.lat * rad) * sin((lon - fix.lon) * rad / 2).pow(2)
        return 12_742_000 * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }
}

internal fun workplaces(rows: List<Entry>) = rows.active().filter { it.kind == "PLACE" }.map { row ->
    val data = JSONObject(row.payload)
    Workplace(row.id, data.getString("name"), data.getDouble("lat"), data.getDouble("lon"),
        data.getInt("radius"), data.optString("company"), data.optBoolean("enabled", true), data.optString("type"))
}

/** Imported time ranges remain observations. Even an exact match never writes a clock event. */
internal data class Visit(val place: Workplace, val fix: PointFix, val end: Long) {
    val key get() = "visit-${place.id}-${fix.time}-$end"
}

internal data class ImportPreview(val visits: List<Visit>, val invalid: Int, val samples: Int)

private fun timestamp(value: String): Long = value.toLongOrNull() ?:
    runCatching { Instant.parse(value).toEpochMilli() }.getOrDefault(0L)

private fun position(point: String): Pair<Double, Double>? {
    val pair = point.removePrefix("geo:").replace("°", "").split(',')
    if (pair.size != 2) return null
    return (pair[0].trim().toDoubleOrNull() ?: return null) to (pair[1].trim().toDoubleOrNull() ?: return null)
}

private fun JSONArray?.objects(fn: (JSONObject) -> Unit) {
    if (this != null) for (i in 0 until length()) optJSONObject(i)?.let(fn)
}

private fun JSONObject.time(vararg keys: String) = keys.firstNotNullOfOrNull {
    timestamp(optString(it)).takeIf { n -> n > 0L }
} ?: 0L

private fun JSONObject.accuracy(): Double? = listOf("accuracy", "accuracyMeters", "horizontalAccuracy")
    .mapNotNull { optDouble(it).takeIf { a -> a.isFinite() && a >= 0 } }.maxOrNull()

/** Bounded preview, safe to discard. Do not retain coordinates outside configured workplaces. */
internal class LocationImport(private val places: List<Workplace>, private val now: Long) {
    private val fixes = mutableListOf<PointFix>()
    private val visits = mutableListOf<Visit>()
    private var invalid = 0
    private var samples = 0
    private var processed = 0

    private fun closest(fix: PointFix): Workplace? = places.asSequence()
        .map { it to it.distance(fix) }
        .filter { (p, d) -> d <= p.radius && (fix.accuracy ?: 0.0) <= p.radius }
        .minByOrNull { it.second }?.first

    private fun observe(
        coords: Pair<Double, Double>?,
        time: Long,
        end: Long? = null,
        accuracy: Double? = null
    ) {
        require(++processed <= 100_000) { "Zu viele Punkte. Bitte Datei nach Monaten aufteilen." }
        val fix = coords?.let { PointFix(it.first, it.second, time, accuracy?.takeIf { a -> a >= 0 && a.isFinite() }) }
        if (fix == null || !fix.valid() || time > now || (end != null && (end <= time || end > now))) {
            invalid++
        } else if (end != null) {
            closest(fix)?.let { visits.add(Visit(it, fix, end)) }
        } else {
            samples++
            fixes.add(fix)
        }
    }

    private fun fromE7(obj: JSONObject): Pair<Double, Double> =
        obj.optDouble("latitudeE7") / 1e7 to obj.optDouble("longitudeE7") / 1e7

    private fun takeout(root: JSONObject) {
        root.optJSONArray("locations").objects {
            observe(fromE7(it), it.time("timestamp", "timestampMs"), accuracy = it.accuracy())
        }
        root.optJSONArray("timelineObjects").objects {
            val visit = it.optJSONObject("placeVisit") ?: return@objects
            val period = visit.optJSONObject("duration")
            val location = visit.optJSONObject("location")
            observe(location?.let(::fromE7),
                period?.time("startTimestamp", "startTimestampMs") ?: 0L,
                period?.time("endTimestamp", "endTimestampMs") ?: 0L,
                location?.accuracy() ?: visit.accuracy())
        }
        root.optJSONArray("rawSignals").objects {
            val fix = it.optJSONObject("position") ?: return@objects
            observe(position(fix.optString("LatLng", fix.optString("latLng"))),
                fix.time("timestamp"), accuracy = fix.accuracy())
        }
    }

    private fun segment(segment: JSONObject) {
        val start = segment.time("startTime")
        segment.optJSONObject("visit")?.let {
            val candidate = it.optJSONObject("topCandidate") ?: it
            val details = candidate.optJSONObject("placeLocation")
            val location = details?.optString("latLng")
                ?: candidate.optString("placeLocation")
            observe(position(location), start, segment.time("endTime"),
                details?.accuracy() ?: candidate.accuracy() ?: it.accuracy())
        }
        segment.optJSONArray("timelinePath").objects {
            val minutes = it.optDouble("durationMinutesOffsetFromStartTime")
            val time = if (minutes in 0.0..10080.0 && start > 0) start + (minutes * 60_000).toLong() else it.time("time")
            observe(position(it.optString("point")), time, accuracy = it.accuracy())
        }
    }

    private fun geoJson(feature: JSONObject) {
        val geometry = feature.optJSONObject("geometry") ?: feature
        val props = feature.optJSONObject("properties") ?: feature
        val coords = geometry.optJSONArray("coordinates") ?: return
        fun pair(c: JSONArray) = c.optDouble(1) to c.optDouble(0)
        when (geometry.optString("type")) {
            "Point" -> observe(pair(coords), props.time("time", "timestamp", "startTime", "timestampMs"),
                if (props.has("endTime")) props.time("endTime") else null, props.accuracy())
            "LineString", "MultiPoint" -> {
                val times = props.optJSONArray("coordTimes") ?: props.optJSONArray("times")
                for (i in 0 until coords.length()) {
                    val accuracy = props.optJSONArray("accuracy")?.optDouble(i) ?: props.accuracy()
                    observe(coords.optJSONArray(i)?.let(::pair), timestamp(times?.optString(i).orEmpty()), accuracy = accuracy)
                }
            }
            else -> invalid++
        }
    }

    private fun json(raw: String) {
        // Reject extreme nesting before Android's recursive JSON parser runs.
        var objects = 0
        var depth = 0
        var inString = false
        var escape = false
        raw.forEach {
            when {
                escape -> escape = false
                it == '\\' && inString -> escape = true
                it == '"' -> inString = !inString
                !inString && (it == '{' || it == '[') -> {
                    require(++depth < 64) { "JSON zu tief verschachtelt." }
                    require(++objects <= 150_000) { "Zu viele JSON-Objekte. Bitte Datei aufteilen." }
                }
                !inString && (it == '}' || it == ']') -> depth--
            }
        }
        if (raw.startsWith("[")) {
            JSONArray(raw).objects(::segment)
            return
        }
        val root = JSONObject(raw)
        takeout(root)
        root.optJSONArray("semanticSegments").objects(::segment)
        root.optJSONArray("features").objects(::geoJson)
        geoJson(root)
    }

    private fun gpx(raw: String) {
        require(!raw.contains("<!DOCTYPE", ignoreCase = true) && !raw.contains("<!ENTITY", ignoreCase = true)) {
            "GPX mit DTD oder externen Entitäten wird abgelehnt."
        }
        val points = setOf("trkpt", "wpt", "rtept")
        val handler = object : DefaultHandler() {
            var coords: Pair<Double, Double>? = null
            var time = StringBuilder()
            var reading = false
            override fun resolveEntity(publicId: String?, systemId: String?): InputSource =
                throw SAXException("Keine externen Quellen.")
            override fun startElement(uri: String?, local: String, qName: String?, attrs: Attributes) {
                if (local == "trkseg" || local == "trk" || local == "rte") finishSamples()
                if (local in points) {
                    coords = (attrs.getValue("lat").orEmpty().toDoubleOrNull() ?: Double.NaN) to
                        (attrs.getValue("lon").orEmpty().toDoubleOrNull() ?: Double.NaN)
                    time.clear()
                }
                reading = local == "time" && coords != null
            }
            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (reading) time.append(ch, start, length)
            }
            override fun endElement(uri: String?, local: String, qName: String?) {
                reading = false
                if (local == "trkseg" || local == "trk" || local == "rte") finishSamples()
                if (local in points) {
                    observe(coords, timestamp(time.toString().trim()))
                    coords = null
                }
            }
        }
        SAXParserFactory.newInstance().apply { isNamespaceAware = true }
            .newSAXParser().parse(InputSource(StringReader(raw)), handler)
    }

    fun read(text: String): ImportPreview {
        require(places.isNotEmpty()) { "Bitte zuerst einen Arbeitsort anlegen." }
        val raw = text.trimStart().removePrefix("\uFEFF").trimStart()
        when (raw.firstOrNull()) {
            '<' -> gpx(raw)
            '[', '{' -> json(raw)
            else -> error("Erwartet wird eine unkomprimierte GPX-, GeoJSON- oder Timeline-Datei.")
        }
        finishSamples()
        val unique = visits.distinctBy { it.key }.sortedBy { it.fix.time }
        return ImportPreview(unique, invalid, samples)
    }

    private fun finishSamples() {
        if (fixes.isEmpty()) return
        var pending: Visit? = null
        fun finish() {
            pending?.takeIf { it.end - it.fix.time >= 120_000L }?.let(visits::add)
        }
        // Never bridge long gaps or infer a departure beyond the final in-radius sample.
        for (fix in fixes.sortedBy { it.time }) {
            val place = closest(fix)
            val last = pending
            if (place != null && last != null && last.place == place && fix.time - last.end <= 30 * 60_000L) {
                pending = last.copy(end = fix.time)
            } else {
                finish()
                pending = place?.let { Visit(it, fix, fix.time) }
            }
        }
        finish()
        fixes.clear()
    }
}

// A later dwell can be the first signal after a missing departure.
internal fun acceptFence(lastTransition: String?, lastTime: Long, event: String, time: Long, interrupted: Boolean = false) =
    event in setOf("ENTER", "EXIT") && time > lastTime &&
        (lastTransition != event || (event == "ENTER" && (interrupted || time - lastTime >= 30 * 60_000L)))

internal fun uncertainFence(place: Workplace, fix: PointFix?, received: Long, lastTime: Long): Boolean =
    fix == null || !fix.valid() || fix.accuracy == null || fix.accuracy > place.radius ||
        received - fix.time !in 0L..300_000L || (lastTime > 0 && fix.time - lastTime < 120_000L)
