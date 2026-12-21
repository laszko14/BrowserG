package com.jhaiian.clint.profiles

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

internal class ProfileDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        createProfilesTable(db)
        createMarkersTable(db)
        createTagTables(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE $TABLE ADD COLUMN $COL_TEMPORARY INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 3) createMarkersTable(db)
        // Od wersji 4 znacznik ma kolor poświaty; istniejące znaczniki zostają zielone (0).
        if (oldVersion == 3) db.execSQL("ALTER TABLE $MARKERS_TABLE ADD COLUMN $COL_MARKER_COLOR INTEGER NOT NULL DEFAULT 0")
        // Od wersji 5 znacznik zapamiętuje adres strony filmu (lista „Oznaczone filmy”) oraz są tagi.
        // Starsze znaczniki (3-4) dostają pusty adres; tabela utworzona przez gałąź <3 ma już kolumnę.
        if (oldVersion in 3..4) db.execSQL("ALTER TABLE $MARKERS_TABLE ADD COLUMN $COL_MARKER_URL TEXT NOT NULL DEFAULT ''")
        // Od wersji 7 znacznik ma też nazwę (tytuł) filmu; nowa tabela (<3) ma już kolumnę.
        if (oldVersion in 3..6) db.execSQL("ALTER TABLE $MARKERS_TABLE ADD COLUMN $COL_MARKER_TITLE TEXT NOT NULL DEFAULT ''")
        if (oldVersion < 5) createTagTables(db)
        // Od wersji 6 tag ma kolor (0 = brak); tabela utworzona wyżej (<5) ma już kolumnę.
        if (oldVersion == 5) db.execSQL("ALTER TABLE $TAGS_TABLE ADD COLUMN color INTEGER NOT NULL DEFAULT 0")
        // Od wersji 8 tag ma własną pozycję (kolejność wybrana przez użytkownika). Istniejące tagi dostają pozycje
        // według dotychczasowej kolejności alfabetycznej; tabela utworzona wyżej (<5) ma już kolumnę.
        if (oldVersion in 5..7) {
            db.execSQL("ALTER TABLE $TAGS_TABLE ADD COLUMN sort_order INTEGER NOT NULL DEFAULT 0")
            db.execSQL(
                "UPDATE $TAGS_TABLE SET sort_order = (SELECT COUNT(*) FROM $TAGS_TABLE t2 " +
                    "WHERE t2.name COLLATE NOCASE < $TAGS_TABLE.name COLLATE NOCASE) + 1"
            )
        }
    }

    companion object {
        const val DB_NAME      = "clint_profiles.db"
        const val DB_VERSION   = 8
        const val TABLE        = "profiles"
        const val MARKERS_TABLE = "video_thumbnail_markers"
        const val COL_POSITION = "position"
        const val COL_ID       = "id"
        const val COL_NAME     = "name"
        const val COL_COLOR    = "color"
        const val COL_TEMPORARY = "temporary"
        const val COL_MARKER_COLOR = "color"
        const val COL_MARKER_URL = "url"
        const val COL_MARKER_TITLE = "title"
        const val TAGS_TABLE = "marker_tags"
        const val TAG_LINKS_TABLE = "marker_tag_links"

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

        internal fun createMarkersTable(db: SQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE $MARKERS_TABLE (
                    profile_id TEXT NOT NULL,
                    material_key TEXT NOT NULL,
                    marked_at INTEGER NOT NULL,
                    $COL_MARKER_COLOR INTEGER NOT NULL DEFAULT 0,
                    $COL_MARKER_URL TEXT NOT NULL DEFAULT '',
                    $COL_MARKER_TITLE TEXT NOT NULL DEFAULT '',
                    PRIMARY KEY (profile_id, material_key)
                )"""
            )
        }

        /** Tagi są globalne (wspólne dla profili); powiązanie wskazuje film przez (profil, klucz materiału). */
        internal fun createTagTables(db: SQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS $TAGS_TABLE (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL UNIQUE COLLATE NOCASE,
                    color INTEGER NOT NULL DEFAULT 0,
                    sort_order INTEGER NOT NULL DEFAULT 0
                )"""
            )
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS $TAG_LINKS_TABLE (
                    profile_id TEXT NOT NULL,
                    material_key TEXT NOT NULL,
                    tag_id INTEGER NOT NULL,
                    PRIMARY KEY (profile_id, material_key, tag_id)
                )"""
            )
        }
    }
}
