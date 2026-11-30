package com.example.esphomecontroller

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconnectPolicyTest {
    @Test fun neverConnectedDeviceGivesUpAfterThreeTries() {
        assertFalse(ReconnectPolicy.shouldGiveUp(2, wasConnected = false))
        assertTrue(ReconnectPolicy.shouldGiveUp(3, wasConnected = false))
    }

    @Test fun droppedDeviceGetsFiveTries() {
        assertFalse(ReconnectPolicy.shouldGiveUp(4, wasConnected = true))
        assertTrue(ReconnectPolicy.shouldGiveUp(5, wasConnected = true))
    }

    @Test fun neverConnectedWaitsAreNoneThen10Then30Seconds() {
        assertEquals(listOf(0L, 10_000L, 30_000L), (0..2).map { ReconnectPolicy.waitBeforeNextMs(it, wasConnected = false) })
    }

    @Test fun droppedWaitsAre5_15_30_60_120Seconds() {
        assertEquals(listOf(5_000L, 15_000L, 30_000L, 60_000L, 120_000L), (0..4).map { ReconnectPolicy.waitBeforeNextMs(it, wasConnected = true) })
    }

    @Test fun awayForMoreThanFiveMinutesStartsOver() {
        assertFalse(ReconnectPolicy.awayTooLong(5 * 60_000L))
        assertTrue(ReconnectPolicy.awayTooLong(5 * 60_000L + 1))
    }

    @Test fun waitIsClampedOutsideTheTable() {
        assertEquals(0L, ReconnectPolicy.waitBeforeNextMs(-1, wasConnected = false))
        assertEquals(120_000L, ReconnectPolicy.waitBeforeNextMs(9, wasConnected = true))
    }
}
