package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageDiagnosisTest {
    private val empty = PageFacts(200, false, "Szukaj", "kot", 0, "", false)
    private val minute = 60_000L
    private val now = 1_800_000_000_000L

    @Test fun refusalIsNotAnEmptyResult() {
        assertEquals(StopReason.BLOCKED, PageDiagnosis.explain(empty.copy(code = 403)))
        assertEquals(StopReason.BLOCKED, PageDiagnosis.explain(empty.copy(code = 429, items = 5)))
        assertEquals(StopReason.BLOCKED, PageDiagnosis.explain(empty.copy(code = 200, challenge = true)))
        assertEquals(StopReason.BLOCKED, PageDiagnosis.explain(empty.copy(code = 0, title = "Just a moment...")))
        assertEquals(StopReason.SITE_ERROR, PageDiagnosis.explain(empty.copy(code = 502)))
    }

    @Test fun queryInTitleIsNotABlock() {
        assertEquals(StopReason.NO_RESULTS, PageDiagnosis.explain(empty.copy(title = "Captcha - szukaj", query = "captcha", noResults = true)))
        assertFalse(PageDiagnosis.blockedTitle("Peugeot 403 cabrio", "kot"))
        assertTrue(PageDiagnosis.blockedTitle("403 Forbidden", "kot"))
    }

    @Test fun siteMessageWinsOverPermanentDialogs() {
        assertEquals(StopReason.NO_RESULTS, PageDiagnosis.explain(empty.copy(gate = "age", noResults = true)))
        assertEquals(StopReason.AGE, PageDiagnosis.explain(empty.copy(gate = "age")))
        assertEquals(StopReason.CONSENT, PageDiagnosis.explain(empty.copy(gate = "consent")))
        assertEquals(StopReason.UNKNOWN_LAYOUT, PageDiagnosis.explain(empty))
        assertEquals(StopReason.NO_RESULTS, PageDiagnosis.explain(empty.copy(items = 12, gate = "consent")))
    }

    @Test fun retryAfterInSecondsAndAsDate() {
        assertEquals(120_000L, Cooldowns.parseRetryAfter(" 120 ", now))
        assertEquals(90_000L, Cooldowns.parseRetryAfter("Fri, 15 Jan 2027 08:01:30 GMT", now))
        assertEquals(0L, Cooldowns.parseRetryAfter("Fri, 15 Jan 2027 07:00:00 GMT", now))
        assertNull(Cooldowns.parseRetryAfter("soon", now))
        assertNull(Cooldowns.parseRetryAfter("", now))
    }

    @Test fun pausesGrowAndAreCapped() {
        val first = Cooldowns.next(null, 429, false, "", now)!!
        assertEquals(3 * minute, first.until - now)
        val later = first.until + minute
        val second = Cooldowns.next(first, 429, false, "", later)!!
        assertEquals(10 * minute, second.until - later)
        val third = Cooldowns.next(second.copy(level = 7), 429, false, "", later)!!
        assertEquals(30 * minute, third.until - later)
        assertEquals(3 * minute, Cooldowns.next(second, 429, false, "", second.until + 121 * minute)!!.until - (second.until + 121 * minute))
        assertEquals(Cooldowns.MAX_MS, Cooldowns.next(null, 429, false, "86400", now)!!.until - now)
        assertEquals(Cooldowns.MAX_MS, Cooldowns.next(null, 403, true, "", now)!!.until - now)
        assertEquals(3 * minute, Cooldowns.next(first, 403, false, "", later)!!.until - later)
    }

    @Test fun missingAnswerAndPlainErrorsDoNotPause() {
        for (code in listOf(0, 200, 404, 500, 503)) assertNull(Cooldowns.next(null, code, false, "", now))
        assertEquals(60_000L, Cooldowns.next(null, 503, false, "60", now)!!.until - now)
    }

    @Test fun pauseFromShiftedClockIsIgnored() {
        assertTrue(Cooldowns.active(Cooldown(now + minute, 0), now))
        assertFalse(Cooldowns.active(Cooldown(now - 1, 0), now))
        assertFalse(Cooldowns.active(Cooldown(now + 5 * 60 * minute, 0), now))
        assertFalse(Cooldowns.active(null, now))
    }
}
