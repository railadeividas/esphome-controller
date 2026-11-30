package com.example.esphomecontroller

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.example.esphomecontroller.api.Improv
import java.util.UUID

/** The runtime permissions Bluetooth scanning and connecting need on this Android version. */
fun bluetoothPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

fun hasBluetoothPermissions(context: Context) = bluetoothPermissions().all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

fun bluetoothAdapter(context: Context): BluetoothAdapter? = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

/** A nearby device that advertises the Improv Wi-Fi service. */
class ImprovDevice(val address: String, val name: String, val state: Improv.State?)

/** Scans for Improv devices for a bounded time, like the network discovery scans. Callbacks arrive on the main thread. */
@SuppressLint("MissingPermission")
class ImprovScanner(private val adapter: BluetoothAdapter) {
    private val main = Handler(Looper.getMainLooper())
    private var callback: ScanCallback? = null
    private val stopRunnable = Runnable { stop() }
    var scanning by mutableStateOf(false); private set

    /** Returns false (and calls [onFailed]) when the scan could not start. Call only with the Bluetooth permissions granted and Bluetooth on. */
    fun start(durationMs: Long, onFound: (ImprovDevice) -> Unit, onFailed: (String) -> Unit, onStopped: () -> Unit = {}) {
        stop()
        val scanner = adapter.bluetoothLeScanner ?: return onFailed("Bluetooth is turned off.")
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val record = result.scanRecord
                val state = Improv.parseAdvertisement(record?.getServiceData(ParcelUuid(Improv.ADVERTISEMENT_DATA)))?.state
                onFound(ImprovDevice(result.device.address, record?.deviceName?.takeIf { it.isNotBlank() } ?: "Unnamed device", state))
            }
            override fun onScanFailed(errorCode: Int) {
                scanning = false; callback = null; main.removeCallbacks(stopRunnable)
                onFailed(if (errorCode == SCAN_FAILED_APPLICATION_REGISTRATION_FAILED || errorCode == SCAN_FAILED_INTERNAL_ERROR) "Bluetooth scan failed. Try turning Bluetooth off and on."
                    else "Bluetooth scan failed ($errorCode).")
            }
        }
        val filters = listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(Improv.SERVICE)).build())
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        try {
            scanner.startScan(filters, settings, cb)
        } catch (e: Exception) { return onFailed("Bluetooth scan unavailable: ${e.localizedMessage}") }
        callback = cb; scanning = true
        stopped = onStopped
        main.postDelayed(stopRunnable, durationMs)
    }

    private var stopped: () -> Unit = {}

    fun stop() {
        main.removeCallbacks(stopRunnable)
        val cb = callback ?: return
        callback = null; scanning = false
        try { adapter.bluetoothLeScanner?.stopScan(cb) } catch (_: Exception) {}
        stopped()
    }
}

/** Progress of sending Wi-Fi settings to one device. */
sealed interface ImprovStatus {
    data object Idle : ImprovStatus
    data object Connecting : ImprovStatus
    /** The device wants a physical confirmation (button press) before it accepts credentials. */
    data object WaitingForAuthorization : ImprovStatus
    data object Joining : ImprovStatus
    data object Done : ImprovStatus
    data class Failed(val message: String) : ImprovStatus
}

/**
 * Sends Wi-Fi credentials to one Improv device over GATT: connect, subscribe to the state and error characteristics, wait until the device is
 * authorized, write the Wi-Fi settings and wait for "provisioned" (or an error). The credentials only live in this object for the attempt and are never logged.
 */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
class ImprovProvisioner(private val context: Context, private val adapter: BluetoothAdapter) {
    private val main = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    private var rpc: BluetoothGattCharacteristic? = null
    private var packet: ByteArray? = null
    private var sent = false
    private val subscriptions = ArrayDeque<BluetoothGattCharacteristic>()
    private var stateCharacteristic: BluetoothGattCharacteristic? = null
    private val timeout = Runnable { fail("The device did not answer in time. Check the password and try again.") }
    var status by mutableStateOf<ImprovStatus>(ImprovStatus.Idle); private set

    private val terminal get() = status is ImprovStatus.Done || status is ImprovStatus.Failed || status is ImprovStatus.Idle

    fun start(address: String, ssid: String, password: String) {
        close()
        packet = try { Improv.wifiSettings(ssid, password) } catch (e: IllegalArgumentException) { return fail(e.message ?: "Invalid Wi-Fi settings.") }
        sent = false
        status = ImprovStatus.Connecting
        main.postDelayed(timeout, CONNECT_TIMEOUT_MS)
        gatt = try { adapter.getRemoteDevice(address).connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE) } catch (e: Exception) { null }
        if (gatt == null) fail("Could not connect to the device.")
    }

    /** Disconnects and forgets the credentials; safe to call at any time. */
    fun close() {
        main.removeCallbacks(timeout)
        packet?.fill(0); packet = null
        val g = gatt; gatt = null; rpc = null; stateCharacteristic = null; subscriptions.clear()
        try { g?.disconnect(); g?.close() } catch (_: Exception) {}
        status = ImprovStatus.Idle
    }

    private fun fail(message: String) {
        if (status is ImprovStatus.Done) return
        main.removeCallbacks(timeout)
        packet?.fill(0); packet = null
        val g = gatt; gatt = null
        try { g?.disconnect(); g?.close() } catch (_: Exception) {}
        status = ImprovStatus.Failed(message)
    }

    private fun succeed() {
        main.removeCallbacks(timeout)
        packet?.fill(0); packet = null
        status = ImprovStatus.Done
        val g = gatt; gatt = null
        try { g?.disconnect(); g?.close() } catch (_: Exception) {}
    }

    private fun onState(code: Int) {
        if (terminal) return
        when (Improv.State.of(code)) {
            Improv.State.AUTHORIZATION_REQUIRED -> status = ImprovStatus.WaitingForAuthorization
            Improv.State.AUTHORIZED -> {
                if (!sent) send() else if (status == ImprovStatus.WaitingForAuthorization) status = ImprovStatus.Joining
            }
            Improv.State.PROVISIONING -> { status = ImprovStatus.Joining }
            // A device that is already provisioned is offered the new settings anyway; it answers with an error if it refuses.
            Improv.State.PROVISIONED -> if (sent) succeed() else send()
            null -> {}
        }
    }

    private fun send() {
        val g = gatt ?: return
        val c = rpc ?: return
        val data = packet ?: return
        sent = true
        status = ImprovStatus.Joining
        main.removeCallbacks(timeout); main.postDelayed(timeout, JOIN_TIMEOUT_MS)
        c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        c.value = data
        if (!g.writeCharacteristic(c)) fail("Could not send the Wi-Fi settings.")
    }

    private fun subscribeNext(g: BluetoothGatt) {
        val c = subscriptions.removeFirstOrNull()
        if (c == null) { g.readCharacteristic(stateCharacteristic); return }
        g.setCharacteristicNotification(c, true)
        val d = c.getDescriptor(CCCD) ?: return fail("The device does not support notifications.")
        d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        if (!g.writeDescriptor(d)) fail("Could not subscribe to the device.")
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) { main.post {
            if (g != gatt) return@post
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) { if (!g.requestMtu(185)) g.discoverServices() }
            else if (newState == BluetoothProfile.STATE_DISCONNECTED && !terminal) fail("The Bluetooth connection to the device was lost.")
        } }
        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) { main.post { if (g == gatt) g.discoverServices() } }
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) { main.post {
            if (g != gatt) return@post
            val service = g.getService(Improv.SERVICE) ?: return@post fail("This device does not offer Wi-Fi setup over Bluetooth.")
            val state = service.getCharacteristic(Improv.CURRENT_STATE)
            val error = service.getCharacteristic(Improv.ERROR_STATE)
            rpc = service.getCharacteristic(Improv.RPC_COMMAND)
            if (state == null || error == null || rpc == null) return@post fail("The device's Wi-Fi setup service is incomplete.")
            stateCharacteristic = state
            subscriptions.clear(); subscriptions.addLast(state); subscriptions.addLast(error)
            subscribeNext(g)
        } }
        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) { main.post {
            if (g != gatt) return@post
            if (status != BluetoothGatt.GATT_SUCCESS) fail("Could not subscribe to the device.") else subscribeNext(g)
        } }
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            val value = c.value
            main.post { if (g == gatt && status == BluetoothGatt.GATT_SUCCESS && c.uuid == Improv.CURRENT_STATE && value != null && value.isNotEmpty()) onState(value[0].toInt() and 0xFF) }
        }
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            val value = c.value
            main.post {
                if (g != gatt || value == null || value.isEmpty()) return@post
                val code = value[0].toInt() and 0xFF
                when (c.uuid) {
                    Improv.CURRENT_STATE -> onState(code)
                    Improv.ERROR_STATE -> if (code != Improv.Error.NONE.code && !terminal) fail(Improv.Error.of(code).message)
                }
            }
        }
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) { main.post {
            if (g == gatt && status != BluetoothGatt.GATT_SUCCESS && !terminal) fail("Could not send the Wi-Fi settings.")
        } }
    }

    private companion object {
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        const val CONNECT_TIMEOUT_MS = 20_000L
        const val JOIN_TIMEOUT_MS = 40_000L
    }
}
