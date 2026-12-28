package com.jhaiian.clint.browser.delegates

import android.widget.Toast
import com.jhaiian.clint.R
import com.jhaiian.clint.bookmarks.Bookmark
import com.jhaiian.clint.bookmarks.BookmarkManager
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.home.isClintHomeUrl
import java.util.concurrent.Executors

// Jeden wątek: szybkie podwójne dotknięcie nie doda tej samej strony dwa razy.
private val bookmarkExecutor = Executors.newSingleThreadExecutor()

/** Przycisk paska „Dodaj do zakładek”: zapisuje stronę od razu, bez pytania o folder, i nigdy nie usuwa zakładki. */
internal fun MainActivity.addPageToBookmarks() {
    val tab = tabManager.activeTab ?: return
    val url = tab.webView?.url?.takeUnless { it.isEmpty() || isClintHomeUrl(it) } ?: return
    val title = tab.title.ifBlank { url }
    val app = applicationContext
    bookmarkExecutor.execute {
        val message = runCatching {
            if (BookmarkManager.isBookmarked(app, url)) {
                R.string.toolbar_bookmark_exists
            } else {
                BookmarkManager.add(app, Bookmark(url = url, title = title))
                R.string.toolbar_bookmark_added
            }
        }.getOrDefault(R.string.toolbar_bookmark_failed)
        runOnUiThread {
            updateBookmarkIcon()
            Toast.makeText(this, getString(message), Toast.LENGTH_SHORT).show()
        }
    }
}
