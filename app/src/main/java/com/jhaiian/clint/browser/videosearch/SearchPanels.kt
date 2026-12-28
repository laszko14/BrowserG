package com.jhaiian.clint.browser.videosearch

/** Okno albo ekran otwarty nad wynikami; najwyżej jeden naraz. */
internal enum class SearchPanel { NONE, FILTERS, TAGS, SORT, SITES }

/** Stan filtrów w chwili otwarcia okna; przywraca go „Anuluj”. */
internal data class FilterState(val tags: TagChoice, val studios: List<String>, val categories: List<String>, val view: ViewFilter)

/** Gotowe przedziały długości, w minutach; 0 oznacza brak granicy. */
internal enum class LengthRange(val from: Int, val to: Int) {
    SHORT(0, 10), MIDDLE(10, 30), LONG(30, 0);

    companion object {
        fun of(view: ViewFilter): LengthRange? = if (!view.byDuration) null else entries.firstOrNull { it.from * 60 == view.minSec && it.to * 60 == view.maxSec }
    }
}

/** Kolejność pozycji do zaznaczania: ustalona przy otwarciu, żeby zaznaczana pozycja nie uciekała spod palca. */
internal object PickOrder {
    /**
     * [old]: dotychczasowa kolejność (pusta przy otwarciu), [first]: zaznaczone i ukryte, [all]: reszta od najczęstszych.
     * Znane pozycje zostają na swoich miejscach, nowe dochodzą na końcu, a te, których już nie ma, znikają.
     */
    fun merge(old: List<String>, first: List<String>, all: List<String>, key: (String) -> String): List<String> {
        val now = (first + all).distinctBy(key)
        val known = now.mapTo(HashSet(), key)
        return (old.filter { key(it) in known } + now).distinctBy(key)
    }
}

/** Ostatnie szukania pod polem. */
internal object HistoryPick {
    /** Wszystkie przy pustym polu, a przy wpisanym tekście te, które mają w sobie każde z wpisanych słów. */
    fun matching(history: List<SearchHistoryEntry>, typed: String): List<SearchHistoryEntry> {
        val words = VideoSearchMatcher.normalize(typed).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return if (typed.isBlank()) history else emptyList()
        return history.filter { entry -> text(entry.query).let { t -> words.all { it in t } } }
    }

    /** Same nazwy i słowa, bez „aktorka:” i „tytuł:”. */
    private fun text(entry: String): String {
        val form = SearchForm.parse(entry)
        return VideoSearchMatcher.normalize(SearchChips.restore(form).joinToString(" ") { it.name }.ifEmpty { form.main })
    }
}
