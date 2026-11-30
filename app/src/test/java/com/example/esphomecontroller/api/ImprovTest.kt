package com.example.esphomecontroller.api

import org.junit.Assert.*
import org.junit.Test

class ImprovTest {
    @Test fun wifiSettingsPacketMatchesTheSpecExample() {
        // Spec example: SSID "MyWirelessAP", password "mysecurepassword".
        val packet = Improv.wifiSettings("MyWirelessAP", "mysecurepassword")
        assertEquals(0x01, packet[0].toInt())
        assertEquals(2 + 12 + 16, packet[1].toInt() and 0xFF)
        assertEquals(12, packet[2].toInt())
        assertEquals("MyWirelessAP", String(packet, 3, 12))
        assertEquals(16, packet[15].toInt())
        assertEquals("mysecurepassword", String(packet, 16, 16))
        assertEquals(Improv.checksum(packet, packet.size - 1), packet.last().toInt() and 0xFF)
        assertEquals(1 + 1 + 30 + 1, packet.size)
    }

    @Test fun openNetworkHasEmptyPassword() {
        val packet = Improv.wifiSettings("Guest", "")
        assertEquals(10, packet.size)
        assertEquals(7, packet[1].toInt())
        assertEquals(0, packet[3 + 5].toInt())
    }

    @Test fun rejectsInvalidSettings() {
        assertThrows(IllegalArgumentException::class.java) { Improv.wifiSettings("", "x") }
        assertThrows(IllegalArgumentException::class.java) { Improv.wifiSettings("a".repeat(33), "x") }
        assertThrows(IllegalArgumentException::class.java) { Improv.wifiSettings("ok", "p".repeat(65)) }
    }

    @Test fun multiByteSsidLengthIsInBytes() {
        val packet = Improv.wifiSettings("Namų", "x")
        assertEquals("Namų".toByteArray().size, packet[2].toInt())
    }

    @Test fun parsesAdvertisementState() {
        val ad = Improv.parseAdvertisement(byteArrayOf(0x01, 0x01, 0, 0, 0, 0))!!
        assertEquals(Improv.State.AUTHORIZATION_REQUIRED, ad.state)
        assertTrue(ad.canIdentify)
        assertEquals(Improv.State.PROVISIONED, Improv.parseAdvertisement(byteArrayOf(0x04, 0x00, 0, 0, 0, 0))!!.state)
        assertNull(Improv.parseAdvertisement(byteArrayOf(0x01)))
        assertNull(Improv.parseAdvertisement(null))
        assertNull(Improv.parseAdvertisement(byteArrayOf(0x09, 0, 0, 0, 0, 0))!!.state)
    }

    @Test fun mapsErrors() {
        assertEquals(Improv.Error.UNABLE_TO_CONNECT, Improv.Error.of(3))
        assertEquals(Improv.Error.UNKNOWN, Improv.Error.of(0x42))
        assertEquals(Improv.Error.NONE, Improv.Error.of(0))
    }

    @Test fun recognisesDppUris() {
        assertTrue(isDppUri("DPP:C:81/1;M:AABBCCDDEEFF;K:MDkwEwYH;;"))
        assertTrue(isDppUri(" dpp:V:2;K:abc;; "))
        assertFalse(isDppUri("WIFI:T:WPA;S:net;P:pass;;"))
        assertFalse(isDppUri("https://example.com"))
        assertFalse(isDppUri("DPP:"))
        assertFalse(isDppUri(null))
    }
}
