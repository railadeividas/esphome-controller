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

    @Test fun delaysAre5_10_20_30_60Seconds() {
        assertEquals(listOf(5_000L, 10_000L, 20_000L, 30_000L, 60_000L), (1..5).map { ReconnectPolicy.delayAfterMs(it) })
    }

    @Test fun delayIsClampedOutsideTheTable() {
        assertEquals(5_000L, ReconnectPolicy.delayAfterMs(0))
        assertEquals(60_000L, ReconnectPolicy.delayAfterMs(9))
    }
}
