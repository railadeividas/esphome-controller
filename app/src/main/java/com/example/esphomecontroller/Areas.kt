package com.example.esphomecontroller

/**
 * An area inside one location (Settings › Locations › location). [source] is the normalised ESPHome area name an
 * automatic area was created from; it stays when the area is renamed, so devices reporting the old name keep
 * landing in it. Areas the user creates have no source. The same name can exist in two locations as two areas.
 */
data class Area(val id: String, val locationId: String, val name: String, val source: String? = null) {
    val automatic: Boolean get() = source != null
}

/** [LocationStore.Device.areaChoice] for "No area". null means "same as the device's ESPHome area"; anything else is an area id. */
const val AREA_NONE = "none"

/** One location's devices on the Devices tab, split into area groups; a null [Subgroup.title] means no heading. */
data class DeviceGroup(val locationId: String?, val title: String, val subgroups: List<Subgroup>) {
    data class Subgroup(val title: String?, val devices: List<LocationStore.Device>)
}

/**
 * Pure area rules, kept apart from storage and UI so they can be unit-tested. [espArea] is the area the device's
 * ESPHome configuration reports (`area:` or `suggested_area`): null while unknown (never connected), blank when none.
 */
object Areas {
    private val spaces = Regex("\\s+")

    /** Case and extra spaces do not matter: "Living  room" and "living Room" are the same area. */
    fun normalize(name: String?): String = name.orEmpty().trim().replace(spaces, " ").lowercase()

    private fun tidy(name: String) = name.trim().replace(spaces, " ")

    /** The area of [locationId] that an ESPHome area name belongs to: the one created from it, else one with that name. */
    fun matching(areas: List<Area>, locationId: String, espArea: String?): Area? {
        val n = normalize(espArea)
        if (n.isEmpty()) return null
        val here = areas.filter { it.locationId == locationId }
        return here.firstOrNull { it.source == n } ?: here.firstOrNull { normalize(it.name) == n }
    }

    /**
     * Adds an automatic area for every device that follows its ESPHome area when its location has no matching area.
     * Returns [areas] itself when nothing was added.
     */
    fun sync(areas: List<Area>, devices: List<LocationStore.Device>, espArea: (String) -> String?, newId: () -> String): List<Area> {
        var result = areas
        for (d in devices) {
            val location = d.locationId ?: continue
            if (d.areaChoice != null) continue
            val reported = espArea(d.id)
            if (normalize(reported).isEmpty() || matching(result, location, reported) != null) continue
            result = result + Area(newId(), location, tidy(reported!!), normalize(reported))
        }
        return result
    }

    /** The area a device is in: none without a location; its chosen area; otherwise the one matching its ESPHome area. */
    fun resolve(device: LocationStore.Device, areas: List<Area>, espArea: String?): Area? {
        val location = device.locationId ?: return null
        return when (val choice = device.areaChoice) {
            null -> matching(areas, location, espArea)
            AREA_NONE -> null
            // A chosen area that no longer exists (or belongs elsewhere) falls back to following ESPHome.
            else -> areas.firstOrNull { it.id == choice && it.locationId == location } ?: matching(areas, location, espArea)
        }
    }

    fun members(area: Area, devices: List<LocationStore.Device>, areas: List<Area>, espArea: (String) -> String?): List<LocationStore.Device> =
        devices.filter { it.locationId == area.locationId && resolve(it, areas, espArea(it.id))?.id == area.id }

    /** Whether a picker item named [name] matches the search [query] (case and extra spaces ignored; empty matches all). */
    fun matchesQuery(name: String, query: String): Boolean = normalize(name).contains(normalize(query))

    /**
     * Areas of [locationId] to offer first in the area picker of device [deviceId]: the one its ESPHome config
     * reports ([espArea]), then the areas most used by the location's other devices, at most [limit] in all.
     */
    fun suggested(
        areas: List<Area>, devices: List<LocationStore.Device>, locationId: String, deviceId: String, espArea: String?,
        espAreaOf: (String) -> String?, limit: Int,
    ): List<Area> {
        if (limit <= 0) return emptyList()
        val reported = matching(areas, locationId, espArea)
        val used = devices.filter { it.id != deviceId && it.locationId == locationId }
            .mapNotNull { resolve(it, areas, espAreaOf(it.id)) }
            .groupingBy { it }.eachCount()
            .entries.sortedWith(compareByDescending<Map.Entry<Area, Int>> { it.value }.thenBy { it.key.name.lowercase() })
            .map { it.key }
        return (listOfNotNull(reported) + used).distinctBy { it.id }.take(limit)
    }

    /** Why a device that has a location is in no area, for the location page. */
    fun noAreaReason(device: LocationStore.Device, espArea: String?): String = when {
        device.areaChoice == AREA_NONE -> "Set to No area"
        espArea == null -> "Area not known until it connects"
        espArea.isBlank() -> "No area in its ESPHome config"
        else -> "Its ESPHome config says “${tidy(espArea)}”"
    }

    /** Why [name] cannot be used for a new or renamed area of [locationId], or null when it can. */
    fun nameError(areas: List<Area>, locationId: String, name: String, exceptId: String? = null): String? = when {
        normalize(name).isEmpty() -> "Enter a name"
        areas.any { it.locationId == locationId && it.id != exceptId && normalize(it.name) == normalize(name) } -> "This location already has an area with this name"
        else -> null
    }

    /**
     * The Devices tab's groups: one per location with devices, in location order, then "No location". With [byArea]
     * each location is split by area (by name, "No area" last); a location without areas gets one group with no heading.
     */
    fun group(devices: List<LocationStore.Device>, locations: List<LocationStore.Location>, areaOf: (LocationStore.Device) -> Area?, byArea: Boolean): List<DeviceGroup> {
        val groups = locations.mapNotNull { l ->
            val here = devices.filter { it.locationId == l.id }
            if (here.isEmpty()) return@mapNotNull null
            if (!byArea) return@mapNotNull DeviceGroup(l.id, l.name, listOf(DeviceGroup.Subgroup(null, here)))
            val byAreaName = here.groupBy { areaOf(it) }
            val named = byAreaName.keys.filterNotNull().sortedBy { it.name.lowercase() }.map { DeviceGroup.Subgroup(it.name, byAreaName.getValue(it)) }
            val none = byAreaName[null].orEmpty()
            val subgroups = if (named.isEmpty()) listOf(DeviceGroup.Subgroup(null, none))
                else named + listOfNotNull(none.takeIf { it.isNotEmpty() }?.let { DeviceGroup.Subgroup("No area", it) })
            DeviceGroup(l.id, l.name, subgroups)
        }
        val known = locations.map { it.id }.toSet()
        val homeless = devices.filter { it.locationId == null || it.locationId !in known }
        return groups + listOfNotNull(homeless.takeIf { it.isNotEmpty() }?.let { DeviceGroup(null, "No location", listOf(DeviceGroup.Subgroup(null, it))) })
    }
}
