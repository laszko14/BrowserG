package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SourceSelectionTest {
    private val all = setOf("a", "b", "c")

    @Test fun tapShowsOnlyThatSite() {
        assertEquals(setOf("a"), SourceSelection.tap("a", null, all))
        assertEquals(setOf("b"), SourceSelection.tap("b", setOf("a"), all))
        assertNull(SourceSelection.tap("b", setOf("b"), all))
        assertEquals(setOf("a"), SourceSelection.tap("a", setOf("a", "b"), all))
        assertNull(SourceSelection.tap("x", setOf("a"), all))
        assertNull(SourceSelection.tap("a", null, setOf("a")))
    }

    @Test fun holdAddsAndRemoves() {
        assertEquals(setOf("a"), SourceSelection.hold("a", null, all))
        assertEquals(setOf("a", "b"), SourceSelection.hold("b", setOf("a"), all))
        assertEquals(setOf("b"), SourceSelection.hold("a", setOf("a", "b"), all))
        assertNull(SourceSelection.hold("a", setOf("a"), all))
        // Wszystkie zaznaczone to to samo co „Wszystkie”.
        assertNull(SourceSelection.hold("c", setOf("a", "b"), all))
    }

    @Test fun missingSitesDoNotCount() {
        assertEquals(setOf("a"), SourceSelection.known(setOf("a", "usunięta"), all))
        assertNull(SourceSelection.known(setOf("usunięta"), all))
        assertNull(SourceSelection.tap("a", setOf("a", "usunięta"), all))
    }
}
