package com.jhaiian.clint.mediacapture

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object MediaCaptureStore {

    private const val SEGMENT_SPAM_WINDOW_MILLIS = 15_000L
    private const val SEGMENT_SPAM_THRESHOLD = 5
    private const val MAX_SEEN_URLS = 2048
    private const val MAX_REDIRECTS = 256
    private const val MAX_REDIRECT_HOPS = 8
    private const val MAX_TEMPLATES = 512
    private const val MAX_MANIFESTS = 24
    private const val MAX_ITEMS = 256

    private data class TemplateWindow(val windowStartMillis: Long, val count: Int)

    private class TabState {
        val items = MutableStateFlow<List<DetectedMedia>>(emptyList())
        val seenUrls = LinkedHashSet<String>()
        val templateCounts = ConcurrentHashMap<String, TemplateWindow>()
        val generation = AtomicInteger(0)
        @Volatile var pageUrl: String? = null
        val redirects = LinkedHashMap<String, String>()
        val responses = LinkedHashMap<String, StreamResponseInfo>()
        val manifests = LinkedHashMap<String, String>()
        val segmentQueries = LinkedHashMap<String, String>()
    }

    /** Facts from the server response for one media request. Cookies are never part of it. */
    data class StreamResponseInfo(
        val status: Int,
        val contentLength: Long?,
        val acceptRanges: String?,
        val contentType: String?,
        val contentRangeTotal: Long?
    )

    private val tabs = ConcurrentHashMap<String, TabState>()

    private fun stateFor(tabId: String): TabState = tabs.getOrPut(tabId) { TabState() }

    fun observe(tabId: String): StateFlow<List<DetectedMedia>> = stateFor(tabId).items.asStateFlow()

    fun countForTab(tabId: String?): Int = if (tabId == null) 0 else tabs[tabId]?.items?.value?.size ?: 0

    fun markSeen(tabId: String, url: String): Boolean {
        val seen = stateFor(tabId).seenUrls
        return synchronized(seen) {
            val added = seen.add(url)
            if (added && seen.size > MAX_SEEN_URLS) {
                val oldest = seen.iterator()
                oldest.next()
                oldest.remove()
            }
            added
        }
    }

    fun contains(tabId: String, url: String): Boolean =
        tabs[tabId]?.items?.value?.any { it.url == url || it.groupUrl == url } == true

    fun recordRedirect(tabId: String, from: String, to: String) {
        if (from == to) return
        val map = stateFor(tabId).redirects
        synchronized(map) {
            map[from] = to
            while (map.size > MAX_REDIRECTS) map.remove(map.keys.first())
        }
    }

    /** Follows the recorded redirect chain to the last address the browser was sent to. */
    fun resolveFinalUrl(tabId: String, url: String): String {
        val map = tabs[tabId]?.redirects ?: return url
        var current = url
        synchronized(map) {
            repeat(MAX_REDIRECT_HOPS) {
                current = map[current] ?: return current
            }
        }
        return current
    }

    fun recordResponse(tabId: String, url: String, info: StreamResponseInfo) {
        val map = stateFor(tabId).responses
        synchronized(map) {
            map[url] = info
            while (map.size > MAX_REDIRECTS) map.remove(map.keys.first())
        }
    }

    fun responseFor(tabId: String, url: String): StreamResponseInfo? =
        tabs[tabId]?.responses?.let { synchronized(it) { it[url] } }

    /** Lista filmu w postaci, w jakiej dostała ją strona. */
    fun recordManifest(tabId: String, url: String, text: String) {
        val map = stateFor(tabId).manifests
        synchronized(map) {
            map.remove(url)
            map[url] = text
            while (map.size > MAX_MANIFESTS) map.remove(map.keys.first())
        }
    }

    fun manifestFor(tabId: String, url: String): String? = tabs[tabId]?.manifests?.let { synchronized(it) { it[url] } }

    /** Parametry, z którymi strona pobiera kawałki z danego katalogu. */
    fun recordSegment(tabId: String, url: String) {
        val query = url.substringBefore('#').substringAfter('?', "").takeIf { it.isNotEmpty() } ?: return
        val map = stateFor(tabId).segmentQueries
        synchronized(map) {
            map[SegmentQuery.folder(url)] = query
            while (map.size > MAX_REDIRECTS) map.remove(map.keys.first())
        }
    }

    fun segmentQueryFor(tabId: String, url: String): String? =
        tabs[tabId]?.segmentQueries?.let { synchronized(it) { it[SegmentQuery.folder(url)] } }

    /** Uzupełnia wariant z listy głównej o to, co wynika z jego własnej listy. */
    fun completeVariant(tabId: String, playlist: DetectedMedia) {
        stateFor(tabId).items.update { current ->
            current.map { item ->
                if (item.url != playlist.url || !item.format.equals("HLS", ignoreCase = true)) item
                else item.copy(
                    durationSeconds = item.durationSeconds ?: playlist.durationSeconds?.takeUnless { playlist.isLive },
                    isProtected = item.isProtected || playlist.isProtected
                )
            }
        }
    }

    fun updatePageUrl(tabId: String, url: String?) {
        stateFor(tabId).pageUrl = url
    }

    fun pageUrlFor(tabId: String): String? = tabs[tabId]?.pageUrl

    fun registerAndCheckSpam(tabId: String, templateKey: String, nowMillis: Long): Boolean {
        val counts = stateFor(tabId).templateCounts
        if (counts.size > MAX_TEMPLATES) {
            counts.entries.removeAll { nowMillis - it.value.windowStartMillis > SEGMENT_SPAM_WINDOW_MILLIS }
        }
        var isSpam = false
        counts.compute(templateKey) { _, existing ->
            val window = if (existing == null || nowMillis - existing.windowStartMillis > SEGMENT_SPAM_WINDOW_MILLIS) {
                TemplateWindow(nowMillis, 1)
            } else {
                TemplateWindow(existing.windowStartMillis, existing.count + 1)
            }
            isSpam = window.count > SEGMENT_SPAM_THRESHOLD
            window
        }
        return isSpam
    }

    private fun dedupeKey(media: DetectedMedia): String =
        if (media.groupUrl != null && media.url == media.groupUrl) {
            "${media.url}#${media.width}x${media.height}#${media.bandwidthBitsPerSec}#${media.mimeType}#${media.representationId}#${media.language}"
        } else {
            media.url
        }

    fun add(tabId: String, media: DetectedMedia): Boolean {
        val state = stateFor(tabId)
        val key = dedupeKey(media)
        var added = false
        state.items.update { current ->
            added = false
            when {
                current.any { dedupeKey(it) == key } -> current
                isDirectHlsPlaylist(media) && current.any { isHlsVariant(it) && it.url == media.url } -> current
                isHlsVariant(media) -> {
                    val direct = current.firstOrNull { isDirectHlsPlaylist(it) && it.url == media.url }
                    if (direct == null) {
                        if (current.size >= MAX_ITEMS) {
                            current
                        } else {
                            added = true
                            current + media
                        }
                    } else {
                        added = true
                        val merged = media.copy(
                            width = media.width ?: direct.width,
                            height = media.height ?: direct.height,
                            durationSeconds = media.durationSeconds ?: direct.durationSeconds,
                            isLive = media.isLive || direct.isLive,
                            isProtected = media.isProtected || direct.isProtected,
                            estimate = media.estimate ?: direct.estimate
                        )
                        current.map { if (it.id == direct.id) merged else it }
                    }
                }
                current.size >= MAX_ITEMS -> current
                else -> {
                    added = true
                    current + media
                }
            }
        }
        return added
    }

    private fun isDirectHlsPlaylist(media: DetectedMedia): Boolean =
        media.kind == MediaKind.VIDEO &&
            media.format.equals("HLS", ignoreCase = true) &&
            media.groupUrl != null &&
            media.url == media.groupUrl

    private fun isHlsVariant(media: DetectedMedia): Boolean =
        media.kind == MediaKind.VIDEO &&
            media.format.equals("HLS", ignoreCase = true) &&
            media.groupUrl != null &&
            media.url != media.groupUrl

    fun generation(tabId: String): Int = tabs[tabId]?.generation?.get() ?: -1

    fun beginGeneration(tabId: String): Int = stateFor(tabId).generation.get()

    fun clearForTab(tabId: String) {
        val state = tabs[tabId] ?: return
        synchronized(state.seenUrls) { state.seenUrls.clear() }
        synchronized(state.redirects) { state.redirects.clear() }
        synchronized(state.responses) { state.responses.clear() }
        synchronized(state.manifests) { state.manifests.clear() }
        synchronized(state.segmentQueries) { state.segmentQueries.clear() }
        state.templateCounts.clear()
        state.generation.incrementAndGet()
        state.items.value = emptyList()
    }

    fun removeTab(tabId: String) {
        tabs.remove(tabId)
    }
}
