package com.jhaiian.clint.backup

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.jhaiian.clint.browser.markers.VideoMarkerStorage
import com.jhaiian.clint.profiles.ProfileDatabase
import com.jhaiian.clint.profiles.ProfileRepository
import com.jhaiian.clint.profiles.WebProfiles
import java.io.File

internal object ProfileBackup {
    const val ENTRY_ID = "settings_profiles_db"

    fun exportDefinitions(context: Context, file: File) {
        val source = ProfileRepository.database(context).readableDatabase
        // Fresh snapshot (never a copy of the live file). Since 0.9.12 it also carries video markers, tags and
        // tag links; backups made earlier have only the profiles table and restore without touching markers.
        SQLiteDatabase.openOrCreateDatabase(file, null).use { snapshot ->
            ProfileDatabase.createProfilesTable(snapshot)
            copyProfiles(source, snapshot)
            ProfileDatabase.createMarkersTable(snapshot)
            ProfileDatabase.createTagTables(snapshot)
            copyRows(source, snapshot, ProfileDatabase.MARKERS_TABLE)
            copyRows(source, snapshot, ProfileDatabase.TAGS_TABLE)
            copyRows(source, snapshot, ProfileDatabase.TAG_LINKS_TABLE)
            snapshot.version = ProfileDatabase.DB_VERSION
        }
    }

    fun restoreDefinitions(context: Context, file: File) {
        val target = ProfileRepository.database(context).writableDatabase
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { snapshot ->
            target.beginTransaction()
            try {
                target.delete(ProfileDatabase.TABLE, null, null)
                copyProfiles(snapshot, target)
                val table = ProfileDatabase.TABLE
                val id = ProfileDatabase.COL_ID
                // Backup with markers (0.9.12+): replace markers, tags and links with the saved ones.
                // Older backup (no marker tables): keep the current markers and tags.
                if (hasTable(snapshot, ProfileDatabase.MARKERS_TABLE)) {
                    target.delete(ProfileDatabase.MARKERS_TABLE, null, null)
                    target.delete(ProfileDatabase.TAG_LINKS_TABLE, null, null)
                    target.delete(ProfileDatabase.TAGS_TABLE, null, null)
                    copyRows(snapshot, target, ProfileDatabase.TAGS_TABLE)
                    copyRows(snapshot, target, ProfileDatabase.MARKERS_TABLE)
                    copyRows(snapshot, target, ProfileDatabase.TAG_LINKS_TABLE)
                }
                target.delete(ProfileDatabase.MARKERS_TABLE, "profile_id != ? AND profile_id NOT IN (SELECT $id FROM $table)",
                    arrayOf(WebProfiles.DEFAULT_ID))
                target.delete(ProfileDatabase.TAG_LINKS_TABLE, "profile_id != ? AND profile_id NOT IN (SELECT $id FROM $table)",
                    arrayOf(WebProfiles.DEFAULT_ID))
                target.setTransactionSuccessful()
            } finally {
                target.endTransaction()
            }
        }
        VideoMarkerStorage.profilesRestored()
    }

    private fun hasTable(db: SQLiteDatabase, name: String): Boolean =
        db.rawQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?", arrayOf(name)).use { it.moveToFirst() }

    /** Copies all rows of [table] by the columns both databases have (so an older/newer snapshot still loads). */
    private fun copyRows(source: SQLiteDatabase, target: SQLiteDatabase, table: String) {
        if (!hasTable(source, table) || !hasTable(target, table)) return
        val targetColumns = target.rawQuery("PRAGMA table_info($table)", null).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
        }
        source.query(table, null, null, null, null, null, null).use { cursor ->
            val columns = cursor.columnNames.filter { it in targetColumns }
            while (cursor.moveToNext()) {
                val values = ContentValues()
                for (column in columns) {
                    val index = cursor.getColumnIndexOrThrow(column)
                    when (cursor.getType(index)) {
                        android.database.Cursor.FIELD_TYPE_INTEGER -> values.put(column, cursor.getLong(index))
                        android.database.Cursor.FIELD_TYPE_STRING -> values.put(column, cursor.getString(index))
                        else -> Unit
                    }
                }
                target.insertWithOnConflict(table, null, values, SQLiteDatabase.CONFLICT_IGNORE)
            }
        }
    }

    private fun copyProfiles(source: SQLiteDatabase, target: SQLiteDatabase) {
        val cols = ProfileDatabase
        source.query(cols.TABLE, null, null, null, null, null, cols.COL_POSITION).use { cursor ->
            val position = cursor.getColumnIndexOrThrow(cols.COL_POSITION)
            val id = cursor.getColumnIndexOrThrow(cols.COL_ID)
            val name = cursor.getColumnIndexOrThrow(cols.COL_NAME)
            val color = cursor.getColumnIndexOrThrow(cols.COL_COLOR)
            val temporary = cursor.getColumnIndex(cols.COL_TEMPORARY)
            while (cursor.moveToNext()) {
                target.insertOrThrow(cols.TABLE, null, ContentValues().apply {
                    put(cols.COL_POSITION, cursor.getLong(position))
                    put(cols.COL_ID, cursor.getString(id))
                    put(cols.COL_NAME, cursor.getString(name))
                    put(cols.COL_COLOR, cursor.getInt(color))
                    put(cols.COL_TEMPORARY, if (temporary < 0) 0 else cursor.getInt(temporary))
                })
            }
        }
    }
}
