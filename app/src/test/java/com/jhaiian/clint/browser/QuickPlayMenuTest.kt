package com.jhaiian.clint.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickPlayMenuTest {
    @Test fun menuOpensWhereItFits() {
        // Na dole ekranu w górę, tuż pod paskiem adresu w dół.
        assertTrue(quickPlayOpensUp(800, 844, 88, 60, 860))
        assertFalse(quickPlayOpensUp(80, 124, 88, 60, 860))
        // Nigdzie się nie mieści: tam, gdzie miejsca jest więcej.
        assertTrue(quickPlayOpensUp(100, 144, 88, 40, 170))
        assertFalse(quickPlayOpensUp(60, 104, 88, 40, 170))
    }
}
