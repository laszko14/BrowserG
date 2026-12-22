package com.jhaiian.clint.browser.video

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoQuickLayoutTest {
    private val buttons = QuickButton.entries.toList()

    @Test
    fun defaultColumnIsCenteredAtLeftEdge() {
        val centers = QuickLook().centers(buttons, 800f, 360f, 20f, 1f)
        assertEquals(listOf(Offset(58f, 126f), Offset(58f, 180f), Offset(58f, 234f)), centers)
    }

    @Test
    fun placesAreSeparateForEachOrientationAndStayOnScreen() {
        val look = QuickLook(sizeDp = 80).withPlaces(true, mapOf(QuickButton.BACK to Offset(1f, 0f)))
        assertEquals(Offset(760f, 40f), look.centers(buttons, 800f, 360f, 0f, 1f)[1])
        assertEquals(QuickLook(sizeDp = 80).centers(buttons, 360f, 800f, 0f, 1f), look.centers(buttons, 360f, 800f, 0f, 1f))
    }

    @Test
    fun savedPlaceIsValidated() {
        assertEquals(Offset(0.25f, 0.5f), parsePlace("0.25;0.5"))
        listOf(null, "", "0.2", "2;0.5", "a;b", "NaN;0.5").forEach { assertNull(it, parsePlace(it)) }
    }

    @Test
    fun alignsOnlyToNearNeighbours() {
        assertEquals(Offset(58f, 200f), alignToOthers(Offset(63f, 200f), listOf(Offset(58f, 126f)), 8f))
        assertEquals(Offset(70f, 200f), alignToOthers(Offset(70f, 200f), listOf(Offset(58f, 126f)), 8f))
    }

    @Test
    fun optionsFitAroundPlacedButtonOfAnySize() {
        for (size in listOf(32f, 44f, 80f)) for (button in buttons) for (x in listOf(0f, 100f, 400f, 800f)) for (y in listOf(0f, 120f, 240f, 360f)) {
            val center = keepOnScreen(Offset(x, y), size, 800f, 360f)
            val option = size.coerceIn(44f, 52f)
            val menu = quickMenuLayout(button, center, size, option, 800f, 360f, 4f)
            button.options.indices.map { menu.optionCenter(it) }.forEach {
                assertTrue("$button $size $center $it", it.x in option / 2..800f - option / 2 && it.y in option / 2..360f - option / 2)
            }
        }
    }
}
