package com.jhaiian.clint.browser.delegates

import android.app.ActivityManager
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.logs.BrowserLogs
import com.jhaiian.clint.browser.logs.LogKind

internal const val MAX_LIVE_BACKGROUND_TABS = 6
internal const val BACKGROUND_TRIM_KEEP_LIVE = 2
private const val GIB = 1024L * 1024L * 1024L

private var cachedLiveTabBudget = -1

// Optional overrides read from the default SharedPreferences (no UI yet; set via backup/adb for now).
// PREF_MAX_LIVE_BACKGROUND_TABS: 0 = automatic budget from device RAM, 1..20 = fixed limit.
// PREF_IDLE_HIBERNATE_MINUTES: minutes a background tab may stay live before it is put to sleep; 0 = off.
internal const val PREF_MAX_LIVE_BACKGROUND_TABS = "max_live_background_tabs"
internal const val PREF_IDLE_HIBERNATE_MINUTES = "idle_hibernate_minutes"
internal const val DEFAULT_IDLE_HIBERNATE_MINUTES = 10
private const val IDLE_CHECK_INTERVAL_MS = 60_000L
private const val PERF_TAG = "BrowserGPerf"
// After the app returns from the background, wait before the first idle check and put only a few tabs to sleep per
// tick, so dozens of tabs are never closed in one burst on the main thread right after the user comes back.
private const val IDLE_FIRST_CHECK_MS = 120_000L
private const val MAX_HIBERNATE_PER_TICK = 2

/** Low-volume diagnostic line (tag BrowserGPerf, info level, so it shows in plain logcat). */
internal fun perfLog(message: String) {
    runCatching { android.util.Log.i(PERF_TAG, message) }
    BrowserLogs.event(LogKind.ACTION, null, message)
}

internal fun MainActivity.liveBackgroundTabBudget(): Int {
    val fixed = runCatching { prefs.getInt(PREF_MAX_LIVE_BACKGROUND_TABS, 0) }.getOrDefault(0)
    if (fixed in 1..20) return fixed
    if (cachedLiveTabBudget < 0) {
        val manager = getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo()
        manager?.getMemoryInfo(memory)
        cachedLiveTabBudget = when {
            manager == null -> MAX_LIVE_BACKGROUND_TABS
            manager.isLowRamDevice -> 1
            memory.totalMem < 3 * GIB -> 2
            memory.totalMem < 5 * GIB -> 4
            else -> MAX_LIVE_BACKGROUND_TABS
        }
    }
    return cachedLiveTabBudget
}

internal fun MainActivity.trimBackgroundTabs(keepLive: Int = Int.MAX_VALUE, maxHibernate: Int = Int.MAX_VALUE): Int {
    val activeId = tabManager.activeTab?.id
    var done = 0
    tabManager.tabs
        .filter { it.id != activeId && it.webView.canHibernate() }
        .sortedWith(compareByDescending<com.jhaiian.clint.tabs.BrowserTab> { it.isPinned }.thenByDescending { it.lastActiveAt })
        .drop(minOf(keepLive, liveBackgroundTabBudget()))
        .take(maxHibernate)
        .forEach { if (it.webView.hibernate()) done++ }
    return done
}

internal fun MainActivity.hibernateActiveTabIfHidden() {
    if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) return
    if (com.jhaiian.clint.remotevideo.RemoteVideoHub.active) return
    val done = tabManager.activeTab?.webView?.hibernate(force = true) == true
    perfLog("hibernateActiveTabIfHidden done=$done")
}

/**
 * Puts background tabs to sleep after they have been idle for the configured time.
 * Skipped: the active tab, pinned tabs, tabs playing media, incognito/unloaded tabs (canHibernate).
 */
internal fun MainActivity.hibernateIdleBackgroundTabs() {
    val minutes = runCatching { prefs.getInt(PREF_IDLE_HIBERNATE_MINUTES, DEFAULT_IDLE_HIBERNATE_MINUTES) }
        .getOrDefault(DEFAULT_IDLE_HIBERNATE_MINUTES)
    val activeId = tabManager.activeTab?.id
    val perfStart = android.os.SystemClock.elapsedRealtime()
    var done = 0
    if (minutes > 0) {
        val threshold = minutes * 60_000L
        val now = System.currentTimeMillis()
        tabManager.tabs
            .filter { it.id != activeId && !it.isPinned && now - it.lastActiveAt >= threshold && it.webView.canHibernate() }
            .take(MAX_HIBERNATE_PER_TICK)
            .forEach { if (it.webView.hibernate()) done++ }
    }
    if (done < MAX_HIBERNATE_PER_TICK) done += trimBackgroundTabs(maxHibernate = MAX_HIBERNATE_PER_TICK - done)
    publishTabStats()
    if (done > 0 || android.util.Log.isLoggable(PERF_TAG, android.util.Log.DEBUG)) {
        perfLog("idleTick tabs=${tabManager.count} budget=${liveBackgroundTabBudget()} hibernated=$done ms=${android.os.SystemClock.elapsedRealtime() - perfStart}")
    }
}

private val idleHandler = android.os.Handler(android.os.Looper.getMainLooper())
private var idleRunnable: Runnable? = null

internal fun MainActivity.startIdleHibernateTimer() {
    stopIdleHibernateTimer()
    val runnable = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) return
            runCatching { hibernateIdleBackgroundTabs() }
            idleHandler.postDelayed(this, IDLE_CHECK_INTERVAL_MS)
        }
    }
    idleRunnable = runnable
    idleHandler.postDelayed(runnable, IDLE_FIRST_CHECK_MS)
}

internal fun MainActivity.stopIdleHibernateTimer() {
    idleRunnable?.let { idleHandler.removeCallbacks(it) }
    idleRunnable = null
}
