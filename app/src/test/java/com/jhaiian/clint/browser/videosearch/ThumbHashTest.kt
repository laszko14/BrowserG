package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class ThumbHashTest {
    /** Sztuczna „scena”: gładkie plamy jasności zależne od [seed], w dowolnym rozmiarze. */
    private fun scene(seed: Int, w: Int, h: Int) = IntArray(w * h) { i ->
        val x = (i % w) / w.toDouble()
        val y = (i / w) / h.toDouble()
        (130 + 55 * sin(seed + 7 * x + 2 * y * seed) + 45 * sin(seed * 2.3 + 9 * y - 4 * x * (seed % 3 + 1))).toInt().coerceIn(0, 255)
    }

    private fun barred(src: IntArray, w: Int, h: Int, top: Int, side: Int): IntArray {
        val ow = w + 2 * side
        val out = IntArray(ow * (h + 2 * top)) { 3 }
        for (y in 0 until h) for (x in 0 until w) out[(y + top) * ow + x + side] = src[y * w + x]
        return out
    }

    @Test fun sameSceneInOtherSizeIsClose() {
        val a = ThumbHash.of(scene(1, 160, 90), 160, 90)!!
        assertTrue(a.distance(ThumbHash.of(scene(1, 320, 180), 320, 180)!!) <= 4)
        assertTrue(a.distance(ThumbHash.of(scene(2, 160, 90), 160, 90)!!) > ThumbHash.SIMILAR)
    }

    @Test fun blackBarsDoNotMatter() {
        val src = scene(3, 160, 90)
        val plain = ThumbHash.of(src, 160, 90)!!
        assertEquals(0, plain.distance(ThumbHash.of(barred(src, 160, 90, 15, 0), 160, 120)!!))
        assertEquals(0, plain.distance(ThumbHash.of(barred(src, 160, 90, 0, 30), 220, 90)!!))
    }

    @Test fun darkSceneIsNotTreatedAsBars() {
        // Jasny jest tylko pas o wysokości 1/4 obrazu: to scena, nie pasy.
        val w = 100
        val dark = IntArray(w * 100) { i -> if (i / w in 40 until 65) 150 + i % 60 else 5 }
        assertArrayEquals(intArrayOf(0, 0, 100, 100), ThumbHash.trim(dark, w, 100))
        assertNotNull(ThumbHash.of(dark, w, 100))
    }

    @Test fun flatAndTinyImagesHaveNoHash() {
        assertNull(ThumbHash.of(IntArray(160 * 90), 160, 90))
        assertNull(ThumbHash.of(IntArray(160 * 90) { 200 + it % 3 }, 160, 90))
        assertNull(ThumbHash.of(IntArray(64) { it }, 8, 8))
    }

    @Test fun geckoRetryOnlyWhenItCanHelp() {
        val html = "\n <!doctype html>".toByteArray()
        val jpeg = byteArrayOf(-1, -40, -1, 0)
        assertTrue(ThumbRoute.worthRetry(403, "text/html", html))
        assertTrue(ThumbRoute.worthRetry(200, "text/html", html))
        assertTrue(ThumbRoute.worthRetry(200, "", html))
        assertTrue(ThumbRoute.worthRetry(200, "image/jpeg", ByteArray(0)))
        assertFalse(ThumbRoute.worthRetry(200, "application/octet-stream", jpeg))
        assertFalse(ThumbRoute.worthRetry(404, "text/html", html))
        assertFalse(ThumbRoute.worthRetry(500, "", ByteArray(0)))
    }

    @Test fun geckoIsPreferredAfterThreeRescues() {
        val route = ThumbRoute()
        repeat(2) { route.rescued("cdn.example.com") }
        assertFalse(route.prefersGecko("cdn.example.com"))
        route.rescued("cdn.example.com")
        assertTrue(route.prefersGecko("cdn.example.com"))
        assertFalse(route.prefersGecko("other.example.com"))
        route.reset()
        assertFalse(route.prefersGecko("cdn.example.com"))
    }
}
