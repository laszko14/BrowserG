package com.jhaiian.clint.browser.toolbar

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolbarTileTest {
    private val row = 395.dp // ekran 411 dp bez marginesów
    private val min = AddressFieldMinWidth

    @Test
    fun fewButtonsKeepFullWidth() {
        assertEquals(44.dp, toolbarTileWidth(row, min, 5))
        assertEquals(155.dp, addressFieldWidth(row, min, 44.dp, 5))
    }

    @Test
    fun sevenButtonsFitNextToTheNarrowestField() {
        val width = toolbarTileWidth(row, min, 7)
        assertTrue(width >= 38.dp && width < 44.dp)
        assertTrue((width + ToolbarTileGap) * 7 + min <= row + 0.1.dp)
    }

    @Test
    fun manyButtonsNeverShrinkBelowTheTouchMinimum() {
        assertEquals(38.dp, toolbarTileWidth(row, min, 12))
        assertEquals(min, addressFieldWidth(row, min, 38.dp, 12))
    }
}
