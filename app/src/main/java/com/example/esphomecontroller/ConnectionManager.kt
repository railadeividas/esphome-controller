package com.example.esphomecontroller

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.esphomecontroller.api.ConnectionState
import com.example.esphomecontroller.api.ControlSession
import com.example.esphomecontroller.api.DeviceSession
import com.example.esphomecontroller.api.Entity
import com.example.esphomecontroller.api.SecretStore
import com.example.esphomecontroller.api.WebSession
import com.example.esphomecontroller.api.mergeCachedEntities
import com.example.esphomecontroller.api.DeviceDetails
import com.example.esphomecontroller.api.sameEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.random.Random

/**
 * Owns device sessions for all of the app's devices. Each device connects, fails and retries
 * independently, so a change to one device never interrupts the others. Lives in a
 * ViewModel so sessions survive activity recreation; entity state is kept in memory only.
 */
class ConnectionManager(app: Application) : AndroidViewModel(app) {
    val secrets = SecretStore(app)
    val sessions = mutableStateMapOf<String, ControlSession>()
    /** Problems that need the user (missing key, bad address); not retried until settings change. */
    val setupErrors = mutableStateMapOf<String, String>()
    /** Last known entities per device id: metadata survives restarts (see [ControlCache]); states stay in memory. */
    private val cache = mutableStateMapOf<String, List<Entity>>()
    private val cachedDetails = mutableStateMapOf<String, DeviceDetails>()
    private val disk = ControlCache(java.io.File(app.noBackupFilesDir, "control-cache.json"))
    /** What was last written, without states, to avoid rewriting the file on every state update. */
    private var saved: Map<String, ControlCache.Entry> = emptyMap()
    private var saveJob: Job? = null
    private var pendingSave: Map<String, ControlCache.Entry>? = null
    /** Incremented when a device that follows discovery cannot be reached, so the UI can scan for its new address. */
    var discoveryRequests by mutableIntStateOf(0); private set
    /** Retry, timeout and keepalive settings (Settings › Connections); timeouts apply to the next connection. */
    var settings by mutableStateOf(ConnectionSettings())
    /** Show entities the firmware hides by default (Settings › Devices). */
    var showHidden by mutableStateOf(false)
    /** Log lines kept per connection (Settings › Logs); applies to the next connection. */
    var maxLogLines = com.example.esphomecontroller.api.MAX_LOG_LINES
    private var lastDiscoveryRequest = 0L

    /** Asks the UI for a silent network scan (new devices and moved addresses); close requests are merged. */
    private fun requestDiscovery(now: Long = SystemClock.elapsedRealtime(), force: Boolean = false) {
        if (!force && now - lastDiscoveryRequest < 10_000L) return
        lastDiscoveryRequest = now; discoveryRequests++
    }

    private fun clearRetry(id: String) { attempts.remove(id); nextAttempt.remove(id); gaveUp.remove(id); rescanned.remove(id) }
    /** Wall-clock time each device was last seen connected, in memory only. */
    private val lastSeen = mutableMapOf<String, Long>()
    fun lastSeen(deviceId: String): Long? = lastSeen[deviceId]

    private data class Target(val device: LocationStore.Device)
    private val targets = mutableMapOf<String, Target>()
    private val attempts = mutableMapOf<String, Int>()
    private val nextAttempt = mutableMapOf<String, Long>()
    /** Devices that connected at least once since their last manual retry; they get more tries after a drop. */
    private val connectedOnce = mutableSetOf<String>()
    /** Devices whose tries are used up; retried only on pull to refresh, a network change or an edit. */
    private val gaveUp = mutableStateMapOf<String, Unit>()
    /** True once the retries for this device are used up (observable, so the UI can offer pull to refresh). */
    fun hasGivenUp(deviceId: String) = deviceId in gaveUp
    private val rescanned = mutableSetOf<String>()
    /** Whether the app is visible; nothing connects otherwise. */
    private var active = true
    /** When the app was left (elapsed realtime), or null while it is visible. */
    private var inactiveSince: Long? = null

    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private var currentNetwork: Network? = null
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { viewModelScope.launch { onNetworkAvailable(network) } }
    }

    init {
        try { connectivity?.registerDefaultNetworkCallback(networkCallback) } catch (_: Exception) { /* Retries still recover without callbacks. */ }
        viewModelScope.launch { retryLoop() }
        viewModelScope.launch {
            saved = withContext(Dispatchers.IO) { disk.load() }
            saved.forEach { (key, entry) ->
                if (key !in cache && entry.entities.isNotEmpty()) cache[key] = entry.entities
                entry.details?.let { if (key !in cachedDetails) cachedDetails[key] = it }
            }
            snapshotFlow { sessions.mapValues { Triple(it.value.entities, it.value.entitiesComplete, it.value.details) } }.collect { snapshots ->
                snapshots.forEach { (id, snapshot) ->
                    val (entities, complete, details) = snapshot
                    val target = targets[id] ?: return@forEach
                    val key = id
                    val cached = cache[key].orEmpty()
                    // A complete listing replaces the saved controls so removed entities disappear; otherwise only add.
                    if (entities.isNotEmpty()) cache[key] = mergeCachedEntities(if (complete) cached.filter { c -> entities.any { sameEntity(c, it) } } else cached, entities)
                    details?.let { cachedDetails[key] = it }
                }
                scheduleSave()
            }
        }
    }


    /** Last known entities (for display) merged with the live ones. */
    fun entities(deviceId: String): List<Entity> =
        mergeCachedEntities(cache[deviceId].orEmpty(), sessions[deviceId]?.entities.orEmpty()).let { all -> if (showHidden) all else all.filterNot { it.hiddenByDefault } }

    /** Device details from the live session, or the saved copy while offline. */
    fun details(deviceId: String): DeviceDetails? = sessions[deviceId]?.details ?: cachedDetails[deviceId]

    fun forget(deviceId: String) {
        cache.remove(deviceId); cachedDetails.remove(deviceId)
        scheduleSave()
    }

    /** Writes changed metadata (never states) shortly after it changes. */
    private fun scheduleSave() {
        val entries = (cache.keys + cachedDetails.keys).associateWith { key ->
            ControlCache.Entry(cache[key].orEmpty().map { it.copy(state = null) }, cachedDetails[key])
        }
        // State updates arrive every second on some devices; only metadata changes restart the delay.
        if (entries == saved || entries == pendingSave) return
        pendingSave = entries
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(1000)
            withContext(Dispatchers.IO) { try { disk.save(entries) } catch (_: Exception) { /* The cache is only a convenience. */ } }
            saved = entries; pendingSave = null
        }
    }

    /** Reconciles sessions with the app's devices. Only devices whose connection settings changed are restarted. */
    fun sync(devices: List<LocationStore.Device>, active: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!active && inactiveSince == null) inactiveSince = now
        // After a long absence everything starts over; a short one keeps what the app had given up on.
        val away = if (active) inactiveSince?.let { now - it } else null
        if (active) inactiveSince = null
        this.active = active
        if (away != null && ReconnectPolicy.awayTooLong(away, settings)) {
            gaveUp.keys.toList().forEach { stop(it) }
            connectedOnce.clear()
        }
        // While the app is not visible nothing connects, but devices already given up keep their offline state.
        val wanted = if (active) devices.associateBy { it.id } else devices.filter { it.id in gaveUp }.associateBy { it.id }
        for ((id, target) in targets.toList()) {
            val device = wanted[id]
            if (device == null || !sameConnection(device, target.device)) stop(id, keepHistory = !active && devices.any { it.id == id })
            else targets[id] = target.copy(device = device)
        }
        for ((id, device) in wanted) if (id !in targets) { targets[id] = Target(device); setupErrors.remove(id) }
        connectDue()
    }

    /**
     * Pull to refresh: retries the given devices that are not connected right away, with a fresh round of tries.
     * Also scans the network when [scan] is set or when a retried device follows discovery (its address may have changed).
     */
    fun reconnectNow(deviceIds: Collection<String>, scan: Boolean = false) {
        var wantScan = scan
        for (id in deviceIds) {
            val target = targets[id] ?: continue
            if (sessions[id]?.connection is ConnectionState.Connected) continue
            sessions.remove(id)?.close(); clearRetry(id); connectedOnce.remove(id); setupErrors.remove(id)
            if (target.device.followDiscovery) wantScan = true
        }
        if (wantScan) requestDiscovery(force = true)
        connectDue()
    }

    /** Forces a fresh connection, for example after a key or password change. */
    fun reconnect(deviceId: String) {
        val target = targets[deviceId] ?: return
        stop(deviceId); targets[deviceId] = target; setupErrors.remove(deviceId)
        connectDue()
    }

    /** [keepHistory] keeps the fact that the device connected before, so it still gets the longer retry round. */
    private fun stop(id: String, keepHistory: Boolean = false) {
        targets.remove(id); sessions.remove(id)?.close(); setupErrors.remove(id)
        clearRetry(id); if (!keepHistory) connectedOnce.remove(id)
    }

    private fun sameConnection(a: LocationStore.Device, b: LocationStore.Device) = a.address == b.address && a.mode == b.mode

    private fun onNetworkAvailable(network: Network) {
        val changed = currentNetwork != null && currentNetwork != network
        currentNetwork = network
        for (id in targets.keys) {
            // Sockets opened on a previous network are unusable; failed ones may succeed now.
            if (changed || sessions[id]?.connection is ConnectionState.Failed) { sessions.remove(id)?.close(); clearRetry(id) }
        }
        connectDue()
    }

    private suspend fun retryLoop() {
        while (true) { connectDue(); delay(1000) }
    }

    /** Without any network there is nothing to reach; retries are not counted until one is available again. */
    private fun hasNetwork(): Boolean = try { connectivity?.activeNetwork != null } catch (_: Exception) { true }

    private fun connectDue() {
        val now = SystemClock.elapsedRealtime()
        if (!active || !hasNetwork()) return
        for ((id, target) in targets) {
            val session = sessions[id]
            (session?.connection as? ConnectionState.Failed)?.takeIf { it.needsSetup }?.let { failed ->
                // A wrong key or encryption mismatch will not fix itself; stop retrying until the settings change.
                setupErrors[id] = failed.reason; session.close(); sessions.remove(id); return@let
            }
            if (id in setupErrors) continue
            when (session?.connection) {
                is ConnectionState.Connected -> { clearRetry(id); connectedOnce.add(id); lastSeen[id] = System.currentTimeMillis(); continue }
                ConnectionState.Connecting -> continue
                else -> Unit
            }
            if (id in gaveUp) continue
            val tries = attempts[id] ?: 0
            if (session?.connection is ConnectionState.Failed) {
                if (ReconnectPolicy.shouldGiveUp(tries, id in connectedOnce, settings)) {
                    // Stop here: no more retries until the user pulls to refresh or the network changes.
                    gaveUp[id] = Unit
                    if (target.device.followDiscovery) requestDiscovery(now)
                    continue
                }
                // The first failure may mean the address changed: rescan once so the next try can use a fresh one.
                if (target.device.followDiscovery && rescanned.add(id)) requestDiscovery(now)
            }
            if (session?.connection is ConnectionState.Failed) {
                // The wait counts from the failure, not from the start of the attempt.
                val due = nextAttempt.getOrPut(id) { now + ReconnectPolicy.waitBeforeNextMs(tries, id in connectedOnce, settings) + Random.nextLong(0, settings.jitterS * 1000L + 1) }
                if (now < due) continue
            }
            session?.close(); sessions.remove(id)
            val replacement = when (val result = createSession(target.device)) {
                is SessionResult.Ready -> result.session
                is SessionResult.NeedsSetup -> { setupErrors[id] = result.message; continue }
            }
            sessions[id] = replacement
            attempts[id] = tries + 1
            nextAttempt.remove(id)
        }
    }

    private sealed interface SessionResult {
        data class Ready(val session: ControlSession) : SessionResult
        data class NeedsSetup(val message: String) : SessionResult
    }

    private fun timeouts() = DeviceSession.Timeouts(settings.connectTimeoutMs, settings.readTimeoutMs, settings.keepaliveMs)

    private fun createSession(device: LocationStore.Device): SessionResult {
        val (host, port) = splitAddress(device.address)
        val endpoint = parseEndpoint(host, port) ?: return SessionResult.NeedsSetup("Check the device address in settings")
        return try {
            when (device.mode) {
                "web" -> SessionResult.Ready(WebSession(endpoint.host, endpoint.port, null, null, settings.connectTimeoutS, maxLogLines))
                "web_auth" -> {
                    val bytes = secrets.load("web:${device.id}") ?: return SessionResult.NeedsSetup("Finish setup to connect")
                    val credentials = try { JSONObject(String(bytes, Charsets.UTF_8)) } finally { bytes.fill(0) }
                    SessionResult.Ready(WebSession(endpoint.host, endpoint.port, credentials.getString("username"), credentials.getString("password"), settings.connectTimeoutS, maxLogLines))
                }
                "plain" -> SessionResult.Ready(DeviceSession(endpoint.host, endpoint.port, null, timeouts(), maxLogLines))
                else -> {
                    // Legacy devices without a mode must not silently connect without encryption.
                    val raw = secrets.load(device.id) ?: return SessionResult.NeedsSetup("Finish setup to connect")
                    if (Build.VERSION.SDK_INT < 33) { raw.fill(0); return SessionResult.NeedsSetup("Encrypted connections need Android 13 or newer") }
                    SessionResult.Ready(DeviceSession(endpoint.host, endpoint.port, raw, timeouts(), maxLogLines))
                }
            }
        } catch (_: Exception) { SessionResult.NeedsSetup("Check the device connection settings") }
    }

    override fun onCleared() {
        try { connectivity?.unregisterNetworkCallback(networkCallback) } catch (_: Exception) {}
        sessions.values.forEach { it.close() }; sessions.clear(); targets.clear()
    }
}
