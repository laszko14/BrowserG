package com.jhaiian.clint.browser.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoHudTest {
    @Test
    fun remainingAtRateOnlyWhenNotNormal() {
        assertNull(remainingAtRate(60_000, 1f))
        assertNull(remainingAtRate(60_000, 0f))
        assertEquals(40_000L, remainingAtRate(60_000, 1.5f))
    }

    @Test
    fun downloadFromByteCounter() {
        assertEquals(8.0, megabitsPerSecond(1_000_000, 2_000_000, 1000)!!, 0.001)
        assertNull(megabitsPerSecond(-1, 2_000_000, 1000))
        assertNull(megabitsPerSecond(5, -1, 1000))
    }

    @Test
    fun bufferedNeverBeforePosition() {
        assertEquals(0.5f, bufferedFraction(50, 20, 100), 0f)
        assertEquals(0.8f, bufferedFraction(50, 80, 100), 0f)
        assertEquals(1f, bufferedFraction(50, 500, 100), 0f)
        assertEquals(0f, bufferedFraction(50, 80, -1), 0f)
    }

    @Test
    fun savedCornerHiddenAndDefault() {
        assertNull(VideoHudSettings.cornerOf("hidden", HudCorner.TOP_LEFT))
        assertEquals(HudCorner.TOP_LEFT, VideoHudSettings.cornerOf(null, HudCorner.TOP_LEFT))
        assertEquals(HudCorner.BOTTOM_RIGHT, VideoHudSettings.cornerOf("bottom_right", null))
    }

    @Test
    fun hudAvoidsCameraOnlyInItsCorner() {
        val hole = listOf(CameraHole(0, 930, 136, 1040))
        fun shift(corner: HudCorner, from: Int = 21, to: Int = 126) = cameraShift(hole, corner, 2400, 1080, from, to)
        assertEquals(136, shift(HudCorner.BOTTOM_LEFT))
        assertEquals(0, shift(HudCorner.TOP_LEFT))
        assertEquals(0, shift(HudCorner.BOTTOM_RIGHT))
        assertEquals(0, shift(HudCorner.BOTTOM_LEFT, 300, 405))
        assertEquals(136, cameraShift(listOf(CameraHole(2264, 40, 2400, 150)), HudCorner.TOP_RIGHT, 2400, 1080, 21, 126))
    }
}
