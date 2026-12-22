package com.jhaiian.clint.browser.videosearch

import java.net.URI
import java.net.URLEncoder

/**
 * Sposób przechodzenia do kolejnych stron wyników. [AUTO] próbuje po kolei: link „Następna”, wzorzec adresu,
 * przycisk „Pokaż więcej”, przewijanie; pierwszy sposób, który dał nowe wyniki, wygrywa i zostaje zapamiętany.
 */
internal enum class PagingMode {
    AUTO, URL, NEXT, BUTTON, SCROLL;

    companion object {
        fun parse(value: String?): PagingMode = entries.firstOrNull { it.name == value } ?: AUTO

        /** Kolejność prób w trybie automatycznym. */
        val AUTO_ORDER = listOf(NEXT, URL, BUTTON, SCROLL)
    }
}

/** Powód zakończenia czytania jednej strony (pokazywany przy postępie i w teście). */
/** [END]: strona sama pokazała koniec wyników (404, strona bez trafień, ostatnia strona bez „Dalej”, „brak wyników”). */
internal enum class StopReason {
    NONE, PAGES, LIMIT, NO_PAGINATION, NO_NEW, END, TIMEOUT, ERROR,
    /** Strona działa, ale nie ma nic pasującego do zapytania. */
    NO_RESULTS,
    /** Odmowa, wyzwanie dla przeglądarki albo przeciążenie (429). */
    BLOCKED,
    /** Strona czeka na zgodę na dane. */
    CONSENT,
    /** Strona pyta o wiek. */
    AGE,
    /** Kod HTTP 4xx lub 5xx zamiast wyników. */
    SITE_ERROR,
    /** Strona się wczytała, ale nie rozpoznaliśmy na niej listy filmów. */
    UNKNOWN_LAYOUT,
    /** Strona niedawno odmówiła i do końca przerwy jej nie pytamy ([Cooldowns]). */
    PAUSED;

    /** Coś, na co użytkownik może zareagować: otworzyć stronę albo ponowić. */
    val needsAttention: Boolean get() = this == BLOCKED || this == CONSENT || this == AGE || this == SITE_ERROR || this == UNKNOWN_LAYOUT || this == PAUSED
}

/**
 * Wzorzec adresu kolejnych stron: [template] to pełny adres z `{page}` (opcjonalnie z `{q}`), [start] to wartość dla
 * pierwszej strony, [step] to przyrost na stronę (1 dla numerów stron, np. 24 dla przesunięcia wyników).
 */
internal data class PagePattern(val template: String, val start: Int = 1, val step: Int = 1) {
    fun value(page: Int): Int = start + (page - 1) * step

    fun urlFor(page: Int, query: String = ""): String {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        return template.replace("{q:%20}", encoded.replace("+", "%20")).replace("{q:-}", encoded.replace("+", "-"))
            .replace("{q}", encoded).replace("{page}", value(page).toString())
    }
}

/** Zapamiętany dla danej strony sposób przechodzenia dalej (z trybu automatycznego). */
internal data class LearnedPaging(
    val mode: PagingMode, val pattern: PagePattern? = null,
    /** Link „Dalej” był widoczny już w samym pobranym kodzie, więc jego brak na pierwszej stronie oznacza koniec wyników. */
    val light: Boolean = false
) {
    /** Strona pokazuje link „Dalej”, gdy ma dalszy ciąg, więc bez niego można pamiętać, że wyników nie ma więcej ([SinglePage]). */
    val showsNext: Boolean get() = mode == PagingMode.NEXT
}

/**
 * Strona, która pokazuje wszystkie wyniki od razu: przy [items] filmach nie zadziałał żaden sposób przejścia dalej.
 * Przy tylu samo albo mniej nie trzeba sprawdzać tego znowu w karcie; dłuższa lista może już mieć dalszy ciąg.
 */
internal data class SinglePage(val items: Int, val at: Long) {
    fun covers(count: Int, now: Long): Boolean = count in 1..items && now - at in 0..KEEP_MS

    companion object {
        const val KEEP_MS = 30L * 24 * 3_600_000
    }
}

/** Co zrobić z kolejną stroną wyników, na której wszystkie filmy są już znane. */
internal object RepeatedPage {
    /**
     * Czy to koniec wyników. [moved]: strona ma inne filmy niż poprzednia, więc przejście zadziałało; [proven]: ten sposób dał już
     * wcześniej nowe filmy; [covered]: wszystkie filmy podał wcześniej dział; [repeats]: ile takich stron było tuż przed nią.
     */
    fun ends(moved: Boolean, proven: Boolean, covered: Boolean, hasNext: Boolean, repeats: Int): Boolean =
        if (moved) covered || !hasNext || repeats >= 1 else proven
}

/** Czyste funkcje paginacji: wyznaczanie wzorca adresu z linków paginacji i klucz deduplikacji adresów. */
internal object PagePatterns {
    private val NUMBER = Regex("^\\d{1,7}$")
    private val SEGMENT = Regex("^(\\D*?)(\\d{1,7})(\\D*)$")

    /**
     * Wyznacza wzorzec z adresu bieżącej strony [current] i linków paginacji [links] (adres, numer strony z napisu linku).
     * Szuka parametru albo fragmentu ścieżki, którego wartość rośnie liniowo z numerem strony. Null, gdy nic pasującego.
     */
    fun derive(current: String, links: List<Pair<String, Int>>): PagePattern? {
        val base = parse(current) ?: return null
        val baseHost = base.host?.removePrefix("www.")?.lowercase() ?: return null
        // Miejsce wartości -> lista (numer strony, wartość, adres linku)
        val found = LinkedHashMap<String, MutableList<Triple<Int, Long, String>>>()
        for ((href, n) in links) {
            if (n < 2 || n > 999) continue
            val link = parse(href) ?: continue
            if (link.host?.removePrefix("www.")?.lowercase() != baseHost) continue
            val baseQuery = queryMap(base.rawQuery)
            val linkQuery = queryMap(link.rawQuery)
            for ((name, value) in linkQuery) {
                if (!NUMBER.matches(value)) continue
                if (baseQuery[name] == value) continue
                found.getOrPut("q:$name") { ArrayList() }.add(Triple(n, value.toLong(), href))
            }
            val bp = segments(base.rawPath)
            val lp = segments(link.rawPath)
            if (bp.size == lp.size) {
                val diff = bp.indices.filter { bp[it] != lp[it] }
                if (diff.size == 1) {
                    val i = diff[0]
                    val m = SEGMENT.find(lp[i])
                    val bm = SEGMENT.find(bp[i])
                    // Fragment ścieżki z numerem: /page/2/ wobec /page/1/, /strona-2 wobec /strona-1.
                    if (m != null && (bm == null || (bm.groupValues[1] == m.groupValues[1] && bm.groupValues[3] == m.groupValues[3]))) {
                        found.getOrPut("p:$i:${m.groupValues[1]}:${m.groupValues[3]}") { ArrayList() }.add(Triple(n, m.groupValues[2].toLong(), href))
                    }
                }
            } else if (lp.size in bp.size + 1..bp.size + 2 && lp.subList(0, bp.size) == bp) {
                // Numer dopisany na końcu ścieżki: /szukaj/kot -> /szukaj/kot/2 albo /szukaj/kot/page/2.
                val i = lp.size - 1
                val m = SEGMENT.find(lp[i])
                if (m != null) found.getOrPut("p:$i:${m.groupValues[1]}:${m.groupValues[3]}") { ArrayList() }.add(Triple(n, m.groupValues[2].toLong(), href))
            }
        }
        val best = found.entries
            .mapNotNull { (key, list) -> fit(list.distinctBy { it.first })?.let { Triple(key, list, it) } }
            .maxByOrNull { it.second.size } ?: return null
        val (key, list, fitted) = best
        val sample = list.maxBy { it.first }
        val template = substitute(sample.third, key, sample.second) ?: return null
        return PagePattern(template, fitted.first, fitted.second)
    }

    /**
     * Zgadywane wzorce kolejnych stron, gdy pierwsza strona wyników nie ma żadnej paginacji: najczęstsze parametry
     * (`page`, `p`), fragmenty ścieżki (`/page/2/`, `/2/`) i przesunięcie wyników (`start`). Silnik sprawdza je po kolei
     * i bierze pierwszy, który dał nowe filmy. [perPage] to liczba pozycji na pierwszej stronie (dla `start`).
     * [wordpress]: najpierw oba adresy stron WordPressa; `p` pomijamy, bo oznacza tam numer wpisu.
     */
    fun guesses(current: String, perPage: Int, wordpress: Boolean = false): List<PagePattern> {
        val uri = parse(current.substringBefore('#')) ?: return emptyList()
        val params = queryMap(uri.rawQuery)
        val path = uri.rawPath.orEmpty().ifEmpty { "/" }
        val query = uri.rawQuery?.let { "?$it" }.orEmpty()
        val origin = "${uri.scheme}://${uri.rawAuthority}"
        val dir = path.trimEnd('/')
        val out = ArrayList<PagePattern>()
        fun param(name: String, start: Int = 1, step: Int = 1) {
            if (name in params) return
            val sep = if (query.isEmpty()) "?" else "&"
            out += PagePattern("$origin$path$query$sep$name={page}", start, step)
        }
        // Ścieżka: /szukaj/?q=x -> /szukaj/page/2/?q=x oraz /szukaj/2/?q=x (bez dublowania istniejącego /page/N).
        val pagePath = if (Regex("/page/\\d+/?$").containsMatchIn(dir)) null else PagePattern("$origin$dir/page/{page}/$query")
        if (wordpress) {
            pagePath?.let { out += it }
            param("paged")
            param("page")
            if (perPage in 5..200) param("start", 0, perPage)
            return out.distinctBy { it.template }
        }
        param("page")
        param("p")
        pagePath?.let { out += it }
        out += PagePattern("$origin$dir/{page}/$query")
        if (perPage in 5..200) param("start", 0, perPage)
        return out.distinctBy { it.template }
    }

    /** Czy [pattern] to własny adres stron WordPressa (`/page/N/` albo `paged=N`): 404 pod oboma oznacza brak kolejnej strony. */
    fun isWordPressPage(pattern: PagePattern): Boolean =
        pattern.template.contains("/page/{page}/") || Regex("[?&]paged=\\{page\\}").containsMatchIn(pattern.template)

    /** Dopasowanie wartość = start + (n-1)*step; zwraca (start, step) albo null. */
    private fun fit(points: List<Triple<Int, Long, String>>): Pair<Int, Int>? {
        if (points.isEmpty()) return null
        if (points.size == 1) {
            val (n, v) = points[0].let { it.first to it.second }
            return when {
                v == n.toLong() -> 1 to 1
                v == (n - 1).toLong() -> 0 to 1
                v > n && v % (n - 1) == 0L -> 0 to (v / (n - 1)).toInt()
                else -> null
            }
        }
        val sorted = points.sortedBy { it.first }
        val (n1, v1) = sorted[0].first to sorted[0].second
        val (n2, v2) = sorted[1].first to sorted[1].second
        val dv = v2 - v1
        val dn = n2 - n1
        if (dn <= 0 || dv <= 0 || dv % dn != 0L) return null
        val step = dv / dn
        val start = v1 - step * (n1 - 1)
        if (start < 0 || step > 10_000) return null
        if (sorted.any { it.second != start + step * (it.first - 1) }) return null
        return start.toInt() to step.toInt()
    }

    private fun substitute(href: String, key: String, value: Long): String? {
        val clean = href.substringBefore('#')
        return if (key.startsWith("q:")) {
            val name = Regex.escape(key.removePrefix("q:"))
            val re = Regex("([?&]$name=)$value(?=&|$)")
            if (re.containsMatchIn(clean)) re.replace(clean) { it.groupValues[1] + "{page}" } else null
        } else {
            val parts = key.split(':')
            val index = parts[1].toInt()
            val uri = parse(clean) ?: return null
            val segs = segments(uri.rawPath).toMutableList()
            if (index !in segs.indices) return null
            segs[index] = parts[2] + "{page}" + parts[3]
            val trailing = if (uri.rawPath.endsWith("/")) "/" else ""
            val path = "/" + segs.joinToString("/") + trailing
            val query = uri.rawQuery?.let { "?$it" }.orEmpty()
            "${uri.scheme}://${uri.rawAuthority}$path$query"
        }
    }

    private fun parse(url: String): URI? = runCatching { URI(url.trim().replace(" ", "%20")) }.getOrNull()?.takeIf { it.host != null }

    private fun segments(path: String?): List<String> = path.orEmpty().split('/').filter { it.isNotEmpty() }

    private fun queryMap(raw: String?): Map<String, String> = raw.orEmpty().split('&').filter { it.isNotEmpty() }
        .associate { it.substringBefore('=') to it.substringAfter('=', "") }

    /** Parametry śledzące, pomijane przy porównywaniu adresów wyników (powtórka z innym `utm_` to ten sam film). */
    private val TRACKING = setOf(
        "fbclid", "gclid", "dclid", "yclid", "msclkid", "mc_cid", "mc_eid", "igshid", "_ga", "_gl", "ref", "ref_src",
        "referrer", "spm", "si", "pos", "position", "rank", "qid", "search_id", "query_id"
    )

    /** Klucz deduplikacji: bez fragmentu, bez `www.`, bez parametrów śledzących, z posortowanymi parametrami. */
    fun canonical(url: String): String {
        val uri = parse(url) ?: return url.substringBefore('#')
        val host = uri.host.removePrefix("www.").lowercase()
        val path = uri.rawPath.orEmpty().trimEnd('/')
        val params = uri.rawQuery.orEmpty().split('&').filter { it.isNotEmpty() }
            .filterNot { p -> val name = p.substringBefore('=').lowercase(); name.startsWith("utm_") || name in TRACKING }
            .sorted()
        val port = if (uri.port > 0) ":${uri.port}" else ""
        return host + port + path + if (params.isEmpty()) "" else "?" + params.joinToString("&")
    }

    /**
     * Zamienia zakodowany tekst wyszukiwania w adresie na `{q}`, żeby wzorzec dało się zapamiętać dla kolejnych wyszukiwań.
     * Null, gdy tekstu nie widać w adresie.
     */
    fun generalize(template: String, query: String): String? {
        val q = query.trim()
        if (q.isEmpty()) return null
        val plus = URLEncoder.encode(q, "UTF-8")
        // Wariant zapisu spacji zostaje w znaczniku, żeby kolejne wyszukiwanie zbudowało adres tak samo.
        val variants = linkedMapOf(plus to "{q}", plus.replace("+", "%20") to "{q:%20}", plus.replace("+", "-") to "{q:-}")
        for ((v, token) in variants) {
            val re = Regex("(?<=[=/])" + Regex.escape(v) + "(?=[&/?#.]|$)", RegexOption.IGNORE_CASE)
            if (re.containsMatchIn(template)) return re.replace(template) { token }
        }
        return null
    }
}

/**
 * Odsiew pozycji, które nie są filmami z wyników: linki partnerskie i reklamowe (parametry `aff_sub`, `campaign`,
 * `track`…), strona główna, działy typu kategorie, modelki, kanały, logowanie oraz obce domeny w bocznych listach.
 */
internal object ResultFilter {
    private val AFFILIATE = Regex(
        "(^|[?&])(aff|aff_id|aff_sub\\d*|affiliate|affiliate_id|campaign|campaign_id|utm_campaign|track|tracking|tour|realdomain|clickid|click_id|subid|sub_id|offer_id|fp_sid)=",
        RegexOption.IGNORE_CASE
    )
    private val NON_VIDEO = setOf(
        "categories", "category", "tags", "tag", "models", "model", "pornstars", "pornstar", "channels", "channel", "actors", "actor",
        "studios", "studio", "studia", "networks", "network", "paysites", "producers", "producer", "productions", "brands", "labels", "wytwornia", "wytwornie", "search", "login", "signin", "signup", "register", "join", "members", "member", "user", "users", "profile",
        "playlists", "playlist", "community", "live", "cams", "cam", "premium", "upload", "contact", "dmca", "terms", "privacy", "faq"
    )
    private val VIDEO_HINT = setOf("video", "videos", "watch", "v", "embed", "clip", "clips", "movie", "movies", "film", "play", "view")

    /** Czy co najmniej połowa adresów [urls] prowadzi do domeny [sourceHost]: wtedy obce domeny na liście to reklamy. */
    fun mostlyOwn(urls: List<String>, sourceHost: String): Boolean {
        val base = registrable(sourceHost.lowercase().removePrefix("www."))
        if (base.isEmpty() || urls.isEmpty()) return false
        return urls.count { url -> runCatching { URI(url.trim().replace(" ", "%20")).host }.getOrNull()?.let { registrable(it.lowercase()) } == base } * 2 >= urls.size
    }

    /** [ownList]: lista strony prowadzi głównie do niej samej ([mostlyOwn]), więc obca domena odpada także w głównej liście. */
    fun isJunk(url: String, sourceHost: String, sideGroup: Int, ownList: Boolean = false): Boolean {
        val uri = runCatching { URI(url.trim().replace(" ", "%20")) }.getOrNull() ?: return false
        val query = uri.rawQuery.orEmpty()
        if (query.isNotEmpty() && AFFILIATE.containsMatchIn(query)) return true
        val segments = uri.rawPath.orEmpty().split('/').filter { it.isNotEmpty() }.map { it.lowercase() }
        if (segments.isEmpty() && query.isEmpty()) return true
        if (segments.isNotEmpty() && segments[0] in NON_VIDEO && segments.none { it in VIDEO_HINT }) return true
        val host = uri.host?.lowercase()?.removePrefix("www.").orEmpty()
        val base = sourceHost.lowercase().removePrefix("www.")
        if ((sideGroup > 0 || ownList) && host.isNotEmpty() && base.isNotEmpty() && registrable(host) != registrable(base)) return true
        return false
    }

    private fun registrable(host: String): String = host.split('.').takeLast(2).joinToString(".")
}
