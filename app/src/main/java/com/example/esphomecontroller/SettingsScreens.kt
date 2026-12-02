package com.example.esphomecontroller

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.example.esphomecontroller.api.ChartColor
import com.example.esphomecontroller.api.ChartLine
import com.example.esphomecontroller.api.ChartSettings
import com.example.esphomecontroller.api.LogSettings
import com.example.esphomecontroller.api.LogLevel
import com.example.esphomecontroller.api.isConnected
import kotlin.math.roundToInt

/** The pages under Settings; null is the top-level list. */
enum class SettingsPage { DASHBOARDS, LOCATIONS, DEVICES, CONNECTIONS, APPEARANCE, CHART, LOGS, ABOUT }

// Category icon colours from the palette (tonal circles, see CircleIcon), like Android's system settings.
private val DashboardsColor: Color @Composable get() = LocalAppColors.current.settingsIcons[0]
private val LocationsColor: Color @Composable get() = LocalAppColors.current.settingsIcons[1]
private val AppearanceColor: Color @Composable get() = LocalAppColors.current.settingsIcons[2]
private val ChartColorAccent: Color @Composable get() = LocalAppColors.current.settingsIcons[3]
private val AboutColor: Color @Composable get() = LocalAppColors.current.settingsIcons[4]
private val LogsColor: Color @Composable get() = LocalAppColors.current.settingsIcons[1]
private val ConnectionsColor: Color @Composable get() = LocalAppColors.current.settingsIcons[0]
private val DevicesColor: Color @Composable get() = LocalAppColors.current.settingsIcons[2]

private const val SourceRepoUrl = "https://github.com/railadeividas/esphome-controller"

@Composable
fun SettingsScreen(
    store: LocationStore, dashboards: DashboardStore, manager: ConnectionManager, page: SettingsPage?, onOpen: (SettingsPage?) -> Unit,
    onEditDevice: (LocationStore.Device) -> Unit,
    openLocation: String?, onOpenLocation: (String?) -> Unit,
) {
    val back = { onOpen(null) }
    when (page) {
        null -> SettingsHome(store, dashboards, onOpen)
        SettingsPage.DASHBOARDS -> DashboardsSettings(store, dashboards, manager, back)
        SettingsPage.LOCATIONS -> LocationsSettings(store, manager, back, onEditDevice, openLocation, onOpenLocation)
        SettingsPage.DEVICES -> DevicesSettingsPage(store, back)
        SettingsPage.CONNECTIONS -> ConnectionsSettingsPage(store, back)
        SettingsPage.APPEARANCE -> AppearanceSettings(store, back)
        SettingsPage.CHART -> ChartSettingsPage(store, back)
        SettingsPage.LOGS -> LogsSettingsPage(store, back)
        SettingsPage.ABOUT -> AboutSettings(back)
    }
}

@Composable
private fun SettingsHome(store: LocationStore, dashboards: DashboardStore, onOpen: (SettingsPage) -> Unit) {
    ScreenHeader("Settings")
    SettingsList {
        item {
            SettingsGroup {
                SettingsRow(Icons.Default.Dashboard, DashboardsColor, "Dashboards", null, onClick = { onOpen(SettingsPage.DASHBOARDS) }, chevron = true)
                SettingsDivider()
                SettingsRow(Icons.Default.Place, LocationsColor, "Locations", null, onClick = { onOpen(SettingsPage.LOCATIONS) }, chevron = true)
                SettingsDivider()
                SettingsRow(Icons.Default.Memory, DevicesColor, "Devices", null, onClick = { onOpen(SettingsPage.DEVICES) }, chevron = true)
                SettingsDivider()
                SettingsRow(Icons.Default.Wifi, ConnectionsColor, "Connections", null, onClick = { onOpen(SettingsPage.CONNECTIONS) }, chevron = true)
            }
        }
        item {
            SettingsGroup {
                SettingsRow(Icons.Default.Palette, AppearanceColor, "Appearance", null, onClick = { onOpen(SettingsPage.APPEARANCE) }, chevron = true)
                SettingsDivider()
                SettingsRow(Icons.AutoMirrored.Filled.ShowChart, ChartColorAccent, "Chart", null, onClick = { onOpen(SettingsPage.CHART) }, chevron = true)
                SettingsDivider()
                SettingsRow(Icons.AutoMirrored.Filled.Article, LogsColor, "Logs", null, onClick = { onOpen(SettingsPage.LOGS) }, chevron = true)
            }
        }
        item {
            SettingsGroup {
                SettingsRow(Icons.Default.Info, AboutColor, "About", "Version ${appVersion()}", onClick = { onOpen(SettingsPage.ABOUT) }, chevron = true)
            }
        }
    }
}

@Composable
private fun DashboardsSettings(store: LocationStore, dashboards: DashboardStore, manager: ConnectionManager, onBack: () -> Unit) {
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Dashboard?>(null) }
    var deleting by remember { mutableStateOf<Dashboard?>(null) }
    ScreenHeader("Dashboards", subtitle = count(dashboards.dashboards.size, "dashboard"), navigation = HeaderNavigation.back("Back to settings", onBack))
    SettingsList {
        item { SettingsNote("The default dashboard opens on the Dashboard tab. Switch dashboards from its title.") }
        item {
            SettingsGroup {
                dashboards.dashboards.forEachIndexed { i, d ->
                    if (i > 0) SettingsDivider()
                    val isDefault = d.id == dashboards.defaultId
                    SettingsRow(
                        if (isDefault) Icons.Default.Star else Icons.Outlined.StarOutline, DashboardsColor, d.name,
                        listOfNotNull("Default".takeIf { isDefault }, count(d.sections.size, "section")).joinToString(" · "),
                        onClick = { renaming = d },
                    ) {
                        RowMenu { close ->
                            if (!isDefault) DropdownMenuItem(text = { Text("Make default") }, leadingIcon = { Icon(Icons.Default.Star, null) }, onClick = { close(); dashboards.setDefault(d.id) })
                            DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { close(); renaming = d })
                            if (i > 0) DropdownMenuItem(text = { Text("Move up") }, leadingIcon = { Icon(Icons.Default.KeyboardArrowUp, null) }, onClick = { close(); dashboards.moveDashboard(d.id, -1) })
                            if (i < dashboards.dashboards.lastIndex) DropdownMenuItem(text = { Text("Move down") }, leadingIcon = { Icon(Icons.Default.KeyboardArrowDown, null) }, onClick = { close(); dashboards.moveDashboard(d.id, 1) })
                            if (dashboards.dashboards.size > 1) DropdownMenuItem(text = { Text("Delete") }, leadingIcon = { Icon(Icons.Default.Delete, null) }, onClick = { close(); deleting = d })
                        }
                    }
                }
            }
        }
        item { SettingsGroup { SettingsRow(Icons.Default.Add, DashboardsColor, "New dashboard", "Start empty or from a template", onClick = { creating = true }) } }
    }
    if (creating) NewDashboardDialog(store, onDismiss = { creating = false }) { name, template ->
        creating = false
        dashboards.create(name, template, store, { manager.entities(it) }) { id -> store.devices.firstOrNull { it.id == id }?.let { d -> store.areaOf(d, manager.details(id)?.area)?.name } }
    }
    renaming?.let { d -> RenameDialog("Rename dashboard", d.name, onDismiss = { renaming = null }) { dashboards.rename(d.id, it); renaming = null } }
    deleting?.let { d ->
        ConfirmDialog("Delete dashboard?", "\"${d.name}\" and its sections will be deleted. Devices are not affected.", "Delete", onDismiss = { deleting = null }) { dashboards.delete(d.id); deleting = null }
    }
}

@Composable
private fun LocationsSettings(
    store: LocationStore, manager: ConnectionManager, onBack: () -> Unit, onEditDevice: (LocationStore.Device) -> Unit,
    openId: String?, onOpenLocation: (String?) -> Unit,
) {
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<LocationStore.Location?>(null) }
    var deleting by remember { mutableStateOf<LocationStore.Location?>(null) }
    val open = store.locations.firstOrNull { it.id == openId }
    if (open != null) {
        BackHandler { onOpenLocation(null) }
        LocationPage(store, manager, open, onBack = { onOpenLocation(null) }, onEditDevice = onEditDevice, onRename = { renaming = open }, onDelete = { deleting = open })
    } else {
    ScreenHeader("Locations", subtitle = count(store.locations.size, "location"), navigation = HeaderNavigation.back("Back to settings", onBack))
    SettingsList {
        item { SettingsNote("Locations organise devices, and each has its own areas. New devices have no location; set one when you edit a device.") }
        item {
            SettingsGroup {
                store.locations.forEachIndexed { i, l ->
                    if (i > 0) SettingsDivider()
                    SettingsRow(Icons.Default.Place, LocationsColor, l.name, "${count(store.areasOf(l.id).size, "area")} · ${deviceCount(l.devices.size)}",
                        onClick = { onOpenLocation(l.id) }, chevron = true) {
                        RowMenu { close ->
                            DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { close(); renaming = l })
                            if (store.locations.size > 1) DropdownMenuItem(text = { Text("Delete") }, leadingIcon = { Icon(Icons.Default.Delete, null) }, onClick = { close(); deleting = l })
                        }
                    }
                }
            }
        }
        item { SettingsGroup { SettingsRow(Icons.Default.Add, LocationsColor, "New location", null, onClick = { creating = true }) } }
    }
    }
    if (creating) RenameDialog("New location", "", confirm = "Create", onDismiss = { creating = false }) { store.addLocation(it); creating = false }
    renaming?.let { l -> RenameDialog("Rename location", l.name, onDismiss = { renaming = null }) { store.renameLocation(l.id, it); renaming = null } }
    deleting?.let { l ->
        ConfirmDialog("Delete location?", "\"${l.name}\" and its areas will be deleted. Its ${deviceCount(l.devices.size)} stay in the app without a location.", "Delete", onDismiss = { deleting = null }) {
            store.deleteLocation(l.id); deleting = null; if (openId == l.id) onOpenLocation(null)
        }
    }
}

/** One location: its areas (expand to see their devices; rename, delete when empty, new) and the devices in no area. */
@Composable
private fun LocationPage(
    store: LocationStore, manager: ConnectionManager, location: LocationStore.Location, onBack: () -> Unit,
    onEditDevice: (LocationStore.Device) -> Unit, onRename: () -> Unit, onDelete: () -> Unit,
) {
    val espArea: (String) -> String? = { manager.details(it)?.area }
    val areas = store.areasOf(location.id)
    var expanded by remember(location.id) { mutableStateOf(setOf<String>()) }
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Area?>(null) }
    var deleting by remember { mutableStateOf<Area?>(null) }
    ScreenHeader(location.name, subtitle = "${count(areas.size, "area")} · ${deviceCount(location.devices.size)}", navigation = HeaderNavigation.back("Back to locations", onBack)) {
        RowMenu { close ->
            DropdownMenuItem(text = { Text("Rename location") }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { close(); onRename() })
            if (store.locations.size > 1) DropdownMenuItem(text = { Text("Delete location") }, leadingIcon = { Icon(Icons.Default.Delete, null) }, onClick = { close(); onDelete() })
        }
    }
    SettingsList {
        item { PageSectionTitle("Areas") }
        item {
            SettingsGroup {
                areas.forEachIndexed { i, a ->
                    if (i > 0) SettingsDivider()
                    val members = Areas.members(a, store.devices, store.areas, espArea)
                    val isOpen = a.id in expanded
                    SettingsRow(Icons.Default.Weekend, LocationsColor, a.name, listOfNotNull(deviceCount(members.size), "from ESPHome".takeIf { a.automatic }).joinToString(" · "),
                        onClick = { expanded = if (isOpen) expanded - a.id else expanded + a.id }) {
                        Icon(Icons.Default.ExpandMore, contentDescription = if (isOpen) "Hide devices" else "Show devices", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.rotate(if (isOpen) 180f else 0f))
                        RowMenu { close ->
                            DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { close(); renaming = a })
                            DropdownMenuItem(text = { Text("Delete") }, leadingIcon = { Icon(Icons.Default.Delete, null) }, onClick = { close(); deleting = a })
                        }
                    }
                    if (isOpen) Text(
                        if (members.isEmpty()) "No devices yet. Choose this area in Edit device." else members.joinToString(", ") { it.name },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = ListTextInset, end = 16.dp, bottom = 12.dp),
                    )
                }
                if (areas.isNotEmpty()) SettingsDivider()
                SettingsRow(Icons.Default.Add, LocationsColor, "New area", null, onClick = { creating = true })
            }
        }
        if (areas.isEmpty()) item { SettingsNote("Areas appear here when a device in ${location.name} reports one in its ESPHome configuration. You can also add your own.") }
        val noArea = location.devices.filter { store.areaOf(it, espArea(it.id)) == null }
        if (noArea.isNotEmpty()) {
            item { PageSectionTitle("No area", Modifier.padding(top = GroupGap)) }
            item {
                SettingsGroup {
                    noArea.forEachIndexed { i, d ->
                        if (i > 0) SettingsDivider()
                        AppListRow(d.name, Areas.noAreaReason(d, espArea(d.id)), leading = { DeviceAvatar(deviceIcon(manager.entities(d.id)), manager.sessions[d.id].isConnected) },
                            onClick = { onEditDevice(d) }, chevron = true)
                    }
                }
            }
        }
    }
    if (creating) RenameDialog("New area", "", confirm = "Create", error = { Areas.nameError(store.areas, location.id, it) }, onDismiss = { creating = false }) {
        store.addArea(location.id, it); creating = false
    }
    renaming?.let { a ->
        RenameDialog("Rename area", a.name, error = { Areas.nameError(store.areas, location.id, it, exceptId = a.id) }, onDismiss = { renaming = null }) { store.renameArea(a.id, it); renaming = null }
    }
    deleting?.let { a ->
        val members = Areas.members(a, store.devices, store.areas, espArea)
        if (members.isNotEmpty()) AlertDialog(
            onDismissRequest = { deleting = null }, title = { Text("Can't delete “${a.name}”") },
            text = { Text("Move its ${deviceCount(members.size)} to another area first (Edit device › Area).") },
            confirmButton = { TextButton(onClick = { deleting = null }) { Text("OK") } },
        ) else ConfirmDialog(
            "Delete area?", "“${a.name}” has no devices." + if (a.automatic) " It comes back if a device in ${location.name} reports it in its ESPHome configuration." else "",
            "Delete", onDismiss = { deleting = null },
        ) { store.deleteArea(a.id, espArea); deleting = null }
    }
}

@Composable
private fun AppearanceSettings(store: LocationStore, onBack: () -> Unit) {
    ScreenHeader("Appearance", navigation = HeaderNavigation.back("Back to settings", onBack))
    var choosingStart by remember { mutableStateOf(false) }
    if (choosingStart) ChoiceDialog("Open on", StartPage.entries.map { it to it.label }, store.startPage, { choosingStart = false }) { store.changeStartPage(it) }
    SettingsList {
        item { PageSectionTitle("Theme") }
        item {
            SettingsGroup {
                LocationStore.THEMES.forEachIndexed { i, value ->
                    if (i > 0) SettingsDivider()
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = store.theme == value, role = Role.RadioButton, onClick = { store.changeTheme(value) }).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(if (value == "system") "System default" else themeLabel(value), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        RadioButton(selected = store.theme == value, onClick = null)
                    }
                }
            }
        }
        item { PageSectionTitle("Colour style", Modifier.padding(top = GroupGap)) }
        item {
            SettingsGroup {
                AppStyle.entries.forEachIndexed { i, style ->
                    if (i > 0) SettingsDivider()
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = store.style == style, role = Role.RadioButton, onClick = { store.changeStyle(style) }).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StyleDots(style)
                        Spacer(Modifier.width(16.dp))
                        Text(style.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        RadioButton(selected = store.style == style, onClick = null)
                    }
                }
            }
        }
        item {
            SettingsGroup {
                SettingsRow(Icons.Default.Contrast, AppearanceColor, "Pure black background", "Black page and navigation in the dark theme, for OLED screens", onClick = { store.changePureBlack(!store.pureBlack) }) {
                    Switch(checked = store.pureBlack, onCheckedChange = { store.changePureBlack(it) })
                }
            }
        }
        item { PageSectionTitle("Navigation", Modifier.padding(top = GroupGap)) }
        item {
            SettingsGroup {
                SettingsRow(Icons.Default.Title, AppearanceColor, "Navigation labels", "Show text under the bottom navigation icons", onClick = { store.changeNavLabels(!store.navLabels) }) {
                    Switch(checked = store.navLabels, onCheckedChange = { store.changeNavLabels(it) })
                }
                SettingsDivider()
                SettingsRow(Icons.Default.Home, AppearanceColor, "Open on", store.startPage.label, onClick = { choosingStart = true }, chevron = true)
            }
        }
        item { PageSectionTitle("Screen", Modifier.padding(top = GroupGap)) }
        item {
            SettingsGroup {
                SettingsRow(Icons.Default.LightMode, AppearanceColor, "Keep screen on", "While the app is open, for example on a wall-mounted tablet", onClick = { store.changeKeepScreenOn(!store.keepScreenOn) }) {
                    Switch(checked = store.keepScreenOn, onCheckedChange = { store.changeKeepScreenOn(it) })
                }
            }
        }
    }
}

@Composable
private fun ChartSettingsPage(store: LocationStore, onBack: () -> Unit) {
    ScreenHeader("Chart", navigation = HeaderNavigation.back("Back to settings", onBack))
    val c = store.chart
    fun set(value: ChartSettings) = store.changeChart(value)
    var choosing by remember { mutableStateOf<String?>(null) }
    SettingsList {
        item { SettingsNote("A live chart of a sensor's values, or a binary sensor's on/off timeline, shows in its controls, opened from a dashboard. Values are collected while the controls are open and are never saved.") }
        item { PageSectionTitle("Line", Modifier.padding(top = GroupGap)) }
        item {
            SettingsGroup {
                SettingsRow(Icons.AutoMirrored.Filled.ShowChart, ChartColorAccent, "Line", c.line.label, onClick = { choosing = "line" }, chevron = true)
                SettingsDivider()
                SettingsRow(Icons.Default.Palette, ChartColorAccent, "Colour", c.color.label, onClick = { choosing = "color" }, chevron = true)
                SettingsDivider()
                SettingsRow(Icons.Default.Height, ChartColorAccent, "Height", "${c.heightDp} dp")
                Slider(
                    value = c.heightDp.toFloat(), onValueChange = { set(c.copy(heightDp = it.roundToInt())) },
                    valueRange = ChartSettings.MIN_HEIGHT.toFloat()..ChartSettings.MAX_HEIGHT.toFloat(),
                    steps = (ChartSettings.MAX_HEIGHT - ChartSettings.MIN_HEIGHT) / ChartSettings.HEIGHT_STEP - 1,
                    modifier = Modifier.padding(start = ListTextInset, end = 16.dp, bottom = 8.dp),
                )
                SettingsDivider()
                ChartSwitch(Icons.Default.FormatColorFill, "Area fill", "Fade colour under the line", c.fill) { set(c.copy(fill = it)) }
            }
        }
        item { PageSectionTitle("Time window", Modifier.padding(top = GroupGap)) }
        item {
            SettingsGroup {
                SettingsRow(Icons.Default.Schedule, ChartColorAccent, "Default window", ChartSettings.windowLabel(c.windowSeconds), onClick = { choosing = "window" }, chevron = true)
                SettingsDivider()
                ChartSwitch(Icons.Default.ViewWeek, "Window chips", "1m, 5m, 15m, 1h and All above the chart", c.windowChips) { set(c.copy(windowChips = it)) }
                SettingsDivider()
                SettingsRow(Icons.Default.Storage, ChartColorAccent, "Values kept", "${c.historyPoints} · older values are dropped while the controls are open", onClick = { choosing = "history" }, chevron = true)
            }
        }
        item { PageSectionTitle("Details", Modifier.padding(top = GroupGap)) }
        item {
            SettingsGroup {
                ChartSwitch(Icons.Default.GridOn, "Gridlines", "Horizontal lines behind the chart", c.grid) { set(c.copy(grid = it)) }
                SettingsDivider()
                ChartSwitch(Icons.Default.Straighten, "Axis labels", "Values on the left, start time and now below", c.axis) { set(c.copy(axis = it)) }
                SettingsDivider()
                ChartSwitch(Icons.Default.Functions, "Min / avg / max", "Of the values in the window", c.stats) { set(c.copy(stats = it)) }
                SettingsDivider()
                ChartSwitch(Icons.Default.TouchApp, "Drag to read value", "Touch the chart to see a value and its time", c.scrub) { set(c.copy(scrub = it)) }
            }
        }
        item { PageSectionTitle("Binary sensors", Modifier.padding(top = GroupGap)) }
        item {
            SettingsGroup {
                ChartSwitch(Icons.Default.ViewTimeline, "On/off timeline", "When it was on in the window, and its last changes", c.binaryTimeline) { set(c.copy(binaryTimeline = it)) }
            }
        }
        if (c != ChartSettings()) item {
            TextButton(onClick = { set(ChartSettings()) }) { Text("Reset to defaults") }
        }
    }
    when (choosing) {
        "line" -> ChoiceDialog("Line", ChartLine.entries.map { it to it.label }, c.line, { choosing = null }) { set(c.copy(line = it)) }
        "color" -> ChoiceDialog("Colour", ChartColor.entries.map { it to it.label }, c.color, { choosing = null }) { set(c.copy(color = it)) }
        "history" -> ChoiceDialog("Values kept", ChartSettings.HISTORY_SIZES.map { it to "$it values" }, c.historyPoints, { choosing = null }) { set(c.copy(historyPoints = it)) }
        "window" -> ChoiceDialog("Default window", ChartSettings.WINDOWS.map { it.first to ChartSettings.windowLabel(it.first) }, c.windowSeconds, { choosing = null }) { set(c.copy(windowSeconds = it)) }
    }
}

@Composable
private fun DevicesSettingsPage(store: LocationStore, onBack: () -> Unit) {
    ScreenHeader("Devices", navigation = HeaderNavigation.back("Back to settings", onBack))
    val d = store.deviceUi
    fun set(value: DeviceSettings) = store.changeDeviceUi(value)
    var choosing by remember { mutableStateOf<String?>(null) }
    SettingsList {
        item { PageSectionTitle("Devices tab") }
        item {
            SettingsGroup {
                SettingsRow(Icons.AutoMirrored.Filled.ViewList, DevicesColor, "Group devices", d.grouping.label, onClick = { choosing = "grouping" }, chevron = true)
            }
        }
        item { PageSectionTitle("Device page", Modifier.padding(top = GroupGap)) }
        item {
            SettingsGroup {
                DeviceToggle(Icons.Default.Settings, "Configuration entities", "Settings the firmware marks as configuration", d.showConfig) { set(d.copy(showConfig = it)) }
                SettingsDivider()
                DeviceToggle(Icons.Default.MonitorHeart, "Diagnostic entities", "Signal, uptime, version and other diagnostics", d.showDiagnostic) { set(d.copy(showDiagnostic = it)) }
            }
        }
        item { PageSectionTitle("Entities", Modifier.padding(top = GroupGap)) }
        item {
            SettingsGroup {
                DeviceToggle(Icons.Default.VisibilityOff, "Show hidden entities", "Entities the firmware hides by default, on device pages, dashboards and in the entity picker", d.showHidden) { set(d.copy(showHidden = it)) }
            }
        }
        item { PageSectionTitle("Confirmations", Modifier.padding(top = GroupGap)) }
        item {
            SettingsGroup {
                SettingsRow(Icons.Default.SmartButton, DevicesColor, "Ask before pressing", d.buttonConfirm.label, onClick = { choosing = "button" }, chevron = true)
                SettingsDivider()
                SettingsRow(Icons.Default.Lock, DevicesColor, "Ask before lock actions", d.lockConfirm.label + if (d.lockConfirm != LockConfirm.CODE_ONLY) " · a required code is always asked for" else "", onClick = { choosing = "lock" }, chevron = true)
            }
        }
        item { PageSectionTitle("Adding devices", Modifier.padding(top = GroupGap)) }
        item {
            SettingsGroup {
                DeviceToggle(Icons.Default.Devices, "Show devices already in the app", "List them under the found devices in Add device", d.showAddedInSearch) { set(d.copy(showAddedInSearch = it)) }
                SettingsDivider()
                DeviceToggle(Icons.Default.Dashboard, "Add to the default dashboard", "Where the switch starts when you add a device", d.addToDashboard) { set(d.copy(addToDashboard = it)) }
                SettingsDivider()
                SettingsRow(Icons.Default.Done, DevicesColor, "After adding a device", d.afterAdding.label, onClick = { choosing = "after" }, chevron = true)
            }
        }
        item { PageSectionTitle("Edit device", Modifier.padding(top = GroupGap)) }
        item {
            SettingsGroup {
                SettingsRow(Icons.Default.Search, DevicesColor, "Search in location and area lists", searchFromLabel(d.searchFrom), onClick = { choosing = "search" }, chevron = true)
                SettingsDivider()
                SettingsRow(Icons.Default.Star, DevicesColor, "Suggested areas", suggestedLabel(d.suggestedAreas), onClick = { choosing = "suggested" }, chevron = true)
            }
        }
        item { PageSectionTitle("Errors", Modifier.padding(top = GroupGap)) }
        item {
            SettingsGroup {
                SettingsRow(Icons.Default.ErrorOutline, DevicesColor, "Failed command message", d.errorDuration.label, onClick = { choosing = "errors" }, chevron = true)
            }
        }
        if (d != DeviceSettings()) item {
            TextButton(onClick = { set(DeviceSettings()) }) { Text("Reset to defaults") }
        }
    }
    when (choosing) {
        "button" -> ChoiceDialog("Ask before pressing", ButtonConfirm.entries.map { it to it.label }, d.buttonConfirm, { choosing = null }) { set(d.copy(buttonConfirm = it)) }
        "lock" -> ChoiceDialog("Ask before lock actions", LockConfirm.entries.map { it to it.label }, d.lockConfirm, { choosing = null }) { set(d.copy(lockConfirm = it)) }
        "grouping" -> ChoiceDialog("Group devices", DeviceGrouping.entries.map { it to it.label }, d.grouping, { choosing = null }) { set(d.copy(grouping = it)) }
        "after" -> ChoiceDialog("After adding a device", AfterAdding.entries.map { it to it.label }, d.afterAdding, { choosing = null }) { set(d.copy(afterAdding = it)) }
        "search" -> ChoiceDialog("Search in lists", DeviceSettings.SEARCH_FROM_CHOICES.map { it to searchFromLabel(it) }, d.searchFrom, { choosing = null }) { set(d.copy(searchFrom = it)) }
        "suggested" -> ChoiceDialog("Suggested areas", DeviceSettings.SUGGESTED_CHOICES.map { it to suggestedLabel(it) }, d.suggestedAreas, { choosing = null }) { set(d.copy(suggestedAreas = it)) }
        "errors" -> ChoiceDialog("Failed command message", ErrorDuration.entries.map { it to it.label }, d.errorDuration, { choosing = null }) { set(d.copy(errorDuration = it)) }
    }
}

private fun searchFromLabel(n: Int) = when (n) { 0 -> "Never"; 1 -> "Always"; else -> "From $n items" }
private fun suggestedLabel(n: Int) = when (n) { 0 -> "None"; 1 -> "The best match first"; else -> "Up to $n first: the ESPHome area, then the most used" }

@Composable
private fun DeviceToggle(icon: ImageVector, title: String, summary: String, checked: Boolean, onChange: (Boolean) -> Unit) =
    SettingsRow(icon, DevicesColor, title, summary, onClick = { onChange(!checked) }) { Switch(checked = checked, onCheckedChange = onChange) }

@Composable
private fun ConnectionsSettingsPage(store: LocationStore, onBack: () -> Unit) {
    ScreenHeader("Connections", navigation = HeaderNavigation.back("Back to settings", onBack))
    val c = store.connection
    fun set(value: ConnectionSettings) = store.changeConnection(value)
    var editing by remember { mutableStateOf<Boolean?>(null) } // true: after a drop, false: first connection
    SettingsList {
        item { SettingsNote("How the app reaches your devices while it is open. Retry changes apply at once; timeouts and keepalive apply the next time a device connects. When retries run out, pull down on Devices to try again.") }
        item { PageSectionTitle("Retries", Modifier.padding(top = GroupGap)) }
        item {
            SettingsGroup {
                SettingsRow(Icons.Default.Link, ConnectionsColor, "First connection", ConnectionSettings.scheduleLabel(c.firstWaitsS), onClick = { editing = false }, chevron = true)
                SettingsDivider()
                SettingsRow(Icons.Default.Sync, ConnectionsColor, "After a connection drops", ConnectionSettings.scheduleLabel(c.droppedWaitsS), onClick = { editing = true }, chevron = true)
                SettingsDivider()
                SettingSlider(Icons.Default.Shuffle, "Random extra delay", if (c.jitterS == 0) "None" else "Up to ${c.jitterS} s per retry, so devices are not all retried at once", c.jitterS, 0..ConnectionSettings.MAX_JITTER_S) { set(c.copy(jitterS = it)) }
                SettingsDivider()
                SettingSlider(Icons.Default.History, "Start over after being away", if (c.awayMinutes == 0) "Every time the app opens" else "When the app was closed for more than ${c.awayMinutes} min", c.awayMinutes, 0..ConnectionSettings.MAX_AWAY_MIN) { set(c.copy(awayMinutes = it)) }
            }
        }
        item { PageSectionTitle("Timeouts", Modifier.padding(top = GroupGap)) }
        item {
            SettingsGroup {
                SettingSlider(Icons.Default.Timer, "Connect timeout", "Give up a try after ${c.connectTimeoutS} s", c.connectTimeoutS, ConnectionSettings.MIN_CONNECT_S..ConnectionSettings.MAX_CONNECT_S) { set(c.copy(connectTimeoutS = it)) }
                SettingsDivider()
                SettingSlider(Icons.Default.MonitorHeart, "Keepalive", "Native API: ping every ${c.keepaliveS} s, offline after ${c.keepaliveS * 3} s without data", c.keepaliveS, ConnectionSettings.MIN_KEEPALIVE_S..ConnectionSettings.MAX_KEEPALIVE_S, step = 5) { set(c.copy(keepaliveS = it)) }
            }
        }
        item { PageSectionTitle("Discovery", Modifier.padding(top = GroupGap)) }
        item {
            SettingsGroup {
                SettingsRow(Icons.Default.Search, ConnectionsColor, "Scan when the app opens", "Refreshes the addresses of devices that follow discovery", onClick = { set(c.copy(scanOnStart = !c.scanOnStart)) }) {
                    Switch(checked = c.scanOnStart, onCheckedChange = { set(c.copy(scanOnStart = it)) })
                }
                SettingsDivider()
                SettingSlider(Icons.Default.Radar, "Background scan", "${c.backgroundScanS} s, silent, when the app opens or a device cannot be reached", c.backgroundScanS, ConnectionSettings.MIN_SCAN_S..ConnectionSettings.MAX_SCAN_S, step = 5) { set(c.copy(backgroundScanS = it)) }
                SettingsDivider()
                SettingSlider(Icons.Default.TravelExplore, "Search in Add device", "${c.manualScanS} s after Search", c.manualScanS, ConnectionSettings.MIN_SCAN_S..ConnectionSettings.MAX_SCAN_S, step = 5) { set(c.copy(manualScanS = it)) }
            }
        }
        if (c != ConnectionSettings()) item {
            TextButton(onClick = { set(ConnectionSettings()) }) { Text("Reset to defaults") }
        }
    }
    editing?.let { dropped ->
        RetryScheduleDialog(
            title = if (dropped) "After a connection drops" else "First connection",
            initial = if (dropped) c.droppedWaitsS else c.firstWaitsS,
            minTries = if (dropped) 0 else 1,
            onDismiss = { editing = null },
            onSave = { set(if (dropped) c.copy(droppedWaitsS = it) else c.copy(firstWaitsS = it)); editing = null },
        )
    }
}

/** A setting row with its value in the summary and a slider below, like Chart › Height. */
@Composable
private fun SettingSlider(icon: ImageVector, title: String, summary: String, value: Int, range: IntRange, step: Int = 1, onChange: (Int) -> Unit) {
    SettingsRow(icon, ConnectionsColor, title, summary)
    Slider(
        value = value.toFloat(), onValueChange = { onChange((it / step).roundToInt() * step) },
        valueRange = range.first.toFloat()..range.last.toFloat(),
        steps = ((range.last - range.first) / step - 1).coerceAtLeast(0),
        modifier = Modifier.padding(start = ListTextInset, end = 16.dp, bottom = 8.dp),
    )
}

/** Edits a retry schedule: one row per try with the wait before it, counted from the previous failure. */
@Composable
private fun RetryScheduleDialog(title: String, initial: List<Int>, minTries: Int, onDismiss: () -> Unit, onSave: (List<Int>) -> Unit) {
    val waits = remember { initial.toMutableStateList() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) { // insets: inside an AlertDialog
                Text("Wait before each try, counted from the previous failure.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (waits.isEmpty()) Text("No automatic retries: the device stays offline until you pull to refresh.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
                waits.forEachIndexed { i, wait ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Try ${i + 1}", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        var open by remember { mutableStateOf(false) }
                        Box {
                            TextButton(onClick = { open = true }) { Text(if (wait == 0) "now" else "after ${ConnectionSettings.waitLabel(wait)}") }
                            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                                (ConnectionSettings.WAIT_CHOICES_S + wait).distinct().sorted().forEach { s ->
                                    DropdownMenuItem(text = { Text(if (s == 0) "now" else "after ${ConnectionSettings.waitLabel(s)}") }, onClick = { waits[i] = s; open = false })
                                }
                            }
                        }
                        IconButton(onClick = { waits.removeAt(i) }, enabled = waits.size > minTries) { Icon(Icons.Default.Close, contentDescription = "Remove try ${i + 1}") }
                    }
                }
                TextButton(onClick = { waits.add(waits.lastOrNull() ?: 5) }, enabled = waits.size < ConnectionSettings.MAX_TRIES) {
                    Icon(Icons.Default.Add, contentDescription = null); Spacer(Modifier.width(8.dp)); Text("Add try")
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(waits.toList()) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun LogsSettingsPage(store: LocationStore, onBack: () -> Unit) {
    ScreenHeader("Logs", navigation = HeaderNavigation.back("Back to settings", onBack))
    val l = store.logs
    fun set(value: LogSettings) = store.changeLogs(value)
    var choosing by remember { mutableStateOf(false) }
    var choosingBuffer by remember { mutableStateOf(false) }
    SettingsList {
        item { SettingsNote("Defaults for a device's Logs page (Devices › device › Logs). Changes on that page last until it closes.") }
        item { PageSectionTitle("Device", Modifier.padding(top = GroupGap)) }
        item {
            SettingsGroup {
                SettingsRow(Icons.Default.Tune, LogsColor, "Device log level", "${l.level.label} · the device also limits lines to its own logger level", onClick = { choosing = true }, chevron = true)
                SettingsDivider()
                SettingsRow(Icons.Default.Description, LogsColor, "Dump config when opened", "Ask the device to print its configuration, like ESPHome's log viewer", onClick = { set(l.copy(dumpConfigOnOpen = !l.dumpConfigOnOpen)) }) {
                    Switch(checked = l.dumpConfigOnOpen, onCheckedChange = { set(l.copy(dumpConfigOnOpen = it)) })
                }
            }
        }
        item { PageSectionTitle("Keeping and sharing", Modifier.padding(top = GroupGap)) }
        item {
            SettingsGroup {
                SettingsRow(Icons.Default.Storage, LogsColor, "Lines kept", "${l.maxLines} per connection · applies when a device next connects", onClick = { choosingBuffer = true }, chevron = true)
                SettingsDivider()
                SettingsRow(Icons.Default.VisibilityOff, LogsColor, "Hide IP and MAC addresses", "Ticked when copying or sharing logs; remembers your last choice", onClick = { set(l.copy(redactOnShare = !l.redactOnShare)) }) {
                    Switch(checked = l.redactOnShare, onCheckedChange = { set(l.copy(redactOnShare = it)) })
                }
            }
        }
        item { PageSectionTitle("Shown when opened", Modifier.padding(top = GroupGap)) }
        item {
            SettingsGroup {
                levelChips.forEachIndexed { i, (label, group) ->
                    if (i > 0) SettingsDivider()
                    val on = group.all { it in l.shownLevels }
                    val colour = EspHomeLogColors.of(group.first(), LocalAppColors.current)
                    LogLevelRow(label, colour, on) { set(l.copy(shownLevels = if (on) l.shownLevels - group else l.shownLevels + group)) }
                }
                SettingsDivider()
                LogLevelRow("State updates", EspHomeLogColors.state(LocalAppColors.current), l.showStates) { set(l.copy(showStates = !l.showStates)) }
            }
        }
        if (l != LogSettings()) item {
            TextButton(onClick = { set(LogSettings()) }) { Text("Reset to defaults") }
        }
    }
    if (choosingBuffer) ChoiceDialog("Lines kept", LogSettings.BUFFER_SIZES.map { it to "$it lines" }, l.maxLines, { choosingBuffer = false }) { set(l.copy(maxLines = it)) }
    if (choosing) ChoiceDialog("Device log level", LogLevel.entries.map { it to if (it == LogLevel.VERY_VERBOSE) "Very verbose (everything)" else it.label }, l.level, { choosing = false }) { set(l.copy(level = it)) }
}

/** A log level filter default: its name in the level's log colour, like the filter chips, and a switch. */
@Composable
private fun LogLevelRow(label: String, colour: Color, checked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 4.dp, height = 20.dp).background(colour, RoundedCornerShape(2.dp)))
        Spacer(Modifier.width(12.dp))
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = colour)
        Switch(checked = checked, onCheckedChange = { onToggle() })
    }
}

@Composable
private fun ChartSwitch(icon: ImageVector, title: String, summary: String, checked: Boolean, onChange: (Boolean) -> Unit) =
    SettingsRow(icon, ChartColorAccent, title, summary, onClick = { onChange(!checked) }) { Switch(checked = checked, onCheckedChange = onChange) }

/** Single-choice dialog: picking an option saves it and closes. */
@Composable
private fun <T> ChoiceDialog(title: String, options: List<Pair<T, String>>, selected: T, onDismiss: () -> Unit, onPick: (T) -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
        Column {
            options.forEach { (value, label) ->
                Row(
                    Modifier.fillMaxWidth().selectable(selected = value == selected, role = Role.RadioButton, onClick = { onPick(value); onDismiss() }).heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = value == selected, onClick = null)
                    Spacer(Modifier.width(12.dp))
                    Text(label, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
)

@Composable
private fun AboutSettings(onBack: () -> Unit) {
    ScreenHeader("About", navigation = HeaderNavigation.back("Back to settings", onBack))
    SettingsList {
        item {
            SettingsGroup {
                SettingsRow(Icons.Default.Info, AboutColor, "Version", appVersion())
                SettingsDivider()
                SettingsRow(Icons.Default.Build, AboutColor, "Build", "${BuildConfig.VERSION_CODE} · ${BuildConfig.GIT_COMMIT}")
                SettingsDivider()
                SettingsRow(Icons.Default.Event, AboutColor, "Build date", buildDate())
                SettingsDivider()
                val uriHandler = LocalUriHandler.current
                SettingsRow(
                    Icons.Default.Code, AboutColor, "Source code", SourceRepoUrl.removePrefix("https://"),
                    // No browser installed: nothing to open, so ignore the tap.
                    onClick = { runCatching { uriHandler.openUri(SourceRepoUrl) } },
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open in browser", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                SettingsDivider()
                SettingsRow(Icons.Default.Lock, AboutColor, "Encrypted connections", if (Build.VERSION.SDK_INT >= 33) "Supported on this device" else "Need Android 13 or newer")
            }
        }
        item {
            SettingsNote("ESPHome Controller talks directly to your ESPHome devices on the local network, through the Native API or the web server. No cloud account, Home Assistant or other server is used. Encryption uses the Noise protocol (torann library, which has not been independently audited).")
        }
    }
}

// Building blocks

@Composable
private fun SettingsList(content: LazyListScope.() -> Unit) =
    LazyColumn(verticalArrangement = Arrangement.spacedBy(PageGap), contentPadding = pageContentPadding(), content = content)

/** A rounded card holding related rows, separated by inset dividers. */
@Composable
private fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) =
    Card(Modifier.fillMaxWidth(), shape = AppCardShape, colors = appCardColors(), elevation = appCardElevation(), border = appCardBorder()) { Column(content = content) }

/** Divider starting under the row text, past the icon. */
@Composable
private fun SettingsDivider() = HorizontalDivider(Modifier.padding(start = ListTextInset, end = 16.dp), color = MaterialTheme.colorScheme.surfaceVariant)

@Composable
private fun SettingsRow(
    icon: ImageVector, color: Color, title: String, summary: String?,
    onClick: (() -> Unit)? = null, chevron: Boolean = false,
    trailing: @Composable RowScope.() -> Unit = {},
) = AppListRow(title, summary, leading = { CircleIcon(icon, color) }, onClick = onClick, chevron = chevron, trailing = trailing)

@Composable
private fun RowMenu(items: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Default.MoreVert, contentDescription = "More options") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) { items { open = false } }
    }
}

@Composable
private fun SettingsNote(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun RenameDialog(title: String, initial: String, confirm: String = "Save", error: (String) -> String? = { null }, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    // An empty field only disables the button; other problems (a name already taken) are said under the field.
    val problem = name.takeIf { it.isNotBlank() }?.let(error)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, isError = problem != null, supportingText = problem?.let { { Text(it) } }) },
        confirmButton = { TextButton(enabled = name.isNotBlank() && problem == null, onClick = { onSave(name) }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
)

private fun count(n: Int, noun: String) = if (n == 1) "1 $noun" else "$n ${noun}s"
private fun themeLabel(theme: String) = when (theme) { "light" -> "Light"; "dark" -> "Dark"; else -> "System" }

/** Version injected at build time (release tag in CI, `git describe` locally). */
private fun appVersion(): String = BuildConfig.VERSION_NAME

/** When this APK was built, in the phone's time zone and date format. */
private fun buildDate(): String =
    java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(BuildConfig.BUILD_TIME))

/** A style's swatch, like the colour playground: light accent, dark accent and dark background, overlapping. */
@Composable
private fun StyleDots(style: AppStyle) {
    val ring = LocalAppColors.current.card
    Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
        listOf(style.light.primary, style.dark.primary, style.dark.background).forEach { c ->
            Box(Modifier.size(22.dp).background(ring, CircleShape).padding(2.dp).background(c, CircleShape))
        }
    }
}
