package com.example.esphomecontroller

import com.example.esphomecontroller.api.ProbeFailure
import com.example.esphomecontroller.api.ProbeInfo
import com.example.esphomecontroller.api.ProbeResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AddDeviceTest {
    private val info = ProbeInfo("plug", "Kitchen plug", "esp32dev", "2026.11.0", 3, 0)
    private fun failure(kind: ProbeFailure) = ProbeResult.Failure(kind, "message")

    @Test fun readsTypedAddresses() {
        assertEquals(Endpoint("kitchen.local", 6053), parseAddressInput(" kitchen.local "))
        assertEquals(Endpoint("10.0.0.5", 8080), parseAddressInput("10.0.0.5:8080"))
        assertEquals(Endpoint("fe80::1", 6053), parseAddressInput("fe80::1"))
        assertEquals(Endpoint("fe80::1", 80), parseAddressInput("[fe80::1]:80"))
        assertEquals(Endpoint("fe80::1", 6053), parseAddressInput("[fe80::1]"))
        assertEquals(Endpoint("plug.local", 80), parseAddressInput("plug.local", defaultPort = 80))
        listOf("", "  ", "a b", "host:", "host:99999", "host:abc", "[fe80::1", "[fe80::1]x", "http://plug.local").forEach {
            assertNull(it, parseAddressInput(it))
        }
    }

    @Test fun candidateFromDiscoveredDevice() {
        val d = DiscoveredDevice("kitchen-plug", "kitchen-plug.local:6053", "Kitchen plug", "2026.11.0", "ESP32", "esp32dev", encryption = EncryptionAdvert.REQUIRED)
        val c = AddCandidate.from(d)
        assertEquals("kitchen-plug", c.id); assertEquals("Kitchen plug", c.name); assertEquals("kitchen-plug.local", c.host); assertEquals(6053, c.port)
        assertTrue(c.followDiscovery); assertEquals("encrypted", c.initialMode)
        assertEquals("ESP32 · Encrypted", discoveredRowSummary(d))
        assertEquals("ESP32", discoveredRowSummary(d.copy(encryption = EncryptionAdvert.UNKNOWN)))
        assertEquals("plain", AddCandidate.from(d.copy(encryption = EncryptionAdvert.AVAILABLE)).initialMode)
        assertNull(AddCandidate.from(d.copy(encryption = EncryptionAdvert.UNKNOWN)).initialMode)
        // A manual device never follows discovery; a successful lookup means the plain connection is already known.
        val manual = AddCandidate("manual:1", "x", "x.local", 6053, EncryptionAdvert.NONE, lookup = ProbeResult.Success(info, false))
        assertEquals(false, manual.followDiscovery); assertEquals("plain", manual.initialMode)
    }

    @Test fun connectPageRowAndDeviceInformation() {
        val d = DiscoveredDevice("kitchen-plug", "kitchen-plug.local:6053", "Kitchen plug", "2026.11.0", "ESP32", "esp32dev", project = "acme.plug", encryption = EncryptionAdvert.REQUIRED, mac = "aabbccddeeff")
        val c = AddCandidate.from(d)
        // The same row as under "Found on this network".
        assertEquals(discoveredRowSummary(d), candidateRowSummary(c))
        val facts = candidateFacts(c).toMap()
        assertEquals("kitchen-plug", facts["ESPHome name"]); assertEquals("Kitchen plug", facts["Friendly name"])
        assertEquals("kitchen-plug.local:6053", facts["Address"]); assertEquals("Encrypted", facts["Security"])
        assertEquals("esp32dev", facts["Board"]); assertEquals("2026.11.0", facts["ESPHome"]); assertEquals("acme.plug", facts["Project"])
        // Never the MAC address; nothing empty.
        assertTrue(candidateFacts(c).none { it.second.contains("aabbcc") || it.second.isBlank() })
        // A typed address shows what its lookup learned, not a made-up name.
        val manual = AddCandidate("manual:1", "plug", "192.0.2.5", 6053, EncryptionAdvert.UNKNOWN, lookup = ProbeResult.Success(info, false))
        assertEquals("esp32dev · Not encrypted", candidateRowSummary(manual))
        assertEquals("plug", candidateFacts(manual).toMap()["ESPHome name"]); assertEquals("Not encrypted", candidateFacts(manual).toMap()["Security"])
        assertEquals("192.0.2.5:6053", candidateRowSummary(AddCandidate("manual:2", "x", "192.0.2.5", 6053, EncryptionAdvert.UNKNOWN)))
    }

    @Test fun neverAddsUnencryptedWithoutAsking() {
        val plain = ProbeResult.Success(info, encrypted = false)
        // Connecting to find out: a device that accepted a plain connection goes back to the confirmation.
        val asked = afterProbe(null, plain) as ProbeStep.Ask
        assertEquals("plain", asked.mode); assertEquals(plain, asked.lookup)
        // After the user chose plain (and ticked), success continues.
        assertEquals(ProbeStep.Connected(plain), afterProbe("plain", plain))
        val secure = ProbeResult.Success(info, encrypted = true)
        assertEquals(ProbeStep.Connected(secure), afterProbe("encrypted", secure))
        // A key given to a device without encryption is not silently dropped: the user has to confirm plain.
        val noKey = afterProbe("encrypted", failure(ProbeFailure.ENCRYPTION_NOT_ENABLED)) as ProbeStep.Ask
        assertEquals("plain", noKey.mode); assertNull(noKey.lookup)
    }

    @Test fun asksForTheKeyWhenNeeded() {
        val needs = afterProbe(null, failure(ProbeFailure.ENCRYPTION_REQUIRED)) as ProbeStep.Ask
        assertEquals("encrypted", needs.mode); assertNull(needs.keyError)
        val rejected = afterProbe("encrypted", failure(ProbeFailure.KEY_REJECTED)) as ProbeStep.Ask
        assertEquals("encrypted", rejected.mode); assertTrue(rejected.keyError!!.contains("rejected"))
    }

    @Test fun unreachableAndOtherFailures() {
        assertTrue(afterProbe("encrypted", failure(ProbeFailure.UNREACHABLE)) is ProbeStep.Unreachable)
        assertTrue(afterProbe(null, failure(ProbeFailure.TIMEOUT)) is ProbeStep.Unreachable)
        assertEquals(ProbeStep.Failed("message"), afterProbe("plain", failure(ProbeFailure.OTHER)))
    }

    @Test fun summarisesEntityKinds() {
        assertEquals("2 lights · 1 switch · 6 sensors · 1 binary sensor", entityKindsSummary(mapOf("sensor" to 6, "light" to 2, "switch" to 1, "binary_sensor" to 1)))
        assertEquals("1 button · 3 other", entityKindsSummary(mapOf("button" to 1, "unsupported" to 2, "media_player" to 1)))
        assertEquals("", entityKindsSummary(emptyMap()))
        assertEquals(listOf("Light" to "1", "Switches" to "3", "Other" to "2"), entityKindsList(mapOf("switch" to 3, "light" to 1, "media_player" to 2)))
    }

    @Test fun findsTheDeviceThatWasJustProvisioned() {
        val relay = DiscoveredDevice("workshop-relay", "a:6053", mac = "a0b1c2d3e4f0")
        val other = DiscoveredDevice("hall", "b:6053", mac = "112233445566")
        assertEquals(relay, findProvisioned("Workshop Relay", "00:00:00:00:00:00", listOf(other, relay)))
        // ESP32 Bluetooth MACs are the Wi-Fi base address plus 2.
        assertEquals(relay, findProvisioned("esp32-unnamed", "A0:B1:C2:D3:E4:F2", listOf(other, relay)))
        assertNull(findProvisioned("esp32-unnamed", "A0:B1:C2:D3:E4:FF", listOf(other, relay)))
        assertNull(findProvisioned("", "not a mac", listOf(other, relay)))
    }

    @Test fun existingDeviceMatchesAddressOrNodeName() {
        val plug = LocationStore.Device("plug-a", "Plug A", "plug-a.local:6053")
        val lamp = LocationStore.Device("manual:1", "Lamp", "192.0.2.10:6053")
        val devices = listOf(plug, lamp)
        assertEquals(plug, existingDevice(devices, parseAddressInput("PLUG-A.local.")))
        assertEquals(lamp, existingDevice(devices, parseAddressInput("192.0.2.10")))
        assertNull(existingDevice(devices, parseAddressInput("192.0.2.10:80")))
        assertNull(existingDevice(devices, parseAddressInput("192.0.2.11")))
        assertEquals(plug, existingDevice(devices, parseAddressInput("192.0.2.20"), "Plug-A"))
        assertNull(existingDevice(devices, null, ""))
    }
}
