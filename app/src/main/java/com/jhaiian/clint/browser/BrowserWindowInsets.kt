package com.jhaiian.clint.browser

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.Window
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import kotlin.math.roundToInt

private fun WindowInsets.navigationEdges(density: Density, direction: LayoutDirection) =
    BrowserNavigationInsets(getLeft(density, direction), getRight(density, direction), getBottom(density))

/** [fullBleed]: treść zajmuje też pas przy aparacie, np. film na pełnym ekranie; sterowanie samo go omija. */
@Composable
internal fun BrowserWindowContent(navigationColor: Color, fullBleed: Boolean = false, content: @Composable BoxScope.() -> Unit) {
    val navigation = WindowInsets.navigationBars
    val direction = LocalLayoutDirection.current
    val horizontalCutout = WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
    Box(
        Modifier.fillMaxSize().drawBehind {
            navigation.navigationEdges(this, direction).forEachStrip(
                size.width.roundToInt(), size.height.roundToInt()
            ) { left, top, right, bottom ->
                drawRect(
                    navigationColor,
                    topLeft = Offset(left.toFloat(), top.toFloat()),
                    size = Size((right - left).toFloat(), (bottom - top).toFloat())
                )
            }
        }
    ) {
        Box(
            Modifier.fillMaxSize()
                .windowInsetsPadding(if (fullBleed) navigation else navigation.union(horizontalCutout))
                .clipToBounds(),
            content = content
        )
    }
}

@Composable
internal fun browserLinkSheetInsets(includeTop: Boolean = true): WindowInsets {
    val vertical = if (includeTop) WindowInsetsSides.Vertical else WindowInsetsSides.Bottom
    return WindowInsets.safeDrawing.only(vertical)
        .union(WindowInsets.navigationBars)
        .union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
}

@Suppress("DEPRECATION")
internal fun configureBrowserNavigationWindow(window: Window, color: Color) {
    window.navigationBarColor = android.graphics.Color.TRANSPARENT
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        window.navigationBarDividerColor = android.graphics.Color.TRANSPARENT
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
    WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars =
        color.luminance() > 0.179f
}

@Composable
internal fun BrowserSheetNavigationProtection(color: Color) {
    val view = LocalView.current
    val window = generateSequence(view.parent) { it.parent }
        .filterIsInstance<DialogWindowProvider>().firstOrNull()?.window ?: return
    val decor = window.decorView
    val protection = remember(window) { SheetNavigationDrawable() }
    val edges = WindowInsets.navigationBars.navigationEdges(LocalDensity.current, LocalLayoutDirection.current)

    DisposableEffect(window, protection) {
        val resize = android.view.View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            protection.setBounds(0, 0, decor.width, decor.height)
        }
        protection.setBounds(0, 0, decor.width, decor.height)
        decor.overlay.add(protection)
        decor.addOnLayoutChangeListener(resize)
        onDispose {
            decor.removeOnLayoutChangeListener(resize)
            decor.overlay.remove(protection)
        }
    }
    DisposableEffect(window, color) {
        configureBrowserNavigationWindow(window, color)
        onDispose { }
    }
    SideEffect { protection.update(edges, color.toArgb()) }
}

private class SheetNavigationDrawable : Drawable() {
    private val paint = Paint()
    private var edges = BrowserNavigationInsets(0, 0, 0)

    fun update(newEdges: BrowserNavigationInsets, color: Int) {
        if (edges == newEdges && paint.color == color) return
        edges = newEdges
        paint.color = color
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        edges.forEachStrip(bounds.width(), bounds.height()) { left, top, right, bottom ->
            canvas.drawRect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat(), paint)
        }
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Android")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
