package com.example.esphomecontroller

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private enum class Page { DASHBOARD, DEVICES, SETTINGS }

/** Width of the navigation rail on wide windows. */
private val RailWidth = 76.dp

/**
 * Rail items spread over the rail's full height: equal space above, between and below them (like
 * [Arrangement.SpaceEvenly]), but never less than 4 dp between items on short windows.
 */
private object RailArrangement : Arrangement.Vertical {
    override val spacing = 4.dp
    override fun Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) {
        val gap = maxOf(spacing.roundToPx(), (totalSize - sizes.sum()) / (sizes.size + 1))
        var y = if (gap * (sizes.size + 1) + sizes.sum() <= totalSize) gap else 0
        sizes.forEachIndexed { i, size -> outPositions[i] = y; y += size + gap }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppScreen(store: LocationStore, dashboards: DashboardStore, discovered: Map<String, DiscoveredDevice>, scan: ScanControls) {
    val activity = LocalContext.current as ComponentActivity
    val manager = remember(activity) { ViewModelProvider(activity)[ConnectionManager::class.java] }
    LoadMdi()
    // Settings › Appearance › Open on: a fixed tab or the one used last.
    var page by remember { mutableStateOf(when (store.startPage) {
        StartPage.DASHBOARD -> Page.DASHBOARD
        StartPage.DEVICES -> Page.DEVICES
        StartPage.LAST -> Page.entries.firstOrNull { it.name == store.lastPage } ?: Page.DASHBOARD
    }) }
    LaunchedEffect(page) { store.rememberPage(page.name) }
    val location = store.location
    var selectedDevice by remember(location.id) { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<LocationStore.Device?>(null) }
    var isNew by remember { mutableStateOf(false) }
    /** The add-device flow, opened with + on Devices. */
    var adding by remember { mutableStateOf<AddStep?>(null) }
    var removeId by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = page == Page.DEVICES && selectedDevice != null && adding == null) { selectedDevice = null }
    var settingsPage by remember { mutableStateOf<SettingsPage?>(null) }
    // The location open under Settings › Locations; kept here so it is still open after Edit device closes.
    var settingsLocation by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(settingsPage) { if (settingsPage != SettingsPage.LOCATIONS) settingsLocation = null }
    BackHandler(enabled = page == Page.SETTINGS && settingsPage != null && editing == null) { settingsPage = null }

    // Sessions run only while the activity is visible.
    var active by remember { mutableStateOf(activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, _ -> active = activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(store.connection) { manager.settings = store.connection }
    LaunchedEffect(store.deviceUi.showHidden) { manager.showHidden = store.deviceUi.showHidden }
    LaunchedEffect(store.logs.maxLines) { manager.maxLogLines = store.logs.maxLines }
    LaunchedEffect(store.devices, active) { manager.sync(store.devices, active) }
    // Areas devices report in their ESPHome config (live or saved); new ones become automatic areas of their location.
    val reportedAreas = store.devices.associate { it.id to manager.details(it.id)?.area }
    LaunchedEffect(reportedAreas, store.devices) { store.syncAreas { reportedAreas[it] } }
    // An unreachable device may have a new address; a short scan lets it follow.
    LaunchedEffect(manager.discoveryRequests) { if (manager.discoveryRequests > 0) scan.background() }

    val dark = when (store.theme) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    val view = LocalView.current
    // Settings › Appearance › Keep screen on, e.g. for a wall-mounted tablet; only while the app is in front.
    DisposableEffect(view, store.keepScreenOn) { view.keepScreenOn = store.keepScreenOn; onDispose { view.keepScreenOn = false } }
    SideEffect { WindowCompat.getInsetsController(activity.window, view).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } }
    // Colour style from Settings › Appearance (Palette.kt); "Pure black background" makes the page, header and navigation
    // black in the dark theme while cards and sheets keep their colours.
    val palette = store.style.palette(dark, store.pureBlack)
    val colors = remember(palette) { palette.colorScheme() }

    fun edit(device: LocationStore.Device, new: Boolean) { editing = device; isNew = new }

    // Command failures appear once each as a snackbar with Retry.
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    /** Saves a device from the add flow, optionally as a new section on the default dashboard, then follows Settings › Devices › After adding. */
    fun added(device: LocationStore.Device, toDashboard: Boolean) {
        store.putDevice(device)
        manager.sync(store.devices, active); manager.reconnect(device.id)
        // The section is filled with the device's main controls once they are known (DashboardStore.fillPending).
        if (toDashboard) dashboards.addSection(dashboards.defaultId, Section(type = SectionType.TILES, title = device.name, pendingDeviceId = device.id))
        if (store.deviceUi.afterAdding == AfterAdding.DEVICE) { adding = null; selectedDevice = device.id; return }
        adding = AddStep.List
        scope.launch {
            if (snackbar.showSnackbar("${device.name} added", actionLabel = "Open", withDismissAction = true, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                adding = null; selectedDevice = device.id; page = Page.DEVICES
            }
        }
    }
    /** A found device that is already in the app opens its page instead of being added twice. */
    fun pick(candidate: AddCandidate) { if (store.contains(candidate.id)) { adding = null; selectedDevice = candidate.id } else adding = AddStep.Connect(candidate) }
    val reported = remember { mutableSetOf<Long>() }
    // A dashboard can show errors under its sections instead of as snackbars.
    val inlineErrors by rememberUpdatedState(page == Page.DASHBOARD && editing == null && !dashboards.selected.settings.snackbarErrors)
    val errorDuration by rememberUpdatedState(when (store.deviceUi.errorDuration) {
        ErrorDuration.STAY -> SnackbarDuration.Indefinite
        ErrorDuration.LONG -> SnackbarDuration.Long
        ErrorDuration.SHORT -> SnackbarDuration.Short
    })
    LaunchedEffect(manager) {
        snapshotFlow { manager.sessions.mapNotNull { (id, s) -> s.lastError?.let { id to it } } }.collectLatest { errors ->
            val (deviceId, error) = errors.filter { it.second.serial !in reported }.maxByOrNull { it.second.serial } ?: return@collectLatest
            reported += error.serial
            if (inlineErrors) return@collectLatest
            if (snackbar.showSnackbar(error.message, actionLabel = "Retry", withDismissAction = true, duration = errorDuration) == SnackbarResult.ActionPerformed) manager.sessions[deviceId]?.retryFailed()
        }
    }

    val overlays = remember { OverlayHost() }
    MaterialTheme(colorScheme = colors) {
      CompositionLocalProvider(LocalOverlayHost provides overlays, LocalAppColors provides palette, LocalDeviceSettings provides store.deviceUi) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          BoxWithConstraints(Modifier.fillMaxSize()) {
            // Insets, applied once here (see AGENTS.md › System bars, keyboard and windows):
            // - the status bar on top; the keyboard shrinks the page area (imePadding, with adjustResize in the manifest);
            // - wide windows (landscape, or at least 600 dp wide) use a navigation rail on the left instead of the bottom
            //   bar; it pads itself for the left inset (camera cutout or system buttons on that side);
            // - pages stay inside the horizontal safe-drawing insets (LocalPageSideInsets, so headers can still tint to the
            //   screen edge) and keep their list ends above the system buttons through LocalPageBottomInset;
            // - the bottom bar pads itself for the system navigation bar and hides while typing.
            val wide = maxWidth >= 600.dp
            val imeVisible = WindowInsets.isImeVisible
            // Forms of the add flow take the whole screen, like Edit device; its device list keeps the navigation.
            val navigating = editing == null && (adding == null || adding == AddStep.List)
            val showBar = !wide && navigating && !imeVisible
            val showRail = wide && navigating
            val navBelowKeyboard = WindowInsets.navigationBars.exclude(WindowInsets.ime).asPaddingValues().calculateBottomPadding()
            val direction = LocalLayoutDirection.current
            val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal).asPaddingValues()
            val sideInsets = PageSideInsets(start = if (showRail) 0.dp else sides.calculateStartPadding(direction), end = sides.calculateEndPadding(direction))
            val destinations = listOf(Triple(Page.DASHBOARD, "Dashboard", Icons.Default.Home), Triple(Page.DEVICES, "Devices", Icons.Default.Devices), Triple(Page.SETTINGS, "Settings", Icons.Default.Settings))
            fun open(target: Page) { adding = null; if (target == Page.DEVICES) selectedDevice = null; if (target == Page.SETTINGS) settingsPage = null; page = target }
            Row(Modifier.fillMaxSize()) {
              // Navigation rail: page background, reaching the screen edge; items inside the start inset, spread over the full
              // height between the status bar and the bottom inset (gesture handle or keyboard).
              if (showRail) Column(
                  Modifier.fillMaxHeight().background(palette.navBackground)
                      .drawBehind { drawLine(palette.topLine, Offset(size.width - 0.5f, 0f), Offset(size.width - 0.5f, size.height), 1.dp.toPx()) }
                      .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
                      .width(RailWidth).padding(vertical = 8.dp).selectableGroup(),
                  horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = RailArrangement,
              ) {
                  destinations.forEach { (target, label, icon) ->
                      NavigationRailItem(
                          selected = page == target, onClick = { open(target) },
                          colors = appNavRailItemColors(),
                          icon = { Icon(icon, contentDescription = if (store.navLabels) null else label) },
                          label = if (store.navLabels) { { Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1) } } else null,
                          modifier = Modifier.width(RailWidth),
                      )
                  }
              }
            Column(Modifier.weight(1f).fillMaxHeight().statusBarsPadding().imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              CompositionLocalProvider(LocalPageBottomInset provides if (showBar) 0.dp else navBelowKeyboard, LocalPageSideInsets provides sideInsets) {
                Column(Modifier.weight(1f).pageBottomFade().padding(start = sideInsets.start + 16.dp, end = sideInsets.end + 16.dp), verticalArrangement = Arrangement.spacedBy(PageGap)) {
                    val setup = editing
                    val add = adding
                    if (setup == null && add != null) when (add) {
                        AddStep.List -> AddDeviceScreen(store, discovered, scan, onBack = { adding = null }, onPick = ::pick,
                            onManual = { adding = AddStep.Manual }, onProvision = { adding = AddStep.Provision }, onOpenDevice = { adding = null; selectedDevice = it })
                        is AddStep.Connect -> ConnectDeviceScreen(add.candidate, store, dashboards.dashboards.firstOrNull { it.id == dashboards.defaultId }?.name ?: "Dashboard",
                            manager.secrets, espAreaOf = { manager.details(it)?.area }, onBack = { adding = AddStep.List }, onAdd = ::added)
                        AddStep.Manual -> ManualAddressScreen(store, onBack = { adding = AddStep.List }, onFound = { adding = AddStep.Connect(it) }, onOpenDevice = { adding = null; selectedDevice = it })
                        AddStep.Provision -> ProvisionScreen(discovered, scan, onBack = { adding = AddStep.List },
                            onFound = { pick(AddCandidate.from(it)) })
                    }
                    else if (setup != null) DeviceSetupScreen(setup, discovered[setup.id], isNew, manager.secrets, store.locations.map { it.id to it.name }, defaultLocation = setup.locationId,
                        areas = store.areas, espArea = manager.details(setup.id)?.area, onCreateArea = store::addArea, onCreateLocation = store::addLocation,
                        suggestedAreas = { loc -> Areas.suggested(store.areas, store.devices, loc, setup.id, manager.details(setup.id)?.area, { manager.details(it)?.area }, store.deviceUi.suggestedAreas) },
                        onDismiss = { editing = null }, onSave = { updated ->
                        // A different interface yields different entity identities; drop the old cached ones.
                        if (setup.mode != updated.mode && !(setup.mode == null && updated.mode == "encrypted")) manager.forget(setup.id)
                        store.putDevice(updated); editing = null
                        manager.sync(store.devices, active); manager.reconnect(updated.id)
                        if (isNew) page = Page.DASHBOARD
                    }, onRemove = if (isNew) null else { { removeId = setup.id } })
                    else when (page) {
                        Page.DASHBOARD -> DashboardScreen(store, dashboards, manager, onManageDashboards = { settingsPage = SettingsPage.DASHBOARDS; page = Page.SETTINGS }, onOpenDevice = { selectedDevice = it; page = Page.DEVICES })
                        Page.DEVICES -> {
                            val device = store.devices.firstOrNull { it.id == selectedDevice }
                            if (device == null) DeviceListScreen(store, manager, foundNew = discovered.values.count { !store.contains(it.serviceName) }, onOpen = { selectedDevice = it }, onAdd = { adding = AddStep.List })
                            else DeviceDetailScreen(store, manager, device, onBack = { selectedDevice = null }, onEdit = { edit(device, false) })
                        }
                        Page.SETTINGS -> SettingsScreen(store, dashboards, manager, settingsPage, onOpen = { settingsPage = it }, onEditDevice = { edit(it, false) },
                            openLocation = settingsLocation, onOpenLocation = { settingsLocation = it })
                    }
                }
              }
                // A slimmer bar than Material's 80 dp NavigationBar: 64 dp with labels, 40 dp with icons only (the 32 dp indicator plus the same small gap).
                if (showBar) Surface(Modifier.fillMaxWidth().drawBehind { drawLine(palette.topLine, Offset(0f, 0.5f), Offset(size.width, 0.5f), 1.dp.toPx()) }, color = palette.navBackground) {
                    Row(Modifier.fillMaxWidth().navigationBarsPadding().height(if (store.navLabels) 64.dp else 40.dp).selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                        destinations.forEach { (target, label, icon) ->
                            NavigationBarItem(
                                selected = page == target, onClick = { open(target) },
                                colors = appNavBarItemColors(),
                                icon = { Icon(icon, contentDescription = if (store.navLabels) null else label) },
                                label = if (store.navLabels) { { Text(label, style = MaterialTheme.typography.labelSmall) } } else null,
                            )
                        }
                    }
                }
            }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(bottom = if (showBar) 72.dp else 16.dp))
            overlays.Render()
          }
        }
      }
        removeId?.let { id ->
            AlertDialog(
                onDismissRequest = { removeId = null }, title = { Text("Remove device?") }, text = { Text("The device and its saved keys will be removed from the app.") },
                confirmButton = { TextButton(onClick = {
                    // Edit device stays open under the question, so Cancel returns to it; it closes only on Remove.
                    if (editing?.id == id) editing = null
                    store.removeDevice(id); dashboards.forgetDevice(id); if (selectedDevice == id) selectedDevice = null
                    manager.forget(id)
                    manager.secrets.remove(id); manager.secrets.remove("web:$id")
                    removeId = null
                }) { Text("Remove") } },
                dismissButton = { TextButton(onClick = { removeId = null }) { Text("Cancel") } },
            )
        }
    }
}
