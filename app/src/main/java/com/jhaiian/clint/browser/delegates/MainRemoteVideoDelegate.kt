package com.jhaiian.clint.browser.delegates

import android.content.ComponentName
import android.content.Intent
import android.widget.Toast
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.logs.logged
import com.jhaiian.clint.browser.webview.ClintGecko
import com.jhaiian.clint.browser.webview.ClintWebView
import com.jhaiian.clint.remotevideo.RemoteVideoContract
import com.jhaiian.clint.remotevideo.RemoteVideoHub

private val MPVG_PACKAGES = listOf(MPVG_PACKAGE, "$MPVG_PACKAGE.preview", "$MPVG_PACKAGE.debug")
private const val TAKEOVER_POLL_MS = 100L
private const val TAKEOVER_POLLS = 40
private const val FULLSCREEN_RETRY_MS = 500L

/** Przycisk „MpvG (test)”: film dalej odtwarza strona, a MpvG dostaje jej obraz i sterowanie. */
internal fun MainActivity.showVideoInMpvG() {
    val webView = tabManager.activeTab?.webView ?: return
    val target = MPVG_PACKAGES.map { ComponentName(it, RemoteVideoContract.PLAYER_ACTIVITY) }
        .firstOrNull { runCatching { packageManager.getActivityInfo(it, 0) }.isSuccess }
    if (target == null) {
        Toast.makeText(this, R.string.remote_video_player_missing, Toast.LENGTH_LONG).show()
        return
    }
    if (!uiState.video.active) enterVideoTakeover(pip = false)
    openWhenTakenOver(webView, target, TAKEOVER_POLLS)
}

/** Najpierw film musi wypełnić stronę, bo MpvG pokazuje całą stronę. */
private fun MainActivity.openWhenTakenOver(webView: ClintWebView, target: ComponentName, pollsLeft: Int) {
    if (isFinishing || isDestroyed || tabManager.activeTab?.webView !== webView) return
    if (!uiState.video.active) {
        if (pollsLeft > 0) window.decorView.postDelayed({ openWhenTakenOver(webView, target, pollsLeft - 1) }, TAKEOVER_POLL_MS)
        else Toast.makeText(this, R.string.remote_video_failed, Toast.LENGTH_LONG).show()
        return
    }
    val title = if (webView.isPrivate) "" else webView.title.orEmpty().take(200)
    val token = RemoteVideoHub.begin(this, webView, title, listOf(target.packageName))
    // NO_USER_ACTION: wyjście do MpvG nie może włączyć obrazu w obrazie.
    val intent = Intent().setComponent(target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        .putExtra(RemoteVideoContract.EXTRA_BROWSER_PACKAGE, packageName)
        .putExtra(RemoteVideoContract.KEY_TOKEN, token)
    if (runCatching { startActivity(intent) }.logged("MpvG (test)").isFailure) {
        RemoteVideoHub.end()
        Toast.makeText(this, R.string.remote_video_failed, Toast.LENGTH_LONG).show()
    }
}

/** Strona wyszła z pełnego ekranu, gdy film jest w MpvG: przypnij film i poproś o pełny ekran jeszcze raz. */
internal fun MainActivity.keepRemoteVideoFullscreen(webView: ClintWebView) {
    webView.broadcastScript("window.__clintVt&&window.__clintVt.pin()")
    window.decorView.postDelayed({
        if (RemoteVideoHub.isShowing(webView)) ClintGecko.allowScriptedFullscreen {
            if (RemoteVideoHub.isShowing(webView)) webView.broadcastScript("window.__clintVt&&window.__clintVt.cmd('full',0)")
        }
    }, FULLSCREEN_RETRY_MS)
}
