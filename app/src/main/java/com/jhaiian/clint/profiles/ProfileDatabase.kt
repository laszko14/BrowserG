package com.jhaiian.clint.profiles

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

internal class ProfileDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        createProfilesTable(db)
        createMarkersTable(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE $TABLE ADD COLUMN $COL_TEMPORARY INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 3) createMarkersTable(db)
    }

    companion object {
        const val DB_NAME      = "clint_profiles.db"
        const val DB_VERSION   = 3
        const val TABLE        = "profiles"
        const val MARKERS_TABLE = "video_thumbnail_markers"
        const val COL_POSITION = "position"
        const val COL_ID       = "id"
        const val COL_NAME     = "name"
        const val COL_COLOR    = "color"
        const val COL_TEMPORARY = "temporary"

        fun createProfilesTable(db: SQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE $TABLE (
                    $COL_POSITION INTEGER PRIMARY KEY AUTOINCREMENT,
                    $COL_ID       TEXT    NOT NULL UNIQUE,
                    $COL_NAME     TEXT    NOT NULL,
                    $COL_COLOR    INTEGER NOT NULL,
                    $COL_TEMPORARY INTEGER NOT NULL DEFAULT 0
                )"""
            )
        }

        private fun createMarkersTable(db: SQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE $MARKERS_TABLE (
                    profile_id TEXT NOT NULL,
                    material_key TEXT NOT NULL,
                    marked_at INTEGER NOT NULL,
                    PRIMARY KEY (profile_id, material_key)
                )"""
            )
        }
    }
}
