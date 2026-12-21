package com.jhaiian.clint.ui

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
import androidx.core.view.WindowInsetsCompat

/**
 * Górny bezpieczny odstęp: pasek stanu albo wycięcie na aparat, zależnie co większe.
 * Przy schowanym pasku stanu sam `statusBarsPadding()` daje 0 i górny pasek ekranu wchodził pod otwór aparatu.
 */
fun Modifier.safeTopBarPadding(): Modifier = composed {
    windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top))
}

/**
 * Wywołuje [onChange] (na wątku UI, po przetworzeniu insets) przy każdym pokazaniu i schowaniu klawiatury w tym oknie.
 * Listener na decorView przekazuje insets dalej bez zmian, więc nie zmienia układu okna.
 */
fun Window.observeImeVisibility(onChange: (Boolean) -> Unit) {
    var last = false
    ViewCompat.setOnApplyWindowInsetsListener(decorView) { view, insets ->
        val ime = insets.isVisible(WindowInsetsCompat.Type.ime())
        if (ime != last) {
            last = ime
            view.post { onChange(ime) }
        }
        ViewCompat.onApplyWindowInsets(view, insets)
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
