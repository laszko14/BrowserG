package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogRedactorTest {
    private val r = VideoSearchLogRedactor(
        "kot w butach",
        listOf("Filmownia" to "https://www.filmownia.pl/szukaj?q={q}&page={page}", "VidHub" to "https://m.vidhub.com/search/{q}")
    )

    @Test fun hidesHostsButKeepsPathAndParams() {
        val out = r.redact("p1 load https://www.filmownia.pl/szukaj?q=kot+w+butach&page=2")
        assertEquals("p1 load https://xxx.com/szukaj?q={q}&page=2", out)
    }

    @Test fun hidesQueryInPathAndPercentEncoding() {
        assertEquals("p2 URL load https://xxx.com/search/{q}/2", r.redact("p2 URL load https://m.vidhub.com/search/kot-w-butach/2"))
        assertEquals("next=https://xxx.com/s?k={q}", r.redact("next=https://cdn.other.net/s?k=kot%20w%20butach"))
    }

    @Test fun hidesSiteNamesAndBareDomains() {
        val out = r.redact("[Filmownia] more='Więcej z VidHub' redirect vidhub.com error at filmownia")
        assertFalse(out.contains("Filmownia", ignoreCase = true))
        assertFalse(out.contains("vidhub", ignoreCase = true))
        assertTrue(out.contains("[strona1]"))
        assertTrue(out.contains("xxx.com"))
    }

    @Test fun keepsDiagnostics() {
        val line = "p1 items=24 new=20 match=12 next=- pager=3 more='Load more' stop NO_NEW pages=2 found=12 mode=BUTTON"
        assertEquals(line, r.redact(line))
        assertEquals("error IllegalStateException: boom", r.redact("error IllegalStateException: boom"))
    }

    @Test fun hostOf() {
        assertEquals("filmownia.pl", VideoSearchLogRedactor.hostOf("https://www.filmownia.pl/szukaj?q={q}"))
    }
}
