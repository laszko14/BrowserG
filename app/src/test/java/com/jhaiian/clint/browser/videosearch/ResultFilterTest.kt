package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResultFilterTest {
    private val host = "example.com"

    @Test fun keepsVideos() {
        assertFalse(ResultFilter.isJunk("https://example.com/video/123/kot-w-butach/", host, 0))
        assertFalse(ResultFilter.isJunk("https://www.example.com/watch?v=abc", host, 0))
        assertFalse(ResultFilter.isJunk("https://example.com/kot-w-butach-123", host, 1))
        assertFalse(ResultFilter.isJunk("https://example.com/channels/abc/videos/123", host, 0))
    }

    @Test fun dropsAffiliateAndAds() {
        assertTrue(ResultFilter.isJunk("https://example.com/1/2?aff_sub3=x&model=y", host, 1))
        assertTrue(ResultFilter.isJunk("https://example.com/ab/?tour=a&campaign=b&track=c", host, 1))
        assertTrue(ResultFilter.isJunk("https://example.com/?realDomain=x&buttonColor=y", host, 1))
    }

    @Test fun dropsSectionsHomeAndForeignSideLinks() {
        assertTrue(ResultFilter.isJunk("https://example.com/categories/abcd/", host, 0))
        assertTrue(ResultFilter.isJunk("https://example.com/models/anna/", host, 0))
        assertTrue(ResultFilter.isJunk("https://example.com/", host, 0))
        assertTrue(ResultFilter.isJunk("https://other.net/video/1/", host, 2))
        assertFalse(ResultFilter.isJunk("https://cdn.example.com/video/1/", host, 2))
        assertFalse(ResultFilter.isJunk("https://other.net/video/1/", host, 0))
    }
    @Test fun foreignLinksDropFromMainListOnlyWhenListIsOwn() {
        val own = listOf("https://example.com/a-1/", "https://www.example.com/b-2/", "https://ads.net/x")
        assertTrue(ResultFilter.mostlyOwn(own, host))
        assertFalse(ResultFilter.mostlyOwn(listOf("https://a.net/1", "https://b.net/2", "https://example.com/3"), host))
        assertTrue(ResultFilter.isJunk("https://ads.net/x", host, 0, ownList = true))
        assertFalse(ResultFilter.isJunk("https://cdn.example.com/video/1/", host, 0, ownList = true))
    }
}
