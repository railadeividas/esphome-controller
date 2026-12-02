package com.example.esphomecontroller

import androidx.compose.runtime.staticCompositionLocalOf
import org.json.JSONObject

/** Which buttons ask before pressing. */
enum class ButtonConfirm(val label: String) {
    NEVER("Never"),
    NON_PRIMARY("Configuration and diagnostic buttons"),
    ALWAYS("Every button"),
}

/** Which lock actions ask first. A code a lock requires is always asked for. */
enum class LockConfirm(val label: String) {
    UNLOCK_OPEN("Unlock and open"),
    ALL("Lock, unlock and open"),
    CODE_ONLY("Only when the lock needs a code"),
}

/** How long a failed command's message stays at the bottom of the screen. */
enum class ErrorDuration(val label: String) {
    STAY("Until dismissed"),
    LONG("About 10 seconds"),
    SHORT("About 4 seconds"),
}

/** How the Devices tab lists devices. */
enum class DeviceGrouping(val label: String) {
    AREA("By location, then area"),
    LOCATION("By location"),
    NONE("One list"),
}

/** Where the app goes after a device is added. */
enum class AfterAdding(val label: String) {
    STAY("Stay on Add device"),
    DEVICE("Open the device page"),
}

/**
 * Device and control behaviour (Settings › Devices), saved as JSON in the `deviceUi` preference.
 * [showHidden] shows entities the firmware marks `disabled_by_default`, everywhere in the app (they are still
 * received, just not shown); [showConfig] and [showDiagnostic] apply to the device page.
 */
data class DeviceSettings(
    val showConfig: Boolean = true,
    val showDiagnostic: Boolean = true,
    val showHidden: Boolean = false,
    val buttonConfirm: ButtonConfirm = ButtonConfirm.NON_PRIMARY,
    val lockConfirm: LockConfirm = LockConfirm.UNLOCK_OPEN,
    val errorDuration: ErrorDuration = ErrorDuration.STAY,
    /** Add device also lists found devices that are already in the app (they open their device page). */
    val showAddedInSearch: Boolean = false,
    /** The "Add to dashboard" switch when adding a device starts on. */
    val addToDashboard: Boolean = true,
    val afterAdding: AfterAdding = AfterAdding.STAY,
    val grouping: DeviceGrouping = DeviceGrouping.AREA,
    /** Edit device's location and area lists show a search field from this many items (0 = never). */
    val searchFrom: Int = 8,
    /** How many suggested areas Edit device's area list shows first (0 = none). */
    val suggestedAreas: Int = 3,
) {
    /** Whether pressing a button of [category] asks first. */
    fun confirmPress(category: com.example.esphomecontroller.api.EntityCategory) = when (buttonConfirm) {
        ButtonConfirm.NEVER -> false
        ButtonConfirm.NON_PRIMARY -> category != com.example.esphomecontroller.api.EntityCategory.NONE
        ButtonConfirm.ALWAYS -> true
    }

    /** Whether a lock action asks first; [unlocking] covers unlock and open. */
    fun confirmLock(unlocking: Boolean, requiresCode: Boolean) = requiresCode || when (lockConfirm) {
        LockConfirm.UNLOCK_OPEN -> unlocking
        LockConfirm.ALL -> true
        LockConfirm.CODE_ONLY -> false
    }

    companion object {
        /** Offered values of [searchFrom]; 0 means never. */
        val SEARCH_FROM_CHOICES = listOf(0, 1, 5, 8, 12, 20)
        /** Offered values of [suggestedAreas]; 0 means none. */
        val SUGGESTED_CHOICES = listOf(0, 1, 3, 5)

        fun encode(s: DeviceSettings): String = JSONObject()
            .put("config", s.showConfig).put("diagnostic", s.showDiagnostic).put("hidden", s.showHidden)
            .put("button", s.buttonConfirm.name).put("lock", s.lockConfirm.name).put("errors", s.errorDuration.name)
            .put("showAdded", s.showAddedInSearch).put("addToDashboard", s.addToDashboard).put("afterAdding", s.afterAdding.name)
            .put("grouping", s.grouping.name).put("searchFrom", s.searchFrom).put("suggestedAreas", s.suggestedAreas)
            .toString()

        fun decode(text: String?): DeviceSettings {
            val d = DeviceSettings()
            val o = try { JSONObject(text ?: return d) } catch (_: Exception) { return d }
            return DeviceSettings(
                showConfig = o.optBoolean("config", d.showConfig),
                showDiagnostic = o.optBoolean("diagnostic", d.showDiagnostic),
                showHidden = o.optBoolean("hidden", d.showHidden),
                buttonConfirm = ButtonConfirm.entries.firstOrNull { it.name == o.optString("button") } ?: d.buttonConfirm,
                lockConfirm = LockConfirm.entries.firstOrNull { it.name == o.optString("lock") } ?: d.lockConfirm,
                errorDuration = ErrorDuration.entries.firstOrNull { it.name == o.optString("errors") } ?: d.errorDuration,
                showAddedInSearch = o.optBoolean("showAdded", d.showAddedInSearch),
                addToDashboard = o.optBoolean("addToDashboard", d.addToDashboard),
                afterAdding = AfterAdding.entries.firstOrNull { it.name == o.optString("afterAdding") } ?: d.afterAdding,
                grouping = DeviceGrouping.entries.firstOrNull { it.name == o.optString("grouping") } ?: d.grouping,
                searchFrom = o.optInt("searchFrom", d.searchFrom).takeIf { it in SEARCH_FROM_CHOICES } ?: d.searchFrom,
                suggestedAreas = o.optInt("suggestedAreas", d.suggestedAreas).takeIf { it in SUGGESTED_CHOICES } ?: d.suggestedAreas,
            )
        }
    }
}

/** Provided once in AppScreen, read by the entity controls for their confirmations. */
val LocalDeviceSettings = staticCompositionLocalOf { DeviceSettings() }

/** The tab the app opens on (Settings › Appearance). */
enum class StartPage(val key: String, val label: String) {
    DASHBOARD("dashboard", "Dashboard"),
    DEVICES("devices", "Devices"),
    LAST("last", "Last used tab");

    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: DASHBOARD }
}
