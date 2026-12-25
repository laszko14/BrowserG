package com.jhaiian.clint.browser.videosearch

import java.net.URLEncoder

/**
 * Anonimizuje log diagnostyczny przed skopiowaniem: adresy i domeny zamienia na `xxx.com`, nazwy stron na `strona1`,
 * `strona2`…, a wpisane zapytanie na `{q}`. Zostaje wszystko, co potrzebne do diagnozy: ścieżki i parametry adresów
 * (bez domeny), tryb doładowania, liczby wyników, powody zatrzymania i błędy.
 */
internal class VideoSearchLogRedactor(queries: List<String>, sources: List<Pair<String, String>>) {
    constructor(query: String, sources: List<Pair<String, String>>) : this(listOf(query), sources)

    /** [sources]: pary (nazwa, szablon adresu) w kolejności nadawania aliasów. */
    private val aliases: List<Pair<Regex, String>>
    private val queryForms: List<String>
    private val cutQueries: List<Regex>
    /** Nazwy z kilku słów z dowolnym zapisem odstępu, także zakodowanym w adresie kilka razy (`jan%252Bnowak`). */
    private val spacedQueries: List<Regex>

    init {
        val list = ArrayList<Pair<Regex, String>>()
        sources.forEachIndexed { i, (name, template) ->
            val alias = "strona${i + 1}"
            val words = LinkedHashSet<String>()
            if (name.trim().length >= 3) words += name.trim()
            hostOf(template)?.let { host ->
                words += host
                host.split('.').takeLast(2).takeIf { it.size == 2 }?.let { words += it.joinToString(".") }
                host.substringBeforeLast('.').substringAfterLast('.').takeIf { it.length >= 3 }?.let { words += it }
            }
            words.sortedByDescending { it.length }.forEach { list += Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(it) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE) to alias }
        }
        aliases = list.sortedByDescending { it.first.pattern.length }
        // Każda wpisana nazwa także bez polskich znaków (tak wygląda w adresach) i w odwrotnej kolejności („Nowak Jan”).
        val texts = queries.map { it.trim() }.filter { it.length >= 2 }.flatMap { q ->
            val plain = VideoSearchMatcher.normalize(q)
            listOf(q, plain) + listOf(q, plain).map { it.split(' ').filter { w -> w.isNotEmpty() }.reversed().joinToString(" ") }
        }.filter { it.length >= 2 }.distinct()
        queryForms = texts.flatMap { q ->
            listOf(q, URLEncoder.encode(q, "UTF-8"), URLEncoder.encode(q, "UTF-8").replace("+", "%20"), URLEncoder.encode(URLEncoder.encode(q, "UTF-8"), "UTF-8"), q.replace(' ', '-'), q.replace(' ', '_'), q.replace(" ", ""))
        }.distinct().sortedByDescending { it.length }
        spacedQueries = texts.map { it.split(Regex("[\\s_+.\\-]+")).filter { w -> w.isNotEmpty() } }.filter { it.size > 1 }.distinct().map { w ->
            Regex(w.joinToString(GAP) { Regex.escape(it) } + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
        }
        cutQueries = texts.mapNotNull { cutForm(it) }
    }

    /**
     * Zapytanie ucięte na końcu (log skraca długie napisy) albo zapisane z innymi odstępami: co najmniej 60% liter od
     * początku, jako osobny fragment tekstu. Null dla krótkich zapytań, bo pasowałyby do zwykłych słów logu.
     */
    private fun cutForm(q: String): Regex? {
        val letters = q.filter { it.isLetterOrDigit() }
        val must = maxOf(5, (letters.length * 3 + 4) / 5)
        if (letters.length <= must) return null
        val gap = "[\\s_+.\\-]{0,3}"
        val head = letters.take(must).map { Regex.escape(it.toString()) }.joinToString(gap)
        val tail = letters.drop(must).map { Regex.escape(it.toString()) }.foldRight("") { ch, rest -> "(?:$gap$ch$rest)?" }
        return Regex("(?<![\\p{L}\\p{N}])$head$tail(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
    }

    fun redact(text: String): String {
        var out = text
        // Kolejność: domeny w adresach, nazwy stron (także nazwy wyglądające jak domena), pozostałe domeny, zapytanie.
        out = URL.replace(out) { m -> m.groupValues[1] + "://xxx.com" }
        for ((re, alias) in aliases) out = re.replace(out, alias)
        out = DOMAIN.replace(out, "xxx.com")
        for (form in spacedQueries) out = form.replace(out, "{q}")
        for (form in queryForms) out = out.replace(form, "{q}", ignoreCase = true)
        for (cut in cutQueries) out = cut.replace(out, "{q}")
        return out
    }

    companion object {
        private const val GAP = "(?:[\\s_+.\\-]|%(?:25)*(?:20|2B|2D|5F))+"
        private val URL = Regex("(?i)\\b(https?|wss?)://[^/\\s'\"?#]+")
        private val DOMAIN = Regex(
            "(?i)(?<![\\p{L}\\p{N}@/.-])(?:www\\.)?(?:[a-z0-9-]+\\.)+(?:com|net|org|pl|eu|de|uk|ru|tv|io|me|to|cc|co|info|xxx|sex|porn|tube|video|biz|xyz|club|site|online|top|vip|fun|app)(?![\\p{L}\\p{N}-])"
        )

        /**
         * Kształt ścieżki adresu filmu do logu, bez treści: liczby jako `N`, słowa jako `w`, slug jako `slug(długość)`,
         * np. `/video/N/slug(24)/` albo `/watch?v=id(11)`. Pomaga ustalić budowę adresów strony bez jej adresu i tytułów.
         */
        fun pathShape(url: String): String {
            val rest = url.substringAfter("://", url).substringAfter('/', "")
            val path = "/" + rest.substringBefore('?').substringBefore('#')
            val shaped = path.split('/').joinToString("/") { seg ->
                when {
                    seg.isEmpty() -> ""
                    seg.all { it.isDigit() } -> "N"
                    seg.length <= 12 && seg.all { it.isLetter() } && seg.lowercase() in SAFE -> seg.lowercase()
                    seg.contains('-') || seg.contains('_') -> "slug(${seg.length})"
                    else -> "id(${seg.length})"
                }
            }
            val params = rest.substringAfter('?', "").substringBefore('#').split('&').filter { it.isNotEmpty() }
                .joinToString("&") { p -> p.substringBefore('=').take(12) + "=" + if (p.substringAfter('=', "").all { it.isDigit() }) "N" else "id" }
            return shaped + if (params.isEmpty()) "" else "?$params"
        }

        /** Typowe nazwy części ścieżki, które nic nie zdradzają i pomagają rozpoznać budowę strony. */
        private val SAFE = setOf(
            "video", "videos", "watch", "v", "embed", "film", "films", "movie", "movies", "clip", "clips", "play", "view", "post", "p",
            "search", "tag", "tags", "category", "categories", "channel", "channels", "model", "models", "studio", "studios", "network", "networks", "page", "en", "pl", "de", "w", "s"
        )

        /** Domena z szablonu adresu (bez `www.`), bez Androida, żeby dało się to testować. */
        fun hostOf(template: String): String? =
            Regex("(?i)^[a-z]+://([^/:?#\\s]+)").find(template.trim())?.groupValues?.get(1)?.lowercase()?.removePrefix("www.")
    }
}
