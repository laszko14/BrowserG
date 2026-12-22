package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FastRouteTest {
    private val now = 1_000_000L

    @Test fun lightRouteNeedsTwoAgreements() {
        val once = RouteInfo().after(true, 400, now)
        assertFalse(once.light)
        assertTrue(once.undecided(now))
        val twice = once.after(true, 600, now)
        assertTrue(twice.light)
        assertFalse(twice.undecided(now))
        assertEquals(listOf(400, 600), twice.times)
    }

    @Test fun twoFailuresInARowGoBackToTheTabForAWeek() {
        val good = RouteInfo().after(true, 400, now).after(true, 400, now).withFirst(900)
        val shaky = good.after(false, 0, now)
        assertTrue(shaky.light)
        assertEquals(0, shaky.after(true, 400, now).bad)
        val off = shaky.after(false, 0, now)
        assertFalse(off.light)
        assertFalse(off.undecided(now + RouteInfo.RETRY_MS - 1))
        assertTrue(off.undecided(now + RouteInfo.RETRY_MS))
        assertEquals(900, off.firstMs)
    }

    @Test fun waitLimitFollowsMeasuredTimes() {
        assertEquals(RouteInfo.LIMIT_MIN_MS, RouteInfo(times = listOf(300)).limitMs)
        assertEquals(6_000L, RouteInfo(times = listOf(300, 4_000)).limitMs)
        assertEquals(RouteInfo.LIMIT_MAX_MS, RouteInfo(times = listOf(20_000)).limitMs)
    }

    @Test fun sameListNeedsNinetyPercent() {
        val tab = (1..20).mapTo(HashSet()) { "v$it" }
        assertTrue(RouteInfo.same(tab, tab - setOf("v1", "v2") + "extra"))
        assertFalse(RouteInfo.same(tab, tab - setOf("v1", "v2", "v3")))
        assertFalse(RouteInfo.same(emptySet(), tab))
    }

    @Test fun fastestSitesGoFirst() {
        val first = mapOf("slow" to 9_000, "fast" to 700)
        assertEquals(listOf("fast", "new", "slow"), RouteInfo.order(listOf("slow", "new", "fast")) { first[it] ?: 0 })
    }

    @Test fun pageTextUsesDeclaredEncoding() {
        val text = "zażółć"
        val latin2 = charset("ISO-8859-2")
        assertEquals(text, PageText.decode(text.toByteArray(), "text/html"))
        assertEquals(text, PageText.decode(text.toByteArray(latin2), "text/html; charset=iso-8859-2"))
        val meta = "<meta charset=\"iso-8859-2\">$text"
        assertEquals(meta, PageText.decode(meta.toByteArray(latin2), "text/html"))
        assertEquals(text, PageText.decode(text.toByteArray(), "text/html; charset=nonsense"))
    }
}
