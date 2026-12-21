package com.jhaiian.clint.browser.markers

import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import com.jhaiian.clint.profiles.ProfileDatabase
import com.jhaiian.clint.profiles.ProfileRepository
import java.util.Locale

/** [color] to ARGB wybrany przez użytkownika; 0 = bez własnego koloru. */
internal data class MarkerTag(val id: Long, val name: String, val color: Int = 0)

/** Jeden oznaczony film: kolor to numer slotu [MarkerPalette], punkty wynikają z koloru (1. = 4 pkt ... 4. = 1 pkt). */
internal data class MarkedVideo(
    val profile: String,
    val key: String,
    val url: String,
    val title: String,
    val markedAt: Long,
    val color: Int,
    val tags: List<MarkerTag>
) {
    val points: Int get() = MarkerScoring.points(color)
    val host: String get() = MarkerScoring.hostOf(url)
    /** Nazwa do pokazania na liście: tytuł filmu, a gdy go nie ma, adres. */
    val label: String get() = title.ifBlank { url }
}

internal object MarkerScoring {
    fun points(slot: Int): Int = MarkerPalette.SLOTS - MarkerPalette.slot(slot)

    fun hostOf(url: String): String =
        runCatching { Uri.parse(url).host }.getOrNull()?.removePrefix("www.")?.lowercase(Locale.ROOT).orEmpty()
}

internal enum class MarkedSort { NEWEST, OLDEST, COLOR, POINTS, TAG }

/** Kolory do wyboru dla tagu (ARGB); 0 w [MarkerTag.color] oznacza brak. */
internal val TAG_COLORS = intArrayOf(0xFFE5393B.toInt(), 0xFFFF8A00.toInt(), 0xFFF2B33D.toInt(), 0xFF20BE62.toInt(),
    0xFF2BB3C9.toInt(), 0xFF2F80ED.toInt(), 0xFF9B6BF2.toInt(), 0xFFE0559B.toInt())

/** Własna kolejność kolorów (który na górze, który 2., 3., 4.) zapisana jako np. "2,0,1,3". */
internal object MarkedVideosPrefs {
    const val PREF_SORT = "marked_videos_sort"
    const val PREF_COLOR_ORDER = "marked_videos_color_order"
    const val PREF_VIEW_GRID = "marked_videos_view_grid"
    /** true = film z którymkolwiek z wybranych tagów, false (domyślnie) = ze wszystkimi wybranymi. */
    const val PREF_TAG_MODE_ANY = "marked_videos_tag_mode_any"
    const val PREF_PANEL_TAB = "right_panel_tab"
    /** Tagi (id po przecinku) zaznaczone ostatnio w oknie oznaczania; są domyślnie zaznaczone przy następnym oznaczeniu. */
    const val PREF_DEFAULT_TAGS = "marker_default_tag_ids"

    fun defaultTags(prefs: SharedPreferences): Set<Long> =
        prefs.getString(PREF_DEFAULT_TAGS, null)?.split(',')?.mapNotNull { it.trim().toLongOrNull() }?.toSet().orEmpty()

    fun saveDefaultTags(prefs: SharedPreferences, ids: Collection<Long>) {
        prefs.edit().putString(PREF_DEFAULT_TAGS, ids.joinToString(",")).apply()
    }

    fun sort(prefs: SharedPreferences): MarkedSort =
        runCatching { MarkedSort.valueOf(prefs.getString(PREF_SORT, null) ?: "") }.getOrDefault(MarkedSort.NEWEST)

    fun colorOrder(prefs: SharedPreferences): List<Int> {
        MarkerPalette.count(prefs)
        val parsed = prefs.getString(PREF_COLOR_ORDER, null)?.split(',')?.mapNotNull { it.trim().toIntOrNull() }.orEmpty()
        val valid = parsed.filter { it in 0 until MarkerPalette.SLOTS }.distinct()
        return valid + (0 until MarkerPalette.SLOTS).filter { it !in valid }
    }

    fun saveColorOrder(prefs: SharedPreferences, order: List<Int>) {
        prefs.edit().putString(PREF_COLOR_ORDER, order.joinToString(",")).apply()
    }
}

internal fun sortMarkedVideos(list: List<MarkedVideo>, sort: MarkedSort, colorOrder: List<Int>): List<MarkedVideo> {
    val newestFirst = compareByDescending<MarkedVideo> { it.markedAt }
    return when (sort) {
        MarkedSort.NEWEST -> list.sortedWith(newestFirst)
        MarkedSort.OLDEST -> list.sortedBy { it.markedAt }
        MarkedSort.COLOR -> {
            val rank = colorOrder.withIndex().associate { it.value to it.index }
            list.sortedWith(compareBy<MarkedVideo> { rank[MarkerPalette.slot(it.color)] ?: Int.MAX_VALUE }.then(newestFirst))
        }
        MarkedSort.POINTS -> list.sortedWith(compareByDescending<MarkedVideo> { it.points }.then(newestFirst))
        // Grupowanie wg pierwszego (alfabetycznie) tagu; filmy bez tagów na końcu, w grupie od najnowszych.
        MarkedSort.TAG -> list.sortedWith(compareBy<MarkedVideo> { v -> v.tags.minOfOrNull { it.name.lowercase(Locale.ROOT) } ?: "\uFFFF" }.then(newestFirst))
    }
}

/** Dostęp do listy oznaczonych filmów i tagów. Wywołuj poza głównym wątkiem. */
internal object MarkedVideos {
    private fun db(context: Context) = ProfileRepository.database(context)

    fun list(context: Context, profile: String): List<MarkedVideo> {
        val database = db(context).readableDatabase
        val tagsByKey = mutableMapOf<String, MutableList<MarkerTag>>()
        database.rawQuery(
            "SELECT l.material_key, t.id, t.name, t.color FROM ${ProfileDatabase.TAG_LINKS_TABLE} l " +
                "JOIN ${ProfileDatabase.TAGS_TABLE} t ON t.id = l.tag_id WHERE l.profile_id = ? ORDER BY t.sort_order, t.id",
            arrayOf(profile)
        ).use { c -> while (c.moveToNext()) tagsByKey.getOrPut(c.getString(0)) { mutableListOf() }.add(MarkerTag(c.getLong(1), c.getString(2), c.getInt(3))) }
        return database.query(
            ProfileDatabase.MARKERS_TABLE,
            arrayOf("material_key", ProfileDatabase.COL_MARKER_URL, "marked_at", ProfileDatabase.COL_MARKER_COLOR, ProfileDatabase.COL_MARKER_TITLE),
            "profile_id = ?", arrayOf(profile), null, null, "marked_at DESC"
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val key = c.getString(0)
                    add(MarkedVideo(profile, key, c.getString(1), c.getString(4), c.getLong(2), c.getInt(3), tagsByKey[key].orEmpty()))
                }
            }
        }
    }

    fun allTags(context: Context): List<MarkerTag> =
        db(context).readableDatabase.query(ProfileDatabase.TAGS_TABLE, arrayOf("id", "name", "color"), null, null, null, null,
            "sort_order, id").use { c -> buildList { while (c.moveToNext()) add(MarkerTag(c.getLong(0), c.getString(1), c.getInt(2))) } }

    /** Zapisuje kolejność tagów: pozycja = miejsce na liście [orderedIds]; tagi spoza listy zostają na końcu. */
    fun setTagOrder(context: Context, orderedIds: List<Long>) {
        val database = db(context).writableDatabase
        database.beginTransaction()
        try {
            orderedIds.forEachIndexed { index, id ->
                database.update(ProfileDatabase.TAGS_TABLE, ContentValues().apply { put("sort_order", index + 1) }, "id = ?", arrayOf(id.toString()))
            }
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
    }

    /** Tworzy tag (nazwa unikalna bez względu na wielkość liter); przy istniejącej nazwie zwraca istniejący tag. */
    fun createTag(context: Context, rawName: String): MarkerTag? {
        val name = rawName.trim().replace(Regex("\\s+"), " ").take(MAX_TAG_LENGTH)
        if (name.isEmpty()) return null
        val database = db(context).writableDatabase
        // Nowy tag trafia na koniec listy.
        val last = database.rawQuery("SELECT COALESCE(MAX(sort_order), 0) FROM ${ProfileDatabase.TAGS_TABLE}", null)
            .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        database.insertWithOnConflict(ProfileDatabase.TAGS_TABLE, null, ContentValues().apply { put("name", name); put("sort_order", last + 1) },
            android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE)
        return database.query(ProfileDatabase.TAGS_TABLE, arrayOf("id", "name", "color"), "name = ? COLLATE NOCASE", arrayOf(name),
            null, null, null).use { c -> if (c.moveToFirst()) MarkerTag(c.getLong(0), c.getString(1), c.getInt(2)) else null }
    }

    /** Zmienia nazwę tagu. Zwraca false, gdy nazwa jest pusta albo zajęta przez inny tag. */
    fun renameTag(context: Context, tagId: Long, rawName: String): Boolean {
        val name = rawName.trim().replace(Regex("\\s+"), " ").take(MAX_TAG_LENGTH)
        if (name.isEmpty()) return false
        return runCatching {
            db(context).writableDatabase.update(ProfileDatabase.TAGS_TABLE, ContentValues().apply { put("name", name) },
                "id = ?", arrayOf(tagId.toString())) > 0
        }.getOrDefault(false)
    }

    fun setTitle(context: Context, profile: String, key: String, title: String) {
        db(context).writableDatabase.update(ProfileDatabase.MARKERS_TABLE,
            ContentValues().apply { put(ProfileDatabase.COL_MARKER_TITLE, title.trim().take(MAX_TITLE_LENGTH)) },
            "profile_id = ? AND material_key = ?", arrayOf(profile, key))
    }

    fun setTagColor(context: Context, tagId: Long, color: Int) {
        db(context).writableDatabase.update(ProfileDatabase.TAGS_TABLE, ContentValues().apply { put("color", color) },
            "id = ?", arrayOf(tagId.toString()))
    }

    /** Liczba filmów (we wszystkich profilach) oznaczonych danym tagiem. */
    fun tagUsage(context: Context): Map<Long, Int> =
        db(context).readableDatabase.rawQuery(
            "SELECT tag_id, COUNT(*) FROM ${ProfileDatabase.TAG_LINKS_TABLE} GROUP BY tag_id", null
        ).use { c -> buildMap { while (c.moveToNext()) put(c.getLong(0), c.getInt(1)) } }

    fun deleteTag(context: Context, tagId: Long) {
        val database = db(context).writableDatabase
        database.beginTransaction()
        try {
            database.delete(ProfileDatabase.TAG_LINKS_TABLE, "tag_id = ?", arrayOf(tagId.toString()))
            database.delete(ProfileDatabase.TAGS_TABLE, "id = ?", arrayOf(tagId.toString()))
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
    }

    fun setTag(context: Context, profile: String, keys: Collection<String>, tagId: Long, on: Boolean) {
        val database = db(context).writableDatabase
        database.beginTransaction()
        try {
            for (key in keys) {
                if (on) {
                    database.insertWithOnConflict(ProfileDatabase.TAG_LINKS_TABLE, null, ContentValues().apply {
                        put("profile_id", profile); put("material_key", key); put("tag_id", tagId)
                    }, android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE)
                } else {
                    database.delete(ProfileDatabase.TAG_LINKS_TABLE, "profile_id = ? AND material_key = ? AND tag_id = ?",
                        arrayOf(profile, key, tagId.toString()))
                }
            }
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
    }

    private val tagWriter = java.util.concurrent.Executors.newSingleThreadExecutor()

    /** Nadaje tagi świeżo oznaczonemu filmowi (w tle, po zapisie znacznika). */
    fun applyTagsAsync(context: Context, profile: String, key: String, tagIds: Collection<Long>) {
        if (tagIds.isEmpty()) return
        val app = context.applicationContext
        val ids = tagIds.toList()
        tagWriter.execute { runCatching { ids.forEach { setTag(app, profile, listOf(key), it, true) } } }
    }

    const val MAX_TAG_LENGTH = 24
    const val MAX_TITLE_LENGTH = 200
}

/**
 * Nazwa filmu: czyszczenie proponowanego tytułu z dopisku serwisu i zapamiętywanie poprawek użytkownika per serwis (host).
 * Reguła to końcówka, którą użytkownik usunął z proponowanego tytułu (np. " - NazwaSerwisu").
 */
internal object TitleRules {
    private fun key(host: String) = "marker_title_strip_$host"
    private val separators = "-–—|•:·"
    private val tail = Regex("""\s*[-–—|•:·]\s*[^-–—|•:·]{1,40}$""")

    fun suggest(prefs: SharedPreferences, host: String, raw: String): String {
        var title = raw.replace(Regex("\\s+"), " ").trim()
        val rule = prefs.getString(key(host), null)
        if (!rule.isNullOrEmpty() && title.endsWith(rule) && title.length > rule.length) return title.removeSuffix(rule).trim()
        // Bez reguły: odetnij ostatni dopisek tylko wtedy, gdy zawiera nazwę serwisu (np. „... - Xvideos”).
        val label = host.removePrefix("www.").substringBeforeLast('.').filter { it.isLetterOrDigit() }.lowercase(Locale.ROOT)
        val match = runCatching { tail.find(title) }.getOrNull()
        if (match != null && label.length >= 3) {
            val suffix = match.value.filter { it.isLetterOrDigit() }.lowercase(Locale.ROOT)
            if (suffix.contains(label) || label.contains(suffix) && suffix.length >= 3) {
                val cut = title.removeSuffix(match.value).trim()
                if (cut.length >= 3) title = cut
            }
        }
        return title.take(MarkedVideos.MAX_TITLE_LENGTH)
    }

    /** Gdy użytkownik skrócił tytuł od końca o dopisek po separatorze, zapamiętaj ten dopisek dla serwisu. */
    fun learn(prefs: SharedPreferences, host: String, before: String, after: String) {
        if (host.isEmpty()) return
        val removed = before.removePrefix(after.trim())
        if (before == removed || removed.length !in 2..45) return
        if (removed.trimStart().firstOrNull()?.let { it in separators } != true) return
        prefs.edit().putString(key(host), removed).apply()
    }
}
