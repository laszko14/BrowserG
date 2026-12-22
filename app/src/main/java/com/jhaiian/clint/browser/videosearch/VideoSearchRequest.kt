package com.jhaiian.clint.browser.videosearch

/** Czego dotyczy wpisany tekst. [ALL] to zwykłe szukanie w tytułach z tolerancją literówek. */
internal enum class SearchMode { ALL, PERSON, TITLE, TAG }

/** Skąd wiadomo, że film pasuje do szukanej osoby lub tagu. [NONE] w trybach, które tego nie sprawdzają. */
internal enum class Proof {
    NONE, TITLE, SECTION, FIELD,
    /** Osoba i tagi się zgadzają, ale w tytule brakuje szukanych słów. */
    NO_WORDS,
    /** Strona nie podaje osoby albo tagu, więc nie da się potwierdzić ani wykluczyć. */
    UNSURE,
    /** Strona wskazuje kogoś innego. */
    OTHER;

    val confirmed: Boolean get() = this != UNSURE && !hidden
    /** Film nie pasuje; można go obejrzeć w zwiniętej sekcji. */
    val hidden: Boolean get() = this == OTHER || this == NO_WORDS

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
            SearchMode.TITLE -> "tytuł: ${main.trim()} ${extra.trim()}".trim()
            SearchMode.TAG -> "tagi:\"${names.joinToString(", ")}\" ${extra.trim()}".trim()
            SearchMode.PERSON -> "aktorka:\"${names.joinToString(if (any && names.size > 1) " | " else ", ")}\" ${extra.trim()}".trim()
        }
    }

    /** Nazwy zapisane w tym szukaniu, do rozpoznawania następnym razem. */
    val people: List<String> get() = if (mode == SearchMode.PERSON) parts(main) else emptyList()
    val tagNames: List<String> get() = if (mode == SearchMode.TAG) parts(main) else if (mode == SearchMode.ALL) emptyList() else hashes(extra).first

    companion object {
        private val HASH = Regex("(?<!\\S)#(?:\"([^\"]+)\"|([^\\s#\"]+))")

        /** Tagi z `#` i tekst bez nich. */
        fun hashes(text: String): Pair<List<String>, String> {
            val found = ArrayList<String>()
            val rest = HASH.replace(text) { m -> found += m.groupValues[1].ifEmpty { m.groupValues[2] }; " " }
            return found.filter { VideoSearchMatcher.normalize(it).isNotEmpty() } to rest.trim().replace(Regex("\\s+"), " ")
        }

        private val PERSON = Regex("^(?:aktorka|aktorki|aktor|actress|actor):\\s*(?:[\"„“”]([^\"„“”]*)[\"„“”]|(\\S+))\\s*(.*)$", RegexOption.IGNORE_CASE)
        private val TITLE = Regex("^(?:tytuł|tytul|title):\\s*(.+)$", RegexOption.IGNORE_CASE)
        private val TAG = Regex("^(?:tagi|tags|tag):\\s*(?:\"([^\"]*)\"\\s*(.*)|(.+))$", RegexOption.IGNORE_CASE)

        fun parse(text: String): SearchForm {
            val t = text.trim()
            PERSON.find(t)?.let { m ->
                val names = m.groupValues[1].ifEmpty { m.groupValues[2] }
                if (parts(names).isNotEmpty()) return SearchForm(SearchMode.PERSON, parts(names).joinToString(", "), m.groupValues[3].trim(), '|' in names)
            }
            TITLE.find(t)?.let { m ->
                val (tags, words) = hashes(m.groupValues[1])
                if (words.isNotEmpty()) return SearchForm(SearchMode.TITLE, words, tags.joinToString(" ") { if (' ' in it) "#\"$it\"" else "#$it" })
            }
            TAG.find(t)?.let { m ->
                parts(m.groupValues[1].ifEmpty { m.groupValues[3] }).takeIf { it.isNotEmpty() }?.let { return SearchForm(SearchMode.TAG, it.joinToString(", "), m.groupValues[2].trim()) }
            }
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
    /** Szukane osoby, a bez nich tagi: film musi pasować do każdej z tych nazw. */
    val targets: List<String> = when (mode) {
        SearchMode.PERSON, SearchMode.TAG -> SearchForm.parts(form.main)
        SearchMode.TITLE -> form.tagNames
        SearchMode.ALL -> emptyList()
    }
    /** Tagi wymagane dodatkowo w trybie osoby (`#tag`). */
    val tags: List<String> = if (mode == SearchMode.PERSON) form.tagNames else emptyList()
    /** Pozostałe słowa: frazy i wykluczenia filtrują gotową listę. */
    val words: SearchQuery = when (mode) {
        SearchMode.PERSON, SearchMode.TAG -> SearchQuery.parse(SearchForm.hashes(form.extra).second, optional = true)
        SearchMode.TITLE -> SearchQuery.parse(form.main, optional = true)
        SearchMode.ALL -> SearchQuery.parse(form.main)
    }

    /** Tekst dla wyszukiwarek stron: osoba, słowa z tytułu albo tag. Resztą zawężamy listę dopiero u nas. */
    val siteText: String get() = if (mode == SearchMode.TITLE) words.text else targets.firstOrNull() ?: words.text
    val anyTarget: Boolean get() = form.any && targets.size > 1
    val isEmpty: Boolean get() = siteText.isBlank()
    /** Czy wyniki dzielą się na potwierdzone, niepotwierdzone i ukryte. */
    val sorted: Boolean get() = targets.isNotEmpty() || mode == SearchMode.TITLE
    /** Wszystko, co wpisano, do scalania (słowa zapytania są w większości tytułów). */
    val everything: String get() = (targets + tags + words.text).filter { it.isNotBlank() }.joinToString(" ")
    /** Teksty do ukrycia w logu. */
    val secrets: List<String> get() = (targets + tags + words.text + words.phrases + words.excluded).filter { it.isNotBlank() }.distinct()

    /** Drugie zapytanie obok samego nazwiska: ze słowami z tytułu, bo szukany film bywa dalej niż na pierwszych stronach listy. */
    val narrowText: String? get() = if (mode == SearchMode.PERSON && words.text.isNotBlank()) "$siteText ${words.text}" else null

    /** Zapytanie zapasowe, gdy pierwsze nie dało żadnego potwierdzonego filmu: z nazwiskiem zapisanym łącznie. */
    val fallbackText: String? get() {
        if (mode != SearchMode.PERSON || targets.size != 1) return null
        return VideoSearchMatcher.tokens(siteText).takeIf { it.size > 1 }?.joinToString("")
    }

    /**
     * Ocena filmu w trybie osoby, tytułu i tagu. [sections]: numery szukanych nazw, w których działach film jest. Null, gdy film
     * niczym nie pasuje; [side] to film z listy bocznej, który liczy się tylko z własnym dowodem.
     */
    fun judge(title: String, people: List<String>, labels: List<String>, sections: Set<Int>, side: Boolean): Judged? {
        val each = targets.indices.map { i -> if (i in sections) Proof.SECTION else judgeOne(i, title, people, labels) }
        var proof = if (each.isEmpty()) Proof.NONE else if (anyTarget) each.minBy { rank(it) } else each.maxBy { rank(it) }
        if (proof.confirmed && tags.any { tagProof(it, title, labels) == Proof.UNSURE }) proof = Proof.UNSURE
        if (words.text.isNotBlank() && !VideoSearchMatcher.hasAll(words.text, title)) {
            // Przy znanej osobie warto pokazać i te filmy; sam tytuł bez choć jednego wspólnego słowa to przypadkowy wynik.
            if (!proof.confirmed || side || (mode == SearchMode.TITLE && !VideoSearchMatcher.hasAny(words.text, title))) return null
            proof = Proof.NO_WORDS
        }
        if (side && !proof.confirmed) return null
        val near = proof == Proof.UNSURE && mode == SearchMode.PERSON && targets.any { NameMatcher.title(it, title) == NameFit.MAYBE }
        val score = when (proof) {
            Proof.TITLE -> 1f
            Proof.SECTION, Proof.FIELD -> 0.97f
            Proof.OTHER -> 0.2f
            Proof.NO_WORDS -> 0.4f
            Proof.NONE -> VideoSearchMatcher.score(words.text, title)
            else -> if (near) 0.7f else 0.5f
        }
        return Judged(proof, if (side) score - 0.15f else score)
    }

    /** Dowód dla jednej z szukanych nazw, bez działów. */
    fun judgeOne(i: Int, title: String, people: List<String>, labels: List<String>): Proof =
        if (mode == SearchMode.PERSON) personProof(targets[i], title, people, labels) else tagProof(targets[i], title, labels)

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
        fun plain(text: String) = SearchRequest(SearchForm(SearchMode.ALL, text))
    }
}
