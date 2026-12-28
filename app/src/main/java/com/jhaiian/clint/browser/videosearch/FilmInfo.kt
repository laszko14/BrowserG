package com.jhaiian.clint.browser.videosearch

/** Nazwy ze strony filmu: najpierw [sure] pewnych (dane filmu, podpisane wiersze), potem z linków do działów, wśród których bywa menu. */
internal data class PageTags(val names: List<String>, val sure: Int) {
    val certain: List<String> get() = names.take(sure)
    val weak: List<String> get() = names.drop(sure)

    companion object { val NONE = PageTags(emptyList(), 0) }
}

/** Wszystko, co strona filmu mówi o filmie. */
internal data class FilmInfo(
    val tags: PageTags = PageTags.NONE, val people: PageTags = PageTags.NONE, val duration: Int = 0,
    /** Działy, do których prowadzą nazwy przy filmie; adresy takie jak w kodzie strony. */
    val sections: List<SectionAddress> = emptyList(),
    /** Data dodania ([FilmDates]). */
    val added: FilmDate? = null,
    /** Kategorie, osobno od [tags]. */
    val categories: PageTags = PageTags.NONE
)

/** Odczyt wszystkich danych z kodu strony filmu. Tego samego używa szukanie i „Sprawdź stronę”. */
internal object FilmReader {
    private val LINK = Regex("<a\\b([^>]*)>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val MARKUP = Regex("<[^>]*>")
    private val COUNT = Regex("\\s*\\(\\s*[\\d.,\\s]+[kKmM]?\\s*\\)\\s*$")
    private fun ld(names: String) = Regex("\"(?:$names)\"\\s*:\\s*(\"(?:[^\"\\\\]|\\\\.)*\"|\\[[^\\]]{0,2000}\\]|\\{[^}]{0,600}\\})")
    private val LD_ACTOR = ld("actors?")
    private val STRING = Regex("\"((?:[^\"\\\\]|\\\\.)*)\"")
    private val NAME = Regex("\"name\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
    /** Podpisany wiersz, np. `<b>Kategorie:</b> <a>Nazwa</a>`. */
    private val CATEGORY_LABEL = Regex(">\\s*(?:categor(?:y|ies)|kategori[ae])\\s*(?:</\\w+>\\s*)*:\\s*", RegexOption.IGNORE_CASE)
    private val LEADING = Regex("^(?:\\s*</?(?!a\\b)\\w+[^>]*>)+", RegexOption.IGNORE_CASE)
    private val ROW_END = Regex("</(?:div|li|tr|p|dd|td|ul|section|h\\d)>|<br|<(?:div|li|p|h\\d|section|tr|dt)\\b", RegexOption.IGNORE_CASE)
    private const val MAX = 60
    private const val MAX_SECTIONS = 60

    /** null, gdy strona jest o innym filmie niż [title]. */
    fun read(html: String, title: String, today: Int = FilmDates.today()): FilmInfo? {
        val own = PageFrame.own(html)
        val tags = TagReader.read(html, title, own) ?: return null
        val data = DurationReader.videoData(html)
        val people = data.flatMap { d -> LD_ACTOR.findAll(d).flatMap { values(it.groupValues[1]) }.toList() }
        val personLinks = ArrayList<String>()
        val categoryLinks = ArrayList<String>()
        val sureCategories = ArrayList<String>()
        val sections = ArrayList<SectionAddress>()
        for (m in LINK.findAll(own)) {
            val attributes = DurationReader.attributes(m.groupValues[1])
            val rel = attributes["rel"].orEmpty().lowercase().split(' ')
            val href = attributes["href"].orEmpty().replace("&amp;", "&").let { if ("://" in it || it.startsWith("/")) it else "/$it" }
            val text = m.groupValues[2].replace(MARKUP, " ")
            // WordPress oznacza kategorie filmu jako rel="category tag", także gdy ich adres nie ma nazwy działu.
            if ("category" in rel) sureCategories += text
            if (!SectionPatterns.usable(href)) continue
            val kind = SectionKind.entries.firstOrNull { SectionPatterns.rank(href, it) == 0 }
            if (kind != null && sections.size < MAX_SECTIONS) names(listOf(text), title).firstOrNull()?.let { sections += SectionAddress(kind, it, href) }
            val into = when {
                SectionPatterns.rank(href, SectionKind.PERSON) == 0 -> personLinks
                SectionPatterns.rank(href, SectionKind.CATEGORY) == 0 -> if ("tag" in rel) sureCategories else categoryLinks
                else -> continue
            }
            into += text
        }
        val categories = pages(names(sureCategories + labelled(CATEGORY_LABEL, own), title), names(categoryLinks, title)) { TagIndex.key(it) }
        return FilmInfo(tags, pages(names(people, title), names(personLinks, title)) { VideoSearchMatcher.normalize(it) }, DurationReader.read(html, title), sections.distinct(), FilmDates.read(html, title, today, own), categories)
    }

    private fun pages(sure: List<String>, links: List<String>, key: (String) -> String): PageTags {
        val keys = sure.mapTo(HashSet(), key)
        return PageTags((sure + links.filter { key(it) !in keys }).take(MAX), minOf(sure.size, MAX))
    }

    private fun names(raw: List<String>, title: String): List<String> = TagReader.clean(raw.map { COUNT.replace(it.replace(Regex("\\s+"), " "), "") }, title)

    /** Nazwy z wartości JSON-LD: napis, obiekt z `name` albo ich lista. */
    private fun values(json: String): List<String> {
        val named = NAME.findAll(json).map { it.groupValues[1] }.toList()
        val all = if (json.startsWith("{") || named.isNotEmpty()) named else STRING.findAll(json).map { it.groupValues[1] }.toList()
        return all.map { DurationReader.unescape(it) }
    }

    private fun labelled(label: Regex, html: String): List<String> = label.findAll(html).take(5).flatMap { m ->
        val rest = html.substring(m.range.last + 1, minOf(html.length, m.range.last + 800)).replace(LEADING, "")
        val row = rest.substring(0, ROW_END.find(rest)?.range?.first ?: rest.length)
        val links = LINK.findAll(row).map { it.groupValues[2].replace(MARKUP, " ") }.toList()
        // Bez linku liczy się tylko krótki tekst: dalsza część wiersza to już inne dane.
        links.ifEmpty { listOf(row.replace(MARKUP, " ").substringBefore('|').trim()).filter { it.length in 2..40 } }
    }.toList()
}

/** Porównanie kilku stron filmów jednego serwisu: nazwy wspólne dla wszystkich to menu, a nie dane filmu. */
internal class FilmFacts(infos: List<FilmInfo>) {
    val films: Int = infos.size
    private val people = own(infos.map { it.people }) { VideoSearchMatcher.normalize(it) }
    private val tags = own(infos.map { it.tags }) { TagIndex.key(it) }
    private val categories = own(infos.map { it.categories }) { TagIndex.key(it) }
    val durations: Int = infos.count { it.duration > 0 }
    val dates: Int = infos.count { it.added != null }
    val exactDates: Int = infos.count { it.added?.exact == true }

    /** Własne nazwy każdego filmu. */
    fun names(kind: SectionKind): List<List<String>> = when (kind) {
        SectionKind.PERSON -> people
        SectionKind.TAG -> tags
        SectionKind.CATEGORY -> categories
    }

    fun count(kind: SectionKind): Int = names(kind).count { it.isNotEmpty() }

    val fields: Set<FilmField> get() = setOfNotNull(
        FilmField.TAGS.takeIf { count(SectionKind.TAG) > 0 }, FilmField.PEOPLE.takeIf { count(SectionKind.PERSON) > 0 },
        FilmField.DATE.takeIf { dates > 0 }, FilmField.CATEGORIES.takeIf { count(SectionKind.CATEGORY) > 0 }
    )

    private fun own(list: List<PageTags>, key: (String) -> String): List<List<String>> {
        val shared = if (list.size < 2) emptySet() else list.map { p -> p.weak.mapTo(HashSet(), key) as Set<String> }.reduce { a, b -> a intersect b }
        return list.map { p -> p.certain + p.weak.filter { key(it) !in shared } }
    }
}
