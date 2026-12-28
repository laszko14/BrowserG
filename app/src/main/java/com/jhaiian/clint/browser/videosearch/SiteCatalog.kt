package com.jhaiian.clint.browser.videosearch

import org.json.JSONArray
import org.json.JSONObject

/** Pozycja spisu strony: nazwa, prawdziwy adres i liczba filmów (0, gdy strona jej nie podaje). */
internal data class CatalogEntry(val name: String, val url: String, val count: Int = 0) {
    val key: String by lazy(LazyThreadSafetyMode.NONE) { TagIndex.key(name) }
}

/**
 * Spis jednej strony z chwili [at]: kategorie w całości, a z pozostałych rodzajów tylko najpopularniejsze nazwy. [present] to
 * rodzaje, których działy strona ma, choćby spisu nie dało się odczytać. Rodzaj spoza [present] strony nie dotyczy.
 */
internal class SiteCatalog(val at: Long, val lists: Map<SectionKind, List<CatalogEntry>>, val present: Set<SectionKind>) {
    private val byKey: Map<SectionKind, Map<String, CatalogEntry>> by lazy(LazyThreadSafetyMode.PUBLICATION) { lists.mapValues { (_, l) -> l.asReversed().associateBy { it.key } } }

    fun entries(kind: SectionKind): List<CatalogEntry> = lists[kind].orEmpty()

    fun has(kind: SectionKind): Boolean = kind in present || entries(kind).isNotEmpty()

    fun find(kind: SectionKind, name: String): CatalogEntry? = byKey[kind]?.get(TagIndex.key(name))

    fun fresh(now: Long): Boolean = now - at in 0..KEEP_MS

    /** Kategorie filmu razem z nadrzędnymi, które widać w adresie (`/category/muzyka/` i `/category/muzyka/jazz/`): dział nadrzędny też ma ten film. */
    fun withParents(categories: List<String>): List<String> {
        if (categories.isEmpty() || nested.isEmpty()) return categories
        return (categories + categories.flatMap { nested[TagIndex.key(it)].orEmpty() }).distinctBy { TagIndex.key(it) }
    }

    private val nested: Map<String, List<String>> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val byPath = entries(SectionKind.CATEGORY).associateBy { path(it.url) }
        entries(SectionKind.CATEGORY).associate { e ->
            val own = path(e.url)
            e.key to generateSequence(own.substringBeforeLast('/', "")) { it.substringBeforeLast('/', "").takeIf { p -> p.isNotEmpty() } }.mapNotNull { byPath[it]?.name }.toList()
        }.filterValues { it.isNotEmpty() }
    }

    private fun path(url: String) = url.substringBefore('#').substringBefore('?').substringAfter("://").trimEnd('/')

    fun encode(): String = JSONObject().put("at", at).put("has", JSONArray(present.map { it.key })).apply {
        lists.forEach { (kind, l) -> put(kind.key, JSONArray(l.map { JSONArray(listOf(it.name, it.url, it.count)) })) }
    }.toString()

    companion object {
        /** Po tygodniu spis odświeża się sam. */
        const val KEEP_MS = 7L * 24 * 3_600_000L

        fun parse(text: String): SiteCatalog? = runCatching {
            val o = JSONObject(text)
            val has = VideoSearchPrefs.strings(o.optJSONArray("has"))
            SiteCatalog(o.getLong("at"), SectionKind.entries.associateWith { kind ->
                val a = o.optJSONArray(kind.key) ?: JSONArray()
                (0 until a.length()).map { i -> a.getJSONArray(i).let { CatalogEntry(it.getString(0), it.getString(1), it.optInt(2)) } }
            }.filterValues { it.isNotEmpty() }, SectionKind.entries.filterTo(HashSet()) { it.key in has })
        }.getOrNull()
    }
}

/** Odczyt spisów z kodu stron i odpowiedzi WordPressa. Czyste funkcje, bez Androida. */
internal object CatalogReader {
    private val LINK = Regex("<a\\b((?:[^>\"']|\"[^\"]*\"|'[^']*')*)>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val IMG = Regex("<img\\b((?:[^>\"']|\"[^\"]*\"|'[^']*')*)>", RegexOption.IGNORE_CASE)
    private val MARKUP = Regex("<[^>]*>")
    private const val WORDS = "(?:videos?|vids?|films?|filmy|film[óo]w|clips?|scenes?|movies?|wideo)"
    /** Licznik na końcu tekstu linku: „Koncerty (12)”, „Koncerty 1 234 videos”, „Koncerty 12K”. Goła liczba bez nawiasu lub słowa bywa częścią nazwy. */
    private val COUNT = Regex("\\s*(?:[(\\[]\\s*(\\d[\\d\\s.,]*[kKmM]?)\\s*$WORDS?\\s*[)\\]]|(?<![\\p{L}\\d])(\\d[\\d\\s.,]*[kKmM]?)\\s*$WORDS)\\s*$", RegexOption.IGNORE_CASE)
    private val COUNT_FIRST = Regex("^\\s*(\\d[\\d\\s.,]*[kKmM]?)\\s*$WORDS\\s+", RegexOption.IGNORE_CASE)
    private val AFTER = Regex("^\\s*(?:<(?:span|em|small|b|i|strong|sup|div)\\b[^>]*>\\s*(\\d[\\d\\s.,]*[kKmM]?)\\s*$WORDS?\\s*</|(?:<(?:span|em|small|b|i|strong|sup|div)\\b[^>]*>\\s*)?[(\\[]\\s*(\\d[\\d\\s.,]*[kKmM]?)\\s*$WORDS?\\s*[)\\]])", RegexOption.IGNORE_CASE)
    private val BARE = Regex("^(.*\\p{L}[^\\d]*?)\\s+(\\d[\\d\\s.,]*[kKmM]?)$")
    private val NEXT = Regex("^(next|next page|następna|następna strona|dalej|weiter|suivant|siguiente|»|›|>|→)$", RegexOption.IGNORE_CASE)
    private const val MIN_NAMES = 3

    /** Link ze strony: pełny adres, nazwa i liczba filmów. */
    class Link(val url: String, val name: String, val count: Int, val label: String = name, val next: Boolean = false)

    fun links(html: String, pageUrl: String): List<Link> {
        val host = host(pageUrl)
        return LINK.findAll(html).mapNotNull { m ->
            val a = DurationReader.attributes(m.groupValues[1])
            val url = resolve(pageUrl, a["href"].orEmpty()) ?: return@mapNotNull null
            if (host(url) != host) return@mapNotNull null
            val body = text(m.groupValues[2])
            val image = IMG.find(m.groupValues[2])?.let { text(DurationReader.attributes(it.groupValues[1])["alt"].orEmpty()) }.orEmpty()
            val after = AFTER.find(html.substring(m.range.last + 1, minOf(html.length, m.range.last + 120)))
            val (name, count) = split(body).let { (n, c) -> if (c > 0) n to c else bare(n, url) }
            val title = text(a["title"].orEmpty())
            // Tytuł linku bywa opisem („Wszystkie filmy: …”), więc liczy się dopiero, gdy link nie ma tekstu.
            Link(url, name.ifEmpty { split(title).first }.ifEmpty { split(image).first }, if (count > 0) count else after?.let { number(it.groupValues[1].ifEmpty { it.groupValues[2] }) } ?: 0,
                body, "next" in a["rel"].orEmpty().lowercase().split(' ') || NEXT.matches(body))
        }.toList()
    }

    /** Goła liczba na końcu nazwy („Koncerty 123”) to licznik, chyba że jest też w adresie działu („Lata 80”, `/lata-80/`). */
    private fun bare(name: String, url: String): Pair<String, Int> {
        val m = BARE.find(name) ?: return name to 0
        val digits = m.groupValues[2].filter { it.isDigit() }
        return if (digits in VideoSearchMatcher.tokens(segments(url).lastOrNull().orEmpty())) name to 0 else m.groupValues[1].trim() to number(m.groupValues[2])
    }

    /** Nazwa bez licznika i sam licznik. */
    fun split(text: String): Pair<String, Int> {
        COUNT.find(text)?.let { m -> return text.substring(0, m.range.first).trim() to number(m.groupValues[1].ifEmpty { m.groupValues[2] }) }
        COUNT_FIRST.find(text)?.let { m -> return text.substring(m.range.last + 1).trim() to number(m.groupValues[1]) }
        return text.trim() to 0
    }

    fun number(text: String): Int {
        val t = text.trim()
        val unit = when (t.lastOrNull()?.lowercaseChar()) { 'k' -> 1_000.0; 'm' -> 1_000_000.0; else -> 0.0 }
        if (unit > 0) return ((t.dropLast(1).replace(" ", "").replace(',', '.').toDoubleOrNull() ?: 0.0) * unit).toInt()
        return t.filter { it.isDigit() }.take(9).toIntOrNull() ?: 0
    }

    private fun text(html: String): String = TagReader.decode(html.replace(MARKUP, " ")).replace(Regex("\\s+"), " ").trim()

    /** Spisy działów, do których prowadzi strona (`/categories/`), najwyżej po dwa na rodzaj. */
    fun indexes(links: List<Link>): Map<SectionKind, List<String>> = links.mapNotNull { l ->
        val parts = segments(l.url)
        if (parts.isEmpty() || parts.size > 3 || '?' in l.url) null else SectionPatterns.kindOf(parts.last())?.let { it to l.url }
    }.groupBy({ it.first }) { it.second }.mapValues { (_, l) -> l.distinctBy { PagePatterns.canonical(it) }.take(2) }

    /** Rodzaje, o których świadczą linki strony: spis albo co najmniej dwa działy. */
    fun kinds(links: List<Link>): Set<SectionKind> = indexes(links).keys + SectionKind.entries.filter { kind -> links.count { section(it, kind) } >= 2 }

    private fun section(l: Link, kind: SectionKind): Boolean = SectionPatterns.usable(l.url) && SectionPatterns.rank(l.url, kind) == 0 && segments(l.url).last().let { last ->
        SectionPatterns.kindOf(last) == null && last.any { !it.isDigit() } && !last.equals("page", ignoreCase = true) }

    /**
     * Działy rodzaju [kind] z linków strony. Na stronie spisu ([index]) liczą się też adresy bez nazwy działu (`/koncerty/`),
     * jeśli co najmniej pięć z nich ma tę samą budowę.
     */
    fun entries(links: List<Link>, kind: SectionKind, index: Boolean): List<CatalogEntry> {
        val named = links.filter { good(it.name) && section(it, kind) }
        val list = if (named.size >= MIN_NAMES || !index) named else {
            val learned = SiteNames.learn(links.map { it.url to it.name }, kind)
            if (learned == null || learned.template.isEmpty()) named
            else links.filter { good(it.name) && PagePatterns.canonical(SectionPatterns.urlFor(learned.template, it.name)) == PagePatterns.canonical(it.url) }
        }
        // Ten sam dział bywa podlinkowany kilka razy: raz z licznikiem, raz bez.
        return list.groupBy { TagIndex.key(it.name) }.filterKeys { it.isNotEmpty() }.values.map { l -> l.maxBy { it.count }.let { CatalogEntry(it.name, l.first().url, it.count) } }
    }

    private fun good(name: String): Boolean = name.length in 2..60 && name.any { it.isLetter() } && SectionPatterns.kindOf(name) == null && name.lowercase() !in SKIP && VideoSearchMatcher.tokens(name).size <= 8

    private val SKIP = setOf("all", "more", "see all", "show more", "view all", "all categories", "all tags", "home", "wszystkie", "więcej", "pokaż więcej", "uncategorized", "bez kategorii")

    /** Następna strona spisu [first], z linku „Dalej” albo numeru. */
    fun nextPage(first: String, current: String, links: List<Link>, page: Int): String? =
        ExtraLists.nextPage(first, current, links.firstOrNull { it.next }?.url.orEmpty(), links.mapNotNull { l -> l.label.toIntOrNull()?.let { l.url to it } }, page)

    /** Rodzaj → adresy list nazw w interfejsie WordPressa, z odpowiedzi `/wp/v2/taxonomies`. */
    fun taxonomies(json: String): Map<SectionKind, List<String>> = runCatching {
        val o = JSONObject(json)
        o.keys().asSequence().mapNotNull { slug ->
            val base = o.optJSONObject(slug)?.optString("rest_base").orEmpty().ifEmpty { slug }
            val kind = (listOf(slug, base) + slug.split('_', '-') + base.split('_', '-')).firstNotNullOfOrNull { SectionPatterns.kindOf(it) }
            if (kind == null || !base.all { it.isLetterOrDigit() || it in "_-" }) null else kind to base
        }.toList().groupBy({ it.first }) { it.second }
    }.getOrDefault(emptyMap())

    /** Nazwy z odpowiedzi WordPressa (`/wp/v2/categories`); [host] odrzuca adresy innych stron. */
    fun terms(json: String, pageUrl: String): List<CatalogEntry> = runCatching {
        val a = JSONArray(json)
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { CatalogEntry(text(it.optString("name")), it.optString("link"), it.optInt("count")) }
            .filter { good(it.name) && it.url.startsWith("http") && host(it.url) == host(pageUrl) && "/uncategorized" !in it.url }
    }.getOrDefault(emptyList())

    fun resolve(base: String, href: String): String? {
        val h = TagReader.decode(href).trim()
        if (h.isEmpty() || h.startsWith("#") || h.startsWith("javascript:", ignoreCase = true) || h.startsWith("mailto:", ignoreCase = true)) return null
        return runCatching { java.net.URI(base).resolve(h.replace(" ", "%20")).toString() }.getOrNull()?.substringBefore('#')?.takeIf { it.startsWith("http") }
    }

    private fun segments(url: String) = url.substringAfter("://").substringBefore('#').substringBefore('?').split('/').drop(1).filter { it.isNotEmpty() }

    private fun host(url: String) = url.substringAfter("://", "").substringBefore('/').removePrefix("www.").lowercase()
}

/** Czy rodzaj szukania działa na stronie. */
internal enum class Ability { YES, NO, UNKNOWN }

/** Karta możliwości jednego rodzaju: czy da się od niego zacząć ([start]) i czy da się nim zawęzić wyniki ([narrow]). */
internal data class KindAbility(val start: Ability, val narrow: Ability) {
    /** Strona nie ma tego wcale. */
    val missing: Boolean get() = start == Ability.NO && narrow == Ability.NO
}

/** Co strona potrafi, według jej spisu, nauczonych działów i sprawdzenia. Bez Androida. */
internal object SiteAbilities {
    /**
     * [section]: adres działów tego rodzaju jest znany (wpisany, wskazany lub nauczony). [fields]: co strona podaje przy filmach.
     * [forced]: ręczny wybór użytkownika z ustawień strony.
     */
    fun of(kind: SectionKind, catalog: SiteCatalog?, section: Boolean, fields: SiteFields, now: Long, forced: Boolean? = null): KindAbility {
        if (forced != null) return if (forced) KindAbility(Ability.YES, Ability.YES) else KindAbility(Ability.NO, Ability.NO)
        val given = kind.field in fields.list || kind.field in fields.film
        val sections = when {
            section || catalog?.has(kind) == true -> Ability.YES
            catalog != null -> Ability.NO
            else -> Ability.UNKNOWN
        }
        val narrow = when {
            given || sections == Ability.YES -> Ability.YES
            fields.lacks(kind.field, now) -> Ability.NO
            else -> Ability.UNKNOWN
        }
        // Aktorkę bez działu znajduje też zwykła wyszukiwarka strony, a potwierdza strona filmu.
        val start = if (kind == SectionKind.PERSON && sections == Ability.NO && narrow != Ability.NO) narrow else if (sections == Ability.NO && narrow == Ability.UNKNOWN) Ability.UNKNOWN else sections
        return KindAbility(start, narrow)
    }

    /**
     * Rodzaje do pokazania przy wybranych stronach ([abilities]: karta każdej z nich). Wystarczy jedna strona, która go ma.
     * Rodzaj podawany tylko przy filmach pojawia się dopiero, gdy wybrano już coś innego ([started]).
     */
    fun visible(abilities: List<Map<SectionKind, KindAbility>>, started: Boolean): Set<SectionKind> = if (abilities.isEmpty()) SectionKind.entries.toSet() else
        SectionKind.entries.filterTo(LinkedHashSet()) { kind -> abilities.any { a -> a[kind].let { it == null || it.start != Ability.NO || (started && it.narrow != Ability.NO) } } }

    /** Zapis ręcznych ustawień: `t0,g1`. */
    fun parseForced(text: String): Map<SectionKind, Boolean> = text.split(',').mapNotNull { p -> SectionKind.entries.firstOrNull { it.key == p.dropLast(1) }?.let { it to p.endsWith("1") } }.toMap()

    fun encodeForced(value: Map<SectionKind, Boolean>): String = value.entries.joinToString(",") { it.key.key + if (it.value) "1" else "0" }
}
