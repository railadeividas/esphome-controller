package com.example.esphomecontroller

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.esphomecontroller.api.Improv
import com.example.esphomecontroller.api.isDppUri
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

private fun stateSummary(state: Improv.State?): String = when (state) {
    Improv.State.AUTHORIZATION_REQUIRED -> "Waiting for Wi-Fi · needs a button press"
    Improv.State.PROVISIONING -> "Connecting to Wi-Fi…"
    Improv.State.PROVISIONED -> "Already on Wi-Fi"
    Improv.State.AUTHORIZED, null -> "Waiting for Wi-Fi settings"
}

/** How long a Bluetooth search for devices waiting for Wi-Fi runs; listed under Settings candidates in AGENTS.md. */
private const val BLUETOOTH_SCAN_MS = 30_000L

/** Removes a heading row's button touch padding from layout (48 dp target, 24 dp visible), so the gap below the heading stays PageGap. */
private val HeadingButtonTrim = 12.dp

/**
 * Set up a new device: gets a device onto Wi-Fi over Bluetooth (Improv) or with a Wi-Fi Easy Connect (DPP) QR code.
 * The Bluetooth search starts by itself once allowed; after the device joins Wi-Fi the app searches the network for it
 * and continues straight to adding it ([onFound]). A QR setup has no name to look for, so it returns to Add device
 * with a search ([onQrDone]).
 */
@Composable
fun ProvisionScreen(
    discovered: Map<String, DiscoveredDevice>, scan: ScanControls,
    onBack: () -> Unit, onFound: (DiscoveredDevice) -> Unit, onQrDone: () -> Unit,
) {
    val context = LocalContext.current
    val adapter = remember { bluetoothAdapter(context) }
    var selected by remember { mutableStateOf<ImprovDevice?>(null) }
    BackHandler { if (selected != null) selected = null else onBack() }
    val device = selected
    ScreenHeader(
        if (device == null) "Set up a new device" else "Wi-Fi for the device", subtitle = device?.name ?: "Put it on your Wi-Fi",
        navigation = HeaderNavigation.back("Back") { if (selected != null) selected = null else onBack() },
    )
    if (device != null && adapter != null) WifiSetup(device, adapter, discovered, scan, onFound, onCancel = { selected = null })
    else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).pageBottomPadding(), verticalArrangement = Arrangement.spacedBy(PageGap)) {
        Text("For a device that has ESPHome but is not on Wi-Fi yet. Power it on near the phone.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (adapter != null) BluetoothSection(adapter, onSelect = { selected = it })
        else Text("This phone has no Bluetooth, so devices cannot be set up that way.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PageSectionTitle("Other ways", Modifier.padding(top = GroupGap))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) QrRow(onQrDone)
        Text("Not listed? Bluetooth setup needs improv_ble (formerly esp32_improv) in the device's configuration, and a QR code needs wifi: dpp:. A device without ESPHome has to be flashed first.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun BluetoothSection(adapter: BluetoothAdapter, onSelect: (ImprovDevice) -> Unit) {
    val context = LocalContext.current
    val scanner = remember(adapter) { ImprovScanner(adapter) }
    val found = remember { mutableStateMapOf<String, ImprovDevice>() }
    var message by remember { mutableStateOf<String?>(null) }
    /** Guidance (Bluetooth off, permission declined), shown in secondary text; [message] is for failures. */
    var hint by remember { mutableStateOf<String?>(null) }
    var scanned by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(hasBluetoothPermissions(context)) }
    DisposableEffect(scanner) { onDispose { scanner.stop() } }

    fun scan() {
        message = null; hint = null
        scanner.start(BLUETOOTH_SCAN_MS, onFound = { found[it.address] = it }, onFailed = { message = it; scanned = true }, onStopped = { scanned = true })
    }
    val enable = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (adapter.isEnabled) scan() else hint = "Bluetooth is still off. Turn it on to look for devices." }
    fun enableThenScan() {
        try { enable.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) } catch (_: ActivityNotFoundException) { hint = "Turn Bluetooth on to look for devices." }
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        allowed = granted.values.all { it }
        if (allowed) { if (adapter.isEnabled) scan() else enableThenScan() }
        else hint = "Without this permission the app cannot look for devices over Bluetooth. You can still use a QR code."
    }
    // Searching starts by itself once the app may use Bluetooth and Bluetooth is on.
    LaunchedEffect(Unit) { if (allowed && adapter.isEnabled) scan() }

    Row(verticalAlignment = Alignment.CenterVertically) {
        PageSectionTitle("Nearby over Bluetooth", Modifier.weight(1f))
        if (scanner.scanning) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            TextButton(onClick = scanner::stop, modifier = Modifier.trimVertical(HeadingButtonTrim)) { Text("Stop") }
        } else if (allowed && adapter.isEnabled) IconButton(onClick = ::scan, modifier = Modifier.trimVertical(HeadingButtonTrim)) { Icon(Icons.Default.Refresh, contentDescription = "Search again") }
    }
    when {
        !allowed -> MessageCard(Icons.Default.Bluetooth, null,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "To find devices waiting for Wi-Fi, allow Nearby devices. The app uses it only on this page."
            else "To find devices waiting for Wi-Fi, allow location access. Android needs it for Bluetooth searches; the app does not use your location.") {
            Button(onClick = { permissions.launch(bluetoothPermissions()) }) { Text("Allow and search") }
        }
        !adapter.isEnabled -> MessageCard(Icons.Default.BluetoothDisabled, "Bluetooth is off", "Turn it on to look for devices waiting for Wi-Fi.") {
            Button(onClick = ::enableThenScan) { Text("Turn on and search") }
        }
    }
    hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    val devices = found.values.sortedBy { it.name.lowercase() }
    devices.forEach { d ->
        AppCard {
            AppListRow(d.name, stateSummary(d.state), leading = { CircleIcon(Icons.Default.Bluetooth, MaterialTheme.colorScheme.primary) }, onClick = { scanner.stop(); onSelect(d) }, chevron = true)
        }
    }
    if (allowed && adapter.isEnabled && devices.isEmpty()) {
        if (scanner.scanning) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text("Looking for devices waiting for Wi-Fi…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (scanned) {
            Text("No devices found. Keep the device powered on and close to the phone.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = ::scan) { Text("Search again") }
        }
    }
}

/** Wi-Fi Easy Connect: scan the device's DPP QR code, then Android's own setup dialog sends it the phone's current Wi-Fi network. */
@Composable
private fun QrRow(onDone: () -> Unit) {
    val context = LocalContext.current
    var message by remember { mutableStateOf<String?>(null) }
    val easyConnect = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) onDone()
        else message = "The device was not set up. Make sure the phone is on the Wi-Fi network the device should join, and try again."
    }
    fun scan() {
        message = null
        val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        GmsBarcodeScanning.getClient(context, options).startScan()
            .addOnSuccessListener { barcode ->
                val uri = barcode.rawValue
                if (uri == null || !isDppUri(uri)) { message = "That QR code is not a Wi-Fi Easy Connect code."; return@addOnSuccessListener }
                try {
                    easyConnect.launch(Intent(Settings.ACTION_PROCESS_WIFI_EASY_CONNECT_URI).setData(Uri.parse(uri.trim())))
                } catch (_: ActivityNotFoundException) { message = "This phone does not support Wi-Fi Easy Connect." }
            }
            // Cancelling the scanner is not an error; any other failure (such as missing Google Play services) is.
            .addOnFailureListener { if (it !is com.google.android.gms.common.api.ApiException || it.statusCode != 13) message = "Could not scan: ${it.localizedMessage ?: "scanner unavailable"}." }
    }
    AppCard {
        AppListRow("Scan its QR code", "Wi-Fi Easy Connect code on the device's screen or box", leading = { CircleIcon(Icons.Default.QrCodeScanner, MaterialTheme.colorScheme.primary) }, onClick = ::scan, chevron = true)
    }
    message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
}

/** The phone's current Wi-Fi name, or null when Android does not share it (no location permission, or Location off). */
@Suppress("DEPRECATION")
private fun currentSsid(context: Context): String? {
    val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return null
    return wifi.connectionInfo?.ssid?.removeSurrounding("\"")?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
}

/**
 * Sends the Wi-Fi settings, shows each step, then searches the network for the device and hands it to [onFound].
 * The form comes back with the device's message if a step fails.
 */
@Composable
private fun WifiSetup(device: ImprovDevice, adapter: BluetoothAdapter, discovered: Map<String, DiscoveredDevice>, scan: ScanControls, onFound: (DiscoveredDevice) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val provisioner = remember(device.address) { ImprovProvisioner(context.applicationContext, adapter) }
    DisposableEffect(provisioner) { onDispose { provisioner.close() } }
    var ssid by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var ssidMessage by remember { mutableStateOf<String?>(null) }
    var sawButtonStep by remember { mutableStateOf(device.state == Improv.State.AUTHORIZATION_REQUIRED) }
    var finding by remember { mutableStateOf(false) }
    var sawScan by remember { mutableStateOf(false) }
    val status = provisioner.status

    fun fillSsid() { ssid = currentSsid(context) ?: ssid.also { ssidMessage = "Android did not share the network name. Turn on Location, or type the name." } }
    val location = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) fillSsid() else ssidMessage = "Without location access Android does not share the network name. Type it instead."
    }

    LaunchedEffect(status) {
        if (status is ImprovStatus.WaitingForAuthorization) sawButtonStep = true
        if (status is ImprovStatus.Done && !finding) { finding = true; scan.start() }
    }
    LaunchedEffect(scan.scanning) { if (finding && scan.scanning) sawScan = true }
    val match = if (finding) findProvisioned(device.name, device.address, discovered.values) else null
    LaunchedEffect(match) { match?.let { scan.stop(); onFound(it) } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).pageBottomPadding(), verticalArrangement = Arrangement.spacedBy(PageGap)) {
        val busy = status is ImprovStatus.Connecting || status is ImprovStatus.WaitingForAuthorization || status is ImprovStatus.Joining
        if (busy || finding) {
            val steps = buildList {
                add(ProgressStep("Connect over Bluetooth"))
                if (sawButtonStep) add(ProgressStep("Press the button on the device", "It allows Wi-Fi setup for a short time"))
                add(ProgressStep("Join “$ssid”", "Usually 5 to 20 seconds"))
                add(ProgressStep("Find it on your network"))
            }
            val current = when {
                finding -> steps.lastIndex
                status is ImprovStatus.Connecting -> 0
                status is ImprovStatus.WaitingForAuthorization -> 1
                else -> steps.lastIndex - 1
            }
            val notFound = finding && sawScan && !scan.scanning && match == null
            ProgressSteps(steps, current, failed = notFound)
            if (notFound) {
                Text("${device.name} joined Wi-Fi but has not appeared on this network yet. It may still be starting, or the phone is on a different network.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = scan.start, modifier = Modifier.fillMaxWidth()) { Text("Search again") }
                OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Back") }
            } else Text("Keep the phone near the device. When it is on the network you continue straight to adding it.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }

        Text("The device joins this network. The password goes only to the device, over Bluetooth. Most devices need a 2.4 GHz network.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(ssid, { ssid = it; ssidMessage = null }, Modifier.fillMaxWidth(), label = { Text("Network name") }, singleLine = true)
        AssistChip(
            onClick = {
                ssidMessage = null
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) fillSsid()
                else location.launch(Manifest.permission.ACCESS_FINE_LOCATION)
            },
            label = { Text("Use this phone's network") }, leadingIcon = { Icon(Icons.Default.Wifi, contentDescription = null, Modifier.size(18.dp)) },
        )
        ssidMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        OutlinedTextField(
            password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true,
            visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = { IconButton(onClick = { show = !show }) { Icon(if (show) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = if (show) "Hide password" else "Show password") } },
        )
        if (status is ImprovStatus.Failed) Text(status.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        Button(onClick = { provisioner.start(device.address, ssid, password) }, enabled = ssid.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text(if (status is ImprovStatus.Failed) "Try again" else "Connect device to Wi-Fi")
        }
    }
}
