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

/** Keys of the picker items that are not areas or locations. */
private const val SAME_AS_DEVICE = "__same"
private const val NO_LOCATION = "__none"

private sealed interface SetupStatus {
    data object None : SetupStatus
    data class Busy(val text: String) : SetupStatus
    data class Tested(val result: ProbeResult, val offerSaveAnyway: Boolean = false) : SetupStatus
    data class Message(val text: String, val isError: Boolean) : SetupStatus
}

/** One choice in a picker list. */
private data class PickerItem(val key: String, val title: String, val summary: String? = null)

/** A radio row of a picker list or the connection type dialog. */
@Composable
private fun RadioRow(selected: Boolean, title: String, summary: String? = null, horizontal: androidx.compose.ui.unit.Dp = 24.dp, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick).padding(horizontal = horizontal, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            summary?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** Divider between rows of one card, starting under the row text. */
@Composable
private fun RowDivider() = HorizontalDivider(Modifier.padding(start = ListTextInset, end = 16.dp), color = MaterialTheme.colorScheme.surfaceVariant)

/**
 * A bottom sheet with a radio list: [top] choices, the searchable [items], then [bottom] choices. A search field appears
 * once there are [searchFrom] items (0 = never) and, while used, only matching items are listed; [suggested] items are
 * shown first under "Suggested" while nothing is searched. The last row creates a new item, named after the search text.
 */
@Composable
private fun PickerSheet(
    title: String, top: List<PickerItem>, items: List<PickerItem>, bottom: List<PickerItem>, suggested: List<PickerItem>,
    selected: String, searchFrom: Int, searchHint: String, allHeading: String, newLabel: String,
    onNew: (String) -> Unit, onPick: (String) -> Unit, onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val searchable = searchFrom > 0 && items.size >= searchFrom
    val searching = searchable && query.isNotBlank()
    @Composable fun rows(list: List<PickerItem>) = list.forEach { RadioRow(it.key == selected, it.title, it.summary) { onPick(it.key) } }
    @Composable fun heading(text: String) = PageSectionTitle(text, Modifier.padding(start = 24.dp, top = GroupGap, bottom = 4.dp))
    AppBottomSheet(onDismiss) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp))
        if (searchable) OutlinedTextField(
            query, { query = it }, placeholder = { Text(searchHint) }, singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )
        if (searching) {
            val matches = items.filter { Areas.matchesQuery(it.title, query) }
            rows(matches)
            if (matches.isEmpty()) Text("Nothing matches “${query.trim()}”.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
        } else {
            if (suggested.isNotEmpty()) { heading("Suggested"); rows(suggested); heading(allHeading) }
            rows(top); rows(items); rows(bottom)
        }
        HorizontalDivider(Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.surfaceVariant)
        TextButton(onClick = { onNew(if (searching) query.trim() else "") }, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (searching) "$newLabel “${query.trim()}”" else newLabel)
        }
    }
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
    val settings = LocalDeviceSettings.current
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
    var picking by remember { mutableStateOf<String?>(null) } // "location", "area" or "connection"
    var creating by remember { mutableStateOf<Pair<String, String>?>(null) } // ("location" | "area", initial name)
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

    val placeColor = LocalAppColors.current.settingsIcons[1]
    val connectionColor = LocalAppColors.current.settingsIcons[0]
    val location = locationId
    val locationName = locations.firstOrNull { it.first == location }?.second

    /** What "Same as the device" means right now. */
    val reported = when {
        espArea == null -> "known once it connects"
        espArea.isBlank() -> "no area in its ESPHome config"
        location != null && Areas.matching(areas, location, espArea) == null -> "“${espArea.trim()}”, created when you save"
        else -> "“${espArea.trim()}”"
    }
    val areaSummary = when {
        location == null -> "Choose a location first"
        areaChoice == null -> "Same as the device · $reported"
        areaChoice == AREA_NONE -> "No area"
        else -> areas.firstOrNull { it.id == areaChoice && it.locationId == location }?.name ?: "Same as the device · $reported"
    }

    ScreenHeader(
        if (isNew) "Set up device" else "Edit device", subtitle = name.ifBlank { discovered?.displayName },
        navigation = HeaderNavigation.close("Cancel", onDismiss),
    ) {
        TextButton(enabled = !busy, onClick = ::save) { Text(if (isNew) "Add" else "Save") }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).pageBottomPadding(), verticalArrangement = Arrangement.spacedBy(PageGap)) {

        // Device: what the device advertises, and its name in the app.
        AppCard {
            Column(Modifier.padding(CardPadding), verticalArrangement = Arrangement.spacedBy(PageGap)) {
                discovered?.let { d ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(d.displayName, style = MaterialTheme.typography.titleMedium)
                            if (d.summary.isNotBlank()) Text(d.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            d.project?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            Text(encryptionText(d.encryption), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        EncryptionIcon(d.encryption)
                    }
                }
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        }

        // Place: a device belongs to the app, in at most one location and one of that location's areas.
        PageSectionTitle("Place", Modifier.padding(top = GroupGap))
        AppCard {
            AppListRow("Location", locationName ?: "No location", leading = { CircleIcon(Icons.Default.Place, placeColor) }, onClick = { picking = "location" }, chevron = true)
            RowDivider()
            AppListRow("Area", areaSummary, leading = { CircleIcon(Icons.Default.Weekend, placeColor) }, onClick = if (location != null) { { picking = "area" } } else null, chevron = location != null)
        }

        // Connection: type, credentials and a test.
        PageSectionTitle("Connection", Modifier.padding(top = GroupGap))
        AppCard {
            val (modeLabel, modeDescription) = MODE_LABELS[mode] ?: ("Connection type" to "Choose how the app connects")
            AppListRow(
                if (mode.isBlank()) "Connection type" else modeLabel, modeDescription,
                leading = { CircleIcon(if (mode == "encrypted") Icons.Default.Lock else Icons.Default.LockOpen, connectionColor) },
                onClick = { picking = "connection" }, chevron = true,
            )
            if (discovered?.encryption == EncryptionAdvert.AVAILABLE && mode == "plain")
                Text("This device supports encryption but has no key yet. Add api: encryption: key: to its configuration to secure it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = ListTextInset, end = CardPadding, bottom = 12.dp))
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
                    leading = { CircleIcon(Icons.Default.NetworkCheck, connectionColor) },
                    onClick = if (!busy && mode.isNotBlank()) { { validate()?.let { status = SetupStatus.Message(it, true) } ?: runProbe(afterSuccess = false, offerSaveAnyway = false) } } else null,
                ) { if (busy) CircularProgressIndicator(Modifier.padding(end = 8.dp).size(20.dp), strokeWidth = 2.dp) }
            }
            SetupStatusView(status, onSaveAnyway = ::commit)
        }

        // Address: where the device is reached.
        PageSectionTitle("Address", Modifier.padding(top = GroupGap))
        AppCard {
            if (!manual) {
                AppListRow(
                    "Follow the device's address", "Update it automatically when the device moves",
                    leading = { CircleIcon(Icons.Default.Sync, connectionColor) }, onClick = { followDiscovery = !followDiscovery },
                ) { Switch(checked = followDiscovery, onCheckedChange = { followDiscovery = it }, modifier = Modifier.padding(end = 8.dp)) }
            }
            Row(Modifier.padding(start = CardPadding, end = CardPadding, top = if (manual) CardPadding else 4.dp, bottom = CardPadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(host, { host = it }, label = { Text(if (manual) "Address or hostname" else "Address") }, singleLine = true, enabled = manual || !followDiscovery, modifier = Modifier.weight(1f))
                OutlinedTextField(port, { port = it.filter(Char::isDigit) }, label = { Text("Port") }, singleLine = true, enabled = manual || !followDiscovery || isWebMode(mode), modifier = Modifier.width(96.dp))
            }
            if (manual && !isWebMode(mode)) {
                RowDivider()
                AppListRow("Look up device", "Learn its name and whether it uses encryption", leading = { CircleIcon(Icons.Default.Search, connectionColor) },
                    onClick = if (!busy && host.isNotBlank()) ::lookUp else null)
            }
        }

        if (onRemove != null) AppCard(Modifier.padding(top = GroupGap)) {
            AppListRow("Remove device", "Also deletes its saved keys and controls", leading = { CircleIcon(Icons.Default.Delete, MaterialTheme.colorScheme.error) },
                onClick = onRemove, titleColor = MaterialTheme.colorScheme.error)
        }
    }

    when (picking) {
        "location" -> PickerSheet(
            title = "Location",
            top = listOf(PickerItem(NO_LOCATION, "No location")), items = locations.map { (id, n) -> PickerItem(id, n) }, bottom = emptyList(),
            suggested = emptyList(), selected = location ?: NO_LOCATION, searchFrom = settings.searchFrom, searchHint = "Search locations",
            allHeading = "All locations", newLabel = "New location", onNew = { picking = null; creating = "location" to it },
            onPick = { k -> val id = k.takeIf { it != NO_LOCATION }; if (id != locationId) { locationId = id; areaChoice = null }; picking = null },
            onDismiss = { picking = null },
        )
        "area" -> if (location != null) {
            val here = areas.filter { it.locationId == location }.sortedBy { it.name.lowercase() }
            val suggested = suggestedAreas(location).filter { a -> here.any { it.id == a.id } }
            PickerSheet(
                title = "Area in ${locationName ?: "this location"}",
                top = listOf(PickerItem(SAME_AS_DEVICE, "Same as the device", reported.replaceFirstChar { it.uppercase() })),
                items = here.map { PickerItem(it.id, it.name) }, bottom = listOf(PickerItem(AREA_NONE, "No area")),
                suggested = suggested.map { PickerItem(it.id, it.name) },
                selected = areaChoice ?: SAME_AS_DEVICE, searchFrom = settings.searchFrom, searchHint = "Search areas",
                allHeading = "All areas", newLabel = "New area", onNew = { picking = null; creating = "area" to it },
                onPick = { k -> areaChoice = k.takeIf { it != SAME_AS_DEVICE }; picking = null },
                onDismiss = { picking = null },
            )
        }
        "connection" -> AlertDialog(
            onDismissRequest = { picking = null },
            title = { Text("Connection type") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) { // insets: inside an AlertDialog
                    (primary + ALL_MODES.filterNot { it in primary }).forEach { option ->
                        val (label, description) = MODE_LABELS.getValue(option)
                        RadioRow(mode == option, label + if (option == recommendedMode(discovered) && isNew) " (recommended)" else "", description, horizontal = 0.dp) {
                            chooseMode(option); picking = null
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { picking = null }) { Text("Cancel") } },
        )
    }
    creating?.let { (kind, initialName) ->
        if (kind == "area" && location != null) RenameDialog("New area", initialName, confirm = "Create", error = { Areas.nameError(areas, location, it) }, onDismiss = { creating = null }) { n ->
            onCreateArea(location, n)?.let { areaChoice = it.id }; creating = null
        }
        if (kind == "location") RenameDialog("New location", initialName, confirm = "Create",
            error = { n -> "A location with this name already exists".takeIf { locations.any { Areas.normalize(it.second) == Areas.normalize(n) } } },
            onDismiss = { creating = null }) { n ->
            onCreateLocation(n)?.let { id -> locationId = id; areaChoice = null }; creating = null
        }
    }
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

fun encryptionText(advert: EncryptionAdvert) = when (advert) {
    EncryptionAdvert.REQUIRED -> "Encrypted · needs its encryption key"
    EncryptionAdvert.AVAILABLE -> "Not encrypted · encryption can be enabled on the device"
    EncryptionAdvert.NONE -> "Not encrypted"
    EncryptionAdvert.UNKNOWN -> "Encryption unknown"
}

@Composable
fun EncryptionIcon(advert: EncryptionAdvert) {
    when (advert) {
        EncryptionAdvert.REQUIRED -> Icon(Icons.Default.Lock, contentDescription = "Encrypted", tint = MaterialTheme.colorScheme.primary)
        EncryptionAdvert.AVAILABLE, EncryptionAdvert.NONE -> Icon(Icons.Default.LockOpen, contentDescription = "Not encrypted", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        EncryptionAdvert.UNKNOWN -> Unit
    }
}
