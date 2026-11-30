package com.example.esphomecontroller.api

import java.util.UUID

/**
 * Improv Wi-Fi over Bluetooth LE (https://www.improv-wifi.com/ble/): the pure protocol parts, with no Android types so they can be unit tested.
 * The GATT client that uses them is `ImprovBle.kt`.
 */
object Improv {
    val SERVICE: UUID = UUID.fromString("00467768-6228-2272-4663-277478268000")
    val CURRENT_STATE: UUID = UUID.fromString("00467768-6228-2272-4663-277478268001")
    val ERROR_STATE: UUID = UUID.fromString("00467768-6228-2272-4663-277478268002")
    val RPC_COMMAND: UUID = UUID.fromString("00467768-6228-2272-4663-277478268003")
    /** The 16-bit service UUID 0x4677 under which the advertisement carries the device state. */
    val ADVERTISEMENT_DATA: UUID = UUID.fromString("00004677-0000-1000-8000-00805f9b34fb")

    const val COMMAND_WIFI_SETTINGS = 0x01

    enum class State(val code: Int) {
        AUTHORIZATION_REQUIRED(0x01), AUTHORIZED(0x02), PROVISIONING(0x03), PROVISIONED(0x04);
        companion object { fun of(code: Int): State? = entries.firstOrNull { it.code == code } }
    }

    enum class Error(val code: Int, val message: String) {
        NONE(0x00, ""),
        INVALID_RPC(0x01, "The device did not understand the request."),
        UNKNOWN_RPC(0x02, "The device does not support this request."),
        UNABLE_TO_CONNECT(0x03, "The device could not join the Wi-Fi network. Check the network name and password."),
        NOT_AUTHORIZED(0x04, "The device is not authorized yet. Press its button, then try again."),
        UNKNOWN(0xFF, "The device reported an unknown error.");
        companion object { fun of(code: Int): Error = entries.firstOrNull { it.code == code } ?: UNKNOWN }
    }

    /** What an advertisement says about a device: its state, and whether it can identify itself (blink). */
    class Advertisement(val state: State?, val canIdentify: Boolean)

    /** Parses the service data (state, capabilities, four reserved bytes) of an advertisement; null when it is too short. */
    fun parseAdvertisement(data: ByteArray?): Advertisement? {
        if (data == null || data.size < 2) return null
        return Advertisement(State.of(data[0].toInt() and 0xFF), (data[1].toInt() and 1) != 0)
    }

    /** The sum of all bytes modulo 256, which ends every RPC packet. */
    fun checksum(bytes: ByteArray, length: Int = bytes.size): Int {
        var sum = 0
        for (i in 0 until length) sum += bytes[i].toInt() and 0xFF
        return sum and 0xFF
    }

    /** Builds the "send Wi-Fi settings" RPC packet: command, data length, [SSID length, SSID, password length, password], checksum. */
    fun wifiSettings(ssid: String, password: String): ByteArray {
        val s = ssid.toByteArray(Charsets.UTF_8)
        val p = password.toByteArray(Charsets.UTF_8)
        require(s.isNotEmpty() && s.size <= 32) { "The network name must be 1 to 32 bytes." }
        require(p.size <= 64) { "The password is too long." }
        val dataLength = 2 + s.size + p.size
        val packet = ByteArray(2 + dataLength + 1)
        packet[0] = COMMAND_WIFI_SETTINGS.toByte()
        packet[1] = dataLength.toByte()
        packet[2] = s.size.toByte()
        s.copyInto(packet, 3)
        packet[3 + s.size] = p.size.toByte()
        p.copyInto(packet, 4 + s.size)
        packet[packet.size - 1] = checksum(packet, packet.size - 1).toByte()
        return packet
    }
}

/** Wi-Fi Easy Connect (DPP) QR codes carry a URI such as `DPP:C:81/1;M:...;K:...;;`. */
fun isDppUri(text: String?): Boolean = text != null && text.trim().let { it.startsWith("DPP:", ignoreCase = true) && it.endsWith(";") && it.length > 8 }
