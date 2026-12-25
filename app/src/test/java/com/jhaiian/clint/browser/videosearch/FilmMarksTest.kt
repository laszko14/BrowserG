package com.jhaiian.clint.browser.videosearch

import androidx.compose.ui.graphics.Color
import com.jhaiian.clint.browser.markers.MarkedVideo
import com.jhaiian.clint.browser.markers.PageMarkers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FilmMarksTest {
    private fun marked(url: String, color: Int, at: Long = 1, saved: String = url) =
        MarkedVideo("p", PageMarkers.keyFor(url)!!, saved, "", at, color, emptyList())

    private fun film(url: String) = SearchResult(url, "Film", "", 0, "s", "S", 1f)

    @Test fun sameAddressGivesColor() {
        val index = MarkIndex(listOf(marked("https://a.com/film-1/", 2)))
        assertEquals(2, index.slot("https://a.com/film-1/"))
        assertNull(index.slot("https://a.com/film-2/"))
        assertNull(index.slot("https://b.com/film-1/"))
    }

    @Test fun oldMarkWithoutAddressWorksByKey() {
        val index = MarkIndex(listOf(marked("https://a.com/film-1/", 1, saved = "")))
        assertEquals(1, index.slot("https://a.com/film-1/"))
        assertNull(index.slot("https://a.com/"))
    }

    @Test fun smallAddressDifferencesDoNotMatter() {
        val index = MarkIndex(listOf(marked("https://www.a.com/film-1/?utm_source=x", 3)))
        assertEquals(3, index.slot("http://a.com/film-1"))
    }

    @Test fun otherParametersAreAnotherFilm() {
        val index = MarkIndex(listOf(marked("https://a.com/view.php?key=abc", 1)))
        assertEquals(1, index.slot("https://a.com/view.php?key=abc"))
        assertNull(index.slot("https://a.com/view.php?key=abd"))
    }

    @Test fun addressAfterHashIsNotLost() {
        val index = MarkIndex(listOf(marked("https://a.com/app#/film/1", 1)))
        assertEquals(1, index.slot("https://a.com/app#/film/1"))
        assertNull(index.slot("https://a.com/app#/film/2"))
        assertNull(index.slot("https://a.com/app"))
    }

    @Test fun exactMarkWinsOverSimilarAddress() {
        val index = MarkIndex(listOf(marked("https://a.com/film-1/", 0, at = 9), marked("https://a.com/film-1", 1, at = 1)))
        assertEquals(1, index.slot("https://a.com/film-1"))
        assertEquals(0, index.slot("https://www.a.com/film-1"))
    }

    @Test fun groupTakesColorFromAnySite() {
        val a = film("https://a.com/1")
        val b = film("https://b.com/1")
        val marks = FilmMarks(mapOf(b.url to Color.Red))
        assertEquals(Color.Red, marks.of(ResultRow(a, listOf(b))))
        assertNull(marks.of(ResultRow(a)))
        assertEquals(Color.Blue, FilmMarks(mapOf(a.url to Color.Blue, b.url to Color.Red)).of(ResultRow(a, listOf(b))))
    }
}
