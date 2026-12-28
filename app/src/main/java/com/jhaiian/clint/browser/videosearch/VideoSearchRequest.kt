package com.jhaiian.clint.browser.videosearch

/** Czego dotyczy wpisany tekst. [ALL] to zwykłe szukanie w tytułach z tolerancją literówek. */
internal enum class SearchMode { ALL, PERSON, TITLE, TAG, CATEGORY }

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
        /** Dowód z opisu filmu (do 0.9.96) już nic nie znaczy, więc taki zapamiętany film trzeba sprawdzić od nowa. */
        fun parse(value: String): Proof = entries.firstOrNull { it.name == value } ?: if (value == "DESCRIPTION") UNSURE else NONE
    }
}

/**
 * Pola ekranu wyszukiwania. [toText] daje zapis do historii i ostatnich wyników, np. `aktorka:"Jan Nowak" koncert #lata80 ~Koncerty`;
 * [parse] odtwarza z niego pola. Zwykły tekst to tryb [SearchMode.ALL], więc stare wpisy działają bez zmian. Wytwórnie z wpisów sprzed 0.9.97:
 * szukana sama staje się słowami z tytułu, a dodatkowa (`@nazwa`) odpada.
 */
internal data class SearchForm(val mode: SearchMode = SearchMode.ALL, val main: String = "", val extra: String = "", val any: Boolean = false) {
    fun toText(): String {
        val names = parts(main)
        return when (mode) {
            SearchMode.ALL -> main.trim()
            SearchMode.TITLE -> "tytuł: ${main.trim()} ${extra.trim()}".trim()
            SearchMode.TAG -> "tagi:\"${names.joinToString(", ")}\" ${extra.trim()}".trim()
            SearchMode.CATEGORY -> "kategoria:\"${names.joinToString(", ")}\" ${extra.trim()}".trim()
            SearchMode.PERSON -> "aktorka:\"${names.joinToString(if (any && names.size > 1) " | " else ", ")}\" ${extra.trim()}".trim()
        }
    }

    /** Nazwy zapisane w tym szukaniu, do rozpoznawania następnym razem. */
    val people: List<String> get() = if (mode == SearchMode.PERSON) parts(main) else emptyList()
    val tagNames: List<String> get() = if (mode == SearchMode.TAG) parts(main) else if (mode == SearchMode.ALL) emptyList() else hashes(extra).first
    val categoryNames: List<String> get() = if (mode == SearchMode.CATEGORY) parts(main) else if (mode == SearchMode.ALL) emptyList() else categories(extra).first

    companion object {
        private val HASH = Regex("(?<!\\S)#(?:\"([^\"]+)\"|([^\\s#\"]+))")
        private val AT = Regex("(?<!\\S)@(?:\"([^\"]+)\"|([^\\s@\"]+))")
        private val TILDE = Regex("(?<!\\S)~(?:\"([^\"]+)\"|([^\\s~\"]+))")

        /** Tagi z `#` i tekst bez nich. */
        fun hashes(text: String): Pair<List<String>, String> = marked(HASH, text)

        /** Kategorie z `~` i tekst bez nich. */
        fun categories(text: String): Pair<List<String>, String> = marked(TILDE, text)

        /** Same słowa, bez tagów i kategorii. */
        fun plain(text: String): String = categories(hashes(text).second).second

        /** Bez dawnych wytwórni (`@nazwa`). */
        private fun current(text: String): String = marked(AT, text).second

        private fun marked(mark: Regex, text: String): Pair<List<String>, String> {
            val found = ArrayList<String>()
            val rest = mark.replace(text) { m -> found += m.groupValues[1].ifEmpty { m.groupValues[2] }; " " }
            return found.filter { VideoSearchMatcher.normalize(it).isNotEmpty() } to rest.trim().replace(Regex("\\s+"), " ")
        }

        private val PERSON = Regex("^(?:aktorka|aktorki|aktor|actress|actor):\\s*(?:[\"„“”]([^\"„“”]*)[\"„“”]|(\\S+))\\s*(.*)$", RegexOption.IGNORE_CASE)
        private val TITLE = Regex("^(?:tytuł|tytul|title):\\s*(.+)$", RegexOption.IGNORE_CASE)
        private val TAG = Regex("^(?:tagi|tags|tag):\\s*(?:\"([^\"]*)\"\\s*(.*)|(.+))$", RegexOption.IGNORE_CASE)

        private val STUDIO = Regex("^(?:wytwórnia|wytwornia):\\s*(?:\"([^\"]*)\"\\s*(.*)|(.+))$", RegexOption.IGNORE_CASE)
        private val CATEGORY = Regex("^(?:kategoria|kategorie|category):\\s*(?:\"([^\"]*)\"\\s*(.*)|(.+))$", RegexOption.IGNORE_CASE)

        fun parse(text: String): SearchForm {
            val t = text.trim()
            PERSON.find(t)?.let { m ->
                val names = m.groupValues[1].ifEmpty { m.groupValues[2] }
                if (parts(names).isNotEmpty()) return SearchForm(SearchMode.PERSON, parts(names).joinToString(", "), current(m.groupValues[3]), '|' in names)
            }
            TITLE.find(t)?.let { m ->
                val (tags, rest) = hashes(m.groupValues[1])
                val (categories, words) = categories(current(rest))
                fun mark(sign: String, names: List<String>) = names.map { if (' ' in it) "$sign\"$it\"" else sign + it }
                if (words.isNotEmpty()) return SearchForm(SearchMode.TITLE, words, (mark("#", tags) + mark("~", categories)).joinToString(" "))
            }
            STUDIO.find(t)?.let { m ->
                parts(m.groupValues[1].ifEmpty { m.groupValues[3] }).takeIf { it.isNotEmpty() }?.let { return parse("tytuł: ${it.joinToString(" ")} ${m.groupValues[2]}") }
            }
            CATEGORY.find(t)?.let { m ->
                parts(m.groupValues[1].ifEmpty { m.groupValues[3] }).takeIf { it.isNotEmpty() }?.let { return SearchForm(SearchMode.CATEGORY, it.joinToString(", "), current(m.groupValues[2])) }
            }
            TAG.find(t)?.let { m ->
                parts(m.groupValues[1].ifEmpty { m.groupValues[3] }).takeIf { it.isNotEmpty() }?.let { return SearchForm(SearchMode.TAG, it.joinToString(", "), current(m.groupValues[2])) }
            }
            return SearchForm(SearchMode.ALL, t)
        }

        /** Nazwy rozdzielone przecinkiem, średnikiem lub kreską, bez cudzysłowów, #, @ i ~. */
        fun parts(text: String): List<String> = text.split(',', ';', '|').map { it.replace(Regex("[\"„“”#@~]"), " ").trim().replace(Regex("\\s+"), " ") }
            .filter { VideoSearchMatcher.normalize(it).isNotEmpty() }.distinctBy { VideoSearchMatcher.normalize(it) }.take(MAX_NAMES)

        const val MAX_NAMES = 4
    }
}

/** Dodatkowy warunek z własnym działem na stronie; [at] to jego numer w [SearchResult.sections]. */
internal data class Condition(val at: Int, val kind: SectionKind, val name: String)

/** Ocena jednego filmu: [score] 0..1 do sortowania. */
internal data class Judged(val proof: Proof, val score: Float)

/** Zapytanie gotowe do szukania: co wysłać stronom i jak ocenić filmy. Bez zależności od Androida. */
internal class SearchRequest(val form: SearchForm) {
    val mode: SearchMode get() = form.mode
    /** Szukane osoby, a bez nich kategorie albo tagi: film musi pasować do każdej z tych nazw (do kategorii: do dowolnej). */
    val targets: List<String> = when (mode) {
        SearchMode.PERSON, SearchMode.TAG, SearchMode.CATEGORY -> SearchForm.parts(form.main)
        SearchMode.TITLE -> form.tagNames
        SearchMode.ALL -> emptyList()
    }
    /** Tagi dodane do osoby lub kategorii (`#tag`); wystarczy jeden z nich. */
    val tags: List<String> = if (mode == SearchMode.PERSON || mode == SearchMode.CATEGORY) form.tagNames else emptyList()
    /** Kategorie wymagane dodatkowo w pozostałych trybach (`~nazwa`); wystarczy jedna z nich. */
    val categories: List<String> = if (mode == SearchMode.CATEGORY) emptyList() else form.categoryNames
    /** Dodatkowe warunki, które mogą mieć własny dział strony: numer w [SearchResult.sections], rodzaj i nazwa. */
    val conditions: List<Condition> = categories.mapIndexed { i, n -> Condition(CATEGORY_AT + i, SectionKind.CATEGORY, n) } + tags.mapIndexed { i, n -> Condition(TAG_AT + i, SectionKind.TAG, n) }
    /** Pozostałe słowa: frazy i wykluczenia filtrują gotową listę. */
    val words: SearchQuery = when (mode) {
        SearchMode.PERSON, SearchMode.TAG, SearchMode.CATEGORY -> SearchQuery.parse(SearchForm.plain(form.extra), optional = true)
        SearchMode.TITLE -> SearchQuery.parse(form.main, optional = true)
        SearchMode.ALL -> SearchQuery.parse(form.main)
    }

    /** Tekst dla wyszukiwarek stron: osoba, słowa z tytułu, kategoria albo tag. Resztą zawężamy listę dopiero u nas. */
    val siteText: String get() = if (mode == SearchMode.TITLE) words.text else targets.firstOrNull() ?: words.text
    val anyTarget: Boolean get() = (form.any || mode == SearchMode.CATEGORY) && targets.size > 1
    val isEmpty: Boolean get() = siteText.isBlank()
    /** Czy wyniki dzielą się na potwierdzone, niepotwierdzone i ukryte. */
    val sorted: Boolean get() = targets.isNotEmpty() || categories.isNotEmpty() || mode == SearchMode.TITLE
    /** Wszystko, co wpisano, do scalania (słowa zapytania są w większości tytułów). */
    val everything: String get() = (targets + tags + categories + words.text).filter { it.isNotBlank() }.joinToString(" ")
    /** Teksty do ukrycia w logu. */
    val secrets: List<String> get() = (targets + tags + categories + words.text + words.phrases + words.excluded).filter { it.isNotBlank() }.distinct()

    /** Drugie zapytanie obok samego nazwiska: ze słowami z tytułu, bo szukany film bywa dalej niż na pierwszych stronach listy. */
    val narrowText: String? get() = if (mode == SearchMode.PERSON && words.text.isNotBlank()) "$siteText ${words.text}" else null

    /** Drugie zapytanie z pierwszym dodanym tagiem: jego filmy najpewniej mają ten tag, więc ich strony czytamy najpierw. */
    val tagText: String? get() = if (mode == SearchMode.PERSON && narrowText == null) tags.firstOrNull()?.let { "$siteText $it" } else null

    private val wantedTags = java.util.concurrent.ConcurrentHashMap<String, TagIndex.Wanted>()

    /** Zapytanie zapasowe, gdy pierwsze nie dało żadnego potwierdzonego filmu: z nazwiskiem zapisanym łącznie. */
    val fallbackText: String? get() {
        if (mode != SearchMode.PERSON || targets.size != 1) return null
        return VideoSearchMatcher.tokens(siteText).takeIf { it.size > 1 }?.joinToString("")
    }

    /**
     * Ocena filmu w trybie osoby, tytułu, kategorii i tagu. [sections]: numery szukanych nazw, w których działach film jest. Null, gdy film
     * niczym nie pasuje; [side] to film z listy bocznej, który liczy się tylko z własnym dowodem.
     * [categories]: kategorie filmu, a [whole] mówi, że to wszystkie jego kategorie, więc brak szukanej wyklucza film; kafelek listy często podaje tylko jedną.
     */
    fun judge(title: String, people: List<String>, labels: List<String>, sections: Set<Int>, side: Boolean, categories: List<String> = emptyList(), whole: Boolean = false): Judged? {
        val each = targets.indices.map { i -> if (i in sections) Proof.SECTION else judgeOne(i, title, people, labels, categories, whole) }
        var proof = if (each.isEmpty()) Proof.NONE else if (anyTarget) each.minBy { rank(it) } else each.maxBy { rank(it) }
        val more = listOfNotNull(
            // Przy zawężaniu tagiem wystarczy też kategoria o tej samej nazwie.
            tags.mapIndexed { i, t -> if (TAG_AT + i in sections) Proof.SECTION else tagProof(t, title, labels + categories) }.minByOrNull { rank(it) },
            this.categories.mapIndexed { i, c -> if (CATEGORY_AT + i in sections) Proof.SECTION else categoryProof(c, labels, categories, whole) }.minByOrNull { rank(it) }
        )
        val weakest = more.maxByOrNull { rank(it) }
        if (weakest != null && rank(weakest) > maxOf(rank(proof), 0)) proof = weakest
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

    /** Dowód dla jednej z szukanych nazw albo jednego z [conditions], bez działów. */
    fun judgeOne(i: Int, title: String, people: List<String>, labels: List<String>, categories: List<String> = emptyList(), whole: Boolean = false): Proof = when {
        i >= TAG_AT -> tagProof(tags[i - TAG_AT], title, labels + categories)
        i >= CATEGORY_AT -> categoryProof(this.categories[i - CATEGORY_AT], labels, categories, whole)
        else -> targetProof(i, title, people, labels, categories, whole)
    }

    private fun targetProof(i: Int, title: String, people: List<String>, labels: List<String>, categories: List<String>, whole: Boolean): Proof = when (mode) {
        SearchMode.PERSON -> personProof(targets[i], title, people, labels + categories)
        SearchMode.CATEGORY -> categoryProof(targets[i], labels, categories, whole)
        // Szukany tag to tylko tag: kategoria o tej samej nazwie ma własną listę. Stronę bez tagów obsługuje [tagLabels].
        SearchMode.TAG -> tagProof(targets[i], title, labels)
        SearchMode.TITLE, SearchMode.ALL -> tagProof(targets[i], title, labels + categories)
    }

    /** Im wyżej, tym słabszy dowód. */
    private fun rank(p: Proof): Int = when (p) {
        Proof.NONE, Proof.TITLE, Proof.SECTION, Proof.FIELD -> 0
        Proof.UNSURE -> 1
        Proof.OTHER, Proof.NO_WORDS -> 2
    }

    /**
     * Trafność w zwykłym szukaniu według danych z listy strony: osób i tagów, gdy w tytule brakuje szukanych słów.
     * Każde słowo musi być w tytule albo w tych danych, bez tolerancji literówek; 0, gdy któregoś nie ma.
     */
    fun fieldScore(title: String, people: List<String>, labels: List<String>): Float {
        val asked = VideoSearchMatcher.tokens(words.text)
        if (asked.isEmpty()) return 0f
        if (TagIndex.key(words.text).let { k -> labels.any { TagIndex.key(it) == k } } || people.any { NameMatcher.person(words.text, it) == NameFit.YES }) return FIELD_SCORE
        val there = (people + labels + title).flatMapTo(HashSet()) { VideoSearchMatcher.tokens(it) }
        return if (asked.filter { it.length > 2 }.ifEmpty { asked }.all { it in there }) PARTIAL_SCORE else 0f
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

    /**
     * Kategoria to wybór z listy strony, więc liczy się cała nazwa, a słowo z tytułu niczego nie dowodzi. Strona bez kategorii
     * przy filmie może mieć tag o tej samej nazwie.
     */
    private fun categoryProof(name: String, labels: List<String>, categories: List<String>, whole: Boolean): Proof {
        val key = TagIndex.key(name)
        return when {
            categories.any { TagIndex.key(it) == key } -> Proof.FIELD
            categories.isEmpty() -> if (labels.any { TagIndex.key(it) == key }) Proof.FIELD else Proof.UNSURE
            else -> if (whole) Proof.OTHER else Proof.UNSURE
        }
    }

    private fun tagProof(tag: String, title: String, labels: List<String>): Proof {
        val t = VideoSearchMatcher.normalize(tag)
        val wanted = wantedTags.getOrPut(tag) { TagIndex.Wanted(tag) }
        if (labels.any { TagIndex.covers(wanted, it) }) return Proof.FIELD
        return if (" $t " in " ${VideoSearchMatcher.normalize(title)} ") Proof.TITLE else Proof.UNSURE
    }

    companion object {
        /** Od tych numerów liczą się działy dodatkowych kategorii i tagów; niższe to [targets]. */
        const val CATEGORY_AT = 100
        const val TAG_AT = 200
        private const val PARTIAL_SCORE = 0.8f
        private const val FIELD_SCORE = 0.97f

        /** Tagi filmu do oceny szukanego tagu; na stronie, która ma same kategorie ([ownTags] false), zastępują je kategorie. */
        fun tagLabels(tags: List<String>, categories: List<String>, ownTags: Boolean): List<String> = if (tags.isEmpty() && !ownTags) categories else tags

        fun plain(text: String) = SearchRequest(SearchForm(SearchMode.ALL, text))
    }
}
