package com.jhaiian.clint.browser.videosearch

import org.json.JSONObject

/** Grupa kart przeglądarki, do której można dołożyć filmy. */
internal data class FilmGroup(val id: String, val name: String, val color: Int)

/** Grupy do wyboru: [current] to grupa karty otwartej w przeglądarce (null, gdy karta nie jest w grupie), [others] to pozostałe. */
internal data class FilmGroups(val enabled: Boolean = true, val current: FilmGroup? = null, val others: List<FilmGroup> = emptyList())

/** Dokąd otworzyć filmy w tle. */
internal sealed interface FilmTarget {
    /** Zwykłe karty bez grupy. */
    data object Loose : FilmTarget
    data class Group(val id: String) : FilmTarget
    data class NewGroup(val name: String) : FilmTarget
}

/** Wynik otwarcia w tle: ile kart powstało i w jakiej grupie (null: bez grupy). */
internal class FilmsOpened(val count: Int, val group: FilmGroup?)

/** Karty przeglądarki leżącej pod wyszukiwarką. [open] zwraca null, gdy przeglądarka nie może teraz otworzyć kart. */
internal class FilmTabs(val groups: () -> FilmGroups, val open: (List<SearchResult>, FilmTarget) -> FilmsOpened?)

/** Zaznaczone filmy: adres → film, w kolejności zaznaczania. */
internal object FilmPicks {
    fun toggle(picked: Map<String, SearchResult>, film: SearchResult): Map<String, SearchResult> =
        if (film.url in picked) picked - film.url else picked + (film.url to film)

    /** Scalona pozycja to jeden film: zaznacza się jej główna strona, a odznaczają wszystkie. */
    fun toggle(picked: Map<String, SearchResult>, row: ResultRow): Map<String, SearchResult> =
        if (has(picked, row)) picked - row.members.map { it.url }.toSet() else picked + (row.primary.url to row.primary)

    fun has(picked: Map<String, SearchResult>, row: ResultRow): Boolean = picked.isNotEmpty() && row.members.any { it.url in picked }

    /** Nazwa nowej grupy: to, czego szukano. */
    fun groupName(form: SearchForm, maxLength: Int): String =
        SearchChips.restore(form).filter { it.kind != PartKind.EXCLUDED }.joinToString(" ") { it.name }.ifBlank { form.main }.trim().take(maxLength).trim()
}

/** Miejsce na liście wyników: film u góry ekranu, numer pozycji listy i przesunięcie w pikselach. */
internal data class ListPlace(val url: String, val index: Int, val offset: Int) {
    fun toJson(): String = JSONObject().put("u", url).put("i", index).put("o", offset).toString()

    /**
     * Numer pozycji listy, od której zacząć. Najpierw szuka filmu w [rows], bo po ponownym scaleniu mógł się przesunąć;
     * [before] to liczba pozycji nad pierwszym filmem, a [columns] to liczba filmów w jednej pozycji.
     * Od filmu [undatedFrom] zaczyna się część „Bez daty”: nagłówek jest pozycją, a siatka liczy rzędy od nowa.
     */
    fun find(rows: List<ResultRow>, before: Int, columns: Int = 1, undatedFrom: Int = -1): Int {
        val at = if (url.isEmpty()) -1 else rows.indexOfFirst { r -> r.members.any { it.url == url } }
        return when {
            at < 0 -> index
            undatedFrom < 0 || at < undatedFrom -> before + at / columns
            else -> before + (undatedFrom + columns - 1) / columns + 1 + (at - undatedFrom) / columns
        }
    }

    companion object {
        fun parse(text: String): ListPlace? = runCatching {
            val o = JSONObject(text)
            ListPlace(o.optString("u"), o.optInt("i"), o.optInt("o"))
        }.getOrNull()
    }
}

/**
 * Wyszukiwarka zostawiona na czas oglądania filmu. Otwarcie filmu zamyka jej ekran, bo przeglądarka ma tryb `singleTask`,
 * dlatego cały stan (wyniki, filtry, rozwinięcia, miejsce na liście) czeka tutaj na powrót.
 */
internal object VideoSearchKeep {
    var controller: VideoSearchController? = null
}
