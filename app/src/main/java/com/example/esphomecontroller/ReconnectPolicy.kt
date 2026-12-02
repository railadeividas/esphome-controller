package com.example.esphomecontroller

/**
 * How often an unreachable device is retried before the app stops and waits for the user (pull to refresh),
 * a network change or the app returning to the foreground. The schedules come from [ConnectionSettings]
 * (Settings › Connections). By default a device that never connected in this session gets three tries, the first
 * at once and the others after 10 s and 30 s; one that was connected and then dropped gets five tries, each after a
 * wait (5, 15, 30, 60, 120 s), so an OTA reboot or a router restart heals by itself. Waits count from the moment the
 * previous try failed (the caller adds jitter). Leaving the app for less than [ConnectionSettings.awayMinutes] keeps
 * the "gave up" state of devices; a longer absence starts everything over.
 */
object ReconnectPolicy {
    private fun waits(s: ConnectionSettings, wasConnected: Boolean) = if (wasConnected) s.droppedWaitsS else s.firstWaitsS

    /** True when the app was away long enough that everything deserves a fresh round of tries. */
    fun awayTooLong(awayMs: Long, s: ConnectionSettings = ConnectionSettings()) = awayMs > s.awayMinutes * 60_000L

    fun maxTries(wasConnected: Boolean, s: ConnectionSettings = ConnectionSettings()) = waits(s, wasConnected).size

    /** True when [tries] attempts have been made and all of them have failed. */
    fun shouldGiveUp(tries: Int, wasConnected: Boolean, s: ConnectionSettings = ConnectionSettings()) = tries >= maxTries(wasConnected, s)

    /** Wait, counted from the last failure, before try number [tries] + 1. */
    fun waitBeforeNextMs(tries: Int, wasConnected: Boolean, s: ConnectionSettings = ConnectionSettings()): Long {
        val waits = waits(s, wasConnected).ifEmpty { return 0 }
        return waits[tries.coerceIn(0, waits.lastIndex)] * 1000L
    }
}
