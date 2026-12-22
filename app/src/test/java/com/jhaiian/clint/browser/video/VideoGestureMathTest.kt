package com.jhaiian.clint.browser.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoGestureMathTest {
    @Test
    fun splitsScreenIntoZones() {
        assertEquals(VideoTapZone.LEFT, VideoGestureMath.tapZone(100f, 1000))
        assertEquals(VideoTapZone.CENTER, VideoGestureMath.tapZone(500f, 1000))
        assertEquals(VideoTapZone.RIGHT, VideoGestureMath.tapZone(900f, 1000))
    }

    @Test
    fun slowFingerSeeksPreciselyFastFingerSeeksFar() {
        assertEquals(1f, VideoGestureMath.seekSeconds(1f, speed = 1f, widthCm = 15f), 0.001f)
        assertEquals(20f, VideoGestureMath.seekSeconds(1f, speed = 20f, widthCm = 15f), 0.001f)
        assertEquals(-1f, VideoGestureMath.seekSeconds(-1f, speed = 0f, widthCm = 15f), 0.001f)
    }

    @Test
    fun fingerSpeedIsSmoothed() {
        assertEquals(4f, VideoGestureMath.fingerSpeed(0f, 0.1f, 10L), 0.001f)
        assertTrue(VideoGestureMath.fingerSpeed(10f, 0f, 10L) in 5.9f..6.1f)
        assertTrue(VideoGestureMath.fingerSpeed(0f, 1f, 0L).isFinite())
    }

    @Test
    fun holdRateMovesInSteps() {
        assertEquals(2f, VideoGestureMath.holdRate(2f, 0.01f), 0f)
        assertEquals(2.5f, VideoGestureMath.holdRate(2f, 0.04f), 0f)
        assertEquals(1.5f, VideoGestureMath.holdRate(2f, -0.04f), 0f)
        assertEquals(4f, VideoGestureMath.holdRate(2f, 1f), 0f)
        assertEquals(0.25f, VideoGestureMath.holdRate(2f, -1f), 0f)
    }
}
