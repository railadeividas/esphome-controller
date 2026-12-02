package com.example.esphomecontroller

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.esphomecontroller.api.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID

/** Where the add-device flow is; null in [AppScreen] means it is closed. */
sealed interface AddStep {
    data object List : AddStep
    data class Connect(val candidate: AddCandidate) : AddStep
    data object Manual : AddStep
    data object Provision : AddStep
}

/** Whether the phone is on Wi-Fi or Ethernet, the only networks where discovery can find devices; follows changes. */
@Composable
fun rememberOnLocalNetwork(): Boolean {
    val context = LocalContext.current
    val cm = remember { context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager }
    fun local(n: Network) = cm.getNetworkCapabilities(n)?.let { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) } == true
    @Suppress("DEPRECATION")
    var networks by remember { mutableStateOf(cm.allNetworks.filter(::local).toSet()) }
    DisposableEffect(cm) {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { networks = networks + network }
            override fun onLost(network: Network) { networks = networks - network }
        }
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET).build()
        try { cm.registerNetworkCallback(request, callback) } catch (_: Exception) {}
        onDispose { try { cm.unregisterNetworkCallback(callback) } catch (_: Exception) {} }
    }
    return networks.isNotEmpty()
}

/**
 * Add device, opened with + on Devices: other ways to add first (so they stay visible however many devices are found),
 * then the devices found on this network. Searching is started by the user; devices found by the app's own background
 * scans show up without one.
 */
@Composable
fun AddDeviceScreen(
    store: LocationStore, discovered: Map<String, DiscoveredDevice>, scan: ScanControls,
    onBack: () -> Unit, onPick: (AddCandidate) -> Unit, onManual: () -> Unit, onProvision: () -> Unit, onOpenDevice: (String) -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val onLan = rememberOnLocalNetwork()
    // A device set up with a QR code has no name to look for, so search the network for it.
    val qr = rememberQrSetup(onDone = scan.start)
    val all = discovered.values.sortedBy { it.displayName.lowercase() }
    val available = all.filterNot { store.contains(it.serviceName) }
    val already = if (store.deviceUi.showAddedInSearch) all.filter { store.contains(it.serviceName) } else emptyList()
    val subtitle = when {
        !onLan -> "Not connected to Wi-Fi"
        scan.scanning -> "Searching…"
        scan.finished -> if (available.isEmpty()) "No new devices found" else "${deviceCount(available.size)} found"
        else -> "Devices on this Wi-Fi"
    }
    ScreenHeader("Add device", subtitle = subtitle, navigation = HeaderNavigation.back("Back to devices", onBack)) {
        if (scan.scanning) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            TextButton(onClick = scan.stop) { Text("Stop") }
        } else if (onLan && (scan.finished || available.isNotEmpty())) IconButton(onClick = scan.start) { Icon(Icons.Default.Refresh, contentDescription = "Search again") }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(PageGap), contentPadding = pageContentPadding()) {
        item {
            AppCard {
                AppListRow("Set up a new device", "Not on Wi-Fi yet: send it your Wi-Fi over Bluetooth",
                    leading = { CircleIcon(Icons.Default.Bluetooth, MaterialTheme.colorScheme.primary) }, onClick = onProvision, chevron = true)
                HorizontalDivider(Modifier.padding(start = ListTextInset), color = MaterialTheme.colorScheme.surfaceVariant)
                qr?.let {
                    AppListRow("Scan its QR code", "Wi-Fi Easy Connect code on the device's screen or box",
                        leading = { CircleIcon(Icons.Default.QrCodeScanner, MaterialTheme.colorScheme.primary) }, onClick = it.start, chevron = true)
                    HorizontalDivider(Modifier.padding(start = ListTextInset), color = MaterialTheme.colorScheme.surfaceVariant)
                }
                AppListRow("Enter an address", "For a device on another network, or one that is not found",
                    leading = { CircleIcon(Icons.Default.Keyboard, MaterialTheme.colorScheme.primary) }, onClick = onManual, chevron = true)
            }
        }
        qr?.message?.let { m -> item { Text(m, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) } }
        item { PageSectionTitle("Found on this network", Modifier.padding(top = GroupGap)) }
        if (!onLan) item {
            MessageCard(Icons.Default.WifiOff, "Not connected to Wi-Fi", "Devices can only be found on the Wi-Fi network they are on. Connect the phone to it, then search.") {
                OutlinedButton(onClick = { try { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) } catch (_: ActivityNotFoundException) {} }) { Text("Open Wi-Fi settings") }
            }
        } else {
            if (!scan.scanning) scan.error?.let { item { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) } }
            if (available.isEmpty() && !scan.scanning && !scan.finished) item {
                MessageCard(Icons.Default.Search, null, "Search for ESPHome devices on the Wi-Fi network this phone is on.") {
                    Button(onClick = scan.start) { Text("Search") }
                }
            }
            items(available, key = { it.serviceName }) { d ->
                AppCard {
                    AppListRow(d.displayName, discoveredRowSummary(d), leading = { CircleIcon(Icons.Default.Memory, MaterialTheme.colorScheme.primary) },
                        onClick = { scan.stop(); onPick(AddCandidate.from(d)) }, chevron = true) { EncryptionIcon(d.encryption) }
                }
            }
            if (scan.scanning && available.isEmpty()) item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Looking for devices on this network…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (available.isEmpty() && !scan.scanning && scan.finished && scan.error == null) item { NotFoundCard(onProvision, onManual, scan.start) }
            if (already.isNotEmpty()) {
                item { PageSectionTitle("Already in the app", Modifier.padding(top = GroupGap)) }
                items(already, key = { "added:" + it.serviceName }) { d ->
                    AppCard {
                        AppListRow(store.devices.firstOrNull { it.id == d.serviceName }?.name ?: d.displayName, discoveredRowSummary(d),
                            leading = { CircleIcon(Icons.Default.Memory, MaterialTheme.colorScheme.onSurfaceVariant) }, onClick = { onOpenDevice(d.serviceName) }, chevron = true)
                    }
                }
            }
        }
    }
}

/** A card with an icon, an optional title, text and actions: empty states and explanations. */
@Composable
internal fun MessageCard(icon: ImageVector, title: String?, text: String, actions: @Composable ColumnScope.() -> Unit = {}) = AppCard {
    Column(Modifier.padding(CardPadding), verticalArrangement = Arrangement.spacedBy(PageGap)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            CircleIcon(icon, MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                title?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
                Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        actions()
    }
}

@Composable
private fun NotFoundCard(onProvision: () -> Unit, onManual: () -> Unit, onSearch: () -> Unit) = AppCard {
    Column(Modifier.padding(CardPadding), verticalArrangement = Arrangement.spacedBy(PageGap)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            CircleIcon(Icons.Default.SearchOff, MaterialTheme.colorScheme.onSurfaceVariant)
            Text("No new devices found", style = MaterialTheme.typography.titleSmall)
        }
        Tip("Is it on Wi-Fi?", "A new device has to join Wi-Fi first.", "Set it up", onProvision)
        Tip("Same network?", "The phone and the device must be on the same Wi-Fi. Discovery does not reach other VLANs or guest networks.")
        Tip("Has api:?", "Only devices with the Native API (api:) are found this way. Devices already in the app are not listed.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onSearch) { Text("Search again") }
            OutlinedButton(onClick = onManual) { Text("Enter its address") }
        }
    }
}

@Composable
private fun Tip(title: String, text: String, link: String? = null, onLink: () -> Unit = {}) = Column {
    Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    link?.let { TextButton(onClick = onLink, contentPadding = PaddingValues(0.dp), modifier = Modifier.trimVertical(8.dp)) { Text(it) } }
}

/** One step of a progress list. */
data class ProgressStep(val title: String, val detail: String? = null)

/**
 * A vertical list of steps: done ones ticked in the online colour, the [current] one with a spinner, the rest muted.
 * [failed] marks the current step as failed instead (error colour). [current] past the end means all are done.
 */
@Composable
fun ProgressSteps(steps: kotlin.collections.List<ProgressStep>, current: Int, failed: Boolean = false) {
    val palette = LocalAppColors.current
    Column(verticalArrangement = Arrangement.spacedBy(PageGap)) {
        steps.forEachIndexed { i, step ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                    when {
                        i < current -> Icon(Icons.Default.CheckCircle, contentDescription = "Done", tint = palette.online)
                        i == current && failed -> Icon(Icons.Default.Error, contentDescription = "Failed", tint = MaterialTheme.colorScheme.error)
                        i == current -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else -> Icon(Icons.Outlined.RadioButtonUnchecked, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Column {
                    Text(step.title, style = MaterialTheme.typography.bodyLarge, color = if (i > current) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                    step.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
}

private val CONNECT_MODES = listOf(
    Triple("encrypted", "Encrypted", "Native API with the device's encryption key"),
    Triple("plain", "Unencrypted", "Native API without encryption"),
    Triple("web", "Web server", "HTTP, optionally with a username and password"),
)

private sealed interface ConnectState {
    data object Input : ConnectState
    data class Working(val stage: ProbeStage?) : ConnectState
    data class Problem(val message: String, val unreachable: Boolean, val stage: ProbeStage?) : ConnectState
    /** Ready to name and place the device; [result] is null when it was added without a test (web server or Add anyway). */
    data class Done(val result: ProbeResult.Success?, val untestedNote: String? = null) : ConnectState
}

/**
 * Adding one device, laid out like Edit device (cards of rows, shared parts in DeviceForm.kt): step 1 asks only what
 * the device needs (its key, or a confirmation that it is not encrypted) in the Connection card, with the address in
 * its own card, tests the connection and shows real progress; step 2 shows what was found and asks for the name,
 * location and area, and the dashboard. Nothing falls back to a weaker connection without the user choosing it: an
 * unencrypted device always needs the "I understand" tick, and the web server is only used when picked as the type.
 */
@Composable
fun ConnectDeviceScreen(
    candidate: AddCandidate, store: LocationStore,
    /** (id, name) of every dashboard, and the default one, for the Dashboard choice. */
    dashboards: List<Pair<String, String>>, defaultDashboard: String, secrets: SecretStore,
    /** The area another device's ESPHome config reports, for the suggested areas. */
    espAreaOf: (String) -> String?,
    onBack: () -> Unit, onAdd: (device: LocationStore.Device, dashboardId: String?) -> Unit,
) {
    BackHandler(onBack = onBack)
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var mode by remember(candidate) { mutableStateOf(candidate.initialMode) }
    var lookup by remember(candidate) { mutableStateOf(candidate.lookup) }
    var note by remember(candidate) { mutableStateOf<String?>(null) }
    var key by remember(candidate) { mutableStateOf("") }
    var keyError by remember(candidate) { mutableStateOf<String?>(null) }
    // Unencrypted connections are a deliberate choice every time (security rule, not a setting).
    var confirmed by remember(candidate) { mutableStateOf(false) }
    var choosingType by remember(candidate) { mutableStateOf(false) }
    var host by remember(candidate) { mutableStateOf(candidate.host) }
    var port by remember(candidate) { mutableStateOf(candidate.port.toString()) }
    var follow by remember(candidate) { mutableStateOf(candidate.followDiscovery) }
    var username by remember(candidate) { mutableStateOf("") }
    var password by remember(candidate) { mutableStateOf("") }
    var allowUntested by remember(candidate) { mutableStateOf(false) }
    var state by remember(candidate) { mutableStateOf<ConnectState>(ConnectState.Input) }
    // Test connection: a successful test of exactly these settings lets Connect go straight to step 2.
    var testing by remember(candidate) { mutableStateOf(false) }
    var infoOpen by remember(candidate) { mutableStateOf(false) }
    var tested by remember(candidate) { mutableStateOf<Pair<String, ProbeResult.Success>?>(null) }
    var testProblem by remember(candidate) { mutableStateOf<Pair<String, String>?>(null) }
    val web = mode == "web"
    val encryptedTooOld = mode == "encrypted" && Build.VERSION.SDK_INT < 33

    fun endpoint() = parseEndpoint(host, port)
    fun pick(newMode: String) {
        if ((newMode == "web") != web) port = when { newMode == "web" && port == NATIVE_PORT.toString() -> WEB_PORT.toString(); newMode != "web" && port == WEB_PORT.toString() -> NATIVE_PORT.toString(); else -> port }
        mode = newMode; confirmed = false; note = null; keyError = null
    }

    /** What is missing before connecting, or null when ready. */
    fun missing(): String? = when {
        endpoint() == null -> "Enter a valid address and port."
        encryptedTooOld -> "Encrypted connections need Android 13 or newer."
        mode == "encrypted" && decodeNoiseKey(key) == null -> if (key.isBlank()) "Enter or paste the encryption key." else "The key is 32 bytes in Base64: 44 characters ending in =."
        (mode == "plain" || web) && !confirmed -> "Tick the box to connect without encryption."
        web && username.isNotBlank() != password.isNotBlank() -> "Enter both the username and the password, or neither."
        else -> null
    }

    /** What a test result belongs to: the settings it was made with. */
    fun settingsKey() = listOf(mode, host, port, key).joinToString("|")

    fun test() {
        // A test that cannot start says why under its own row, not in a card further up.
        missing()?.let { if (mode == "encrypted" && endpoint() != null) keyError = it else testProblem = settingsKey() to it; return }
        val e = endpoint()!!
        val probeKey = if (mode == "encrypted") decodeNoiseKey(key) else null
        val tried = mode
        val forSettings = settingsKey()
        keyError = null; testing = true; testProblem = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { probeNative(e.host, e.port, probeKey, connectTimeoutMs = store.connection.connectTimeoutMs) }
            testing = false
            when (val step = afterProbe(tried, result)) {
                is ProbeStep.Connected -> tested = forSettings to step.result
                is ProbeStep.Ask -> {
                    if (step.mode != mode) pick(step.mode)
                    keyError = step.keyError; note = step.note; step.lookup?.let { lookup = it }
                }
                is ProbeStep.Unreachable -> testProblem = forSettings to step.message
                is ProbeStep.Failed -> testProblem = forSettings to step.message
            }
        }
    }

    fun connect() {
        missing()?.let { if (mode == "encrypted") keyError = it else note = it; return }
        val e = endpoint()!!
        keyError = null
        tested?.takeIf { it.first == settingsKey() }?.let { state = ConnectState.Done(it.second); return }
        // The web server has no handshake to test here; its first session reports problems on the device page.
        if (web) { state = ConnectState.Done(null, "Web server connections are checked when the device connects."); return }
        // A lookup without a key already proved the unencrypted connection works.
        lookup?.takeIf { mode == "plain" && host == candidate.host && port == candidate.port.toString() }?.let { state = ConnectState.Done(it); return }
        val probeKey = if (mode == "encrypted") decodeNoiseKey(key) else null
        val tried = mode
        state = ConnectState.Working(null)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                probeNative(e.host, e.port, probeKey, connectTimeoutMs = store.connection.connectTimeoutMs, onStage = { s -> scope.launch { (state as? ConnectState.Working)?.let { state = ConnectState.Working(s) } } })
            }
            val stage = (state as? ConnectState.Working)?.stage
            state = when (val step = afterProbe(tried, result)) {
                is ProbeStep.Connected -> ConnectState.Done(step.result)
                is ProbeStep.Ask -> {
                    if (step.mode != mode) pick(step.mode)
                    keyError = step.keyError; note = step.note; step.lookup?.let { lookup = it }
                    ConnectState.Input
                }
                is ProbeStep.Unreachable -> ConnectState.Problem(step.message, unreachable = true, stage = null)
                is ProbeStep.Failed -> ConnectState.Problem(step.message, unreachable = false, stage = stage)
            }
        }
    }

    fun addUntested() {
        missing()?.let { if (mode == "encrypted") keyError = it else note = it; return }
        state = ConnectState.Done(null, "Not tested: the app connects when the device is online.")
    }

    val done = state as? ConnectState.Done
    ScreenHeader(
        if (done != null) "Almost done" else "Add ${candidate.name}",
        subtitle = if (done != null) "Step 2 of 2 · Name and place" else "Step 1 of 2 · Connect",
        navigation = HeaderNavigation.close("Cancel", onBack),
    )
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).pageBottomPadding(), verticalArrangement = Arrangement.spacedBy(PageGap)) {
        if (done != null) {
            FinishStep(candidate, done, mode ?: "plain", store, dashboards, defaultDashboard, espAreaOf) { name, locationId, areaChoice, dashboardId ->
                val e = endpoint() ?: return@FinishStep
                val finalMode = if (web) (if (username.isNotBlank()) "web_auth" else "web") else mode ?: "plain"
                try {
                    if (finalMode == "encrypted") decodeNoiseKey(key)?.let { raw -> try { secrets.save(candidate.id, raw) } finally { raw.fill(0) } }
                    if (finalMode == "web_auth") {
                        val data = JSONObject().put("username", username.trim()).put("password", password).toString().toByteArray(Charsets.UTF_8)
                        try { secrets.save("web:${candidate.id}", data) } finally { data.fill(0) }
                    }
                } catch (_: Exception) { note = "Could not store the credentials securely. Try again."; state = ConnectState.Input; return@FinishStep }
                key = ""; password = ""
                onAdd(LocationStore.Device(candidate.id, name, joinAddress(e.host, e.port), finalMode, follow && candidate.followDiscovery, locationId, areaChoice), dashboardId)
            }
            return@Column
        }

        // The device being added: the same row as under "Found on this network", then what is known about it.
        val shown = candidate.copy(lookup = lookup)
        AppCard {
            AppListRow(candidate.name, candidateRowSummary(shown), leading = { CircleIcon(Icons.Default.Memory, MaterialTheme.colorScheme.primary) }) { EncryptionIcon(candidate.advert) }
        }
        DeviceInfoCard(candidateFacts(shown), infoOpen) { infoOpen = !infoOpen }

        when (val s = state) {
            is ConnectState.Working, is ConnectState.Problem -> {
                val stage = (s as? ConnectState.Working)?.stage ?: (s as? ConnectState.Problem)?.stage
                val steps = listOf(
                    ProgressStep("Reaching the device", host),
                    ProgressStep(if (mode == "encrypted") "Checking the encryption key" else "Opening the connection"),
                    ProgressStep("Reading its controls", "Lights, switches and sensors"),
                )
                val current = when (stage) { null -> 0; ProbeStage.REACHED -> 1; ProbeStage.HANDSHAKE_DONE, ProbeStage.LISTING -> 2 }
                PageSectionTitle("Connecting", Modifier.padding(top = GroupGap))
                AppCard {
                    Column(Modifier.padding(CardPadding), verticalArrangement = Arrangement.spacedBy(PageGap)) {
                        ProgressSteps(steps, current, failed = s is ConnectState.Problem)
                        if (s is ConnectState.Problem) Text(s.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    }
                }
                if (s is ConnectState.Problem) {
                    Button(onClick = ::connect, modifier = Modifier.fillMaxWidth()) { Text("Try again") }
                    if (s.unreachable) OutlinedButton(onClick = {
                        if (mode == null) { pick("encrypted"); note = "Choose how the device connects, then add it without testing." }
                        allowUntested = true; state = ConnectState.Input
                        if (missing() == null) addUntested()
                    }, modifier = Modifier.fillMaxWidth()) { Text("Add anyway, connect when it's online") }
                    TextButton(onClick = { state = ConnectState.Input }) { Text("Change connection settings") }
                } else OutlinedButton(onClick = { state = ConnectState.Input }) { Text("Cancel") }
                return@Column
            }
            else -> Unit
        }

        note?.let { NoteRow(Icons.Default.Info, it) }

        // Connection: type, then only what that type needs.
        PageSectionTitle("Connection", Modifier.padding(top = GroupGap))
        AppCard {
            val type = CONNECT_MODES.firstOrNull { it.first == mode }
            ConnectionTypeRow(type?.second ?: "Found out when connecting", type?.third ?: "The app asks for a key only if the device needs one", encrypted = mode == "encrypted") { choosingType = true }
            when {
                mode == "encrypted" && encryptedTooOld -> CardNote("Encrypted connections need Android 13 or newer.", MaterialTheme.colorScheme.error)
                mode == "encrypted" -> OutlinedTextField(
                    key, { key = it; keyError = null }, label = { Text("Encryption key") }, singleLine = true, isError = keyError != null,
                    visualTransformation = PasswordVisualTransformation(),
                    supportingText = { Text(keyError ?: "From api: encryption: key: in its ESPHome configuration, 44 characters ending in =") },
                    trailingIcon = { IconButton(onClick = { clipboard.getText()?.text?.trim()?.let { key = it; keyError = null } }) { Icon(Icons.Default.ContentPaste, contentDescription = "Paste key") } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { connect() }),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = CardPadding).padding(bottom = 8.dp),
                )
                web -> Column(Modifier.padding(start = CardPadding, end = CardPadding, bottom = CardPadding), verticalArrangement = Arrangement.spacedBy(PageGap)) {
                    OutlinedTextField(username, { username = it }, label = { Text("Username (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(password, { password = it }, label = { Text("Password (optional)") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                }
            }
            if (mode == "plain" || web) {
                RowDivider()
                UnencryptedConfirmation(
                    if (web) "The web server uses plain HTTP. Others on this Wi-Fi can see and control the device, and see the password if you use one."
                    else "Others on this Wi-Fi can see and control this device." + if (candidate.advert == EncryptionAdvert.AVAILABLE) " You can add an encryption key to its configuration later." else "",
                    confirmed,
                ) {
                    confirmed = it
                    if (it && note?.startsWith("Tick") == true) note = null
                    if (it && testProblem?.second?.startsWith("Tick") == true) testProblem = null
                }
            }
            if (!web) {
                RowDivider()
                val current = settingsKey()
                val ok = tested?.takeIf { it.first == current }?.second
                val problem = testProblem?.takeIf { it.first == current }?.second
                AppListRow(
                    "Test connection",
                    when {
                        testing -> "Connecting to the device…"
                        ok != null -> (if (ok.encrypted) "Connected securely" else "Connected without encryption") + " · ${ok.info.entityCount} controls and sensors"
                        problem != null -> problem
                        else -> "Connects once without adding the device"
                    },
                    leading = { CircleIcon(Icons.Default.NetworkCheck, ConnectionIconColor) },
                    onClick = if (!testing && !encryptedTooOld) ::test else null, summaryIsError = problem != null && !testing && ok == null,
                ) { if (testing) CircularProgressIndicator(Modifier.padding(end = 8.dp).size(20.dp), strokeWidth = 2.dp) }
            }
        }

        // Address: found by discovery or typed in.
        PageSectionTitle("Address", Modifier.padding(top = GroupGap))
        AddressCard(
            follow = if (candidate.followDiscovery) follow else null, onFollow = { follow = it },
            host = host, onHost = { host = it; lookup = null }, port = port, onPort = { port = it; lookup = null },
            hostEnabled = !(follow && candidate.followDiscovery),
        )

        Button(onClick = ::connect, enabled = !encryptedTooOld, modifier = Modifier.fillMaxWidth().padding(top = GroupGap)) { Text(if (web) "Continue" else "Connect") }
        if (allowUntested && !web) OutlinedButton(onClick = ::addUntested, modifier = Modifier.fillMaxWidth()) { Text("Add without testing") }
    }

    if (choosingType) ConnectionTypeDialog(CONNECT_MODES, selected = mode, onPick = { pick(it); choosingType = false }, onDismiss = { choosingType = false })
}

/** The explanation and the tick every unencrypted connection needs before it is used, inside the Connection card. */
@Composable
private fun UnencryptedConfirmation(text: String, confirmed: Boolean, onConfirm: (Boolean) -> Unit) =
    Column(Modifier.padding(start = CardPadding, end = CardPadding, top = 12.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(GroupGap)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(Icons.Default.LockOpen, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Column {
                Text("Not encrypted", style = MaterialTheme.typography.titleSmall)
                Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(Modifier.fillMaxWidth().clickable { onConfirm(!confirmed) }, verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = confirmed, onCheckedChange = onConfirm)
            Text("I understand, connect without encryption", style = MaterialTheme.typography.bodyMedium)
        }
    }

@Composable
private fun NoteRow(icon: ImageVector, text: String) = AppCard {
    Row(Modifier.padding(CardPadding), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** The Dashboard choice's "Don't add" key. */
private const val NO_DASHBOARD = "__none"

/** Step 2: what was found, then the name, the place (location and area) and the dashboard, as cards like Edit device. */
@Composable
private fun FinishStep(
    candidate: AddCandidate, done: ConnectState.Done, mode: String, store: LocationStore,
    dashboards: List<Pair<String, String>>, defaultDashboard: String, espAreaOf: (String) -> String?,
    onAdd: (name: String, locationId: String?, areaChoice: String?, dashboardId: String?) -> Unit,
) {
    val result = done.result
    // The area its ESPHome config reports; null when it was added without a test (known once it connects).
    val espArea = result?.info?.area
    var name by remember(candidate) { mutableStateOf(result?.info?.displayName?.ifBlank { null } ?: candidate.name) }
    var locationId by remember(candidate) { mutableStateOf<String?>(null) }
    var areaChoice by remember(candidate) { mutableStateOf<String?>(null) }
    // Settings › Devices › Add to the default dashboard says where the choice starts; null = not on any dashboard.
    var dashboardId by remember(candidate) { mutableStateOf(defaultDashboard.takeIf { store.deviceUi.addToDashboard && dashboards.any { it.first == defaultDashboard } }) }
    var choosingDashboard by remember { mutableStateOf(false) }
    val palette = LocalAppColors.current

    AppCard {
        val summary = if (result != null) listOfNotNull(
            "${result.info.entityCount} controls and sensors",
            result.info.esphomeVersion.takeIf { it.isNotBlank() }?.let { "ESPHome $it" },
        ).joinToString(" · ") + (entityKindsSummary(result.info.kinds).takeIf { it.isNotBlank() }?.let { "\n$it" } ?: "")
        else done.untestedNote.orEmpty()
        AppListRow(
            when {
                result == null -> if (mode == "web") "Web server" else candidate.name
                result.encrypted -> "Connected securely"
                else -> "Connected, not encrypted"
            },
            summary,
            leading = { if (result != null) CircleIcon(Icons.Default.CheckCircle, palette.online) else CircleIcon(Icons.Default.Memory, palette.settingsIcons[2]) },
        )
    }

    AppCard {
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(CardPadding))
    }

    PageSectionTitle("Place", Modifier.padding(top = GroupGap))
    PlaceCard(
        store.locations.map { it.id to it.name }, locationId, areaChoice, onChange = { l, a -> locationId = l; areaChoice = a },
        store.areas, espArea, createdWhen = "add the device", onCreateArea = store::addArea, onCreateLocation = store::addLocation,
        suggestedAreas = { loc -> Areas.suggested(store.areas, store.devices, loc, candidate.id, espArea, espAreaOf, store.deviceUi.suggestedAreas) },
    )

    PageSectionTitle("Dashboard", Modifier.padding(top = GroupGap))
    AppCard {
        val chosen = dashboards.firstOrNull { it.first == dashboardId }?.second
        AppListRow(chosen?.let { "Add to “$it”" } ?: "Don't add to a dashboard", if (chosen != null) "As a new section with its main controls" else "You can add its controls to a dashboard later",
            leading = { CircleIcon(Icons.Default.Dashboard, palette.settingsIcons[0]) }, onClick = { choosingDashboard = true }, chevron = true)
    }

    Button(onClick = { onAdd(name.trim().ifBlank { candidate.name }, locationId, areaChoice, dashboardId) }, modifier = Modifier.fillMaxWidth().padding(top = GroupGap)) { Text("Add device") }

    if (choosingDashboard) RadioListDialog(
        "Add to dashboard",
        listOf(Triple(NO_DASHBOARD, "Don't add", null)) + dashboards.map { (id, n) -> Triple(id, n, "Default".takeIf { id == defaultDashboard }) },
        selected = dashboardId ?: NO_DASHBOARD, onPick = { dashboardId = it.takeIf { k -> k != NO_DASHBOARD }; choosingDashboard = false }, onDismiss = { choosingDashboard = false },
    )
}

/**
 * Enter an address: one field (host, optionally :port). The app connects once without a key to learn the device's
 * name and whether it needs a key, then continues to the same connect step as a found device.
 */
@Composable
fun ManualAddressScreen(store: LocationStore, onBack: () -> Unit, onFound: (AddCandidate) -> Unit, onOpenDevice: (String) -> Unit) {
    BackHandler(onBack = onBack)
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var looking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var unreachable by remember { mutableStateOf<Endpoint?>(null) }
    /** A device already in the app at this address: offered to open instead of adding it twice. */
    var existing by remember { mutableStateOf<LocationStore.Device?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    fun candidate(e: Endpoint, name: String, advert: EncryptionAdvert, lookup: ProbeResult.Success? = null) =
        AddCandidate("manual:${UUID.randomUUID()}", name, e.host, e.port, advert, joinAddress(e.host, e.port), followDiscovery = false, lookup = lookup)

    fun find() {
        val e = parseAddressInput(text) ?: run { error = "Enter a host name or IP address, optionally with :port."; return }
        error = null; unreachable = null; existing = null
        existingDevice(store.devices, e)?.let { existing = it; return }
        looking = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { probeNative(e.host, e.port, null, connectTimeoutMs = store.connection.connectTimeoutMs) }
            looking = false
            // The same device saved under another address (e.g. its IP here, its host name in the app).
            existingDevice(store.devices, null, (result as? ProbeResult.Success)?.info?.name)?.let { existing = it; return@launch }
            when (val step = afterProbe(null, result)) {
                is ProbeStep.Ask -> onFound(candidate(e, step.lookup?.info?.displayName?.ifBlank { null } ?: e.host,
                    if (step.mode == "encrypted") EncryptionAdvert.REQUIRED else EncryptionAdvert.NONE, step.lookup))
                is ProbeStep.Connected -> onFound(candidate(e, step.result.info.displayName, EncryptionAdvert.NONE, step.result))
                is ProbeStep.Unreachable -> { error = "Nothing answered at ${joinAddress(e.host, e.port)}. Check the address and that the phone can reach that network."; unreachable = e }
                is ProbeStep.Failed -> error = step.message
            }
        }
    }

    ScreenHeader("Enter an address", subtitle = "For devices that are not found", navigation = HeaderNavigation.back("Back", onBack))
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).pageBottomPadding(), verticalArrangement = Arrangement.spacedBy(PageGap)) {
        OutlinedTextField(
            text, { text = it; error = null; unreachable = null; existing = null }, label = { Text("Address") }, singleLine = true, enabled = !looking,
            placeholder = { Text("kitchen-plug.local") }, isError = error != null && unreachable == null,
            supportingText = { Text("An IP address or host name. Add :port only if it is not $NATIVE_PORT.") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { find() }),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
        existing?.let { d ->
            NoteRow(Icons.Default.Info, "${d.name} is already in the app at this address.")
            OutlinedButton(onClick = { onOpenDevice(d.id) }, modifier = Modifier.fillMaxWidth()) { Text("Open ${d.name}") }
        }
        if (looking) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text("Looking for the device…", style = MaterialTheme.typography.bodyMedium)
        }
        error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        Button(onClick = ::find, enabled = !looking && text.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text(if (unreachable != null) "Try again" else "Find device") }
        unreachable?.let { e ->
            OutlinedButton(onClick = { onFound(candidate(e, e.host, EncryptionAdvert.UNKNOWN)) }, modifier = Modifier.fillMaxWidth()) { Text("Add it anyway") }
        }
        Text("The app connects once to read the device's name and whether it uses encryption, then asks only for what is missing. For a web server, use Add it anyway and pick Web server under Connection options.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
