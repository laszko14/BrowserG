package com.jhaiian.clint.remotevideo

import android.view.Surface
import com.jhaiian.clint.browser.webview.ClintWebView
import org.mozilla.geckoview.GeckoDisplay
import org.mozilla.geckoview.GeckoSession

/** Rysuje kartę na powierzchni innej aplikacji zamiast w jej własnym widoku. Tylko wątek główny. */
internal class RemoteDisplay(private val webView: ClintWebView) {
    private var display: GeckoDisplay? = null
    private var surface: Surface? = null

    fun show(target: Surface, width: Int, height: Int): Boolean {
        val session = webView.session
        if (!session.isOpen || !target.isValid) {
            target.release()
            return false
        }
        val shown = runCatching {
            // Sesja może mieć tylko jeden ekran, więc widok karty musi oddać swój.
            val current = display ?: run {
                webView.geckoView.releaseSession()
                session.acquireDisplay().also { display = it }
            }
            current.surfaceChanged(GeckoDisplay.SurfaceInfo.Builder(target).size(width, height).build())
            current.screenOriginChanged(0, 0)
        }.isSuccess
        if (!shown) {
            target.release()
            restore()
            return false
        }
        surface?.release()
        surface = target
        session.setActive(true)
        session.setFocused(true)
        session.setPriorityHint(GeckoSession.PRIORITY_HIGH)
        return true
    }

    /** Po powrocie z tej funkcji Gecko nie używa już powierzchni, więc odtwarzacz może ją zwolnić. */
    fun hide() {
        val old = surface ?: return
        surface = null
        runCatching { display?.surfaceDestroyed() }
        old.release()
    }

    /** Oddaje obraz widokowi karty. */
    fun restore() {
        hide()
        val old = display ?: return
        display = null
        val session = webView.session
        runCatching { session.releaseDisplay(old) }
        if (session.isOpen && webView.geckoView.session == null) runCatching { webView.geckoView.setSession(session) }
    }
}
