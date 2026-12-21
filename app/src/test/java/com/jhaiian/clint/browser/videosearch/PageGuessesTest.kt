package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageGuessesTest {
    @Test fun guessesForQueryParamSearch() {
        val g = PagePatterns.guesses("https://example.com/search/?q=kot", 24)
        val urls = g.map { it.urlFor(2) }
        assertEquals(
            listOf(
                "https://example.com/search/?q=kot&page=2",
                "https://example.com/search/?q=kot&p=2",
                "https://example.com/search/page/2/?q=kot",
                "https://example.com/search/2/?q=kot",
                "https://example.com/search/?q=kot&start=24"
            ), urls
        )
        assertEquals("https://example.com/search/?q=kot&start=48", g.last().urlFor(3))
    }

    @Test fun skipsExistingParamsAndHandlesRootPath() {
        val urls = PagePatterns.guesses("https://example.com/?s=kot&page=1", 10).map { it.urlFor(2) }
        assertTrue("https://example.com/page/2/?s=kot&page=1" in urls)
        assertTrue(urls.none { it.contains("&page=2") })
    }

    @Test fun guessedPatternGeneralizesForNextSearch() {
        val t = PagePatterns.guesses("https://example.com/search/?q=kot+w+butach", 24).first().template
        assertEquals("https://example.com/search/?q={q}&page={page}", PagePatterns.generalize(t, "kot w butach"))
    }
}
