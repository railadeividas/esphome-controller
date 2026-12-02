package com.example.esphomecontroller

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Weekend
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.esphomecontroller.api.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val MODE_LABELS = mapOf(
    "encrypted" to ("Encrypted" to "Native API with the device's encryption key"),
    "plain" to ("Unencrypted" to "Native API without encryption"),
    "web" to ("Web server" to "HTTP, no login"),
    "web_auth" to ("Web server with login" to "HTTP with username and password"),
)
private val ALL_MODES = listOf("encrypted", "plain", "web", "web_auth")
private fun isWebMode(mode: String) = mode == "web" || mode == "web_auth"

private sealed interface SetupStatus {
    data object None : SetupStatus
    data class Busy(val text: String) : SetupStatus
    data class Tested(val result: ProbeResult, val offerSaveAnyway: Boolean = false) : SetupStatus
    data class Message(val text: String, val isError: Boolean) : SetupStatus
}

/**
 * Edits a device. The settings are tested before saving, and nothing ever falls back to a weaker mode silently.
 * Every group is a card (Device, Place, Connection, Address, Remove); location and area are picked in bottom sheets
 * that offer search once the lists are long (Settings › Devices).
 */
@Composable
fun DeviceSetupScreen(
    device: LocationStore.Device,
    discovered: DiscoveredDevice?,
    isNew: Boolean,
    secrets: SecretStore,
    /** (id, name) of every location, for the Location picker. */
    locations: List<Pair<String, String>>,
    defaultLocation: String?,
    /** Areas of every location, the area the device's ESPHome config reports (null while unknown), and a way to add one. */
    areas: List<Area>,
    espArea: String?,
    onCreateArea: (locationId: String, name: String) -> Area?,
    /** Creates a location and returns its id. */
    onCreateLocation: (name: String) -> String?,
    /** Areas of a location to offer first (see [Areas.suggested]). */
    suggestedAreas: (locationId: String) -> List<Area>,
    onDismiss: () -> Unit,
    onSave: (LocationStore.Device) -> Unit,
    onRemove: (() -> Unit)?,
) {
    BackHandler(onBack = onDismiss)
    val manual = device.id.startsWith("manual:")
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val initial = remember(device.id) { splitAddress(device.address) }
    val hasKey = remember(device.id) { try { secrets.load(device.id)?.let { it.fill(0); true } ?: false } catch (_: Exception) { false } }
    val webCredentials = remember(device.id) { try { secrets.load("web:${device.id}")?.let { bytes -> try { JSONObject(String(bytes, Charsets.UTF_8)) } finally { bytes.fill(0) } } } catch (_: Exception) { null } }

    var name by remember(device.id) { mutableStateOf(if (isNew) discovered?.friendlyName ?: device.name else device.name) }
    var host by remember(device.id) { mutableStateOf(initial.first) }
    var port by remember(device.id) { mutableStateOf(if (manual && isNew) "6053" else initial.second) }
    var followDiscovery by remember(device.id) { mutableStateOf(device.followDiscovery) }
    var mode by remember(device.id) { mutableStateOf(device.mode ?: if (hasKey) "encrypted" else if (isNew) recommendedMode(discovered) ?: "" else "") }
    var key by remember(device.id) { mutableStateOf("") }
    var username by remember(device.id) { mutableStateOf(webCredentials?.optString("username") ?: "") }
    var password by remember(device.id) { mutableStateOf("") }
    var locationId by remember(device.id) { mutableStateOf(defaultLocation?.takeIf { id -> locations.any { it.first == id } }) }
    var areaChoice by remember(device.id) { mutableStateOf(device.areaChoice) }
    var choosingType by remember { mutableStateOf(false) }
    var status by remember(device.id) { mutableStateOf<SetupStatus>(SetupStatus.None) }
    val busy = status is SetupStatus.Busy

    // Types matching the advertisement come first in the connection dialog.
    val primary = when (discovered?.encryption) {
        EncryptionAdvert.REQUIRED -> listOf("encrypted")
        EncryptionAdvert.AVAILABLE, EncryptionAdvert.NONE -> listOf("plain")
        else -> listOf("encrypted", "plain")
    }

    val keyError = key.isNotBlank() && decodeNoiseKey(key) == null
    fun endpoint() = parseEndpoint(host, port)

    /** The key to test with: a newly entered one, otherwise the saved one. Caller's copy is zeroed by the probe. */
    fun probeKey(): ByteArray? = if (mode != "encrypted") null else if (key.isNotBlank()) decodeNoiseKey(key) else try { secrets.load(device.id) } catch (_: Exception) { null }

    fun validate(): String? {
        val e = endpoint()
        return when {
            name.isBlank() -> "Enter a device name."
            e == null -> "Enter a valid address and port."
            mode.isBlank() -> "Choose a connection type."
            mode == "encrypted" && Build.VERSION.SDK_INT < 33 -> "Encrypted connections need Android 13 or newer."
            mode == "encrypted" && key.isBlank() && !hasKey -> "Enter the device's encryption key."
            mode == "encrypted" && keyError -> "The encryption key is not valid."
            mode == "web_auth" && (username.isBlank() || (password.isBlank() && webCredentials == null)) -> "Enter the web server username and password."
            else -> null
        }
    }

    fun commit() {
        val e = endpoint() ?: return
        try {
            if (mode == "encrypted" && key.isNotBlank()) {
                val raw = decodeNoiseKey(key) ?: throw IllegalArgumentException()
                try { secrets.save(device.id, raw) } finally { raw.fill(0) }
            }
            if (mode == "web_auth") {
                val data = JSONObject().put("username", username.trim()).put("password", password.ifBlank { webCredentials!!.getString("password") }).toString().toByteArray(Charsets.UTF_8)
                try { secrets.save("web:${device.id}", data) } finally { data.fill(0) }
            }
            onSave(device.copy(name = name.trim(), address = joinAddress(e.host, e.port), mode = mode, followDiscovery = followDiscovery && !manual, locationId = locationId, areaChoice = areaChoice))
            key = ""; password = ""
        } catch (_: Exception) { status = SetupStatus.Message("Could not store the credentials securely. Try again.", true) }
    }

    fun runProbe(afterSuccess: Boolean, offerSaveAnyway: Boolean) {
        val e = endpoint() ?: return
        val probeKey = probeKey()
        if (mode == "encrypted" && probeKey == null) { status = SetupStatus.Message("Enter the device's encryption key.", true); return }
        status = SetupStatus.Busy("Connecting to the device…")
        scope.launch {
            val result = withContext(Dispatchers.IO) { probeNative(e.host, e.port, probeKey) }
            status = SetupStatus.Tested(result, offerSaveAnyway && result is ProbeResult.Failure)
            if (afterSuccess && result is ProbeResult.Success) commit()
        }
    }

    fun save() {
        validate()?.let { status = SetupStatus.Message(it, true); return }
        // Web connections have no handshake to test here; native ones are tested before saving.
        if (isWebMode(mode)) commit() else runProbe(afterSuccess = true, offerSaveAnyway = true)
    }

    fun chooseMode(option: String) {
        if (isWebMode(mode) != isWebMode(option) && (port == "6053" || port == "80")) port = if (isWebMode(option)) "80" else "6053"
        mode = option; status = SetupStatus.None
    }

    /** Manual devices: connect without a key to learn the name and whether encryption is required. */
    fun lookUp() {
        val e = endpoint() ?: run { status = SetupStatus.Message("Enter a valid address and port.", true); return }
        status = SetupStatus.Busy("Looking up the device…")
        scope.launch {
            when (val result = withContext(Dispatchers.IO) { probeNative(e.host, e.port, null) }) {
                is ProbeResult.Success -> {
                    if (name.isBlank()) name = result.info.displayName
                    mode = "plain"
                    status = SetupStatus.Tested(result)
                }
                is ProbeResult.Failure -> {
                    if (result.kind == ProbeFailure.ENCRYPTION_REQUIRED) { mode = "encrypted"; status = SetupStatus.Message("This device uses encryption. Enter its key, then add it.", false) }
                    else status = SetupStatus.Tested(result)
                }
            }
        }
    }

    ScreenHeader(
        if (isNew) "Set up device" else "Edit device", subtitle = name.ifBlank { discovered?.displayName },
        navigation = HeaderNavigation.close("Cancel", onDismiss),
    ) {
        TextButton(enabled = !busy, onClick = ::save) { Text(if (isNew) "Add" else "Save") }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).pageBottomPadding(), verticalArrangement = Arrangement.spacedBy(PageGap)) {

        // Device: its name in the app. Model, version and encryption are on the device page and in the Connection card.
        AppCard {
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(CardPadding))
        }

        // Place: a device belongs to the app, in at most one location and one of that location's areas.
        PageSectionTitle("Place", Modifier.padding(top = GroupGap))
        PlaceCard(
            locations, locationId, areaChoice, onChange = { l, a -> locationId = l; areaChoice = a },
            areas, espArea, createdWhen = "save", onCreateArea, onCreateLocation, suggestedAreas,
        )

        // Connection: type, credentials and a test.
        PageSectionTitle("Connection", Modifier.padding(top = GroupGap))
        AppCard {
            val (modeLabel, modeDescription) = MODE_LABELS[mode] ?: ("Connection type" to "Choose how the app connects")
            ConnectionTypeRow(if (mode.isBlank()) "Connection type" else modeLabel, modeDescription, encrypted = mode == "encrypted") { choosingType = true }
            if (discovered?.encryption == EncryptionAdvert.AVAILABLE && mode == "plain")
                CardNote("This device supports encryption but has no key yet. Add api: encryption: key: to its configuration to secure it.")
            if (mode == "encrypted") {
                OutlinedTextField(
                    key, { key = it; if (status !is SetupStatus.Busy) status = SetupStatus.None },
                    label = { Text(if (hasKey) "New encryption key (leave empty to keep)" else "Encryption key") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true, isError = keyError,
                    supportingText = { Text(if (keyError) "The key is 32 bytes in Base64: 44 characters ending in =." else "From the device's api: encryption: key setting.") },
                    trailingIcon = { IconButton(onClick = { clipboard.getText()?.text?.trim()?.let { key = it } }) { Icon(Icons.Default.ContentPaste, contentDescription = "Paste key") } },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = CardPadding).padding(bottom = 8.dp),
                )
            }
            if (mode == "web_auth") {
                Column(Modifier.padding(start = CardPadding, end = CardPadding, bottom = CardPadding), verticalArrangement = Arrangement.spacedBy(PageGap)) {
                    OutlinedTextField(username, { username = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(password, { password = it }, label = { Text(if (webCredentials != null) "New password (leave empty to keep)" else "Password") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            }
            if (!isWebMode(mode)) {
                RowDivider()
                AppListRow(
                    "Test connection", "Connects once without saving",
                    leading = { CircleIcon(Icons.Default.NetworkCheck, ConnectionIconColor) },
                    onClick = if (!busy && mode.isNotBlank()) { { validate()?.let { status = SetupStatus.Message(it, true) } ?: runProbe(afterSuccess = false, offerSaveAnyway = false) } } else null,
                ) { if (busy) CircularProgressIndicator(Modifier.padding(end = 8.dp).size(20.dp), strokeWidth = 2.dp) }
            }
            SetupStatusView(status, onSaveAnyway = ::commit)
        }

        // Address: where the device is reached.
        PageSectionTitle("Address", Modifier.padding(top = GroupGap))
        AddressCard(
            follow = if (manual) null else followDiscovery, onFollow = { followDiscovery = it },
            host = host, onHost = { host = it }, port = port, onPort = { port = it },
            hostLabel = if (manual) "Address or hostname" else "Address",
            hostEnabled = manual || !followDiscovery, portEnabled = manual || !followDiscovery || isWebMode(mode),
        ) {
            if (manual && !isWebMode(mode)) {
                RowDivider()
                AppListRow("Look up device", "Learn its name and whether it uses encryption", leading = { CircleIcon(Icons.Default.Search, ConnectionIconColor) },
                    onClick = if (!busy && host.isNotBlank()) ::lookUp else null)
            }
        }

        if (onRemove != null) AppCard(Modifier.padding(top = GroupGap)) {
            AppListRow("Remove device", "Also deletes its saved keys and controls", leading = { CircleIcon(Icons.Default.Delete, MaterialTheme.colorScheme.error) },
                onClick = onRemove, titleColor = MaterialTheme.colorScheme.error)
        }
    }

    if (choosingType) ConnectionTypeDialog(
        (primary + ALL_MODES.filterNot { it in primary }).map { option ->
            val (label, description) = MODE_LABELS.getValue(option)
            Triple(option, label + if (option == recommendedMode(discovered) && isNew) " (recommended)" else "", description)
        },
        selected = mode, onPick = { chooseMode(it); choosingType = false }, onDismiss = { choosingType = false },
    )
}

/** The result of a test, a lookup or a validation message, shown at the end of the Connection card. */
@Composable
private fun SetupStatusView(status: SetupStatus, onSaveAnyway: () -> Unit) {
    val padding = Modifier.padding(start = ListTextInset, end = CardPadding, bottom = 14.dp)
    when (status) {
        SetupStatus.None -> Unit
        is SetupStatus.Busy -> Text(status.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = padding)
        is SetupStatus.Message -> Text(status.text, color = if (status.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium, modifier = padding)
        is SetupStatus.Tested -> Column(padding, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            when (val r = status.result) {
                is ProbeResult.Success -> {
                    Text(if (r.encrypted) "Connected securely" else "Connected without encryption", style = MaterialTheme.typography.titleSmall)
                    Text(listOf(r.info.displayName, r.info.model, r.info.esphomeVersion.takeIf { it.isNotBlank() }?.let { "ESPHome $it" }).filterNot { it.isNullOrBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${r.info.entityCount} entities", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is ProbeResult.Failure -> {
                    Text(r.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    if (status.offerSaveAnyway) TextButton(onClick = onSaveAnyway, contentPadding = PaddingValues(0.dp)) { Text("Save anyway") }
                }
            }
        }
    }
}

@Composable
fun EncryptionIcon(advert: EncryptionAdvert) {
    when (advert) {
        EncryptionAdvert.REQUIRED -> Icon(Icons.Default.Lock, contentDescription = "Encrypted", tint = MaterialTheme.colorScheme.primary)
        EncryptionAdvert.AVAILABLE, EncryptionAdvert.NONE -> Icon(Icons.Default.LockOpen, contentDescription = "Not encrypted", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        EncryptionAdvert.UNKNOWN -> Unit
    }
}
