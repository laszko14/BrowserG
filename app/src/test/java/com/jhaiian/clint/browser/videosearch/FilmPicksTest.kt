package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilmPicksTest {
    private fun film(id: String) = SearchResult("https://$id.example/v", id, "", 0, id, id, 1f)
    private val a = film("a")
    private val b = film("b")
    private val c = film("c")

    @Test fun `zaznacza w kolejnosci i odznacza`() {
        var picked = FilmPicks.toggle(emptyMap(), ResultRow(b))
        picked = FilmPicks.toggle(picked, ResultRow(a))
        assertEquals(listOf(b, a), picked.values.toList())
        assertEquals(listOf(a), FilmPicks.toggle(picked, ResultRow(b)).values.toList())
    }

    @Test fun `scalona pozycja to jeden film`() {
        val row = ResultRow(a, listOf(b))
        assertEquals(listOf(a), FilmPicks.toggle(emptyMap(), row).values.toList())
        // Druga strona zaznaczona osobno też liczy się jako ta pozycja.
        val second = FilmPicks.toggle(emptyMap(), b)
        assertTrue(FilmPicks.has(second, row))
        assertTrue(FilmPicks.toggle(FilmPicks.toggle(second, a), row).isEmpty())
        assertFalse(FilmPicks.has(second, ResultRow(c)))
    }

    @Test fun `nowa grupa nazywa sie jak szukanie`() {
        assertEquals("letni film", FilmPicks.groupName(SearchForm(SearchMode.ALL, "letni film"), 40))
        assertEquals("Anna Nowak", FilmPicks.groupName(SearchForm(SearchMode.PERSON, "Anna Nowak"), 40))
        assertEquals("letni", FilmPicks.groupName(SearchForm(SearchMode.ALL, "letni film"), 6))
    }

    @Test fun `miejsce na liscie idzie za filmem`() {
        val rows = listOf(ResultRow(c), ResultRow(a, listOf(b)))
        assertEquals(4, ListPlace(b.url, 9, 0).find(rows, 3))
        assertEquals(9, ListPlace("https://inny.example", 9, 0).find(rows, 3))
        assertEquals(9, ListPlace("", 9, 0).find(rows, 3))
    }

    @Test fun `w siatce pozycja listy to rzad, a czesc bez daty liczy rzedy od nowa`() {
        val urls = (0 until 7).map { "https://x.example/$it" }
        val rows = urls.map { ResultRow(a.copy(url = it)) }
        fun at(film: Int, undatedFrom: Int = -1) = ListPlace(urls[film], 99, 0).find(rows, 1, 2, undatedFrom)
        assertEquals(1, at(1))
        assertEquals(4, at(6))
        // Trzy filmy z datą to dwa rzędy, potem nagłówek.
        assertEquals(2, at(2, undatedFrom = 3))
        assertEquals(4, at(3, undatedFrom = 3))
        assertEquals(5, at(5, undatedFrom = 3))
        assertEquals(2, at(0, undatedFrom = 0))
    }
}
