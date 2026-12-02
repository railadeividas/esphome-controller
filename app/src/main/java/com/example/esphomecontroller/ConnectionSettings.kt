package com.example.esphomecontroller

import org.json.JSONArray
import org.json.JSONObject

/**
 * How the app connects to and retries devices (Settings › Connections). Saved as JSON in the `connection`
 * preference; out-of-range values are clamped on load, so a hand-edited or older value never breaks connections.
 * Retry settings apply at once; timeouts and keepalive apply to the next connection of each device.
 *
 * - [firstWaitsS]: one entry per try for a device that has not connected since the app opened (or since a pull to
 *   refresh), each the wait in seconds after the previous failure; the first entry is the wait before the first try.
 * - [droppedWaitsS]: the same for a device that was connected and then dropped; may be empty (no automatic retries).
 */
data class ConnectionSettings(
    val firstWaitsS: List<Int> = listOf(0, 10, 30),
    val droppedWaitsS: List<Int> = listOf(5, 15, 30, 60, 120),
    /** Up to this many seconds of random delay added to every retry, so devices are not all retried together. */
    val jitterS: Int = 2,
    /** Away from the app for longer than this and every device gets a fresh round of tries on return. */
    val awayMinutes: Int = 5,
    /** TCP connect timeout for the Native API and the web server. */
    val connectTimeoutS: Int = 10,
    /** Native API: ping an idle device this often; it counts as gone after three intervals without data. */
    val keepaliveS: Int = 20,
    /** Scan the network briefly when the app opens, to refresh the addresses of devices that follow discovery. */
    val scanOnStart: Boolean = true,
    /** Length of the silent background scans (app start, a device that follows discovery is unreachable). */
    val backgroundScanS: Int = 15,
    /** Length of a scan started from Discover. */
    val manualScanS: Int = 30,
) {
    val connectTimeoutMs get() = connectTimeoutS * 1000
    val keepaliveMs get() = keepaliveS * 1000L
    /** No data for three keepalive intervals means the link is dead (the default: 20 s pings, 60 s timeout). */
    val readTimeoutMs get() = keepaliveS * 3000

    /** Every value clamped to its allowed range. */
    fun clamped() = ConnectionSettings(
        firstWaitsS = firstWaitsS.take(MAX_TRIES).map { it.coerceIn(0, MAX_WAIT_S) }.ifEmpty { listOf(0) },
        droppedWaitsS = droppedWaitsS.take(MAX_TRIES).map { it.coerceIn(0, MAX_WAIT_S) },
        jitterS = jitterS.coerceIn(0, MAX_JITTER_S),
        awayMinutes = awayMinutes.coerceIn(0, MAX_AWAY_MIN),
        connectTimeoutS = connectTimeoutS.coerceIn(MIN_CONNECT_S, MAX_CONNECT_S),
        keepaliveS = keepaliveS.coerceIn(MIN_KEEPALIVE_S, MAX_KEEPALIVE_S),
        scanOnStart = scanOnStart,
        backgroundScanS = backgroundScanS.coerceIn(MIN_SCAN_S, MAX_SCAN_S),
        manualScanS = manualScanS.coerceIn(MIN_SCAN_S, MAX_SCAN_S),
    )

    companion object {
        /** A first connection needs at least one try; a dropped device may have none. */
        const val MAX_TRIES = 10
        const val MAX_WAIT_S = 600
        const val MAX_JITTER_S = 10
        const val MAX_AWAY_MIN = 60
        const val MIN_CONNECT_S = 3
        const val MAX_CONNECT_S = 30
        const val MIN_KEEPALIVE_S = 10
        const val MAX_KEEPALIVE_S = 60
        const val MIN_SCAN_S = 5
        const val MAX_SCAN_S = 120
        /** Waits offered in the retry editor. */
        val WAIT_CHOICES_S = listOf(0, 2, 5, 10, 15, 20, 30, 45, 60, 90, 120, 180, 300, 600)

        /** "now", "5 s", "2 min", "1 min 30 s". */
        fun waitLabel(s: Int): String = when {
            s <= 0 -> "now"
            s < 60 -> "$s s"
            s % 60 == 0 -> "${s / 60} min"
            else -> "${s / 60} min ${s % 60} s"
        }

        /** "3 tries: now, then 10 s and 30 s" style summary of a retry schedule. */
        fun scheduleLabel(waits: List<Int>): String = when (waits.size) {
            0 -> "No automatic retries"
            1 -> "1 try, ${waitLabel(waits[0])}"
            else -> "${waits.size} tries: ${waitLabel(waits[0])}, then ${waits.drop(1).joinToString(", ") { waitLabel(it) }}"
        }

        fun encode(s: ConnectionSettings): String = JSONObject()
            .put("first", JSONArray(s.firstWaitsS)).put("dropped", JSONArray(s.droppedWaitsS))
            .put("jitter", s.jitterS).put("away", s.awayMinutes)
            .put("connect", s.connectTimeoutS).put("keepalive", s.keepaliveS)
            .put("scanOnStart", s.scanOnStart).put("backgroundScan", s.backgroundScanS).put("manualScan", s.manualScanS)
            .toString()

        fun decode(text: String?): ConnectionSettings {
            val d = ConnectionSettings()
            val o = try { JSONObject(text ?: return d) } catch (_: Exception) { return d }
            fun ints(key: String) = o.optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull { i -> (a.opt(i) as? Number)?.toInt() } }
            return ConnectionSettings(
                firstWaitsS = ints("first") ?: d.firstWaitsS,
                droppedWaitsS = ints("dropped") ?: d.droppedWaitsS,
                jitterS = o.optInt("jitter", d.jitterS),
                awayMinutes = o.optInt("away", d.awayMinutes),
                connectTimeoutS = o.optInt("connect", d.connectTimeoutS),
                keepaliveS = o.optInt("keepalive", d.keepaliveS),
                scanOnStart = o.optBoolean("scanOnStart", d.scanOnStart),
                backgroundScanS = o.optInt("backgroundScan", d.backgroundScanS),
                manualScanS = o.optInt("manualScan", d.manualScanS),
            ).clamped()
        }
    }
}
