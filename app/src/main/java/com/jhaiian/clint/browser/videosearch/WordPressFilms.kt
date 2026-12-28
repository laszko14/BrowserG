package com.jhaiian.clint.browser.videosearch

import org.json.JSONArray
import org.json.JSONObject

/**
 * Dane wielu filmów jednym zapytaniem do WordPressa (`/wp/v2/posts?slug=…`) zamiast otwierania strony każdego z nich.
 * Klasy wpisu (`tag-koncert`, `actors-jan-nowak`) mają wszystkie jego tagi, kategorie i osoby.
 */
internal object WordPressFilms {
    const val BATCH = 40
    const val MAX_BYTES = 1_500_000
    private val CUT = Regex("(?:\\[?(?:…|&hellip;|&#8230;|\\.\\.\\.)]?)\\s*(?:<a\\b.*)?(?:</p>)?\\s*$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val LINK = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)

    /** Film z odpowiedzi: adres, klasy wpisu i zajawka; [content] tylko wtedy, gdy o nią pytano. */
    class Post(val link: String, val classes: List<String>, val excerpt: String, val content: String = "", val date: String = "") {
        /** Zajawka jest ucięta, a całej treści nie znamy. */
        val cut: Boolean get() = content.isEmpty() && CUT.containsMatchIn(excerpt)
    }

    /** Adres interfejsu podany w kodzie strony [html]; null, gdy go nie ma albo prowadzi na inny serwer niż [pageUrl]. */
    fun root(html: String, pageUrl: String): String? = LINK.findAll(html).map { DurationReader.attributes(it.value.drop(5).dropLast(1)) }
        .firstOrNull { it["rel"].orEmpty().trimEnd('/') == "https://api.w.org" }?.get("href")
        ?.takeIf { host(it).isNotEmpty() && host(it) == host(pageUrl) && it.trimEnd('/').endsWith("/wp-json") }?.trimEnd('/')

    /** Nazwa wpisu z adresu filmu; pusta, gdy adres jej nie ma. */
    fun slug(url: String): String = url.substringBefore('#').substringBefore('?').substringAfter("://").trimEnd('/').let { if ('/' in it) it.substringAfterLast('/') else "" }
        .takeIf { s -> s.isNotEmpty() && ',' !in s && '.' !in s && s.any { !it.isDigit() } }.orEmpty()

    /** [whole]: razem z pełną treścią wpisów, bo zajawka ma tylko około 55 pierwszych słów opisu. */
    fun address(root: String, slugs: List<String>, whole: Boolean = false): String = "$root/wp/v2/posts?per_page=100&_fields=link,class_list,excerpt,date,date_gmt${if (whole) ",content" else ""}&slug=" + slugs.joinToString(",")

    /** Same daty wpisów, gdy resztę danych już znamy: odpowiedź jest wtedy ponad sto razy mniejsza. */
    fun dates(root: String, slugs: List<String>): String = "$root/wp/v2/posts?per_page=100&_fields=link,date,date_gmt&slug=" + slugs.joinToString(",")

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
            Post(o.optString("link"), classes, o.optJSONObject("excerpt")?.optString("rendered").orEmpty(), o.optJSONObject("content")?.optString("rendered").orEmpty(),
                // Data w UTC; gdy jej nie ma, także zapisana jako same zera, zostaje miejscowa.
                o.optString("date_gmt").takeIf { it.isNotEmpty() && !it.startsWith("0000") } ?: o.optString("date"))
        }
    }.getOrDefault(emptyList())

    /** Dane filmu [title] z wpisu. */
    fun info(post: Post, title: String, site: List<String>): FilmInfo {
        val names = SectionKind.entries.associateWith { ArrayList<String>() }
        for (c in post.classes) {
            val cut = c.indexOf('-')
            val kind = if (cut > 0) SectionPatterns.kindOf(c.substring(0, cut)) else null
            if (kind != null) names.getValue(kind) += c.substring(cut + 1).replace('-', ' ')
        }
        fun page(kind: SectionKind) = TagReader.clean(names.getValue(kind).filter { it != "uncategorized" }, title).let { PageTags(it, it.size) }
        return FilmInfo(page(SectionKind.TAG), page(SectionKind.PERSON), page(SectionKind.STUDIO), description = listOf(post.content, post.excerpt).map { Descriptions.read(it, title, site) }.maxBy { it.length }, added = date(post), categories = page(SectionKind.CATEGORY))
    }

    private fun host(url: String) = url.substringAfter("://", "").substringBefore('/').removePrefix("www.").lowercase()
}
