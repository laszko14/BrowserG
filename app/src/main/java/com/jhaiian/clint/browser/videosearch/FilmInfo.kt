package com.jhaiian.clint.browser.videosearch

/** Nazwy ze strony filmu: najpierw [sure] pewnych (dane filmu, podpisane wiersze), potem z linków do działów, wśród których bywa menu. */
internal data class PageTags(val names: List<String>, val sure: Int) {
    val certain: List<String> get() = names.take(sure)
    val weak: List<String> get() = names.drop(sure)

    companion object { val NONE = PageTags(emptyList(), 0) }
}

/** Wszystko, co strona filmu mówi o filmie. [channels]: nazwy z działów „channels”, które bywają wytwórniami albo profilami. */
internal data class FilmInfo(
    val tags: PageTags = PageTags.NONE, val people: PageTags = PageTags.NONE, val studios: PageTags = PageTags.NONE, val channels: List<String> = emptyList(),
    /** Zdania opisu, każde w osobnym wierszu ([Descriptions]). */
    val description: String = "", val duration: Int = 0,
    /** Działy, do których prowadzą nazwy przy filmie; adresy takie jak w kodzie strony. */
    val sections: List<SectionAddress> = emptyList(),
    /** Data dodania ([FilmDates]). */
    val added: FilmDate? = null,
    /** Kategorie, osobno od [tags]. */
    val categories: PageTags = PageTags.NONE
) {
    /** Strona sama nazywa wytwórnią coś, co ma też wśród kanałów. */
    val channelsAreStudios: Boolean get() = studios.certain.any { s -> channels.any { StudioNames.same(s, it) } }
}

/** Czyszczenie opisu filmu. Bez zależności od Androida. */
internal object Descriptions {
    private const val MAX_STORED = 1500
    private const val MAX_SHOWN = 500
    private val SKIP = Regex("<(script|style|noscript|button|form)\\b.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val BREAK = Regex("<(?:br|/p|/div|/li|/h\\d)\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val MARKUP = Regex("<[^>]*>")
    private val URL = Regex("(?:https?://|www\\.)\\S+", RegexOption.IGNORE_CASE)
    private val SENTENCE = Regex("(?<=[.!?…])\\s+|\\s*\\n+\\s*|\\s\\|\\s")
    private val HEAD = Regex("^\\s*(?:description|opis|synopsis)\\s*:\\s*", RegexOption.IGNORE_CASE)

    /** Zdania z surowego HTML lub tekstu, bez tytułu filmu, adresów i nazw strony [site]. Pusty wynik: opisu nie ma albo to tylko lista słów. */
    fun read(raw: String, title: String, site: List<String>): String {
        var text = TagReader.decode(raw.replace(SKIP, " ").replace(BREAK, "\n").replace(MARKUP, " ")).replace(MARKUP, " ").replace(URL, " ").replace(HEAD, "")
        (listOf(title) + site.filter { it.length >= 4 }.sortedByDescending { it.length }).filter { it.isNotBlank() }.forEach {
            text = text.replace(Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(it.trim()) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE), " ")
        }
        val sentences = text.split(SENTENCE).map { it.replace(Regex("\\s+"), " ").trim(' ', '-', '–', '|', ',', ':', '"', '\t') }.filter { VideoSearchMatcher.tokens(it).size >= 2 }.distinct()
        if (keywords(sentences)) return ""
        val out = StringBuilder()
        for (s in sentences) {
            val room = MAX_STORED - out.length
            if (room < 40) break
            if (out.isNotEmpty()) out.append('\n')
            out.append(cut(s, room))
        }
        return out.toString()
    }

    /** Sama lista słów kluczowych: dużo krótkich części po przecinku i prawie żadnych zdań. */
    private fun keywords(sentences: List<String>): Boolean {
        val parts = sentences.joinToString(" ").split(',').map { VideoSearchMatcher.tokens(it).size }.filter { it > 0 }
        return sentences.size <= 2 && parts.size >= 6 && parts.average() <= 3.0
    }

    fun sentences(stored: String): List<String> = stored.split('\n').filter { it.isNotEmpty() }

    /** Zdania powtarzające się na ponad połowie stron serwisu; przy mniej niż [min] stronach jeszcze nic nie wiadomo. */
    fun common(stored: List<String>, min: Int): Set<String> {
        val pages = stored.filter { it.isNotEmpty() }
        if (pages.size < min) return emptySet()
        return pages.flatMap { p -> sentences(p).map { VideoSearchMatcher.normalize(it) }.distinct() }.groupingBy { it }.eachCount().filterValues { it * 2 > pages.size }.keys
    }

    /** Opis do pokazania i porównań, bez zdań z [common]; pusty, gdy zostaje mniej niż trzy słowa. */
    fun finish(stored: String, common: Set<String>): String = shown(whole(stored, common))

    fun shown(text: String): String = cut(text, MAX_SHOWN)

    /** Cały zapamiętany opis, do szukania w nim słów. */
    fun whole(stored: String, common: Set<String>): String {
        val text = sentences(stored).filter { VideoSearchMatcher.normalize(it) !in common }.joinToString(" ")
        return if (VideoSearchMatcher.tokens(text).size < 3) "" else text
    }

    private fun cut(text: String, max: Int): String = if (text.length <= max) text else text.take(max - 1).let { t -> t.substringBeforeLast(' ', t) } + "…"
}

/** Odczyt wszystkich danych z kodu strony filmu. Tego samego używa szukanie i „Sprawdź stronę”. */
internal object FilmReader {
    private val LINK = Regex("<a\\b([^>]*)>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val MARKUP = Regex("<[^>]*>")
    private val COUNT = Regex("\\s*\\(\\s*[\\d.,\\s]+[kKmM]?\\s*\\)\\s*$")
    private fun ld(names: String) = Regex("\"(?:$names)\"\\s*:\\s*(\"(?:[^\"\\\\]|\\\\.)*\"|\\[[^\\]]{0,2000}\\]|\\{[^}]{0,600}\\})")
    private val LD_ACTOR = ld("actors?")
    private val LD_STUDIO = ld("productionCompany")
    private val LD_DESCRIPTION = Regex("\"description\"\\s*:\\s*\"([^\"\\\\]*(?:\\\\.[^\"\\\\]*)*)\"")
    private val STRING = Regex("\"((?:[^\"\\\\]|\\\\.)*)\"")
    private val NAME = Regex("\"name\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
    /** Podpisany wiersz, np. `<b>Studio:</b> <a>Nazwa</a>`. */
    private val LABEL = Regex(">\\s*(?:studios?|wytw[óo]rni[ae]|network|label|producer|production(?: company)?)\\s*(?:</\\w+>\\s*)*:\\s*", RegexOption.IGNORE_CASE)
    private val CATEGORY_LABEL = Regex(">\\s*(?:categor(?:y|ies)|kategori[ae])\\s*(?:</\\w+>\\s*)*:\\s*", RegexOption.IGNORE_CASE)
    /** Opis podpisany w wierszu, np. `<div>Description: <em>…</em></div>` (serwisy KVS). */
    private val DESCRIPTION_LABEL = Regex(">\\s*(?:video\\s+)?(?:description|opis(?: filmu)?|synopsis|beschreibung|descripci[óo]n|descri[çc][ãa]o|descrizione)\\s*(?:</\\w+>\\s*)*:\\s*", RegexOption.IGNORE_CASE)
    private val DESCRIPTION_END = Regex("</?(?:div|li|tr|td|dd|dt|ul|section|article|table|form|h\\d)\\b", RegexOption.IGNORE_CASE)
    private val LEADING = Regex("^(?:\\s*</?(?!a\\b)\\w+[^>]*>)+", RegexOption.IGNORE_CASE)
    private val ROW_END = Regex("</(?:div|li|tr|p|dd|td|ul|section|h\\d)>|<br|<(?:div|li|p|h\\d|section|tr|dt)\\b", RegexOption.IGNORE_CASE)
    private val BLOCK = Regex("<(div|p|section|article|span|td|dd)\\b([^>]*)>", RegexOption.IGNORE_CASE)
    private val DESCRIBED = Regex("(?:^|[\\s_-])(?:description|desc|opis|synopsis)(?:[\\s_-]|$)", RegexOption.IGNORE_CASE)
    private const val MAX = 60
    private const val MAX_SECTIONS = 60
    private const val MAX_BLOCK = 6000

    /** null, gdy strona jest o innym filmie niż [title]. [pick]: opis wskazany przez użytkownika, np. `div.opis`. */
    fun read(html: String, title: String, siteName: String, host: String, pick: String = "", today: Int = FilmDates.today()): FilmInfo? {
        val own = PageFrame.own(html)
        val tags = TagReader.read(html, title, own) ?: return null
        val data = DurationReader.videoData(html)
        val people = data.flatMap { d -> LD_ACTOR.findAll(d).flatMap { values(it.groupValues[1]) }.toList() }
        val studios = data.flatMap { d -> LD_STUDIO.findAll(d).flatMap { values(it.groupValues[1]) }.toList() } + item(html, "productionCompany") + labelled(LABEL, html)
        val personLinks = ArrayList<String>()
        val studioLinks = ArrayList<String>()
        val channelLinks = ArrayList<String>()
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
                SectionPatterns.rank(href, SectionKind.STUDIO) == 0 -> studioLinks
                SectionPatterns.rank(href, SectionKind.CATEGORY) == 0 -> if ("tag" in rel) sureCategories else categoryLinks
                SectionPatterns.isChannel(href) -> channelLinks
                else -> continue
            }
            into += text
        }
        fun studioNames(list: List<String>) = StudioNames.clean(names(list, title), siteName, host)
        val s = pages(studioNames(studios), studioNames(studioLinks)) { StudioNames.key(it) }
        val known = s.names.mapTo(HashSet()) { StudioNames.key(it) }
        val categories = pages(names(sureCategories + labelled(CATEGORY_LABEL, own), title), names(categoryLinks, title)) { TagIndex.key(it) }
        // Ta sama nazwa nie może być jednocześnie wytwórnią i tagiem.
        val sureTags = tags.certain.filter { StudioNames.key(it) !in known }
        val ownTags = PageTags(sureTags + tags.weak.filter { StudioNames.key(it) !in known }, sureTags.size)
        return FilmInfo(ownTags, pages(names(people, title), names(personLinks, title)) { VideoSearchMatcher.normalize(it) }, s, studioNames(channelLinks),
            description(html, title, listOf(siteName, host, host.substringBeforeLast('.')), data, pick), DurationReader.read(html, title), sections.distinct(), FilmDates.read(html, title, today, own),
            PageTags(categories.names.filter { StudioNames.key(it) !in known }, categories.certain.count { StudioNames.key(it) !in known }))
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

    private fun item(html: String, prop: String): List<String> = blocks(html) { it["itemprop"].equals(prop, ignoreCase = true) }.map { it.replace(MARKUP, " ") }

    private fun labelled(label: Regex, html: String): List<String> = label.findAll(html).take(5).flatMap { m ->
        val rest = html.substring(m.range.last + 1, minOf(html.length, m.range.last + 800)).replace(LEADING, "")
        val row = rest.substring(0, ROW_END.find(rest)?.range?.first ?: rest.length)
        val links = LINK.findAll(row).map { it.groupValues[2].replace(MARKUP, " ") }.toList()
        // Bez linku liczy się tylko krótki tekst: dalsza część wiersza to już inne dane.
        links.ifEmpty { listOf(row.replace(MARKUP, " ").substringBefore('|').trim()).filter { it.length in 2..40 } }
    }.toList()

    /** Skąd w kodzie strony da się wziąć opis i jaką ma tam długość; do logu testu strony. */
    fun descriptionSources(html: String, title: String, site: List<String>, pick: String): Map<String, Int> =
        descriptions(html, DurationReader.videoData(html), pick).groupBy({ it.first }) { Descriptions.read(it.second, title, site).length }.mapValues { it.value.max() }

    /**
     * Pierwsze źródło z opisem, a gdy jest ucięte (dane dla wyszukiwarek często mają tylko początek), dłuższe źródło z tym
     * samym początkiem.
     */
    private fun description(html: String, title: String, site: List<String>, data: List<String>, pick: String): String {
        val all = descriptions(html, data, pick).map { Descriptions.read(it.second, title, site) }.filter { VideoSearchMatcher.tokens(it).size >= 3 }.toList()
        val first = all.firstOrNull() ?: return ""
        val start = VideoSearchMatcher.tokens(first).let { if (it.size > 3) it.dropLast(1) else it }.joinToString(" ")
        return all.filter { VideoSearchMatcher.normalize(it).startsWith(start) }.maxBy { it.length }
    }

    private fun described(html: String): List<String> = DESCRIPTION_LABEL.findAll(html).take(3).map { m ->
        val rest = html.substring(m.range.last + 1, minOf(html.length, m.range.last + MAX_BLOCK)).replace(LEADING, "")
        rest.substring(0, DESCRIPTION_END.find(rest)?.range?.first ?: rest.length)
    }.toList()

    private fun descriptions(html: String, data: List<String>, pick: String): Sequence<Pair<String, String>> {
        val metas = DurationReader.metas(html)
        fun meta(name: String) = metas.filter { (it["property"] ?: it["name"] ?: it["itemprop"]).equals(name, ignoreCase = true) }.mapNotNull { it["content"] }
        fun SequenceScope<Pair<String, String>>.named(name: String, list: List<String>) = list.map { name to it }
        return sequence {
            if (pick.isNotEmpty()) yieldAll(named("pick", blocks(html) { matches(pick, it) }.take(1)))
            yieldAll(named("row", described(html)))
            yieldAll(named("ld", data.flatMap { d -> LD_DESCRIPTION.findAll(d).map { DurationReader.unescape(it.groupValues[1]).replace("\\n", "\n").replace("\\r", " ").replace("\\t", " ") }.toList() }))
            yieldAll(named("item", meta("description").takeIf { metas.any { it["itemprop"].equals("description", ignoreCase = true) } }.orEmpty()))
            yieldAll(named("block", blocks(html) { it["itemprop"].equals("description", ignoreCase = true) || DESCRIBED.containsMatchIn(it["class"].orEmpty()) || DESCRIBED.containsMatchIn(it["id"].orEmpty()) }.take(4)))
            yieldAll(named("og", meta("og:description")))
            yieldAll(named("meta", meta("description")))
        }
    }

    /** Czy element ma znacznik, identyfikator i klasy z prostego opisu `div#id.klasa.klasa`. Znacznik jest pod kluczem pustym. */
    private fun matches(pick: String, a: Map<String, String>): Boolean {
        val parts = Regex("([#.]?)((?:[\\w-]|\\\\.)+)").findAll(pick).map { it.groupValues[1] to it.groupValues[2].replace("\\", "") }.toList()
        val classes = a["class"].orEmpty().split(Regex("\\s+"))
        return parts.isNotEmpty() && parts.all { (sign, v) -> when (sign) { "#" -> a["id"] == v; "." -> v in classes; else -> a[""].equals(v, ignoreCase = true) } }
    }

    /** Zawartość elementów, których atrybuty spełniają [wanted], razem z zagnieżdżonymi. */
    private fun blocks(html: String, wanted: (Map<String, String>) -> Boolean): List<String> {
        val out = ArrayList<String>()
        for (m in BLOCK.findAll(html)) {
            val tag = m.groupValues[1]
            if (!wanted(DurationReader.attributes(m.groupValues[2]) + ("" to tag))) continue
            val from = m.range.last + 1
            val body = html.substring(from, minOf(html.length, from + MAX_BLOCK))
            var depth = 1
            var end = body.length
            for (t in Regex("<(/?)$tag\\b", RegexOption.IGNORE_CASE).findAll(body)) {
                depth += if (t.groupValues[1].isEmpty()) 1 else -1
                if (depth == 0) { end = t.range.first; break }
            }
            out += body.substring(0, end)
            if (out.size >= 5) break
        }
        return out
    }
}

/** Porównanie kilku stron filmów jednego serwisu: nazwy i zdania wspólne dla wszystkich to menu, a nie dane filmu. */
internal class FilmFacts(infos: List<FilmInfo>) {
    val films: Int = infos.size
    private val people = own(infos.map { it.people }) { VideoSearchMatcher.normalize(it) }
    private val tags = own(infos.map { it.tags }) { TagIndex.key(it) }
    private val studios = own(infos.map { it.studios }) { StudioNames.key(it) }
    private val categories = own(infos.map { it.categories }) { TagIndex.key(it) }
    val descriptions: Int = Descriptions.common(infos.map { it.description }, 2).let { c -> infos.count { Descriptions.finish(it.description, c).isNotEmpty() } }
    val durations: Int = infos.count { it.duration > 0 }
    val dates: Int = infos.count { it.added != null }
    val exactDates: Int = infos.count { it.added?.exact == true }
    val channelsAreStudios: Boolean = infos.any { it.channelsAreStudios }
    private val channels = own(infos.map { PageTags(it.channels, 0) }) { StudioNames.key(it) }

    /** Własne nazwy każdego filmu. */
    fun names(kind: SectionKind): List<List<String>> = when (kind) {
        SectionKind.PERSON -> people
        SectionKind.TAG -> tags
        SectionKind.CATEGORY -> categories
        SectionKind.STUDIO -> if (channelsAreStudios) studios.zip(channels) { a, b -> a.ifEmpty { b } } else studios
    }

    fun count(kind: SectionKind): Int = names(kind).count { it.isNotEmpty() }

    val fields: Set<FilmField> get() = setOfNotNull(
        FilmField.TAGS.takeIf { count(SectionKind.TAG) > 0 }, FilmField.PEOPLE.takeIf { count(SectionKind.PERSON) > 0 },
        FilmField.STUDIOS.takeIf { count(SectionKind.STUDIO) > 0 }, FilmField.DESCRIPTION.takeIf { descriptions > 0 }, FilmField.DATE.takeIf { dates > 0 }, FilmField.CATEGORIES.takeIf { count(SectionKind.CATEGORY) > 0 }
    )

    private fun own(list: List<PageTags>, key: (String) -> String): List<List<String>> {
        val shared = if (list.size < 2) emptySet() else list.map { p -> p.weak.mapTo(HashSet(), key) as Set<String> }.reduce { a, b -> a intersect b }
        return list.map { p -> p.certain + p.weak.filter { key(it) !in shared } }
    }
}
