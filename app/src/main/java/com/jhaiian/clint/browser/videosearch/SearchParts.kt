package com.jhaiian.clint.browser.videosearch

/** Rodzaj etykiety w polu szukania; każdy ma własny kolor. Poza wykluczeniem wybiera się je przyciskiem. */
internal enum class PartKind {
    PERSON, TITLE, TAG, STUDIO, CATEGORY, EXCLUDED;

    companion object {
        val FILTERS: List<PartKind> = listOf(PERSON, TITLE, TAG, STUDIO, CATEGORY)
        fun parse(text: String): PartKind? = entries.firstOrNull { it.name == text }
    }
}

/** Etykieta w polu szukania: aktorka, słowa z tytułu, tag, wytwórnia, kategoria albo wykluczenie. */
internal data class SearchChip(val kind: PartKind, val name: String) {
    val key: Pair<PartKind, String> get() = kind to VideoSearchMatcher.normalize(name)
}

/**
 * Nazwy do podpowiedzi, jako „zapis znormalizowany → do pokazania”: [people], [tags], [studios] i [categories]. Najnowsze są pierwsze.
 */
internal class KnownNames(val people: Map<String, String> = emptyMap(), val tags: Map<String, String> = emptyMap(), val studios: Map<String, String> = emptyMap(), val categories: Map<String, String> = emptyMap()) {
    fun plus(people: List<String>, tags: List<String>, studios: List<String> = emptyList(), categories: List<String> = emptyList()): KnownNames {
        val p = merge(this.people, people, MAX_NAMES)
        val s = merge(this.studios, studios, MAX_NAMES)
        return KnownNames(p, merge(this.tags, tags.filter { VideoSearchMatcher.normalize(it).let { n -> n !in p && n !in s } }, MAX_NAMES), s, merge(this.categories, categories, MAX_NAMES))
    }

    fun minus(names: Collection<String>): KnownNames = names.map { VideoSearchMatcher.normalize(it) }.toSet().let { KnownNames(people - it, tags - it, studios - it, categories - it) }

    /** Znane nazwy zaczynające się od [typed] (znormalizowane, bez samego wpisanego słowa). */
    fun startingWith(typed: String, allowed: Set<PartKind>, max: Int): List<Pair<PartKind, String>> {
        if (typed.isEmpty()) return emptyList()
        val joined = typed.replace(" ", "")
        fun from(kind: PartKind, all: Map<String, String>) = if (kind !in allowed) emptySequence() else
            // Także od nazwiska i przy zapisie łącznym, bo tak samo zachowuje się szukanie.
            all.asSequence().filter { (n, _) -> n != typed && (n.startsWith(typed) || " $typed" in n || (typed.length >= 4 && n.replace(" ", "").startsWith(joined) && n.replace(" ", "") != joined)) }
                .sortedBy { (n, _) -> if (n.startsWith(typed)) 0 else 1 }.map { kind to it.value }
        return (from(PartKind.PERSON, people).take(max) + from(PartKind.TAG, tags).take(max) + from(PartKind.STUDIO, studios).take(max) + from(PartKind.CATEGORY, categories).take(max)).take(max).toList()
    }

    companion object {
        const val MAX_NAMES = 1500

        private fun <V> limit(map: Map<String, V>, max: Int): Map<String, V> = if (map.size <= max) map else map.entries.take(max).associate { it.key to it.value }

        private fun merge(old: Map<String, String>, names: List<String>, max: Int): Map<String, String> {
            val fresh = names.map { it.trim() }.filter { VideoSearchMatcher.normalize(it).isNotEmpty() }.associateBy { VideoSearchMatcher.normalize(it) }
            return if (fresh.isEmpty()) old else limit(fresh + old.filterKeys { it !in fresh }, max)
        }

        private val COMMON = setOf("video", "videos", "wideo", "film", "filmy", "movie", "movies", "full", "all", "new", "hot", "best", "top", "free", "hd", "4k", "the", "and")

        /**
         * Nazwy warte zapamiętania z opisów filmów: pełne imiona i nazwiska oraz tagi podane przy co najmniej dwóch filmach.
         * Tag, który jest nazwiskiem ([asked] albo z pola osób), nie staje się tagiem.
         */
        fun worthKeeping(people: List<List<String>>, tags: List<List<String>>, asked: List<String>): Pair<List<String>, List<String>> {
            val names = people.flatten().filter { VideoSearchMatcher.tokens(it).size in 2..4 }.distinctBy { VideoSearchMatcher.normalize(it) }
            val persons = (people.flatten() + asked).mapTo(HashSet()) { VideoSearchMatcher.normalize(it) }
            val labels = tags.flatMap { l -> l.distinctBy { VideoSearchMatcher.normalize(it) } }.groupBy { VideoSearchMatcher.normalize(it) }.filter { (n, l) ->
                l.size >= 2 && n.length in 3..30 && n.count { it == ' ' } <= 2 && n !in COMMON && n !in persons && n.any { it.isLetter() }
            }.entries.sortedByDescending { it.value.size }.map { it.value.first() }
            return names to labels
        }
    }
}

/** Zamienia wpisany tekst na etykiety, a etykiety na pola szukania i z powrotem. Czyste funkcje, bez Androida. */
internal object SearchChips {
    private const val QUOTES = "\"„“”«»"
    private val SIGN = Regex("(?<!\\S)[#@~]")
    /** Kolejno: tekst w cudzysłowie, słowo z `#`, `@`, `~` lub `-`, przecinek, zwykłe słowo. */
    private val TOKEN = Regex("(?<!\\S)([#@~\\-−])?[$QUOTES]([^$QUOTES]+)[$QUOTES]|(?<!\\S)([#@~]|[-−](?=[\\p{L}\\p{N}]))([^\\s,;|]+)|([,;|])|[^\\s,;|]+")

    /**
     * Etykiety z tekstu wpisanego przy wybranym [kind]. Przecinek rozdziela nazwy; `#słowo` to zawsze tag, `@słowo` wytwórnia, `~słowo` kategoria, a `-słowo`
     * wykluczenie. W słowach z tytułu cudzysłów zostaje, bo oznacza dokładną frazę.
     */
    fun of(text: String, kind: PartKind): List<SearchChip> {
        val out = ArrayList<SearchChip>()
        val words = ArrayList<String>()
        fun flush() {
            if (words.isNotEmpty()) out += SearchChip(kind, words.joinToString(" "))
            words.clear()
        }
        for (m in TOKEN.findAll(text)) {
            val sign = m.groupValues[1].ifEmpty { m.groupValues[3] }
            val phrase = m.groupValues[2].trim()
            when {
                m.groupValues[5].isNotEmpty() -> flush()
                sign.isNotEmpty() -> { flush(); out += SearchChip(when (sign) { "#" -> PartKind.TAG; "@" -> PartKind.STUDIO; "~" -> PartKind.CATEGORY; else -> PartKind.EXCLUDED }, bare(phrase.ifEmpty { m.groupValues[4] })) }
                phrase.isNotEmpty() && kind != PartKind.TITLE -> { flush(); out += SearchChip(kind, bare(phrase)) }
                // Znak w środku frazy zmieniłby jej słowo w tag albo wytwórnię.
                phrase.isNotEmpty() -> words += "\"${phrase.replace(SIGN, "")}\""
                else -> bare(m.value).takeIf { VideoSearchMatcher.normalize(it).isNotEmpty() }?.let { words += it }
            }
        }
        flush()
        return out.filter { it.key.second.isNotEmpty() }.distinctBy { it.key }
    }

    /** Czy po wpisaniu przecinka tekst jest już gotową nazwą; przecinek w otwartym cudzysłowie należy do frazy. */
    fun closed(text: String): Boolean = text.any { it in ",;|" } && text.count { it in QUOTES } % 2 == 0

    /** Dokłada [added] do [chips] bez powtórzeń; aktorek, tagów, wytwórni i kategorii szukanie obsługuje najwyżej [SearchForm.MAX_NAMES]. */
    fun plus(chips: List<SearchChip>, added: List<SearchChip>): List<SearchChip> = added.fold(chips) { all, c ->
        val full = (c.kind != PartKind.TITLE && c.kind != PartKind.EXCLUDED) && all.count { it.kind == c.kind } >= SearchForm.MAX_NAMES
        if (full || all.any { it.key == c.key }) all else all + c
    }

    /** Ta sama etykieta z innym rodzajem. */
    fun change(chips: List<SearchChip>, chip: SearchChip, kind: PartKind): List<SearchChip> =
        chips.map { if (it == chip) SearchChip(kind, if (kind == PartKind.TITLE) it.name else bare(it.name)) else it }.distinctBy { it.key }

    /** Nazwa bez cudzysłowów, przecinków, `#`, `@` i `~`, które w zapisie szukania mają własne znaczenie. */
    fun bare(name: String): String = name.replace(Regex("[,;|#@~$QUOTES]"), " ").trim().replace(Regex("\\s+"), " ")

    fun form(chips: List<SearchChip>, anyPerson: Boolean): SearchForm {
        fun names(kind: PartKind) = chips.filter { it.kind == kind }.map { it.name }
        fun quote(name: String) = if (' ' in name) "\"$name\"" else name
        val people = SearchForm.parts(names(PartKind.PERSON).joinToString(", "))
        val tags = SearchForm.parts(names(PartKind.TAG).joinToString(", "))
        val studios = SearchForm.parts(names(PartKind.STUDIO).joinToString(", "))
        val categories = SearchForm.parts(names(PartKind.CATEGORY).joinToString(", "))
        val words = names(PartKind.TITLE)
        val hashes = tags.map { "#" + quote(it) }
        val ats = studios.map { "@" + quote(it) }
        val tildes = categories.map { "~" + quote(it) }
        val without = names(PartKind.EXCLUDED).map { "-" + quote(it) }
        return when {
            people.isNotEmpty() -> SearchForm(SearchMode.PERSON, people.joinToString(", "), (words + hashes + ats + tildes + without).joinToString(" "), anyPerson && people.size > 1)
            words.isNotEmpty() -> SearchForm(SearchMode.TITLE, (words + without).joinToString(" "), (hashes + ats + tildes).joinToString(" "))
            studios.isNotEmpty() -> SearchForm(SearchMode.STUDIO, studios.joinToString(", "), (hashes + tildes + without).joinToString(" "))
            categories.isNotEmpty() -> SearchForm(SearchMode.CATEGORY, categories.joinToString(", "), (hashes + without).joinToString(" "))
            else -> SearchForm(SearchMode.TAG, tags.joinToString(", "), without.joinToString(" "))
        }
    }

    /** Etykiety zapisanego szukania; zwykły tekst (bez rodzaju) nie ma etykiet. */
    fun restore(form: SearchForm): List<SearchChip> {
        val kind = when (form.mode) {
            SearchMode.PERSON -> PartKind.PERSON
            SearchMode.TAG -> PartKind.TAG
            SearchMode.STUDIO -> PartKind.STUDIO
            SearchMode.CATEGORY -> PartKind.CATEGORY
            SearchMode.ALL, SearchMode.TITLE -> null
        }
        val rest = when (form.mode) {
            SearchMode.ALL -> ""
            SearchMode.TITLE -> form.main + " " + form.extra
            SearchMode.PERSON, SearchMode.TAG, SearchMode.STUDIO, SearchMode.CATEGORY -> form.extra
        }
        return (kind?.let { k -> SearchForm.parts(form.main).map { SearchChip(k, it) } }.orEmpty() + of(rest, PartKind.TITLE)).distinctBy { it.key }
    }
}

/** Które fragmenty tytułu filmu pasują do zapytania, w kolorach pola szukania. */
internal object TitleMarks {
    private val WORD = Regex("[\\p{L}\\p{N}]+")

    fun of(title: String, request: SearchRequest): List<Pair<IntRange, PartKind>> {
        if (request.mode == SearchMode.ALL) return emptyList()
        val words = WORD.findAll(title).toList()
        val norm = words.map { VideoSearchMatcher.normalize(it.value) }
        val out = arrayOfNulls<PartKind>(words.size)
        fun name(text: String, kind: PartKind) {
            val p = VideoSearchMatcher.tokens(text)
            if (p.isEmpty()) return
            val joined = p.joinToString("")
            norm.forEachIndexed { i, w -> if (w == joined && out[i] == null) out[i] = kind }
            for (i in 0..norm.size - p.size) {
                val window = norm.subList(i, i + p.size)
                if (window == p || (kind == PartKind.PERSON && p.size == 2 && window == p.reversed())) for (j in i until i + p.size) if (out[j] == null) out[j] = kind
            }
        }
        val main = when (request.mode) {
            SearchMode.PERSON -> PartKind.PERSON
            SearchMode.STUDIO -> PartKind.STUDIO
            SearchMode.CATEGORY -> PartKind.CATEGORY
            SearchMode.TAG, SearchMode.TITLE, SearchMode.ALL -> PartKind.TAG
        }
        request.targets.forEach { name(it, main) }
        request.studios.forEach { name(it, PartKind.STUDIO) }
        request.tags.forEach { name(it, PartKind.TAG) }
        request.categories.forEach { name(it, PartKind.CATEGORY) }
        val wanted = VideoSearchMatcher.tokens(request.words.text).let { q -> q.filter { it.length > 2 }.ifEmpty { q } }
        norm.forEachIndexed { i, w -> if (out[i] == null && wanted.any { VideoSearchMatcher.matches(it, w) }) out[i] = PartKind.TITLE }
        // Sąsiednie słowa jednego rodzaju razem z odstępem, żeby kolor był ciągły.
        val marks = ArrayList<Pair<IntRange, PartKind>>()
        words.forEachIndexed { i, m ->
            val kind = out[i] ?: return@forEachIndexed
            val last = marks.lastOrNull()
            if (last != null && last.second == kind && i > 0 && out[i - 1] == kind) marks[marks.size - 1] = (last.first.first..m.range.last) to kind else marks += m.range to kind
        }
        return marks
    }
}
