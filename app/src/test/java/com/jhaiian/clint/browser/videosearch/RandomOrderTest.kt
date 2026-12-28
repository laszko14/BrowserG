package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RandomOrderTest {
    private val rows = (1..200).map { ResultRow(SearchResult("https://a.pl/film-$it/", "Film $it", "", 0, "a", "a.pl", 0.5f)) }

    @Test fun sameDrawGivesTheSameOrder() {
        val first = RandomOrder.sort(rows, 7)
        assertEquals(first, RandomOrder.sort(rows.reversed(), 7))
        assertEquals(rows.toSet(), first.toSet())
        // Ukrycie części filmów nie miesza pozostałych.
        assertEquals(first.filter { it in rows.take(50) }, RandomOrder.sort(rows.take(50), 7))
    }

    @Test fun nextDrawGivesAnotherOrder() {
        val a = RandomOrder.sort(rows, 7)
        val b = RandomOrder.sort(rows, 8)
        assertNotEquals(rows, a)
        assertTrue(a.zip(b).count { (x, y) -> x == y } < 10)
        // Bez skupisk: filmy z początku listy trafiają po równo do obu połów.
        assertTrue(a.take(100).count { it in rows.take(100) } in 30..70)
    }

    @Test fun sortUsesTheDraw() {
        assertEquals(RandomOrder.sort(rows, 3), ResultAggregator.sort(rows, ResultSort.RANDOM, 3))
    }
}
