package com.example.esphomecontroller

import com.example.esphomecontroller.api.ProbeFailure
import com.example.esphomecontroller.api.ProbeResult

/**
 * A device the user is adding: found by discovery, typed in as an address, or just put on Wi-Fi.
 * [id] is the mDNS service name (so the device can follow discovery) or "manual:<uuid>".
 */
data class AddCandidate(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val advert: EncryptionAdvert,
    /** e.g. "ESP32 · esp32dev · ESPHome 2026.11.0"; null when nothing is known yet. */
    val details: String? = null,
    val followDiscovery: Boolean = !id.startsWith("manual:"),
    /** A read-only connection without a key that already succeeded, so a confirmed unencrypted add need not repeat it. */
    val lookup: ProbeResult.Success? = null,
    /** What discovery found (TXT records), for the connect page's row and Device information. */
    val discovered: DiscoveredDevice? = null,
) {
    /** The connection type to start with; null when the app has to find out by connecting. */
    val initialMode: String? get() = when {
        lookup != null -> "plain"
        else -> recommendedMode(DiscoveredDevice(id, "", encryption = advert))
    }

    companion object {
        fun from(d: DiscoveredDevice): AddCandidate {
            val (host, port) = splitAddress(d.address)
            return AddCandidate(d.serviceName, d.displayName, host, port.toIntOrNull() ?: NATIVE_PORT, d.encryption, d.summary.ifBlank { null }, discovered = d)
        }
    }
}

/** ESPHome's default ports. */
const val NATIVE_PORT = 6053
const val WEB_PORT = 80

/** Short row summary for a found device: "ESP32 · Encrypted". Board and version are shown on the connect page. */
fun discoveredRowSummary(d: DiscoveredDevice): String = listOfNotNull(
    d.platform,
    when (d.encryption) {
        EncryptionAdvert.REQUIRED -> "Encrypted"
        EncryptionAdvert.AVAILABLE, EncryptionAdvert.NONE -> "Not encrypted"
        EncryptionAdvert.UNKNOWN -> null
    },
).joinToString(" · ")

/** The connect page's device row, the same as its row under "Found on this network"; a typed address shows what a lookup learned. */
fun candidateRowSummary(c: AddCandidate): String = c.discovered?.let(::discoveredRowSummary)?.ifBlank { null }
    ?: listOfNotNull(c.lookup?.info?.model?.ifBlank { null }, if (c.lookup != null && !c.lookup.encrypted) "Not encrypted" else null).joinToString(" · ").ifBlank { joinAddress(c.host, c.port) }

/**
 * Device information for the connect page, like the device page's: the device's own names, address, what it says about
 * encryption, and what discovery or a lookup reported (platform, board, model, ESPHome version, project, area).
 * Empty values are left out. No MAC address is shown.
 */
fun candidateFacts(c: AddCandidate): List<Pair<String, String>> {
    val d = c.discovered
    val info = c.lookup?.info
    return listOf(
        "ESPHome name" to (info?.name ?: d?.serviceName?.takeUnless { c.id.startsWith("manual:") }),
        "Friendly name" to (info?.friendlyName ?: d?.friendlyName),
        "Address" to joinAddress(c.host, c.port),
        "Security" to when (c.advert) {
            EncryptionAdvert.REQUIRED -> "Encrypted"
            EncryptionAdvert.AVAILABLE -> "Not encrypted, can be enabled"
            EncryptionAdvert.NONE -> "Not encrypted"
            EncryptionAdvert.UNKNOWN -> if (c.lookup != null) "Not encrypted" else null
        },
        "Platform" to d?.platform,
        "Board" to d?.board,
        "Model" to info?.model,
        "ESPHome" to (info?.esphomeVersion?.ifBlank { null } ?: d?.version),
        "Project" to d?.project,
        "ESPHome area" to info?.area,
    ).mapNotNull { (k, v) -> v?.trim()?.takeIf { it.isNotEmpty() }?.let { k to it } }
}

/**
 * Reads what the user typed as an address: "host", "host:port", "[v6]", "[v6]:port" or a bare IPv6 address.
 * A missing port means [defaultPort]. Returns null when it is not a usable address.
 */
fun parseAddressInput(text: String, defaultPort: Int = NATIVE_PORT): Endpoint? {
    val t = text.trim()
    if (t.isEmpty() || t.any { it.isWhitespace() }) return null
    val (host, port) = when {
        t.startsWith("[") -> {
            val end = t.indexOf(']')
            if (end < 0) return null
            val rest = t.substring(end + 1)
            t.substring(1, end) to when {
                rest.isEmpty() -> defaultPort.toString()
                rest.startsWith(":") -> rest.drop(1)
                else -> return null
            }
        }
        t.count { it == ':' } == 1 -> t.substringBefore(':') to t.substringAfter(':')
        else -> t to defaultPort.toString()
    }
    return parseEndpoint(host, port)
}

/** Where the connect page goes after a test connection. */
sealed interface ProbeStep {
    /** Connected: continue to the name and place step with [result]. */
    data class Connected(val result: ProbeResult.Success) : ProbeStep
    /**
     * Back to the input step with [mode] (the device told the app what it needs), an optional [keyError] on the key
     * field and a [note] explaining why. A plain connection found by a lookup is kept as [lookup] and still needs the
     * user's confirmation before it is added.
     */
    data class Ask(val mode: String, val keyError: String? = null, val note: String? = null, val lookup: ProbeResult.Success? = null) : ProbeStep
    /** Nothing answered: offer Try again and Add anyway. */
    data class Unreachable(val message: String) : ProbeStep
    data class Failed(val message: String) : ProbeStep
}

/**
 * Decides the next step after testing with [mode] ("encrypted", "plain", or null when the advert said nothing and the
 * app connected without a key to find out). Never moves to a weaker connection without asking: a device that turns out
 * to be unencrypted goes back to the input step, where the user has to confirm.
 */
fun afterProbe(mode: String?, result: ProbeResult): ProbeStep = when (result) {
    is ProbeResult.Success ->
        if (mode == null) ProbeStep.Ask("plain", note = "This device does not use encryption.", lookup = result)
        else ProbeStep.Connected(result)
    is ProbeResult.Failure -> when (result.kind) {
        ProbeFailure.KEY_REJECTED -> ProbeStep.Ask("encrypted", keyError = "The device rejected this key. Check that it matches api: encryption: key: in its configuration.")
        ProbeFailure.ENCRYPTION_REQUIRED -> ProbeStep.Ask("encrypted", note = "This device uses encryption. Enter its key to continue.")
        ProbeFailure.ENCRYPTION_NOT_ENABLED -> ProbeStep.Ask("plain", note = "This device has no encryption key, so it can only be added without encryption.")
        ProbeFailure.UNREACHABLE, ProbeFailure.TIMEOUT -> ProbeStep.Unreachable(result.message)
        ProbeFailure.OTHER -> ProbeStep.Failed(result.message)
    }
}

/**
 * A device already in the app at [endpoint] (same host, ignoring case and a trailing dot, and port), or whose id is the
 * node name [nodeName] a lookup reported (discovered devices are saved under their mDNS service name, which is the
 * node name). Keeps Enter an address from adding a device twice.
 */
fun existingDevice(devices: List<LocationStore.Device>, endpoint: Endpoint?, nodeName: String? = null): LocationStore.Device? {
    fun host(h: String) = h.lowercase().trimEnd('.')
    endpoint?.let { e ->
        devices.firstOrNull { d -> splitAddress(d.address).let { (h, p) -> host(h) == host(e.host) && p.toIntOrNull() == e.port } }?.let { return it }
    }
    return nodeName?.takeIf { it.isNotBlank() }?.let { n -> devices.firstOrNull { it.id.equals(n, ignoreCase = true) } }
}

/** "2 lights · 1 switch · 6 sensors" from a probe's entity kinds, in a fixed order; empty when none. */
fun entityKindsSummary(kinds: Map<String, Int>): String =
    entityKindsList(kinds).joinToString(" · ") { (label, n) -> "$n ${label.replaceFirstChar { it.lowercase() }}" }

/** What a device has, one row per kind with its count, in a fixed order with anything unsupported last as "Other". */
fun entityKindsList(kinds: Map<String, Int>): List<Pair<String, String>> {
    val names = linkedMapOf(
        "light" to ("light" to "lights"), "switch" to ("switch" to "switches"), "fan" to ("fan" to "fans"),
        "cover" to ("cover" to "covers"), "valve" to ("valve" to "valves"), "lock" to ("lock" to "locks"),
        "climate" to ("climate" to "climates"), "select" to ("select" to "selects"), "number" to ("number" to "numbers"),
        "button" to ("button" to "buttons"), "sensor" to ("sensor" to "sensors"),
        "binary_sensor" to ("binary sensor" to "binary sensors"), "text_sensor" to ("text sensor" to "text sensors"),
    )
    val known = names.mapNotNull { (id, label) -> kinds[id]?.takeIf { it > 0 }?.let { n -> (if (n == 1) label.first else label.second).replaceFirstChar { it.uppercase() } to "$n" } }
    val other = kinds.filterKeys { it !in names }.values.sum()
    return known + listOfNotNull(other.takeIf { it > 0 }?.let { "Other" to "$it" })
}

/**
 * The network device that a device just set up over Bluetooth became: same name (ESPHome advertises its node name over
 * Bluetooth and announces the same name over mDNS), or else a Wi-Fi MAC within a few addresses of the Bluetooth MAC
 * (ESP32s derive both from one base address). Null when it has not appeared yet.
 */
fun findProvisioned(bleName: String, bleAddress: String, found: Collection<DiscoveredDevice>): DiscoveredDevice? {
    fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
    val name = norm(bleName)
    if (name.isNotEmpty()) found.firstOrNull { norm(it.serviceName) == name || it.friendlyName?.let(::norm) == name }?.let { return it }
    val ble = normalizeMac(bleAddress)?.toLongOrNull(16) ?: return null
    return found.firstOrNull { d -> d.mac?.toLongOrNull(16)?.let { kotlin.math.abs(it - ble) <= 3 } == true }
}
