package com.example.esphomecontroller

import com.example.esphomecontroller.api.ChartSettings
import com.example.esphomecontroller.api.Entity
import com.example.esphomecontroller.api.EntityCategory
import com.example.esphomecontroller.api.EntityCodec
import com.example.esphomecontroller.api.LogSettings
import com.example.esphomecontroller.api.Platform
import com.example.esphomecontroller.api.appendLog
import com.example.esphomecontroller.api.decodeWebEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceSettingsTest {
    @Test fun roundTripsAndFallsBackToDefaults() {
        val s = DeviceSettings(showConfig = false, showDiagnostic = false, showHidden = true, buttonConfirm = ButtonConfirm.ALWAYS, lockConfirm = LockConfirm.ALL, errorDuration = ErrorDuration.SHORT,
            showAddedInSearch = true, addToDashboard = false, afterAdding = AfterAdding.DEVICE, grouping = DeviceGrouping.LOCATION, searchFrom = 12, suggestedAreas = 0)
        assertEquals(s, DeviceSettings.decode(DeviceSettings.encode(s)))
        assertEquals(DeviceSettings(), DeviceSettings.decode(null))
        assertEquals(DeviceSettings(), DeviceSettings.decode("""{"button":"BOGUS","lock":7,"afterAdding":"NOWHERE","grouping":"ROOMS","searchFrom":7,"suggestedAreas":-1}"""))
    }

    @Test fun buttonConfirmation() {
        val d = DeviceSettings()
        assertFalse(d.confirmPress(EntityCategory.NONE))
        assertTrue(d.confirmPress(EntityCategory.CONFIG))
        assertTrue(d.confirmPress(EntityCategory.DIAGNOSTIC))
        assertTrue(d.copy(buttonConfirm = ButtonConfirm.ALWAYS).confirmPress(EntityCategory.NONE))
        assertFalse(d.copy(buttonConfirm = ButtonConfirm.NEVER).confirmPress(EntityCategory.CONFIG))
    }

    @Test fun lockConfirmationAlwaysAsksForARequiredCode() {
        val d = DeviceSettings()
        assertTrue(d.confirmLock(unlocking = true, requiresCode = false))
        assertFalse(d.confirmLock(unlocking = false, requiresCode = false))
        assertTrue(d.copy(lockConfirm = LockConfirm.ALL).confirmLock(unlocking = false, requiresCode = false))
        val codeOnly = d.copy(lockConfirm = LockConfirm.CODE_ONLY)
        assertFalse(codeOnly.confirmLock(unlocking = true, requiresCode = false))
        assertTrue(codeOnly.confirmLock(unlocking = false, requiresCode = true))
    }

    @Test fun startPageFallsBackToDashboard() {
        assertEquals(StartPage.LAST, StartPage.of("last"))
        assertEquals(StartPage.DASHBOARD, StartPage.of(null))
        assertEquals(StartPage.DASHBOARD, StartPage.of("nope"))
    }

    @Test fun logAndChartSizesRoundTripAndRejectUnknownValues() {
        val l = LogSettings(maxLines = 5000, redactOnShare = false)
        assertEquals(l, LogSettings.decode(LogSettings.encode(l)))
        assertEquals(1000, LogSettings.decode("""{"maxLines":123}""").maxLines)
        val c = ChartSettings(historyPoints = 10000)
        assertEquals(c, ChartSettings.decode(ChartSettings.encode(c)))
        assertEquals(2000, ChartSettings.decode("""{"history":-1}""").historyPoints)
    }

    @Test fun appendLogKeepsTheNewestLines() {
        var logs = emptyList<Int>()
        (1..7).forEach { logs = appendLog(logs, it, max = 5) }
        assertEquals(listOf(3, 4, 5, 6, 7), logs)
    }

    @Test fun hiddenFlagIsSavedWithTheControls() {
        val e = Entity(1, 0, "Uptime", Platform.Sensor("s", 0), EntityCategory.DIAGNOSTIC, hiddenByDefault = true)
        assertEquals(listOf(e), EntityCodec.decodeEntities(EntityCodec.encodeEntities(listOf(e))))
    }

    @Test fun webHiddenEntitiesKeepTheirPlatform() {
        val snapshot = decodeWebEvent("""{"id":"switch-relay","name":"Relay","value":true,"state":"ON","is_disabled_by_default":true}""")!!
        assertTrue(snapshot.hidden)
        assertTrue(snapshot.platform is Platform.Switch)
    }
}
