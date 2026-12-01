package com.example.esphomecontroller

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class TileColumnsTest {
    @Test
    fun phonesInPortraitKeepTwoColumns() {
        assertEquals(2, autoTileColumns(328.dp))
        assertEquals(2, autoTileColumns(200.dp))
    }

    @Test
    fun landscapeFitsMoreColumnsUpToSix() {
        // A 780 dp wide phone in landscape, minus the rail, the system buttons and page padding.
        assertEquals(4, autoTileColumns(630.dp))
        assertEquals(5, autoTileColumns(800.dp))
        assertEquals(6, autoTileColumns(1200.dp))
        assertEquals(6, autoTileColumns(3000.dp))
    }
}
