package com.jhaiian.clint.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class ToolbarSettleTest {
    private fun target(current: Float, atTop: Boolean, travel: Float, direction: Int) =
        browserToolbarSettleTarget(current, atTop, travel, 20f, direction)

    @Test
    fun shortScrollDownFromTopKeepsHiding() {
        assertEquals(1f, target(0.4f, true, 100f, 1), 0f)
        assertEquals(1f, target(1f, true, 250f, 1), 0f)
    }

    @Test
    fun scrollUpOrTapAtTopShowsToolbars() {
        assertEquals(0f, target(0.6f, true, 100f, -1), 0f)
        assertEquals(0f, target(1f, true, 0f, 0), 0f)
    }

    @Test
    fun insidePageFollowsDirectionAndNearestEnd() {
        assertEquals(1f, target(0.2f, false, 100f, 1), 0f)
        assertEquals(0f, target(0.8f, false, 100f, -1), 0f)
        assertEquals(1f, target(0.6f, false, 5f, -1), 0f)
        assertEquals(0f, target(0.4f, false, 5f, 1), 0f)
    }

    @Test
    fun settledToolbarsStayInsidePage() {
        assertEquals(0f, target(0f, false, 100f, 1), 0f)
        assertEquals(1f, target(1f, false, 100f, -1), 0f)
    }
}
