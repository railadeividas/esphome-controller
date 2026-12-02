package com.example.esphomecontroller.api

import org.json.JSONObject

/** How the sensor chart joins its points. */
enum class ChartLine(val label: String) { STRAIGHT("Straight"), SMOOTH("Smooth"), STEP("Step") }

/** Line colour: the theme primary, a colour per sensor device class, or a neutral grey. */
enum class ChartColor(val label: String) { PRIMARY("Primary"), DEVICE_CLASS("Device class"), NEUTRAL("Neutral") }

/**
 * App-wide look of the live chart in a sensor's controls sheet (Settings › Chart). Defaults are the "Detailed chart"
 * design: straight line, gridlines, axis labels, window chips, min/avg/max and drag to read a value.
 */
data class ChartSettings(
    val line: ChartLine = ChartLine.STRAIGHT,
    val color: ChartColor = ChartColor.PRIMARY,
    /** Window shown when the sheet opens, in seconds; 0 = everything collected. One of [WINDOWS]. */
    val windowSeconds: Int = 300,
    val heightDp: Int = 200,
    val fill: Boolean = false,
    val grid: Boolean = true,
    val axis: Boolean = true,
    val windowChips: Boolean = true,
    val stats: Boolean = true,
    val scrub: Boolean = true,
    /** On/off timeline under binary sensors. */
    val binaryTimeline: Boolean = true,
    /** Most values kept while the controls are open; the oldest are dropped. One of [HISTORY_SIZES]. */
    val historyPoints: Int = 2000,
) {
    companion object {
        val HISTORY_SIZES = listOf(500, 2000, 5000, 10000)
        /** Window choices in seconds, with chip labels; 0 = All. */
        val WINDOWS = listOf(60 to "1m", 300 to "5m", 900 to "15m", 3600 to "1h", 0 to "All")
        const val MIN_HEIGHT = 90
        const val MAX_HEIGHT = 240
        const val HEIGHT_STEP = 10

        fun windowLabel(seconds: Int) = when (seconds) { 0 -> "All"; 60 -> "1 min"; 300 -> "5 min"; 900 -> "15 min"; 3600 -> "1 hour"; else -> "$seconds s" }

        fun encode(s: ChartSettings): String = JSONObject()
            .put("line", s.line.name).put("color", s.color.name).put("window", s.windowSeconds).put("height", s.heightDp)
            .put("fill", s.fill).put("grid", s.grid).put("axis", s.axis).put("chips", s.windowChips).put("stats", s.stats).put("scrub", s.scrub).put("timeline", s.binaryTimeline)
            .put("history", s.historyPoints)
            .toString()

        /** Unknown or missing values fall back to the defaults, so a damaged preference never breaks the sheet. */
        fun decode(text: String?): ChartSettings {
            val d = ChartSettings()
            val o = try { JSONObject(text ?: return d) } catch (_: Exception) { return d }
            return ChartSettings(
                line = ChartLine.entries.firstOrNull { it.name == o.optString("line") } ?: d.line,
                color = ChartColor.entries.firstOrNull { it.name == o.optString("color") } ?: d.color,
                windowSeconds = o.optInt("window", d.windowSeconds).takeIf { w -> WINDOWS.any { it.first == w } } ?: d.windowSeconds,
                heightDp = o.optInt("height", d.heightDp).coerceIn(MIN_HEIGHT, MAX_HEIGHT),
                fill = o.optBoolean("fill", d.fill), grid = o.optBoolean("grid", d.grid), axis = o.optBoolean("axis", d.axis),
                windowChips = o.optBoolean("chips", d.windowChips), stats = o.optBoolean("stats", d.stats), scrub = o.optBoolean("scrub", d.scrub),
                binaryTimeline = o.optBoolean("timeline", d.binaryTimeline),
                historyPoints = o.optInt("history", d.historyPoints).takeIf { it in HISTORY_SIZES } ?: d.historyPoints,
            )
        }
    }
}

/** One received sensor value; [time] is the phone's receive time in epoch ms. */
data class ChartPoint(val time: Long, val value: Float)

/**
 * Values received while a controls sheet is open. Memory only, like every state in the app; capped at [capacity]
 * points, dropping the oldest.
 */
class SensorHistory(private val capacity: Int = 2000) {
    private val list = ArrayDeque<ChartPoint>()
    val points: List<ChartPoint> get() = list.toList()

    /** Adds [value] at [time]; non-finite values and times earlier than the last point are ignored. */
    fun add(time: Long, value: Float) {
        if (!value.isFinite()) return
        if (list.isNotEmpty() && time < list.last().time) return
        list.addLast(ChartPoint(time, value))
        while (list.size > capacity) list.removeFirst()
    }
}

/**
 * What a chart window shows: [points] to draw, with the value already in effect at [start] carried in as the first
 * point, and [inside], the values actually received within the window.
 */
data class ChartWindow(val start: Long, val end: Long, val points: List<ChartPoint>, val inside: List<ChartPoint>)

/** Points visible in the last [windowSeconds] up to [now] (0 = all history). Null when nothing was received yet. */
fun chartWindow(points: List<ChartPoint>, windowSeconds: Int, now: Long): ChartWindow? {
    if (points.isEmpty()) return null
    val start = if (windowSeconds > 0) now - windowSeconds * 1000L else points.first().time
    val inside = points.filter { it.time in start..now }
    val before = points.lastOrNull { it.time < start }
    val shown = if (before != null) listOf(ChartPoint(start, before.value)) + inside else inside
    return ChartWindow(start, maxOf(now, start + 1), shown, inside)
}

/** Y range for [values]: their span padded by 12 % on each side; a flat series gets ±1 unit. */
fun chartRange(values: List<Float>): Pair<Float, Float> {
    var lo = values.min(); var hi = values.max()
    if (hi - lo < 1e-6f) { lo -= 1f; hi += 1f }
    val pad = (hi - lo) * 0.12f
    return (lo - pad) to (hi + pad)
}

data class ChartStats(val min: Float, val avg: Float, val max: Float)

fun chartStats(values: List<Float>): ChartStats? =
    if (values.isEmpty()) null else ChartStats(values.min(), values.average().toFloat(), values.max())

/** Line colour per sensor device class (ARGB), or null to use the theme primary. */
fun deviceClassColor(deviceClass: String): Long? = when (deviceClass.lowercase()) {
    "temperature" -> 0xFFFF8A65
    "power", "energy", "current", "voltage", "apparent_power", "reactive_power", "power_factor" -> 0xFFFFB74D
    "humidity", "moisture", "precipitation", "water" -> 0xFF4FC3F7
    "signal_strength" -> 0xFF81C784
    "illuminance" -> 0xFFFFD54F
    "pm25", "pm10", "pm1", "carbon_dioxide", "volatile_organic_compounds", "aqi" -> 0xFFBA68C8
    else -> null
}

/** Intervals (start to end, epoch ms) during which a 1/0 series in [w] is on, clipped to the window. */
fun onSegments(w: ChartWindow): List<Pair<Long, Long>> {
    val out = mutableListOf<Pair<Long, Long>>()
    w.points.forEachIndexed { i, p ->
        if (p.value < 0.5f) return@forEachIndexed
        val start = maxOf(p.time, w.start)
        val end = minOf(w.points.getOrNull(i + 1)?.time ?: w.end, w.end)
        if (end > start) out += start to end
    }
    return out
}

/** "12 s ago", "3 min ago", "1.5 h ago" for an age in ms. */
fun agoText(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "$s s ago"
        s < 3600 -> "${s / 60} min ago"
        else -> String.format(java.util.Locale.ROOT, "%.1f h ago", s / 3600.0)
    }
}

/** A duration such as "45 s", "3 min 20 s" or "1 h 5 min". */
fun durationText(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "$s s"
        s < 3600 -> if (s % 60 == 0L) "${s / 60} min" else "${s / 60} min ${s % 60} s"
        else -> if (s / 60 % 60 == 0L) "${s / 3600} h" else "${s / 3600} h ${s / 60 % 60} min"
    }
}
