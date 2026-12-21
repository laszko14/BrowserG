package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PagePatternsTest {
    private fun derive(current: String, vararg links: Pair<String, Int>) = PagePatterns.derive(current, links.toList())

    @Test fun queryPageNumber() {
        val p = derive("https://a.example/search?q=kot", "https://a.example/search?q=kot&page=2" to 2, "https://a.example/search?q=kot&page=3" to 3)!!
        assertEquals("https://a.example/search?q=kot&page=3", p.urlFor(3))
        assertEquals("https://a.example/search?q=kot&page=5", p.urlFor(5))
    }

    @Test fun singleLinkZeroBased() {
        val p = derive("https://a.example/s?query=kot", "https://a.example/s?query=kot&p=1" to 2)!!
        assertEquals(0, p.start)
        assertEquals("https://a.example/s?query=kot&p=2", p.urlFor(3))
    }

    @Test fun offsetStep() {
        val p = derive("https://a.example/s?q=kot", "https://a.example/s?q=kot&start=24" to 2, "https://a.example/s?q=kot&start=48" to 3)!!
        assertEquals(24, p.step)
        assertEquals("https://a.example/s?q=kot&start=72", p.urlFor(4))
    }

    @Test fun singleOffsetLink() {
        val p = derive("https://a.example/s?q=kot", "https://a.example/s?q=kot&offset=30" to 2)!!
        assertEquals(30, p.step)
        assertEquals("https://a.example/s?q=kot&offset=60", p.urlFor(3))
    }

    @Test fun pathSuffix() {
        val p = derive("https://a.example/search/kot/", "https://a.example/search/kot/page/2/" to 2, "https://a.example/search/kot/page/3/" to 3)!!
        assertEquals("https://a.example/search/kot/page/7/", p.urlFor(7))
    }

    @Test fun pathNumberOnly() {
        val p = derive("https://a.example/search/kot", "https://a.example/search/kot/2" to 2)!!
        assertEquals("https://a.example/search/kot/4", p.urlFor(4))
    }

    @Test fun pathSegmentReplaced() {
        val p = derive("https://a.example/kot/1.html", "https://a.example/kot/2.html" to 2, "https://a.example/kot/3.html" to 3)!!
        assertEquals("https://a.example/kot/9.html", p.urlFor(9))
    }

    @Test fun otherHostIgnored() {
        assertNull(derive("https://a.example/s?q=kot", "https://b.example/s?q=kot&page=2" to 2))
    }

    @Test fun inconsistentNumbersRejected() {
        assertNull(derive("https://a.example/s?q=kot", "https://a.example/s?q=kot&id=777" to 2, "https://a.example/s?q=kot&id=13" to 3))
    }

    @Test fun canonicalDropsTracking() {
        assertEquals(
            PagePatterns.canonical("https://www.a.example/v/1?utm_source=x&b=2&a=1#t"),
            PagePatterns.canonical("https://a.example/v/1/?a=1&b=2&fbclid=zz")
        )
        assertNotEquals(PagePatterns.canonical("https://a.example/v?id=1"), PagePatterns.canonical("https://a.example/v?id=2"))
    }

    @Test fun generalizeQuery() {
        assertEquals("https://a.example/s?q={q}&page={page}", PagePatterns.generalize("https://a.example/s?q=kot+filemon&page={page}", "kot filemon"))
        assertEquals("https://a.example/s/{q:-}/page/{page}/", PagePatterns.generalize("https://a.example/s/kot-filemon/page/{page}/", "kot filemon"))
        val p = PagePattern("https://a.example/s/{q:-}/page/{page}/")
        assertEquals("https://a.example/s/pies-burek/page/2/", p.urlFor(2, "pies burek"))
        assertNull(PagePatterns.generalize("https://a.example/s?id=5&page={page}", "kot"))
    }
}
