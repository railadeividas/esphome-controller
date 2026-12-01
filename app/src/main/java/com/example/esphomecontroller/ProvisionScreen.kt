package com.example.esphomecontroller

import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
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
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.esphomecontroller.api.Improv
import com.example.esphomecontroller.api.isDppUri
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

private fun stateSummary(state: Improv.State?): String = when (state) {
    Improv.State.AUTHORIZATION_REQUIRED -> "Needs a button press on the device"
    Improv.State.PROVISIONING -> "Connecting to Wi-Fi…"
    Improv.State.PROVISIONED -> "Already set up"
    Improv.State.AUTHORIZED, null -> "Ready for Wi-Fi settings"
}

/**
 * Gets a device onto Wi-Fi: nearby Bluetooth devices that offer Improv Wi-Fi setup, or a Wi-Fi Easy Connect (DPP) QR code scanned from the device or its box.
 * Once the device is on the network, the normal discovery finds it ([onFinished]).
 */
@Composable
fun ProvisionScreen(onDismiss: () -> Unit, onFinished: () -> Unit) {
    val context = LocalContext.current
    val adapter = remember { bluetoothAdapter(context) }
    var selected by remember { mutableStateOf<ImprovDevice?>(null) }
    BackHandler { if (selected != null) selected = null else onDismiss() }
    ScreenHeader(
        "Set up new device", subtitle = selected?.name ?: "Send Wi-Fi settings to a device",
        navigation = HeaderNavigation.back("Back") { if (selected != null) selected = null else onDismiss() },
    )
    val device = selected
    if (device != null && adapter != null) WifiForm(device, adapter, onFinished) else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).pageBottomPadding(), verticalArrangement = Arrangement.spacedBy(PageGap)) {
        if (adapter != null) BluetoothSection(adapter, onSelect = { selected = it })
        else Text("This phone has no Bluetooth, so devices cannot be set up that way.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) QrSection(onFinished)
    }
}

@Composable
private fun BluetoothSection(adapter: BluetoothAdapter, onSelect: (ImprovDevice) -> Unit) {
    val context = LocalContext.current
    val scanner = remember(adapter) { ImprovScanner(adapter) }
    val found = remember { mutableStateMapOf<String, ImprovDevice>() }
    var message by remember { mutableStateOf<String?>(null) }
    var scanned by remember { mutableStateOf(false) }
    DisposableEffect(scanner) { onDispose { scanner.stop() } }

    fun scan() {
        message = null
        scanner.start(30_000, onFound = { found[it.address] = it }, onFailed = { message = it; scanned = true }, onStopped = { scanned = true })
    }
    val enable = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (adapter.isEnabled) scan() else message = "Bluetooth is off." }
    fun enableThenScan() {
        try { enable.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) } catch (_: ActivityNotFoundException) { message = "Turn Bluetooth on to look for devices." }
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.all { it }) { if (adapter.isEnabled) scan() else enableThenScan() }
        else message = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "Allow \"Nearby devices\" for this app to look for devices over Bluetooth." else "Allow location access to scan for Bluetooth devices."
    }
    fun requestScan() {
        if (!hasBluetoothPermissions(context)) permissions.launch(bluetoothPermissions())
        else if (!adapter.isEnabled) enableThenScan()
        else scan()
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        PageSectionTitle("Bluetooth", Modifier.weight(1f))
        if (scanner.scanning) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            TextButton(onClick = scanner::stop) { Text("Stop") }
        } else IconButton(onClick = ::requestScan) { Icon(Icons.Default.Refresh, contentDescription = "Search for devices") }
    }
    message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    val devices = found.values.sortedBy { it.name.lowercase() }
    if (devices.isEmpty()) {
        Text(
            if (scanned && !scanner.scanning) "No devices found. Power the device on near the phone; only devices that offer Wi-Fi setup over Bluetooth (ESPHome improv_ble) are listed."
            else "Search for devices that are waiting for Wi-Fi settings.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    devices.forEach { d ->
        Card(Modifier.fillMaxWidth(), shape = AppCardShape, colors = appCardColors(), elevation = appCardElevation(), border = appCardBorder()) {
            AppListRow(d.name, stateSummary(d.state), leading = { CircleIcon(Icons.Default.Bluetooth, MaterialTheme.colorScheme.primary) }, onClick = { scanner.stop(); onSelect(d) }, chevron = true)
        }
    }
}

/** Wi-Fi Easy Connect: scan the device's DPP QR code, then Android's own setup dialog sends it the phone's current Wi-Fi network. */
@Composable
private fun QrSection(onFinished: () -> Unit) {
    val context = LocalContext.current
    var message by remember { mutableStateOf<String?>(null) }
    val easyConnect = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) onFinished()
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
    PageSectionTitle("QR code", Modifier.padding(top = GroupGap))
    Card(Modifier.fillMaxWidth(), shape = AppCardShape, colors = appCardColors(), elevation = appCardElevation(), border = appCardBorder()) {
        AppListRow("Scan Wi-Fi Easy Connect code", "Join the device to the Wi-Fi network this phone is on", leading = { CircleIcon(Icons.Default.QrCodeScanner, MaterialTheme.colorScheme.primary) }, onClick = ::scan, chevron = true)
    }
    message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun WifiForm(device: ImprovDevice, adapter: BluetoothAdapter, onFinished: () -> Unit) {
    val context = LocalContext.current
    val provisioner = remember(device.address) { ImprovProvisioner(context.applicationContext, adapter) }
    DisposableEffect(provisioner) { onDispose { provisioner.close() } }
    var ssid by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    val status = provisioner.status
    val busy = status is ImprovStatus.Connecting || status is ImprovStatus.WaitingForAuthorization || status is ImprovStatus.Joining
    LaunchedEffect(status) { if (status is ImprovStatus.Done) onFinished() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).pageBottomPadding(), verticalArrangement = Arrangement.spacedBy(PageGap)) {
        Text("Enter the Wi-Fi network the device should join. The phone cannot read the password of a saved network, and the password is sent only to the device over Bluetooth.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(ssid, { ssid = it }, Modifier.fillMaxWidth(), label = { Text("Network name (SSID)") }, singleLine = true, enabled = !busy)
        OutlinedTextField(
            password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true, enabled = !busy,
            visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = { IconButton(onClick = { show = !show }) { Icon(if (show) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = if (show) "Hide password" else "Show password") } },
        )
        when (status) {
            ImprovStatus.Connecting -> Progress("Connecting to the device…")
            ImprovStatus.WaitingForAuthorization -> Progress("Press the button on the device to allow setup…")
            ImprovStatus.Joining -> Progress("The device is joining the network…")
            is ImprovStatus.Failed -> Text(status.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            else -> {}
        }
        Button(onClick = { provisioner.start(device.address, ssid, password) }, enabled = !busy && ssid.isNotBlank()) { Text(if (status is ImprovStatus.Failed) "Try again" else "Send Wi-Fi settings") }
    }
}

@Composable
private fun Progress(text: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
    Text(text, style = MaterialTheme.typography.bodyMedium)
}
