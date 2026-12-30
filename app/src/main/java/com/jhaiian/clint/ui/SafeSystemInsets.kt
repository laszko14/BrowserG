package com.jhaiian.clint.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.Window
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Górny bezpieczny odstęp: pasek stanu albo wycięcie na aparat, zależnie co większe.
 * Przy schowanym pasku stanu sam `statusBarsPadding()` daje 0 i górny pasek ekranu wchodził pod otwór aparatu.
 */
fun Modifier.safeTopBarPadding(): Modifier = composed {
    windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top))
}

/**
 * Wywołuje [onChange] (na wątku UI, po przetworzeniu insets) przy pokazaniu i schowaniu klawiatury w tym oknie.
 * Schowanie zgłasza dopiero po animacji: wcześniejsze schowanie paska stanu odsłania jasny pas zjeżdżającej klawiatury.
 *
 * Słucha własny, pusty widok w decorView, a nie sam decorView: GeckoView przy dołączeniu do okna ustawia na decorView
 * swój listener insets (a przy odłączeniu go zeruje), więc nasz przestawał działać po otwarciu pierwszej karty.
 */
fun Window.observeImeVisibility(onChange: (Boolean) -> Unit) {
    val decor = decorView as? ViewGroup ?: return
    // Ponowne wywołanie dla tego samego okna zastępuje poprzedniego obserwatora.
    for (i in decor.childCount - 1 downTo 0) if (decor.getChildAt(i) is ImeProbeView) decor.removeViewAt(i)
    decor.addView(ImeProbeView(context, onChange), ViewGroup.LayoutParams(0, 0))
}

private class ImeProbeView(context: Context, private val onChange: (Boolean) -> Unit) : View(context) {
    private var last = false
    private var imeAnimations = 0

    init {
        visibility = INVISIBLE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            report(insets.isVisible(WindowInsetsCompat.Type.ime()))
            insets
        }
        ViewCompat.setWindowInsetsAnimationCallback(this, object : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            override fun onPrepare(animation: WindowInsetsAnimationCompat) {
                if (animation.isIme()) imeAnimations++
            }

            override fun onProgress(insets: WindowInsetsCompat, runningAnimations: List<WindowInsetsAnimationCompat>) = insets

            override fun onEnd(animation: WindowInsetsAnimationCompat) {
                if (!animation.isIme()) return
                imeAnimations = (imeAnimations - 1).coerceAtLeast(0)
                ViewCompat.getRootWindowInsets(this@ImeProbeView)?.let { report(it.isVisible(WindowInsetsCompat.Type.ime())) }
            }
        })
    }

    private fun WindowInsetsAnimationCompat.isIme() = typeMask and WindowInsetsCompat.Type.ime() != 0

    private fun report(visible: Boolean) {
        if (visible == last || (!visible && imeAnimations > 0)) return
        last = visible
        post { onChange(visible) }
    }
}

/**
 * Gdy pasek stanu jest schowany, a otwiera się klawiatura, okno klawiatury (np. Gboard) maluje w miejscu paska stanu
 * jednolity jasny pas nad aplikacją, a aplikacja dostaje odstęp 0. Dlatego na czas pisania pokazujemy zwykły pasek
 * stanu (aplikacja dostaje wtedy poprawny odstęp), a po schowaniu klawiatury chowamy go z powrotem.
 * Dotyczy tylko okien, w których pasek stanu ma być schowany ([hideStatusBar]).
 */
fun Window.syncStatusBarWithIme(hideStatusBar: () -> Boolean) {
    observeImeVisibility { imeVisible ->
        if (!hideStatusBar()) return@observeImeVisibility
        val controller = WindowCompat.getInsetsController(this, decorView)
        if (imeVisible) controller.show(WindowInsetsCompat.Type.statusBars())
        else controller.hide(WindowInsetsCompat.Type.statusBars())
    }
}
