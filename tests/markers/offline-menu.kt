package com.jhaiian.clint.browser.markers

import org.json.JSONObject
import java.util.UUID
import java.util.WeakHashMap
import kotlin.math.abs

// The runner appends production functions. These types replace platform I/O only.
internal class GeckoSession(val isOpen: Boolean = true)
internal object SystemClock {
    var now = 501L
    fun uptimeMillis() = now
    fun elapsedRealtime() = now
}
internal object ViewConfiguration { fun getTapTimeout() = 100 }
internal class MotionEvent(
    val actionMasked: Int, val downTime: Long = 1, val eventTime: Long = 501,
    val pointerCount: Int = 1, val rawX: Float = 10f, val rawY: Float = 10f
) {
    companion object {
        const val ACTION_CANCEL = 3
        const val ACTION_POINTER_DOWN = 5
        const val ACTION_MOVE = 2
        const val ACTION_UP = 1
    }
}
internal class ClintWebView {
    var webPress: WebPress? = null
    var webPressContext: ((Boolean) -> WebPressContext?)? = null
    var imageHitListener: ((JSONObject) -> Unit)? = null
    var contextMenuListener: ((ContextMenuInfo) -> Unit)? = null
    var session = GeckoSession()
    var url = "https://marker.invalid/list/"
    var paused = false
    var destroyed = false
    var isAttachedToWindow = true
    val resources = Resources()
    val dragTouchSlop = 8
}
internal class Resources { val displayMetrics = DisplayMetrics() }
internal class DisplayMetrics { val density = 1f }
internal class SideDrawer(val active: Boolean = false)
internal class Tab(val webView: ClintWebView, val id: String = "tab", var isIncognito: Boolean = false)
internal class TabManager(var activeTab: Tab?)
internal class UiState {
    val profileRevision = 1
    val isHomePage = false
    val searchOverlayOpen = false
    val tabSwitcherOpen = false
    var imageLongPressRequest: ImageLongPressRequest? = null
}
internal class ImageLongPressRequest(
    val url: String, val alt: String, val isStandalone: Boolean,
    val markerAction: VideoMarkerMenuAction?, val fixtureOnly: Boolean
)
internal class MainActivity(view: ClintWebView) {
    val sideDrawer = SideDrawer()
    val uiState = UiState()
    val tabManager = TabManager(Tab(view))
    val webPressDownInContent = true
    var profile = "profile"
    fun activeProfileId() = profile
    fun hasWindowFocus() = true
    val videoMarkers = VideoMarkerController(view)
    var shown = 0
    var action: VideoMarkerMenuAction? = null
    fun show(action: VideoMarkerMenuAction?) { shown++; this.action = action }
}
internal object com {
    object jhaiian {
        object clint {
            object profiles {
                object ActiveProfile { fun id(activity: MainActivity) = activity.profile }
            }
        }
    }
}
internal fun hasMainModalOverlay(activity: MainActivity, state: UiState) = false
internal fun <T> markersSafely(block: () -> T) = block()
private fun MainActivity.showTrackedLinkLongPressSheet(
    view: ClintWebView, press: WebPress, link: String, image: String, alt: String, action: VideoMarkerMenuAction?
) = show(action)
private fun MainActivity.showImageLongPressFor(
    view: ClintWebView, press: WebPress, image: String, alt: String, action: VideoMarkerMenuAction?
) = show(action)

internal object ClintGecko { val main = ClockQueue() }
internal class ClockQueue {
    private val callbacks = mutableListOf<Pair<Long, Runnable>>()
    fun clear() = callbacks.clear()
    fun postDelayed(block: Runnable, delay: Long) { callbacks += SystemClock.now + delay to block }
    fun removeCallbacks(block: Runnable) { callbacks.removeAll { it.second === block } }
    fun advance(delta: Long) {
        SystemClock.now += delta
        while (true) {
            val next = callbacks.filter { it.first <= SystemClock.now }.minByOrNull { it.first } ?: break
            callbacks.remove(next)
            next.second.run()
        }
    }
}
internal class VideoMarkerMenuAction {
    var desired: Boolean? = null
    var perform: (() -> Unit)? = null
}
internal object VideoMarkerStorage {
    data class Access(val profile: String)
    fun access(profile: String, store: MarkerStore): Access? = Access(profile)
    fun allows(access: Access) = true
    fun <T> read(access: Access, block: () -> T, done: (Result<T>, Long) -> Unit) = done(runCatching(block), 1)
}
internal class MarkerStore(var value: Boolean = false) {
    fun marked(profile: String, keys: Set<String>) = if (value) keys else emptySet()
}
internal class VideoMarkerController(private val view: ClintWebView) {
    companion object {
__CONSTANTS__
        internal fun isFixtureImage(image: String) = false
    }
    private class Document(val view: ClintWebView) {
        val tabId = "tab"
        val profile = "profile"
        val profileRevision = 1
        val fixture = false
        val route = view.url
        val store = MarkerStore()
        var hitRequest: HitRequest? = null
    }
    private var document: Document? = Document(view)
__HIT_CLASSES__
    private val labRunId: String? = null
    private val stoppingLabId: String? = null
    val requests = mutableListOf<JSONObject>()
    var writes = 0
    var marked: Boolean
        get() = document?.store?.value == true
        set(value) { document?.store?.value = value }
    fun changeDocument() { document = Document(view) }
    fun reply(record: JSONObject, hasAnchor: Boolean, wrongRequest: Boolean) {
        val scope = document ?: return
        val request = requests.lastOrNull() ?: return
        acceptHit(scope, JSONObject(mapOf("record" to record, "hasAnchor" to hasAnchor, "fixture" to false,
            "requestId" to if (wrongRequest) "wrong" else request.opt("requestId"), "hitId" to request.opt("hitId"))))
    }
    private fun isCurrent(current: Document) = document === current && current.view.url == current.route
    private fun send(current: Document, op: String, message: JSONObject): Boolean {
        requests += message
        return true
    }
    private fun setDesiredState(current: Document, access: VideoMarkerStorage.Access, key: String, desired: Boolean) {
        current.store.value = desired
        writes++
    }
    private fun showMutationResult(committed: Boolean) = Unit
__OFFER__
__HIT__
}

internal class MenuFixture(private val type: Int = ContextMenuInfo.TYPE_NONE, path: String = "/folk-film/") {
    private val target = "https://marker.invalid$path"
    val view = ClintWebView()
    val activity = MainActivity(view)
    val controller = activity.videoMarkers
    val action get() = activity.action
    val shown get() = activity.shown
    val checks get() = controller.requests.size
    val writes get() = controller.writes
    init {
        SystemClock.now = 501
        ClintGecko.main.clear()
        activity.setupLinkLongPress(view)
        begin()
    }
    fun begin() {
        view.webPress = WebPress(checkNotNull(view.webPressContext?.invoke(true)), view.session, view.url,
            1, 1, 1000, false, 10f, 10f)
    }
    fun advance(ms: Long) = ClintGecko.main.advance(ms)
    fun native(link: String = target, x: Int = 10) {
        val image = if (type == ContextMenuInfo.TYPE_IMAGE || type == ContextMenuInfo.TYPE_VIDEO) "image" else null
        view.contextMenuListener?.invoke(ContextMenuInfo(type, link, image, null, null, x, 10))
    }
    fun script(link: String = target, hitId: String = "valid-token") {
        view.imageHitListener?.invoke(JSONObject(mapOf("link" to link, "image" to "image",
            "markerHitId" to hitId, "downAt" to 1000, "eventAt" to 1500,
            "downX" to 10, "downY" to 10, "x" to 10, "y" to 10)))
    }
    fun record(proof: String = "POST_CARD_ID", id: String = "84", related: String? = "84", target: String = this.target) =
        JSONObject(mapOf("target" to target, "proof" to proof, "videoId" to id, "relatedId" to related))
    fun legacyRecord() = record("VIDEO_OBJECT_URL", "folk-film", null)
    fun reply(record: JSONObject = record(), hasAnchor: Boolean = true, wrongRequest: Boolean = false) =
        controller.reply(record, hasAnchor, wrongRequest)
}

fun main() {
    var failures = 0
    fun verify(name: String, result: Boolean) {
        println((if (result) "PASS " else "FAIL ") + "G29 " + name)
        if (!result) failures++
    }
    fun paired(type: Int = ContextMenuInfo.TYPE_NONE, nativeFirst: Boolean = true, path: String = "/folk-film/") =
        MenuFixture(type, path).apply {
            if (nativeFirst) { native(); script() } else { script(); native() }
        }

    for (nativeFirst in listOf(true, false)) {
        val fixture = paired(nativeFirst = nativeFirst)
        fixture.reply()
        verify("TYPE_NONE with structural proof, nativeFirst=$nativeFirst", fixture.action?.desired == true)
        verify("offer performs no automatic write, nativeFirst=$nativeFirst", fixture.writes == 0)
        fixture.action?.perform?.invoke()
        verify("selection requests a second check, nativeFirst=$nativeFirst", fixture.checks == 2 && fixture.writes == 0)
        fixture.reply()
        verify("second check authorizes one write, nativeFirst=$nativeFirst", fixture.writes == 1)
        fixture.reply()
        verify("duplicate reply cannot write again, nativeFirst=$nativeFirst", fixture.writes == 1)
    }
    for (type in listOf(ContextMenuInfo.TYPE_IMAGE, ContextMenuInfo.TYPE_VIDEO)) {
        val fixture = paired(type)
        fixture.reply(fixture.legacyRecord())
        verify("linked media retains existing trusted proof, type=$type", fixture.action?.desired == true && fixture.writes == 0)
    }
    for ((proof, path, related) in listOf(
        Triple("COVER_PATH_ID", "/video/blue-film-123", null),
        Triple("FAV_CONTROL_ID", "/video/favourite", "123")
    )) {
        val fixture = paired(path = path)
        fixture.reply(fixture.record(proof, "123", related))
        verify("TYPE_NONE accepts resolver-qualified $proof", fixture.action?.desired == true)
    }
    for (hitId in listOf("", "invalid token!")) {
        val fixture = MenuFixture().apply { native(); script(hitId = hitId) }
        verify("missing or malformed token preserves ordinary menu", fixture.shown == 1 && fixture.checks == 0)
    }
    val nativeOnly = MenuFixture().apply { native(); advance(350); script() }
    verify("native-only timeout and late script preserve one ordinary menu", nativeOnly.shown == 1 && nativeOnly.checks == 0)
    val scriptOnly = MenuFixture().apply { script(); advance(350) }
    verify("script-only preserves ordinary menu", scriptOnly.shown == 1 && scriptOnly.checks == 0)
    val audio = paired(ContextMenuInfo.TYPE_AUDIO)
    verify("audio remains excluded", audio.shown == 1 && audio.checks == 0)
    val wrongProof = paired()
    wrongProof.reply(wrongProof.legacyRecord())
    verify("legacy proof rejected for TYPE_NONE", wrongProof.shown == 1 && wrongProof.checks == 1 &&
        wrongProof.action != null && wrongProof.action?.desired == null)
    val noAnchor = paired()
    noAnchor.reply(hasAnchor = false)
    verify("missing anchor rejected", noAnchor.action?.desired == null)
    val wrongRecordLink = paired()
    wrongRecordLink.reply(wrongRecordLink.record(target = "https://marker.invalid/other-film/"))
    verify("different record target rejected", wrongRecordLink.action?.desired == null)
    val mismatchedLink = MenuFixture().apply { native(); script(link = "https://marker.invalid/other-film/") }
    verify("native and JS link mismatch preserves ordinary menu", mismatchedLink.shown == 1 && mismatchedLink.checks == 0)
    val noLink = MenuFixture().apply { native(link = ""); script(link = "") }
    verify("empty native link rejected", noLink.shown == 1 && noLink.checks == 0)
    for (point in listOf(12, 100)) {
        val fixture = MenuFixture().apply { native(x = point); script(); advance(350) }
        verify("point mismatch rejects marker, native coordinate=$point", fixture.shown == 1 && fixture.checks == 0)
    }
    val wrongSession = MenuFixture().apply { native(); view.session = GeckoSession(); script(); advance(350) }
    verify("session change invalidates pending press", wrongSession.checks == 0)
    val wrongProfile = MenuFixture().apply { native(); activity.profile = "other"; script(); advance(350) }
    verify("profile change invalidates pending press", wrongProfile.checks == 0)
    val wrongDocument = paired()
    wrongDocument.controller.changeDocument()
    wrongDocument.reply()
    verify("new document rejects earlier response", wrongDocument.action?.desired == null && wrongDocument.writes == 0)
    val wrongRequest = paired()
    wrongRequest.reply(wrongRequest = true)
    verify("unmatched response rejected", wrongRequest.action?.desired == null)
    wrongRequest.reply()
    verify("matching response accepted after unrelated reply", wrongRequest.action?.desired == true)
    val timeout = paired().apply { advance(2000); reply() }
    verify("CHECK_HIT timeout ignores late reply", timeout.shown == 1 && timeout.action?.desired == null && timeout.writes == 0)
    val duplicate = paired().apply { native(); script(); reply(); reply() }
    verify("duplicates do not open another menu or start another check", duplicate.shown == 1 && duplicate.checks == 1)
    for (event in listOf(MotionEvent(MotionEvent.ACTION_CANCEL), MotionEvent(MotionEvent.ACTION_POINTER_DOWN),
        MotionEvent(MotionEvent.ACTION_MOVE, rawX = 120f), MotionEvent(MotionEvent.ACTION_MOVE, downTime = 2))) {
        val fixture = MenuFixture().apply { native(); view.updateWebPress(event); script(); advance(350) }
        verify("invalidated touch rejects pending marker", fixture.checks == 0)
    }
    val released = MenuFixture().apply { view.updateWebPress(MotionEvent(MotionEvent.ACTION_UP)); native(); script(); advance(350) }
    verify("native callback after release cannot authorize a marker", released.shown == 1 && released.checks == 0)
    val changed = paired()
    changed.reply()
    changed.action?.perform?.invoke()
    changed.reply(changed.record(id = "85", related = "85"))
    verify("changed record with the same exact key cannot write", changed.checks == 2 && changed.writes == 0)
    val changedProof = paired()
    changedProof.reply()
    changedProof.action?.perform?.invoke()
    changedProof.reply(changedProof.legacyRecord())
    verify("changed proof before second CHECK_HIT cannot write", changedProof.checks == 2 && changedProof.writes == 0)
    val privatePress = MenuFixture().apply { activity.tabManager.activeTab?.isIncognito = true; begin(); native(); script() }
    verify("incognito preserves ordinary menu without a check", privatePress.shown == 1 && privatePress.checks == 0)
    val unmark = paired()
    unmark.controller.marked = true
    unmark.reply()
    val unmarkOffered = unmark.action?.desired == false
    unmark.action?.perform?.invoke()
    unmark.reply()
    verify("existing key offers unmark and stores explicit state once", unmarkOffered && unmark.writes == 1 && !unmark.controller.marked)
    check(failures == 0) { "$failures menu checks failed" }
}

