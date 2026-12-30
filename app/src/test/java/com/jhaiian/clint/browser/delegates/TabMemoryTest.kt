package com.jhaiian.clint.browser.delegates

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TabMemoryTest {
    private val mb = 1024L * 1024L

    @Test
    fun autoKeepsFewTabs() {
        assertEquals(2, autoLiveTabBudget(false, 7258 * mb))
        assertEquals(2, autoLiveTabBudget(false, 4096 * mb))
        assertEquals(1, autoLiveTabBudget(false, 2048 * mb))
        assertEquals(1, autoLiveTabBudget(true, 7258 * mb))
        assertEquals(2, autoLiveTabBudget(false, 0))
    }

    @Test
    fun tightMemoryIsNoticedBeforeTheSystemKills() {
        assertFalse(isMemoryTight(1216 * mb, 216 * mb, 7258 * mb, false))
        assertTrue(isMemoryTight(550 * mb, 216 * mb, 7258 * mb, false))
        assertTrue(isMemoryTight(700 * mb, 400 * mb, 7258 * mb, false))
        assertTrue(isMemoryTight(1216 * mb, 216 * mb, 7258 * mb, true))
        assertFalse(isMemoryTight(0, 0, 0, false))
    }
}
