package com.example.esphomecontroller

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Locations created on a fresh install (nothing saved yet); the user can rename or delete them. */
val DEFAULT_LOCATIONS = listOf("Home", "Office", "Car")

/**
 * Devices, locations and preferences. Devices belong to the app and are each assigned to at most one
 * location ([Device.locationId]); locations only organise devices. Dashboards are separate ([DashboardStore]).
 * Secrets live in [com.example.esphomecontroller.api.SecretStore].
 */
class LocationStore(private val prefs: SharedPreferences) {
    /** [mode] null means the connection type has not been chosen yet; [locationId] null means "no location". */
    data class Device(val id: String, val name: String, val address: String, val mode: String? = null, val followDiscovery: Boolean = !id.startsWith("manual:"), val locationId: String? = null) {
        val isWeb get() = mode == "web" || mode == "web_auth"
    }
    /** [devices] is derived: the app's devices assigned to this location, in dashboard order. */
    data class Location(val id: String, val name: String, val devices: List<Device> = emptyList())

    var theme by mutableStateOf(prefs.getString("theme", "system")?.takeIf { it in THEMES } ?: "system"); private set

    private var rawLocations by mutableStateOf<List<Location>>(emptyList())
    /** Every device in the app, in order; a location's dashboard order is this order filtered by location. */
    var devices by mutableStateOf<List<Device>>(emptyList()); private set
    val locations: List<Location> get() = rawLocations.map { h -> h.copy(devices = devices.filter { it.locationId == h.id }) }
    var selected by mutableStateOf(""); private set

    init {
        load()
        selected = prefs.getString("selected", null)?.takeIf { id -> rawLocations.any { it.id == id } } ?: rawLocations.first().id
    }

    val location: Location get() = locations.first { it.id == selected }

    /** Text labels under the bottom navigation icons (shown by default). */
    var navLabels by mutableStateOf(prefs.getBoolean("navLabels", true)); private set
    fun changeNavLabels(value: Boolean) { navLabels = value; prefs.edit().putBoolean("navLabels", value).apply() }
    /** Pure black background in the dark theme, for OLED screens. */
    var pureBlack by mutableStateOf(prefs.getBoolean("pureBlack", true)); private set
    fun changePureBlack(value: Boolean) { pureBlack = value; prefs.edit().putBoolean("pureBlack", value).apply() }
    /** Colour style (Settings › Appearance), saved by key; Graphite & Amber by default. */
    var style by mutableStateOf(AppStyle.of(prefs.getString("style", null))); private set
    fun changeStyle(value: AppStyle) { style = value; prefs.edit().putString("style", value.key).apply() }
    /** Defaults for device logs (Settings › Logs). */
    var logs by mutableStateOf(com.example.esphomecontroller.api.LogSettings.decode(prefs.getString("logs", null))); private set
    fun changeLogs(value: com.example.esphomecontroller.api.LogSettings) { logs = value; prefs.edit().putString("logs", com.example.esphomecontroller.api.LogSettings.encode(value)).apply() }
    /** Device page filters, confirmations and error display (Settings › Devices). */
    var deviceUi by mutableStateOf(DeviceSettings.decode(prefs.getString("deviceUi", null))); private set
    fun changeDeviceUi(value: DeviceSettings) { deviceUi = value; prefs.edit().putString("deviceUi", DeviceSettings.encode(value)).apply() }
    /** Keep the screen on while the app is in front (Settings › Appearance). */
    var keepScreenOn by mutableStateOf(prefs.getBoolean("keepScreenOn", false)); private set
    fun changeKeepScreenOn(value: Boolean) { keepScreenOn = value; prefs.edit().putBoolean("keepScreenOn", value).apply() }
    /** The tab the app opens on, and the last tab used (for [StartPage.LAST]). */
    var startPage by mutableStateOf(StartPage.of(prefs.getString("startPage", null))); private set
    fun changeStartPage(value: StartPage) { startPage = value; prefs.edit().putString("startPage", value.key).apply() }
    val lastPage: String? get() = prefs.getString("lastPage", null)
    fun rememberPage(name: String) { prefs.edit().putString("lastPage", name).apply() }
    /** Retries, timeouts and scans (Settings › Connections). */
    var connection by mutableStateOf(ConnectionSettings.decode(prefs.getString("connection", null))); private set
    fun changeConnection(value: ConnectionSettings) { val v = value.clamped(); connection = v; prefs.edit().putString("connection", ConnectionSettings.encode(v)).apply() }
    /** Look of the live sensor chart in the controls sheet (Settings › Chart). */
    var chart by mutableStateOf(com.example.esphomecontroller.api.ChartSettings.decode(prefs.getString("chart", null))); private set
    fun changeChart(value: com.example.esphomecontroller.api.ChartSettings) { chart = value; prefs.edit().putString("chart", com.example.esphomecontroller.api.ChartSettings.encode(value)).apply() }
    fun changeTheme(value: String) { if (value in THEMES) { theme = value; prefs.edit().putString("theme", value).apply() } }

    private fun parseDevice(o: JSONObject) = Device(
        o.getString("id"), o.getString("name"), o.getString("address"), o.optString("mode").takeIf { it in MODES },
        o.optBoolean("followDiscovery", !o.getString("id").startsWith("manual:")),
        if (o.has("locationId") && !o.isNull("locationId")) o.getString("locationId") else null,
    )

    private fun load() {
        val locationsJson = try { JSONArray(prefs.getString("locations", "[]")) } catch (_: Exception) { JSONArray() }
        val locations = mutableListOf<Location>()
        for (i in 0 until locationsJson.length()) {
            val obj = locationsJson.optJSONObject(i) ?: continue
            val id = obj.optString("id")
            if (id.isBlank()) continue
            locations += Location(id, obj.optString("name", "Location"))
        }
        if (locations.isEmpty()) DEFAULT_LOCATIONS.forEach { locations += Location(UUID.randomUUID().toString(), it) }
        rawLocations = locations
        val arr = try { JSONArray(prefs.getString("devices", "[]")) } catch (_: Exception) { JSONArray() }
        devices = (0 until arr.length()).mapNotNull { runCatching { parseDevice(arr.getJSONObject(it)) }.getOrNull() }
    }

    private fun save() {
        val locationsJson = JSONArray()
        rawLocations.forEach { h ->
            locationsJson.put(JSONObject().put("id", h.id).put("name", h.name))
        }
        val devicesJson = JSONArray()
        devices.forEach { d ->
            devicesJson.put(JSONObject().put("id", d.id).put("name", d.name).put("address", d.address).put("mode", d.mode)
                .put("followDiscovery", d.followDiscovery).put("locationId", d.locationId ?: JSONObject.NULL))
        }
        prefs.edit().putString("locations", locationsJson.toString()).putString("devices", devicesJson.toString()).putString("selected", selected).apply()
    }

    fun select(id: String) { if (rawLocations.any { it.id == id }) { selected = id; save() } }
    fun addLocation(name: String) { if (name.isNotBlank()) { val h = Location(UUID.randomUUID().toString(), name.trim()); rawLocations = rawLocations + h; selected = h.id; save() } }
    fun renameLocation(id: String, name: String) { if (name.isNotBlank()) { rawLocations = rawLocations.map { if (it.id == id) it.copy(name = name.trim()) else it }; save() } }
    /** Deleting a location keeps its devices in the app, no longer assigned to a location. */
    fun deleteLocation(id: String) {
        if (rawLocations.size <= 1) return
        rawLocations = rawLocations.filterNot { it.id == id }
        devices = devices.map { if (it.locationId == id) it.copy(locationId = null) else it }
        if (selected == id) selected = rawLocations.first().id
        save()
    }
    fun locationName(id: String?): String? = rawLocations.firstOrNull { it.id == id }?.name
    fun contains(deviceId: String) = devices.any { it.id == deviceId }

    fun putDevice(device: Device) {
        devices = if (devices.none { it.id == device.id }) devices + device else devices.map { if (it.id == device.id) device else it }
        save()
    }
    fun removeDevice(id: String) { devices = devices.filterNot { it.id == id }; save() }
    /**
     * Records a newly resolved address for a device that follows discovery. Web-server devices keep
     * their configured port. Persisting it means a device briefly missing from discovery keeps its last address.
     */
    fun applyDiscovered(serviceName: String, resolved: String) {
        val (host, _) = splitAddress(resolved)
        var changed = false
        val updated = devices.map { d ->
            if (d.id != serviceName || !d.followDiscovery) return@map d
            val address = if (!d.isWeb) resolved else splitAddress(d.address).second.toIntOrNull()?.let { joinAddress(host, it) } ?: return@map d
            if (address == d.address) d else { changed = true; d.copy(address = address) }
        }
        if (changed) { devices = updated; save() }
    }

    companion object {
        val THEMES = listOf("system", "light", "dark")
        val MODES = listOf("encrypted", "plain", "web", "web_auth")
    }
}
