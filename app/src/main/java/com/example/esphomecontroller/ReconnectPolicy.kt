package com.example.esphomecontroller

/**
 * How often an unreachable device is retried before the app stops and waits for the user (pull to refresh),
 * a network change or the app returning to the foreground. A device that never connected in this session gets
 * three tries, the first at once and the others after 10 s and 30 s; one that was connected and then dropped gets
 * five tries, each after a wait (5, 15, 30, 60, 120 s), so an OTA reboot or a router restart heals by itself.
 * Waits count from the moment the previous try failed (the caller adds jitter). Leaving the app for less than
 * [AWAY_MEMORY_MS] keeps the "gave up" state of devices; a longer absence starts everything over.
 */
object ReconnectPolicy {
    private val neverConnectedWaitsMs = longArrayOf(0, 10_000, 30_000)
    private val droppedWaitsMs = longArrayOf(5_000, 15_000, 30_000, 60_000, 120_000)

    val NEVER_CONNECTED_TRIES = neverConnectedWaitsMs.size
    val DROPPED_TRIES = droppedWaitsMs.size

    /** How long after the app was left a "gave up" verdict is still trusted when the app comes back. */
    const val AWAY_MEMORY_MS = 5 * 60_000L

    /** True when the app was away long enough that everything deserves a fresh round of tries. */
    fun awayTooLong(awayMs: Long) = awayMs > AWAY_MEMORY_MS

    fun maxTries(wasConnected: Boolean) = if (wasConnected) DROPPED_TRIES else NEVER_CONNECTED_TRIES

    /** True when [tries] attempts have been made and all of them have failed. */
    fun shouldGiveUp(tries: Int, wasConnected: Boolean) = tries >= maxTries(wasConnected)

    /** Wait, counted from the last failure, before try number [tries] + 1. */
    fun waitBeforeNextMs(tries: Int, wasConnected: Boolean): Long {
        val waits = if (wasConnected) droppedWaitsMs else neverConnectedWaitsMs
        return waits[tries.coerceIn(0, waits.lastIndex)]
    }
}
