package com.jhaiian.clint.browser.videosearch

/** Porównywanie nazw wytwórni. Bez zależności od Androida. */
internal object StudioNames {
    /** Dopiski, które strony raz podają, a raz nie. */
    private val EXTRA = setOf("studio", "studios", "production", "productions", "com", "net", "org", "pl", "tv")
    private val BRACKET = Regex("[\\[(]([^\\])]{2,60})[\\])]")
    /** Myślnik z odstępem choć z jednej strony, długa kreska, dwukropek albo kreska pionowa rozdziela części tytułu. */
    private val PARTS = Regex("\\s+-\\s*|-\\s+|[–—|:]")
    /** Numer, który strona dopisuje na końcu tytułu. */
    private val SITE_NUMBER = Regex("\\s+\\d{4,}\\s*$")
    private val PRESENTS = Regex("^\\s*(.{2,60}?)\\s+(?:presents|przedstawia)\\b", RegexOption.IGNORE_CASE)

    /** Zapis do porównań: bez odstępów, wielkości liter i dopisków; sam dopisek („Studio”) zostaje. */
    fun key(name: String): String {
        val words = VideoSearchMatcher.tokens(name)
        val core = words.dropWhile { it == "studio" }.dropLastWhile { it in EXTRA }
        return core.ifEmpty { words }.joinToString("")
    }

    fun same(a: String, b: String): Boolean = key(a).let { it.isNotEmpty() && it == key(b) }

    /** Nazwa w nawiasie albo jako osobna część tytułu, np. „[Nazwa] Tytuł”, „Nazwa: Tytuł”, „Osoba – Tytuł – Nazwa”; na końcu także po przecinku. */
    fun inTitle(name: String, title: String): Boolean {
        if (BRACKET.findAll(title).any { same(name, it.groupValues[1]) } || PRESENTS.find(title)?.let { same(name, it.groupValues[1]) } == true) return true
        val parts = title.replace(SITE_NUMBER, "").split(PARTS)
        return parts.size > 1 && parts.any { same(name, it) } || ',' in parts.last() && same(name, parts.last().substringAfterLast(','))
    }

    /** Nazwa gdzieś w tekście jako całe słowa. */
    fun mentioned(name: String, text: String): Boolean = VideoSearchMatcher.tokens(name).let { n ->
        n.isNotEmpty() && " ${n.joinToString(" ")} " in " ${VideoSearchMatcher.tokens(text).joinToString(" ")} "
    }

    /** Nazwy z danych strony bez powtórzeń i bez nazwy samej strony, którą wiele serwisów podaje jako producenta. */
    fun clean(names: List<String>, siteName: String, host: String): List<String> {
        val site = setOf(key(siteName), key(host), key(host.removePrefix("www.").substringBeforeLast('.'))).filter { it.isNotEmpty() }
        return names.map { it.trim() }.filter { n -> n.length in 2..60 && n.any { it.isLetter() } && key(n).let { it.isNotEmpty() && it !in site } }.distinctBy { key(it) }
    }
}

/** Kategorie znalezionych filmów i zawężanie nimi listy. Kilka wybranych: wystarczy dowolna. */
internal object CategoryIndex {
    fun known(row: ResultRow): Boolean = row.members.any { it.categories.isNotEmpty() }

    /** Film bez podanych kategorii może mieć tag o tej samej nazwie. */
    fun fits(row: ResultRow, wanted: List<String>): Boolean {
        if (wanted.isEmpty()) return true
        val keys = wanted.mapTo(HashSet()) { TagIndex.key(it) }
        return row.members.any { m -> m.categories.ifEmpty { m.tags }.any { TagIndex.key(it) in keys } }
    }

    /** Kategorie od najczęstszej, bez szukanych ([skip]). */
    fun count(rows: List<ResultRow>, skip: List<String>): List<TagCount> {
        val hidden = skip.mapTo(HashSet()) { TagIndex.key(it) }
        val names = LinkedHashMap<String, MutableList<String>>()
        rows.forEach { r -> r.members.flatMap { it.categories }.distinctBy { TagIndex.key(it) }.forEach { c -> TagIndex.key(c).let { k -> if (k.isNotEmpty() && k !in hidden) names.getOrPut(k) { ArrayList() } += c } } }
        return names.values.map { l -> TagCount(l.groupingBy { it }.eachCount().maxBy { it.value }.key, l.size) }.sortedWith(compareByDescending<TagCount> { it.count }.thenBy { it.name.lowercase() })
    }
}

/** Wytwórnie znalezionych filmów i zawężanie nimi listy. Kilka wybranych: wystarczy dowolna. */
internal object StudioIndex {
    fun known(row: ResultRow): Boolean = row.members.any { it.studios.isNotEmpty() }

    fun fits(row: ResultRow, wanted: List<String>): Boolean =
        wanted.isEmpty() || row.members.any { m -> wanted.any { w -> m.studios.any { StudioNames.same(w, it) } || StudioNames.inTitle(w, m.title) } }

    /** Wytwórnie od najczęstszej, bez szukanych ([skip]). */
    fun count(rows: List<ResultRow>, skip: List<String>): List<TagCount> {
        val hidden = skip.mapTo(HashSet()) { StudioNames.key(it) }
        val names = LinkedHashMap<String, MutableList<String>>()
        rows.forEach { r -> r.members.flatMap { it.studios }.distinctBy { StudioNames.key(it) }.forEach { s -> StudioNames.key(s).let { k -> if (k !in hidden) names.getOrPut(k) { ArrayList() } += s } } }
        return names.values.map { l -> TagCount(l.groupingBy { it }.eachCount().maxBy { it.value }.key, l.size) }.sortedWith(compareByDescending<TagCount> { it.count }.thenBy { it.name.lowercase() })
    }
}
