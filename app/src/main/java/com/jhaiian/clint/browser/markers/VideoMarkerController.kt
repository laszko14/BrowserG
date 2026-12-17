package com.jhaiian.clint.browser.markers

import android.os.SystemClock
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.markers.VideoMarkerResolver.sameOrigin
import com.jhaiian.clint.browser.webview.ClintGecko
import com.jhaiian.clint.browser.webview.ClintWebView
import com.jhaiian.clint.browser.webview.WebPress
import com.jhaiian.clint.profiles.WebProfiles
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.WebExtension
import java.util.Collections
import java.util.UUID
import java.util.WeakHashMap
import kotlin.coroutines.cancellation.CancellationException

class VideoMarkerMenuAction internal constructor() {
    internal var desired by mutableStateOf<Boolean?>(null)
    /** Argument: numer slotu [MarkerPalette] wybrany w okienku (ignorowany przy usuwaniu znacznika). */
    internal var perform: ((Int) -> Unit)? = null
    /** Tagi wybrane w okienku oznaczania; ustawiane tuż przed [perform] i nadawane razem ze znacznikiem. */
    internal var tagIds: List<Long> = emptyList()
}

internal class MarkerHandshake {
    enum class Step { PROBE, READY, EXHAUSTED, IDLE }

    var instance: String? = null
        private set
    var ready = false
        private set
    private var attempts = 0

    fun next(): Step {
        if (ready) return Step.IDLE
        if (attempts >= 2) return Step.EXHAUSTED
        attempts++
        return if (instance == null) Step.PROBE else Step.READY
    }

    fun acceptHello(documentInstance: String): Boolean {
        if (instance != null) return false
        instance = documentInstance
        attempts = 0
        return true
    }

    fun acknowledge(documentInstance: String): Boolean {
        if (instance != documentInstance || ready || attempts == 0) return false
        ready = true
        return true
    }
}

internal class VideoMarkerController(private val activity: MainActivity) {
    companion object {
        private const val KIND = "videoMarkers"
        private const val SCHEMA = 1
        private const val MAX_BYTES = 8 * 1024
        private const val MAX_RECORDS = 32
        private const val REQUEST_TIMEOUT = 2000L
        private const val HIT_RETRY_DELAY = 700L
        internal const val FIXTURE_TARGET = "https://browserg-marker.invalid/video/fixture-1"
        internal fun isFixtureImage(url: String): Boolean =
            url.startsWith("data:image/svg+xml,") && "%22browserg-marker-fixture-v1%22" in url
        private val token = Regex("[A-Za-z0-9-]{1,80}")
    }

    private class ViewState {
        var port: WebExtension.Port? = null
        var lastDocumentPort: WebExtension.Port? = null
        val retired = Collections.newSetFromMap(WeakHashMap<WebExtension.Port, Boolean>())
        var waitingForLoad = false
    }

    private class Document(
        val view: ClintWebView,
        val port: WebExtension.Port,
        val tabId: String,
        val profile: String,
        val profileRevision: Int,
        val revision: Int,
        val challenge: String,
        val epoch: String,
        val store: VideoMarkerStore,
        val fixture: Boolean
    ) {
        val handshake = MarkerHandshake()
        var route: String? = null
        var handshakeTimer: Runnable? = null
        var dbRevision: Long? = null
        var activeLookup: String? = null
        var lookupTimer: Runnable? = null
        var lastRequest: String? = null
        var lastResponse: JSONObject? = null
        var hitRequest: HitRequest? = null
    }

    private class HitRequest(
        val id: String,
        val hitId: String,
        val complete: (JSONObject?) -> Unit
    ) {
        var timer: Runnable? = null
        var retry: Runnable? = null
    }

    private data class Hit(val key: String, val canMark: Boolean, val record: JSONObject, val title: String = "")

    private val views = WeakHashMap<ClintWebView, ViewState>()
    private val durable = SqliteVideoMarkerStore(activity.applicationContext)
    private var document: Document? = null
    private var fixtureStore: FixtureVideoMarkerStore? = null
    private var fixtureView: ClintWebView? = null
    private var running = false
    private var labRunId: String? = null
    private var stoppingLabId: String? = null
    private var stoppingLabScope: Int? = null
    var labObservationFailed = false
        private set
    private var contextRevision = 0
    private val storageChanged: (String?, Long?) -> Unit = { profile, revision ->
        val current = document
        if (current != null && !current.fixture && isCurrent(current) &&
            (profile == null || current.profile == profile) &&
            (revision == null || revision > (current.dbRevision ?: -1L))
        ) {
            if (revision != null) current.dbRevision = revision
            current.lastRequest = null
            current.lastResponse = null
            send(current, "INVALIDATE", revisionFields(revision))
        }
    }

    private fun observeLab(action: MarkersTestLabController.() -> Unit) {
        if (labRunId == null) return
        try {
            activity.markersTestLab.action()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            labObservationFailed = true
        }
    }

    private fun note(view: ClintWebView, stage: String, count: Int = 1) =
        observeLab { noteMarkerStage(view, stage, count) }

    fun resume() {
        if (!running) VideoMarkerStorage.observe(storageChanged)
        running = true
        sync()
    }

    fun pause() {
        if (running) VideoMarkerStorage.removeObserver(storageChanged)
        running = false
        suspendDocument()
    }

    fun destroy() {
        pause()
        views.clear()
        fixtureView = null
        fixtureStore = null
    }

    fun sync() {
        val tab = activity.tabManager.activeTab
        if (tab == null || !eligible(tab.webView)) {
            suspendDocument()
            return
        }
        val view = tab.webView
        val state = views[view] ?: return
        val port = state.port ?: return
        if (state.waitingForLoad || port in state.retired || !trusted(view, port)) return
        val current = document
        if (current != null && current.port === port && isEligibleDocument(current)) return
        suspendDocument()
        val fixture = fixtureView === view && fixtureStore != null
        val next = Document(view, port, tab.id, tab.profileId, activity.uiState.profileRevision, ++contextRevision,
            UUID.randomUUID().toString(), UUID.randomUUID().toString(), if (fixture) checkNotNull(fixtureStore) else durable, fixture)
        document = next
        driveHandshake(next)
    }

    private fun driveHandshake(current: Document) {
        current.handshakeTimer?.let(ClintGecko.main::removeCallbacks)
        current.handshakeTimer = null
        if (!isEligibleDocument(current)) return
        when (current.handshake.next()) {
            MarkerHandshake.Step.EXHAUSTED -> {
                note(current.view, "handshake_timeout")
                suspendDocument()
                return
            }
            MarkerHandshake.Step.IDLE -> return
            MarkerHandshake.Step.PROBE -> send(current, "PROBE")
            MarkerHandshake.Step.READY -> send(current, "READY", revisionFields(null)
                .put("documentInstance", current.handshake.instance).put("fixture", current.fixture)
                .put("frameWidth", MarkerFrameStyle.width(activity.prefs))
                .put("palette", MarkerPalette.allHex(activity.prefs)))
        }
        val timer = Runnable { driveHandshake(current) }
        current.handshakeTimer = timer
        ClintGecko.main.postDelayed(timer, REQUEST_TIMEOUT)
    }

    fun onTabChanged() {
        if (fixtureView != null && fixtureView !== activity.tabManager.activeTab?.webView) {
            activity.markersTestLab.requestStop("TAB_DEACTIVATED")
        }
        suspendDocument()
        sync()
    }

    fun onPortDisconnected(view: ClintWebView, port: WebExtension.Port) {
        val state = views[view] ?: return
        if (state.port === port) state.port = null
        state.retired.remove(port)
        if (state.lastDocumentPort === port) state.lastDocumentPort = null
        if (document?.port === port) {
            note(view, "port_lost")
            suspendDocument()
        }
    }

    fun onPageStarted(view: ClintWebView) {
        val state = views.getOrPut(view) { ViewState() }
        state.waitingForLoad = true
        state.lastDocumentPort?.let { state.retired.add(it) }
        if (document?.view === view) suspendDocument()
    }

    fun onPageStopped(view: ClintWebView, success: Boolean) {
        val state = views.getOrPut(view) { ViewState() }
        state.waitingForLoad = !success
        if (success && activity.tabManager.activeTab?.webView === view) sync()
    }

    fun onPagePainted(view: ClintWebView) {
        val state = views[view] ?: return
        val candidate = state.port ?: return
        if (candidate !in state.retired && state.waitingForLoad) {
            state.waitingForLoad = false
            if (activity.tabManager.activeTab?.webView === view) sync()
        }
    }

    fun onLocationChanged(view: ClintWebView) {
        val current = document
        if (current?.view === view && !sameRoute(current.route, view.url)) suspendDocument()
        if (activity.tabManager.activeTab?.webView === view) sync()
    }

    fun onViewDestroyed(view: ClintWebView) {
        if (document?.view === view) suspendDocument()
        views.remove(view)
        if (fixtureView === view) activity.markersTestLab.requestStop("SESSION_DESTROYED")
    }

    fun startLab(runId: String, fixture: ClintWebView?) {
        if (fixture != null) {
            fixtureView = fixture
            fixtureStore = FixtureVideoMarkerStore()
            suspendDocument()
        }
        labRunId = runId
        stoppingLabId = null
        stoppingLabScope = null
        labObservationFailed = false
        if (!ClintGecko.isMarkerBundleRegistered) {
            activity.tabManager.activeTab?.webView?.let { note(it, "bundle_not_ready") }
        }
        sync()
        document?.takeIf(::isCurrent)?.let {
            note(it.view, "document_ready")
            send(it, "LAB_START", JSONObject().put("runId", runId))
        }
    }

    fun sampleLab(runId: String) {
        document?.let { send(it, "LAB_SAMPLE", JSONObject().put("runId", runId)) }
    }

    fun onBundleRegistrationFailed() {
        activity.tabManager.activeTab?.webView?.let { note(it, "bundle_failed") }
        sync()
    }

    fun stopLab(runId: String): Boolean {
        stoppingLabId = runId
        val current = document?.takeIf(::isCurrent)
        stoppingLabScope = current?.revision
        return current != null && send(current, "LAB_STOP", JSONObject().put("runId", runId))
    }

    fun finishLab(runId: String) {
        if (labRunId == runId) labRunId = null
        if (stoppingLabId == runId) {
            stoppingLabId = null
            stoppingLabScope = null
        }
        endFixture()
    }

    private fun endFixture() {
        if (fixtureStore == null) return
        fixtureStore = null
        fixtureView = null
        if (document?.fixture == true) suspendDocument()
        sync()
    }

    fun onMessage(view: ClintWebView, port: WebExtension.Port, message: JSONObject) {
        if (!trusted(view, port) || !validHeader(message)) return
        val op = message.opt("op") as? String ?: return
        if (op == "AVAILABLE") {
            if (!fitsEnvelope(message)) return
            val state = views.getOrPut(view) { ViewState() }
            if (message.opt("signal") == "BFCACHE_PAGESHOW") {
                state.retired.remove(port)
                state.waitingForLoad = false
            } else if (port in state.retired) return
            state.port = port
            if (activity.tabManager.activeTab?.webView === view) sync()
            return
        }
        val current = document ?: return
        if (current.port !== port || current.view !== view || !isEligibleDocument(current) ||
            message.opt("challenge") != current.challenge || message.opt("docEpoch") != current.epoch ||
            exactInt(message.opt("contextRevision"), 1..Int.MAX_VALUE) != current.revision
        ) return
        if (!fitsEnvelope(message)) {
            if (op == "LOOKUP" && isCurrent(current) && message.opt("documentInstance") == current.handshake.instance) {
                val requestId = (message.opt("requestId") as? String)?.takeIf(token::matches) ?: return
                ack(current, requestId, false, "OVERSIZE")
            }
            return
        }
        if (op == "HELLO") {
            hello(current, message)
            return
        }
        val instance = current.handshake.instance ?: return
        if (message.opt("documentInstance") != instance) return
        if (op == "HIDDEN" || op == "CONTEXT_CHANGED") {
            if (op == "HIDDEN") views[view]?.retired?.add(port)
            suspendDocument()
            if (op == "CONTEXT_CHANGED") sync()
            return
        }
        if (!sameRoute(current.route, current.view.url)) return
        if (op == "READY_ACK") {
            if (current.handshake.acknowledge(instance)) {
                current.handshakeTimer?.let(ClintGecko.main::removeCallbacks)
                current.handshakeTimer = null
                note(current.view, "document_ready")
                labRunId?.takeUnless { it == stoppingLabId }?.let {
                    send(current, "LAB_START", JSONObject().put("runId", it))
                }
            }
            return
        }
        if (!current.handshake.ready) return
        when (op) {
            "LOOKUP" -> lookup(current, message)
            "HIT_RESULT" -> acceptHit(current, message)
            "LAB_PRESS" -> {
                val run = labRunId
                val data = message.optJSONObject("data")
                if (run != null && message.opt("runId") == run && data != null) {
                    observeLab { onPressTrace(view, message.optString("part").take(16), data) }
                }
            }
            "LAB_COUNTS", "LAB_FINAL" -> {
                val run = labRunId
                val final = op == "LAB_FINAL"
                val counts = message.optJSONObject("counts") ?: return
                if (run != null && message.opt("runId") == run &&
                    (!final || stoppingLabId == run && stoppingLabScope == current.revision)
                ) observeLab { onMarkerCounts(view, current.revision, counts, final, message.optJSONObject("pending")) }
            }
        }
    }

    private fun hello(current: Document, message: JSONObject) {
        if (current.handshake.instance != null) return
        val instance = (message.opt("documentInstance") as? String)?.takeIf(token::matches) ?: return
        val route = message.opt("route") as? String ?: return
        if (!sameRoute(route, current.view.url) ||
            !sameOrigin(VideoMarkerResolver.target(route), VideoMarkerResolver.target(current.port.sender.url))) return
        if (!current.handshake.acceptHello(instance)) return
        current.route = route
        views[current.view]?.lastDocumentPort = current.port
        driveHandshake(current)
    }

    private fun lookup(current: Document, message: JSONObject) {
        val requestId = (message.opt("requestId") as? String)?.takeIf(token::matches) ?: return
        if (current.lastRequest == requestId) {
            current.lastResponse?.let { send(current, "LOOKUP_RESULT", it) }
            return
        }
        if (current.activeLookup == requestId) {
            ack(current, requestId, true)
            return
        }
        val records = message.optJSONArray("records")
        if (current.activeLookup != null || records == null || records.length() !in 1..MAX_RECORDS) {
            ack(current, requestId, false, if (current.activeLookup != null) "BUSY" else "INVALID_RECORDS")
            return
        }
        val inputs = LinkedHashMap<Int, JSONObject>()
        for (index in 0 until records.length()) {
            val record = records.optJSONObject(index)
            val id = exactInt(record?.opt("id"), 1..MAX_RECORDS)
            if (record == null || id == null || inputs.containsKey(id)) {
                ack(current, requestId, false, "INVALID_RECORDS")
                return
            }
            inputs[id] = record
        }
        ack(current, requestId, true)
        val access = VideoMarkerStorage.access(current.profile, current.store)
        if (access == null) {
            reply(current, requestId, unknownRows(inputs.keys, "DB_ERROR"), null)
            note(current.view, "DB_ERROR", inputs.size)
            return
        }
        current.activeLookup = requestId
        val timeout = Runnable {
            if (current.activeLookup != requestId || !isCurrent(current)) return@Runnable
            current.activeLookup = null
            current.lookupTimer = null
            reply(current, requestId, unknownRows(inputs.keys, "NATIVE_TIMEOUT"), null)
            note(current.view, "NATIVE_TIMEOUT", inputs.size)
        }
        current.lookupTimer = timeout
        ClintGecko.main.postDelayed(timeout, REQUEST_TIMEOUT * 2)
        note(current.view, "native_received")
        note(current.view, "native_records", inputs.size)
        VideoMarkerStorage.read(access, {
            val resolutions = inputs.mapValues { (_, record) ->
                runCatching { resolve(current, record) }.getOrElse { VideoMarkerResolver.Resolution(null, "RESOLVER_ERROR") }
            }
            val keys = resolutions.values.mapNotNullTo(mutableSetOf()) { it.candidate?.key }
            val stored = runCatching { current.store.markedColors(current.profile, keys) }
            resolutions to stored
        }) { result, revision ->
            if (current.activeLookup != requestId) return@read
            current.activeLookup = null
            current.lookupTimer?.let(ClintGecko.main::removeCallbacks)
            current.lookupTimer = null
            if (!isCurrent(current)) return@read
            if (revision >= 0 && revision < (current.dbRevision ?: -1L) || !VideoMarkerStorage.allows(access)) {
                reply(current, requestId, unknownRows(inputs.keys, "DB_ERROR"), null)
                note(current.view, "DB_ERROR", inputs.size)
                return@read
            }
            val rows = JSONArray()
            val lookup = result.getOrNull()
            val marked = lookup?.second?.getOrNull()
            val identified = mutableSetOf<String>()
            for (id in inputs.keys) {
                val resolution = lookup?.first?.get(id)
                val candidate = resolution?.candidate
                val state = when {
                    resolution == null -> "UNKNOWN"
                    resolution.reason == "RESOLVER_ERROR" -> "UNKNOWN"
                    candidate == null -> "REJECTED"
                    marked == null -> "UNKNOWN"
                    candidate.key in marked -> "MARKED"
                    candidate.canMark -> "UNMARKED"
                    else -> "UNKNOWN"
                }
                if (state == "MARKED" || state == "UNMARKED") candidate?.let { identified += it.key }
                val reason = when {
                    revision < 0 -> "NATIVE_BACKPRESSURE"
                    lookup == null -> "RESOLVER_ERROR"
                    marked == null && candidate != null -> "DB_ERROR"
                    else -> resolution?.reason ?: "NO_RESULT"
                }
                val row = JSONObject().put("id", id).put("state", state).put("reason", reason)
                if (state == "MARKED" && candidate != null) {
                    row.put("color", MarkerPalette.slot(marked?.get(candidate.key) ?: 0))
                }
                rows.put(row)
                note(current.view, reason)
            }
            val knownRevision = revision.takeIf { it >= 0 && marked != null }
            if (knownRevision != null) current.dbRevision = knownRevision
            reply(current, requestId, rows, knownRevision)
            note(current.view, "lookup_resolved", rows.length())
            observeLab { noteMarkerKeys(current.view, identified) }
        }
    }

    private fun unknownRows(ids: Set<Int>, reason: String): JSONArray = JSONArray(ids.map { id ->
        JSONObject().put("id", id).put("state", "UNKNOWN").put("reason", reason)
    })

    private fun reply(current: Document, requestId: String, rows: JSONArray, revision: Long?) {
        val message = revisionFields(revision).put("requestId", requestId).put("records", rows)
        current.lastRequest = requestId
        current.lastResponse = message
        send(current, "LOOKUP_RESULT", message)
    }

    fun offer(
        view: ClintWebView,
        press: WebPress,
        hitId: String,
        link: String,
        image: String,
        fixtureHit: Boolean = false,
        requireCardProof: Boolean = false
    ): VideoMarkerMenuAction? {
        val shape = markerUrlShape(link)
        val current = document ?: run { decision(view, "NO_DOCUMENT", shape); return null }
        if (current.view !== view || !isMenuCurrent(current) || !view.isWebPressCurrent(press) || press.context.privateTab ||
            press.context.tabId != current.tabId || press.context.profileId != current.profile ||
            press.context.profileRevision != current.profileRevision || !token.matches(hitId) ||
            fixtureHit != current.fixture || fixtureHit && (link.isNotEmpty() || !isFixtureImage(image)) ||
            requireCardProof && (fixtureHit || link.isEmpty())
        ) {
            decision(view, "OFFER_CONTEXT_REJECTED", shape)
            return null
        }
        val access = VideoMarkerStorage.access(current.profile, current.store)
            ?: run { decision(view, "STORAGE_UNAVAILABLE", shape); return null }
        val action = VideoMarkerMenuAction()
        val expires = SystemClock.elapsedRealtime() + 30_000
        askHit(current, hitId) { message ->
            decodeReason = "HIT_NO_RESPONSE"
            val first = decodeHit(current, message, link, image, requireCardProof)
            if (first == null) {
                decision(view, decodeReason, shape)
                return@askHit
            }
            VideoMarkerStorage.read(access, { first.key in current.store.marked(current.profile, setOf(first.key)) }) { result, _ ->
                if (!isMenuCurrent(current) || SystemClock.elapsedRealtime() >= expires) {
                    decision(view, "MENU_EXPIRED", shape)
                    return@read
                }
                val marked = result.getOrNull()
                if (marked == null) {
                    decision(view, "READ_FAILED", shape)
                    return@read
                }
                if (!marked && !first.canMark) {
                    decision(view, "CANNOT_MARK", shape)
                    return@read
                }
                decision(view, if (marked) "OFFERED_UNMARK" else "OFFERED_MARK", shape)
                action.desired = !marked
                action.perform = perform@{ colorId ->
                    val desired = action.desired ?: return@perform
                    val tagIds = action.tagIds
                    action.tagIds = emptyList()
                    action.perform = null
                    action.desired = null
                    if (!isMenuCurrent(current) || !VideoMarkerStorage.allows(access) || SystemClock.elapsedRealtime() >= expires) {
                        showMutationResult(false)
                        return@perform
                    }
                    askHit(current, hitId) { fresh ->
                        val checked = decodeHit(current, fresh, link, image, requireCardProof)
                        if (!isMenuCurrent(current) || checked == null || checked.key != first.key ||
                            checked.record.toString() != first.record.toString() || desired && !checked.canMark
                        ) {
                            showMutationResult(false)
                            return@askHit
                        }
                        setDesiredState(current, access, first.key, desired, colorId, link, checked.title, tagIds)
                    }
                }
            }
        }
        return action
    }

    private fun isMenuCurrent(current: Document): Boolean =
        isCurrent(current) && (!current.fixture || labRunId != null && stoppingLabId == null)

    private fun setDesiredState(current: Document, access: VideoMarkerStorage.Access, key: String, desired: Boolean, color: Int, url: String, rawTitle: String, tagIds: List<Long> = emptyList()) {
        val host = MarkerScoring.hostOf(url)
        val suggested = if (desired) TitleRules.suggest(activity.prefs, host, rawTitle) else ""
        // Accepted intent retains its original profile, store and wipe generation.
        VideoMarkerStorage.mutate(access, current.store, key, desired, color, url, suggested) { result, revision ->
            val active = document
            if (active != null && isCurrent(active) && active.store === current.store && active.profile == current.profile) {
                val authorized = VideoMarkerStorage.allows(access)
                if (authorized) active.dbRevision = maxOf(active.dbRevision ?: -1L, revision)
                active.lastRequest = null
                active.lastResponse = null
                val committed = result == MarkerMutationResult.COMMITTED
                send(active, if (committed) "MARK_COMMITTED" else "INVALIDATE",
                    revisionFields(if (authorized) revision else null))
                if (committed) note(active.view, if (desired) "mark_committed" else "unmark_committed")
                if (committed && desired && !current.fixture) MarkedVideos.applyTagsAsync(activity, current.profile, key, tagIds)
                if (committed && desired && !current.fixture && url.isNotEmpty()) {
                    activity.markNameRequest.value = MarkNameRequest(current.profile, key, host, rawTitle, suggested)
                }
                if (result == MarkerMutationResult.STATE_CONFIRMED) note(active.view, "write_readback")
            }
            showMutationResult(result != MarkerMutationResult.UNCONFIRMED)
        }
    }

    private fun showMutationResult(committed: Boolean) {
        if (!committed && !activity.isDestroyed) {
            Toast.makeText(activity, R.string.video_markers_action_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private var decodeReason = ""

    private fun decision(view: ClintWebView, reason: String, shape: String) {
        markersSafely {
            view.markersObserver?.takeIf { it.isObserving(view) }?.onMenuDecision(view, "OFFER", reason, "", shape)
        }
    }

    private fun decodeHit(
        current: Document, message: JSONObject?, link: String, image: String, requireCardProof: Boolean
    ): Hit? {
        fun reject(reason: String): Hit? { decodeReason = reason; return null }
        val record = message?.optJSONObject("record")
            ?: return reject(message?.optString("reject")?.takeIf { it.isNotEmpty() }?.let { "JS_" + it.take(40) } ?: "HIT_NO_RESPONSE")
        val hasAnchor = message.opt("hasAnchor") as? Boolean ?: return reject("HIT_INVALID")
        if (message.opt("fixture") != current.fixture) return reject("HIT_FIXTURE_SCOPE")
        if (link.isNotEmpty()) {
            if (!hasAnchor) return reject("HIT_NO_ANCHOR")
            if (link != record.optString("target")) return reject("HIT_LINK_NE_TARGET")
        } else if (hasAnchor || image.isEmpty() || image != message.optString("image")) return reject("HIT_IMAGE_MISMATCH")
        if (requireCardProof && (!hasAnchor || record.opt("proof") !in
                setOf("COVER_PATH_ID", "FAV_CONTROL_ID", "POST_CARD_ID"))) return reject("CARD_PROOF_REQUIRED")
        val resolution = resolve(current, record, hasAnchor)
        val candidate = resolution.candidate ?: return reject("RESOLVE_" + resolution.reason)
        return Hit(candidate.key, candidate.canMark, record, message.optString("title").take(MarkedVideos.MAX_TITLE_LENGTH))
    }

    private fun askHit(current: Document, hitId: String, complete: (JSONObject?) -> Unit) {
        cancelHit(current)
        val pending = HitRequest(UUID.randomUUID().toString(), hitId, complete)
        current.hitRequest = pending
        val timer = Runnable { if (current.hitRequest === pending) cancelHit(current) }
        pending.timer = timer
        val request = { send(current, "CHECK_HIT", JSONObject().put("requestId", pending.id).put("hitId", hitId)) }
        if (request()) {
            ClintGecko.main.postDelayed(timer, REQUEST_TIMEOUT)
            // One resend: the answer is idempotent and the first request may have been dropped by a busy page.
            val retry = Runnable { if (current.hitRequest === pending) request() }
            pending.retry = retry
            ClintGecko.main.postDelayed(retry, HIT_RETRY_DELAY)
        } else cancelHit(current)
    }

    private fun acceptHit(current: Document, message: JSONObject) {
        val pending = current.hitRequest ?: return
        if (message.opt("requestId") != pending.id || message.opt("hitId") != pending.hitId) return
        current.hitRequest = null
        pending.timer?.let(ClintGecko.main::removeCallbacks)
        pending.retry?.let(ClintGecko.main::removeCallbacks)
        pending.complete(message)
    }

    private fun cancelHit(current: Document) {
        val pending = current.hitRequest ?: return
        current.hitRequest = null
        pending.timer?.let(ClintGecko.main::removeCallbacks)
        pending.retry?.let(ClintGecko.main::removeCallbacks)
        pending.complete(null)
    }

    private fun resolve(current: Document, record: JSONObject, allowCardProof: Boolean = true): VideoMarkerResolver.Resolution {
        if (current.fixture != (record.opt("target") == FIXTURE_TARGET)) {
            return VideoMarkerResolver.Resolution(null, "FIXTURE_SCOPE")
        }
        val route = if (allowCardProof && !current.fixture) VideoMarkerResolver.target(current.route) else null
        return VideoMarkerResolver.resolve(record, route)
    }

    private fun ack(current: Document, requestId: String, accepted: Boolean, reason: String? = null) {
        send(current, "ACK", JSONObject().put("requestId", requestId).put("accepted", accepted).put("reason", reason))
    }

    private fun suspendDocument() {
        val old = document ?: return
        document = null
        old.handshakeTimer?.let(ClintGecko.main::removeCallbacks)
        if (old.handshake.ready) note(old.view, "scope_lost")
        old.lookupTimer?.let(ClintGecko.main::removeCallbacks)
        old.activeLookup = null
        cancelHit(old)
        send(old, "SUSPEND")
    }

    private fun send(current: Document, op: String, fields: JSONObject = JSONObject()): Boolean {
        val message = fields.put("k", KIND).put("nativeApp", ClintGecko.CONTENT_APP).put("schemaVersion", SCHEMA)
            .put("contextRevision", current.revision).put("challenge", current.challenge)
            .put("docEpoch", current.epoch).put("op", op)
        if (!fitsEnvelope(message)) return false
        return try {
            current.view.sendMarkersMessage(current.port, message)
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    private fun validHeader(message: JSONObject): Boolean = message.opt("k") == KIND &&
        message.opt("nativeApp") == ClintGecko.CONTENT_APP &&
        exactInt(message.opt("schemaVersion"), SCHEMA..SCHEMA) == SCHEMA

    private fun fitsEnvelope(message: JSONObject): Boolean =
        message.toString()?.toByteArray(Charsets.UTF_8)?.size?.let { it <= MAX_BYTES } == true

    private fun revisionFields(revision: Long?): JSONObject =
        JSONObject().put("dbRevision", revision ?: "UNKNOWN")

    private fun trusted(view: ClintWebView, port: WebExtension.Port): Boolean = !view.isPrivate &&
        port.name == ClintGecko.CONTENT_APP && port.sender.webExtension.id == ClintGecko.EXT_ID &&
        port.sender.environmentType == WebExtension.MessageSender.ENV_TYPE_CONTENT_SCRIPT &&
        port.sender.session === view.session && port.sender.isTopLevel

    private fun eligible(view: ClintWebView): Boolean {
        if (!running || view.isPrivate || !ClintGecko.isMarkerBundleRegistered ||
            !activity.prefs.getBoolean(VideoMarkerStorage.PREF_ENABLED, true) || VideoMarkerResolver.target(view.url) == null
        ) return false
        val tab = activity.tabManager.activeTab ?: return false
        return (fixtureView == null || fixtureView === view) &&
            tab.webView === view && !tab.isIncognito && !tab.isRefreshLinkTab &&
            !activity.tabManager.isGhostTab(tab) && tab.profileId == activity.tabManager.activeProfileId &&
            tab.profileId == WebProfiles.profileOf(view)
    }

    private fun isEligibleDocument(current: Document): Boolean {
        if (document !== current || !eligible(current.view) || !trusted(current.view, current.port)) return false
        val tab = activity.tabManager.activeTab ?: return false
        val state = views[current.view] ?: return false
        return tab.id == current.tabId && tab.profileId == current.profile &&
            activity.uiState.profileRevision == current.profileRevision && !state.waitingForLoad &&
            state.port === current.port && current.port !in state.retired
    }

    private fun isCurrent(current: Document): Boolean =
        current.handshake.ready && isEligibleDocument(current) && sameRoute(current.route, current.view.url)

    private fun sameRoute(a: String?, b: String?): Boolean {
        if (b == null) return false
        val left = VideoMarkerResolver.target(a) ?: return false
        val right = VideoMarkerResolver.target(b) ?: return false
        return sameOrigin(left, right) && left.rawPath.ifEmpty { "/" } == right.rawPath.ifEmpty { "/" } &&
            left.rawQuery == right.rawQuery && left.rawFragment == right.rawFragment
    }

    private fun exactInt(value: Any?, range: IntRange): Int? {
        val number = (value as? Number)?.toDouble() ?: return null
        return number.toInt().takeIf { it in range && number == it.toDouble() }
    }
}
