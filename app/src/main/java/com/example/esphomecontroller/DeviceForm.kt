package com.example.esphomecontroller

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ExpandMore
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.esphomecontroller.api.ProbeFailure
import com.example.esphomecontroller.api.probeReason
import com.example.esphomecontroller.api.probeShortReason

/*
 * Parts shared by Edit device and Add device: every group is an AppCard of AppListRows; location and area are picked
 * in bottom sheets, the connection type in a dialog.
 */

/** Row icon colours of the device forms (DESIGN_RULES §2: they reuse the Settings category colours). */
val PlaceIconColor: Color @Composable get() = LocalAppColors.current.settingsIcons[1]
val ConnectionIconColor: Color @Composable get() = LocalAppColors.current.settingsIcons[0]

/** The collapsible "Device information" card of label and value rows, used on the device page and in Add device. */
@Composable
fun DeviceInfoCard(facts: List<Pair<String, String>>, open: Boolean, title: String = "Device information", onToggle: () -> Unit) = AppCard {
    Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Icon(Icons.Default.ExpandMore, contentDescription = if (open) "Hide" else "Show", modifier = Modifier.rotate(if (open) 180f else 0f))
    }
    if (open) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        facts.forEach { (label, value) ->
            Row {
                Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.4f))
                Text(value, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End, modifier = Modifier.weight(0.6f))
            }
        }
    }
}

/** Keys of the picker items that are not areas or locations. */
private const val SAME_AS_DEVICE = "__same"
private const val NO_LOCATION = "__none"

/** One choice in a picker list. */
data class PickerItem(val key: String, val title: String, val summary: String? = null)

/** A radio row of a picker list or a choice dialog. */
@Composable
fun RadioRow(selected: Boolean, title: String, summary: String? = null, horizontal: Dp = 24.dp, onClick: () -> Unit) {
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
fun RowDivider() = HorizontalDivider(Modifier.padding(start = ListTextInset, end = 16.dp), color = MaterialTheme.colorScheme.surfaceVariant)

/** Muted text inside a card, lined up with the row text above it. */
@Composable
fun CardNote(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = color, modifier = Modifier.padding(start = ListTextInset, end = CardPadding, bottom = 12.dp))

/**
 * A bottom sheet with a radio list: [top] choices, the searchable [items], then [bottom] choices. A search field appears
 * once there are [searchFrom] items (0 = never) and, while used, only matching items are listed; [suggested] items are
 * shown first under "Suggested" while nothing is searched. The last row creates a new item, named after the search text.
 */
@Composable
fun PickerSheet(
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
        // The search text is offered as the new name only when no item already has exactly that name.
        val offered = query.trim().takeIf { searching && items.none { Areas.normalize(it.title) == Areas.normalize(query) } }
        TextButton(onClick = { onNew(offered.orEmpty()) }, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (offered != null) "$newLabel “$offered”" else newLabel)
        }
    }
}

/**
 * The Place card: Location and Area rows that open [PickerSheet]s, with "New location" and "New area" dialogs.
 * [areaChoice] follows [LocationStore.Device.areaChoice] (null = the ESPHome area, [AREA_NONE], or an area id) and is
 * reset when the location changes. [espArea] is the area the device's ESPHome config reports (null while unknown);
 * [createdWhen] finishes "created when you …" for an ESPHome area the location does not have yet.
 */
@Composable
fun PlaceCard(
    locations: List<Pair<String, String>>, locationId: String?, areaChoice: String?, onChange: (locationId: String?, areaChoice: String?) -> Unit,
    areas: List<Area>, espArea: String?, createdWhen: String,
    onCreateArea: (locationId: String, name: String) -> Area?, onCreateLocation: (name: String) -> String?,
    suggestedAreas: (locationId: String) -> List<Area>,
) {
    val searchFrom = LocalDeviceSettings.current.searchFrom
    var picking by remember { mutableStateOf<String?>(null) } // "location" or "area"
    var creating by remember { mutableStateOf<Pair<String, String>?>(null) } // ("location" | "area", initial name)
    val location = locationId
    val locationName = locations.firstOrNull { it.first == location }?.second

    /** What "Same as the device" means right now. */
    val reported = when {
        espArea == null -> "known once it connects"
        espArea.isBlank() -> "no area in its ESPHome config"
        location != null && Areas.matching(areas, location, espArea) == null -> "“${espArea.trim()}”, created when you $createdWhen"
        else -> "“${espArea.trim()}”"
    }
    val areaSummary = when {
        location == null -> "Choose a location first"
        areaChoice == null -> "Same as the device · $reported"
        areaChoice == AREA_NONE -> "No area"
        else -> areas.firstOrNull { it.id == areaChoice && it.locationId == location }?.name ?: "Same as the device · $reported"
    }

    AppCard {
        AppListRow("Location", locationName ?: "No location", leading = { CircleIcon(Icons.Default.Place, PlaceIconColor) }, onClick = { picking = "location" }, chevron = true)
        RowDivider()
        AppListRow("Area", areaSummary, leading = { CircleIcon(Icons.Default.Weekend, PlaceIconColor) }, onClick = if (location != null) { { picking = "area" } } else null, chevron = location != null)
    }

    when (picking) {
        "location" -> PickerSheet(
            title = "Location",
            top = listOf(PickerItem(NO_LOCATION, "No location")), items = locations.map { (id, n) -> PickerItem(id, n) }, bottom = emptyList(),
            suggested = emptyList(), selected = location ?: NO_LOCATION, searchFrom = searchFrom, searchHint = "Search locations",
            allHeading = "All locations", newLabel = "New location", onNew = { picking = null; creating = "location" to it },
            onPick = { k -> val id = k.takeIf { it != NO_LOCATION }; if (id != locationId) onChange(id, null); picking = null },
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
                selected = areaChoice ?: SAME_AS_DEVICE, searchFrom = searchFrom, searchHint = "Search areas",
                allHeading = "All areas", newLabel = "New area", onNew = { picking = null; creating = "area" to it },
                onPick = { k -> onChange(location, k.takeIf { it != SAME_AS_DEVICE }); picking = null },
                onDismiss = { picking = null },
            )
        }
    }
    creating?.let { (kind, initialName) ->
        if (kind == "area" && location != null) RenameDialog("New area", initialName, confirm = "Create", error = { Areas.nameError(areas, location, it) }, onDismiss = { creating = null }) { n ->
            onCreateArea(location, n)?.let { onChange(location, it.id) }; creating = null
        }
        if (kind == "location") RenameDialog("New location", initialName, confirm = "Create",
            error = { n -> "A location with this name already exists".takeIf { locations.any { Areas.normalize(it.second) == Areas.normalize(n) } } },
            onDismiss = { creating = null }) { n ->
            onCreateLocation(n)?.let { id -> onChange(id, null) }; creating = null
        }
    }
}

/** The connection type row of a Connection card; opens [ConnectionTypeDialog]. */
@Composable
fun ConnectionTypeRow(title: String, summary: String, encrypted: Boolean, onClick: () -> Unit) =
    AppListRow(title, summary, leading = { CircleIcon(if (encrypted) Icons.Default.Lock else Icons.Default.LockOpen, ConnectionIconColor) }, onClick = onClick, chevron = true)

/** A radio list dialog: [options] are (key, label, description or null), in the order shown; picking one closes it. */
@Composable
fun RadioListDialog(title: String, options: List<Triple<String, String, String?>>, selected: String?, onPick: (String) -> Unit, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) { // insets: inside an AlertDialog
            options.forEach { (key, label, description) -> RadioRow(selected == key, label, description, horizontal = 0.dp) { onPick(key) } }
        }
    },
    confirmButton = {},
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
)

/** A radio list of connection types: [options] are (key, label, description), in the order shown. */
@Composable
fun ConnectionTypeDialog(options: List<Triple<String, String, String>>, selected: String?, onPick: (String) -> Unit, onDismiss: () -> Unit) =
    RadioListDialog("Connection type", options, selected, onPick, onDismiss)

/**
 * The Address card. With [follow] non-null it starts with the "Follow the device's address" switch, which disables
 * the address field ([hostEnabled]/[portEnabled] say what stays editable). [extra] adds rows at the end.
 */
@Composable
fun AddressCard(
    follow: Boolean?, onFollow: (Boolean) -> Unit, host: String, onHost: (String) -> Unit, port: String, onPort: (String) -> Unit,
    hostLabel: String = "Address", hostEnabled: Boolean = true, portEnabled: Boolean = true,
    extra: @Composable ColumnScope.() -> Unit = {},
) = AppCard {
    if (follow != null) AppListRow(
        "Follow the device's address", "Update it automatically when the device moves",
        leading = { CircleIcon(Icons.Default.Sync, ConnectionIconColor) }, onClick = { onFollow(!follow) },
    ) { Switch(checked = follow, onCheckedChange = onFollow, modifier = Modifier.padding(end = 8.dp)) }
    Row(Modifier.padding(start = CardPadding, end = CardPadding, top = if (follow == null) CardPadding else 4.dp, bottom = CardPadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(host, onHost, label = { Text(hostLabel) }, singleLine = true, enabled = hostEnabled, modifier = Modifier.weight(1f))
        OutlinedTextField(port, { onPort(it.filter(Char::isDigit)) }, label = { Text("Port") }, singleLine = true, enabled = portEnabled,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.width(96.dp))
    }
    extra()
}

/** Where a Test connection stands: only success or failure is shown, never what the device reported. */
sealed interface TestState {
    data object Idle : TestState
    data object Testing : TestState
    data object Passed : TestState
    /** [kind] is null when the test could not start (the settings are incomplete). */
    data class Failed(val kind: ProbeFailure?) : TestState
}

/**
 * Add device's Test connection button: outlined, then "Testing…", then the result word in its status colour
 * ("Works", or "Failed · wrong key"); tapping it again tests again.
 */
@Composable
fun TestConnectionButton(state: TestState, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val status = when (state) { TestState.Passed -> LocalAppColors.current.online; is TestState.Failed -> MaterialTheme.colorScheme.error; else -> null }
    OutlinedButton(
        onClick = { if (state != TestState.Testing) onClick() }, enabled = enabled, modifier = modifier.fillMaxWidth(),
        colors = testButtonColors(status), border = testButtonBorder(status, enabled),
    ) {
        when (state) {
            TestState.Idle -> Text("Test connection")
            TestState.Testing -> {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
                Spacer(Modifier.width(8.dp)); Text("Testing…")
            }
            TestState.Passed -> Text("Works")
            is TestState.Failed -> Text(state.kind?.let { "Failed · ${probeShortReason(it)}" } ?: "Failed")
        }
    }
}

/**
 * Edit device's Test connection: an action card built like Remove device, in the primary colour. The result sits at
 * the end of the row; a failure adds its reason on a line under the whole row.
 */
@Composable
fun TestConnectionCard(state: TestState, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) = AppCard(modifier) {
    val primary = MaterialTheme.colorScheme.primary
    AppListRow("Test connection", null, leading = { CircleIcon(Icons.Default.NetworkCheck, primary) },
        onClick = if (enabled && state != TestState.Testing) onClick else null, titleColor = primary) {
        when (state) {
            TestState.Idle -> Unit
            TestState.Testing -> CircularProgressIndicator(Modifier.padding(end = 8.dp).size(20.dp), strokeWidth = 2.dp)
            TestState.Passed -> Text("Works", style = MaterialTheme.typography.labelLarge, color = LocalAppColors.current.online, modifier = Modifier.padding(end = 8.dp))
            is TestState.Failed -> Text("Failed", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(end = 8.dp))
        }
    }
    (state as? TestState.Failed)?.kind?.let {
        Text(probeReason(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = CardPadding, end = CardPadding, bottom = 14.dp))
    }
}
