package com.jhaiian.clint.browser.delegates

import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.adtest.AdTest
import com.jhaiian.clint.browser.webview.ClintGecko
import org.mozilla.geckoview.GeckoSession

/**
 * Zamyka kartę, o której zamknięcie prosi dodatek (`tabs.remove`), np. okno z reklamą zablokowane przez uBlock Origin.
 * Zwraca false, gdy sesja nie jest zwykłą kartą (np. strona wczytywana w tle przez wyszukiwarkę wideo) albo karta
 * jest przypięta; dodatek dostaje wtedy odmowę.
 */
internal fun MainActivity.closeTabForExtension(session: GeckoSession): Boolean {
    if (isFinishing || isDestroyed) return false
    val tab = tabManager.tabs.firstOrNull { it.webView.session === session } ?: return false
    if (tab.isPinned || tab.isRefreshLinkTab || tabManager.isGhostTab(tab)) return false
    AdTest.onClosedByAddon(session)
    // Sesji nie wolno zamykać w trakcie obsługi pytania od silnika.
    ClintGecko.main.post {
        if (isDestroyed) return@post
        val index = tabManager.tabs.indexOfFirst { it.id == tab.id }
        if (index < 0) return@post
        if (!closePopupTabToOpener(tab)) {
            // Okna otwarte przez stronę nie trafiają do ostatnio zamkniętych, bo to zwykle reklamy.
            if (tab.openerTabId == null) recordClosedTabs(listOf(tab), System.currentTimeMillis())
            onTabClosed(index)
        }
        onTabGroupsChanged()
    }
    return true
}
