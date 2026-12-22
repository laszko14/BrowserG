package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageAcceptanceTest {
    private val rule = PageAcceptance(0)
    private fun read(now: Long, count: Int, complete: Boolean = false, quiet: Long = 0, doc: String = "d", last: String = "u$count") =
        rule.read(now, doc, count, last, complete, quiet)
    private fun verdict(now: Long, challenge: Boolean = false) = rule.verdict(now, challenge)

    @Test fun waitsWithoutAnyReading() = assertEquals(PageVerdict.WAIT, verdict(10_000))

    @Test fun showsStableListOnceBeforeSlowAdsFinish() {
        read(400, 24)
        assertEquals(PageVerdict.WAIT, verdict(400))
        assertEquals(PageVerdict.EARLY, verdict(700))
        read(1000, 24)
        assertEquals(PageVerdict.WAIT, verdict(1000))
        assertEquals(PageVerdict.WAIT, verdict(3600))
        assertEquals(PageVerdict.DONE, verdict(3700))
    }

    @Test fun listGrowingInPartsIsNotShownInTheMiddle() {
        read(400, 6)
        read(600, 12)
        read(800, 18)
        assertEquals(PageVerdict.WAIT, verdict(1000))
        assertEquals(PageVerdict.EARLY, verdict(1100))
    }

    @Test fun lateVideosDelayTheFinalReading() {
        read(400, 12)
        assertEquals(PageVerdict.EARLY, verdict(700))
        read(3600, 20)
        assertEquals(PageVerdict.WAIT, verdict(3750))
        assertEquals(PageVerdict.DONE, verdict(3900))
    }

    @Test fun replacedListCountsAsAChange() {
        read(400, 12, last = "a")
        read(650, 12, last = "b")
        assertEquals(PageVerdict.WAIT, verdict(800))
        assertEquals(PageVerdict.EARLY, verdict(950))
    }

    @Test fun completeAndQuietPageEndsAtOnce() {
        read(900, 12, complete = true, quiet = 850)
        assertEquals(PageVerdict.DONE, verdict(900))
    }

    @Test fun completePageWithConstantAnimationsStillEnds() {
        read(400, 12, complete = true)
        assertEquals(PageVerdict.EARLY, verdict(700))
        assertEquals(PageVerdict.WAIT, verdict(1300))
        assertEquals(PageVerdict.DONE, verdict(1400))
    }

    @Test fun emptyPageKeepsTheCarefulRule() {
        read(400, 0)
        assertEquals("niewczytana do końca", PageVerdict.WAIT, verdict(20_000))
        read(1000, 0, complete = true, quiet = 3000)
        assertEquals(PageVerdict.WAIT, verdict(4900))
        assertEquals("wyzwanie może zniknąć", PageVerdict.WAIT, verdict(9000, challenge = true))
        assertEquals(PageVerdict.DONE, verdict(5000))
    }

    @Test fun laterReadingFillsOnlyMissingDetails() {
        fun result(n: Int, thumb: String, duration: Int) = SearchResult("https://a.com/v/$n/", "t$n", thumb, duration, "s", "S", 1f)
        val shown = listOf(result(1, "", 0), result(2, "own2", 60)) + (3..5).map { result(it, "blank", 0) }
        val later = (1..5).associate { PagePatterns.canonical("https://a.com/v/$it/") to ("new$it" to 100 + it) }
        val changed = EarlyResults.improved(shown, later).associateBy { it.title }
        assertEquals(setOf("t1", "t3", "t4", "t5"), changed.keys)
        assertEquals("new1", changed.getValue("t1").thumbUrl)
        assertEquals(103, changed.getValue("t3").durationSec)
        assertTrue(EarlyResults.improved(shown, emptyMap()).isEmpty())
    }

    @Test fun timingLineIsRelativeToTheClick() {
        val t = SourceTiming(clickAt = 1_000, wallClickAt = 50_000)
        t.mark(SourceTiming.QUEUE, 1_005)
        t.mark(SourceTiming.CARDS, 1_900)
        t.mark(SourceTiming.CARDS, 2_500)
        t.page(50_100.4, 300.0, 700.0, 0.0)
        assertEquals("time queue=5 tab=- start=100 nav=400 dom=800 cards=900 complete=- accept=- first=- settled=- end=-", t.line())
        t.page(50_100.4, 300.0, 700.0, 8_000.0)
        assertTrue(t.line().contains("complete=8100"))
        assertEquals(t.line(), VideoSearchLogRedactor("krzysztof krawczyk", listOf("Moja" to "https://moja.com/?s={q}")).redact(t.line()))
    }
}
