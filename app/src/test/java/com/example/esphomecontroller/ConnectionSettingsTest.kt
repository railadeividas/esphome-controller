package com.example.esphomecontroller

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionSettingsTest {
    @Test fun defaultsMatchTheFormerHardcodedValues() {
        val d = ConnectionSettings()
        assertEquals(10_000, d.connectTimeoutMs)
        assertEquals(60_000, d.readTimeoutMs)
        assertEquals(20_000L, d.keepaliveMs)
        assertEquals(15, d.backgroundScanS)
        assertEquals(30, d.manualScanS)
    }

    @Test fun roundTripsThroughJson() {
        val s = ConnectionSettings(listOf(0, 5), listOf(), jitterS = 0, awayMinutes = 30, connectTimeoutS = 5, keepaliveS = 45, scanOnStart = false, backgroundScanS = 20, manualScanS = 60)
        assertEquals(s, ConnectionSettings.decode(ConnectionSettings.encode(s)))
    }

    @Test fun missingOrBrokenJsonGivesDefaults() {
        assertEquals(ConnectionSettings(), ConnectionSettings.decode(null))
        assertEquals(ConnectionSettings(), ConnectionSettings.decode("not json"))
        assertEquals(ConnectionSettings(), ConnectionSettings.decode("{}"))
    }

    @Test fun outOfRangeValuesAreClamped() {
        val s = ConnectionSettings.decode("""{"first":[],"dropped":[-5,9999,1,1,1,1,1,1,1,1,1,1],"jitter":99,"away":-1,"connect":1,"keepalive":500,"backgroundScan":0,"manualScan":1000}""")
        assertEquals(listOf(0), s.firstWaitsS) // a first connection always gets one try
        assertEquals(ConnectionSettings.MAX_TRIES, s.droppedWaitsS.size)
        assertEquals(listOf(0, ConnectionSettings.MAX_WAIT_S), s.droppedWaitsS.take(2))
        assertEquals(ConnectionSettings.MAX_JITTER_S, s.jitterS)
        assertEquals(0, s.awayMinutes)
        assertEquals(ConnectionSettings.MIN_CONNECT_S, s.connectTimeoutS)
        assertEquals(ConnectionSettings.MAX_KEEPALIVE_S, s.keepaliveS)
        assertEquals(ConnectionSettings.MIN_SCAN_S, s.backgroundScanS)
        assertEquals(ConnectionSettings.MAX_SCAN_S, s.manualScanS)
    }

    @Test fun labels() {
        assertEquals("now", ConnectionSettings.waitLabel(0))
        assertEquals("45 s", ConnectionSettings.waitLabel(45))
        assertEquals("2 min", ConnectionSettings.waitLabel(120))
        assertEquals("1 min 30 s", ConnectionSettings.waitLabel(90))
        assertEquals("3 tries: now, then 10 s, 30 s", ConnectionSettings.scheduleLabel(listOf(0, 10, 30)))
        assertEquals("No automatic retries", ConnectionSettings.scheduleLabel(emptyList()))
    }

    @Test fun policyFollowsCustomSchedules() {
        val s = ConnectionSettings(firstWaitsS = listOf(0, 2), droppedWaitsS = emptyList(), awayMinutes = 1)
        assertFalse(ReconnectPolicy.shouldGiveUp(1, wasConnected = false, s))
        assertTrue(ReconnectPolicy.shouldGiveUp(2, wasConnected = false, s))
        assertEquals(2_000L, ReconnectPolicy.waitBeforeNextMs(1, wasConnected = false, s))
        // No retries after a drop: give up at once, and a wait is never looked up but must not crash.
        assertTrue(ReconnectPolicy.shouldGiveUp(0, wasConnected = true, s))
        assertEquals(0L, ReconnectPolicy.waitBeforeNextMs(0, wasConnected = true, s))
        assertTrue(ReconnectPolicy.awayTooLong(60_001L, s))
    }
}
