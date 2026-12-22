package com.jhaiian.clint.browser.videosearch

/** Czego dotyczy wpisany tekst. [ALL] to zwykłe szukanie w tytułach z tolerancją literówek. */
internal enum class SearchMode { ALL, PERSON, TITLE, TAG }

/** Skąd wiadomo, że film pasuje do szukanej osoby lub tagu. [NONE] w trybach, które tego nie sprawdzają. */
internal enum class Proof {
    NONE, TITLE, SECTION, FIELD,
    /** Strona nie podaje osoby albo tagu, więc nie da się potwierdzić ani wykluczyć. */
    UNSURE,
    /** Strona wskazuje kogoś innego. */
    OTHER;

    val confirmed: Boolean get() = this != UNSURE && this != OTHER

    companion object {
        fun parse(value: String): Proof = entries.firstOrNull { it.name == value } ?: NONE
    }
}

/**
 * Pola ekranu wyszukiwania. [toText] daje zapis do historii i ostatnich wyników, np. `aktorka:"Jan Nowak" koncert #lata80`;
 * [parse] odtwarza z niego pola. Zwykły tekst to tryb [SearchMode.ALL], więc stare wpisy działają bez zmian.
 */
internal data class SearchForm(val mode: SearchMode = SearchMode.ALL, val main: String = "", val extra: String = "", val any: Boolean = false) {
    fun toText(): String {
        val names = parts(main)
        return when (mode) {
            SearchMode.ALL -> main.trim()
            SearchMode.TITLE -> "tytuł: ${main.trim()}"
            SearchMode.TAG -> "tagi:\"${names.joinToString(", ")}\""
            SearchMode.PERSON -> "aktorka:\"${names.joinToString(if (any && names.size > 1) " | " else ", ")}\" ${extra.trim()}".trim()
        }
    }

    companion object {
        private val PERSON = Regex("^(?:aktorka|aktorki|aktor|actress|actor):\\s*(?:[\"„“”]([^\"„“”]*)[\"„“”]|(\\S+))\\s*(.*)$", RegexOption.IGNORE_CASE)
        private val TITLE = Regex("^(?:tytuł|tytul|title):\\s*(.+)$", RegexOption.IGNORE_CASE)
        private val TAG = Regex("^(?:tagi|tags|tag):\\s*(.+)$", RegexOption.IGNORE_CASE)

        fun parse(text: String): SearchForm {
            val t = text.trim()
            PERSON.find(t)?.let { m ->
                val names = m.groupValues[1].ifEmpty { m.groupValues[2] }
                if (parts(names).isNotEmpty()) return SearchForm(SearchMode.PERSON, parts(names).joinToString(", "), m.groupValues[3].trim(), '|' in names)
            }
            TITLE.find(t)?.let { return SearchForm(SearchMode.TITLE, it.groupValues[1].trim()) }
            TAG.find(t)?.let { m -> parts(m.groupValues[1]).takeIf { it.isNotEmpty() }?.let { return SearchForm(SearchMode.TAG, it.joinToString(", ")) } }
            return SearchForm(SearchMode.ALL, t)
        }

        /** Nazwy rozdzielone przecinkiem, średnikiem lub kreską, bez cudzysłowów i #. */
        fun parts(text: String): List<String> = text.split(',', ';', '|').map { it.replace(Regex("[\"„“”#]"), " ").trim().replace(Regex("\\s+"), " ") }
            .filter { VideoSearchMatcher.normalize(it).isNotEmpty() }.distinctBy { VideoSearchMatcher.normalize(it) }.take(MAX_NAMES)

        const val MAX_NAMES = 4
    }
}

/** Ocena jednego filmu: [score] 0..1 do sortowania. */
internal data class Judged(val proof: Proof, val score: Float)

/** Zapytanie gotowe do szukania: co wysłać stronom i jak ocenić filmy. Bez zależności od Androida. */
internal class SearchRequest(val form: SearchForm) {
    val mode: SearchMode get() = form.mode
    /** Szukane osoby albo tagi (zależnie od trybu); mają swoje działy na stronach. */
    val targets: List<String> = if (mode == SearchMode.PERSON || mode == SearchMode.TAG) SearchForm.parts(form.main) else emptyList()
    /** Tagi wymagane dodatkowo w trybie osoby (`#tag`). */
    val tags: List<String>
    /** Pozostałe słowa: frazy i wykluczenia filtrują gotową listę. */
    val words: SearchQuery

    init {
        val found = ArrayList<String>()
        words = when (mode) {
            SearchMode.PERSON -> SearchQuery.parse(HASH.replace(form.extra) { m -> found += m.groupValues[1].ifEmpty { m.groupValues[2] }; " " }, optional = true)
            SearchMode.TAG -> SearchQuery.parse("", optional = true)
            else -> SearchQuery.parse(form.main)
        }
        tags = found.filter { VideoSearchMatcher.normalize(it).isNotEmpty() }
    }

    /** Tekst dla wyszukiwarek stron: sama osoba lub tag, bo dodatkowe słowa zawężają listę dopiero u nas. */
    val siteText: String get() = targets.firstOrNull() ?: words.text
    val anyTarget: Boolean get() = form.any && targets.size > 1
    val isEmpty: Boolean get() = siteText.isBlank()
    /** Czy wyniki dzielą się na potwierdzone, niepotwierdzone i ukryte. */
    val sorted: Boolean get() = targets.isNotEmpty()
    /** Wszystko, co wpisano, do scalania (słowa zapytania są w większości tytułów). */
    val everything: String get() = (targets + tags + words.text).filter { it.isNotBlank() }.joinToString(" ")
    /** Teksty do ukrycia w logu. */
    val secrets: List<String> get() = (targets + tags + words.text + words.phrases + words.excluded).filter { it.isNotBlank() }.distinct()

    /** Zapytanie zapasowe, gdy pierwsze nie dało żadnego potwierdzonego filmu: ze słowami albo z nazwiskiem zapisanym łącznie. */
    val fallbackText: String? get() {
        if (mode != SearchMode.PERSON || targets.size != 1) return null
        if (words.text.isNotBlank()) return "$siteText ${words.text}"
        return VideoSearchMatcher.tokens(siteText).takeIf { it.size > 1 }?.joinToString("")
    }

    /**
     * Ocena filmu w trybie osoby i tagu. [sections]: numery szukanych nazw, w których działach film jest. Null, gdy film
     * nie ma wymaganych słów; [side] to film z listy bocznej, który liczy się tylko z własnym dowodem.
     */
    fun judge(title: String, people: List<String>, labels: List<String>, sections: Set<Int>, side: Boolean): Judged? {
        if (words.text.isNotBlank() && !VideoSearchMatcher.hasAll(words.text, (listOf(title) + labels).joinToString(" "))) return null
        val each = targets.indices.map { i -> if (i in sections) Proof.SECTION else judgeOne(i, title, people, labels) }
        var proof = if (anyTarget) each.minBy { rank(it) } else each.maxBy { rank(it) }
        if (proof.confirmed && tags.any { tagProof(it, title, labels) == Proof.UNSURE }) proof = Proof.UNSURE
        if (side && !proof.confirmed) return null
        val near = proof == Proof.UNSURE && mode == SearchMode.PERSON && targets.any { NameMatcher.title(it, title) == NameFit.MAYBE }
        val score = when (proof) {
            Proof.TITLE -> 1f
            Proof.SECTION, Proof.FIELD -> 0.97f
            Proof.OTHER -> 0.2f
            else -> if (near) 0.7f else 0.5f
        }
        return Judged(proof, if (side) score - 0.15f else score)
    }

    /** Dowód dla jednej z szukanych nazw, bez działów. */
    fun judgeOne(i: Int, title: String, people: List<String>, labels: List<String>): Proof =
        if (mode == SearchMode.TAG) tagProof(targets[i], title, labels) else personProof(targets[i], title, people, labels)

    private fun rank(p: Proof): Int = when (p) {
        Proof.UNSURE -> 1
        Proof.OTHER -> 2
        else -> 0
    }

    private fun personProof(name: String, title: String, people: List<String>, labels: List<String>): Proof {
        val field = people.maxOfOrNull { NameMatcher.person(name, it) } ?: NameFit.NO
        if (field == NameFit.YES) return Proof.FIELD
        val inTitle = NameMatcher.title(name, title)
        if (inTitle == NameFit.YES) return Proof.TITLE
        // Część stron trzyma osoby w tagach; liczy się tylko tag, który jest całą nazwą.
        if (labels.any { NameMatcher.person(name, it) == NameFit.YES }) return Proof.FIELD
        if (field == NameFit.MAYBE || inTitle == NameFit.MAYBE) return Proof.UNSURE
        return if (people.isNotEmpty() || NameMatcher.someoneElse(name, title)) Proof.OTHER else Proof.UNSURE
    }

    private fun tagProof(tag: String, title: String, labels: List<String>): Proof {
        val t = VideoSearchMatcher.normalize(tag)
        val joined = t.replace(" ", "")
        if (labels.any { VideoSearchMatcher.normalize(it).replace(" ", "") == joined }) return Proof.FIELD
        return if (" $t " in " ${VideoSearchMatcher.normalize(title)} ") Proof.TITLE else Proof.UNSURE
    }

    companion object {
        private val HASH = Regex("(?<!\\S)#(?:\"([^\"]+)\"|([^\\s#\"]+))")

        fun plain(text: String) = SearchRequest(SearchForm(SearchMode.ALL, text))
    }
}
