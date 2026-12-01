package com.example.esphomecontroller.api

import org.junit.Assert.*
import org.junit.Test

class SensorChartTest {
    @Test fun settingsRoundTripAndDefaults() {
        val custom = ChartSettings(ChartLine.STEP, ChartColor.DEVICE_CLASS, 900, 120, fill = true, grid = false, axis = false, windowChips = false, stats = false, scrub = false)
        assertEquals(custom, ChartSettings.decode(ChartSettings.encode(custom)))
        // Defaults are the "Detailed chart" design.
        ChartSettings().let {
            assertEquals(ChartLine.STRAIGHT, it.line); assertEquals(ChartColor.PRIMARY, it.color); assertEquals(300, it.windowSeconds); assertEquals(200, it.heightDp)
            assertFalse(it.fill); assertTrue(it.grid && it.axis && it.windowChips && it.stats && it.scrub)
        }
        assertEquals(ChartSettings(), ChartSettings.decode(null))
        assertEquals(ChartSettings(), ChartSettings.decode("not json"))
        // Unknown values fall back, heights are clamped.
        ChartSettings.decode("""{"line":"ZIGZAG","color":"RED","window":42,"height":5000,"fill":true}""").let {
            assertEquals(ChartLine.STRAIGHT, it.line); assertEquals(ChartColor.PRIMARY, it.color); assertEquals(300, it.windowSeconds)
            assertEquals(ChartSettings.MAX_HEIGHT, it.heightDp); assertTrue(it.fill)
        }
    }

    @Test fun historyKeepsOrderAndCapacity() {
        val h = SensorHistory(capacity = 3)
        h.add(1, 1f); h.add(2, 2f); h.add(1, 9f) /* older than the last point: ignored */; h.add(3, Float.NaN); h.add(4, 4f); h.add(5, 5f)
        assertEquals(listOf(ChartPoint(2, 2f), ChartPoint(4, 4f), ChartPoint(5, 5f)), h.points)
    }

    @Test fun windowCarriesTheValueInEffectAtItsStart() {
        val pts = listOf(ChartPoint(0, 10f), ChartPoint(50_000, 12f), ChartPoint(90_000, 11f))
        val w = chartWindow(pts, windowSeconds = 60, now = 100_000)!!
        assertEquals(40_000, w.start); assertEquals(100_000, w.end)
        assertEquals(listOf(ChartPoint(40_000, 10f), ChartPoint(50_000, 12f), ChartPoint(90_000, 11f)), w.points)
        assertEquals(2, w.inside.size)
        // All: from the first point.
        assertEquals(0, chartWindow(pts, 0, 100_000)!!.start)
        // Nothing received in the window: only the carried value.
        chartWindow(pts, 1, 200_000)!!.let { assertEquals(listOf(ChartPoint(199_000, 11f)), it.points); assertTrue(it.inside.isEmpty()) }
        assertNull(chartWindow(emptyList(), 60, 0))
    }

    @Test fun rangePadsAndHandlesFlatSeries() {
        val (lo, hi) = chartRange(listOf(10f, 20f))
        assertEquals(8.8f, lo, 1e-4f); assertEquals(21.2f, hi, 1e-4f)
        val (flo, fhi) = chartRange(listOf(5f, 5f))
        assertTrue(flo < 4f && fhi > 6f)
        assertEquals(ChartStats(1f, 2f, 3f), chartStats(listOf(1f, 2f, 3f)))
        assertNull(chartStats(emptyList()))
    }

    @Test fun deviceClassColours() {
        assertNotNull(deviceClassColor("Temperature"))
        assertNull(deviceClassColor(""))
    }
}
