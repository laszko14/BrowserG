package com.jhaiian.clint.browser.video

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoQuickButtonsTest {
    private val width = 800f
    private val height = 360f

    private fun layout(button: QuickButton, y: Float) =
        quickMenuLayout(button, Offset(38f, y), buttonSize = 44f, optionSize = 44f, widthPx = width, heightPx = height, marginPx = 4f)

    @Test
    fun optionsFitOnScreenNextToLeftEdge() {
        QuickButton.entries.forEachIndexed { index, button ->
            val menu = layout(button, height / 2f + (index - 1) * 54f)
            button.options.indices.map { menu.optionCenter(it) }.forEach {
                assertTrue("$button $it", it.x in 22f..width - 22f && it.y in 22f..height - 22f)
            }
        }
    }

    @Test
    fun seekOptionsFollowFingerDirection() {
        val menu = layout(QuickButton.FORWARD, 234f)
        fun picked(dx: Float, dy: Float) = QuickButton.FORWARD.options[menu.optionInDirection(Offset(dx, dy))]
        assertEquals(30f, picked(0f, -40f), 0f)
        assertEquals(60f, picked(-40f, 0f), 0f)
        assertEquals(90f, picked(40f, 0f), 0f)
        assertEquals(-1, menu.optionInDirection(Offset(0f, 40f)))
    }

    @Test
    fun speedTapTogglesBetweenFastAndNormal() {
        assertEquals(1.5f, QuickButton.SPEED.tapFor(1f), 0f)
        assertEquals(1f, QuickButton.SPEED.tapFor(1.5f), 0f)
        assertEquals(1.5f, QuickButton.SPEED.tapFor(2f), 0f)
        assertEquals(10f, QuickButton.BACK.tapFor(1.5f), 0f)
    }
}
