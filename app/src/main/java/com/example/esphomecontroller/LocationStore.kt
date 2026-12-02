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
 * Devices, locations, areas and preferences. Devices belong to the app and are each assigned to at most one
 * location ([Device.locationId]); locations only organise devices and each has its own [Area]s (rules in [Areas]).
 * Dashboards are separate ([DashboardStore]).
 * Secrets live in [com.example.esphomecontroller.api.SecretStore].
 */
class LocationStore(private val prefs: SharedPreferences) {
    /**
     * [mode] null means the connection type has not been chosen yet; [locationId] null means "no location".
     * [areaChoice]: null = the area its ESPHome config reports, [AREA_NONE], or the id of an area of its location.
     */
    data class Device(val id: String, val name: String, val address: String, val mode: String? = null, val followDiscovery: Boolean = !id.startsWith("manual:"), val locationId: String? = null, val areaChoice: String? = null) {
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
    /** Areas of every location, saved in the `areas` preference. */
    var areas by mutableStateOf<List<Area>>(emptyList()); private set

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
        if (o.has("area") && !o.isNull("area")) o.getString("area") else null,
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
        val areasJson = try { JSONArray(prefs.getString("areas", "[]")) } catch (_: Exception) { JSONArray() }
        val ids = locations.map { it.id }.toSet()
        areas = (0 until areasJson.length()).mapNotNull { i ->
            val o = areasJson.optJSONObject(i) ?: return@mapNotNull null
            Area(o.optString("id"), o.optString("locationId"), o.optString("name"), o.optString("source").ifBlank { null })
                .takeIf { it.id.isNotBlank() && it.name.isNotBlank() && it.locationId in ids }
        }
    }

    private fun save() {
        val locationsJson = JSONArray()
        rawLocations.forEach { h ->
            locationsJson.put(JSONObject().put("id", h.id).put("name", h.name))
        }
        val devicesJson = JSONArray()
        devices.forEach { d ->
            devicesJson.put(JSONObject().put("id", d.id).put("name", d.name).put("address", d.address).put("mode", d.mode)
                .put("followDiscovery", d.followDiscovery).put("locationId", d.locationId ?: JSONObject.NULL).put("area", d.areaChoice ?: JSONObject.NULL))
        }
        val areasJson = JSONArray()
        areas.forEach { a -> areasJson.put(JSONObject().put("id", a.id).put("locationId", a.locationId).put("name", a.name).put("source", a.source ?: "")) }
        prefs.edit().putString("locations", locationsJson.toString()).putString("devices", devicesJson.toString()).putString("areas", areasJson.toString())
            .putString("selected", selected).apply()
    }

    fun select(id: String) { if (rawLocations.any { it.id == id }) { selected = id; save() } }
    /** Adds a location and returns its id, or null for an empty name. */
    fun addLocation(name: String): String? {
        if (name.isBlank()) return null
        val h = Location(UUID.randomUUID().toString(), name.trim()); rawLocations = rawLocations + h; selected = h.id; save(); return h.id
    }
    fun renameLocation(id: String, name: String) { if (name.isNotBlank()) { rawLocations = rawLocations.map { if (it.id == id) it.copy(name = name.trim()) else it }; save() } }
    /** Deleting a location keeps its devices in the app, no longer assigned to a location. */
    fun deleteLocation(id: String) {
        if (rawLocations.size <= 1) return
        rawLocations = rawLocations.filterNot { it.id == id }
        areas = areas.filterNot { it.locationId == id }
        devices = devices.map { if (it.locationId == id) it.copy(locationId = null, areaChoice = null) else it }
        if (selected == id) selected = rawLocations.first().id
        save()
    }
    fun locationName(id: String?): String? = rawLocations.firstOrNull { it.id == id }?.name
    fun contains(deviceId: String) = devices.any { it.id == deviceId }

    fun putDevice(device: Device) {
        // A chosen area belongs to one location; after a move the device follows its ESPHome area there.
        val choice = device.areaChoice
        val keep = choice == null || choice == AREA_NONE || areas.any { it.id == choice && it.locationId == device.locationId }
        val saved = if (keep) device else device.copy(areaChoice = null)
        devices = if (devices.none { it.id == saved.id }) devices + saved else devices.map { if (it.id == saved.id) saved else it }
        save()
    }
    /** Areas of one location, by name. */
    fun areasOf(locationId: String): List<Area> = areas.filter { it.locationId == locationId }.sortedBy { it.name.lowercase() }
    /** The area [device] is in, given the area its ESPHome config reports ([espArea], null while unknown). */
    fun areaOf(device: Device, espArea: String?): Area? = Areas.resolve(device, areas, espArea)
    /** Creates the automatic areas devices report (see [Areas.sync]). */
    fun syncAreas(espArea: (String) -> String?) {
        val updated = Areas.sync(areas, devices, espArea) { UUID.randomUUID().toString() }
        if (updated !== areas) { areas = updated; save() }
    }
    /** A new area made by the user, or null when the name is empty or taken in that location. */
    fun addArea(locationId: String, name: String): Area? {
        if (rawLocations.none { it.id == locationId } || Areas.nameError(areas, locationId, name) != null) return null
        val area = Area(UUID.randomUUID().toString(), locationId, name.trim().replace(Regex("\\s+"), " "))
        areas = areas + area; save(); return area
    }
    /** Renames an area; an automatic one keeps its ESPHome source, so its devices stay in it. */
    fun renameArea(id: String, name: String): Boolean {
        val area = areas.firstOrNull { it.id == id } ?: return false
        if (Areas.nameError(areas, area.locationId, name, exceptId = id) != null) return false
        areas = areas.map { if (it.id == id) it.copy(name = name.trim().replace(Regex("\\s+"), " ")) else it }; save(); return true
    }
    /** Deletes an area that has no devices; refuses (false) while any device is in it. */
    fun deleteArea(id: String, espArea: (String) -> String?): Boolean {
        val area = areas.firstOrNull { it.id == id } ?: return false
        if (Areas.members(area, devices, areas, espArea).isNotEmpty()) return false
        areas = areas.filterNot { it.id == id }
        devices = devices.map { if (it.areaChoice == id) it.copy(areaChoice = null) else it }
        save(); return true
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
