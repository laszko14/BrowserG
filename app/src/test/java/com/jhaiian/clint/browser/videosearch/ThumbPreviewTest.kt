package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ThumbPreviewTest {
    @Test fun kindComesFromTheAddress() {
        assertEquals(ThumbPreview.Video("https://a.com/x.mp4?t=1"), ThumbPreview.of("https://a.com/x.mp4?t=1"))
        assertEquals(ThumbPreview.Video("https://a.com/get/8"), ThumbPreview.of("https://a.com/get/8"))
        assertEquals(ThumbPreview.Animation("https://a.com/x.GIF?t=1"), ThumbPreview.of("https://a.com/x.GIF?t=1"))
        assertEquals(ThumbPreview.Frames(listOf("https://a.com/1.webp", "https://a.com/2.webp")), ThumbPreview.of("https://a.com/1.webp\nhttps://a.com/2.webp"))
        assertNull(ThumbPreview.of(""))
        assertNull(ThumbPreview.of("blob:https://a.com/1"))
    }

    @Test fun logHasCountsWithoutAddresses() {
        assertEquals("previews A: video=1 animation=0 frames=0 none=2", ThumbPreview.summary("A", listOf("https://a.com/x.mp4", "", "")))
    }
}
