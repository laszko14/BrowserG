package com.jhaiian.clint.browser.videosearch

/**
 * Wpisane zapytanie rozłożone na części: [text] idzie do stron i do oceny trafności (bez cudzysłowów i wykluczeń), a frazy
 * z cudzysłowów ([phrases]) i słowa z minusem ([excluded]) filtrują gotową listę. Strony różnie rozumieją taką składnię,
 * więc jej nie dostają.
 */
internal class SearchQuery private constructor(val text: String, val phrases: List<String>, val excluded: List<String>) {
    companion object {
        private const val QUOTES = "\"„“”«»"
        // Minus liczy się tylko na początku słowa („x-ray” i samotne „-” to zwykły tekst).
        private val PART = Regex("([-−])?(?:[$QUOTES]([^$QUOTES]+)[$QUOTES]|([\\p{L}\\p{N}]\\S*))|\\S+")
        private val QUOTE = Regex("[$QUOTES]")

        /** [optional]: pole dodatkowe, które może zawierać same wykluczenia albo nic. */
        fun parse(input: String, optional: Boolean = false): SearchQuery {
            val raw = input.trim()
            val words = ArrayList<String>()
            val phrases = ArrayList<String>()
            val excluded = ArrayList<String>()
            for (m in PART.findAll(raw)) {
                val quoted = m.groupValues[2]
                val body = quoted.ifEmpty { m.groupValues[3] }
                val term = VideoSearchMatcher.normalize(body)
                if (m.groupValues[1].isNotEmpty() && term.isNotEmpty()) { excluded += term; continue }
                if (quoted.isNotEmpty() && term.isNotEmpty()) phrases += term
                words += body.ifEmpty { m.value }.replace(QUOTE, " ").trim()
            }
            val text = words.filter { it.isNotEmpty() }.joinToString(" ")
            // Same wykluczenia to nie zapytanie: szukamy wtedy dosłownie tego, co wpisano.
            return if (text.isEmpty() && !optional) SearchQuery(raw, emptyList(), emptyList()) else SearchQuery(text, phrases.distinct(), excluded.distinct())
        }

        /** Lista słów i fraz w cudzysłowach z pola „Bez słów”; przecinki i minusy są dozwolone. */
        fun terms(input: String): List<String> = PART.findAll(input.replace(',', ' ').replace(';', ' '))
            .map { m -> VideoSearchMatcher.normalize(m.groupValues[2].ifEmpty { m.groupValues[3].ifEmpty { m.value } }) }
            .filter { it.isNotEmpty() }.distinct().toList()
    }
}

/** Filtry gotowej listy; nic nie pobierają i nie zmieniają wyników, tylko ukrywają pozycje. */
internal data class ViewFilter(
    val minSec: Int = 0,
    /** 0 = bez górnej granicy. */
    val maxSec: Int = 0,
    /** Słowa i frazy tak, jak je wpisano. */
    val excluded: String = "",
    /** Ukryj filmy bez podanej długości; bez tego zostają na liście także przy filtrze długości. */
    val onlyKnownDuration: Boolean = false,
    /** Tylko filmy znalezione na co najmniej dwóch stronach; działa przy włączonym scalaniu. */
    val severalSites: Boolean = false
) {
    val byDuration: Boolean get() = minSec > 0 || maxSec > 0
    val active: Boolean get() = this != ViewFilter()

    /** Pozycje, które zostają. Grupa to jeden film, więc wystarczy pasująca długość albo fraza na jednej ze stron. */
    fun apply(rows: List<ResultRow>, query: SearchQuery, merged: Boolean): List<ResultRow> {
        val without = (query.excluded + SearchQuery.terms(excluded)).map { " $it " }
        val phrases = query.phrases.map { " $it " }
        if (!active && without.isEmpty() && phrases.isEmpty()) return rows
        return rows.filter { row ->
            val members = row.members
            durationFits(members) && (!severalSites || !merged || row.sites > 1) && run {
                if (without.isEmpty() && phrases.isEmpty()) return@run true
                // Wykluczenia i frazy sprawdzamy też w tagach, jeśli strona je podała.
                val titles = members.map { m -> " ${m.normalizedTitle} " + m.tags.joinToString("") { "| ${VideoSearchMatcher.normalize(it)} " } }
                without.none { w -> titles.any { w in it } } && phrases.all { p -> titles.any { p in it } }
            }
        }
    }

    private fun durationFits(members: List<SearchResult>): Boolean {
        val known = members.filter { it.durationSec > 0 }
        if (known.isEmpty()) return !onlyKnownDuration
        return !byDuration || known.any { it.durationSec >= minSec && (maxSec == 0 || it.durationSec <= maxSec) }
    }

    companion object {
        /** Granice z pól w minutach; zamienione miejscami są poprawiane. */
        fun minutes(from: String, to: String): Pair<Int, Int> {
            val a = (from.toIntOrNull() ?: 0).coerceIn(0, 1440) * 60
            val b = (to.toIntOrNull() ?: 0).coerceIn(0, 1440) * 60
            return if (b in 1 until a) b to a else a to b
        }
    }
}
