package com.jhaiian.clint.browser.videosearch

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
