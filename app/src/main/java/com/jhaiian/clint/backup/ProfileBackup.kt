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
        // Write a fresh v2 snapshot so neither marker rows nor SQLite pages containing them enter the archive.
        SQLiteDatabase.openOrCreateDatabase(file, null).use { snapshot ->
            ProfileDatabase.createProfilesTable(snapshot)
            copyProfiles(source, snapshot)
            snapshot.version = 2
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
