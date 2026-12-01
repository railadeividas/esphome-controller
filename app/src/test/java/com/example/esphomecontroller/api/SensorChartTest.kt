package com.example.esphomecontroller.api

import org.junit.Assert.*
import org.junit.Test

class SensorChartTest {
    @Test fun settingsRoundTripAndDefaults() {
        val custom = ChartSettings(ChartLine.STEP, ChartColor.DEVICE_CLASS, 900, 120, fill = true, grid = false, axis = false, windowChips = false, stats = false, scrub = false, binaryTimeline = false)
        assertEquals(custom, ChartSettings.decode(ChartSettings.encode(custom)))
        assertTrue(ChartSettings().binaryTimeline)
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

    @Test fun binaryOnSegmentsAreClippedToTheWindow() {
        // On from 0 to 30 s, off until 70 s, on since then.
        val pts = listOf(ChartPoint(0, 1f), ChartPoint(30_000, 0f), ChartPoint(70_000, 1f))
        assertEquals(listOf(20_000L to 30_000L, 70_000L to 80_000L), onSegments(chartWindow(pts, 60, 80_000)!!))
        assertEquals(listOf(0L to 30_000L, 70_000L to 80_000L), onSegments(chartWindow(pts, 0, 80_000)!!))
        assertTrue(onSegments(chartWindow(listOf(ChartPoint(0, 0f)), 60, 10_000)!!).isEmpty())
    }

    @Test fun relativeTexts() {
        assertEquals("12 s ago", agoText(12_400)); assertEquals("3 min ago", agoText(200_000)); assertEquals("1.5 h ago", agoText(5_400_000))
        assertEquals("0 s ago", agoText(-5))
        assertEquals("45 s", durationText(45_000)); assertEquals("3 min 20 s", durationText(200_000)); assertEquals("2 min", durationText(120_000))
        assertEquals("1 h 5 min", durationText(3_900_000)); assertEquals("2 h", durationText(7_200_000))
    }

    @Test fun deviceClassColours() {
        assertNotNull(deviceClassColor("Temperature"))
        assertNull(deviceClassColor(""))
    }
}
