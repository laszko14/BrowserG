package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteTestLogTest {
    @Test fun findingsFirstAndNoRepeats() {
        val lines = listOf(
            "test home links 60x /model/{name}+N kind=P at=ul>li>a", "test PERSON list links 1x /video/slug(40) kind=- at=div.item.item-1>a words=9",
            "test PERSON list links 1x /video/slug(41) kind=- at=div.item.item-2>a words=9", "=> PERSON SEARCH_OK 9",
            "test PERSON film links 58x /model/{name}+N kind=P at=ul>li>a", "test PERSON film links 1x /model/{name}+N kind=P at=div.chips>a", "s1 p1 items=22", "s1 p1 items=22"
        )
        assertEquals(listOf(lines[3], lines[0], lines[1], lines[5], lines[6], lines[7]), SiteTestLog.compact(lines))
    }

    @Test fun fitsAndKeepsTheEnd() {
        val lines = (1..900).map { "test TAG list links 1x /x$it kind=- at=a$it" } + (1..900).map { "s1 krok numer $it z dłuższym opisem" } + "=> SITE BOTH_NONE 0" + "test end pages=13"
        val out = SiteTestLog.compact(lines)
        assertTrue(out.sumOf { it.length + 3 } <= SiteTestLog.MAX_CHARS)
        assertEquals("=> SITE BOTH_NONE 0", out.first())
        assertEquals("test end pages=13", out.last())
        assertFalse(out.any { "kind=-" in it })
        assertEquals(1, out.count { it.startsWith("…") })
    }
}
