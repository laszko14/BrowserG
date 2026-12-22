package com.jhaiian.clint.browser.videosearch

/** Rodzaj fragmentu wpisanego tekstu; każdy ma w polu własny kolor. Pierwsze trzy to filtry, które można łączyć. */
internal enum class PartKind {
    PERSON, TITLE, TAG, EXCLUDED;

    companion object {
        val FILTERS: List<PartKind> = listOf(PERSON, TITLE, TAG)
        fun parse(text: String): PartKind? = entries.firstOrNull { it.name == text }
    }
}

/** Rozpoznany fragment: miejsce w tekście i nazwa bez znaków specjalnych. [marked]: rodzaj wynika ze znaku `#` albo `-`. */
internal data class TextPart(val start: Int, val end: Int, val kind: PartKind, val name: String, val quoted: Boolean = false, val marked: Boolean = false)

/**
 * Nazwy, które aplikacja już zna, jako „zapis znormalizowany → do pokazania”: [people] i [tags]. [fixes] to wcześniejsze
 * poprawki użytkownika, ważniejsze od samej listy. Najnowsze są pierwsze.
 */
internal class KnownNames(val people: Map<String, String> = emptyMap(), val tags: Map<String, String> = emptyMap(), val fixes: Map<String, PartKind> = emptyMap()) {
    /** Samo imię z listy to za mało, bo może po nim stać nazwisko; jednym słowem osobę wskazuje tylko poprawka. */
    fun kindOf(name: String, allowed: Set<PartKind>): PartKind? = listOfNotNull(
        fixes[name], PartKind.PERSON.takeIf { ' ' in name && name in people }, PartKind.TAG.takeIf { name in tags }
    ).firstOrNull { it in allowed }

    fun withFix(name: String, kind: PartKind?): KnownNames {
        val rest = fixes - name
        return KnownNames(people, tags, if (kind == null) rest else limit(mapOf(name to kind) + rest, MAX_FIXES))
    }

    fun plus(people: List<String>, tags: List<String>): KnownNames {
        val p = merge(this.people, people, MAX_NAMES)
        return KnownNames(p, merge(this.tags, tags.filter { VideoSearchMatcher.normalize(it) !in p }, MAX_NAMES), fixes)
    }

    fun minus(names: Collection<String>): KnownNames = names.map { VideoSearchMatcher.normalize(it) }.toSet().let { KnownNames(people - it, tags - it, fixes - it) }

    /** Znane nazwy zaczynające się od [typed] (znormalizowane, bez samego wpisanego słowa). */
    fun startingWith(typed: String, allowed: Set<PartKind>, max: Int): List<Pair<PartKind, String>> {
        if (typed.isEmpty()) return emptyList()
        val joined = typed.replace(" ", "")
        fun from(kind: PartKind, all: Map<String, String>) = if (kind !in allowed) emptySequence() else
            // Także od nazwiska i przy zapisie łącznym, bo tak samo zachowuje się szukanie.
            all.asSequence().filter { (n, _) -> n != typed && (n.startsWith(typed) || " $typed" in n || (typed.length >= 4 && n.replace(" ", "").startsWith(joined) && n.replace(" ", "") != joined)) }
                .sortedBy { (n, _) -> if (n.startsWith(typed)) 0 else 1 }.map { kind to it.value }
        return (from(PartKind.PERSON, people).take(max) + from(PartKind.TAG, tags).take(max)).take(max).toList()
    }

    companion object {
        const val MAX_NAMES = 1500
        const val MAX_FIXES = 300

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

/** Dzieli wpisany tekst na osoby, słowa z tytułu, tagi i wykluczenia. Czyste funkcje, wołane przy każdej literze. */
internal object SearchSplitter {
    private const val QUOTES = "\"„“”«»"
    private val PART = Regex("(?<!\\S)([#]|[-−](?=[$QUOTES\\p{L}\\p{N}]))?(?:[$QUOTES]([^$QUOTES]+)(?:[$QUOTES]|$)|([^\\s,;|]+))|[,;|]")
    private const val LONGEST = 5

    private class Word(val start: Int, val end: Int, val text: String, val sign: Char?, val quoted: Boolean, val group: Int) {
        val norm = VideoSearchMatcher.normalize(text)
        var kind: PartKind? = null
        /** Słowa jednej nazwy mają ten sam numer. */
        var unit = -1
        /** Nazwa zgadnięta albo poprawiona po jednym słowie: sąsiednie słowa osoby należą do niej. */
        var soft = false
    }

    /** [pins]: poprawki z bieżącego ekranu, ważniejsze od wszystkiego poza znakami `#` i `-`. Bez filtrów nie ma podziału. */
    fun split(text: String, filters: Set<PartKind>, pins: Map<String, PartKind> = emptyMap(), known: KnownNames = KnownNames()): List<TextPart> {
        if (filters.isEmpty()) return emptyList()
        val words = words(text)
        var units = 0
        words.forEach { w ->
            when (w.sign) {
                '#' -> w.kind = PartKind.TAG
                null -> {}
                else -> w.kind = PartKind.EXCLUDED
            }
            if (w.kind != null) w.unit = units++
        }
        fun assign(range: IntRange, kind: PartKind, soft: Boolean) {
            // Słowa z tytułu są od siebie niezależne; osoba i tag to jedna nazwa.
            for (i in range) { words[i].kind = kind; words[i].unit = if (kind == PartKind.TITLE) units++ else units; words[i].soft = soft }
            units++
        }
        fun match(kindOf: (String, Int) -> PartKind?) {
            var i = 0
            while (i < words.size) {
                val hit = (minOf(LONGEST, words.size - i) downTo 1).firstNotNullOfOrNull { n ->
                    val part = words.subList(i, i + n)
                    if (part.any { it.kind != null || it.group != part[0].group } || (n > 1 && part.any { it.quoted })) null
                    else kindOf(part.joinToString(" ") { it.norm }, n)?.let { n to it }
                }
                if (hit != null) assign(i until i + hit.first, hit.second, false)
                i += hit?.first ?: 1
            }
        }
        match { name, _ -> pins[name]?.takeIf { it in filters } }
        words.filter { it.kind == PartKind.PERSON }.groupBy { it.unit }.values.filter { it.size == 1 && !it[0].quoted }.forEach { it[0].soft = true }
        match { name, _ -> known.kindOf(name, filters) }

        // Przecinek zamyka nazwę: przed nim może stać nazwisko z trzech słów. Bez niego to dwa pierwsze słowa.
        val onlyOne = filters.singleOrNull()
        val first = words.indexOfFirst { it.kind == null }
        val afterTitle = first > 0 && words.subList(0, first).any { it.kind == PartKind.TITLE }
        if (PartKind.PERSON in filters && first >= 0) {
            if (onlyOne == PartKind.PERSON) runs(words).forEach { assign(it, PartKind.PERSON, true) }
            else if (!afterTitle && words.none { it.kind == PartKind.PERSON }) {
                val run = runs(words).first()
                val whole = run.last + 1 < words.size && words[run.last + 1].group != words[run.first].group && run.count() <= 3 || closed(text, words, run)
                val size = if (words[run.first].quoted) 1 else if (whole) run.count() else minOf(2, run.count())
                assign(run.first until run.first + size, PartKind.PERSON, true)
            } else if (!afterTitle) {
                // „Anna Maria” zgadnięte, a „Jopek” poprawione dotknięciem: to dalej jedna nazwa.
                val run = runs(words).first()
                val next = words.getOrNull(run.last + 1)
                if (run.count() <= 3 && next != null && next.soft && next.kind == PartKind.PERSON && next.group == words[run.first].group && !words[run.first].quoted) assign(run, PartKind.PERSON, true)
            }
        }
        val rest = if (PartKind.TITLE in filters) PartKind.TITLE else PartKind.TAG
        runs(words).forEach { run ->
            if (rest == PartKind.TITLE) assign(run, rest, false)
            // Tagi: fragment między przecinkami to jedna nazwa, a bez przecinków każde słowo osobno.
            else if (words.maxOf { it.group } > 0) assign(run, rest, false) else run.forEach { assign(it..it, rest, false) }
        }
        for (i in 1 until words.size) {
            val a = words[i - 1]
            val b = words[i]
            if (a.kind == PartKind.PERSON && b.kind == PartKind.PERSON && a.unit != b.unit && a.group == b.group && (a.soft || b.soft) && !a.quoted && !b.quoted) {
                val old = b.unit
                words.forEach { if (it.unit == old) { it.unit = a.unit; it.soft = true } }
                a.soft = true
            }
        }
        return words.groupBy { it.unit }.values.filter { l -> l.any { it.norm.isNotEmpty() } }.map { l ->
            TextPart(l.first().start, l.last().end, l[0].kind!!, l.joinToString(" ") { it.text }, l[0].quoted, l[0].sign != null)
        }.sortedBy { it.start }
    }

    private fun words(text: String): List<Word> {
        val out = ArrayList<Word>()
        var group = 0
        for (m in PART.findAll(text)) {
            if (m.value.length == 1 && m.value[0] in ",;|") { if (out.isNotEmpty() && out.last().group == group) group++; continue }
            val quoted = m.groupValues[2].isNotEmpty()
            val body = m.groupValues[2].ifEmpty { m.groupValues[3] }.trim()
            out += Word(m.range.first, m.range.last + 1, body, m.groupValues[1].firstOrNull(), quoted, group)
        }
        return out
    }

    /** Czy po ostatnim słowie [run] stoi już przecinek, choć nic po nim nie wpisano. */
    private fun closed(text: String, words: List<Word>, run: IntRange) = run.count() <= 3 && text.substring(words[run.last].end).trimStart().firstOrNull()?.let { it in ",;|" } == true

    /** Ciągi nierozpoznanych słów między przecinkami i rozpoznanymi nazwami; tekst w cudzysłowie to osobny ciąg. */
    private fun runs(words: List<Word>): List<IntRange> {
        val out = ArrayList<IntRange>()
        var from = -1
        for (i in 0..words.size) {
            val w = words.getOrNull(i)
            val joins = from >= 0 && w != null && w.kind == null && w.group == words[from].group && !w.quoted && !words[i - 1].quoted
            if (from >= 0 && !joins) { out += from until i; from = -1 }
            if (from < 0 && w != null && w.kind == null) from = i
        }
        return out
    }

    /** Pola szukania z rozpoznanych fragmentów; [text] to pełny tekst dla zwykłego szukania bez filtrów. */
    fun form(text: String, filters: Set<PartKind>, parts: List<TextPart>, anyPerson: Boolean): SearchForm {
        if (filters.isEmpty()) return SearchForm(SearchMode.ALL, text)
        fun of(kind: PartKind) = parts.filter { it.kind == kind }
        fun quote(p: TextPart) = if (p.quoted || ' ' in p.name) "\"${p.name}\"" else p.name
        val people = SearchForm.parts(of(PartKind.PERSON).joinToString(", ") { it.name })
        val words = of(PartKind.TITLE).map { quote(it) }
        val tags = SearchForm.parts(of(PartKind.TAG).joinToString(", ") { it.name })
        val without = of(PartKind.EXCLUDED).map { "-" + quote(it) }
        val hashes = tags.map { if (' ' in it) "#\"$it\"" else "#$it" }
        return when {
            people.isNotEmpty() -> SearchForm(SearchMode.PERSON, people.joinToString(", "), (words + hashes + without).joinToString(" "), anyPerson && people.size > 1)
            words.isNotEmpty() -> SearchForm(SearchMode.TITLE, (words + without).joinToString(" "), hashes.joinToString(" "))
            else -> SearchForm(SearchMode.TAG, tags.joinToString(", "), without.joinToString(" "))
        }
    }

    /** Tekst do pola, filtry i poprawki, które odtwarzają zapisane szukanie [form]. */
    class Restored(val text: String, val filters: Set<PartKind>, val pins: Map<String, PartKind>)

    fun restore(form: SearchForm): Restored {
        if (form.mode == SearchMode.ALL) return Restored(form.main, emptySet(), emptyMap())
        val pins = HashMap<String, PartKind>()
        val filters = LinkedHashSet<PartKind>()
        val names = if (form.mode == SearchMode.TITLE) emptyList() else SearchForm.parts(form.main)
        val kind = if (form.mode == SearchMode.PERSON) PartKind.PERSON else PartKind.TAG
        val rest = (if (form.mode == SearchMode.TITLE) form.main + " " + form.extra else form.extra).trim()
        // Szukanie sprzed wspólnego pola mogło mieć przecinki w dodatkowych słowach; tu rozdzielałyby nazwy.
        split(rest, setOf(PartKind.TITLE)).forEach { p ->
            if (p.kind != PartKind.EXCLUDED) filters += p.kind
            if (p.kind == PartKind.TITLE) pins[VideoSearchMatcher.normalize(p.name)] = PartKind.TITLE
        }
        names.forEach { pins[VideoSearchMatcher.normalize(it)] = kind }
        if (names.isNotEmpty()) filters += kind
        if (form.mode == SearchMode.TITLE) filters += PartKind.TITLE
        val text = listOf(names.joinToString(", "), rest).filter { it.isNotEmpty() }.joinToString(if (names.size > 1) ", " else " ")
        return Restored(text, filters, pins)
    }

    /** Następny rodzaj po dotknięciu etykiety; ten sam, gdy włączony jest tylko jeden filtr. */
    fun nextKind(kind: PartKind, filters: Set<PartKind>): PartKind {
        val order = PartKind.FILTERS.filter { it in filters }
        return if (order.isEmpty() || (order.size == 1 && kind in order)) kind else order[(order.indexOf(kind) + 1) % order.size]
    }

    /** Poprawki po zmianie rodzaju [name]; poprzednie, które obejmowały te same słowa, przestają obowiązywać. */
    fun repin(pins: Map<String, PartKind>, name: String, kind: PartKind): Map<String, PartKind> {
        val norm = VideoSearchMatcher.normalize(name)
        val words = norm.split(' ').toSet()
        val kept = pins.filterKeys { k -> " $norm " !in " $k " && !(kind != PartKind.TITLE && k in words) }
        return kept + if (kind == PartKind.TITLE) words.associateWith { kind } else mapOf(norm to kind)
    }

    /**
     * Co podpowiedzieć przy kursorze [at]: początek nazwy to do trzech ostatnich słów, z których najdłuższy pasujący ciąg
     * wygrywa. Zwraca miejsce do zastąpienia i nazwy.
     */
    fun hints(text: String, at: Int, filters: Set<PartKind>, known: KnownNames, max: Int = 6): Pair<IntRange, List<Pair<PartKind, String>>>? {
        val before = words(text.substring(0, at.coerceIn(0, text.length)))
        val last = before.lastOrNull() ?: return null
        if (last.end != at || last.quoted || last.sign == '-') return null
        val allowed = if (last.sign == '#') setOf(PartKind.TAG) else filters
        for (n in minOf(3, before.size) downTo 1) {
            val part = before.takeLast(n)
            if (n > 1 && part.any { it.group != last.group || it.sign != null || it.quoted }) continue
            val typed = part.joinToString(" ") { it.norm }
            if (typed.length < 2) continue
            // Dokładnie wpisana znana nazwa nie potrzebuje podpowiedzi złożonych tylko z jej ostatniego słowa.
            if (n > 1 && known.kindOf(typed, allowed) != null) return null
            val found = known.startingWith(typed, allowed, max)
            if (found.isNotEmpty()) return (part.first().start until at) to found
        }
        return null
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
        val people = request.mode == SearchMode.PERSON
        request.targets.forEach { name(it, if (people) PartKind.PERSON else PartKind.TAG) }
        request.tags.forEach { name(it, PartKind.TAG) }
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
