package com.jhaiian.clint.browser.videosearch

import org.json.JSONArray
import org.json.JSONObject

/**
 * Dane wielu filmów jednym zapytaniem do WordPressa (`/wp/v2/posts?slug=…`) zamiast otwierania strony każdego z nich.
 * Klasy wpisu (`tag-koncert`, `actors-jan-nowak`) mają wszystkie jego tagi, kategorie i osoby.
 */
internal object WordPressFilms {
    /** WordPress oddaje najwyżej 100 wpisów naraz; do każdego zapytania dochodzi jeszcze film wzorcowy. */
    const val BATCH = 90
    /** Część serwerów odrzuca adresy dłuższe niż 8 kB. */
    const val MAX_ADDRESS = 6_000
    /** Tyle zapytań naraz, gdy pierwsze się udało. */
    const val PARALLEL = 3
    const val MAX_BYTES = 1_500_000
    private const val FIELDS = "link,class_list,date,date_gmt"
    private val LINK = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)

    /** Film z odpowiedzi: adres, klasy wpisu i data. */
    class Post(val link: String, val classes: List<String>, val date: String = "")

    /** Adres interfejsu podany w kodzie strony [html]; null, gdy go nie ma albo prowadzi na inny serwer niż [pageUrl]. */
    fun root(html: String, pageUrl: String): String? = LINK.findAll(html).map { DurationReader.attributes(it.value.drop(5).dropLast(1)) }
        .firstOrNull { it["rel"].orEmpty().trimEnd('/') == "https://api.w.org" }?.get("href")
        ?.takeIf { host(it).isNotEmpty() && host(it) == host(pageUrl) && it.trimEnd('/').endsWith("/wp-json") }?.trimEnd('/')

    /** Nazwa wpisu z adresu filmu; pusta, gdy adres jej nie ma. */
    fun slug(url: String): String = url.substringBefore('#').substringBefore('?').substringAfter("://").trimEnd('/').let { if ('/' in it) it.substringAfterLast('/') else "" }
        .takeIf { s -> s.isNotEmpty() && ',' !in s && '.' !in s && s.any { !it.isDigit() } }.orEmpty()

    /** Same pola potrzebne do oceny filmu: bez treści i zajawek odpowiedź jest wielokrotnie mniejsza. */
    fun address(root: String, slugs: List<String>): String = "$root/wp/v2/posts?per_page=100&_fields=$FIELDS&slug=" + slugs.joinToString(",")

    /** Dzieli filmy na zapytania; bez filmów, których adres nie ma nazwy wpisu. */
    fun batches(films: List<SearchResult>): List<List<SearchResult>> {
        val out = ArrayList<ArrayList<SearchResult>>()
        var length = 0
        films.forEach { r ->
            val size = slug(r.url).length + 1
            if (size == 1) return@forEach
            if (out.isEmpty() || out.last().size >= BATCH || length + size > MAX_ADDRESS) { out += ArrayList<SearchResult>(); length = 0 }
            out.last() += r
            length += size
        }
        return out
    }

    fun date(post: Post): FilmDate? = FilmDates.parse(post.date, FilmDates.today())

    fun parse(json: String): List<Post> = runCatching {
        val a = JSONArray(json)
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { o ->
            // Starsze wersje WordPressa oddają czasem obiekt z numerami zamiast listy.
            val classes = when (val c = o.opt("class_list")) {
                is JSONArray -> (0 until c.length()).map { c.optString(it) }
                is JSONObject -> c.keys().asSequence().map { c.optString(it) }.toList()
                else -> emptyList()
            }
            // Data w UTC; gdy jej nie ma, także zapisana jako same zera, zostaje miejscowa.
            Post(o.optString("link"), classes, o.optString("date_gmt").takeIf { it.isNotEmpty() && !it.startsWith("0000") } ?: o.optString("date"))
        }
    }.getOrDefault(emptyList())

    /** Dane filmu [title] z wpisu. */
    fun info(post: Post, title: String): FilmInfo {
        val names = SectionKind.entries.associateWith { ArrayList<String>() }
        for (c in post.classes) {
            val cut = c.indexOf('-')
            val kind = if (cut > 0) SectionPatterns.kindOf(c.substring(0, cut)) else null
            if (kind != null) names.getValue(kind) += c.substring(cut + 1).replace('-', ' ')
        }
        fun page(kind: SectionKind) = TagReader.clean(names.getValue(kind).filter { it != "uncategorized" }, title).let { PageTags(it, it.size) }
        return FilmInfo(page(SectionKind.TAG), page(SectionKind.PERSON), added = date(post), categories = page(SectionKind.CATEGORY))
    }

    private fun host(url: String) = url.substringAfter("://", "").substringBefore('/').removePrefix("www.").lowercase()
}
