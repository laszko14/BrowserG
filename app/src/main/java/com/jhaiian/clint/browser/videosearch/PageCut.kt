package com.jhaiian.clint.browser.videosearch

/**
 * Ile początku strony filmu wystarczy przeczytać. Tagi, aktorki, kategorie i data stoją zwykle w pierwszej części kodu, a dalej są
 * już tylko polecane filmy i komentarze, które zajmują procesor na darmo. Pierwsze [LEARN] stron serwisu czytamy w całości
 * i sprawdzamy, od jakiej długości odczyt jest taki sam. Osobny obiekt dla każdego serwisu. Bez zależności od Androida.
 */
internal class PageCut {
    private val enough = ArrayList<Int>()
    private var usual: Set<FilmField>? = null
    private var misses = 0
    private var off = false

    /** Tyle znaków czytamy; null: całą stronę. */
    @get:Synchronized val limit: Int? get() = if (off || enough.size < LEARN) null else enough.max() * 3 / 2

    /** Dane z kodu [text] odczytane przez [reader], w całości albo z jego początku. */
    fun read(text: String, reader: (String) -> FilmInfo?): FilmInfo? {
        val max = limit
        if (max != null && text.length > max) {
            val part = reader(head(text, max))
            if (part != null && fields(part).containsAll(usual.orEmpty())) return part
            // Strona zbudowana inaczej niż wzorcowe: bezpieczniej przeczytać ją całą.
            synchronized(this) { if (++misses >= MAX_MISSES) off = true }
            return reader(text)
        }
        val full = reader(text) ?: return null
        if (max == null && text.length > STEPS.first()) learn(text, full, reader)
        return full
    }

    private fun learn(text: String, full: FilmInfo, reader: (String) -> FilmInfo?) {
        synchronized(this) { if (off || enough.size >= LEARN) return }
        val size = STEPS.firstOrNull { it < text.length && same(reader(head(text, it)), full) }
        synchronized(this) {
            if (size == null) { off = true; return }
            enough += size
            usual = usual?.intersect(fields(full)) ?: fields(full)
        }
    }

    /** Początek [text] do granicy znacznika, żeby nie zostawić połowy linku. */
    private fun head(text: String, max: Int): String = text.lastIndexOf('<', max).let { text.substring(0, if (it > 0) it else max) }

    private fun same(a: FilmInfo?, b: FilmInfo): Boolean =
        a != null && a.tags == b.tags && a.people == b.people && a.categories == b.categories && a.added == b.added && a.duration == b.duration

    companion object {
        const val LEARN = 3
        private const val MAX_MISSES = 3
        private val STEPS = listOf(24_000, 48_000, 96_000, 160_000, 260_000)

        fun fields(info: FilmInfo): Set<FilmField> = setOfNotNull(
            FilmField.TAGS.takeIf { info.tags.names.isNotEmpty() }, FilmField.PEOPLE.takeIf { info.people.names.isNotEmpty() },
            FilmField.DATE.takeIf { info.added != null }, FilmField.CATEGORIES.takeIf { info.categories.names.isNotEmpty() })
    }
}
