package com.jhaiian.clint.browser.videosearch

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Czyszczenie pamięci wyszukiwarki z jej ustawień. Gdy wyszukiwarka czeka w tle ([VideoSearchKeep]), robi to ona sama,
 * bo inaczej jej stan wróciłby przy następnym zapisie.
 */
internal object SearchMemory {
    /** Historia razem z nazwami, tagami, opisami i miniaturami. */
    fun clearHistory(context: Context, prefs: SharedPreferences, scope: CoroutineScope) {
        VideoSearchKeep.controller?.let { it.clearHistory(); return }
        val app = context.applicationContext
        VideoSearchPrefs.clearHistory(prefs)
        VideoSearchThumbs.init(app)
        scope.launch(Dispatchers.IO) {
            SearchNames.update(app) { KnownNames() }
            VideoSearchCache.clear(app)
            FilmStore(File(app.filesDir, FilmStore.FILE), File(app.filesDir, FilmStore.OLD_FILE)).clear()
            SectionMemory.clear()
            SiteCatalogs.init(app)
            SiteCatalogs.clear()
            VideoSearchThumbs.clear()
        }
    }

    fun clearResults(context: Context, scope: CoroutineScope) {
        VideoSearchKeep.controller?.let { it.clearSearch(); return }
        val app = context.applicationContext
        scope.launch(Dispatchers.IO) { VideoSearchPrefs.clearLast(app) }
    }
}
