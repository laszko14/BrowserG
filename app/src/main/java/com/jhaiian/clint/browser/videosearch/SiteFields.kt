package com.jhaiian.clint.browser.videosearch

import android.content.SharedPreferences

/** Dane filmu, które strona może podawać na liście albo na stronie filmu. [FilmStore] zapisuje numery, więc nowe dopisuj na końcu. */
internal enum class FilmField { TAGS, PEOPLE, STUDIOS, DESCRIPTION, DATE, CATEGORIES }

/**
 * Gdzie strona podaje które dane, według „Sprawdź stronę” ([at]). To wskazówka: „brak” obowiązuje przez [KEEP_MS] albo do
 * chwili, gdy zwykłe szukanie jednak znajdzie to pole. [channels]: kanały tej strony okazały się wytwórniami.
 */
internal data class SiteFields(val at: Long = 0L, val list: Set<FilmField> = emptySet(), val film: Set<FilmField> = emptySet(), val channels: Boolean = false) {
    /** Czy strona filmu na pewno nie podaje [field]. */
    fun lacks(field: FilmField, now: Long): Boolean = at > 0L && now - at in 0..KEEP_MS && field !in film && at >= (SINCE[field] ?: 0L)

    fun encode(): String = listOf(at, list.joinToString(","), film.joinToString(","), if (channels) 1 else 0).joinToString("|")

    companion object {
        /** Od 0.9.81 (25.12.2026) opis czytamy też z podpisanego wiersza, od 0.9.84 (26.12.2026) datę, a od 0.9.96 (29.12.2026) kategorie osobno od tagów, więc wcześniejszy ich brak nic nie znaczy. */
        private val SINCE = mapOf(FilmField.DESCRIPTION to 1_798_156_800_000L, FilmField.DATE to 1_798_243_200_000L, FilmField.CATEGORIES to 1_798_502_400_000L)
        const val KEEP_MS = 30L * 24 * 3_600_000L

        fun parse(text: String): SiteFields {
            val p = text.split('|')
            fun set(i: Int) = p.getOrNull(i).orEmpty().split(',').mapNotNull { n -> FilmField.entries.firstOrNull { it.name == n } }.toSet()
            return SiteFields(p[0].toLongOrNull() ?: 0L, set(1), set(2), p.getOrNull(3) == "1")
        }
    }
}

/** Zapis [SiteFields]; należy do ustawień nauczonych, więc „Cofnij” przywraca też jego. */
internal object SiteFieldsStore {
    fun get(prefs: SharedPreferences, id: String): SiteFields = SiteFields.parse(SiteProfileStore.text(prefs, SiteProfileStore.PREF_FIELDS, id))

    fun save(prefs: SharedPreferences, id: String, value: SiteFields?) = SiteProfileStore.saveText(prefs, SiteProfileStore.PREF_FIELDS, id, value?.encode())

    /** Zwykłe szukanie znalazło na stronach filmów pola [found] albo dowód, że kanały to wytwórnie. */
    fun seen(prefs: SharedPreferences, id: String, found: Set<FilmField>, channels: Boolean) {
        val old = get(prefs, id)
        val next = old.copy(film = if (old.at > 0L) old.film + found else old.film, channels = old.channels || channels)
        if (next != old) save(prefs, id, next)
    }
}
