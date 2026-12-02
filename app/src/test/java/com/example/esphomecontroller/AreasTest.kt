package com.example.esphomecontroller

import android.content.SharedPreferences
import org.junit.Assert.*
import org.junit.Test

class AreasTest {
    private fun dev(id: String, location: String?, choice: String? = null) = LocationStore.Device(id, id, "192.0.2.1:6053", "plain", locationId = location, areaChoice = choice)
    private var next = 0
    private val newId = { "a${++next}" }

    @Test fun suggestedPutsTheEsphomeAreaFirstThenTheMostUsed() {
        val areas = listOf(Area("k", "home", "Kitchen", "kitchen"), Area("l", "home", "Living room"), Area("b", "home", "Bedroom"), Area("o", "office", "Desk"))
        val devices = listOf(dev("me", "home"), dev("a", "home", "l"), dev("b", "home", "l"), dev("c", "home", "b"), dev("d", "office", "o"), dev("e", "home"))
        val reported = mapOf("e" to "Kitchen")
        // The device's own ESPHome area first, then by use (Living room 2, Bedroom 1; Kitchen is already listed).
        assertEquals(listOf("k", "l", "b"), Areas.suggested(areas, devices, "home", "me", "kitchen", reported::get, 3).map { it.id })
        assertEquals(listOf("k"), Areas.suggested(areas, devices, "home", "me", "kitchen", reported::get, 1).map { it.id })
        // Unknown ESPHome area: only used areas, ties by name; the device itself and other locations are not counted.
        assertEquals(listOf("l", "b", "k"), Areas.suggested(areas, devices, "home", "me", null, reported::get, 5).map { it.id })
        assertTrue(Areas.suggested(areas, devices, "home", "me", "kitchen", reported::get, 0).isEmpty())
        assertEquals(listOf("o"), Areas.suggested(areas, devices, "office", "x", null, reported::get, 3).map { it.id })
    }

    @Test fun searchIgnoresCaseAndSpaces() {
        assertTrue(Areas.matchesQuery("Living room", "  LIVING  r"))
        assertTrue(Areas.matchesQuery("Kitchen", ""))
        assertFalse(Areas.matchesQuery("Kitchen", "bed"))
    }

    @Test fun matchingIgnoresCaseAndSpacesAndStaysInsideTheLocation() {
        val areas = listOf(Area("k", "home", "Kitchen", "kitchen"), Area("o", "office", "Living room"))
        assertEquals("k", Areas.matching(areas, "home", "  KITCHEN ")?.id)
        assertEquals("o", Areas.matching(areas, "office", "living   Room")?.id)
        assertNull(Areas.matching(areas, "home", "Living room"))
        assertNull(Areas.matching(areas, "home", ""))
        assertNull(Areas.matching(areas, "home", null))
    }

    @Test fun syncCreatesOneAutomaticAreaPerReportedNameAndLocation() {
        val devices = listOf(dev("plug", "home"), dev("fan", "home"), dev("lamp", "office"), dev("pump", null), dev("relay", "home"), dev("chosen", "home", AREA_NONE))
        val reported = mapOf("plug" to "Living Room", "fan" to " living  room", "lamp" to "Living Room", "pump" to "Garden", "relay" to "", "chosen" to "Attic")
        val areas = Areas.sync(emptyList(), devices, reported::get, newId)
        assertEquals(listOf(Area("a1", "home", "Living Room", "living room"), Area("a2", "office", "Living Room", "living room")), areas)
        // Nothing new: the same list comes back, so the store does not save.
        assertSame(areas, Areas.sync(areas, devices, reported::get, newId))
        // A device not known yet (null) or without a location creates nothing.
        assertTrue(Areas.sync(emptyList(), listOf(dev("x", "home")), { null }, newId).isEmpty())
    }

    @Test fun userAreaWithTheSameNameIsUsedInsteadOfCreatingOne() {
        val mine = listOf(Area("m", "home", "Kitchen"))
        assertSame(mine, Areas.sync(mine, listOf(dev("plug", "home")), { "kitchen" }, newId))
        assertEquals("m", Areas.resolve(dev("plug", "home"), mine, "kitchen")?.id)
    }

    @Test fun renamedAutomaticAreaKeepsItsDevices() {
        val renamed = listOf(Area("a", "home", "Lounge", "living room"))
        assertEquals("a", Areas.resolve(dev("plug", "home"), renamed, "Living Room")?.id)
        assertSame(renamed, Areas.sync(renamed, listOf(dev("plug", "home")), { "Living Room" }, newId))
    }

    @Test fun resolveFollowsChoices() {
        val areas = listOf(Area("k", "home", "Kitchen", "kitchen"), Area("b", "home", "Bedroom"), Area("x", "office", "Desk"))
        assertEquals("k", Areas.resolve(dev("d", "home"), areas, "Kitchen")?.id)
        assertEquals("b", Areas.resolve(dev("d", "home", "b"), areas, "Kitchen")?.id)
        assertNull(Areas.resolve(dev("d", "home", AREA_NONE), areas, "Kitchen"))
        assertNull(Areas.resolve(dev("d", null, "b"), areas, "Kitchen"))
        // A choice from another location, or one that was deleted, falls back to the ESPHome area.
        assertEquals("k", Areas.resolve(dev("d", "home", "x"), areas, "Kitchen")?.id)
        assertEquals("k", Areas.resolve(dev("d", "home", "gone"), areas, "Kitchen")?.id)
    }

    @Test fun namesMustBeUniqueWithinALocation() {
        val areas = listOf(Area("k", "home", "Kitchen"))
        assertNotNull(Areas.nameError(areas, "home", " kitchen "))
        assertNotNull(Areas.nameError(areas, "home", "  "))
        assertNull(Areas.nameError(areas, "office", "Kitchen"))
        assertNull(Areas.nameError(areas, "home", "KITCHEN", exceptId = "k"))
    }

    @Test fun noAreaReasons() {
        assertEquals("Set to No area", Areas.noAreaReason(dev("d", "home", AREA_NONE), "Kitchen"))
        assertEquals("Area not known until it connects", Areas.noAreaReason(dev("d", "home"), null))
        assertEquals("No area in its ESPHome config", Areas.noAreaReason(dev("d", "home"), ""))
    }

    @Test fun devicesAreGroupedByLocationThenAreaWithNoAreaLast() {
        val locations = listOf(LocationStore.Location("home", "Home"), LocationStore.Location("office", "Office"), LocationStore.Location("car", "Car"))
        val areas = listOf(Area("w", "home", "Workshop"), Area("k", "home", "kitchen"))
        val devices = listOf(dev("plug", "home"), dev("lamp", "home", "w"), dev("fan", "home"), dev("desk", "office"), dev("hub", null))
        val areaOf = { d: LocationStore.Device -> Areas.resolve(d, areas, mapOf("plug" to "Kitchen")[d.id]) }
        val groups = Areas.group(devices, locations, areaOf, byArea = true)
        assertEquals(listOf("Home", "Office", "No location"), groups.map { it.title })
        assertEquals(listOf("kitchen", "Workshop", "No area"), groups[0].subgroups.map { it.title })
        assertEquals(listOf(listOf("plug"), listOf("lamp"), listOf("fan")), groups[0].subgroups.map { s -> s.devices.map { it.id } })
        // A location without areas has one group and no "No area" heading.
        assertEquals(listOf(null), groups[1].subgroups.map { it.title })
        assertEquals(listOf(null), Areas.group(devices, locations, areaOf, byArea = false)[0].subgroups.map { it.title })
    }

    @Test fun storeKeepsAreasAndRefusesToDeleteOnesWithDevices() {
        val prefs = FakePrefs()
        val store = LocationStore(prefs)
        assertEquals(DEFAULT_LOCATIONS, store.locations.map { it.name })
        val home = store.locations[0].id
        val office = store.locations[1].id
        store.putDevice(dev("plug", home))
        val reported = mapOf("plug" to "Kitchen")
        store.syncAreas(reported::get)
        val kitchen = store.areasOf(home).single()
        assertTrue(kitchen.automatic)
        assertFalse(store.deleteArea(kitchen.id, reported::get))
        assertTrue(store.renameArea(kitchen.id, "Galley"))
        assertEquals("Galley", store.areaOf(store.devices.single(), "Kitchen")?.name)
        assertNull(store.addArea(home, "galley"))
        val bedroom = store.addArea(home, "Bedroom")!!
        store.putDevice(store.devices.single().copy(areaChoice = bedroom.id))
        assertTrue(store.deleteArea(kitchen.id, reported::get))
        // Moving to another location drops a chosen area there; the device follows its ESPHome area again.
        store.putDevice(store.devices.single().copy(locationId = office))
        assertNull(store.devices.single().areaChoice)
        // Saved and loaded again.
        val again = LocationStore(prefs)
        assertEquals(listOf("Bedroom"), again.areasOf(home).map { it.name })
        assertEquals(office, again.devices.single().locationId)
        // Deleting a location deletes its areas.
        again.deleteLocation(home)
        assertTrue(again.areas.none { it.locationId == home })
    }
}

/** In-memory SharedPreferences for store tests (strings and booleans are all the stores use). */
class FakePrefs : SharedPreferences {
    private val values = mutableMapOf<String, Any?>()
    override fun getAll(): MutableMap<String, *> = values
    override fun getString(key: String, defValue: String?) = values[key] as String? ?: defValue
    override fun getStringSet(key: String, defValues: MutableSet<String>?) = defValues
    override fun getInt(key: String, defValue: Int) = values[key] as Int? ?: defValue
    override fun getLong(key: String, defValue: Long) = values[key] as Long? ?: defValue
    override fun getFloat(key: String, defValue: Float) = values[key] as Float? ?: defValue
    override fun getBoolean(key: String, defValue: Boolean) = values[key] as Boolean? ?: defValue
    override fun contains(key: String) = key in values
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val pending = mutableMapOf<String, Any?>()
        override fun putString(key: String, value: String?) = apply { pending[key] = value }
        override fun putStringSet(key: String, values: MutableSet<String>?) = apply { pending[key] = values }
        override fun putInt(key: String, value: Int) = apply { pending[key] = value }
        override fun putLong(key: String, value: Long) = apply { pending[key] = value }
        override fun putFloat(key: String, value: Float) = apply { pending[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { pending[key] = value }
        override fun remove(key: String) = apply { pending[key] = null }
        override fun clear() = apply { values.clear() }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() { pending.forEach { (k, v) -> if (v == null) values.remove(k) else values[k] = v } }
    }
}
