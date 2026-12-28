package com.jhaiian.clint.browser.videosearch

/** Odczyt tagów z kodu strony filmu. Bez zależności od Androida. */
internal object TagReader {
    private val LD_TAGS = Regex("\"(?:keywords|genre)\"\\s*:\\s*(?:\"((?:[^\"\\\\]|\\\\.)*)\"|\\[([^\\]]*)\\])")
    private val STRING = Regex("\"((?:[^\"\\\\]|\\\\.)*)\"")
    private val LINK = Regex("<a\\b([^>]*)>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val MARKUP = Regex("<[^>]*>")
    private val COUNT = Regex("\\s*(?:\\(\\s*[\\d.,\\s]+[kKmM]?\\s*\\)|\\b\\d[\\d.,]*[kKmM]?)\\s*$")
    private val NUMBER = Regex("&#(x[0-9a-fA-F]{1,5}|\\d{1,6});")
    private val META = setOf("video:tag", "og:video:tag", "article:tag")
    private val GENERIC = setOf("all", "more", "video", "videos", "wideo", "film", "filmy", "movie", "movies", "porn", "xxx", "hd", "home", "new", "popular", "wszystkie", "wiecej", "see all", "show more", "all categories", "all tags")
    private const val MAX = 60

    /** null, gdy strona jest o innym filmie niż [title] (np. przekierowanie do logowania). [own]: kod bez stopki i menu, z niego są linki. */
    fun read(html: String, title: String, own: String = PageFrame.own(html)): PageTags? {
        if (!DurationReader.isAbout(html, title)) return null
        val sure = ArrayList<String>()
        DurationReader.videoData(html).forEach { v ->
            LD_TAGS.findAll(v).forEach { m ->
                if (m.groupValues[1].isNotEmpty()) sure += DurationReader.unescape(m.groupValues[1]).split(',', ';')
                else STRING.findAll(m.groupValues[2]).forEach { sure += DurationReader.unescape(it.groupValues[1]).split(',') }
            }
        }
        DurationReader.metas(html).filter { (it["property"] ?: it["name"])?.lowercase() in META }.forEach { sure += it["content"].orEmpty().split(',') }
        val links = ArrayList<String>()
        for (m in LINK.findAll(own)) {
            val a = DurationReader.attributes(m.groupValues[1])
            val href = a["href"].orEmpty().replace("&amp;", "&").let { if ("://" in it || it.startsWith("/")) it else "/$it" }
            val rel = a["rel"].orEmpty().lowercase().split(' ')
            val marked = "tag" in rel
            if (!marked && !(SectionPatterns.usable(href) && SectionPatterns.rank(href, SectionKind.TAG) == 0)) continue
            // Bez tego link do działu aktorki, wytwórni lub kategorii oznaczony rel="tag" (WordPress) stałby się tagiem.
            if ("category" in rel || SectionPatterns.usable(href) && listOf(SectionKind.PERSON, SectionKind.STUDIO, SectionKind.CATEGORY).any { SectionPatterns.rank(href, it) == 0 }) continue
            (if (marked) sure else links) += m.groupValues[2].replace(MARKUP, " ").replace(COUNT, "")
        }
        val first = clean(sure, title)
        val keys = first.mapTo(HashSet()) { TagIndex.key(it) }
        return PageTags((first + clean(links, title).filter { TagIndex.key(it) !in keys }).take(MAX), minOf(first.size, MAX))
    }

    fun clean(names: List<String>, title: String): List<String> {
        val film = VideoSearchMatcher.normalize(title)
        return names.map { decode(it).trim().trimStart('#').replace(Regex("\\s+"), " ") }.filter { n ->
            val norm = VideoSearchMatcher.normalize(n)
            norm.length in 2..40 && norm.any { it.isLetter() } && norm.count { it == ' ' } <= 4 && norm != film && norm !in GENERIC && SectionPatterns.kindOf(norm) == null
        }.distinctBy { TagIndex.key(it) }
    }

    fun decode(text: String): String = NUMBER.replace(text) { m ->
        val n = m.groupValues[1]
        val code = (if (n[0] == 'x') n.drop(1).toIntOrNull(16) else n.toIntOrNull()) ?: 0
        if (code in 32..0xFFFF) code.toChar().toString() else " "
    }.replace("&nbsp;", " ").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
}

/** Tag na liście do wyboru: nazwa i liczba pasujących pozycji. */
internal data class TagCount(val name: String, val count: Int) {
    val key: String get() = TagIndex.key(name)
}

/** Dopasowanie tagów do pozycji na liście. Bez zależności od Androida. */
internal object TagIndex {
    private const val MAX_COUNTED = 300

    /** Zapis do porównań: bez wielkości liter, odstępów i angielskiej liczby mnogiej, np. „Beach-Parties” i „beach party”. */
    fun key(name: String): String = stems(name).joinToString("")

    private fun stems(text: String): List<String> = VideoSearchMatcher.tokens(text).map { w ->
        when {
            w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
            w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
            else -> w
        }
    }

    /** Czy [tag] strony to szukany [wanted]: ta sama nazwa albo dłuższa z tymi słowami („plaża” i „plaża nocą”). */
    fun covers(wanted: Wanted, tag: String): Boolean = stems(tag).let { t -> wanted.words.isNotEmpty() && (t.joinToString("") == wanted.key || (t.size > wanted.words.size && t.containsAll(wanted.words))) }

    /** Tagi i tytuły jednej pozycji przygotowane do wielu porównań. */
    class Prepared(val row: ResultRow, val descriptions: List<DescriptionText> = emptyList(), titleTexts: List<DescriptionText> = emptyList()) {
        /** Tu szukane są słowa z opisu: w tytułach i opisach ze wszystkich stron filmu. */
        val texts: List<DescriptionText> = titleTexts + descriptions

        // Liczone dopiero przy porównaniu: podczas szukania nikt o to nie pyta.
        // Kategoria o tej samej nazwie też wystarcza: przy jednych filmach strony podają ją jako tag, przy innych jako kategorię.
        private val tags by lazy(LazyThreadSafetyMode.NONE) { row.members.flatMap { it.tags + it.categories }.map { stems(it) } }
        private val keys by lazy(LazyThreadSafetyMode.NONE) { tags.mapTo(HashSet()) { it.joinToString("") } }
        private val titles by lazy(LazyThreadSafetyMode.NONE) { row.members.map { m -> " " + stems(m.title).joinToString(" ") + " " } }
        val hasTags: Boolean get() = row.members.any { it.tags.isNotEmpty() }

        /** Ten sam tag, dłuższy tag z tymi słowami („plaża” i „plaża nocą”) albo te słowa w tytule. */
        fun fits(tag: String): Boolean = fits(Wanted(tag))

        fun fits(word: WordPick): Boolean = texts.any { word.fits(it) }

        fun fits(tag: Wanted): Boolean =
            tag.words.isEmpty() || tag.key in keys || tags.any { it.size > tag.words.size && it.containsAll(tag.words) } || titles.any { tag.phrase in it }
    }

    /** Tag rozłożony raz, a porównywany ze wszystkimi pozycjami. */
    class Wanted(val name: String) {
        val words: List<String> = stems(name)
        val key: String = words.joinToString("")
        val phrase: String = " ${words.joinToString(" ")} "
    }

    /** Które z wybranych tagów ma pozycja. Na liście wystarczy jeden, więc każdy wybrany tag dokłada swoje filmy. */
    fun matched(row: Prepared, wanted: List<Wanted>): List<String> = wanted.filter { row.fits(it) }.map { it.name }

    /** Pozycje z większą liczbą wybranych tagów wyżej; przy tej samej liczbie zostaje dotychczasowa kolejność. */
    fun mostFirst(rows: List<ResultRow>, matched: Map<String, List<String>>): List<ResultRow> = rows.sortedByDescending { matched[it.key]?.size ?: 0 }

    /** Tagi pozycji [rows], od najczęstszych, a na końcu te, które mają wszystkie pozycje, bo niczego nie zawężą; bez nazw z [skip] (np. szukana osoba) i bez osób podanych przy filmach. */
    fun count(rows: List<Prepared>, skip: List<String>): List<TagCount> {
        val hidden = (skip + rows.flatMap { r -> r.row.members.flatMap { it.people } }.distinct()).mapTo(HashSet()) { key(it) }
        val names = LinkedHashMap<String, HashMap<String, Int>>()
        rows.forEach { r ->
            r.row.members.flatMap { it.tags }.distinctBy { key(it) }.forEach { t ->
                val k = key(t)
                if (k.isNotEmpty() && k !in hidden) names.getOrPut(k) { HashMap() }.merge(t, 1, Int::plus)
            }
        }
        return names.values.sortedByDescending { it.values.sum() }.take(MAX_COUNTED).map { forms ->
            val name = forms.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).first().key
            val wanted = Wanted(name)
            TagCount(name, rows.count { it.fits(wanted) })
        }.sortedWith(compareBy<TagCount> { it.count == rows.size }.thenByDescending { it.count }.thenBy { it.name.lowercase() })
    }
}
