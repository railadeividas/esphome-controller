package com.example.esphomecontroller

/**
 * How often an unreachable device is retried before the app stops and waits for the user (pull to refresh)
 * or a network change. A device that never connected in this session gets three tries; one that was connected
 * and then dropped gets five, with longer waits, so a short outage (router restart) heals by itself.
 */
object ReconnectPolicy {
    /** Wait before the next try, indexed by how many tries have already failed (jitter is added by the caller). */
    private val delaysMs = longArrayOf(5_000, 10_000, 20_000, 30_000, 60_000)

    const val NEVER_CONNECTED_TRIES = 3
    const val DROPPED_TRIES = 5

    fun maxTries(wasConnected: Boolean) = if (wasConnected) DROPPED_TRIES else NEVER_CONNECTED_TRIES

    /** True when [tries] attempts have been made and all of them have failed. */
    fun shouldGiveUp(tries: Int, wasConnected: Boolean) = tries >= maxTries(wasConnected)

    /** Wait after attempt number [tries] (1-based) fails, before the next one. */
    fun delayAfterMs(tries: Int): Long = delaysMs[(tries - 1).coerceIn(0, delaysMs.lastIndex)]
}
