package com.example.esphomecontroller

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Memory
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.esphomecontroller.api.*
import java.util.UUID

fun connectionSummary(session: ControlSession?, setupError: String?, lastSeen: Long? = null, now: Long = System.currentTimeMillis()): String = setupError ?: when (session?.connection) {
    null, ConnectionState.Connecting -> "Connecting…"
    is ConnectionState.Connected -> "Connected"
    is ConnectionState.Failed -> "Offline" + (lastSeen?.let { " · last seen ${relativeTime(it, now)}" } ?: "")
}

/** "Location · Area", leaving out whichever is unknown; null when neither is. */
fun placeLine(locationName: String?, area: String?): String? =
    listOfNotNull(locationName?.takeIf { it.isNotBlank() }, area?.takeIf { it.isNotBlank() }).joinToString(" · ").ifEmpty { null }

/** A device's "Location · Area", using its app area (see [Areas]). */
fun devicePlace(store: LocationStore, manager: ConnectionManager, device: LocationStore.Device): String? =
    placeLine(store.locationName(device.locationId), store.areaOf(device, manager.details(device.id)?.area)?.name)

fun deviceCount(n: Int) = if (n == 1) "1 device" else "$n devices"

/** "just now", "5 min ago", "3 h ago", "2 d ago". */
fun relativeTime(then: Long, now: Long): String {
    val seconds = ((now - then) / 1000).coerceAtLeast(0)
    return when {
        seconds < 60 -> "just now"
        seconds < 3600 -> "${seconds / 60} min ago"
        seconds < 86_400 -> "${seconds / 3600} h ago"
        else -> "${seconds / 86_400} d ago"
    }
}

/** A device whose connection dropped and is being retried; setup problems are shown separately. */
val ControlSession?.isOffline: Boolean get() = (this?.connection as? ConnectionState.Failed)?.needsSetup == false

private fun securityLabel(device: LocationStore.Device): String = when (device.mode) {
    "plain" -> "Unencrypted"; "encrypted" -> "Encrypted"; "web" -> "HTTP, no login"; "web_auth" -> "HTTP with login"; else -> "Not configured"
}

/** A device's icon: a bulb when it has lights, otherwise a generic board. */
fun deviceIcon(entities: List<Entity>): ImageVector = if (entities.any { it.platform is Platform.Light }) Icons.Default.Lightbulb else Icons.Default.Memory

/**
 * Device icon on the primary container, with a connection badge on its corner: the palette's online green when
 * connected, muted otherwise. [ring] is the colour around the badge (the card or sheet behind the avatar).
 */
@Composable
fun DeviceAvatar(icon: ImageVector, connected: Boolean, size: Dp = ListIconSize, ring: Color = LocalAppColors.current.card) {
    val palette = LocalAppColors.current
    Box(Modifier.size(size)) {
        Box(Modifier.fillMaxSize().background(palette.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = palette.onPrimaryContainer, modifier = Modifier.size(size * 0.58f))
        }
        Box(Modifier.align(Alignment.BottomEnd).offset(2.dp, 2.dp).size(13.dp).background(ring, CircleShape).padding(2.dp)
            .background(if (connected) palette.online else palette.powerOffIcon, CircleShape))
    }
}

/** Gap between the parts of a centred empty state (icon, text, button); twice [PageGap], fixed like the other layout tokens. */
private val HeroGap = PageGap * 2

/** The Devices tab before anything is added: what the app does, one Add device button and what discovery has already found. */
@Composable
private fun EmptyDevices(foundNew: Int, onAdd: () -> Unit, compact: Boolean, modifier: Modifier = Modifier) {
    val gap = if (compact) PageGap else HeroGap
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(if (compact) 64.dp else 96.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Memory, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(if (compact) 32.dp else 48.dp))
        }
        Spacer(Modifier.height(gap))
        Text("No devices yet", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(GroupGap))
        Text("Add your ESPHome devices to see and control them here. The app talks to them directly on your Wi-Fi, without a hub or cloud.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = if (compact) 560.dp else 360.dp))
        Spacer(Modifier.height(gap))
        Button(onClick = onAdd, modifier = Modifier.widthIn(min = 200.dp)) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Add device")
        }
        if (foundNew > 0) {
            Spacer(Modifier.height(PageGap))
            Text(if (foundNew == 1) "1 device found on this Wi-Fi" else "$foundNew devices found on this Wi-Fi",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceListScreen(store: LocationStore, manager: ConnectionManager, foundNew: Int, onOpen: (String) -> Unit, onAdd: () -> Unit) {
    ScreenHeader("Devices", subtitle = if (store.devices.isEmpty()) "No devices" else deviceCount(store.devices.size)) {
        IconButton(onClick = onAdd) { Icon(Icons.Default.Add, contentDescription = "Add device") }
    }
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    // Always available: retries every offline device with a fresh round of tries and scans for new devices and moved addresses.
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = {
        refreshing = true; manager.reconnectNow(store.devices.map { it.id }, scan = true)
        scope.launch { delay(1200); refreshing = false }
    }) {
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(PageGap), contentPadding = pageContentPadding()) {
        // Tall windows: centred in the space a list would use, a little above the middle.
        // Short windows (a phone in landscape) get a smaller version at its own height, so the button always fits.
        if (store.devices.isEmpty()) item {
            val compact = LocalConfiguration.current.screenHeightDp < 560
            EmptyDevices(foundNew, onAdd, compact, if (compact) Modifier.padding(top = GroupGap) else Modifier.fillParentMaxHeight(0.8f))
        }
        // Settings › Devices › Devices tab: one list, by location, or by location and area (the default).
        val grouping = store.deviceUi.grouping
        val groups = if (grouping == DeviceGrouping.NONE) listOf(DeviceGroup(null, "", listOf(DeviceGroup.Subgroup(null, store.devices))))
            else Areas.group(store.devices, store.locations, { store.areaOf(it, manager.details(it.id)?.area) }, byArea = grouping == DeviceGrouping.AREA)
        groups.forEachIndexed { gi, group ->
            if (group.title.isNotEmpty()) item(key = "location:${group.locationId}") {
                PageSectionTitle(group.title, if (gi > 0) Modifier.padding(top = GroupGap) else Modifier)
            }
            group.subgroups.forEachIndexed { si, sub ->
                sub.title?.let { title -> item(key = "area:${group.locationId}:$si") { PageSubTitle(title, if (si > 0) Modifier.padding(top = GroupGap) else Modifier) } }
                items(sub.devices, key = { it.id }) { d ->
                    val session = manager.sessions[d.id]
                    val setupError = manager.setupErrors[d.id]
                    // Headings already say where a device is; rows repeat only what they do not.
                    val place = when (grouping) {
                        DeviceGrouping.NONE -> devicePlace(store, manager, d)
                        DeviceGrouping.LOCATION -> store.areaOf(d, manager.details(d.id)?.area)?.name
                        DeviceGrouping.AREA -> null
                    }
                    Card(Modifier.fillMaxWidth(), shape = AppCardShape, colors = appCardColors(), elevation = appCardElevation(), border = appCardBorder()) {
                        AppListRow(
                            d.name, listOfNotNull(place, connectionSummary(session, setupError, manager.lastSeen(d.id))).joinToString(" · "),
                            leading = { DeviceAvatar(deviceIcon(manager.entities(d.id)), session.isConnected) },
                            summaryHighlight = "Connected" to LocalAppColors.current.online,
                            onClick = { onOpen(d.id) }, chevron = true, summaryIsError = setupError != null,
                        )
                    }
                }
            }
        }
        if (store.devices.any { manager.hasGivenUp(it.id) }) item {
            Text("Some devices could not be reached and are no longer retried. Pull down to try again.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    }
}

@Composable
fun DeviceDetailScreen(store: LocationStore, manager: ConnectionManager, device: LocationStore.Device, onBack: () -> Unit, onEdit: () -> Unit) {
    val session = manager.sessions[device.id]
    var showLogs by remember(device.id) { mutableStateOf(false) }
    var infoOpen by rememberSaveable(device.id) { mutableStateOf(false) }
    if (showLogs) { DeviceLogs(device, session, store.logs, onRedactChange = { store.changeLogs(store.logs.copy(redactOnShare = it)) }, onBack = { showLogs = false }); return }
    val live = session?.entities.orEmpty()
    val entities = manager.entities(device.id)
    val details = manager.details(device.id)
    val setupError = manager.setupErrors[device.id]
    val place = devicePlace(store, manager, device)
    ScreenHeader(
        device.name, subtitle = listOfNotNull(place, connectionSummary(session, setupError)).joinToString(" · "), subtitleIsError = setupError != null,
        navigation = HeaderNavigation.back("Back to devices", onBack),
    ) {
        IconButton(onClick = { showLogs = true }) { Icon(Icons.AutoMirrored.Filled.Article, contentDescription = "Device logs") }
        IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, contentDescription = "Edit device") }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(PageGap), contentPadding = pageContentPadding()) {
        item {
            Card(Modifier.fillMaxWidth(), shape = AppCardShape, colors = appCardColors(), elevation = appCardElevation(), border = appCardBorder()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    DeviceAvatar(deviceIcon(entities), session.isConnected, 54.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(device.name, style = MaterialTheme.typography.titleLarge)
                        place?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Text(connectionSummary(session, setupError, manager.lastSeen(device.id)), style = MaterialTheme.typography.bodyMedium,
                            color = if (setupError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth(), shape = AppCardShape, colors = appCardColors(), elevation = appCardElevation(), border = appCardBorder()) {
                Row(Modifier.fillMaxWidth().clickable { infoOpen = !infoOpen }.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Device information", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Icon(Icons.Default.ExpandMore, contentDescription = if (infoOpen) "Hide" else "Show", modifier = Modifier.rotate(if (infoOpen) 180f else 0f))
                }
                if (infoOpen) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    deviceFacts(device, details, store.areaOf(device, details?.area)?.name).forEach { (label, value) ->
                        Row {
                            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.4f))
                            Text(value, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End, modifier = Modifier.weight(0.6f))
                        }
                    }
                }
            }
        }
        if (entities.isEmpty()) item { Text(if (session.isConnected) "Waiting for device states…" else "—") }
        entitySection("Controls and sensors", entities.filter { it.category == EntityCategory.NONE }, session, live)
        // Settings › Devices can leave these out of the device page.
        if (store.deviceUi.showConfig) entitySection("Configuration", entities.filter { it.category == EntityCategory.CONFIG }, session, live)
        if (store.deviceUi.showDiagnostic) entitySection("Diagnostic", entities.filter { it.category == EntityCategory.DIAGNOSTIC }, session, live)
    }
}

/** Static device information: connection settings and what the firmware reports, no live status. */
private fun deviceFacts(device: LocationStore.Device, details: DeviceDetails?, area: String?): List<Pair<String, String>> =
    // The device's own names first, so a device renamed in the app can still be matched to its firmware.
    listOf("ESPHome name" to details?.name, "Friendly name" to details?.friendlyName).mapNotNull { (k, v) -> v?.takeIf { it.isNotBlank() }?.let { k to it } } + listOf(
        "Address" to device.address,
        "Interface" to if (device.isWeb) "Web server" else "Native API",
        "Security" to securityLabel(device),
    ) + listOf("Area" to area, "ESPHome area" to details?.area, "Model" to details?.model, "Manufacturer" to details?.manufacturer, "ESPHome" to details?.esphomeVersion, "Project name" to details?.projectName, "Project version" to details?.projectVersion)
        .mapNotNull { (k, v) -> v?.takeIf { it.isNotBlank() }?.let { k to it } }

/** Live device logs for the current connection; kept in memory only, never saved or shared. */
private fun LazyListScope.entitySection(title: String, entities: List<Entity>, session: ControlSession?, live: List<Entity>) {
    if (entities.isEmpty()) return
    item(key = "header:$title") {
        PageSectionTitle(title, Modifier.padding(top = GroupGap))
    }
    // One card per section, rows separated by dividers.
    item(key = "group:$title") {
        Card(Modifier.fillMaxWidth(), shape = AppCardShape, colors = appCardColors(), elevation = appCardElevation(), border = appCardBorder()) {
            entities.forEachIndexed { i, entity ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                EntityControls(entity, session, live.firstOrNull { sameEntity(it, entity) }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
        }
    }
}
