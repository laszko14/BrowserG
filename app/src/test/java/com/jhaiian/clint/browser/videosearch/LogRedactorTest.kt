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

    @Test fun hidesQueryEncodedMoreThanOnce() {
        for (gap in listOf("%2B", "%252B", "%2520", "%25252B", "+-+")) assertEquals(gap, "next=https://xxx.com/s?q={q}&p=2", r.redact("next=https://vidhub.com/s?q=Kot${gap}w${gap}butach&p=2"))
        assertEquals("x%2B{q}", VideoSearchLogRedactor("Jan Nowak", emptyList()).redact("x%2Bjan%252Bnowak"))
    }

    @Test fun hidesSiteNamesAndBareDomains() {
        val out = r.redact("[Filmownia] more='Więcej z VidHub' redirect vidhub.com error at filmownia")
        assertFalse(out.contains("Filmownia", ignoreCase = true))
        assertFalse(out.contains("vidhub", ignoreCase = true))
        assertTrue(out.contains("[strona1]"))
        assertTrue(out.contains("redirect strona2"))
        assertEquals("cdn xxx.com", r.redact("cdn static.example.net"))
    }

    @Test fun siteNamedLikeDomainGetsAlias() {
        val d = VideoSearchLogRedactor("abc", listOf("Klipy.tv" to "https://klipy.tv/search/?q={q}"))
        assertEquals("[strona1] https://xxx.com/search/?q={q} mode=AUTO", d.redact("[Klipy.tv] https://klipy.tv/search/?q={q} mode=AUTO"))
    }

    @Test fun keepsDiagnostics() {
        val line = "p1 items=24 new=20 match=12 next=- pager=3 more='Load more' stop NO_NEW pages=2 found=12 mode=BUTTON"
        assertEquals(line, r.redact(line))
        assertEquals("error IllegalStateException: boom", r.redact("error IllegalStateException: boom"))
    }

    @Test fun pathShapeHidesContent() {
        assertEquals("/video/N/slug(12)/", VideoSearchLogRedactor.pathShape("https://x.com/video/123/kot-w-butach/"))
        assertEquals("/watch?v=id", VideoSearchLogRedactor.pathShape("https://x.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("/id(9)", VideoSearchLogRedactor.pathShape("https://x.com/abcXYZ123"))
    }

    @Test fun hostOf() {
        assertEquals("filmownia.pl", VideoSearchLogRedactor.hostOf("https://www.filmownia.pl/szukaj?q={q}"))
    }
    @Test fun hidesCutAndRespacedQuery() {
        val one = VideoSearchLogRedactor("Alphabetagam", emptyList())
        assertEquals("a:HD 22K 19:15 {q}\"", one.redact("a:HD 22K 19:15 Alphabetaga\""))
        assertEquals("{q} film", one.redact("Alpha Beta-Gam film"))
        assertEquals("Alpha film", one.redact("Alpha film"))
        assertEquals("a:{q}", r.redact("a:Kot w but"))
        assertEquals("p1 items=5 kot", VideoSearchLogRedactor("kotek", emptyList()).redact("p1 items=5 kot"))
    }
}
