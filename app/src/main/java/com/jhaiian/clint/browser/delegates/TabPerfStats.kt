package com.jhaiian.clint.browser.delegates

import com.jhaiian.clint.browser.MainActivity

/**
 * Last measured tab/memory figures, shown read-only on the Performance settings screen.
 * Written on the main thread, read from the settings activity, hence @Volatile.
 */
object TabPerfStats {
    @Volatile var tabs = 0
    @Volatile var liveSessions = 0
    @Volatile var restoreMs = -1L
    @Volatile var saveMs = -1L
    @Volatile var resumeMs = -1L
}

internal fun MainActivity.publishTabStats() {
    TabPerfStats.tabs = tabManager.count
    TabPerfStats.liveSessions = tabManager.tabs.count { it.webView.session.isOpen }
}
