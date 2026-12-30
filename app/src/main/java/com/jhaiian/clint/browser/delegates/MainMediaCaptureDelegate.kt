package com.jhaiian.clint.browser.delegates

import com.jhaiian.clint.browser.logs.BrowserLogs
import com.jhaiian.clint.browser.logs.LogPages
import com.jhaiian.clint.ui.ResourceText
import com.jhaiian.clint.browser.markers.markersSafely

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.dialogs.RefreshLinkDialogRequest
import com.jhaiian.clint.browser.video.PlayRoute
import com.jhaiian.clint.browser.video.PlayRouter
import com.jhaiian.clint.browser.webview.ClintGecko
import com.jhaiian.clint.browser.webview.ClintWebView
import com.jhaiian.clint.browser.webview.TabMediaControl
import com.jhaiian.clint.downloads.ClintDownloadManager
import com.jhaiian.clint.downloads.DownloadConflictDialogRequest
import com.jhaiian.clint.downloads.DownloadFileHelper
import com.jhaiian.clint.downloads.DownloadItem
import com.jhaiian.clint.downloads.DownloadRequestSubmission
import com.jhaiian.clint.downloads.DownloadStatus
import com.jhaiian.clint.downloads.DownloadsActivity
import com.jhaiian.clint.mediacapture.DetectedMedia
import com.jhaiian.clint.mediacapture.MEDIA_CAPTURE_CONVERT_TS_TO_MP4_DEFAULT
import com.jhaiian.clint.mediacapture.MEDIA_CAPTURE_CONVERT_TS_TO_MP4_PREF
import com.jhaiian.clint.mediacapture.MediaCaptureDialog
import com.jhaiian.clint.mediacapture.MediaCaptureEntry
import com.jhaiian.clint.mediacapture.MediaCaptureStore
import com.jhaiian.clint.mediacapture.MediaKind
import com.jhaiian.clint.mediacapture.download.HlsSubtitleResolver
import com.jhaiian.clint.mediacapture.download.StreamContainerFormat
import com.jhaiian.clint.mediacapture.download.StreamDownloadRequest
import com.jhaiian.clint.mediacapture.isMediaCaptureManifestBased
import com.jhaiian.clint.mediacapture.audioTrackName
import com.jhaiian.clint.mediacapture.compatibleAudioTracks
import com.jhaiian.clint.mediacapture.mediaCaptureEntryBytes
import com.jhaiian.clint.mediacapture.pickSoleSubtitle
import com.jhaiian.clint.mediacapture.suggestMediaCaptureFilename
import com.jhaiian.clint.settings.downloads.DownloadSettingsKeys
import com.jhaiian.clint.streambridge.BridgeHeaders
import com.jhaiian.clint.tabs.BrowserTab
import com.jhaiian.clint.ui.listscreen.ConfirmDialogConfig
import com.jhaiian.clint.ui.showClintSnackbar
import com.jhaiian.clint.ui.theme.ClintComposeTheme
import com.jhaiian.clint.util.formatUiFileSize
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun MainActivity.mountMediaCaptureDialog() {
    val tab = tabManager.activeTab ?: return
    val pageUrl = tab.webView.url.orEmpty()
    val isYouTube = isYouTubeUrl(pageUrl)
    if (isYouTube && openInYtdlnis(pageUrl)) return
    showMediaCaptureDialog(tab, pageUrl, isYouTube)
}

internal fun MainActivity.mountMediaCaptureDialogForTab(tabId: String) {
    val tab = tabManager.activeTab?.takeIf { it.id == tabId } ?: return
    val pageUrl = tab.webView.url.orEmpty()
    showMediaCaptureDialog(tab, pageUrl, isYouTubeUrl(pageUrl))
}

private fun MainActivity.showMediaCaptureDialog(tab: BrowserTab, pageUrl: String, isYouTube: Boolean) {
    val tabId = tab.id
    val pageTitle = tab.title.takeIf { it.isNotBlank() } ?: pageUrl
    val theme = prefs.getString("app_theme", "system") ?: "system"
    val hideStatusBar = prefs.getBoolean("hide_status_bar", false)
    val hideSystemNavigation = prefs.getBoolean("hide_system_navigation", false)
    tab.webView.rescanMedia()

    overlayContent = {
        ClintComposeTheme(theme = theme) {
            MediaCaptureDialog(
                tabId = tabId,
                hideStatusBar = hideStatusBar,
                hideSystemNavigation = hideSystemNavigation,
                onDismiss = { overlayContent = null },
                onCopyLink = { text -> copyMediaCaptureLink(text) },
                onPreviewMediaStarted = {
                    tabManager.activeTab?.webView?.evaluateJavascript(TabMediaControl.PAUSE_SCRIPT, null)
                },
                onPlayVideo = if (tab.isRefreshLinkTab) null else { media ->
                    if (playCapturedVideo(tabId, media)) overlayContent = null
                },
                onPlayThroughBrowser = if (tab.isRefreshLinkTab) null else { media ->
                    if (playCapturedVideo(tabId, media, throughBrowser = true)) overlayContent = null
                },
                onDownload = { media, audio, allItems, estimatedBytes, containerExtension ->
                    val proceed = { showMediaCaptureDownloadDialog(media, audio, pageUrl, pageTitle, allItems, estimatedBytes, containerExtension) }
                    if (!offerRefreshLinkUpdate(media, audio, pageUrl, proceed)) proceed()
                },
                onDownloadSelected = { entries, allItems ->
                    downloadMediaCaptureSelection(entries, allItems, pageUrl, pageTitle)
                },
                isYouTube = isYouTube,
                onGetYtdlnis = {
                    overlayContent = null
                    handleLinkOpenInNewTab(YTDLNIS_DOWNLOAD_URL)
                }
            )
        }
    }
}

internal fun DetectedMedia.isPlayableVideo(pageUrl: String?): Boolean =
    kind == MediaKind.VIDEO &&
        !pageUrl.isNullOrBlank() && this.pageUrl.substringBefore('#') == pageUrl.substringBefore('#') &&
        isPlayableMediaUrl(url)

internal fun MainActivity.playCapturedVideo(tabId: String, selected: DetectedMedia? = null, throughBrowser: Boolean = false): Boolean {
    val tab = tabManager.activeTab ?: return false
    if (tab.id != tabId || tab.isRefreshLinkTab || !uiState.isMediaCaptureEnabled) return false
    val bestBlocked = uiState.isHomePage || uiState.isFullscreen || uiState.searchOverlayOpen ||
        uiState.isShortcutFrameless || overlayContent != null
    if (selected == null && bestBlocked) {
        BrowserLogs.problem("Play", "zasłonięty innym oknem")
        return false
    }

    val generation = MediaCaptureStore.generation(tabId)
    val pageUrl = MediaCaptureStore.pageUrlFor(tabId) ?: tab.webView.url
    val items = MediaCaptureStore.observe(tabId).value
    val page = pagePlayback()
    val media = if (selected == null) {
        when (val route = PlayRouter.choose(items.filter { it.isPlayableVideo(pageUrl) }, page)) {
            is PlayRoute.Stream -> route.media
            PlayRoute.PagePlayer -> {
                LogPages.action(tab.webView, "Play: odtwarzacz BrowserG")
                enterVideoTakeover(pip = false)
                watchPagePlayer(tabId, generation)
                return true
            }
            PlayRoute.OnlyPreviews -> {
                BrowserLogs.problem("Play", "są tylko podglądy")
                Toast.makeText(this, R.string.play_route_only_previews, Toast.LENGTH_LONG).show()
                return false
            }
            PlayRoute.Protected -> {
                BrowserLogs.problem("Play", "film z DRM")
                Toast.makeText(this, R.string.play_route_protected, Toast.LENGTH_LONG).show()
                return false
            }
            null -> null
        }
    } else {
        items.firstOrNull { it.id == selected.id && it.url == selected.url && it.isPlayableVideo(pageUrl) }
    }
    if (media == null || generation != MediaCaptureStore.generation(tabId)) {
        BrowserLogs.problem("Play", if (media == null) "brak filmu do otwarcia" else "strona zmieniła się w trakcie")
        Toast.makeText(this, R.string.media_capture_play_unavailable, Toast.LENGTH_SHORT).show()
        return false
    }

    if (media.isProtected) {
        Toast.makeText(this, R.string.play_route_protected, Toast.LENGTH_LONG).show()
        return false
    }

    // The HLS parser sets groupUrl to the parsed master for child variants.
    val playbackUrl = if (media.format.equals("HLS", ignoreCase = true) && media.hasAudio == false) {
        media.groupUrl?.takeIf { it != media.url && isPlayableMediaUrl(it) }
            ?: media.url
    } else {
        media.url
    }
    val bridged = throughBrowser || media.refusedOutsidePage
    LogPages.action(tab.webView, "Play: ${media.format}" + if (bridged) " przez BrowserG" else "")
    return openMpvAlpha(media, playbackUrl, tab.webView, tab.title, tabId, PlayRouter.startPositionMs(media, page), bridged)
}

/** Strona może nie otworzyć filmu i nie dać o tym znać. Play nie może wtedy milczeć, więc pokazuje listę multimediów. */
private fun MainActivity.watchPagePlayer(tabId: String, generation: Int) {
    val video = uiState.video
    val asked = SystemClock.elapsedRealtime()
    video.playAskedAt = asked
    window.decorView.postDelayed({
        if (video.playAskedAt != asked || video.fullscreenShownAt >= asked || uiState.isFullscreen) return@postDelayed
        val tab = tabManager.activeTab?.takeIf { it.id == tabId } ?: return@postDelayed
        if (MediaCaptureStore.generation(tabId) != generation || overlayContent != null || !hasWindowFocus()) return@postDelayed
        BrowserLogs.problem("Play", "strona nie otworzyła filmu")
        refreshVideoCandidates(tab.webView)
        Toast.makeText(this, R.string.play_route_page_failed, Toast.LENGTH_LONG).show()
        mountMediaCaptureDialogForTab(tabId)
    }, PAGE_PLAYER_WAIT_MS)
}

private const val PAGE_PLAYER_WAIT_MS = 2000L

internal fun MainActivity.openMpvAlpha(media: DetectedMedia, originalUrl: String, source: ClintWebView, pageTitle: String?, tabId: String, positionMs: Int?, throughBrowser: Boolean): Boolean {
    // If the address redirected (e.g. a PHP script to a CDN link with a token), hand over the address the browser ended on.
    val finalUrl = MediaCaptureStore.resolveFinalUrl(tabId, originalUrl)
    val url = finalUrl.takeIf { isPlayableMediaUrl(it) } ?: originalUrl
    val streamInfo = buildStreamInfo(media, url, originalUrl, MediaCaptureStore.responseFor(tabId, url) ?: MediaCaptureStore.responseFor(tabId, originalUrl))
    val mime = when (media.format.uppercase(Locale.ROOT)) {
        "HLS" -> "application/vnd.apple.mpegurl"
        "DASH" -> "application/dash+xml"
        else -> media.mimeType?.takeIf { it.isSafePlaybackHeader() }?.substringBefore(';')?.trim()
            ?.takeIf { it.startsWith("video/", ignoreCase = true) }
            ?: "video/*"
    }
    val userAgent = sequenceOf(
        mediaCaptureRequestHeader(media, "User-Agent"), source.settings.userAgentString, ClintGecko.defaultUserAgent()
    ).filterNotNull().firstOrNull { it.isSafePlaybackHeader() }
    // Full page address as the browser sent it (many servers check the whole Referer, not only the host).
    // Fragment and credentials are dropped; the value goes only to the player the user chose.
    val referer = sequenceOf(mediaCaptureRequestHeader(media, "Referer"), media.pageUrl)
        .filterNotNull()
        .mapNotNull { playbackHttpUri(it) }
        .firstOrNull()
        ?.takeIf { it.encodedUserInfo == null }
        ?.buildUpon()?.fragment(null)?.build()?.toString()
        ?.takeIf { it.length <= MAX_PLAYBACK_HEADER_CHARS && it.isSafePlaybackHeader() }
    // The remaining headers are copied from the request the browser really sent for this stream.
    val extraHeaders = PLAYBACK_FORWARD_HEADERS.mapNotNull { name ->
        mediaCaptureRequestHeader(media, name)
            ?.takeIf { it.length <= MAX_PLAYBACK_HEADER_CHARS && it.isSafePlaybackHeader() }
            ?.let { name to it }
    }
    // Always send a title: without one the player falls back to a HEAD request that carries no cookies or Referer.
    val title = pageTitle?.trim()?.takeIf { it.isNotEmpty() && it.isSafePlaybackHeader() }?.take(200)
        ?: fallbackPlaybackTitle(url)
    if (throughBrowser) {
        openThroughBridge(source, tabId, url, media.format.equals("HLS", ignoreCase = true), BridgeHeaders(userAgent, referer, extraHeaders)) { bridgeUrl ->
            launchMpvAlpha(media, url, source, mime, null, null, "", emptyList(), title, bridgeStreamInfo(streamInfo), positionMs, bridgeUrl)
        }
        return true
    }
    if (!PreferenceManager.getDefaultSharedPreferences(this).getBoolean(PREF_PLAY_SEND_COOKIES, true)) {
        return launchMpvAlpha(media, url, source, mime, userAgent, referer, "", extraHeaders, title, streamInfo, positionMs)
    }
    // Cookies are read for the stream URL only (Gecko returns what applies to that origin), asynchronously
    // because the cookie store cannot be read on the main thread.
    ClintGecko.cookiesAsync(url, source.cookieStoreId) { cookie ->
        runOnUiThread { launchMpvAlpha(media, url, source, mime, userAgent, referer, cookie, extraHeaders, title, streamInfo, positionMs) }
    }
    return true
}

private fun MainActivity.launchMpvAlpha(
    media: DetectedMedia, url: String, source: ClintWebView, mime: String,
    userAgent: String?, referer: String?, cookie: String,
    extraHeaders: List<Pair<String, String>>, title: String?, streamInfo: String?,
    positionMs: Int?, playerUrl: String = url
): Boolean {
    val headers = buildList {
        if (cookie.isNotBlank() && cookie.isSafePlaybackHeader()) {
            add("Cookie")
            add(cookie)
        }
        if (userAgent != null) {
            add("User-Agent")
            add(userAgent)
        }
        if (referer != null) {
            add("Referer")
            add(referer)
        }
        extraHeaders.forEach { (name, value) ->
            add(name)
            add(value)
        }
    }.toTypedArray()
    fun viewIntent(component: ComponentName?) = Intent(Intent.ACTION_VIEW).apply {
        if (component != null) setComponent(component)
        setDataAndType(Uri.parse(playerUrl), mime)
        if (headers.isNotEmpty()) putExtra("headers", headers)
        if (title != null) putExtra("title", title)
        // Extra metadata for players that understand it (MpvG); other players ignore unknown extras.
        if (streamInfo != null) putExtra("browserg_stream_info", streamInfo)
        if (positionMs != null) putExtra("position", positionMs)
    }
    val chosen = readPlayPlayerComponent(this)
    try {
        // The chosen player, or the first installed default MPV (MpvG first); otherwise let the user pick any player.
        var started = false
        for (candidate in if (chosen != null) listOf(chosen) else MPV_CANDIDATES) {
            try {
                startActivity(viewIntent(candidate))
                started = true
                break
            } catch (_: ActivityNotFoundException) {
            }
        }
        if (!started) {
            if (chosen != null) throw ActivityNotFoundException()
            startActivity(Intent.createChooser(viewIntent(null), null))
        }
    } catch (e: ActivityNotFoundException) {
        BrowserLogs.error("otwarcie odtwarzacza", e)
        val missing = if (chosen != null) R.string.media_capture_player_missing else R.string.media_capture_mpv_missing
        Toast.makeText(this, missing, Toast.LENGTH_SHORT).show()
        return false
    } catch (e: SecurityException) {
        BrowserLogs.error("otwarcie odtwarzacza", e)
        val blocked = if (chosen != null) R.string.media_capture_player_blocked else R.string.media_capture_mpv_blocked
        Toast.makeText(this, blocked, Toast.LENGTH_SHORT).show()
        return false
    } catch (e: RuntimeException) {
        BrowserLogs.error("otwarcie odtwarzacza", e)
        Toast.makeText(this, R.string.media_capture_play_unavailable, Toast.LENGTH_SHORT).show()
        return false
    }
    LogPages.action(source, "film przekazany do odtwarzacza")
    markersSafely { markersTestLab.recordMpvHandoff(source, url, media) }
    markersSafely { markersTestLab.requestStop("MPV_HANDOFF") }
    source.evaluateJavascript(TabMediaControl.PAUSE_SCRIPT, null)
    return true
}

/** Host and last path segment, used when the tab has no usable title. */
private fun fallbackPlaybackTitle(url: String): String? {
    val uri = playbackHttpUri(url) ?: return null
    val last = uri.lastPathSegment?.takeIf { it.isNotBlank() }
    return listOfNotNull(uri.host, last).joinToString(" - ").take(200).takeIf { it.isSafePlaybackHeader() }
}

private fun isPlayableMediaUrl(url: String): Boolean =
    playbackHttpUri(url)?.let { it.encodedUserInfo == null } == true

// android.net.Uri is lenient about characters such as spaces, | { } [ ] and ^ that java.net.URI rejects.
private fun playbackHttpUri(value: String): Uri? {
    val uri = runCatching { Uri.parse(value) }.getOrNull() ?: return null
    return uri.takeIf {
        (it.scheme.equals("http", true) || it.scheme.equals("https", true)) && !it.host.isNullOrBlank() &&
            it.port in -1..65535
    }
}

private const val MAX_PLAYBACK_HEADER_CHARS = 2048

/** JSON with what the browser knows about the stream. No cookies and no headers are included. */
private fun buildStreamInfo(media: DetectedMedia, url: String, originalUrl: String, response: MediaCaptureStore.StreamResponseInfo?): String? =
    runCatching {
        JSONObject().apply {
            put("type", media.format.lowercase(Locale.ROOT))
            if (originalUrl != url) put("originalUrl", originalUrl)
            media.durationSeconds?.let { put("durationSeconds", it) }
            if (media.isLive) put("isLive", true)
            if (media.width != null && media.height != null) put("resolution", "${media.width}x${media.height}")
            // Quality the user picked. When the master playlist / MPD is sent (isMaster), the player selects this variant itself.
            media.bandwidthBitsPerSec?.let { put("bandwidth", it) }
            media.representationId?.let { put("representationId", it) }
            media.hasAudio?.let { put("hasAudio", it) }
            if (media.groupUrl != null && originalUrl == media.groupUrl) put("isMaster", true)
            (response?.contentLength ?: response?.contentRangeTotal ?: media.sizeBytes)?.let { put("contentLength", it) }
            response?.status?.takeIf { it > 0 }?.let { put("status", it) }
            response?.acceptRanges?.let { put("acceptRanges", it) }
            response?.contentType?.let { put("contentType", it) }
            val (expiresAt, ipBound) = tokenHints(url)
            expiresAt?.let { put("expiresAtMillis", it) }
            if (ipBound) put("ipBoundHint", true)
        }.takeIf { it.length() > 1 }?.toString()
    }.getOrNull()

private val EXPIRY_PARAMS = listOf("expires", "expire", "exp", "e", "validuntil", "valid_until", "expiry", "ttl_end")
private val IP_PARAMS = listOf("ip", "clientip", "client_ip", "ipbits", "ipaddr")

/** Guesses (it is only a hint) when a tokenized link stops working and whether it looks tied to an IP address. */
private fun tokenHints(url: String): Pair<Long?, Boolean> {
    val uri = playbackHttpUri(url) ?: return null to false
    val names = runCatching { uri.queryParameterNames }.getOrNull() ?: return null to false
    val byLower = names.associateBy { it.lowercase(Locale.ROOT) }
    fun param(name: String) = byLower[name]?.let { runCatching { uri.getQueryParameter(it) }.getOrNull() }
    var expiresAt: Long? = EXPIRY_PARAMS.firstNotNullOfOrNull { param(it)?.toLongOrNull() }?.let { v ->
        when {
            v in 1_000_000_000L..99_999_999_999L -> v * 1000          // epoch seconds
            v in 100_000_000_000L..99_999_999_999_999L -> v           // epoch millis
            else -> null
        }
    }
    if (expiresAt == null) {
        // AWS style: X-Amz-Date=20260101T000000Z plus X-Amz-Expires=<seconds>
        val date = param("x-amz-date")
        val ttl = param("x-amz-expires")?.toLongOrNull()
        if (date != null && ttl != null) {
            val start = runCatching {
                SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(date)?.time
            }.getOrNull()
            if (start != null) expiresAt = start + ttl * 1000
        }
    }
    return expiresAt to IP_PARAMS.any { byLower.containsKey(it) }
}

// Never forwarded: Cookie (read from the cookie store), Range and Host (set by the player itself).
private val PLAYBACK_FORWARD_HEADERS = listOf(
    "Accept", "Accept-Language", "Origin", "Sec-Fetch-Dest", "Sec-Fetch-Mode", "Sec-Fetch-Site"
)

private fun String.isSafePlaybackHeader(): Boolean =
    isNotBlank() && none { it.isISOControl() }

private const val YTDLNIS_PACKAGE = "com.deniscerri.ytdl"

private const val YTDLNIS_DOWNLOAD_URL = "https://github.com/deniscerri/ytdlnis/releases/latest"

private val YOUTUBE_DOMAINS = listOf("youtube.com", "youtu.be", "youtube-nocookie.com")

private fun isYouTubeUrl(url: String): Boolean {
    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
    if (uri.scheme?.lowercase() !in setOf("http", "https")) return false
    val host = uri.host?.lowercase() ?: return false
    return YOUTUBE_DOMAINS.any { host == it || host.endsWith(".$it") }
}

private fun MainActivity.openInYtdlnis(url: String): Boolean {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, url)
        setPackage(YTDLNIS_PACKAGE)
    }
    return try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}

private fun MainActivity.offerRefreshLinkUpdate(
    media: DetectedMedia,
    audio: DetectedMedia?,
    pageUrl: String,
    onAddNew: () -> Unit
): Boolean {
    val session = refreshLinkSession ?: return false
    if (tabManager.activeTab?.isRefreshLinkTab != true) return false
    val existing = ClintDownloadManager.downloadsFlow.value.firstOrNull { it.id == session.downloadId } ?: return false
    if (existing.isStream != isMediaCaptureManifestBased(media)) return false
    if (!isRelatedToSession(media.url, pageUrl, session)) return false
    uiState.refreshLinkDialogRequest = RefreshLinkDialogRequest(
        existingFilename = session.filename,
        onUpdateExisting = {
            if (existing.isStream) {
                ClintDownloadManager.updateStreamUrls(existing.id, media.url, audio?.takeIf { media.kind != MediaKind.AUDIO }?.url)
            } else {
                ClintDownloadManager.updateDownloadUrl(
                    existing.id,
                    media.url,
                    mediaCaptureRequestHeader(media, "Referer"),
                    mediaCaptureCookies(media),
                    pageUrl
                )
            }
            overlayContent = null
            Toast.makeText(this, getString(R.string.refresh_link_updated_toast, session.filename), Toast.LENGTH_SHORT).show()
            refreshLinkSession = null
        },
        onAddNew = onAddNew
    )
    return true
}

private fun MainActivity.copyMediaCaptureLink(text: String) {
    val clipboard = getSystemService(ClipboardManager::class.java)
    clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.media_capture_link_clip_label), text))
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(this, getString(R.string.media_capture_link_copied), Toast.LENGTH_SHORT).show()
    }
}

private fun MainActivity.downloadMediaCaptureSelection(
    entries: List<MediaCaptureEntry>,
    allItems: List<DetectedMedia>,
    pageUrl: String,
    pageTitle: String
) {
    val single = entries.singleOrNull()
    if (single != null) {
        showMediaCaptureDownloadDialog(single.media, single.audio, pageUrl, pageTitle, allItems, single.estimatedBytes, single.containerExtension)
        return
    }
    if (entries.isEmpty()) return
    showMediaCaptureBatchDialog(entries, allItems, pageUrl, pageTitle)
}

private data class MediaCaptureBatch(
    val entries: List<MediaCaptureEntry>,
    val allItems: List<DetectedMedia>,
    val pageUrl: String,
    val pageTitle: String,
    val userAgent: String,
    val convertTsToMp4: Boolean,
    val submission: DownloadRequestSubmission,
    val skipMeteredPrompt: Boolean = false,
    val usedNames: MutableSet<String> = HashSet()
)

private fun MainActivity.showMediaCaptureBatchDialog(
    entries: List<MediaCaptureEntry>,
    allItems: List<DetectedMedia>,
    pageUrl: String,
    pageTitle: String
) {
    val prefs = PreferenceManager.getDefaultSharedPreferences(this)
    val userAgent = com.jhaiian.clint.browser.webview.ClintGecko.defaultUserAgent()
    val convertTsToMp4 = prefs.getBoolean(MEDIA_CAPTURE_CONVERT_TS_TO_MP4_PREF, MEDIA_CAPTURE_CONVERT_TS_TO_MP4_DEFAULT)
    val sizes = entries.map { mediaCaptureEntryBytes(it) ?: 0L }
    val totalBytes = sizes.sum()
    val hasManifestJobs = entries.any { isMediaCaptureManifestBased(it.media) }
    val hasFileJobs = entries.any { !isMediaCaptureManifestBased(it.media) }

    mountDownloadRequestDialog(
        url = entries.first().media.url,
        onCopyLink = {},
        initialFilename = "",
        contentLengthBytes = totalBytes.takeIf { it > 0L } ?: -1L,
        fileSizeDisplayOverride = totalBytes.takeIf { it > 0L }
            ?.let { getString(R.string.download_dialog_file_size_estimated, formatUiFileSize(this, it)) },
        fetchUrl = null,
        fetchUserAgent = userAgent,
        checkStorage = true,
        showOptions = true,
        showStorageInfo = true,
        showSplitAndMultithreading = hasFileJobs,
        showConcurrentSegments = hasManifestJobs,
        initialConcurrentSegments = prefs.getInt(DownloadSettingsKeys.PREF_STREAM_CONCURRENT_SEGMENTS, DownloadSettingsKeys.DEFAULT_STREAM_CONCURRENT_SEGMENTS),
        initialLocationMode = prefs.getString(DownloadSettingsKeys.PREF_DOWNLOAD_LOCATION_MODE, DownloadSettingsKeys.MODE_DEFAULT) ?: DownloadSettingsKeys.MODE_DEFAULT,
        initialCustomUri = prefs.getString(DownloadSettingsKeys.PREF_DOWNLOAD_CUSTOM_URI, null)?.let { Uri.parse(it) },
        initialRetryEnabled = prefs.getBoolean(DownloadSettingsKeys.PREF_RETRY_ENABLED, DownloadSettingsKeys.DEFAULT_RETRY_ENABLED),
        initialUnmeteredOnly = prefs.getBoolean(DownloadSettingsKeys.PREF_UNMETERED_ONLY, DownloadSettingsKeys.DEFAULT_UNMETERED_ONLY),
        initialSplitParts = prefs.getInt(DownloadSettingsKeys.PREF_SPLIT_PARTS, DownloadSettingsKeys.DEFAULT_SPLIT_PARTS),
        initialMultithreadingParts = prefs.getInt(DownloadSettingsKeys.PREF_MULTITHREADING_PARTS, DownloadSettingsKeys.DEFAULT_MULTITHREADING_PARTS),
        initialSpeedLimitAmount = prefs.getInt(DownloadSettingsKeys.PREF_SPEED_LIMIT_AMOUNT, DownloadSettingsKeys.DEFAULT_SPEED_LIMIT_AMOUNT),
        initialSpeedLimitUnit = prefs.getString(DownloadSettingsKeys.PREF_SPEED_LIMIT_UNIT, com.jhaiian.clint.downloads.DEFAULT_SPEED_LIMIT_UNIT) ?: com.jhaiian.clint.downloads.DEFAULT_SPEED_LIMIT_UNIT,
        batchCount = entries.size,
        largestFileBytes = sizes.max(),
        onSubmit = { submission, dismissDialog, _ ->
            dismissDialog()
            startMediaCaptureBatch(
                MediaCaptureBatch(
                    entries = entries,
                    allItems = allItems,
                    pageUrl = pageUrl,
                    pageTitle = pageTitle,
                    userAgent = userAgent,
                    convertTsToMp4 = convertTsToMp4,
                    submission = submission
                )
            )
        }
    )
}

private fun MainActivity.startMediaCaptureBatch(batch: MediaCaptureBatch) {
    val hasFileJobs = batch.entries.any { !isMediaCaptureManifestBased(it.media) }
    if (hasFileJobs && Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
        ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
    ) {
        uiState.confirmDialogConfig = ConfirmDialogConfig(
            title = ResourceText.StringText(R.string.download_storage_permission_title),
            message = ResourceText.StringText(R.string.download_storage_permission_message),
            positiveLabel = ResourceText.StringText(R.string.action_allow),
            onPositive = {
                pendingStoragePermissionAction = { resolveMediaCaptureBatchNetwork(batch, hasFileJobs) }
                storagePermissionActionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            },
            negativeLabel = ResourceText.StringText(R.string.action_cancel)
        )
        return
    }
    resolveMediaCaptureBatchNetwork(batch, hasFileJobs)
}

private fun MainActivity.resolveMediaCaptureBatchNetwork(batch: MediaCaptureBatch, hasFileJobs: Boolean) {
    val submission = batch.submission
    if (!submission.startPaused && submission.unmeteredOnly && hasFileJobs && isNetworkMetered()) {
        uiState.confirmDialogConfig = ConfirmDialogConfig(
            title = ResourceText.StringText(R.string.download_metered_warning_title),
            message = ResourceText.StringText(R.string.download_metered_warning_message),
            positiveLabel = ResourceText.StringText(R.string.action_yes),
            onPositive = {
                runMediaCaptureBatch(batch.copy(submission = submission.copy(unmeteredOnly = false), skipMeteredPrompt = true), 0)
            },
            negativeLabel = ResourceText.StringText(R.string.action_no),
            onNegative = { runMediaCaptureBatch(batch.copy(skipMeteredPrompt = true), 0) },
            neutralLabel = ResourceText.StringText(R.string.action_cancel)
        )
        return
    }
    runMediaCaptureBatch(batch, 0)
}

private fun MainActivity.runMediaCaptureBatch(batch: MediaCaptureBatch, index: Int) {
    val entry = batch.entries.getOrNull(index)
    if (entry == null) {
        announceMediaCaptureBatch(batch)
        return
    }
    var advanced = false
    val next = {
        if (!advanced) {
            advanced = true
            window.decorView.post { runMediaCaptureBatch(batch, index + 1) }
        }
    }
    resolveMediaCaptureSubtitle(entry.media, batch.pageUrl) { media ->
        val isAudioPrimary = media.kind == MediaKind.AUDIO
        val pairedAudio = if (isMediaCaptureManifestBased(media) && !isAudioPrimary) entry.audio else null
        val filename = batch.uniqueFilename(
            mediaCaptureTargetFilename(media, pairedAudio, batch.allItems, batch.pageTitle, entry.containerExtension, batch.convertTsToMp4),
            media
        )
        submitMediaCaptureDownload(
            media = media,
            pairedAudio = pairedAudio,
            allItems = batch.allItems,
            pageUrl = batch.pageUrl,
            userAgent = batch.userAgent,
            submission = batch.submission.copy(filename = filename),
            knownLengthBytes = media.sizeBytes?.takeIf { it > 0L },
            estimatedBytes = entry.estimatedBytes,
            convertTsToMp4 = batch.convertTsToMp4,
            silent = true,
            skipMeteredPrompt = batch.skipMeteredPrompt,
            dismiss = next,
            onRename = {
                showMediaCaptureDownloadDialog(
                    media, entry.audio, batch.pageUrl, batch.pageTitle, batch.allItems,
                    entry.estimatedBytes, entry.containerExtension, allowQuick = false, onDone = next
                )
            }
        )
    }
}

private fun MainActivity.announceMediaCaptureBatch(batch: MediaCaptureBatch) {
    val submission = batch.submission
    if (!DownloadFileHelper.isCustomLocationAccessible(this, submission.locationMode, submission.customLocationUri)) return
    val count = batch.entries.size
    if (submission.startPaused) {
        showClintSnackbar(
            message = ResourceText.StringText(R.string.media_capture_batch_added, count),
            actionLabel = ResourceText.StringText(R.string.download_started_view_action),
            onAction = { DownloadsActivity.open(this) }
        )
    } else {
        showClintSnackbar(
            message = ResourceText.StringText(R.string.media_capture_batch_started, count),
            actionLabel = ResourceText.StringText(R.string.download_started_view_action),
            onAction = { DownloadsActivity.open(this) }
        )
    }
}

private fun MediaCaptureBatch.uniqueFilename(filename: String, media: DetectedMedia): String {
    if (usedNames.add(filename.lowercase(Locale.ROOT))) return filename
    val base = media.height?.takeIf { it > 0 }?.let { withFilenameSuffix(filename, "${it}p") } ?: filename
    if (usedNames.add(base.lowercase(Locale.ROOT))) return base
    var counter = 2
    while (true) {
        val candidate = withFilenameSuffix(base, counter.toString())
        if (usedNames.add(candidate.lowercase(Locale.ROOT))) return candidate
        counter++
    }
}

private fun withFilenameSuffix(filename: String, suffix: String): String {
    val dot = filename.lastIndexOf('.')
    return if (dot > 0) "${filename.substring(0, dot)} ($suffix)${filename.substring(dot)}" else "$filename ($suffix)"
}

private fun MainActivity.resolveMediaCaptureSubtitle(
    media: DetectedMedia,
    pageUrl: String,
    onResolved: (DetectedMedia) -> Unit
) {
    if (media.kind == MediaKind.SUBTITLE && !media.isHlsPlaylist && media.cueCount == null) {
        val userAgent = com.jhaiian.clint.browser.webview.ClintGecko.defaultUserAgent()
        lifecycleScope.launch {
            val isPlaylist = withContext(Dispatchers.IO) {
                HlsSubtitleResolver.sniffPlaylist(media.url, pageUrl, userAgent, media.requestHeaders)
            }
            onResolved(media.copy(isHlsPlaylist = isPlaylist))
        }
        return
    }
    onResolved(media)
}

private fun MainActivity.showMediaCaptureDownloadDialog(
    media: DetectedMedia,
    audio: DetectedMedia?,
    pageUrl: String,
    pageTitle: String,
    allItems: List<DetectedMedia>,
    estimatedBytes: Long?,
    containerExtension: String?,
    allowQuick: Boolean = true,
    onDone: () -> Unit = {}
) {
    resolveMediaCaptureSubtitle(media, pageUrl) { resolved ->
        showMediaCaptureDownloadDialogReady(resolved, audio, pageUrl, pageTitle, allItems, estimatedBytes, containerExtension, allowQuick, onDone)
    }
}

private fun mediaCaptureTargetFilename(
    media: DetectedMedia,
    pairedAudio: DetectedMedia?,
    allItems: List<DetectedMedia>,
    pageTitle: String,
    containerExtension: String?,
    convertTsToMp4: Boolean
): String {
    val isManifestBased = isMediaCaptureManifestBased(media)
    val isAudioPrimary = media.kind == MediaKind.AUDIO
    val realExtension = if (isManifestBased) {
        when {
            pairedAudio != null -> "mp4"
            isAudioPrimary -> when (containerExtension) {
                "mp4" -> "m4a"
                "ts", null -> if (convertTsToMp4) "aac" else "ts"
                else -> containerExtension
            }
            containerExtension == null || containerExtension == "mp4" || convertTsToMp4 -> "mp4"
            else -> containerExtension
        }
    } else null
    val baseFilename = suggestMediaCaptureFilename(media, pageTitle, realExtension)
    return if (pairedAudio != null && compatibleAudioTracks(media, allItems).size > 1) {
        val audioSuffix = audioTrackName(pairedAudio)?.replace(Regex("[/\\\\:*?\"<>|]"), "_")?.trim()
        if (audioSuffix.isNullOrBlank()) baseFilename else withFilenameSuffix(baseFilename, audioSuffix)
    } else baseFilename
}

private fun MainActivity.showMediaCaptureDownloadDialogReady(
    media: DetectedMedia,
    audio: DetectedMedia?,
    pageUrl: String,
    pageTitle: String,
    allItems: List<DetectedMedia>,
    estimatedBytes: Long?,
    containerExtension: String?,
    allowQuick: Boolean,
    onDone: () -> Unit
) {
    val prefs = PreferenceManager.getDefaultSharedPreferences(this)
    val userAgent = com.jhaiian.clint.browser.webview.ClintGecko.defaultUserAgent()
    val isManifestBased = isMediaCaptureManifestBased(media)
    val isHlsSubtitle = media.kind == MediaKind.SUBTITLE && media.isHlsPlaylist
    val isStreamJob = isManifestBased || isHlsSubtitle
    val isAudioPrimary = media.kind == MediaKind.AUDIO
    val convertTsToMp4 = prefs.getBoolean(MEDIA_CAPTURE_CONVERT_TS_TO_MP4_PREF, MEDIA_CAPTURE_CONVERT_TS_TO_MP4_DEFAULT)
    val pairedAudio = if (isManifestBased && !isAudioPrimary) audio else null
    val filename = mediaCaptureTargetFilename(media, pairedAudio, allItems, pageTitle, containerExtension, convertTsToMp4)
    val knownLengthBytes = media.sizeBytes?.takeIf { it > 0L }
    val fileSizeDisplayOverride = if (isManifestBased && knownLengthBytes == null) {
        estimatedBytes?.takeIf { it > 0L }?.let { getString(R.string.download_dialog_file_size_estimated, formatUiFileSize(this, it)) }
    } else null

    mountDownloadRequestDialog(
        allowQuick = allowQuick,
        url = media.url,
        onCopyLink = { copyMediaCaptureLink(media.url) },
        initialFilename = filename,
        contentLengthBytes = knownLengthBytes ?: estimatedBytes ?: -1L,
        fileSizeDisplayOverride = fileSizeDisplayOverride,
        fetchUrl = if (!isStreamJob && knownLengthBytes == null) media.url else null,
        fetchUserAgent = userAgent,
        checkStorage = true,
        showOptions = true,
        showStorageInfo = true,
        showSplitAndMultithreading = !isStreamJob,
        showConcurrentSegments = isManifestBased,
        initialConcurrentSegments = prefs.getInt(DownloadSettingsKeys.PREF_STREAM_CONCURRENT_SEGMENTS, DownloadSettingsKeys.DEFAULT_STREAM_CONCURRENT_SEGMENTS),
        initialLocationMode = prefs.getString(DownloadSettingsKeys.PREF_DOWNLOAD_LOCATION_MODE, DownloadSettingsKeys.MODE_DEFAULT) ?: DownloadSettingsKeys.MODE_DEFAULT,
        initialCustomUri = prefs.getString(DownloadSettingsKeys.PREF_DOWNLOAD_CUSTOM_URI, null)?.let { Uri.parse(it) },
        initialRetryEnabled = prefs.getBoolean(DownloadSettingsKeys.PREF_RETRY_ENABLED, DownloadSettingsKeys.DEFAULT_RETRY_ENABLED),
        initialUnmeteredOnly = prefs.getBoolean(DownloadSettingsKeys.PREF_UNMETERED_ONLY, DownloadSettingsKeys.DEFAULT_UNMETERED_ONLY),
        initialSplitParts = prefs.getInt(DownloadSettingsKeys.PREF_SPLIT_PARTS, DownloadSettingsKeys.DEFAULT_SPLIT_PARTS),
        initialMultithreadingParts = prefs.getInt(DownloadSettingsKeys.PREF_MULTITHREADING_PARTS, DownloadSettingsKeys.DEFAULT_MULTITHREADING_PARTS),
        initialSpeedLimitAmount = prefs.getInt(DownloadSettingsKeys.PREF_SPEED_LIMIT_AMOUNT, DownloadSettingsKeys.DEFAULT_SPEED_LIMIT_AMOUNT),
        initialSpeedLimitUnit = prefs.getString(DownloadSettingsKeys.PREF_SPEED_LIMIT_UNIT, com.jhaiian.clint.downloads.DEFAULT_SPEED_LIMIT_UNIT) ?: com.jhaiian.clint.downloads.DEFAULT_SPEED_LIMIT_UNIT,
        onSubmit = { submission, dismissDialog, onRename ->
            var finished = false
            val dismiss = {
                dismissDialog()
                if (!finished) {
                    finished = true
                    onDone()
                }
            }
            submitMediaCaptureDownload(
                media = media,
                pairedAudio = pairedAudio,
                allItems = allItems,
                pageUrl = pageUrl,
                userAgent = userAgent,
                submission = submission,
                knownLengthBytes = knownLengthBytes,
                estimatedBytes = estimatedBytes,
                convertTsToMp4 = convertTsToMp4,
                silent = false,
                skipMeteredPrompt = false,
                dismiss = dismiss,
                onRename = onRename
            )
        }
    )
}

private fun MainActivity.submitMediaCaptureDownload(
    media: DetectedMedia,
    pairedAudio: DetectedMedia?,
    allItems: List<DetectedMedia>,
    pageUrl: String,
    userAgent: String,
    submission: DownloadRequestSubmission,
    knownLengthBytes: Long?,
    estimatedBytes: Long?,
    convertTsToMp4: Boolean,
    silent: Boolean,
    skipMeteredPrompt: Boolean,
    dismiss: () -> Unit,
    onRename: () -> Unit
) {
    val isHlsSubtitle = media.kind == MediaKind.SUBTITLE && media.isHlsPlaylist
    val isStreamJob = isMediaCaptureManifestBased(media) || isHlsSubtitle

    fun proceed() {
        if (isStreamJob) {
            if (!silent && DownloadFileHelper.isCustomLocationAccessible(this, submission.locationMode, submission.customLocationUri)) {
                if (submission.startPaused) {
                    showDownloadAddedSnackbar(submission.filename)
                } else {
                    showClintSnackbar(
                        message = ResourceText.StringText(R.string.toast_downloading, submission.filename),
                        actionLabel = ResourceText.StringText(R.string.download_started_view_action),
                        onAction = { DownloadsActivity.open(this) }
                    )
                }
            }
            dismiss()
            if (isHlsSubtitle) {
                enqueueMediaCaptureHlsSubtitle(media, pageUrl, userAgent, submission)
            } else {
                enqueueMediaCaptureStream(media, pairedAudio, allItems, pageUrl, userAgent, submission, knownLengthBytes ?: estimatedBytes ?: 0L, convertTsToMp4)
            }
        } else {
            initiateDownload(
                media.url, submission.filename,
                mediaCaptureRequestHeader(media, "User-Agent") ?: userAgent,
                mediaCaptureRequestHeader(media, "Referer") ?: pageUrl,
                mediaCaptureCookies(media),
                submission.retryEnabled, submission.unmeteredOnly, submission.splitParts, submission.multithreadingParts, submission.speedLimitBytesPerSec,
                submission.locationMode, submission.customLocationUri, submission.categorizeEnabled, submission.scheduledStartAtMillis,
                onDismiss = dismiss,
                onRename = onRename,
                onStarted = {
                    if (!silent) {
                        if (submission.startPaused) showDownloadAddedSnackbar(submission.filename)
                        else showDownloadStartedSnackbar(submission.filename, submission.locationMode, submission.customLocationUri)
                    }
                },
                pageUrl = pageUrl,
                startPaused = submission.startPaused,
                skipMeteredPrompt = skipMeteredPrompt
            )
        }
    }

    val existing = findExistingMediaCaptureDownload(media, pairedAudio)
    if (existing != null) {
        val isPending = existing.status in DownloadStatus.NOT_FINISHED
        uiState.conflictDialogRequest = com.jhaiian.clint.downloads.resolveDownloadConflict(this, !isPending, DownloadConflictDialogRequest(
            onAddDuplicate = { proceed() },
            onOverride = {
                ClintDownloadManager.remove(this, existing.id, deleteFile = true)
                proceed()
            },
            onRename = onRename,
            onUpdateLink = if (isPending) {
                {
                    if (existing.isStream) ClintDownloadManager.updateStreamUrls(existing.id, media.url, pairedAudio?.url)
                    else ClintDownloadManager.updateDownloadUrl(existing.id, media.url, pageUrl = pageUrl)
                    dismiss()
                    showClintSnackbar(message = ResourceText.StringText(R.string.media_capture_duplicate_link_updated))
                }
            } else null
        ))
    } else {
        proceed()
    }
}

private fun MainActivity.findExistingMediaCaptureDownload(media: DetectedMedia, audio: DetectedMedia?): DownloadItem? =
    ClintDownloadManager.downloadsFlow.value.firstOrNull { item ->
        if (item.status == DownloadStatus.FAILED) return@firstOrNull false
        if (!item.isStream) return@firstOrNull item.url == media.url
        val primaryRepresentation = if (media.kind == MediaKind.AUDIO) item.streamVideoRepresentationId ?: item.streamAudioRepresentationId else item.streamVideoRepresentationId
        item.streamVideoUrl == media.url &&
            primaryRepresentation == media.representationId &&
            item.streamAudioUrl == audio?.url &&
            (audio == null || item.streamAudioRepresentationId == audio.representationId)
    }

private fun MainActivity.enqueueMediaCaptureStream(
    media: DetectedMedia,
    pairedAudio: DetectedMedia?,
    allItems: List<DetectedMedia>,
    pageUrl: String,
    userAgent: String,
    submission: DownloadRequestSubmission,
    estimatedTotalBytes: Long,
    convertTsToMp4: Boolean
) {
    val isDash = media.format.equals("DASH", true)
    val isAudioPrimary = media.kind == MediaKind.AUDIO
    val audio = if (!isAudioPrimary) pairedAudio else null
    val subtitle = pickSoleSubtitle(media, allItems)
    val headers = media.requestHeaders.ifEmpty { audio?.requestHeaders ?: emptyMap() }

    val request = StreamDownloadRequest(
        format = if (isDash) StreamContainerFormat.DASH else StreamContainerFormat.HLS,
        videoUrl = if (!isAudioPrimary) media.url else null,
        audioUrl = audio?.url ?: (if (isAudioPrimary) media.url else null),
        subtitleUrl = subtitle?.url,
        pageUrl = pageUrl,
        referer = pageUrl,
        cookies = "",
        userAgent = userAgent,
        filename = submission.filename,
        headers = headers,
        estimatedTotalBytes = estimatedTotalBytes,
        speedLimitBytesPerSec = submission.speedLimitBytesPerSec,
        concurrentSegments = submission.concurrentSegments,
        noAudio = !isAudioPrimary && media.hasAudio == false && audio == null,
        isLive = media.isLive,
        convertTsToMp4 = convertTsToMp4
    )
    ClintDownloadManager.enqueueStream(
        context = this,
        request = request,
        videoWidth = if (!isAudioPrimary) media.width else null,
        videoHeight = if (!isAudioPrimary) media.height else null,
        videoBandwidth = media.bandwidthBitsPerSec,
        audioBandwidth = audio?.bandwidthBitsPerSec ?: (if (isAudioPrimary) media.bandwidthBitsPerSec else null),
        primaryIsAudio = isAudioPrimary,
        locationMode = submission.locationMode,
        customLocationUri = submission.customLocationUri,
        categorizeEnabled = submission.categorizeEnabled,
        videoRepresentationId = media.representationId,
        audioRepresentationId = audio?.representationId ?: (if (isAudioPrimary) media.representationId else null),
        audioLanguage = (audio ?: media.takeIf { isAudioPrimary })?.language,
        audioLabel = audio?.let { audioTrackName(it) },
        startPaused = submission.startPaused
    )
}

private fun MainActivity.enqueueMediaCaptureHlsSubtitle(
    media: DetectedMedia,
    pageUrl: String,
    userAgent: String,
    submission: DownloadRequestSubmission
) {
    val request = StreamDownloadRequest(
        format = StreamContainerFormat.HLS,
        videoUrl = media.url,
        audioUrl = null,
        subtitleUrl = null,
        pageUrl = pageUrl,
        referer = pageUrl,
        cookies = "",
        userAgent = userAgent,
        filename = submission.filename,
        headers = media.requestHeaders,
        speedLimitBytesPerSec = submission.speedLimitBytesPerSec,
        concurrentSegments = submission.concurrentSegments,
        subtitleOnly = true
    )
    ClintDownloadManager.enqueueStream(
        context = this,
        request = request,
        videoWidth = null,
        videoHeight = null,
        videoBandwidth = null,
        audioBandwidth = null,
        locationMode = submission.locationMode,
        customLocationUri = submission.customLocationUri,
        categorizeEnabled = submission.categorizeEnabled,
        startPaused = submission.startPaused
    )
}

private fun mediaCaptureRequestHeader(media: DetectedMedia, name: String): String? =
    media.requestHeaders.entries
        .firstOrNull { it.key.equals(name, ignoreCase = true) }
        ?.value
        ?.takeIf { it.isNotBlank() }

private fun mediaCaptureCookies(media: DetectedMedia): String =
    com.jhaiian.clint.profiles.WebProfiles.cookieForHeaders(media.requestHeaders, media.url)
