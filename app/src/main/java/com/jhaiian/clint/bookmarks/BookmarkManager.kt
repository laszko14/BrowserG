package com.jhaiian.clint.bookmarks

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.core.database.sqlite.transaction
import com.jhaiian.clint.bookmarks.BookmarkDatabase.Companion.COL_BOOKMARK_FOLDER_ID
import com.jhaiian.clint.bookmarks.BookmarkDatabase.Companion.COL_ID
import com.jhaiian.clint.bookmarks.BookmarkDatabase.Companion.COL_MANUAL_POSITION
import com.jhaiian.clint.bookmarks.BookmarkDatabase.Companion.TABLE
import com.jhaiian.clint.profiles.ActiveProfile
import org.json.JSONArray
import java.io.File

object BookmarkManager {

    private const val LEGACY_PREFS_NAME = "clint_bookmarks"
    private const val LEGACY_KEY = "bookmarks"

    private val BOOKMARK_COLUMNS = arrayOf(
        BookmarkDatabase.COL_ID, BookmarkDatabase.COL_URL, BookmarkDatabase.COL_TITLE,
        BookmarkDatabase.COL_FAVICON_URL, BookmarkDatabase.COL_LAST_VISIT,
        BookmarkDatabase.COL_ADDED_AT, BookmarkDatabase.COL_BOOKMARK_FOLDER_ID
    )

    private val FOLDER_COLUMNS = arrayOf(
        BookmarkDatabase.COL_FOLDER_ID, BookmarkDatabase.COL_FOLDER_NAME,
        BookmarkDatabase.COL_FOLDER_PARENT_ID, BookmarkDatabase.COL_FOLDER_CREATED_AT
    )

    @Volatile private var db: BookmarkDatabase? = null

    private fun pid(context: Context): String = ActiveProfile.id(context)

    private const val IN_PROFILE = "${BookmarkDatabase.COL_PROFILE_ID} = ?"
    private const val MANUAL_ORDER = "$COL_MANUAL_POSITION ASC, $COL_ID ASC"

    private fun db(context: Context): BookmarkDatabase {
        return db ?: synchronized(this) {
            db ?: BookmarkDatabase(context.applicationContext).also {
                migrateLegacyPrefs(context, it.writableDatabase)
                db = it
            }
        }
    }

    private fun migrateLegacyPrefs(context: Context, writable: SQLiteDatabase) {
        val prefs = context.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
        val json = prefs.getString(LEGACY_KEY, null) ?: return
        val migrated = runCatching {
            val array = JSONArray(json)
            val entries = (0 until array.length()).map { i ->
                val obj = array.getJSONObject(i)
                ContentValues().apply {
                    put(BookmarkDatabase.COL_URL, obj.getString("url"))
                    put(BookmarkDatabase.COL_TITLE, obj.optString("title", ""))
                    put(BookmarkDatabase.COL_FAVICON_URL, obj.optString("faviconUrl", ""))
                    put(BookmarkDatabase.COL_ADDED_AT, obj.optLong("addedAt", System.currentTimeMillis()))
                    put(BookmarkDatabase.COL_LAST_VISIT, obj.optLong("lastVisit", 0L))
                }
            }
            val order = entries.indices.sortedWith(
                compareByDescending<Int> { entries[it].getAsLong(BookmarkDatabase.COL_LAST_VISIT) }
                    .thenByDescending { entries[it].getAsLong(BookmarkDatabase.COL_ADDED_AT) }
                    .thenByDescending { it }
            )
            writable.transaction {
                val start = nextPosition(this, BookmarkDatabase.DEFAULT_PROFILE, null)
                order.forEachIndexed { position, index ->
                    entries[index].put(COL_MANUAL_POSITION, start + position)
                }
                entries.forEach { insertWithOnConflict(TABLE, null, it, SQLiteDatabase.CONFLICT_IGNORE) }
            }
        }.isSuccess
        if (migrated) prefs.edit().remove(LEGACY_KEY).apply()
    }

    private fun readBookmark(cursor: Cursor): Bookmark {
        return Bookmark(
            id = cursor.getLong(0),
            url = cursor.getString(1),
            title = cursor.getString(2),
            faviconUrl = cursor.getString(3),
            lastVisit = cursor.getLong(4),
            addedAt = cursor.getLong(5),
            folderId = if (cursor.isNull(6)) null else cursor.getLong(6)
        )
    }

    private fun readFolder(cursor: Cursor): BookmarkFolder {
        return BookmarkFolder(
            id = cursor.getLong(0),
            name = cursor.getString(1),
            parentId = if (cursor.isNull(2)) null else cursor.getLong(2),
            createdAt = cursor.getLong(3)
        )
    }

    fun getAll(context: Context): MutableList<Bookmark> = getAll(context, pid(context))

    private fun getAll(
        context: Context,
        profileId: String,
        order: String = "${BookmarkDatabase.COL_ADDED_AT} DESC"
    ): MutableList<Bookmark> {
        val cursor = db(context).readableDatabase.query(
            BookmarkDatabase.TABLE, BOOKMARK_COLUMNS,
            IN_PROFILE, arrayOf(profileId), null, null,
            order
        )
        val list = mutableListOf<Bookmark>()
        cursor.use { while (it.moveToNext()) list.add(readBookmark(it)) }
        return list
    }

    fun getAllFoldersFlat(context: Context): List<BookmarkFolder> = getAllFoldersFlat(context, pid(context))

    private fun getAllFoldersFlat(context: Context, profileId: String): List<BookmarkFolder> {
        val cursor = db(context).readableDatabase.query(
            BookmarkDatabase.FOLDER_TABLE, FOLDER_COLUMNS,
            "${BookmarkDatabase.COL_FOLDER_PROFILE_ID} = ?", arrayOf(profileId), null, null,
            "${BookmarkDatabase.COL_FOLDER_NAME} COLLATE NOCASE ASC"
        )
        val list = mutableListOf<BookmarkFolder>()
        cursor.use { while (it.moveToNext()) list.add(readFolder(it)) }
        return list
    }

    internal data class ProfileBookmarks(val folders: List<BookmarkFolder>, val bookmarks: List<Bookmark>)

    internal fun readForProfile(context: Context, profileId: String): ProfileBookmarks =
        ProfileBookmarks(getAllFoldersFlat(context, profileId), getAll(context, profileId, MANUAL_ORDER))

    private fun folderSelection(folderId: Long?): String =
        "$IN_PROFILE AND " + if (folderId == null) "$COL_BOOKMARK_FOLDER_ID IS NULL" else "$COL_BOOKMARK_FOLDER_ID = ?"

    private fun folderArgs(profileId: String, folderId: Long?): Array<String> =
        if (folderId == null) arrayOf(profileId) else arrayOf(profileId, folderId.toString())

    private fun nextPosition(db: SQLiteDatabase, profileId: String, folderId: Long?): Long =
        db.query(
            TABLE, arrayOf("MAX($COL_MANUAL_POSITION)"), folderSelection(folderId),
            folderArgs(profileId, folderId), null, null, null
        ).use { it.moveToFirst(); if (it.isNull(0)) 0L else it.getLong(0) + 1L }

    internal fun saveManualOrder(
        context: Context, profileId: String, folderId: Long?, original: List<Long>, reordered: List<Long>
    ) {
        val selection = folderSelection(folderId)
        val args = folderArgs(profileId, folderId)
        db(context).writableDatabase.transaction {
            check(pid(context) == profileId)
            if (folderId != null) {
                check(query(
                    BookmarkDatabase.FOLDER_TABLE, arrayOf(BookmarkDatabase.COL_FOLDER_ID),
                    "${BookmarkDatabase.COL_FOLDER_PROFILE_ID} = ? AND ${BookmarkDatabase.COL_FOLDER_ID} = ?",
                    args, null, null, null
                ).use { it.moveToFirst() })
            }
            val stored = query(TABLE, arrayOf(COL_ID), selection, args, null, null, MANUAL_ORDER).use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) }
            }
            check(stored == original && reordered.size == original.size && reordered.toSet() == original.toSet())
            val values = ContentValues()
            reordered.forEachIndexed { position, id ->
                values.put(COL_MANUAL_POSITION, position.toLong())
                check(update(TABLE, values, "$selection AND $COL_ID = ?", args + id.toString()) == 1)
            }
            check(pid(context) == profileId)
        }
    }

    fun createFolder(context: Context, name: String, parentId: Long?): Long {
        val values = ContentValues().apply {
            put(BookmarkDatabase.COL_FOLDER_NAME, name)
            if (parentId == null) putNull(BookmarkDatabase.COL_FOLDER_PARENT_ID) else put(BookmarkDatabase.COL_FOLDER_PARENT_ID, parentId)
            put(BookmarkDatabase.COL_FOLDER_CREATED_AT, System.currentTimeMillis())
            put(BookmarkDatabase.COL_FOLDER_PROFILE_ID, pid(context))
        }
        return db(context).writableDatabase.insert(BookmarkDatabase.FOLDER_TABLE, null, values)
    }

    fun renameFolder(context: Context, folderId: Long, name: String) {
        val values = ContentValues().apply { put(BookmarkDatabase.COL_FOLDER_NAME, name) }
        db(context).writableDatabase.update(
            BookmarkDatabase.FOLDER_TABLE, values,
            "${BookmarkDatabase.COL_FOLDER_ID} = ?", arrayOf(folderId.toString())
        )
    }

    fun moveFolder(context: Context, folderId: Long, targetParentId: Long?) {
        if (targetParentId == folderId) return
        val values = ContentValues().apply {
            if (targetParentId == null) putNull(BookmarkDatabase.COL_FOLDER_PARENT_ID) else put(BookmarkDatabase.COL_FOLDER_PARENT_ID, targetParentId)
        }
        db(context).writableDatabase.update(
            BookmarkDatabase.FOLDER_TABLE, values,
            "${BookmarkDatabase.COL_FOLDER_ID} = ?", arrayOf(folderId.toString())
        )
    }

    fun deleteFolderRecursive(context: Context, folderId: Long) {
        val writable = db(context).writableDatabase
        writable.beginTransaction()
        try {
            deleteFolderInternal(writable, folderId)
            writable.setTransactionSuccessful()
        } finally {
            writable.endTransaction()
        }
    }

    private fun deleteFolderInternal(writable: SQLiteDatabase, folderId: Long) {
        val childCursor = writable.query(
            BookmarkDatabase.FOLDER_TABLE, arrayOf(BookmarkDatabase.COL_FOLDER_ID),
            "${BookmarkDatabase.COL_FOLDER_PARENT_ID} = ?", arrayOf(folderId.toString()),
            null, null, null
        )
        val childIds = mutableListOf<Long>()
        childCursor.use { while (it.moveToNext()) childIds.add(it.getLong(0)) }
        childIds.forEach { deleteFolderInternal(writable, it) }
        writable.delete(BookmarkDatabase.TABLE, "${BookmarkDatabase.COL_BOOKMARK_FOLDER_ID} = ?", arrayOf(folderId.toString()))
        writable.delete(BookmarkDatabase.FOLDER_TABLE, "${BookmarkDatabase.COL_FOLDER_ID} = ?", arrayOf(folderId.toString()))
    }

    fun moveBookmark(context: Context, url: String, targetFolderId: Long?) {
        val profileId = pid(context)
        val values = ContentValues().apply {
            if (targetFolderId == null) putNull(BookmarkDatabase.COL_BOOKMARK_FOLDER_ID) else put(BookmarkDatabase.COL_BOOKMARK_FOLDER_ID, targetFolderId)
        }
        val args = arrayOf(url, profileId)
        val differentFolder = if (targetFolderId == null) "$COL_BOOKMARK_FOLDER_ID IS NOT NULL"
            else "$COL_BOOKMARK_FOLDER_ID IS NOT ?"
        db(context).writableDatabase.transaction {
            values.put(COL_MANUAL_POSITION, nextPosition(this, profileId, targetFolderId))
            update(TABLE, values, "${BookmarkDatabase.COL_URL} = ? AND $IN_PROFILE AND $differentFolder",
                if (targetFolderId == null) args else args + targetFolderId.toString())
        }
    }

    internal enum class SaveResult { SAVED, EXISTS, MISSING }

    /** Zapisuje nazwę, adres i folder istniejącej zakładki. Daty zostają, a w nowym folderze trafia na koniec kolejności ręcznej. */
    internal fun saveDetails(
        context: Context, profileId: String, original: Bookmark, title: String, url: String, folderId: Long?
    ): SaveResult = db(context).writableDatabase.transaction {
        check(pid(context) == profileId)
        val id = original.id.toString()
        val taken = query(
            TABLE, arrayOf(COL_ID), "$IN_PROFILE AND ${BookmarkDatabase.COL_URL} = ? AND $COL_ID <> ?",
            arrayOf(profileId, url, id), null, null, null
        ).use { it.moveToFirst() }
        if (taken) return@transaction SaveResult.EXISTS
        val values = ContentValues().apply {
            put(BookmarkDatabase.COL_TITLE, title)
            put(BookmarkDatabase.COL_URL, url)
            if (url != original.url) put(BookmarkDatabase.COL_FAVICON_URL, "")
            if (folderId != original.folderId) {
                if (folderId == null) putNull(COL_BOOKMARK_FOLDER_ID) else put(COL_BOOKMARK_FOLDER_ID, folderId)
                put(COL_MANUAL_POSITION, nextPosition(this@transaction, profileId, folderId))
            }
        }
        if (update(TABLE, values, "$IN_PROFILE AND $COL_ID = ?", arrayOf(profileId, id)) == 1) SaveResult.SAVED
        else SaveResult.MISSING
    }

    fun add(context: Context, bookmark: Bookmark) {
        val profileId = pid(context)
        val values = ContentValues().apply {
            put(BookmarkDatabase.COL_URL, bookmark.url)
            put(BookmarkDatabase.COL_TITLE, bookmark.title)
            put(BookmarkDatabase.COL_FAVICON_URL, bookmark.faviconUrl)
            put(BookmarkDatabase.COL_ADDED_AT, System.currentTimeMillis())
            put(BookmarkDatabase.COL_PROFILE_ID, profileId)
            put(BookmarkDatabase.COL_LAST_VISIT, bookmark.lastVisit)
            if (bookmark.folderId == null) putNull(BookmarkDatabase.COL_BOOKMARK_FOLDER_ID) else put(BookmarkDatabase.COL_BOOKMARK_FOLDER_ID, bookmark.folderId)
        }
        appendBookmark(context, profileId, bookmark.folderId, values)
    }

    fun remove(context: Context, url: String) {
        db(context).writableDatabase.delete(
            BookmarkDatabase.TABLE,
            "${BookmarkDatabase.COL_URL} = ? AND $IN_PROFILE",
            arrayOf(url, pid(context))
        )
    }

    fun updateLastVisit(context: Context, url: String) {
        val values = ContentValues().apply {
            put(BookmarkDatabase.COL_LAST_VISIT, System.currentTimeMillis())
        }
        db(context).writableDatabase.update(
            BookmarkDatabase.TABLE,
            values,
            "${BookmarkDatabase.COL_URL} = ? AND $IN_PROFILE",
            arrayOf(url, pid(context))
        )
    }

    fun search(context: Context, query: String): List<Bookmark> {
        val q = query.trim()
        if (q.isBlank()) return getAll(context)
        val cursor = db(context).readableDatabase.query(
            BookmarkDatabase.TABLE, BOOKMARK_COLUMNS,
            "(${BookmarkDatabase.COL_URL} LIKE ? OR ${BookmarkDatabase.COL_TITLE} LIKE ?) AND $IN_PROFILE",
            arrayOf("%$q%", "%$q%", pid(context)),
            null, null,
            "${BookmarkDatabase.COL_ADDED_AT} DESC"
        )
        val list = mutableListOf<Bookmark>()
        cursor.use { while (it.moveToNext()) list.add(readBookmark(it)) }
        return list
    }

    fun isBookmarked(context: Context, url: String): Boolean {
        val cursor = db(context).readableDatabase.query(
            BookmarkDatabase.TABLE,
            arrayOf(BookmarkDatabase.COL_ID),
            "${BookmarkDatabase.COL_URL} = ? AND $IN_PROFILE",
            arrayOf(url, pid(context)),
            null, null, null, "1"
        )
        return cursor.use { it.moveToFirst() }
    }

    fun restoreBookmark(context: Context, bookmark: Bookmark) {
        val profileId = pid(context)
        val values = ContentValues().apply {
            put(BookmarkDatabase.COL_URL, bookmark.url)
            put(BookmarkDatabase.COL_TITLE, bookmark.title)
            put(BookmarkDatabase.COL_FAVICON_URL, bookmark.faviconUrl)
            put(BookmarkDatabase.COL_ADDED_AT, if (bookmark.addedAt > 0) bookmark.addedAt else System.currentTimeMillis())
            put(BookmarkDatabase.COL_PROFILE_ID, profileId)
            put(BookmarkDatabase.COL_LAST_VISIT, bookmark.lastVisit)
            if (bookmark.folderId == null) putNull(BookmarkDatabase.COL_BOOKMARK_FOLDER_ID) else put(BookmarkDatabase.COL_BOOKMARK_FOLDER_ID, bookmark.folderId)
        }
        appendBookmark(context, profileId, bookmark.folderId, values)
    }

    private fun appendBookmark(context: Context, profileId: String, folderId: Long?, values: ContentValues) {
        db(context).writableDatabase.transaction {
            values.put(COL_MANUAL_POSITION, nextPosition(this, profileId, folderId))
            insertWithOnConflict(TABLE, null, values, SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    fun removeProfile(context: Context, profileId: String) {
        val writable = db(context).writableDatabase
        writable.delete(BookmarkDatabase.TABLE, IN_PROFILE, arrayOf(profileId))
        writable.delete(BookmarkDatabase.FOLDER_TABLE, "${BookmarkDatabase.COL_FOLDER_PROFILE_ID} = ?", arrayOf(profileId))
    }

    fun checkpointAndGetDatabaseFile(context: Context): File {
        db(context).writableDatabase.execSQL("PRAGMA wal_checkpoint(FULL)")
        return context.getDatabasePath(BookmarkDatabase.DB_NAME)
    }
}
