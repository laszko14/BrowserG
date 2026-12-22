package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LightPageTest {
    private fun q(own: Int, missing: Int, placeholder: Int = 0) =
        LightPage.quality(List(own) { "https://x/$it.jpg" } + List(missing) { "" } + List(placeholder) { "https://x/none.jpg" })

    @Test fun repeatedImageIsNotAThumbnail() {
        assertEquals(LightPage.Quality(12, 4), q(4, 3, 5))
        assertEquals(LightPage.Quality(6, 6), q(4, 0, 2))
    }

    @Test fun reloadsOnlyWhenManyThumbnailsAreMissing() {
        assertTrue(LightPage.suspicious(q(0, 0)))
        assertTrue(LightPage.suspicious(q(6, 4)))
        assertFalse(LightPage.suspicious(q(7, 3)))
        assertFalse(LightPage.suspicious(q(1, 3)))
        assertTrue(LightPage.suspicious(q(2, 0, 20)))
    }

    @Test fun imagesAreNeededOnlyWhenTheyChangeSomething() {
        assertTrue(LightPage.better(q(20, 0), q(2, 0, 18)))
        assertTrue(LightPage.better(q(5, 0), q(0, 0)))
        assertFalse(LightPage.better(q(6, 4), q(6, 4)))
        assertFalse(LightPage.better(q(0, 0), q(0, 0)))
    }
}
