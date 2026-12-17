package com.jhaiian.clint.browser.delegates

import com.jhaiian.clint.browser.markers.markersSafely
import com.jhaiian.clint.browser.markers.markerUrlShape
import com.jhaiian.clint.browser.markers.VideoMarkerController
import com.jhaiian.clint.browser.markers.VideoMarkerMenuAction
import com.jhaiian.clint.browser.webview.*
import com.jhaiian.clint.browser.sheets.*
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.hasMainModalOverlay

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.ViewConfiguration
import com.jhaiian.clint.browser.webview.ClintWebView
import android.widget.Toast
import kotlin.math.abs
import org.json.JSONObject
import com.jhaiian.clint.R

// GeckoView 160 APZ uses the default ui.click_hold_context_menus.delay (ms).
private const val GECKO_TOUCH_HOLD_MS = 500L
private const val EVENT_CLOCK_TOLERANCE_MS = 16L

private data class ScriptHit(
    val image: String,
    val alt: String,
    val link: String,
    val screenX: Double,
    val screenY: Double,
    val markerHitId: String,
    val markerReason: String = ""
)

private class LongPressHit(val press: WebPress) {
    var gecko: ContextMenuInfo? = null
    var script: ScriptHit? = null
}

private val longPressHits = java.util.WeakHashMap<ClintWebView, LongPressHit>()

private fun WebPress.reachedContextMenuThreshold(observedAt: Long): Boolean =
    secondaryMouse || observedAt - startedAt >= GECKO_TOUCH_HOLD_MS

private fun MainActivity.collectScriptHit(webView: ClintWebView, message: JSONObject) {
    val press = webView.webPress ?: return
    if (!webView.isWebPressCurrent(press) || press.resolved ||
        message.optBoolean("secondaryMouse") != press.secondaryMouse
    ) return

    val observedUntil = press.upTime ?: SystemClock.uptimeMillis()
    if (!press.reachedContextMenuThreshold(observedUntil)) return
    val endEpoch = press.downEpochMs + (observedUntil - press.startedAt)
    val downAt = message.optDouble("downAt")
    val eventAt = message.optDouble("eventAt")
    val x = message.optDouble("x")
    val y = message.optDouble("y")
    // Tap timeout bounds the delay of the DOM down only. The Android contact
    // duration and the trusted DOM contextmenu time gate touch long-press.
    if (!downAt.isFinite() || !eventAt.isFinite() ||
        downAt < press.downEpochMs - EVENT_CLOCK_TOLERANCE_MS ||
        downAt > press.downEpochMs + ViewConfiguration.getTapTimeout() ||
        eventAt < downAt || eventAt > endEpoch + EVENT_CLOCK_TOLERANCE_MS ||
        (!press.secondaryMouse && eventAt < press.downEpochMs + GECKO_TOUCH_HOLD_MS - EVENT_CLOCK_TOLERANCE_MS) ||
        !webView.matchesWebPressPosition(press, message.optDouble("downX"), message.optDouble("downY")) ||
        !webView.matchesWebPressPosition(press, x, y)
    ) return

    val script = ScriptHit(message.optString("image"), message.optString("alt"), message.optString("link"), x, y,
        message.optString("markerHitId"), message.optString("markerReason").take(64))
    if (script.image.isEmpty() && script.link.isEmpty()) return
    collectLongPress(webView, press) { it.script = script }
}

internal fun MainActivity.setupLinkLongPress(webView: ClintWebView) {
    webView.webPressContext = context@{ starting ->
        val tab = tabManager.activeTab ?: return@context null
        if (tab.webView !== webView || sideDrawer.active || !hasWindowFocus() ||
            (starting && !webPressDownInContent) ||
            uiState.isHomePage || uiState.searchOverlayOpen || uiState.tabSwitcherOpen ||
            hasMainModalOverlay(this, uiState)
        ) return@context null
        val profile = activeProfileId()
        if (com.jhaiian.clint.profiles.ActiveProfile.id(this) != profile) return@context null
        WebPressContext(tab.id, profile, uiState.profileRevision, tab.isIncognito)
    }
    webView.imageHitListener = { message -> collectScriptHit(webView, message) }
    webView.contextMenuListener = menu@{ info ->
        val press = webView.webPress ?: return@menu
        // With no timestamp or touch ID, Gecko data alone can only be considered
        // while the original contact is still held.
        if (press.upTime != null || !press.reachedContextMenuThreshold(SystemClock.uptimeMillis()) ||
            !webView.matchesWebPressPosition(press, info.screenX.toDouble(), info.screenY.toDouble())
        ) return@menu
        collectLongPress(webView, press) {
            it.gecko = info
        }
    }
}

private fun MainActivity.collectLongPress(webView: ClintWebView, press: WebPress, update: (LongPressHit) -> Unit) {
    if (press.resolved || !webView.isWebPressCurrent(press)) return
    val hit = longPressHits[webView]?.takeIf { it.press === press } ?: LongPressHit(press).also { created ->
        longPressHits[webView] = created
        ClintGecko.main.postDelayed({
            if (longPressHits[webView] === created) {
                longPressHits.remove(webView)
                resolveLongPress(webView, created)
            }
        }, 350)
    }
    update(hit)
    if (hit.gecko != null && hit.script != null) {
        longPressHits.remove(webView)
        resolveLongPress(webView, hit)
    }
}

private fun MainActivity.resolveLongPress(webView: ClintWebView, hit: LongPressHit) {
    val press = hit.press
    if (press.resolved || !webView.isWebPressCurrent(press)) return
    val script = hit.script
    val info = hit.gecko?.takeIf { gecko ->
        script == null || (abs(gecko.screenX - script.screenX) <= 1.0 &&
            abs(gecko.screenY - script.screenY) <= 1.0 &&
            (gecko.linkUrl.isNullOrEmpty() || script.link.isEmpty() || gecko.linkUrl == script.link))
    }
    val geckoImage = if (info?.type == ContextMenuInfo.TYPE_IMAGE) info.srcUrl.orEmpty() else ""
    val image = script?.image.orEmpty().ifEmpty { geckoImage }
    val link = info?.linkUrl.orEmpty().ifEmpty { script?.link.orEmpty() }
    val alt = (info?.altText ?: info?.title).orEmpty().trim().ifEmpty { script?.alt.orEmpty().trim() }
    val synthetic = VideoMarkerController.isFixtureImage(script?.image.orEmpty()) ||
        VideoMarkerController.isFixtureImage(hit.gecko?.srcUrl.orEmpty()) ||
        script?.link == VideoMarkerController.FIXTURE_TARGET || hit.gecko?.linkUrl == VideoMarkerController.FIXTURE_TARGET
    if (synthetic) {
        press.resolved = true
        if (info != null && script != null && geckoImage == script.image && link.isEmpty() &&
            VideoMarkerController.isFixtureImage(geckoImage)
        ) {
            val action = markersSafely { videoMarkers.offer(webView, press, script.markerHitId, "", geckoImage, fixtureHit = true) }
            if (action != null && uiState.imageLongPressRequest == null) {
                uiState.imageLongPressRequest = ImageLongPressRequest("", "", isStandalone = false,
                    markerAction = action, fixtureOnly = true)
            }
        }
        return
    }
    if (link.isEmpty() && image.isEmpty()) return
    press.resolved = true
    val structuralLink = info?.type == ContextMenuInfo.TYPE_NONE && !info.linkUrl.isNullOrEmpty()
    val gateReason = when {
        info == null -> if (hit.gecko == null) "NO_GECKO_HIT" else "GECKO_SCRIPT_MISMATCH"
        script == null -> "NO_SCRIPT_HIT"
        script.markerHitId.isEmpty() -> "NO_MARKER_ID_" + script.markerReason.ifEmpty { "UNKNOWN" }
        !(info.type == ContextMenuInfo.TYPE_IMAGE || info.type == ContextMenuInfo.TYPE_VIDEO || structuralLink) -> "TYPE_UNSUPPORTED"
        info.linkUrl.orEmpty() != script.link -> "LINK_MISMATCH"
        !(link.isNotEmpty() || geckoImage.isNotEmpty() && geckoImage == script.image) -> "NO_LINK_OR_IMAGE"
        else -> null
    }
    if (gateReason != null) {
        val hitType = when (hit.gecko?.type) {
            null -> "NONE_GECKO"
            ContextMenuInfo.TYPE_IMAGE -> "IMAGE"
            ContextMenuInfo.TYPE_VIDEO -> "VIDEO"
            ContextMenuInfo.TYPE_NONE -> "NONE"
            else -> "OTHER"
        }
        markersSafely {
            webView.markersObserver?.takeIf { it.isObserving(webView) }
                ?.onMenuDecision(webView, "LONGPRESS", gateReason, hitType, markerUrlShape(link))
        }
    }
    val markerAction = if (info != null && script != null && script.markerHitId.isNotEmpty() &&
        (info.type == ContextMenuInfo.TYPE_IMAGE || info.type == ContextMenuInfo.TYPE_VIDEO || structuralLink) &&
        info.linkUrl.orEmpty() == script.link &&
        (link.isNotEmpty() || geckoImage.isNotEmpty() && geckoImage == script.image)
    ) markersSafely {
        // An overlay (duration badge, play icon) over a thumbnail yields TYPE_NONE in Gecko; when the page script
        // confirmed an image under the touch point inside the same link, the legacy card-proof gate is not needed.
        videoMarkers.offer(webView, press, script.markerHitId, link, geckoImage,
            requireCardProof = structuralLink && script.image.isEmpty())
    } else null
    when {
        link.isNotEmpty() -> showTrackedLinkLongPressSheet(webView, press, link, image, alt, markerAction)
        image.isNotEmpty() -> showImageLongPressFor(webView, press, image, alt, markerAction)
    }
}

private fun MainActivity.showImageLongPressFor(
    webView: ClintWebView, press: WebPress, imageUrl: String, knownAlt: String, markerAction: VideoMarkerMenuAction?
) {
    val currentPageUrl = webView.url ?: ""
    val isStandalone = isStandaloneImagePage(currentPageUrl)
    if (knownAlt.isNotEmpty() || imageUrl.startsWith("data:")) {
        if (webView.isWebPressCurrent(press)) showImageLongPressSheet(imageUrl, knownAlt, isStandalone, currentPageUrl, markerAction)
        return
    }
    val escapedUrl = imageUrl.replace("\\", "\\\\").replace("'", "\\'")
    val js = loadJsAsset("image_alt_text.js").replace("%URL%", escapedUrl)
    webView.evaluateJavascript(js) { raw ->
        val altText = raw?.removeSurrounding("\"")?.trim() ?: ""
        if (webView.isWebPressCurrent(press)) showImageLongPressSheet(imageUrl, altText, isStandalone, currentPageUrl, markerAction)
    }
}

private fun MainActivity.showTrackedLinkLongPressSheet(
    webView: ClintWebView, press: WebPress, linkUrl: String, imageUrl: String, imageAlt: String,
    markerAction: VideoMarkerMenuAction?
) {
    webView.queryLinkText { raw ->
        val result = raw?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
        val current = result?.optString("c").orEmpty()
        val original = result?.optString("h").orEmpty()
        val sameLink = current.isNotEmpty() && (current == linkUrl || original == linkUrl)
        val linkText = if (sameLink) result?.optString("t").orEmpty().trim().replace(Regex("\\s+"), " ") else ""
        val resolvedUrl = if (sameLink && original != linkUrl && (original.startsWith("https://") || original.startsWith("http://"))) original else linkUrl
        if (webView.isWebPressCurrent(press)) showLinkLongPressSheet(resolvedUrl, linkText, imageUrl, imageAlt.ifEmpty { linkText }, markerAction)
    }
}

private fun MainActivity.showLinkLongPressSheet(
    url: String, linkText: String, imageUrl: String, imageAlt: String, markerAction: VideoMarkerMenuAction?
) {
    if (uiState.linkLongPressRequest != null) return
    uiState.linkLongPressRequest = LinkLongPressRequest(url, linkText, imageUrl, imageAlt, markerAction)
}

internal fun MainActivity.handleLinkOpenInNewTab(url: String) {
    val sourceTab = tabManager.activeTab
    val request = markersSafely { markersTestLab.noteNewTabRequest("CONTEXT_MENU") }
    if (sourceTab?.isIncognito == true) {
        openNewTab(isIncognito = true, url = url, groupId = sourceTab.groupId, markerRequestObject = request)
        return
    }
    openNewTab(isIncognito = false, url = url, profileId = activeProfileId(), groupId = sourceTab?.groupId, markerRequestObject = request)
}

internal fun MainActivity.handleLinkOpenIncognito(url: String) {
    openNewTab(isIncognito = true, url = url, markerRequestObject = markersSafely { markersTestLab.noteNewTabRequest("CONTEXT_MENU_INCOGNITO") })
}

internal fun MainActivity.handleLinkOpenInNormalTab(url: String) {
    openNewTab(isIncognito = false, url = url, profileId = activeProfileId(), markerRequestObject = markersSafely { markersTestLab.noteNewTabRequest("CONTEXT_MENU_NORMAL") })
}

internal fun MainActivity.handleLinkOpenNewTabBackground(url: String) {
    openNewTabInBackground(url, markerRequestObject = markersSafely { markersTestLab.noteNewTabRequest("CONTEXT_MENU_BACKGROUND") })
}

internal fun MainActivity.handleLinkOpenInNewTabInGroup(url: String) {
    val sourceTab = tabManager.activeTab
    val tab = openNewTabInBackground(url, markerRequestObject = markersSafely { markersTestLab.noteNewTabRequest("CONTEXT_MENU_GROUP") })
    if (sourceTab != null && tab.groupId == null) {
        val members = if (sourceTab.isPinned) listOf(tab.id) else listOf(sourceTab.id, tab.id)
        tabManager.createGroup(
            com.jhaiian.clint.tabs.suggestGroupName(listOf(sourceTab.url, url)),
            com.jhaiian.clint.tabs.TabGroupColor.next(tabManager.groups.map { it.color }),
            members
        )
    }
    onTabGroupsChanged()
}

/** Otwiera adresy w tle i łączy je w jedną nową grupę kart (jeden adres otwiera zwykłą kartę). */
internal fun MainActivity.openUrlsInNewGroup(urls: List<String>) {
    val distinct = urls.distinct()
    if (distinct.size == 1) {
        openNewTab(isIncognito = false, url = distinct.first(), profileId = activeProfileId())
        return
    }
    val tabs = distinct.map { openNewTabInBackground(it) }
    tabManager.createGroup(
        getString(R.string.marked_videos_group_name),
        com.jhaiian.clint.tabs.TabGroupColor.next(tabManager.groups.map { it.color }),
        tabs.map { it.id }
    )
    onTabGroupsChanged()
}

internal fun MainActivity.handleLinkPreviewPage(url: String) {
    if (uiState.contentPreviewRequest != null) return
    uiState.contentPreviewRequest = ContentPreviewRequest.forPage(url, isDesktopMode)
}

internal fun MainActivity.handleLinkCopyAddress(url: String) {
    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.link_copy_address), url))
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(this, getString(R.string.link_address_copied), Toast.LENGTH_SHORT).show()
    }
}

internal fun MainActivity.copyCurrentPageLink(fallback: String) {
    val url = tabManager.activeTab?.webView?.url
        ?.takeUnless { it.isBlank() || com.jhaiian.clint.browser.home.isClintHomeUrl(it) }
        ?: fallback.takeIf { it.isNotBlank() }
        ?: return
    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.address_bar_copy_link), url))
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(this, getString(R.string.address_bar_link_copied), Toast.LENGTH_SHORT).show()
    }
}

internal fun MainActivity.handleLinkCopyText(text: String) {
    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.link_copy_text), text))
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(this, getString(R.string.link_text_copied), Toast.LENGTH_SHORT).show()
    }
}

internal fun MainActivity.handleLinkShare(url: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, url)
    }
    startActivity(Intent.createChooser(intent, getString(R.string.link_share)))
}
