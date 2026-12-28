package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActiveFiltersTest {
    private val view = ViewFilter(minSec = 600, maxSec = 1800, excluded = " zwiastun ", onlyKnownDuration = true, severalSites = true)

    private fun of(view: ViewFilter = ViewFilter(), merged: Boolean = true) = ActiveFilter.of(listOf("Studio"), listOf("Podróże"), listOf("plaża"), listOf("mor"), listOf("zima"), view, merged)

    @Test fun `bez filtrow lista jest pusta`() = assertTrue(ActiveFilter.of(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), ViewFilter(), true).isEmpty())

    @Test fun `kazdy filtr ma swoja etykiete a ukrywajace sa na koncu`() = assertEquals(
        listOf(ActiveFilter.Studio("Studio"), ActiveFilter.Category("Podróże"), ActiveFilter.Tag("plaża"), ActiveFilter.Word("mor"), ActiveFilter.Duration(10, 30), ActiveFilter.KnownDuration,
            ActiveFilter.SeveralSites, ActiveFilter.HiddenTag("zima"), ActiveFilter.WithoutWords("zwiastun")), of(view))

    @Test fun `bez laczenia filmow filtr dwoch stron sie nie liczy`() = assertFalse(ActiveFilter.SeveralSites in of(view, merged = false))

    @Test fun `zdjecie wszystkich etykiet po kolei daje pusty filtr`() {
        val left = of(view).fold(view) { v, f -> ActiveFilter.without(v, f) }
        assertEquals(ViewFilter(), left)
    }

    @Test fun `zdjecie jednej etykiety zostawia pozostale`() = assertEquals(view.copy(minSec = 0, maxSec = 0), ActiveFilter.without(view, ActiveFilter.Duration(10, 30)))

    @Test fun `nieznana wielkosc miniatur to duze`() {
        assertEquals(ThumbSize.LARGE, ThumbSize.parse(null))
        assertEquals(ThumbSize.LARGE, ThumbSize.parse("X"))
        assertEquals(ThumbSize.SMALL, ThumbSize.parse("SMALL"))
    }
}
