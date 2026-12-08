package com.jhaiian.clint.browser

import kotlin.math.roundToInt

internal data class BrowserNavigationInsets(val left: Int, val right: Int, val bottom: Int) {
    fun forEachStrip(width: Int, height: Int, draw: (Int, Int, Int, Int) -> Unit) {
        val bottomStart = height - bottom.coerceIn(0, height)
        val leftEnd = left.coerceIn(0, width)
        val rightStart = (width - right.coerceIn(0, width)).coerceAtLeast(leftEnd)
        if (leftEnd > 0) draw(0, 0, leftEnd, bottomStart)
        if (rightStart < width) draw(rightStart, 0, width, bottomStart)
        if (bottomStart < height) draw(0, bottomStart, width, height)
    }
}

internal fun remainingBottomInset(raw: Int, reserved: Int): Int = (raw - reserved).coerceAtLeast(0)

internal fun browserBottomObstruction(toolbar: Int, ime: Int, liftToolbar: Boolean): Int =
    maxOf(ime, toolbar + if (liftToolbar) ime else 0)

internal fun browserToolbarClipping(topRange: Int, bottomRange: Int, topFraction: Float, bottomFraction: Float): Int =
    -((topRange * topFraction.coerceIn(0f, 1f)).roundToInt() +
        (bottomRange * bottomFraction.coerceIn(0f, 1f)).roundToInt())
