package com.jhaiian.clint.browser.videosearch

/** Jeden włączony filtr gotowej listy: tyle etykiet stoi pod polem i taką liczbę pokazuje przycisk „Filtry”. */
internal sealed interface ActiveFilter {
    data class Studio(val name: String) : ActiveFilter
    data class Category(val name: String) : ActiveFilter
    data class Tag(val name: String) : ActiveFilter
    data class Word(val stored: String) : ActiveFilter
    data class HiddenTag(val name: String) : ActiveFilter
    /** Granice w minutach; 0 oznacza brak granicy. */
    data class Duration(val from: Int, val to: Int) : ActiveFilter
    data class WithoutWords(val text: String) : ActiveFilter
    data object KnownDuration : ActiveFilter
    data object SeveralSites : ActiveFilter

    companion object {
        /** [merged]: bez łączenia filmów „na dwóch stronach” nic nie zmienia, więc się nie liczy. */
        fun of(studios: List<String>, categories: List<String>, tags: List<String>, words: List<String>, hidden: List<String>, view: ViewFilter, merged: Boolean): List<ActiveFilter> = buildList {
            studios.forEach { add(Studio(it)) }
            categories.forEach { add(Category(it)) }
            tags.forEach { add(Tag(it)) }
            words.forEach { add(Word(it)) }
            if (view.byDuration) add(Duration(view.minSec / 60, view.maxSec / 60))
            if (view.onlyKnownDuration) add(KnownDuration)
            if (view.severalSites && merged) add(SeveralSites)
            hidden.forEach { add(HiddenTag(it)) }
            if (view.excluded.isNotBlank()) add(WithoutWords(view.excluded.trim()))
        }

        /** Filtry listy bez [gone]; tagi, kategorie i wytwórnie są trzymane osobno, więc ich nie dotyczy. */
        fun without(view: ViewFilter, gone: ActiveFilter): ViewFilter = when (gone) {
            is Duration -> view.copy(minSec = 0, maxSec = 0)
            is WithoutWords -> view.copy(excluded = "")
            KnownDuration -> view.copy(onlyKnownDuration = false)
            SeveralSites -> view.copy(severalSites = false)
            is Studio, is Category, is Tag, is Word, is HiddenTag -> view
        }
    }
}
