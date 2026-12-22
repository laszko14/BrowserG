package com.jhaiian.clint.tabs

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.jhaiian.clint.browser.logs.logged
import com.jhaiian.clint.profiles.ProfileRepository
import com.jhaiian.clint.profiles.WebProfiles
import java.util.concurrent.Executors

data class SavedTab(
    val position: Int,
    val url: String,
    val title: String,
    val isActive: Boolean,
    val tabId: String,
    val shortcutId: String? = null,
    val lastActiveAt: Long = System.currentTimeMillis(),
    val profileId: String = "default",
    val groupId: String? = null,
    val isPinned: Boolean = false
)

data class ClosedTab(
    val id: Long = 0L,
    val url: String,
    val title: String,
    val profileId: String = "default",
    val groupName: String? = null,
    val groupColor: Int? = null,
    val closedAt: Long
)

internal data class TabSessionSnapshot(
    val tabs: List<SavedTab>,
    val groups: List<TabGroup>,
    val migratedLegacyTabs: Boolean = false,
    // Saved page histories read off the main thread so restoring many tabs does no file I/O on the UI thread.
    val histories: Map<String, String> = emptyMap()
) {
    fun withAvailableProfiles(profiles: Set<String>): TabSessionSnapshot {
        val retainedTabs = tabs.filter { it.profileId in profiles }
        val formerlyOccupied = tabs.mapNotNull { it.groupId }.toSet()
        val occupied = retainedTabs.mapNotNull { it.groupId }.toSet()
        val retainedGroups = groups.filterNot { it.isIncognito }.mapNotNull { group ->
            val owner = group.ownerProfileId
            when {
                owner != null && owner !in profiles ->
                    if (group.id in occupied) group.copy(ownerProfileId = null) else null
                owner == null && group.id in formerlyOccupied && group.id !in occupied -> null
                else -> group
            }
        }
        return copy(tabs = retainedTabs, groups = retainedGroups)
    }
}

object TabSessionManager {

    const val MAX_CLOSED_TABS = 25

    @Volatile private var db: TabDatabase? = null

    private val writer = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "tab-session-io")
    }

    private fun db(context: Context): TabDatabase {
        return db ?: synchronized(this) {
            db ?: TabDatabase(context.applicationContext).also { db = it }
        }
    }

    fun saveAsync(context: Context, tabs: List<SavedTab>, groups: List<TabGroup> = emptyList(), preserveStoredGroups: Boolean = false) {
        val appContext = context.applicationContext
        // A burst of saves (e.g. 100 tabs opened in a row) collapses into one write of the newest state.
        val previous = pendingSave.getAndSet(SaveRequest(tabs, groups, preserveStoredGroups))
        if (previous != null) return
        writer.execute {
            val request = pendingSave.getAndSet(null) ?: return@execute
            // Skip the full database rewrite when nothing but the activity clock moved since the last save.
            val key = SaveKey(request.tabs.map { it.copy(lastActiveAt = it.lastActiveAt / ACTIVITY_BUCKET_MS) }, request.groups, request.preserve)
            if (key == lastSaved) return@execute
            val saved = runCatching { save(appContext, request.tabs, request.groups, request.preserve) }.logged("zapis kart").isSuccess
            lastSaved = if (saved) key else null
        }
    }

    private class SaveRequest(val tabs: List<SavedTab>, val groups: List<TabGroup>, val preserve: Boolean)
    private val pendingSave = java.util.concurrent.atomic.AtomicReference<SaveRequest?>(null)

    private const val ACTIVITY_BUCKET_MS = 5L * 60L * 1000L
    private data class SaveKey(val tabs: List<SavedTab>, val groups: List<TabGroup>, val preserve: Boolean)
    // Only touched on the writer thread.
    private var lastSaved: SaveKey? = null

    fun clearAsync(context: Context) {
        val appContext = context.applicationContext
        pendingSave.set(null)
        writer.execute { lastSaved = null; runCatching { clear(appContext) }.logged("czyszczenie kart") }
    }

    fun addClosedAsync(context: Context, entries: List<ClosedTab>) {
        if (entries.isEmpty()) return
        val appContext = context.applicationContext
        writer.execute {
            runCatching {
                val profiles = storedProfileIds(appContext)
                val writable = db(appContext).writableDatabase
                writable.beginTransaction()
                try {
                    entries.filter { it.profileId in profiles }.forEach { entry ->
                        val values = ContentValues().apply {
                            put(TabDatabase.COL_URL, entry.url)
                            put(TabDatabase.COL_TITLE, entry.title)
                            put(TabDatabase.COL_PROFILE_ID, entry.profileId)
                            put(TabDatabase.COL_CLOSED_GROUP_NAME, entry.groupName)
                            put(TabDatabase.COL_CLOSED_GROUP_COLOR, entry.groupColor)
                            put(TabDatabase.COL_CLOSED_AT, entry.closedAt)
                        }
                        writable.insert(TabDatabase.CLOSED_TABLE, null, values)
                    }
                    writable.execSQL(
                        "DELETE FROM ${TabDatabase.CLOSED_TABLE} WHERE ${TabDatabase.COL_ID} NOT IN " +
                            "(SELECT ${TabDatabase.COL_ID} FROM ${TabDatabase.CLOSED_TABLE} " +
                            "ORDER BY ${TabDatabase.COL_CLOSED_AT} DESC, ${TabDatabase.COL_ID} DESC LIMIT $MAX_CLOSED_TABS)"
                    )
                    writable.setTransactionSuccessful()
                } finally {
                    writable.endTransaction()
                }
            }
        }
    }

    fun removeClosedBatchAsync(context: Context, closedAt: Long) {
        val appContext = context.applicationContext
        writer.execute {
            runCatching {
                db(appContext).writableDatabase.delete(
                    TabDatabase.CLOSED_TABLE,
                    "${TabDatabase.COL_CLOSED_AT} = ?",
                    arrayOf(closedAt.toString())
                )
            }
        }
    }

    fun removeClosedAsync(context: Context, id: Long) {
        val appContext = context.applicationContext
        writer.execute {
            runCatching {
                db(appContext).writableDatabase.delete(
                    TabDatabase.CLOSED_TABLE,
                    "${TabDatabase.COL_ID} = ?",
                    arrayOf(id.toString())
                )
            }
        }
    }

    fun clearClosedAsync(context: Context) {
        val appContext = context.applicationContext
        writer.execute { runCatching { clearClosed(appContext) }.logged("zamknięte karty") }
    }

    fun loadClosed(context: Context): List<ClosedTab> = writer.submit<List<ClosedTab>> {
        val profiles = storedProfileIds(context)
        readClosed(context).filter { it.profileId in profiles }
    }.get()

    private fun readClosed(context: Context): List<ClosedTab> {
        val cursor = db(context).readableDatabase.query(
            TabDatabase.CLOSED_TABLE,
            arrayOf(
                TabDatabase.COL_ID,
                TabDatabase.COL_URL,
                TabDatabase.COL_TITLE,
                TabDatabase.COL_PROFILE_ID,
                TabDatabase.COL_CLOSED_GROUP_NAME,
                TabDatabase.COL_CLOSED_GROUP_COLOR,
                TabDatabase.COL_CLOSED_AT
            ),
            null, null, null, null,
            "${TabDatabase.COL_CLOSED_AT} DESC, ${TabDatabase.COL_ID} ASC"
        )
        val list = mutableListOf<ClosedTab>()
        cursor.use {
            while (it.moveToNext()) {
                list.add(
                    ClosedTab(
                        id = it.getLong(0),
                        url = it.getString(1),
                        title = it.getString(2) ?: "",
                        profileId = it.getString(3) ?: "default",
                        groupName = if (it.isNull(4)) null else it.getString(4),
                        groupColor = if (it.isNull(5)) null else it.getInt(5),
                        closedAt = it.getLong(6)
                    )
                )
            }
        }
        return list
    }

    fun clearClosed(context: Context) {
        db(context).writableDatabase.delete(TabDatabase.CLOSED_TABLE, null, null)
    }

    fun deleteClosedSince(context: Context, since: Long) {
        db(context).writableDatabase.delete(
            TabDatabase.CLOSED_TABLE,
            "${TabDatabase.COL_CLOSED_AT} >= ?",
            arrayOf(since.toString())
        )
    }

    // These synchronous entry points run off the main thread.
    internal fun loadSnapshot(context: Context, legacyTabs: List<SavedTab>): TabSessionSnapshot =
        writer.submit<TabSessionSnapshot> {
            val database = db(context).writableDatabase
            database.beginTransactionNonExclusive()
            val raw = try {
                TabSessionSnapshot(loadTabs(database), loadGroups(context, database)).also {
                    database.setTransactionSuccessful()
                }
            } finally {
                database.endTransaction()
            }
            if (raw.tabs.isEmpty() && legacyTabs.isNotEmpty()) {
                save(context, legacyTabs, raw.groups).copy(migratedLegacyTabs = true)
            } else {
                raw.withAvailableProfiles(storedProfileIds(context))
            }
        }.get()

    internal fun clearSavedSession(context: Context) {
        pendingSave.set(null)
        writer.submit { lastSaved = null; clear(context) }.get()
    }

    private fun storedProfileIds(context: Context): Set<String> =
        ProfileRepository.all(context).mapTo(mutableSetOf(WebProfiles.DEFAULT_ID)) { it.id }

    private const val GROUP_OWNER_PREFIX = "tab_group_profile."

    private fun groupPrefs(context: Context) =
        context.getSharedPreferences("tab_group_metadata", Context.MODE_PRIVATE)

    private fun ownerOf(context: Context, id: String): String? =
        runCatching { groupPrefs(context).getString(GROUP_OWNER_PREFIX + id, null) }.getOrNull()
            ?.takeIf { it.isNotBlank() }

    // preserveStoredGroups: the folders feature is switched off, so folders and tab assignments are kept
    // in the database untouched (tabs keep their stored folder) instead of being erased.
    private fun save(context: Context, tabs: List<SavedTab>, groups: List<TabGroup>, preserveStoredGroups: Boolean = false): TabSessionSnapshot {
        val snapshot = TabSessionSnapshot(tabs, groups).withAvailableProfiles(storedProfileIds(context))
        val persistent = if (preserveStoredGroups) emptyList() else snapshot.groups.distinctBy { it.id }
        // Ownership is durable before a new group can appear in the database.
        val owners = groupPrefs(context).edit()
        var ownersChanged = false
        persistent.forEach { group ->
            val owner = group.ownerProfileId
            if (owner != null) {
                owners.putString(GROUP_OWNER_PREFIX + group.id, owner)
                ownersChanged = true
            } else if (ownerOf(context, group.id) != null) {
                owners.remove(GROUP_OWNER_PREFIX + group.id)
                ownersChanged = true
            }
        }
        if (ownersChanged) check(owners.commit()) { "Could not save tab group profiles" }

        val writable = db(context).writableDatabase
        writable.beginTransaction()
        try {
            val storedGroupByTab = HashMap<String, String>()
            if (preserveStoredGroups) {
                writable.query(
                    TabDatabase.TABLE, arrayOf(TabDatabase.COL_TAB_ID, TabDatabase.COL_GROUP_ID),
                    "${TabDatabase.COL_GROUP_ID} IS NOT NULL", null, null, null, null
                ).use { c ->
                    while (c.moveToNext()) {
                        val tabId = c.getString(0)
                        val groupId = c.getString(1)
                        if (tabId != null && groupId != null) storedGroupByTab[tabId] = groupId
                    }
                }
            }
            writable.delete(TabDatabase.TABLE, null, null)
            if (!preserveStoredGroups) writable.delete(TabDatabase.GROUPS_TABLE, null, null)
            persistent.forEachIndexed { index, group ->
                val values = ContentValues().apply {
                    put(TabDatabase.COL_GROUP_ID, group.id)
                    put(TabDatabase.COL_GROUP_POSITION, index)
                    put(TabDatabase.COL_GROUP_NAME, group.name)
                    put(TabDatabase.COL_GROUP_COLOR, group.color)
                    put(TabDatabase.COL_GROUP_COLLAPSED, if (group.collapsed) 1 else 0)
                }
                writable.insertOrThrow(TabDatabase.GROUPS_TABLE, null, values)
            }
            snapshot.tabs.forEach { tab ->
                val values = ContentValues().apply {
                    put(TabDatabase.COL_POSITION, tab.position)
                    put(TabDatabase.COL_URL, tab.url)
                    put(TabDatabase.COL_TITLE, tab.title)
                    put(TabDatabase.COL_ACTIVE, if (tab.isActive) 1 else 0)
                    put(TabDatabase.COL_TAB_ID, tab.tabId)
                    put(TabDatabase.COL_SHORTCUT_ID, tab.shortcutId)
                    put(TabDatabase.COL_LAST_ACTIVE, tab.lastActiveAt)
                    put(TabDatabase.COL_PROFILE_ID, tab.profileId)
                    put(TabDatabase.COL_GROUP_ID, if (preserveStoredGroups) storedGroupByTab[tab.tabId] else tab.groupId)
                    put(TabDatabase.COL_PINNED, if (tab.isPinned) 1 else 0)
                }
                writable.insertOrThrow(TabDatabase.TABLE, null, values)
            }
            writable.setTransactionSuccessful()
        } finally {
            writable.endTransaction()
        }
        return snapshot
    }

    private fun loadTabs(database: SQLiteDatabase): List<SavedTab> {
        val cursor = database.query(
            TabDatabase.TABLE,
            arrayOf(
                TabDatabase.COL_POSITION,
                TabDatabase.COL_URL,
                TabDatabase.COL_TITLE,
                TabDatabase.COL_ACTIVE,
                TabDatabase.COL_TAB_ID,
                TabDatabase.COL_SHORTCUT_ID,
                TabDatabase.COL_LAST_ACTIVE,
                TabDatabase.COL_PROFILE_ID,
                TabDatabase.COL_GROUP_ID,
                TabDatabase.COL_PINNED
            ),
            null, null, null, null,
            "${TabDatabase.COL_POSITION} ASC"
        )
        val list = mutableListOf<SavedTab>()
        cursor.use {
            while (it.moveToNext()) {
                list.add(
                    SavedTab(
                        position = it.getInt(0),
                        url = it.getString(1),
                        title = it.getString(2),
                        isActive = it.getInt(3) == 1,
                        tabId = it.getString(4) ?: java.util.UUID.randomUUID().toString(),
                        shortcutId = it.getString(5),
                        lastActiveAt = it.getLong(6),
                        profileId = it.getString(7) ?: "default",
                        groupId = it.getString(8),
                        isPinned = it.getInt(9) == 1
                    )
                )
            }
        }
        return list
    }

    private fun loadGroups(context: Context, database: SQLiteDatabase): List<TabGroup> {
        val cursor = database.query(
            TabDatabase.GROUPS_TABLE,
            arrayOf(
                TabDatabase.COL_GROUP_ID,
                TabDatabase.COL_GROUP_NAME,
                TabDatabase.COL_GROUP_COLOR,
                TabDatabase.COL_GROUP_COLLAPSED
            ),
            null, null, null, null,
            "${TabDatabase.COL_GROUP_POSITION} ASC, ${TabDatabase.COL_GROUP_ID} ASC"
        )
        val list = mutableListOf<TabGroup>()
        cursor.use {
            while (it.moveToNext()) {
                list.add(
                    TabGroup(
                        id = it.getString(0),
                        name = it.getString(1) ?: "",
                        color = it.getInt(2),
                        collapsed = it.getInt(3) == 1,
                        ownerProfileId = ownerOf(context, it.getString(0))
                    )
                )
            }
        }
        return list
    }

    fun removeProfile(context: Context, profileId: String, deleteDefinition: Boolean = false) {
        require(profileId != WebProfiles.DEFAULT_ID)
        writer.submit {
            lastSaved = null
            // Queue the durable definition removal with session writes. Later queued saves
            // recheck the profile repository when they execute.
            if (deleteDefinition) ProfileRepository.remove(context, profileId)
            val writable = db(context).writableDatabase
            val removed = mutableSetOf<String>()
            writable.beginTransaction()
            try {
                val memberProfiles = loadTabs(writable).filter { it.groupId != null }
                    .groupBy({ it.groupId }, { it.profileId })
                val groups = loadGroups(context, writable).filter { group ->
                    group.ownerProfileId == profileId ||
                        (group.ownerProfileId == null && memberProfiles[group.id]?.distinct() == listOf(profileId))
                }
                if (deleteDefinition) removed.addAll(groups.map { it.id })
                writable.delete(TabDatabase.TABLE, "${TabDatabase.COL_PROFILE_ID} = ?", arrayOf(profileId))
                writable.delete(TabDatabase.CLOSED_TABLE, "${TabDatabase.COL_PROFILE_ID} = ?", arrayOf(profileId))
                groups.forEach { group ->
                    val count = writable.delete(
                        TabDatabase.GROUPS_TABLE,
                        "${TabDatabase.COL_GROUP_ID} = ? AND NOT EXISTS " +
                            "(SELECT 1 FROM ${TabDatabase.TABLE} WHERE ${TabDatabase.COL_GROUP_ID} = ?)",
                        arrayOf(group.id, group.id)
                    )
                    if (count > 0) removed.add(group.id)
                }
                writable.setTransactionSuccessful()
            } finally {
                writable.endTransaction()
            }
            val preferences = groupPrefs(context)
            val editor = preferences.edit()
            removed.forEach { editor.remove(GROUP_OWNER_PREFIX + it) }
            if (deleteDefinition) {
                preferences.all.forEach { (key, value) ->
                    if (key.startsWith(GROUP_OWNER_PREFIX) && value == profileId) editor.remove(key)
                }
            }
            editor.commit()
        }.get()
    }

    private fun clear(context: Context) {
        val writable = db(context).writableDatabase
        writable.beginTransaction()
        try {
            writable.delete(TabDatabase.TABLE, null, null)
            writable.delete(TabDatabase.GROUPS_TABLE, null, null)
            writable.setTransactionSuccessful()
        } finally {
            writable.endTransaction()
        }
        val preferences = groupPrefs(context)
        val editor = preferences.edit()
        preferences.all.keys.filter { it.startsWith(GROUP_OWNER_PREFIX) }.forEach { editor.remove(it) }
        editor.commit()
    }
}
