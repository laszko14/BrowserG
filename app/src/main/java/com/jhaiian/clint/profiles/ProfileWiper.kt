package com.jhaiian.clint.profiles

import android.content.Context
import com.jhaiian.clint.bookmarks.BookmarkManager
import com.jhaiian.clint.downloads.ClintDownloadManager
import com.jhaiian.clint.extensions.ProfileExtensions
import com.jhaiian.clint.history.SearchHistoryManager
import com.jhaiian.clint.settings.sitepermissions.SitePermissionManager
import com.jhaiian.clint.shortcuts.ShortcutStore
import com.jhaiian.clint.shortcuts.ShortcutTabSessionManager
import com.jhaiian.clint.tabs.TabSessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object ProfileWiper {

    fun eraseData(context: Context, profileId: String, keepDownloads: Boolean, synchronous: Boolean = false) {
        if (profileId == WebProfiles.DEFAULT_ID) return
        val app = context.applicationContext
        clearBrowserData(app, profileId)
        val work = {
            TabSessionManager.removeProfile(app, profileId)
            clearStoredData(app, profileId, keepDownloads)
        }
        if (synchronous) work() else Thread { work() }.start()
    }

    internal suspend fun eraseDeletedProfile(context: Context, profileId: String, keepDownloads: Boolean) {
        val app = context.applicationContext
        withContext(Dispatchers.IO) { TabSessionManager.removeProfile(app, profileId, deleteDefinition = true) }
        clearBrowserData(app, profileId)
        withContext(Dispatchers.IO) { clearStoredData(app, profileId, keepDownloads) }
    }

    internal suspend fun purgeTemporaryBeforeRestore(context: Context) {
        val app = context.applicationContext
        val temporary = withContext(Dispatchers.IO) { ProfileRepository.all(app).filter { it.temporary } }
        for (profile in temporary) {
            clearBrowserData(app, profile.id)
            withContext(Dispatchers.IO) {
                TabSessionManager.removeProfile(app, profile.id)
                clearStoredData(app, profile.id, keepDownloads = false)
            }
        }
    }

    private fun clearBrowserData(context: Context, profileId: String) {
        com.jhaiian.clint.browser.markers.VideoMarkerStorage.clear(context, profileId)
        WebProfiles.clearData(profileId)
    }

    private fun clearStoredData(context: Context, profileId: String, keepDownloads: Boolean) {
        synchronized(ShortcutTabSessionManager) {
            // Clear saved tabs before rebinding shortcuts to the default profile.
            ShortcutStore.getAll(context).filter { it.profileId == profileId }.forEach {
                ShortcutTabSessionManager.clear(context, it.id)
            }
            ShortcutStore.clearProfile(context, profileId)
        }
        BookmarkManager.removeProfile(context, profileId)
        SearchHistoryManager.removeProfile(context, profileId)
        SitePermissionManager.removeProfile(context, profileId)
        ProfileExtensions.forget(context, profileId)
        if (keepDownloads) ClintDownloadManager.reassignProfile(context, profileId)
        else ClintDownloadManager.removeProfileDownloads(context, profileId)
    }

    fun purgeTemporary(context: Context, synchronous: Boolean) {
        ProfileRepository.all(context).filter { it.temporary }.forEach {
            eraseData(context, it.id, keepDownloads = false, synchronous = synchronous)
        }
    }
}
