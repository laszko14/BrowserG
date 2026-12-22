package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class VideoSearchCacheTest {
    private val now = 10 * VideoSearchCache.KEEP_MS

    @Test fun ageDecidesWhatToDo() {
        assertEquals(CacheAge.FRESH, VideoSearchCache.age(now, now))
        assertEquals(CacheAge.FRESH, VideoSearchCache.age(now - VideoSearchCache.FRESH_MS + 1, now))
        assertEquals(CacheAge.STALE, VideoSearchCache.age(now - VideoSearchCache.FRESH_MS, now))
        assertEquals(CacheAge.OLD, VideoSearchCache.age(now - VideoSearchCache.KEEP_MS, now))
        // Zegar cofnięty: nie wiadomo, ile wyniki mają naprawdę.
        assertEquals(CacheAge.OLD, VideoSearchCache.age(now + 5_000, now))
    }

    @Test fun oldAndSurplusFilesGo() {
        val files = (1..VideoSearchCache.MAX_SEARCHES + 2).associate { "f$it" to now - it * 1_000L } + ("old" to now - VideoSearchCache.KEEP_MS)
        assertEquals(setOf("f21", "f22", "old"), VideoSearchCache.surplus(files, now))
    }

    @Test fun nameDependsOnQueryAndSettings() {
        val name = VideoSearchCache.fileName("Jan Nowak", "3|50")
        assertEquals(name, VideoSearchCache.fileName(" jan nowak ", "3|50"))
        assertNotEquals(name, VideoSearchCache.fileName("jan nowak", "4|50"))
        assertNotEquals(name, VideoSearchCache.fileName("jan kowal", "3|50"))
    }
}
