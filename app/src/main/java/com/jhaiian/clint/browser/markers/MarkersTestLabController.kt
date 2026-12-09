package com.jhaiian.clint.browser.markers

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.jhaiian.clint.mediacapture.MediaCaptureStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import com.jhaiian.clint.BuildConfig
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.webview.ClintGecko
import com.jhaiian.clint.browser.webview.ClintPopupWindow
import com.jhaiian.clint.browser.webview.ClintWebView
import com.jhaiian.clint.profiles.WebProfiles
import com.jhaiian.clint.tabs.BrowserTab
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.ArrayDeque
import java.util.IdentityHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal enum class MarkersRunPhase { IDLE, RUNNING, STOPPING, FINISHED }

internal enum class MarkersStartResult { STARTED, ALREADY_RUNNING, NO_ACTIVE_TAB, INCOGNITO, INVALID_PROFILE }

internal data class MarkersLabUiState(
    val phase: MarkersRunPhase = MarkersRunPhase.IDLE,
    val runId: String? = null,
    val remainingMs: Long = 0L,
    val candidateCount: Int = 0,
    val eventCount: Int = 0,
    val reportJson: String? = null,
    val stopReason: String? = null,
    val cleanupConfirmed: Boolean? = null
)

/** Passive hooks on the existing Clint native-messaging port. No work is done while a run is idle. */
internal interface MarkersWebObserver {
    fun isObserving(view: ClintWebView): Boolean
    fun onPortConnected(view: ClintWebView, port: WebExtension.Port)
    fun onPortMessage(view: ClintWebView, port: WebExtension.Port, message: JSONObject)
    fun onPortDisconnected(view: ClintWebView, port: WebExtension.Port)
    fun onLoadRequest(view: ClintWebView, request: GeckoSession.NavigationDelegate.LoadRequest, deny: Boolean, branch: String)
    fun onMediaSignal(view: ClintWebView, message: JSONObject)
    fun onLocationChanged(view: ClintWebView, url: String, hasUserGesture: Boolean)
    fun onNewSessionRejected(view: ClintWebView, uri: String, reason: String, request: Any)
    fun onPopupCreated(view: ClintWebView, popup: ClintPopupWindow, uri: String, flags: PopupFlags)
    fun onGeckoPopupPrompt(view: ClintWebView, prompt: GeckoSession.PromptDelegate.PopupPrompt)
    fun onPageStarted(view: ClintWebView, url: String)
    fun onSessionDestroyed(view: ClintWebView)
    /** Long-press menu decision with a reason code; only a hit type and an anonymised address shape. */
    fun onMenuDecision(view: ClintWebView, stage: String, reason: String, hitType: String, urlShape: String) {}
}

/** Anonymised address shape: segment count, character classes and length per segment; no text, no query. */
internal fun markerUrlShape(url: String): String {
    if (url.isEmpty()) return ""
    return runCatching {
        val uri = android.net.Uri.parse(url)
        val segments = uri.pathSegments.take(6).joinToString("/") { segment ->
            val classes = buildString {
                if (segment.any { it.isLetter() }) append('a')
                if (segment.any { it.isDigit() }) append('9')
                if (segment.contains('-')) append('-')
                if (segment.contains('_')) append('_')
                if (segment.contains('%')) append('%')
                if (segment.any { !it.isLetterOrDigit() && it != '-' && it != '_' && it != '%' }) append('?')
            }
            "$classes:${segment.length}"
        }
        val trailing = if (url.substringBefore('#').substringBefore('?').endsWith("/")) "/" else ""
        "/" + segments + trailing + (if (uri.query != null) "?q" else "") + (if (uri.fragment != null) "#f" else "")
    }.getOrDefault("")
}

internal inline fun <T> markersSafely(action: () -> T): T? {
    if (Looper.myLooper() != Looper.getMainLooper()) return null
    return try { action() } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
}

internal data class PopupFlags(
    val extensionsFirst: Boolean,
    val qualifyingRequestBlockerPresent: Boolean
)

/** One in-memory owner for the bounded TestLab run, transport validation, correlation, and export. */
internal class MarkersTestLabController(private val activity: MainActivity) : MarkersWebObserver {
    companion object {
        const val DURATION_MS = 60_000L
        const val MAX_EVENTS = 2_000
        const val MAX_ORDINARY_EVENTS = 1_500
        const val MAX_CANDIDATES = 500
        const val MAX_OCCURRENCES = 1_000
        const val MAX_ACTIVE_PORTS = 8
        const val MAX_UNIQUE_PORTS = 32
        const val MAX_PORT_BYTES = 8 * 1024
        const val MAX_REPORT_BYTES = 256 * 1024
        const val MAX_LOGICAL_BYTES = 2 * 1024 * 1024
        private const val SUMMARY_RESERVE_BYTES = 24 * 1024
        private const val STOP_ACK_MS = 300L
        private const val UI_TICK_MS = 250L
        private const val PORT_NAME = "clint"
        private const val MAX_PIPELINE_KEYS = 4096
        private const val MAX_NAVIGATION_ALIASES = 128
        private val PIPELINE_COUNTS = setOf(
            "nodes", "slices", "discovered", "extracted", "identified", "lookup_sent", "records_sent", "reply_received",
            "binding_revalidated", "render_applied", "binding_unmarked", "cache_hit", "retry",
            "unknown", "rejected", "loss_extraction", "loss_identity", "loss_lookup", "loss_transport",
            "loss_binding", "loss_render", "stale_reply", "ack_timeout", "reply_timeout", "visual_limit",
            "mutation_overflow", "dirty_overflow", "dirty_recovery", "envelope_limit", "element_error", "element_retry",
            "NO_VISUAL", "NO_UNIQUE_VISUAL", "NO_TARGET", "CONFLICT_OR_LARGE_TILE", "VIDEO_NO_POSTER",
            "FIXTURE_LINK_CHANGED", "lookup_nack", "oversize_split", "deferred_overflow"
        )
        private val PENDING_COUNTS = mapOf("roots" to 64, "queued" to 64, "inFlight" to 32,
            "splitBatches" to 2, "deferred" to 64)
        private val PENDING_FLAGS = listOf("walker", "dirty", "retry", "deferredOverflow", "waitingForBody",
            "telemetryLoss", "observing")
        private val MODULES = listOf("T01", "T02", "T03", "T04", "T05", "T06", "T07", "T08", "T09", "T10")
        private val SCRIPT_VALUES = setOf(
            "AVAILABLE", "UNAVAILABLE", "LIMIT_REACHED", "UNKNOWN", "UNKNOWN_TARGET", "THUMBNAIL", "IMAGE_RESOURCE",
            "LINK_TARGET", "MEDIA_RESOURCE", "AMBIGUOUS", "IMAGE_ELEMENT", "VIDEO_POSTER", "CSS_BACKGROUND", "ANCHOR_HREF",
            "CONTAINER_TARGETS", "CONTAINER_SCAN_LIMIT", "CONTAINER_UNIQUE_LINK", "DIRECT_LINK_TARGET", "DIRECT", "INDIRECT",
            "RESOURCE", "WEAK", "UNCONFIRMED", "CORRELATED_CANDIDATE", "CANDIDATE", "HLS_CANDIDATE", "DASH_CANDIDATE",
            "VIDEO_RESOURCE_CANDIDATE", "AD_OR_SPONSORED_HINT", "UNCLASSIFIED", "CURRENT", "NEW", "NAMED", "POINTER",
            "AUXILIARY", "TOP_PORT_HELLO", "FRAME_PORT_HELLO", "HMAC_UNAVAILABLE", "PENDING_ROOT_LIMIT", "DEBOUNCED_MUTATION",
            "NODE_CREDIT_LIMIT", "GECKO_OPEN_OR_CLOSED_ROOT", "SHADOW_ROOT_LIMIT", "ANCHOR_HREF_CANDIDATE", "LINKED_IMAGE",
            "IMAGE_WITHOUT_LINK", "VIDEO_POSTER_ONLY", "CSS_BACKGROUND_RESOURCE", "AMBIGUOUS_CONTAINER",
            "UNIQUE_CONTAINER_TARGET", "DIRECT_LINK_UNKNOWN_TARGET", "DIRECT_LINK_MEDIA_HINT", "POINTER_ACTIVATION",
            "POPSTATE", "HASHCHANGE", "URL_SAMPLE", "PAGEHIDE", "PAGESHOW", "ROUTE_REVISION",
            "RESOURCE_ONLY", "DIRECT_LINK", "DIFFERENT_MATERIALS", "COLLISION", "SIGNATURE_CHANGED", "UNCHANGED",
            "LIVE_ACCESS_NOT_TESTED", "PRESERVED", "CHANGED", "UNOBSERVED_WITHOUT_PATCH", "UNIQUE"
        )
        private val MODULE_EVENTS = listOf(
            setOf("CANDIDATE"), setOf("CANDIDATE", "MEDIA_SIGNAL", "MPV_HANDOFF"),
            setOf("DOCUMENT_STARTED", "LOCATION_CHANGED", "TAB_ACTIVATED", "HELLO"),
            setOf("MUTATION_SCAN"), setOf("FRAME_STATUS", "SHADOW_STATUS", "HELLO"),
            setOf("ACTIVATION", "LOAD_REQUEST", "NEW_SESSION", "POPUP_PROMPT", "POPUP_DECISION", "TAB_CREATED"),
            setOf("CANDIDATE", "ROUTE_CHANGE"), setOf("ROUTE_CHANGE", "PAGEHIDE", "PAGESHOW", "LOCATION_CHANGED"),
            setOf("CANDIDATE"), setOf("SCAN_BUDGET", "LIFECYCLE")
        )
        private val CRITICAL_TYPES = setOf(
            "ACTIVATION", "LOAD_REQUEST", "POPUP_PROMPT", "NEW_SESSION", "POPUP_DECISION",
            "TAB_CREATED", "TAB_ACTIVATED", "EXTERNAL_OPEN", "DENIED", "CANCELLED", "SESSION_FAILED",
            "MPV_HANDOFF", "LIFECYCLE", "PROFILE_CHANGED", "UNRELATED_TAB", "PORT_LOST"
        )
        private val ALLOWED_DOM_TYPES = setOf(
            "ROUTE_CHANGE", "PAGEHIDE", "PAGESHOW", "URL_SAMPLE", "FRAME_STATUS", "ACTIVATION"
        )
        private val REASON_CODES = listOf(
            "NO_CONTENT_PORT", "NO_HELLO", "FRAME_ACCESS_UNAVAILABLE", "SHADOW_ROOT_UNAVAILABLE",
            "SAME_URL_SPA_UNOBSERVED", "NO_MEDIA_SIGNAL", "PORT_LOST", "BUDGET_EXCEEDED",
            "URL_TOO_LONG", "STALE_RUN", "STALE_DOCUMENT", "STALE_ROUTE", "INVALID_MESSAGE",
            "SEQUENCE_GAP", "EXPORT_TRUNCATED", "UNKNOWN_LOSS", "AMBIGUOUS_MATCH",
            "UNRELATED_TAB", "PROFILE_CHANGED", "URL_INVALID", "URL_SCHEME_UNSUPPORTED",
            "NAVIGATION_KEY_UNAVAILABLE", "BFCACHE_READINESS_UNVERIFIED",
            "MEDIA_SNAPSHOT_LIMIT", "MEDIA_INDEX_LIMIT", "MEDIA_BUDGET_REJECTED", "MEDIA_DOCUMENT_UNKNOWN",
            "MEDIA_RESOURCE_ALIAS_UNAVAILABLE"
        )
        private val NAVIGATION_KEY = Regex("""https?://[a-z0-9-]+(?:\.[a-z0-9-]+)*(?::[1-9][0-9]{0,4})?/[A-Za-z0-9._~!$&'()*+,;=:@/?#%\-]*""")
        private val INVALID_URL_ESCAPE = Regex("%(?![0-9A-Fa-f]{2})")
        private val SUMMARY_REASONS = setOf(
            "MANUAL", "DEADLINE", "OWNER_DESTROYED", "ON_PAUSE", "ON_STOP", "PROFILE_CHANGED", "UNRELATED_TAB",
            "DOCUMENT_PORT_SCOPE_UNVERIFIED", "SESSION_DESTROYED", "STALE_DOCUMENT", "TAB_DEACTIVATED",
            "PORT_PRIORITY", "HANDOVER_UNCONFIRMED", "MPV_HANDOFF", "PAGEHIDE", "PAGEHIDE_BFCACHE", "STOP"
        )
        // Fixed logical representation of bounded infrastructure: one incoming batch, port slots
        // (incl. aliases, tokens, rate windows and membership sets), and run/tab/session context.
        private const val INFRASTRUCTURE_BYTES = MAX_PORT_BYTES + MAX_UNIQUE_PORTS * 512 + MAX_EVENTS * 32 + 8192

        private fun fitsBudget(remaining: Int, requested: Int) = requested in 0..remaining
    }

    var uiState by mutableStateOf(MarkersLabUiState())
        private set

    private val main = Handler(Looper.getMainLooper())
    private var run: Run? = null
    private val tickRunnable = object : Runnable {
        override fun run() {
            val current = run ?: return
            if (current.phase != MarkersRunPhase.RUNNING) return
            val remaining = (current.deadlineElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            publish(current, remainingMs = remaining)
            if (remaining == 0L) requestStop("DEADLINE") else {
                if (++current.pipelineTicks % 4 == 0) activity.videoMarkers.sampleLab(current.id)
                main.postDelayed(this, UI_TICK_MS)
            }
        }
    }

    private data class PortState(
        val port: WebExtension.Port,
        val alias: String,
        val topLevel: Boolean,
        val tabAlias: String,
        val sessionAlias: String,
        var active: Boolean = true,
        var hello: Boolean = false,
        var domAvailable: Boolean = false,
        var documentToken: String? = null,
        var generation: Int = 0,
        var routeRevision: Int = 0,
        var documentAlias: String? = null,
        var frameAlias: String? = null,
        var lastReceivedBatchSeq: Int = 0,
        var lastReceivedSourceSeq: Int = 0,
        var lastSourceSeq: Long = 0,
        var nodesUsed: Int = 0,
        var slicesUsed: Long = 0,
        var grantedNodes: Int = 0,
        var lastBatchTimes: ArrayDeque<Long> = ArrayDeque(),
        var summaryReceived: Boolean = false
    )

    private data class TabRequest(val sourceTabId: String, val source: String)

    private data class Run(
        val id: String,
        val secret: ByteArray,
        val startElapsedMs: Long,
        val deadlineElapsedMs: Long,
        val sourceTabId: String,
        val profileId: String,
        val profileRevision: Int,
        val fixtureMode: Boolean,
        var activeTabId: String,
        var activeTabAlias: String,
        var generation: Int = 1,
        var routeRevision: Int = 0,
        var phase: MarkersRunPhase = MarkersRunPhase.RUNNING,
        var stopReason: String? = null,
        var cleanupConfirmed: Boolean? = null,
        var expectedStopAcks: Int = 0,
        val expectedStopPorts: MutableSet<WebExtension.Port> = mutableSetOf(),
        val cleanupUnknownPorts: MutableSet<WebExtension.Port> = mutableSetOf(),
        val stoppingPorts: MutableSet<WebExtension.Port> = mutableSetOf(),
        val retiredDocumentPorts: MutableSet<WebExtension.Port> = mutableSetOf(),
        var pendingPriorityPort: WebExtension.Port? = null,
        var handover: Runnable? = null,
        var documentEpoch: Int = 1,
        var mediaJob: Job? = null,
        val mediaSeen: MutableMap<String, Long> = mutableMapOf(),
        var stopAckTimer: Runnable? = null,
        var logicalBytes: Int = INFRASTRUCTURE_BYTES,
        var ordinaryEvents: Int = 0,
        var criticalEvents: Int = 0,
        var candidatesCount: Int = 0,
        var occurrencesCount: Int = 0,
        var dropped: Int = 0,
        var rejected: Int = 0,
        var duplicates: Int = 0,
        var truncated: Int = 0,
        var sequenceGaps: Int = 0,
        var unknownLoss: Int = 0,
        var unconfirmedDelivery: Int = 0,
        var invalidSummaries: Int = 0,
        var bfcacheCoverageUnavailable: Boolean = false,
        var mediaSnapshotOmissionMax: Int = 0,
        var mediaIndexLimited: Boolean = false,
        var budgetHits: Int = 0,
        var nodesVisited: Long = 0,
        var slices: Long = 0,
        var maxSliceMs: Double = 0.0,
        var batchCount: Long = 0,
        var batchBytes: Long = 0,
        var queueHighWater: Long = 0,
        var queueHighWaterBytes: Long = 0,
        var globalNodeCreditsRemaining: Int = 20_000,
        var portAliasCounter: Int = 0,
        var tabAliasCounter: Int = 0,
        var sessionAliasCounter: Int = 0,
        var documentAliasCounter: Int = 0,
        var frameAliasCounter: Int = 0,
        var requestAliasCounter: Int = 0,
        var eventSeq: Long = 0,
        var eventAttempts: Long = 0,
        var coverageNoContentPort: Boolean = false,
        var unknownFrames: Int = 0,
        var unknownShadows: Int = 0,
        val ports: IdentityHashMap<WebExtension.Port, PortState> = IdentityHashMap(),
        val seenDocumentTokens: MutableSet<String> = mutableSetOf(),
        val tabAliases: MutableMap<String, String> = mutableMapOf(),
        val sessionAliases: IdentityHashMap<GeckoSession, String> = IdentityHashMap(),
        val requestAliases: IdentityHashMap<Any, String> = IdentityHashMap(),
        val popupSources: IdentityHashMap<ClintPopupWindow, String> = IdentityHashMap(),
        val popupFlags: IdentityHashMap<ClintPopupWindow, PopupFlags> = IdentityHashMap(),
        val popupCountBefore: IdentityHashMap<ClintPopupWindow, Int> = IdentityHashMap(),
        val tabRequests: IdentityHashMap<Any, TabRequest> = IdentityHashMap(),
        val relatedTabs: MutableMap<String, String> = mutableMapOf(),
        val candidateIds: MutableSet<String> = mutableSetOf(),
        val occurrenceIds: MutableSet<String> = mutableSetOf(),
        val reasonCounts: MutableMap<String, Long> = REASON_CODES.associateWith { 0L }.toMutableMap(),
        val candidates: JSONArray = JSONArray(),
        val events: JSONArray = JSONArray(),
        val eventCritical: MutableList<Boolean> = mutableListOf(),
        val fixtures: JSONArray = JSONArray(),
        val pipeline: MutableMap<String, Long> = mutableMapOf(),
        val pipelineLastSample: MutableMap<String, Long> = mutableMapOf(),
        val pipelineKeys: MutableSet<String> = mutableSetOf(),
        var pipelineScope: Int = 0,
        var pipelineTicks: Int = 0,
        var pipelineKeyLimit: Boolean = false,
        var pipelineStopPending: Boolean = false,
        var pipelineFinalReceived: Boolean = false,
        var pipelinePending: JSONObject? = null,
        val navigationAliases: MutableMap<String, String> = mutableMapOf()
    )

    fun start(tab: BrowserTab?, fixture: Boolean = false): MarkersStartResult {
        if (run?.phase == MarkersRunPhase.RUNNING || run?.phase == MarkersRunPhase.STOPPING) {
            return MarkersStartResult.ALREADY_RUNNING
        }
        if (tab == null) return MarkersStartResult.NO_ACTIVE_TAB
        if (tab.isIncognito || tab.isRefreshLinkTab || activity.tabManager.isGhostTab(tab)) {
            return if (tab.isIncognito) MarkersStartResult.INCOGNITO else MarkersStartResult.NO_ACTIVE_TAB
        }
        if (fixture && (VideoMarkerResolver.target(tab.webView.url) == null ||
                !activity.prefs.getBoolean(VideoMarkerStorage.PREF_ENABLED, true))) {
            return MarkersStartResult.NO_ACTIVE_TAB
        }
        val resolved = WebProfiles.resolve(activity, tab.profileId)
        if (resolved != tab.profileId || WebProfiles.profileOf(tab.webView) != tab.profileId) {
            return MarkersStartResult.INVALID_PROFILE
        }
        val now = SystemClock.elapsedRealtime()
        val newRun = Run(
            id = java.util.UUID.randomUUID().toString(),
            secret = ByteArray(32).also(SecureRandom()::nextBytes),
            startElapsedMs = now,
            deadlineElapsedMs = now + DURATION_MS,
            sourceTabId = tab.id,
            profileId = tab.profileId,
            profileRevision = activity.uiState.profileRevision,
            fixtureMode = fixture,
            activeTabId = tab.id,
            activeTabAlias = "T1"
        )
        uiState = MarkersLabUiState()
        newRun.tabAliasCounter = 1
        newRun.sessionAliasCounter = 1
        newRun.tabAliases[tab.id] = newRun.activeTabAlias
        newRun.sessionAliases[tab.webView.session] = "S1"
        run = newRun
        activity.videoMarkers.startLab(newRun.id, tab.webView.takeIf { fixture })
        addNativeEvent(newRun, "APP", "LIFECYCLE", "RUN_STARTED", tab.webView, critical = true)
        if (!fixture) {
            observeMedia(newRun, tab)
            val initialPorts = tab.webView.markersPortsSnapshot()
            newRun.coverageNoContentPort = initialPorts.isEmpty()
            if (initialPorts.isEmpty()) addReason(newRun, "NO_CONTENT_PORT")
            initialPorts.sortedByDescending { runCatching { it.sender.isTopLevel }.getOrDefault(false) }
                .forEach { registerPort(tab.webView, it) }
        }
        publish(newRun, remainingMs = DURATION_MS)
        main.removeCallbacks(tickRunnable)
        main.postDelayed(tickRunnable, UI_TICK_MS)
        return MarkersStartResult.STARTED
    }

    fun requestStop(reason: String = "MANUAL") {
        val current = run ?: return
        if (current.phase != MarkersRunPhase.RUNNING) return
        current.phase = MarkersRunPhase.STOPPING
        current.mediaJob?.cancel()
        current.mediaJob = null
        current.handover?.let(main::removeCallbacks)
        current.handover = null
        current.stopReason = reason
        current.pipelineStopPending = activity.videoMarkers.stopLab(current.id)
        addNativeEvent(current, "LIFECYCLE", "LIFECYCLE", reason, activeView(current), critical = true)
        val activePorts = current.ports.values.filter { it.active }
        current.expectedStopPorts.clear()
        current.expectedStopPorts.addAll(activePorts.map { it.port })
        current.expectedStopPorts.addAll(current.stoppingPorts)
        current.expectedStopAcks = current.expectedStopPorts.size
        publish(current, remainingMs = 0L)
        main.removeCallbacks(tickRunnable)
        activePorts.forEach { entry ->
            runCatching {
                entry.port.postMessage(
                    JSONObject()
                        .put("nativeApp", ClintGecko.CONTENT_APP)
                        .put("k", "markersStop")
                        .put("runId", current.id)
                        .put("generation", entry.generation)
                        .put("documentToken", entry.documentToken ?: JSONObject.NULL)
                        .put("reason", reason)
                )
            }.onFailure { current.unknownLoss++ }
        }
        if (!current.pipelineStopPending &&
            (current.expectedStopPorts.isEmpty() || reason == "HANDOVER_UNCONFIRMED" && activePorts.isEmpty())) {
            current.cleanupConfirmed = current.expectedStopPorts.isEmpty() && current.cleanupUnknownPorts.isEmpty()
            finishRun(current)
            return
        }
        val timer = Runnable {
            val stillCurrent = run ?: return@Runnable
            if (stillCurrent !== current || stillCurrent.phase != MarkersRunPhase.STOPPING) return@Runnable
            val acknowledged = stillCurrent.expectedStopPorts.count { stillCurrent.ports[it]?.summaryReceived == true }
            stillCurrent.cleanupConfirmed = acknowledged == stillCurrent.expectedStopAcks && stillCurrent.cleanupUnknownPorts.isEmpty()
            if (!stillCurrent.cleanupConfirmed!!) stillCurrent.unknownLoss++
            finishRun(stillCurrent)
        }
        current.stopAckTimer = timer
        main.postDelayed(timer, STOP_ACK_MS)
    }

    fun closeReport() {
        if (run?.phase == MarkersRunPhase.RUNNING || run?.phase == MarkersRunPhase.STOPPING) return
        run = null
        uiState = MarkersLabUiState()
    }

    fun destroy() {
        requestStop("OWNER_DESTROYED")
        main.removeCallbacks(tickRunnable)
    }

    fun onActivityPause() = requestStop("ON_PAUSE")

    fun onActivityStop() = requestStop("ON_STOP")

    fun noteMarkerStage(view: ClintWebView, stage: String, count: Int = 1) {
        val current = markerRun(view) ?: return
        current.pipeline[stage] = (current.pipeline[stage] ?: 0L) + count
    }

    fun noteMarkerKeys(view: ClintWebView, keys: Set<String>) {
        val current = markerRun(view) ?: return
        for (key in keys) {
            if (key in current.pipelineKeys) continue
            if (current.pipelineKeys.size >= MAX_PIPELINE_KEYS) {
                current.pipelineKeyLimit = true
                return
            }
            current.pipelineKeys += key
        }
    }

    fun onMarkerCounts(view: ClintWebView, scope: Int, counts: JSONObject, final: Boolean, pending: JSONObject?) {
        val current = markerRun(view) ?: return
        if (scope < current.pipelineScope || current.pipelinePending != null ||
            final && (current.phase != MarkersRunPhase.STOPPING || !current.pipelineStopPending)) return
        if (scope > current.pipelineScope) {
            current.pipelineScope = scope
            current.pipelineLastSample.clear()
        }
        for (stage in PIPELINE_COUNTS) {
            val count = exactInteger(counts.opt(stage), 0..Int.MAX_VALUE)?.toLong() ?: continue
            val previous = current.pipelineLastSample[stage] ?: 0L
            if (count < previous) continue
            current.pipelineLastSample[stage] = count
            current.pipeline[stage] = (current.pipeline[stage] ?: 0L) + count - previous
        }
        exactInteger(counts.opt("maxSliceUs"), 0..60_000_000)?.let {
            current.pipeline["maxSliceUs"] = maxOf(current.pipeline["maxSliceUs"] ?: 0, it.toLong())
        }
        if (final) {
            current.pipelineFinalReceived = true
            current.pipelinePending = boundedMarkerPending(pending) ?: return
            current.pipelineStopPending = false
            if (current.expectedStopPorts.all { current.ports[it]?.summaryReceived == true }) {
                current.cleanupConfirmed = current.cleanupUnknownPorts.isEmpty()
                finishRun(current)
            }
        }
    }

    private fun boundedMarkerPending(raw: JSONObject?): JSONObject? {
        if (raw == null) return null
        val snapshot = JSONObject()
        for ((name, cap) in PENDING_COUNTS) {
            snapshot.put(name, exactInteger(raw.opt(name), 0..cap) ?: return null)
        }
        for (name in PENDING_FLAGS) snapshot.put(name, raw.opt(name) as? Boolean ?: return null)
        return snapshot
    }

    private fun markerRun(view: ClintWebView): Run? = run?.takeIf {
        it.phase != MarkersRunPhase.FINISHED && isCurrentView(it, view)
    }

    private fun diagnosticRun(): Run? = run?.takeUnless { it.fixtureMode }

    fun onProfileRevisionChanged() {
        val current = run ?: return
        if (current.phase == MarkersRunPhase.RUNNING && current.profileRevision != activity.uiState.profileRevision) {
            addReason(current, "PROFILE_CHANGED")
            requestStop("PROFILE_CHANGED")
        }
    }

    override fun onPortConnected(view: ClintWebView, port: WebExtension.Port) {
        val current = diagnosticRun() ?: return
        if (current.phase != MarkersRunPhase.RUNNING || !isCurrentView(current, view) || !isTrustedPort(view, port)) return
        registerPort(view, port)
    }

    override fun onPortMessage(view: ClintWebView, port: WebExtension.Port, message: JSONObject) {
        val current = diagnosticRun() ?: return
        val kind = message.opt("k")
        if (kind != "markersHello" && kind != "markersBatch" && kind != "markersSummary") return
        if (!isTrustedPort(view, port) || current.ports[port] == null) {
            if (current.phase == MarkersRunPhase.RUNNING) {
                current.rejected++
                addReason(current, "INVALID_MESSAGE")
            }
            return
        }
        if (current.phase == MarkersRunPhase.STOPPING && kind != "markersSummary") return
        val encodedBytes = message.toString().toByteArray(StandardCharsets.UTF_8).size
        if (encodedBytes > MAX_PORT_BYTES) {
            current.rejected++
            current.truncated++
            addReason(current, "INVALID_MESSAGE")
            return
        }
        if (message.opt("nativeApp") != ClintGecko.CONTENT_APP || message.opt("runId") != current.id ||
            message.opt("generation") !is Number || message.opt("documentToken") !is String) {
            current.rejected++
            addReason(current, if (message.opt("runId") != current.id) "STALE_RUN" else "INVALID_MESSAGE")
            return
        }
        val entry = current.ports[port] ?: return
        val generation = exactInteger(message.opt("generation"), 1..Int.MAX_VALUE) ?: return
        if (kind == "markersSummary" && generation == entry.generation) {
            acceptSummary(current, entry, message, finalStop = current.phase == MarkersRunPhase.STOPPING)
            publish(current)
            return
        }
        if (generation != current.generation || entry.generation != current.generation) {
            current.rejected++
            addReason(current, "STALE_RUN")
            if (kind == "markersBatch") sendAck(port, current, message.optLong("batchSeq"), false, "STALE_RUN")
            return
        }
        if (current.phase != MarkersRunPhase.RUNNING) return
        if (!entry.active && kind != "markersSummary") return
        when (kind) {
            "markersHello" -> acceptHello(current, entry, message)
            "markersBatch" -> acceptBatch(current, entry, message, encodedBytes)
        }
        publish(current)
    }

    override fun onPortDisconnected(view: ClintWebView, port: WebExtension.Port) {
        val current = diagnosticRun() ?: return
        current.retiredDocumentPorts.remove(port)
        val entry = current.ports[port] ?: return
        if (!entry.active && port !in current.stoppingPorts) return
        entry.active = false
        if (!entry.summaryReceived && current.phase == MarkersRunPhase.RUNNING) {
            current.unknownLoss++
            current.cleanupUnknownPorts += port
            current.stoppingPorts += port
        } else if (!entry.summaryReceived) {
            current.cleanupUnknownPorts += port
        }
        addNativeEvent(current, "GECKO", "PORT_LOST", if (entry.hello) "PORT_LOST" else "NO_HELLO", view, entry, critical = true)
        if (current.phase == MarkersRunPhase.STOPPING) return
        advanceHandover(current)
        publish(current)
    }

    override fun onLoadRequest(view: ClintWebView, request: GeckoSession.NavigationDelegate.LoadRequest, deny: Boolean, branch: String) {
        val current = diagnosticRun() ?: return
        if (current.phase != MarkersRunPhase.RUNNING || !isCurrentView(current, view)) return
        val uriAlias = navigationAlias(current, request.uri)
        val triggerAlias = alias(current, "trigger", request.triggerUri)
        val target = when (request.target) {
            GeckoSession.NavigationDelegate.TARGET_WINDOW_NONE -> "NONE"
            GeckoSession.NavigationDelegate.TARGET_WINDOW_CURRENT -> "CURRENT"
            GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW -> "NEW"
            else -> "UNKNOWN"
        }
        addNativeEvent(current, "GECKO", "LOAD_REQUEST", "NAVIGATION_REQUEST", view, critical = true,
            requestId = requestAlias(current, request), flags = JSONObject()
                .put("branch", branch)
                .put("targetWindow", target)
                .put("hasUserGesture", request.hasUserGesture)
                .put("isRedirect", request.isRedirect)
                .put("isDirectNavigation", request.isDirectNavigation)
                .put("targetAlias", uriAlias ?: JSONObject.NULL)
                .put("triggerUriAlias", triggerAlias ?: JSONObject.NULL)) { event ->
            event.put("correlation", if (uriAlias == null) "UNAVAILABLE" else "UNMATCHED")
                .put("outcome", if (deny) "DENIED" else "ALLOWED")
        }
        if (uriAlias == null) addReason(current, "NAVIGATION_KEY_UNAVAILABLE")
        publish(current)
    }

    override fun onNewSessionRejected(view: ClintWebView, uri: String, reason: String, request: Any) {
        val current = diagnosticRun() ?: return
        if (current.phase != MarkersRunPhase.RUNNING || !isCurrentView(current, view)) return
        val targetAlias = navigationAlias(current, uri)
        val requestId = requestAlias(current, request)
        addNativeEvent(current, "GECKO", "NEW_SESSION", reason, view, critical = true, requestId = requestId,
            flags = JSONObject().put("targetAlias", targetAlias ?: JSONObject.NULL)) { it.put("outcome", "DENIED") }
        addNativeEvent(current, "GECKO", "DENIED", reason, view, critical = true, requestId = requestId)
        if (targetAlias == null) addReason(current, "NAVIGATION_KEY_UNAVAILABLE")
        publish(current)
    }

    override fun onPopupCreated(view: ClintWebView, popup: ClintPopupWindow, uri: String, flags: PopupFlags) {
        val current = diagnosticRun() ?: return
        if (current.phase != MarkersRunPhase.RUNNING || !isCurrentView(current, view)) return
        val sourceId = tabIdForView(view) ?: return
        if (current.popupSources.size >= 64 || !reserveLogicalBytes(current, utf8Bytes(sourceId) + 30)) {
            current.dropped++
            addReason(current, "BUDGET_EXCEEDED")
            return
        }
        val requestId = requestAlias(current, popup)
        current.popupSources[popup] = sourceId
        current.popupFlags[popup] = flags
        current.popupCountBefore[popup] = activity.tabManager.tabs.size
        addNativeEvent(current, "GECKO", "NEW_SESSION", "SESSION_CREATED", view, critical = true, requestId = requestId,
            flags = JSONObject()
            .put("targetAlias", navigationAlias(current, uri) ?: JSONObject.NULL)
            .put("extensionsFirst", flags.extensionsFirst)
            .put("qualifyingRequestBlockerPresent", flags.qualifyingRequestBlockerPresent)
            .put("tabCountBefore", current.popupCountBefore[popup]))
        publish(current)
    }

    override fun onGeckoPopupPrompt(view: ClintWebView, prompt: GeckoSession.PromptDelegate.PopupPrompt) {
        val current = diagnosticRun() ?: return
        if (current.phase != MarkersRunPhase.RUNNING || !isCurrentView(current, view)) return
        addNativeEvent(current, "GECKO", "POPUP_PROMPT", "GECKO_PROMPT", view, critical = true,
            requestId = requestAlias(current, prompt),
            flags = JSONObject().put("targetAlias", navigationAlias(current, prompt.targetUri) ?: JSONObject.NULL)) {
            it.put("outcome", "ALLOW")
        }
        publish(current)
    }

    override fun onPageStarted(view: ClintWebView, url: String) {
        val current = diagnosticRun() ?: return
        if (current.phase != MarkersRunPhase.RUNNING || !isCurrentView(current, view)) return
        current.generation++
        current.documentEpoch++
        current.routeRevision++
        val retired = view.markersPortsSnapshot().filter { it !in current.retiredDocumentPorts }
        if (retired.size > MAX_UNIQUE_PORTS - current.retiredDocumentPorts.size) {
            current.bfcacheCoverageUnavailable = true
            addReason(current, "BFCACHE_READINESS_UNVERIFIED")
            requestStop("DOCUMENT_PORT_SCOPE_UNVERIFIED")
            return
        }
        if (retired.isNotEmpty()) {
            current.retiredDocumentPorts.addAll(retired)
            current.bfcacheCoverageUnavailable = true
            addReason(current, "BFCACHE_READINESS_UNVERIFIED")
        }
        stopViewPorts(current, view, "STALE_DOCUMENT")
        addReason(current, "STALE_DOCUMENT")
        addNativeEvent(current, "GECKO", "DOCUMENT_STARTED", "NEW_DOCUMENT_EPOCH", view, critical = true,
            flags = JSONObject().put("urlAlias", alias(current, "page", url) ?: JSONObject.NULL))
        advanceHandover(current)
        publish(current)
    }

    override fun onSessionDestroyed(view: ClintWebView) {
        val current = diagnosticRun() ?: return
        if (current.phase == MarkersRunPhase.RUNNING && isObservedTab(current, view)) requestStop("SESSION_DESTROYED")
    }

    fun onActiveTabChanged(tab: BrowserTab) {
        val current = diagnosticRun() ?: return
        if (current.phase != MarkersRunPhase.RUNNING) return
        if (tab.id == current.activeTabId) return
        val previousView = activity.tabManager.tabs.firstOrNull { it.id == current.activeTabId }?.webView
        previousView?.let { stopViewPorts(current, it, "TAB_DEACTIVATED") }
        val previousAlias = current.activeTabAlias
        val sourceId = current.relatedTabs[tab.id]
        val returningToSource = tab.id == current.sourceTabId && tab.id in current.tabAliases
        val sameContext = !tab.isIncognito && tab.profileId == current.profileId &&
            WebProfiles.profileOf(tab.webView) == current.profileId && !tab.isRefreshLinkTab &&
            !activity.tabManager.isGhostTab(tab)
        if ((sourceId != null && current.tabAliases.size <= 4 || returningToSource) && sameContext) {
            current.activeTabId = tab.id
            current.activeTabAlias = tabAlias(current, tab.id)
            sessionAlias(current, tab.webView.session)
            current.generation++
            current.routeRevision = 0
            current.mediaSeen.clear()
            observeMedia(current, tab)
            val creation = (current.events.length() - 1 downTo 0).firstNotNullOfOrNull { index ->
                current.events.optJSONObject(index)?.takeIf {
                    it.optString("type") == "TAB_CREATED" && it.optString("tabAlias") == current.activeTabAlias &&
                        it.optString("sessionAlias") == current.sessionAliases[tab.webView.session]
                }
            }
            addNativeEvent(current, "APP", "TAB_ACTIVATED", "RELATED_TAB_ACTIVATED", tab.webView, critical = true,
                requestId = creation?.opt("requestId") as? String,
                flags = JSONObject().put("sourceTabAlias", sourceId?.let { current.tabAliases[it] } ?: previousAlias)
                .put("profileMatches", true).put("incognito", false).put("openerRelation", tab.openerTabId == sourceId && sourceId != null)) { event ->
                creation?.let { event.put("relatedSeq", it.optLong("seq")) }
            }
            advanceHandover(current)
        } else {
            val reason = if (!sameContext) "PROFILE_CHANGED" else "UNRELATED_TAB"
            addNativeEvent(current, "APP", reason, reason, previousView, critical = true)
            requestStop(reason)
        }
        publish(current)
    }

    fun noteNewTabRequest(source: String, requestObject: Any? = null): Any? {
        val current = diagnosticRun() ?: return null
        if (current.phase != MarkersRunPhase.RUNNING || current.tabRequests.size >= 64) return null
        val tab = activity.tabManager.activeTab ?: return null
        if (tab.id != current.activeTabId) return null
        val token = requestObject ?: Any()
        if (!reserveLogicalBytes(current, utf8Bytes(tab.id) + utf8Bytes(source) + 16)) {
            addReason(current, "BUDGET_EXCEEDED")
            return null
        }
        current.tabRequests[token] = TabRequest(tab.id, source)
        addNativeEvent(current, if (source.startsWith("EXTENSION")) "EXTENSION" else "APP", "NEW_TAB_REQUEST", source, tab.webView,
            critical = true, requestId = requestAlias(current, token)) { event ->
            if (source.startsWith("EXTENSION")) event.getJSONObject("flags").put("sourceContext", "UI_CONTEXT_ONLY")
            event.put("outcome", "REQUESTED")
        }
        publish(current)
        return token
    }

    fun noteExtensionActionWindow(outcome: String = "REQUESTED") {
        val current = diagnosticRun() ?: return
        if (current.phase != MarkersRunPhase.RUNNING) return
        val tab = activity.tabManager.activeTab ?: return
        if (tab.id != current.activeTabId) return
        addNativeEvent(current, "EXTENSION", "EXTENSION_ACTION_WINDOW", "ACTION_WINDOW", tab.webView, critical = true) {
            it.put("outcome", outcome)
        }
        publish(current)
    }

    fun onTabCreated(
        tab: BrowserTab,
        sourceTabId: String?,
        countBefore: Int,
        countAfter: Int,
        popup: ClintPopupWindow? = null,
        requestObject: Any? = null
    ) {
        val current = diagnosticRun() ?: return
        if (current.phase != MarkersRunPhase.RUNNING) return
        val popupSource = popup?.let { current.popupSources.remove(it) }
        if (popup != null) {
            current.popupFlags.remove(popup)
            current.popupCountBefore.remove(popup)
        }
        val request = requestObject?.let { current.tabRequests.remove(it) }
        val provenSource = popupSource ?: request?.sourceTabId
        if (provenSource == null || provenSource !in current.tabAliases ||
            tab.isIncognito || tab.profileId != current.profileId) return
        val actualSource = provenSource ?: sourceTabId
        val requestId = popup?.let { requestAlias(current, it) } ?: requestObject?.takeIf { request != null }?.let { requestAlias(current, it) }
        val relatedSource = provenSource?.takeIf {
            it in current.tabAliases && !tab.isIncognito && tab.profileId == current.profileId && current.tabAliases.size < 4
        }
        val related = relatedSource != null
        if (relatedSource != null) {
            current.relatedTabs[tab.id] = relatedSource
            tabAlias(current, tab.id)
        }
        if (!related) return
        addNativeEvent(current, if (request?.source?.startsWith("EXTENSION") == true) "EXTENSION" else "APP",
            "TAB_CREATED", "TAB_CREATED", tab.webView, critical = true, requestId = requestId, flags = JSONObject()
            .put("sourceTabAlias", actualSource?.let { current.tabAliases[it] } ?: JSONObject.NULL)
            .put("targetTabAlias", if (related) tabAlias(current, tab.id) else JSONObject.NULL)
            .put("tabCountBefore", countBefore)
            .put("tabCountAfter", countAfter)
            .put("profileMatches", tab.profileId == current.profileId)
            .put("incognito", tab.isIncognito)
            .put("openerRelation", actualSource != null && tab.openerTabId == actualSource)
            .put("sameGroup", activity.tabManager.tabs.firstOrNull { it.id == actualSource }?.let { it.groupId == tab.groupId } ?: JSONObject.NULL)
            .put("sourceContext", if (request?.source?.startsWith("EXTENSION") == true) "UI_CONTEXT_ONLY" else "OBSERVED_REQUEST")
            .put("targetAlias", navigationAlias(current, popup?.url) ?: JSONObject.NULL)
            .put("source", request?.source ?: if (popup != null) "WEB_POPUP" else "APP")) { event ->
            if (requestId != null) event.put("correlation", "DIRECT")
        }
        publish(current)
    }

    fun onPopupDecision(
        sourceTabId: String?,
        popup: ClintPopupWindow,
        allow: Boolean,
        sameOrigin: Boolean,
        decisionStyle: String,
        userDecision: Boolean
    ) {
        val current = diagnosticRun() ?: return
        if (current.phase != MarkersRunPhase.RUNNING) return
        val source = current.popupSources[popup] ?: return
        val actualPopupFlags = current.popupFlags[popup]
        addNativeEvent(current, "APP", "POPUP_DECISION", when {
            userDecision && allow -> "USER_ALLOW"
            userDecision -> "USER_DENY"
            popup.skipPrompt -> "SKIP_PROMPT"
            sameOrigin -> "SAME_ORIGIN"
            else -> "APP_DECISION"
        }, activity.tabManager.tabs.firstOrNull { it.id == source }?.webView, critical = true,
            requestId = requestAlias(current, popup), flags = JSONObject()
            .put("sameOrigin", sameOrigin)
            .put("skipPrompt", popup.skipPrompt)
            .put("extensionsFirst", actualPopupFlags?.extensionsFirst ?: activity.prefs.getBoolean("popup_extensions_first", true))
            .put("qualifyingRequestBlockerPresent", actualPopupFlags?.qualifyingRequestBlockerPresent ?: false)
            .put("decisionStyle", decisionStyle)
            .put("userDecision", userDecision)
            .put("sourceTabAlias", current.tabAliases[source] ?: JSONObject.NULL)
            .put("activeTabFallback", sourceTabId == null || activity.tabManager.tabs.none { it.id == sourceTabId })
            .put("tabCountBefore", current.popupCountBefore[popup] ?: activity.tabManager.tabs.size)
            .put("tabCountAfter", activity.tabManager.tabs.size)) { event ->
            event.put("outcome", if (!allow) "DENIED" else if (userDecision) "USER_ALLOW" else "AUTO_ALLOW")
        }
        current.popupFlags.remove(popup)
        publish(current)
    }

    fun recordPopupOutcome(sourceTabId: String?, popup: ClintPopupWindow, outcome: String, reason: String? = null) {
        val current = diagnosticRun() ?: return
        if (current.phase != MarkersRunPhase.RUNNING) return
        val establishedSource = current.popupSources[popup] ?: return
        val source = current.tabAliases[establishedSource]
        addNativeEvent(current, if (outcome == "SESSION_FAILED") "GECKO" else "APP", outcome, reason ?: outcome, null,
            critical = true, requestId = requestAlias(current, popup), flags = JSONObject().put("sourceTabAlias", source ?: JSONObject.NULL)
            .put("targetTabAlias", JSONObject.NULL).put("tabCountBefore", current.popupCountBefore.remove(popup) ?: activity.tabManager.tabs.size)
            .put("tabCountAfter", activity.tabManager.tabs.size).put("profileMatches", JSONObject.NULL).put("openerRelation", false)
            .put("activeTabFallback", sourceTabId == null)) { it.put("outcome", outcome) }
        current.popupSources.remove(popup)
        current.popupFlags.remove(popup)
        publish(current)
    }

    override fun isObserving(view: ClintWebView): Boolean =
        diagnosticRun()?.let { it.phase == MarkersRunPhase.RUNNING && isCurrentView(it, view) } == true

    override fun onLocationChanged(view: ClintWebView, url: String, hasUserGesture: Boolean) {
        val current = diagnosticRun() ?: return
        if (!isObserving(view)) return
        val destination = navigationAlias(current, url)
        addNativeEvent(current, "GECKO", "LOCATION_CHANGED", "GECKO_LOCATION_CALLBACK", view, critical = true,
            flags = JSONObject().put("pageKey", alias(current, "page", url) ?: JSONObject.NULL)
                .put("targetAlias", destination ?: JSONObject.NULL).put("hasUserGesture", hasUserGesture)) {
            it.put("correlation", if (destination == null) "UNAVAILABLE" else "UNMATCHED")
        }
    }

    fun isTrackingPopup(popup: ClintPopupWindow): Boolean =
        diagnosticRun()?.let { it.phase == MarkersRunPhase.RUNNING && it.popupSources.containsKey(popup) } == true

    private fun observeMedia(current: Run, tab: BrowserTab) {
        current.mediaJob?.cancel()
        current.mediaJob = activity.lifecycleScope.launch {
            var initial = true
            val updates = markersSafely { MediaCaptureStore.observe(tab.id) }
            if (updates == null) {
                current.unknownLoss++
                addReason(current, "UNKNOWN_LOSS")
                return@launch
            }
            updates.collect { items ->
                val processed = markersSafely {
                    if (run === current && current.phase == MarkersRunPhase.RUNNING && isCurrentView(current, tab.webView)) {
                        recordMediaSnapshot(current, tab, items, initial)
                        initial = false
                    }
                    true
                }
                if (processed != true) {
                    current.unknownLoss++
                    addReason(current, "UNKNOWN_LOSS")
                    throw CancellationException("Markers media collector stopped")
                }
            }
        }
    }

    private fun recordMediaSnapshot(current: Run, tab: BrowserTab, items: List<com.jhaiian.clint.mediacapture.DetectedMedia>, initial: Boolean) {
        if (items.size > 200) {
            current.mediaSnapshotOmissionMax = maxOf(current.mediaSnapshotOmissionMax, items.size - 200)
            addReason(current, "MEDIA_SNAPSHOT_LIMIT")
        }
        val page = MediaCaptureStore.pageUrlFor(tab.id)
        for (media in items.take(200)) {
            val resource = alias(current, "resource", media.url)
            if (resource == null) {
                addReason(current, "MEDIA_RESOURCE_ALIAS_UNAVAILABLE")
                continue
            }
            val pageKey = alias(current, "page", media.pageUrl)
            val key = "${pageKey.orEmpty()}:$resource"
            if (key in current.mediaSeen) continue
            if (current.mediaSeen.size >= 500) {
                current.mediaIndexLimited = true
                addReason(current, "MEDIA_INDEX_LIMIT")
                break
            }
            val variant = media.format.equals("HLS", true) && media.groupUrl != null && media.groupUrl != media.url
            val evidence = addNativeEvent(current, "MEDIA", "MEDIA_SIGNAL",
                if (initial) "STORE_SNAPSHOT" else "STORE_UPDATE", tab.webView,
                flags = JSONObject().put("resourceAlias", resource).put("pageKey", pageKey ?: JSONObject.NULL)
                    .put("documentProvenance", "UNKNOWN").put("currentPageMatches", page != null && page == media.pageUrl)
                    .put("resourceKind", if (variant) "HLS_VARIANT" else "UNCLASSIFIED")
                    .put("masterAlias", if (variant) alias(current, "resource", media.groupUrl) ?: JSONObject.NULL else JSONObject.NULL),
                additionalBytes = utf8Bytes(key) + Long.SIZE_BYTES)
            if (!evidence.has("seq")) {
                addReason(current, "MEDIA_BUDGET_REJECTED")
                break
            }
            current.mediaSeen[key] = current.eventSeq
            addReason(current, "MEDIA_DOCUMENT_UNKNOWN")
        }
    }

    override fun onMediaSignal(view: ClintWebView, message: JSONObject) {
        val current = diagnosticRun() ?: return
        if (current.phase != MarkersRunPhase.RUNNING || !isCurrentView(current, view)) return
        val count = (message.optJSONArray("items")?.length() ?: 0).coerceAtMost(200)
        if (count == 0) return
        addNativeEvent(current, "MEDIA", "MEDIA_SIGNAL", "DETECTED_MEDIA_CALLBACK", view,
            flags = JSONObject().put("reportedItems", count))
        publish(current)
    }

    fun recordMpvHandoff(view: ClintWebView, url: String, media: com.jhaiian.clint.mediacapture.DetectedMedia) {
        val current = diagnosticRun() ?: return
        if (current.phase != MarkersRunPhase.RUNNING || !isCurrentView(current, view)) return
        val group = media.groupUrl
        val kind = when {
            !media.format.equals("HLS", true) -> "MEDIA_RESOURCE"
            group == null || group == media.url -> "HLS_PLAYLIST_UNCLASSIFIED"
            url == group -> "HLS_MASTER_FROM_VARIANT"
            else -> "HLS_VARIANT"
        }
        addNativeEvent(current, "MPV", "MPV_HANDOFF", "HANDOFF_REQUESTED", view, critical = true,
            flags = JSONObject().put("resourceAlias", alias(current, "resource", url) ?: JSONObject.NULL)
            .put("resourceKind", kind).put("masterAlias", if (group != media.url) alias(current, "resource", group) ?: JSONObject.NULL else JSONObject.NULL)
            .put("mediaEvidenceSeq", if (url == media.url) {
                val key = "${alias(current, "page", media.pageUrl).orEmpty()}:${alias(current, "resource", url).orEmpty()}"
                current.mediaSeen[key] ?: JSONObject.NULL
            } else JSONObject.NULL)) { it.put("outcome", "HANDOFF_REQUESTED") }
        publish(current)
    }

    private var pressTraceRun: String? = null
    private var pressTraceCount = 0

    /** Press trace from the content script (shapes, timings and reason codes only), size- and count-limited. */
    fun onPressTrace(view: ClintWebView, part: String, data: JSONObject) {
        val current = diagnosticRun() ?: return
        if (current.phase != MarkersRunPhase.RUNNING || !isCurrentView(current, view)) return
        if (part != "timeline" && part != "stack" && part != "tree") return
        if (pressTraceRun != current.id) {
            pressTraceRun = current.id
            pressTraceCount = 0
        }
        if (pressTraceCount >= 24 || data.toString().length > 7500) return
        pressTraceCount++
        addNativeEvent(current, "GECKO", "PRESS_TRACE", part, view, critical = false,
            flags = JSONObject().put("data", data))
        publish(current)
    }

    override fun onMenuDecision(view: ClintWebView, stage: String, reason: String, hitType: String, urlShape: String) {
        val current = diagnosticRun() ?: return
        if (current.phase != MarkersRunPhase.RUNNING || !isCurrentView(current, view)) return
        addNativeEvent(current, "GECKO", "MENU_DECISION", reason.take(80), view, critical = true,
            flags = JSONObject().put("stage", stage).put("hitType", hitType).put("urlShape", urlShape.take(120)))
        publish(current)
    }

    private fun registerPort(view: ClintWebView, port: WebExtension.Port) {
        val current = diagnosticRun() ?: return
        if (current.phase != MarkersRunPhase.RUNNING || !isCurrentView(current, view) || !isTrustedPort(view, port)) return
        val existing = current.ports[port]
        if (port in current.retiredDocumentPorts) return
        if (existing?.active == true || existing?.generation == current.generation) return
        if (current.stoppingPorts.isNotEmpty()) return
        if (current.documentAliasCounter >= MAX_UNIQUE_PORTS) {
            addReason(current, "BUDGET_EXCEEDED")
            return
        }
        if (existing != null && !existing.summaryReceived) return
        if (existing == null && current.ports.size >= MAX_UNIQUE_PORTS) {
            current.rejected++
            addReason(current, "BUDGET_EXCEEDED")
            return
        }
        val active = current.ports.values.filter { it.active }
        if (active.size + current.stoppingPorts.size >= MAX_ACTIVE_PORTS) {
            if (current.stoppingPorts.isNotEmpty()) {
                if (port.sender.isTopLevel) current.pendingPriorityPort = port
                return
            }
            val replaceable = active.lastOrNull { !it.topLevel }
            val newTop = runCatching { port.sender.isTopLevel }.getOrDefault(false)
            if (replaceable == null || !newTop) {
                current.rejected++
                current.unknownFrames++
                addReason(current, "FRAME_ACCESS_UNAVAILABLE")
                return
            }
            postCommand(replaceable, current, "markersStop", current.generation, "PORT_PRIORITY")
            replaceable.active = false
            current.cleanupUnknownPorts += replaceable.port
            current.stoppingPorts += replaceable.port
            current.pendingPriorityPort = port
            advanceHandover(current)
            return
        }
        val top = runCatching { port.sender.isTopLevel }.getOrDefault(false)
        val alias = "P${++current.portAliasCounter}"
        val sessionAlias = current.sessionAliases.getOrPut(view.session) { "S${++current.sessionAliasCounter}" }
        val perPortCredits = if (existing != null) (existing.grantedNodes - existing.nodesUsed).coerceAtLeast(0)
            else minOf(if (top) 5_000 else 1_000, current.globalNodeCreditsRemaining)
        val state = PortState(
            port = port,
            alias = alias,
            topLevel = top,
            tabAlias = current.activeTabAlias,
            sessionAlias = sessionAlias,
            generation = current.generation,
            routeRevision = current.routeRevision
        )
        state.grantedNodes = perPortCredits
        if (existing == null) current.globalNodeCreditsRemaining -= perPortCredits
        current.ports[port] = state
        sendStart(current, view, state, sessionAlias)
    }

    private fun resumeActivePorts(current: Run) {
        val view = activeView(current) ?: return
        view.markersPortsSnapshot().sortedByDescending { it.sender.isTopLevel }.forEach { registerPort(view, it) }
    }

    private fun advanceHandover(current: Run) {
        if (run !== current || current.phase != MarkersRunPhase.RUNNING) return
        if (current.stoppingPorts.isNotEmpty()) {
            if (current.handover == null) {
                val timeout = Runnable {
                    if (run === current && current.phase == MarkersRunPhase.RUNNING && current.stoppingPorts.isNotEmpty()) {
                        current.unknownLoss++
                        addReason(current, "UNKNOWN_LOSS")
                        requestStop("HANDOVER_UNCONFIRMED")
                    }
                }
                current.handover = timeout
                main.postDelayed(timeout, STOP_ACK_MS)
            }
            return
        }
        current.handover?.let(main::removeCallbacks)
        current.handover = null
        if (current.pendingPriorityPort != null) resumePriorityPort(current) else resumeActivePorts(current)
    }

    private fun resumePriorityPort(current: Run) {
        val port = current.pendingPriorityPort ?: return
        val view = activeView(current) ?: return
        current.pendingPriorityPort = null
        if (port in view.markersPortsSnapshot()) registerPort(view, port)
    }

    private fun sendStart(current: Run, view: ClintWebView, entry: PortState, sessionAlias: String) {
        val remaining = (current.deadlineElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        if (remaining == 0L) return requestStop("DEADLINE")
        val budgets = JSONObject()
            .put("events", (MAX_EVENTS - current.eventSeq).coerceAtLeast(0))
            .put("ordinaryEvents", (MAX_ORDINARY_EVENTS - current.ordinaryEvents).coerceAtLeast(0))
            .put("criticalEvents", (MAX_EVENTS - MAX_ORDINARY_EVENTS - current.criticalEvents).coerceAtLeast(0))
            .put("candidates", (MAX_CANDIDATES - current.candidatesCount).coerceAtLeast(0))
            .put("occurrences", (MAX_OCCURRENCES - current.occurrencesCount).coerceAtLeast(0))
            .put("nodes", entry.grantedNodes)
            .put("shadowRoots", 8)
            .put("pendingRoots", 64)
        val documentAlias = "D${++current.documentAliasCounter}"
        val frameAlias = "F${++current.frameAliasCounter}"
        entry.documentAlias = documentAlias
        entry.frameAlias = frameAlias
        entry.documentToken = java.util.UUID.randomUUID().toString()
        val message = JSONObject()
            .put("nativeApp", ClintGecko.CONTENT_APP)
            .put("k", "markersStart")
            .put("scope", "ACTIVE_TAB")
            .put("runId", current.id)
            .put("generation", current.generation)
            .put("routeRevision", current.routeRevision)
            .put("documentEpoch", current.documentEpoch)
            .put("remainingMs", remaining)
            .put("sessionAlias", sessionAlias)
            .put("tabAlias", current.activeTabAlias)
            .put("documentAlias", documentAlias)
            .put("documentToken", entry.documentToken)
            .put("frameAlias", frameAlias)
            .put("budgets", budgets)
        runCatching { view.sendMarkersMessage(entry.port, message) }
            .onFailure { current.rejected++; entry.active = false; current.unknownLoss++ }
    }

    private fun acceptHello(current: Run, entry: PortState, message: JSONObject) {
        val token = message.optString("documentToken")
        if (token != entry.documentToken || message.optJSONObject("capabilities") == null ||
            message.opt("isTop") != entry.topLevel || message.optInt("routeRevision", -1) != entry.routeRevision ||
            message.optString("documentAlias") != entry.documentAlias || message.optString("frameAlias") != entry.frameAlias) {
            current.rejected++
            addReason(current, "INVALID_MESSAGE")
            return
        }
        if (entry.hello || token in current.seenDocumentTokens) {
            current.duplicates++
            return
        }
        if (current.seenDocumentTokens.size >= MAX_UNIQUE_PORTS) {
            current.rejected++
            addReason(current, "BUDGET_EXCEEDED")
            return
        }
        entry.hello = true
        entry.documentToken = token
        current.seenDocumentTokens += token
        val fixtures = message.optJSONArray("fixtures") ?: JSONArray()
        val fixtureBytes = fixtures.toString().toByteArray(StandardCharsets.UTF_8).size
        if (fixtures.length() > 32 || fixtureBytes > 8 * 1024) {
            current.truncated += fixtures.length()
            addReason(current, "EXPORT_TRUNCATED")
        } else if (entry.topLevel && current.fixtures.length() == 0) {
            for (i in 0 until fixtures.length()) {
                val fixture = fixtures.optJSONObject(i) ?: continue
                val id = fixture.optString("id")
                val module = fixture.optString("module")
                if (module !in MODULES || !id.matches(Regex("T[0-9]{2}-[a-z-]{1,40}"))) continue
                val expected = safeFixtureValue(fixture.opt("expected")) ?: continue
                val actual = safeFixtureValue(fixture.opt("actual")) ?: continue
                val safe = JSONObject()
                    .put("id", id)
                    .put("module", module)
                    .put("expected", expected)
                    .put("actual", actual)
                    .put("result", when {
                        expected == "LIVE_ACCESS_NOT_TESTED" || expected == "UNOBSERVED_WITHOUT_PATCH" -> "NOT_TESTED"
                        expected == actual -> "MATCH"
                        else -> "MISMATCH"
                    })
                    .put("status", "FIXTURE_ONLY")
                appendFixture(current, safe, reservedCases = 4, reservedBytes = 1024)
            }
        }
        val flags = message.optJSONObject("capabilities") ?: JSONObject()
        entry.domAvailable = flags.optBoolean("navigationDiagnostics")
        addNativeEvent(current, "DOM", "HELLO", if (entry.domAvailable) "CONTENT_READY" else "NO_HELLO", null, entry, critical = true)
    }

    private fun acceptBatch(current: Run, entry: PortState, message: JSONObject, encodedBytes: Int) {
        if (!entry.hello || message.optString("documentToken") != entry.documentToken) {
            current.rejected++
            addReason(current, "STALE_DOCUMENT")
            sendAck(entry.port, current, message.optLong("batchSeq"), false, "STALE_DOCUMENT")
            return
        }
        val route = exactInteger(message.opt("routeRevision"), 0..Int.MAX_VALUE) ?: return
        val batchSeq = exactInteger(message.opt("batchSeq"), 1..MAX_EVENTS)?.toLong() ?: return
        val sourceSeq = exactInteger(message.opt("sourceSeq"), 1..MAX_EVENTS)?.toLong() ?: return
        val records = message.optJSONArray("records")
        if (message.opt("batchSeq") !is Number || message.opt("sourceSeq") !is Number ||
            message.opt("routeRevision") !is Number || batchSeq !in 1L..MAX_EVENTS.toLong() ||
            sourceSeq !in 1L..MAX_EVENTS.toLong() || records == null || records.length() !in 1..32 || encodedBytes > MAX_PORT_BYTES) {
            current.rejected++
            addReason(current, "INVALID_MESSAGE")
            sendAck(entry.port, current, batchSeq, false, "INVALID_MESSAGE")
            return
        }
        if (batchSeq <= entry.lastReceivedBatchSeq.toLong()) {
            current.duplicates++
            sendAck(entry.port, current, batchSeq, true, "DUPLICATE")
            return
        }
        if (sourceSeq < batchSeq || sourceSeq <= entry.lastReceivedSourceSeq.toLong()) {
            current.rejected++
            addReason(current, "INVALID_MESSAGE")
            return
        }
        if (batchSeq != entry.lastReceivedBatchSeq.toLong() + 1) {
            current.sequenceGaps++
            addReason(current, "SEQUENCE_GAP")
        }
        entry.lastReceivedBatchSeq = batchSeq.toInt()
        entry.lastReceivedSourceSeq = sourceSeq.toInt()
        if (route < entry.routeRevision || route.toLong() > entry.routeRevision.toLong() + MAX_EVENTS) {
            current.rejected++
            addReason(current, "STALE_ROUTE")
            sendAck(entry.port, current, batchSeq, false, "STALE_ROUTE")
            return
        }
        if (route > entry.routeRevision) {
            entry.routeRevision = route
            if (entry.topLevel) current.routeRevision = maxOf(current.routeRevision, route)
        }
        val now = SystemClock.elapsedRealtime()
        while (entry.lastBatchTimes.isNotEmpty() && now - entry.lastBatchTimes.peekFirst() >= 1_000L) entry.lastBatchTimes.removeFirst()
        if (entry.lastBatchTimes.size >= 4) {
            current.dropped += records.length()
            current.budgetHits++
            sendAck(entry.port, current, batchSeq, false, "BUDGET_EXCEEDED")
            return
        }
        entry.lastBatchTimes.addLast(now)
        if (sourceSeq <= entry.lastSourceSeq || sourceSeq > MAX_EVENTS) {
            current.rejected++
            sendAck(entry.port, current, batchSeq, false, "INVALID_MESSAGE")
            return
        }
        current.batchCount++
        current.batchBytes += encodedBytes
        for (i in 0 until records.length()) {
            val record = records.optJSONObject(i)
            if (record == null) {
                current.rejected++
                addReason(current, "INVALID_MESSAGE")
                continue
            }
            val type = record.optString("type")
            val recordSeq = exactInteger(record.opt("sourceSeq"), 1..MAX_EVENTS)?.toLong() ?: -1L
            val recordRoute = exactInteger(record.opt("routeRevision"), 0..Int.MAX_VALUE) ?: -1
            if (type !in ALLOWED_DOM_TYPES || recordSeq <= entry.lastSourceSeq || recordSeq > sourceSeq ||
                recordRoute != route || (record.opt("sourceMonoMs") as? Number)?.toDouble()?.let { it.isFinite() && it >= 0 } != true) {
                current.rejected++
                addReason(current, if (recordRoute != route) "STALE_ROUTE" else "INVALID_MESSAGE")
                continue
            }
            if (recordSeq > entry.lastSourceSeq + 1) {
                current.sequenceGaps += (recordSeq - entry.lastSourceSeq - 1).toInt()
                addReason(current, "SEQUENCE_GAP")
            }
            entry.lastSourceSeq = recordSeq
            val reason = safeCode(record.optString("reason"))
            addReason(current, reason)
            val critical = type in CRITICAL_TYPES || type in setOf("ROUTE_CHANGE", "PAGEHIDE", "PAGESHOW")
            if (type == "FRAME_STATUS" && record.optString("status") != "AVAILABLE") current.unknownFrames++
            val flags = safeFlags(record.optJSONObject("flags"))
            if (type == "ACTIVATION") {
                navigationAlias(current, record.opt("navigationTarget") as? String)?.let { flags.put("targetAlias", it) }
            }
            addNativeEvent(current, "DOM", type, reason, null, entry, critical,
                sourceSeq = recordSeq,
                sourceMonoMs = record.optDouble("sourceMonoMs", Double.NaN).takeIf { it.isFinite() },
                flags = flags)
        }
        val nodesVisited = message.optLong("nodesVisitedDelta", 0L)
        val remaining = (entry.grantedNodes - entry.nodesUsed).toLong()
        if (nodesVisited !in 0..remaining) {
            current.rejected++
            addReason(current, "BUDGET_EXCEEDED")
        }
        val nodes = nodesVisited.coerceIn(0, remaining)
        current.nodesVisited += nodes
        entry.nodesUsed += nodes.toInt()
        val slices = message.optLong("slicesDelta", 0).coerceIn(0, 5_001 - entry.slicesUsed)
        current.slices += slices
        entry.slicesUsed += slices
        updatePeakMetrics(current, message)
        sendAck(entry.port, current, batchSeq, true, "ACCEPTED")
    }

    private fun acceptSummary(current: Run, entry: PortState, message: JSONObject, finalStop: Boolean) {
        fun invalid() {
            current.rejected++
            current.invalidSummaries++
            addReason(current, "INVALID_MESSAGE")
        }
        val domReady = message.opt("domReady") as? Boolean ?: return invalid()
        if (message.opt("documentToken") != entry.documentToken || entry.documentToken == null ||
            entry.summaryReceived || message.opt("stopped") != true || entry.hello && domReady != entry.domAvailable) return invalid()
        val reason = message.opt("reason") as? String ?: return invalid()
        if (reason !in SUMMARY_REASONS) return invalid()
        // The token and stopped flag identify a cleanup claim. The payload must also be
        // internally consistent before that claim can release a handover or reclaim credit.
        fun number(field: String, range: IntRange) = exactInteger(message.opt(field), range)
        val maxRoute = (entry.routeRevision.toLong() + MAX_EVENTS).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        number("routeRevision", entry.routeRevision..maxRoute) ?: return invalid()
        val produced = number("lastProducedSeq", 0..MAX_EVENTS) ?: return invalid()
        val sent = number("lastSentSeq", entry.lastReceivedSourceSeq..produced) ?: return invalid()
        val sentBatch = number("lastSentBatchSeq", entry.lastReceivedBatchSeq..sent) ?: return invalid()
        val pendingDelivery = number("inFlightRecords", 0..32) ?: return invalid()
        if ((sent == 0) != (sentBatch == 0) || pendingDelivery > sent ||
            (sentBatch > entry.lastReceivedBatchSeq && pendingDelivery == 0)) return invalid()
        val nodes = number("nodesVisited", entry.nodesUsed..entry.grantedNodes) ?: return invalid()
        val slices = number("slices", entry.slicesUsed.toInt()..5001) ?: return invalid()
        val dropped = number("dropped", 0..1_000_000) ?: return invalid()
        val rejected = number("rejected", 0..1_000_000) ?: return invalid()
        val duplicates = number("duplicates", 0..1_000_000) ?: return invalid()
        val truncated = number("truncated", 0..1_000_000) ?: return invalid()
        val unknown = number("unknownLoss", 0..1_000_000) ?: return invalid()
        val budgetHits = number("budgetHits", 0..100_000) ?: return invalid()
        val queueRecords = number("queueHighWaterRecords", 0..64) ?: return invalid()
        val queueBytes = number("queueHighWaterBytes", 0..16_384) ?: return invalid()
        val maxSlice = (message.opt("maxSliceMs") as? Number)?.toDouble()
            ?.takeIf { it.isFinite() && it in 0.0..DURATION_MS.toDouble() } ?: return invalid()
        if (nodes > 0 && slices == 0 || (queueRecords == 0) != (queueBytes == 0)) return invalid()
        entry.summaryReceived = true
        entry.active = false
        current.cleanupUnknownPorts.remove(entry.port)
        current.stoppingPorts.remove(entry.port)
        if (sentBatch > entry.lastReceivedBatchSeq) current.unconfirmedDelivery += pendingDelivery
        if (sent > entry.lastReceivedSourceSeq) {
            current.sequenceGaps += sent - entry.lastReceivedSourceSeq
            addReason(current, "SEQUENCE_GAP")
        }
        current.dropped += dropped
        current.rejected += rejected
        current.duplicates += duplicates
        current.truncated += truncated
        current.unknownLoss += unknown
        current.nodesVisited += nodes - entry.nodesUsed
        entry.nodesUsed = nodes
        current.slices += slices - entry.slicesUsed
        current.budgetHits += budgetHits
        current.maxSliceMs = maxOf(current.maxSliceMs, maxSlice)
        current.queueHighWater = maxOf(current.queueHighWater, queueRecords.toLong())
        current.queueHighWaterBytes = maxOf(current.queueHighWaterBytes, queueBytes.toLong())
        if (reason == "PAGEHIDE" || reason == "PAGEHIDE_BFCACHE") {
            if (reason == "PAGEHIDE_BFCACHE") {
                current.bfcacheCoverageUnavailable = true
                addReason(current, "BFCACHE_READINESS_UNVERIFIED")
            }
            if (entry.port !in current.retiredDocumentPorts && current.retiredDocumentPorts.size >= MAX_UNIQUE_PORTS) {
                if (current.phase == MarkersRunPhase.RUNNING) requestStop("DOCUMENT_PORT_SCOPE_UNVERIFIED")
            } else current.retiredDocumentPorts += entry.port
        }
        val timer = current.stopAckTimer
        if (finalStop && !current.pipelineStopPending &&
            current.expectedStopPorts.all { current.ports[it]?.summaryReceived == true } && timer != null) {
            main.removeCallbacks(timer)
            current.cleanupConfirmed = current.cleanupUnknownPorts.isEmpty()
            finishRun(current)
        }
        if (!finalStop && current.phase == MarkersRunPhase.RUNNING) {
            advanceHandover(current)
        }
    }

    private fun updatePeakMetrics(current: Run, message: JSONObject) {
        val time = message.optDouble("maxSliceMs", 0.0)
        if (time.isFinite()) current.maxSliceMs = maxOf(current.maxSliceMs, time.coerceIn(0.0, DURATION_MS.toDouble()))
        current.queueHighWater = maxOf(current.queueHighWater, message.optLong("queueHighWaterRecords").coerceIn(0, 64))
        current.queueHighWaterBytes = maxOf(current.queueHighWaterBytes, message.optLong("queueHighWaterBytes").coerceIn(0, 16_384))
    }

    private fun addNativeEvent(
        current: Run,
        source: String,
        type: String,
        reason: String?,
        view: ClintWebView?,
        port: PortState? = null,
        critical: Boolean = type in CRITICAL_TYPES,
        candidateId: String? = null,
        occurrenceId: String? = null,
        requestId: String? = null,
        sourceSeq: Long? = null,
        sourceMonoMs: Double? = null,
        flags: JSONObject = JSONObject(),
        additionalBytes: Int = 0,
        complete: (JSONObject) -> Unit = {}
    ): JSONObject {
        current.eventAttempts++
        if (current.phase == MarkersRunPhase.STOPPING && type !in setOf("RUN_STARTED", "LIFECYCLE")) {
            current.rejected++
            return JSONObject()
        }
        if (current.eventSeq >= MAX_EVENTS || (!critical && current.ordinaryEvents >= MAX_ORDINARY_EVENTS)) {
            current.dropped++
            current.budgetHits++
            return JSONObject()
        }
        val event = JSONObject()
            .put("seq", current.eventSeq + 1)
            .put("sourceSeq", sourceSeq ?: JSONObject.NULL)
            .put("sourceMonoMs", sourceMonoMs ?: JSONObject.NULL)
            .put("elapsedMs", (SystemClock.elapsedRealtime() - current.startElapsedMs).coerceAtLeast(0L))
            .put("source", source)
            .put("type", type)
            .put("sessionAlias", port?.sessionAlias ?: view?.let { sessionAlias(current, it.session) } ?: JSONObject.NULL)
            .put("tabAlias", port?.tabAlias ?: if (view == null) current.activeTabAlias else tabIdForView(view)?.let { current.tabAliases[it] } ?: JSONObject.NULL)
            .put("documentAlias", port?.documentAlias ?: JSONObject.NULL)
            .put("frameAlias", port?.frameAlias ?: JSONObject.NULL)
            .put("portAlias", port?.alias ?: JSONObject.NULL)
            .put("generation", current.generation)
            .put("routeRevision", port?.routeRevision ?: current.routeRevision)
            .put("candidateId", candidateId ?: JSONObject.NULL)
            .put("occurrenceId", occurrenceId ?: JSONObject.NULL)
            .put("requestId", requestId ?: JSONObject.NULL)
            .put("correlation", "UNAVAILABLE")
            .put("reason", reason ?: JSONObject.NULL)
            .put("flags", flags)
            .put("outcome", JSONObject.NULL)
        complete(event)
        val bytes = utf8Bytes(event.toString()) + 2 + additionalBytes
        if (!reserveLogicalBytes(current, bytes)) {
            current.dropped++
            current.budgetHits++
            return JSONObject()
        }
        current.events.put(event)
        current.eventSeq++
        current.eventCritical.add(critical)
        if (critical) current.criticalEvents++ else current.ordinaryEvents++
        return event
    }

    private fun reserveLogicalBytes(current: Run, bytes: Int): Boolean {
        if (!fitsBudget(MAX_LOGICAL_BYTES - SUMMARY_RESERVE_BYTES - current.logicalBytes, bytes)) return false
        current.logicalBytes += bytes
        return true
    }

    private fun utf8Bytes(value: String): Int = value.toByteArray(StandardCharsets.UTF_8).size

    private fun sendAck(port: WebExtension.Port, current: Run, batchSeq: Long, accepted: Boolean, reason: String) {
        runCatching {
            port.postMessage(JSONObject()
                .put("nativeApp", ClintGecko.CONTENT_APP)
                .put("k", "markersAck")
                .put("runId", current.id)
                .put("generation", current.generation)
                .put("documentToken", current.ports[port]?.documentToken ?: JSONObject.NULL)
                .put("budgets", JSONObject()
                    .put("events", (MAX_EVENTS - current.eventSeq).coerceAtLeast(0))
                    .put("ordinaryEvents", (MAX_ORDINARY_EVENTS - current.ordinaryEvents).coerceAtLeast(0))
                    .put("candidates", (MAX_CANDIDATES - current.candidatesCount).coerceAtLeast(0))
                    .put("occurrences", (MAX_OCCURRENCES - current.occurrencesCount).coerceAtLeast(0)))
                .put("batchSeq", batchSeq)
                .put("accepted", accepted)
                .put("reason", reason))
        }.onFailure { current.unknownLoss++ }
    }

    private fun postCommand(entry: PortState, current: Run, kind: String, generation: Int, reason: String) {
        runCatching {
            entry.port.postMessage(JSONObject()
                .put("nativeApp", ClintGecko.CONTENT_APP)
                .put("k", kind)
                .put("runId", current.id)
                .put("generation", generation)
                .put("documentToken", entry.documentToken ?: JSONObject.NULL)
                .put("reason", reason))
        }.onFailure { current.unknownLoss++ }
    }

    private fun finishRun(current: Run) {
        if (run !== current || current.phase == MarkersRunPhase.FINISHED) return
        current.phase = MarkersRunPhase.FINISHED
        current.cleanupConfirmed = current.cleanupConfirmed ?: current.ports.values.filter { it.active || it.hello }.all { it.summaryReceived }
        if (current.ports.values.any { !it.hello }) addReason(current, "NO_HELLO")
        if (current.unknownLoss > 0) addReason(current, "UNKNOWN_LOSS")
        if (!current.fixtureMode) {
            addReason(current, "SAME_URL_SPA_UNOBSERVED")
            addNativeFixtures(current)
            correlateNavigation(current)
        }
        val report = buildReport(current)
        val json = fitReport(report, current)
        activity.videoMarkers.finishLab(current.id)
        current.phase = MarkersRunPhase.FINISHED
        run = null
        main.removeCallbacks(tickRunnable)
        current.stopAckTimer?.let(main::removeCallbacks)
        uiState = MarkersLabUiState(
            phase = MarkersRunPhase.FINISHED,
            runId = current.id,
            remainingMs = 0L,
            candidateCount = current.pipelineKeys.size,
            eventCount = current.eventSeq.toInt(),
            reportJson = json,
            stopReason = current.stopReason,
            cleanupConfirmed = current.cleanupConfirmed
        )
    }

    private fun target(event: JSONObject): String? =
        boundedToken(event.optJSONObject("flags")?.optString("targetAlias").orEmpty())

    private fun sameSource(first: JSONObject, second: JSONObject): Boolean =
        first.optString("sessionAlias") == second.optString("sessionAlias") &&
            first.optString("tabAlias") == second.optString("tabAlias") &&
            first.optInt("generation") == second.optInt("generation") &&
            first.optInt("routeRevision") == second.optInt("routeRevision")

    private fun allowedLoad(event: JSONObject, window: String): Boolean =
        event.optString("outcome") == "ALLOWED" && event.optJSONObject("flags")?.let {
            it.opt("isRedirect") == false && it.optString("targetWindow") == window
        } == true

    private fun ordered(first: JSONObject, second: JSONObject): Boolean =
        first.optLong("seq") < second.optLong("seq") &&
            second.optLong("elapsedMs") - first.optLong("elapsedMs") in 0L..1_500L

    private fun popupLoadMatches(load: JSONObject, stage: JSONObject): Boolean =
        allowedLoad(load, "NEW") && target(load)?.let { it == target(stage) } == true &&
            sameSource(load, stage) && ordered(load, stage)

    private fun matchStatus(forward: Int, reverse: Int): String = when {
        forward == 0 -> "UNMATCHED"
        forward == 1 && reverse == 1 -> "CORRELATED"
        else -> "AMBIGUOUS"
    }

    private fun appendFixture(current: Run, fixture: JSONObject, reservedCases: Int = 0, reservedBytes: Int = 0) {
        if (current.fixtures.length() >= 32 - reservedCases) return
        val fixtureBytes = utf8Bytes(fixture.toString()) + 1
        if (utf8Bytes(current.fixtures.toString()) + fixtureBytes > MAX_PORT_BYTES - reservedBytes ||
            !reserveLogicalBytes(current, fixtureBytes)) {
            current.truncated++
            addReason(current, "BUDGET_EXCEEDED")
            return
        }
        current.fixtures.put(fixture)
    }

    private fun addNativeFixtures(current: Run) {
        fun record(id: String, module: String, expected: Any, actual: Any) {
            appendFixture(current, JSONObject().put("id", id).put("module", module).put("status", "FIXTURE_ONLY")
                .put("expected", expected).put("actual", actual).put("result", if (expected == actual) "MATCH" else "MISMATCH"))
        }
        fun observation(seq: Int, route: Int, window: String) = JSONObject()
            .put("seq", seq).put("elapsedMs", seq * 100).put("outcome", "ALLOWED")
            .put("sessionAlias", "S1").put("tabAlias", "T1").put("generation", 1).put("routeRevision", route)
            .put("flags", JSONObject().put("targetAlias", "fixtureTarget123").put("targetWindow", window).put("isRedirect", false))
        val popup = observation(3, 1, "NEW")
        val load = observation(1, 1, "NEW")
        val anotherLoad = observation(2, 1, "NEW")
        val wrongRoute = observation(1, 2, "NEW")
        val currentWindow = observation(2, 1, "CURRENT")
        record("T06-unique", "T06", "CORRELATED", matchStatus(listOf(load, wrongRoute).count { popupLoadMatches(it, popup) }, 1))
        record("T06-ambiguous", "T06", "AMBIGUOUS", matchStatus(listOf(load, anotherLoad).count { popupLoadMatches(it, popup) }, 1))
        record("T06-forbidden", "T06", false, popupLoadMatches(currentWindow, popup))
        record("T10-budget-reject", "T10", false, fitsBudget(8, 9))
    }

    // Mutations are committed together; sequence numbers are contiguous accepted record indices.
    private fun commitCorrelation(current: Run, edits: List<Pair<JSONObject, JSONObject>>) {
        val delta = edits.sumOf { (before, after) -> utf8Bytes(after.toString()) - utf8Bytes(before.toString()) }
        if (delta > 0 && !reserveLogicalBytes(current, delta)) {
            current.truncated++
            addReason(current, "BUDGET_EXCEEDED")
            return
        }
        if (delta < 0) current.logicalBytes += delta
        edits.forEach { (before, after) -> current.events.put(before.getInt("seq") - 1, after) }
    }

    private fun correlateNavigation(current: Run) {
        val events = (0 until current.events.length()).mapNotNull { current.events.optJSONObject(it) }
        val activations = events.filter { it.optString("type") == "ACTIVATION" }
        val requests = events.filter { it.optString("type") == "LOAD_REQUEST" && it.optJSONObject("flags")?.optBoolean("hasUserGesture") == true }
        fun matches(a: JSONObject, b: JSONObject): Boolean {
            val af = a.optJSONObject("flags") ?: return false
            val bf = b.optJSONObject("flags") ?: return false
            val target = boundedToken(af.optString("targetAlias")) ?: return false
            return target == bf.optString("targetAlias") &&
                (af.optString("targetWindow") == "NAMED" || af.optString("targetWindow") == bf.optString("targetWindow")) &&
                bf.opt("isRedirect") == false && sameSource(a, b) &&
                kotlin.math.abs(a.optLong("elapsedMs") - b.optLong("elapsedMs")) <= 1_500L
        }
        for (request in requests) {
            val matching = activations.filter { matches(it, request) }
            val activation = matching.singleOrNull()
            if (activation != null && matchStatus(matching.size, requests.count { matches(activation, it) }) == "CORRELATED") {
                commitCorrelation(current, listOf(
                    request to JSONObject(request.toString()).put("correlation", "CORRELATED")
                        .put("candidateId", activation.opt("candidateId") ?: JSONObject.NULL)
                        .put("occurrenceId", activation.opt("occurrenceId") ?: JSONObject.NULL),
                    activation to JSONObject(activation.toString()).put("correlation", "CORRELATED")
                        .put("relatedSeq", request.optLong("seq")).put("requestId", request.opt("requestId") ?: JSONObject.NULL)
                ))
            } else if (matching.isNotEmpty()) {
                val ambiguous = (listOf(request) + matching).map {
                    val latest = current.events.getJSONObject(it.getInt("seq") - 1)
                    latest to JSONObject(latest.toString()).put("correlation", "AMBIGUOUS")
                }
                commitCorrelation(current, ambiguous)
                addReason(current, "AMBIGUOUS_MATCH")
            }
        }
        val loadRequests = events.filter { it.optString("type") == "LOAD_REQUEST" && allowedLoad(it, "NEW") }
        val stages = events.filter {
            it.optString("type") == "POPUP_PROMPT" && it.optString("outcome") == "ALLOW" ||
                it.optString("type") == "NEW_SESSION" && it.optString("reason") == "SESSION_CREATED"
        }
        for (stage in stages) {
            val matches = loadRequests.filter { popupLoadMatches(it, stage) }
            val match = matches.singleOrNull()
            val status = matchStatus(matches.size, if (match == null) 0 else stages.count {
                it.optString("type") == stage.optString("type") && popupLoadMatches(match, it)
            })
            val updated = JSONObject(stage.toString()).put("correlation", if (target(stage) == null) "UNAVAILABLE" else status)
            if (status == "CORRELATED" && match != null) updated.put("relatedSeq", match.optLong("seq"))
            commitCorrelation(current, listOf(stage to updated))
        }
        val locations = events.filter { it.optString("type") == "LOCATION_CHANGED" }
        for (created in events.filter { it.optString("type") == "TAB_CREATED" && it.optString("correlation") == "DIRECT" }) {
            val requestId = created.opt("requestId") as? String ?: continue
            val destination = target(created) ?: continue
            val decision = events.singleOrNull {
                it.optString("type") == "POPUP_DECISION" && it.optString("requestId") == requestId &&
                    it.optLong("seq") < created.optLong("seq")
            } ?: continue
            if (decision.optString("outcome") !in setOf("AUTO_ALLOW", "USER_ALLOW")) continue
            val activated = events.singleOrNull {
                it.optString("type") == "TAB_ACTIVATED" && it.optString("requestId") == requestId &&
                    it.optLong("relatedSeq") == created.optLong("seq") && ordered(created, it)
            } ?: continue
            fun childContext(event: JSONObject) = event.optString("tabAlias") == activated.optString("tabAlias") &&
                event.optString("sessionAlias") == activated.optString("sessionAlias") && ordered(activated, event)
            val redirects = events.filter { it.optString("type") == "LOAD_REQUEST" && childContext(it) &&
                it.optJSONObject("flags")?.opt("isRedirect") == true }
            val documents = events.filter { it.optString("type") == "DOCUMENT_STARTED" && childContext(it) }
            val matching = locations.filter { childContext(it) && ordered(created, it) && target(it) == destination &&
                it.optInt("generation") in activated.optInt("generation")..(activated.optInt("generation") + 1) &&
                it.optInt("routeRevision") in activated.optInt("routeRevision")..(activated.optInt("routeRevision") + 1) &&
                redirects.none { redirect -> redirect.optLong("seq") < it.optLong("seq") } &&
                documents.count { doc -> doc.optLong("seq") < it.optLong("seq") } <= 1 }
            val status = matchStatus(matching.size, 1)
            matching.forEach { location ->
                val latest = current.events.getJSONObject(location.getInt("seq") - 1)
                val updated = JSONObject(latest.toString()).put("correlation", status)
                if (status == "CORRELATED") updated.put("relatedSeq", activated.optLong("seq")).put("requestId", requestId)
                commitCorrelation(current, listOf(latest to updated))
            }
        }
    }

    private fun buildReport(current: Run): JSONObject {
        val duration = (SystemClock.elapsedRealtime() - current.startElapsedMs).coerceAtLeast(0L)
        val hasPartial = current.dropped > 0 || current.rejected > 0 || current.truncated > 0 || current.unknownLoss > 0 ||
            current.sequenceGaps > 0 || current.unconfirmedDelivery > 0 || current.bfcacheCoverageUnavailable ||
            current.mediaSnapshotOmissionMax > 0 || current.mediaIndexLimited || current.ports.values.any { !it.hello } ||
            (!current.fixtureMode && current.ports.values.none { it.hello }) ||
            current.coverageNoContentPort || current.cleanupConfirmed != true
        val modules = JSONArray()
        MODULES.forEachIndexed { index, module ->
            val fixtures = JSONArray()
            for (i in 0 until current.fixtures.length()) {
                val fixture = current.fixtures.optJSONObject(i) ?: continue
                if (fixture.optString("module") == module) fixtures.put(JSONObject(fixture.toString()))
            }
            val observations = (0 until current.events.length()).mapNotNull { i ->
                current.events.optJSONObject(i)?.takeIf { it.optString("type") in MODULE_EVENTS[index] }?.optLong("seq")
            }
            val liveCount = observations.size
            val fixtureRecords = (0 until fixtures.length()).map { fixtures.getJSONObject(it) }
            val scenarioStatus = when {
                fixtureRecords.any { it.optString("result") == "MISMATCH" } -> "FAIL"
                fixtureRecords.isNotEmpty() && fixtureRecords.all { it.optString("result") == "MATCH" } -> "PASS"
                else -> "NOT_TESTED"
            }
            modules.put(JSONObject()
                .put("id", module)
                .put("evidenceRefs", JSONArray(observations.take(16)))
                .put("evidenceRefsOmitted", (liveCount - 16).coerceAtLeast(0))
                .put("fixtures", fixtures)
                .put("expectedCount", JSONObject.NULL)
                .put("actualCount", liveCount)
                .put("unknownDenominator", true)
                .put("coverage", when {
                    liveCount > 0 -> if (hasPartial) "PARTIAL" else "OBSERVED"
                    current.ports.values.none { it.domAvailable } -> "UNAVAILABLE"
                    else -> "NOT_OBSERVED"
                })
                .put("evidence", JSONArray().apply {
                    if (fixtures.length() > 0) put("FIXTURE_ONLY")
                    if (liveCount > 0) put("LIVE")
                })
                .put("limitations", JSONArray().put("Live site coverage was not independently verified"))
                .put("scenarioStatus", "NOT_TESTED")
                .put("fixtureScenarioStatus", scenarioStatus)
                .put("scenarioEvidence", if (fixtureRecords.isNotEmpty()) "FIXTURE_ONLY" else JSONObject.NULL))
        }
        val counts = JSONObject()
            .put("events", current.eventSeq)
            .put("eventAttempts", current.eventAttempts)
            .put("exportedEvents", current.events.length())
            .put("exportedOccurrences", current.candidates.length())
            .put("ordinaryEvents", current.ordinaryEvents)
            .put("criticalEvents", current.criticalEvents)
            .put("candidates", current.pipelineKeys.size)
            .put("occurrences", current.pipeline["identified"] ?: 0L)
            .put("dropped", current.dropped)
            .put("rejected", current.rejected)
            .put("duplicates", current.duplicates)
            .put("truncated", current.truncated)
            .put("sequenceGaps", current.sequenceGaps)
            .put("unconfirmedDelivery", current.unconfirmedDelivery)
            .put("invalidSummaries", current.invalidSummaries)
            .put("unknownLoss", if (current.unknownLoss > 0) JSONObject.NULL else 0)
            .put("unknownLossDetected", current.unknownLoss > 0)
            .put("budgetHits", current.budgetHits)
        val limits = JSONObject()
            .put("durationMs", DURATION_MS).put("events", MAX_EVENTS).put("ordinaryEvents", MAX_ORDINARY_EVENTS)
            .put("criticalReserve", MAX_EVENTS - MAX_ORDINARY_EVENTS).put("candidates", MAX_CANDIDATES)
            .put("occurrences", MAX_OCCURRENCES).put("tabs", 4).put("activeScannedTabs", 1)
            .put("activePorts", MAX_ACTIVE_PORTS).put("uniquePortsAndDocuments", MAX_UNIQUE_PORTS)
            .put("shadowRootsPerDocument", 8).put("pendingScanRootsPerPort", 64)
            .put("nodesPerPort", 5_000).put("nodesGlobal", 20_000).put("sliceNodes", 64)
            .put("sliceSoftMs", 4).put("minimumSliceIntervalMs", 16).put("mutationDebounceMs", 100)
            .put("mutationMaxDelayMs", 500).put("urlSampleMinIntervalMs", 500)
            .put("batchRecords", 32).put("batchBytes", MAX_PORT_BYTES).put("batchesPerSecondPerPort", 4)
            .put("queueRecordsPerPort", 64).put("queueBytesPerPort", 16 * 1024).put("inFlightBatchesPerPort", 1)
            .put("urlInputBytes", 4_096).put("nativeLogicalBytes", MAX_LOGICAL_BYTES)
            .put("reportBytes", MAX_REPORT_BYTES).put("summaryReserveBytes", SUMMARY_RESERVE_BYTES)
        val coverage = JSONObject()
            .put("portsConnected", current.ports.size)
            .put("portsWithHello", current.ports.values.count { it.hello })
            .put("portsWithDom", current.ports.values.count { it.domAvailable })
            .put("portsDisconnected", current.ports.values.count { !it.active })
            .put("noContentPort", current.coverageNoContentPort)
            .put("unknownFrames", current.unknownFrames)
            .put("unknownShadowRoots", current.unknownShadows)
            .put("observed", current.ports.values.count { it.domAvailable })
            .put("expected", JSONObject.NULL)
            .put("denominatorKnown", false)
            .put("cleanupConfirmed", current.cleanupConfirmed ?: false)
            .put("bfcacheRetiredPortReadiness", if (current.bfcacheCoverageUnavailable) "UNAVAILABLE" else "NOT_OBSERVED")
            .put("mediaSnapshotMaxOmitted", current.mediaSnapshotOmissionMax)
            .put("mediaIndexLimited", current.mediaIndexLimited)
            .put("offMainCallbacks", "NOT_OBSERVED_BY_DESIGN")
            .put("reasonCounts", JSONObject(current.reasonCounts))
            .put("limitations", JSONArray().put("Complete export does not imply complete page coverage")
                .put("Sequence gaps, omitted entries and unconfirmed delivery can describe the same records")
                .put("Media snapshot omissions are a maximum per snapshot, not a distinct resource count"))
        val metrics = JSONObject()
            .put("nodesVisited", current.pipeline["nodes"] ?: 0L).put("slices", current.pipeline["slices"] ?: 0L)
            .put("maxSliceMs", current.pipeline["maxSliceUs"]?.div(1000.0) ?: JSONObject.NULL)
            .put("batches", current.batchCount)
            .put("batchBytes", current.batchBytes).put("peakLogicalBytes", current.logicalBytes)
            .put("queueHighWater", current.queueHighWater).put("queueHighWaterBytes", current.queueHighWaterBytes)
            .put("criticalBeyondReserve", (current.criticalEvents - (MAX_EVENTS - MAX_ORDINARY_EVENTS)).coerceAtLeast(0))
            .put("budgetHits", current.budgetHits)
        val pipeline = markerPipeline(current)
        coverage.put("status", if (hasPartial || pipeline.optBoolean("incompleteCoverage")) "PARTIAL" else "OBSERVED")
        return JSONObject()
            .put("schemaVersion", 2)
            .put("coreSchemaVersion", 1)
            .put("appVersion", BuildConfig.VERSION_NAME)
            .put("versionCode", BuildConfig.VERSION_CODE)
            .put("buildRef", JSONObject.NULL)
            .put("engineVersion", engineVersion())
            .put("runId", current.id)
            .put("status", "FINISHED")
            .put("exportStatus", "COMPLETE")
            .put("stopReason", current.stopReason ?: "UNKNOWN")
            .put("durationMs", duration)
            .put("limits", limits)
            .put("counts", counts)
            .put("coverage", coverage)
            .put("metrics", metrics)
            .put("markerPipeline", pipeline)
            .put("modules", modules)
            .put("fixtures", current.fixtures)
            .put("candidates", current.candidates)
            .put("events", current.events)
    }

    private fun markerPipeline(current: Run): JSONObject {
        val stages = listOf("discovered", "extracted", "identified", "lookup_sent", "native_received",
            "lookup_resolved", "reply_received", "binding_revalidated", "render_applied")
        val losses = linkedMapOf(
            "loss_extraction" to "extracted", "loss_identity" to "identified", "loss_transport" to "reply_received",
            "loss_lookup" to "lookup_resolved", "loss_binding" to "binding_revalidated", "loss_render" to "render_applied"
        )
        fun count(stage: String) = current.pipeline[stage] ?: 0L
        val pending = current.pipelinePending
        val observerFailed = activity.videoMarkers.labObservationFailed
        val openWork = pending == null || PENDING_COUNTS.keys.any { pending.optInt(it) > 0 } ||
            PENDING_FLAGS.any { it != "observing" && pending.optBoolean(it) } || !pending.optBoolean("observing")
        val incomplete = count("document_ready") == 0L || openWork || observerFailed || current.pipelineKeyLimit ||
            listOf("mutation_overflow", "dirty_overflow", "visual_limit", "envelope_limit", "handshake_timeout",
                "ack_timeout", "reply_timeout", "NATIVE_TIMEOUT", "NATIVE_BACKPRESSURE", "bundle_failed",
                "DB_ERROR", "RESOLVER_ERROR", "element_error", "lookup_nack", "deferred_overflow", "scope_lost", "port_lost",
                "loss_transport", "loss_lookup").any { count(it) > 0L }
        return JSONObject()
            .put("source", "SHARED_MARKER_PIPELINE")
            .put("mode", if (current.fixtureMode) "FIXTURE_MEMORY" else "LIVE")
            .put("stages", JSONArray(stages.map { stage ->
                val unit = when (stage) {
                    "lookup_sent", "native_received", "reply_received" -> "requests"
                    "lookup_resolved" -> "records"
                    else -> "occurrence_observations"
                }
                JSONObject().put("stage", stage).put("unit", unit).put("count", count(stage))
            }))
            .put("nodesVisited", count("nodes"))
            .put("recordsSent", count("records_sent"))
            .put("uniqueIdentifiedKeys", current.pipelineKeys.size)
            .put("uniqueKeysLowerBound", current.pipelineKeyLimit)
            .put("candidateSamples", "AGGREGATES_ONLY")
            .put("counts", JSONObject(current.pipeline))
            .put("firstLossByStage", JSONObject(losses.entries.associate { (counter, stage) -> stage to count(counter) }))
            .put("incompleteCoverage", incomplete)
            .put("finalSampleReceived", current.pipelineFinalReceived)
            .put("finalSnapshotStatus", if (pending == null) "UNKNOWN" else if (openWork) "PENDING_OR_UNCERTAIN" else "DRAINED")
            .put("finalPending", pending ?: JSONObject.NULL)
            .put("nativeObserverFailed", observerFailed)
            .put("limitations", JSONArray()
                .put("Counters capture observations, including repeat visits. There is no ground-truth denominator.")
                .put("Timeouts and overflow may obscure individual losses. Supplemental counters overlap.")
                .put("Unmarked bindings are resolved observations. The renderer is exercised only by marked bindings.")
                .put("Top-level HTTP(S) ordinary DOM. Iframes, shadow DOM and canvas are outside marker coverage."))
    }

    private fun fitReport(report: JSONObject, current: Run): String {
        fun size() = report.toString().toByteArray(StandardCharsets.UTF_8).size
        if (size() <= MAX_REPORT_BYTES - SUMMARY_RESERVE_BYTES) return report.toString()
        val originalStatus = report.getString("exportStatus")
        report.put("exportStatus", "PARTIAL")
        val events = report.getJSONArray("events")
        val candidates = report.getJSONArray("candidates")
        report.put("events", JSONArray()).put("candidates", JSONArray())
        var remaining = MAX_REPORT_BYTES - maxOf(SUMMARY_RESERVE_BYTES, size() + 2048)
        val selectedEvents = mutableSetOf<Int>()
        val selectedCandidates = mutableListOf<JSONObject>()
        val selectedOccurrences = mutableSetOf<String>()
        val selectedIds = mutableSetOf<String>()
        fun take(record: JSONObject): Boolean {
            val bytes = record.toString().toByteArray(StandardCharsets.UTF_8).size + 150
            if (bytes > remaining) return false
            remaining -= bytes
            return true
        }
        val critical = (0 until events.length()).filter { current.eventCritical[it] }
        val indexed = (0 until events.length()).associateBy { events.getJSONObject(it).optLong("seq") }
        val requestGroups = (0 until events.length()).filter { !events.getJSONObject(it).isNull("requestId") }
            .groupBy { events.getJSONObject(it).getString("requestId") }
        val links = (0 until events.length()).filter { events.getJSONObject(it).has("relatedSeq") }
            .groupBy { events.getJSONObject(it).optLong("relatedSeq") }
        fun chain(start: Int): Set<Int> {
            val seen = mutableSetOf(start)
            val queue = ArrayDeque<Int>().apply { addLast(start) }
            while (queue.isNotEmpty()) {
                val record = events.getJSONObject(queue.removeFirst())
                val neighbors = requestGroups[record.optString("requestId")].orEmpty() +
                    links[record.optLong("seq")].orEmpty() + listOfNotNull(indexed[record.optLong("relatedSeq")])
                for (neighbor in neighbors) if (seen.add(neighbor)) queue.addLast(neighbor)
            }
            return seen
        }
        val covered = mutableSetOf<Int>()
        for (index in critical) {
            if (index in covered) continue
            val group = chain(index)
            covered.addAll(group)
            if (group.size < 2) continue
            val cost = group.sumOf { utf8Bytes(events.getJSONObject(it).toString()) + 150 }
            if (cost <= remaining) {
                remaining -= cost
                selectedEvents.addAll(group)
            }
        }
        val priority = critical.take(1) + critical.takeLast(1) + critical
        for (index in priority.distinct()) {
            if (index !in selectedEvents && take(events.getJSONObject(index))) selectedEvents += index
        }
        for (index in 0 until candidates.length()) {
            val record = candidates.getJSONObject(index)
            if (!take(record)) continue
            selectedCandidates += record
            selectedOccurrences += record.getString("occurrenceId")
            selectedIds += record.getString("candidateId")
        }
        for (index in 0 until events.length()) if (!current.eventCritical[index] && index !in selectedEvents &&
            take(events.getJSONObject(index))) selectedEvents += index
        val exported = JSONArray()
        val exportedSequences = selectedEvents.map { events.getJSONObject(it).optLong("seq") }.toSet()
        for (index in selectedEvents.sorted()) {
            val record = JSONObject(events.getJSONObject(index).toString())
            var omitted = false
            if (!record.isNull("occurrenceId") && record.optString("occurrenceId") !in selectedOccurrences) {
                record.put("occurrenceId", JSONObject.NULL)
                omitted = true
            }
            if (!record.isNull("candidateId") && record.optString("candidateId") !in selectedIds) {
                record.put("candidateId", JSONObject.NULL)
                omitted = true
            }
            if (record.has("relatedSeq") && record.optLong("relatedSeq") !in exportedSequences) {
                record.remove("relatedSeq")
                omitted = true
            }
            val flags = record.getJSONObject("flags")
            if (!flags.isNull("mediaEvidenceSeq") && flags.optLong("mediaEvidenceSeq") !in exportedSequences) {
                flags.remove("mediaEvidenceSeq")
                omitted = true
            }
            if (!record.isNull("requestId") && requestGroups[record.optString("requestId")].orEmpty().any { it !in selectedEvents } ||
                links[record.optLong("seq")].orEmpty().any { it !in selectedEvents }) {
                flags.put("chainIncomplete", true)
            }
            if (omitted) record.getJSONObject("flags").put("referenceOmitted", true)
            exported.put(record)
        }
        report.put("events", exported).put("candidates", JSONArray(selectedCandidates))
        val modules = report.getJSONArray("modules")
        for (index in 0 until modules.length()) {
            val module = modules.getJSONObject(index)
            val refs = module.getJSONArray("evidenceRefs")
            val kept = (0 until refs.length()).map { refs.getLong(it) }.filter { it in exportedSequences }
            module.put("evidenceRefs", JSONArray(kept))
                .put("evidenceRefsOmitted", module.optInt("evidenceRefsOmitted") + refs.length() - kept.size)
        }
        val omittedEvents = events.length() - report.getJSONArray("events").length()
        val omittedCandidates = candidates.length() - report.getJSONArray("candidates").length()
        if (omittedEvents == 0 && omittedCandidates == 0) report.put("exportStatus", originalStatus)
        report.getJSONObject("counts").put("exportOmittedEvents", omittedEvents)
            .put("exportOmittedOccurrences", omittedCandidates)
            .put("exportedEvents", report.getJSONArray("events").length())
            .put("exportedOccurrences", report.getJSONArray("candidates").length())
        report.getJSONObject("coverage").getJSONObject("reasonCounts").put("EXPORT_TRUNCATED", omittedEvents + omittedCandidates)
        val finalJson = report.toString()
        if (utf8Bytes(finalJson) <= MAX_REPORT_BYTES) return finalJson

        val counts = report.getJSONObject("counts")
        report.put("exportStatus", "PARTIAL")
        counts.put("exportOmittedEvents", events.length()).put("exportOmittedOccurrences", candidates.length())
            .put("exportedEvents", 0).put("exportedOccurrences", 0).put("exportOmittedFixtures", current.fixtures.length())
        report.put("events", JSONArray()).put("candidates", JSONArray()).put("fixtures", JSONArray())
        for (index in 0 until modules.length()) {
            val module = modules.getJSONObject(index)
            module.put("evidenceRefsOmitted", module.optInt("actualCount")).put("evidenceRefs", JSONArray())
                .put("fixturesOmitted", module.getJSONArray("fixtures").length()).put("fixtures", JSONArray())
        }
        report.getJSONObject("coverage").apply {
            getJSONObject("reasonCounts").put("EXPORT_TRUNCATED", events.length() + candidates.length() + current.fixtures.length())
            getJSONArray("limitations").put("Export reduced to summary because the final UTF-8 size exceeded the limit")
        }
        return report.toString()
    }

    private fun publish(current: Run, remainingMs: Long = (current.deadlineElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)) {
        if (run !== current) return
        uiState = MarkersLabUiState(
            phase = current.phase,
            runId = current.id,
            remainingMs = remainingMs,
            candidateCount = current.pipelineKeys.size,
            eventCount = current.eventSeq.toInt(),
            stopReason = current.stopReason,
            cleanupConfirmed = current.cleanupConfirmed
        )
    }

    private fun isTrustedPort(view: ClintWebView, port: WebExtension.Port): Boolean = runCatching {
        port.name == PORT_NAME && port.sender.webExtension.id == ClintGecko.EXT_ID &&
            port.sender.environmentType == WebExtension.MessageSender.ENV_TYPE_CONTENT_SCRIPT &&
            port.sender.session === view.session
    }.getOrDefault(false)

    private fun isCurrentView(current: Run, view: ClintWebView): Boolean =
        current.profileRevision == activity.uiState.profileRevision &&
            activity.tabManager.activeTab?.let { it.id == current.activeTabId && it.webView === view && !it.isIncognito && it.profileId == current.profileId } == true

    private fun stopViewPorts(current: Run, view: ClintWebView, reason: String) {
        current.ports.values.filter { it.active && it.port.sender.session === view.session }.forEach { entry ->
            postCommand(entry, current, "markersStop", entry.generation, reason)
            entry.active = false
            current.cleanupUnknownPorts += entry.port
            current.stoppingPorts += entry.port
        }
    }

    private fun isObservedTab(current: Run, view: ClintWebView): Boolean =
        activity.tabManager.tabs.any { it.webView === view && it.id in current.tabAliases }

    private fun activeView(current: Run): ClintWebView? =
        activity.tabManager.tabs.firstOrNull { it.id == current.activeTabId }?.webView

    private fun tabIdForView(view: ClintWebView): String? = activity.tabManager.tabs.firstOrNull { it.webView === view }?.id

    private fun tabAlias(current: Run, tabId: String): String = current.tabAliases.getOrPut(tabId) { "T${++current.tabAliasCounter}" }

    private fun sessionAlias(current: Run, session: GeckoSession): String =
        current.sessionAliases.getOrPut(session) { "S${++current.sessionAliasCounter}" }

    private fun requestAlias(current: Run, request: Any): String? =
        current.requestAliases[request] ?: "R${current.requestAliasCounter + 1}".takeIf {
            current.requestAliases.size < MAX_EVENTS && reserveLogicalBytes(current, utf8Bytes(it) + 8)
        }?.also {
            current.requestAliasCounter++
            current.requestAliases[request] = it
        }

    private fun alias(current: Run, domain: String, value: String?): String? {
        if (value.isNullOrEmpty() || value.length > 4_096 || value.toByteArray(StandardCharsets.UTF_8).size > 4_096) return null
        return runCatching {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(current.secret, "HmacSHA256"))
            val digest = mac.doFinal((domain + "\u0000" + value).toByteArray(StandardCharsets.UTF_8)).copyOf(12)
            Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        }.getOrNull()
    }

    private fun boundedToken(value: String): String? =
        value.takeIf { it.length == 16 && it.all { ch -> ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '_' || ch == '-' } }

    private fun exactInteger(value: Any?, range: IntRange): Int? {
        val number = (value as? Number)?.toDouble() ?: return null
        val integer = number.toInt()
        return integer.takeIf { number.isFinite() && number == it.toDouble() && it in range }
    }

    private fun navigationAlias(current: Run, url: String?): String? {
        if (url == null || url.length > 4096 || !NAVIGATION_KEY.matches(url) || INVALID_URL_ESCAPE.containsMatchIn(url)) return null
        current.navigationAliases[url]?.let { return it }
        if (current.navigationAliases.size >= MAX_NAVIGATION_ALIASES ||
            !reserveLogicalBytes(current, utf8Bytes(url) + 48)) return null
        return alias(current, "navigation_target", url)?.also { current.navigationAliases[url] = it }
    }

    private fun safeFlags(raw: JSONObject?): JSONObject {
        if (raw == null) return JSONObject()
        val safe = JSONObject()
        setOf("targetWindow", "targetAlias", "targetNameAlias", "activationSource", "source", "sameUrl", "persisted").forEach { key ->
            val value = raw.opt(key)
            when {
                key in setOf("sameUrl", "persisted") && value is Boolean -> safe.put(key, value)
                key.endsWith("Alias") && value is String -> boundedToken(value)?.let { safe.put(key, it) }
                key in setOf("targetWindow", "activationSource", "source") && value is String -> safe.put(key, safeCode(value))
            }
        }
        return safe
    }

    private fun safeCode(value: String): String =
        value.takeIf { it in SCRIPT_VALUES || it in REASON_CODES } ?: "INVALID_MESSAGE"

    private fun safeFixtureValue(value: Any?): Any? = when (value) {
        is Boolean -> value
        is String -> safeCode(value).takeUnless { it == "INVALID_MESSAGE" }
        else -> null
    }

    private fun addReason(current: Run, code: String) {
        if (code in current.reasonCounts) current.reasonCounts[code] = (current.reasonCounts[code] ?: 0L) + 1L
        if (code == "URL_TOO_LONG" || code == "BUDGET_EXCEEDED") current.budgetHits++
        if (code == "NO_CONTENT_PORT" || (current.fixtures.length() == 0 && code == "NO_HELLO")) current.coverageNoContentPort = true
    }

    private fun engineVersion(): String = runCatching {
        Class.forName("org.mozilla.geckoview.BuildConfig").getField("MOZ_APP_VERSION").get(null).toString()
    }.getOrDefault("unknown")
}
