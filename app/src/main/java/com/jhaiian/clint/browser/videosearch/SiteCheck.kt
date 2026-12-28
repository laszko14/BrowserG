package com.jhaiian.clint.browser.videosearch

/** Co sprawdza „Sprawdź stronę”, w kolejności na ekranie i w przebiegu. */
internal enum class CheckStep { ENTRY, SEARCH, FILMS, PAGES, VIDEO, DESCRIPTION, DATE, PERSON, STUDIO, TAG, CATEGORY, COMBINE, SPEED }

/** NONE: strona tego nie ma, więc to nie błąd. UNCHECKED: próby nie dało się wykonać. */
internal enum class CheckStatus {
    WAITING, RUNNING, OK, PART, FAIL, NONE, UNCHECKED;

    companion object { fun parse(text: String): CheckStatus = entries.firstOrNull { it.name == text && it != RUNNING } ?: WAITING }
}

/** Dowód albo powód przy wyniku; teksty w `SiteCheckUi.kt`. Argumenty nie zawierają nazwisk ani szukanych słów. */
internal enum class CheckNote {
    ENTRY_OK, MOVED, BLOCKED, AGE, CONSENT, HTTP, NO_ANSWER, TOO_MANY, NOT_REACHED, NEED_WORD,
    SEARCH_OK, SEARCH_ONE, SEARCH_FOUND, SEARCH_IGNORES, SEARCH_NO_WORD, SEARCH_NOTHING, EMPTY_FILLED, EMPTY_CLEAN,
    FILMS, THUMBS, DURATIONS, SIDE, IMAGES_NEEDED, NO_FILMS,
    PAGES_OK, PAGES_END, PAGES_SHORT, PAGES_FAILED,
    VIDEO_DURATION, VIDEO_NO_DURATION, VIDEO_PEOPLE, VIDEO_TAGS, VIDEO_NOTHING,
    VIDEO_COMPARED, VIDEO_DURATIONS, DESCRIPTION_OK, DESCRIPTION_NONE, DATE_LIST, DATE_FILM, DATE_ROUGH, DATE_NONE, ON_LIST, ON_FILM, NOT_ON_FILM,
    SECTION_OK, SECTION_UNCONFIRMED, SECTION_NUMBERS, SECTION_NO_INDEX, SECTION_UNKNOWN, SECTION_REJECTED, SECTION_OFF,
    BY_SEARCH, NOT_BY_SEARCH, LABELS, NO_LABELS, JOINED, NOT_JOINED,
    CATALOG, CATALOG_COUNTS, CATEGORY_OK, CATEGORY_SHORT, CATEGORY_ONE_PAGE, CATEGORY_FAILED,
    PAIR_PERSON, PAIR_PERSON_UNSURE, PAIR_PERSON_NONE, PAIR_TAG, PAIR_TAG_UNSURE, PAIR_TAG_NONE, PAIR_NO_FILM,
    LIGHT_OK, LIGHT_DIFFERENT, LIGHT_IMAGES, LIGHT_MANUAL
}

internal data class Note(val id: CheckNote, val args: List<String> = emptyList()) {
    constructor(id: CheckNote, vararg args: Any) : this(id, args.map { it.toString() })
}

internal data class CheckResult(val step: CheckStep, val status: CheckStatus = CheckStatus.WAITING, val notes: List<Note> = emptyList())

/** Podsumowanie: ile z prób, które coś mówią (bez „brak na stronie”), się udało. */
internal data class CheckScore(val ok: Int, val of: Int) {
    companion object {
        fun of(results: List<CheckResult>): CheckScore {
            val counted = results.filter { it.status != CheckStatus.NONE }
            return CheckScore(counted.count { it.status == CheckStatus.OK }, counted.size)
        }
    }
}

/** Dobór słów, które na pewno są na stronie, z tytułów jej filmów. */
internal object SiteWords {
    /** Wymyślone słowo, po którym strona nie powinna nic znaleźć. */
    const val NONSENSE = "qzxvwkjyq"
    private val STOP = setOf("with", "that", "this", "from", "your", "what", "when", "have", "just", "jest", "przez", "oraz", "która", "ktora", "video", "videos",
        "film", "filmy", "movie", "movies", "full", "part", "watch", "free", "best", "more", "2160p", "1080p", "720p", "official", "about", "their", "there", "nie")

    /** Dwa różne słowa: częste, ale nie w większości tytułów, i takie, które nie występują razem. Mniej, gdy tytułów brakuje. */
    fun pick(titles: List<String>, host: String): List<String> {
        val sets = titles.map { t -> VideoSearchMatcher.tokens(t).toSet() }.distinct()
        if (sets.size < 4) return emptyList()
        val site = VideoSearchMatcher.normalize(host).replace(" ", "")
        val counts = sets.flatten().groupingBy { it }.eachCount()
            .filter { (w, n) -> w.length in 4..14 && w.all { it.isLetter() } && w !in STOP && w !in site && n * 2 <= sets.size }
        val order = counts.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenByDescending { it.key.length }.thenBy { it.key }).map { it.key }
        val first = order.firstOrNull() ?: return emptyList()
        val second = order.drop(1).firstOrNull { w -> sets.none { first in it && w in it } } ?: order.getOrNull(1)
        return listOfNotNull(first, second)
    }
}

/** Jedna próba wyszukiwania: słowo, filmy (klucze adresów) i ich tytuły. */
internal class SearchProbe(val word: String, val keys: Set<String>, val titles: List<String>) {
    /** Udział tytułów ze słowem [w]. */
    fun share(w: String): Float = if (titles.isEmpty()) 0f else titles.count { VideoSearchMatcher.normalize(w) in VideoSearchMatcher.normalize(it) }.toFloat() / titles.size
}

internal enum class SearchVerdict { WORKS, IGNORES, UNCLEAR, NOTHING }

/** Czy adres naprawdę szuka: dwa słowa muszą dać różne listy, a słowo ma być widać w tytułach częściej niż bez niego. */
internal object SearchJudge {
    private const val VISIBLE = 0.2f
    private const val SAME = 0.6f

    fun judge(a: SearchProbe, b: SearchProbe): SearchVerdict {
        if (a.keys.isEmpty() && b.keys.isEmpty()) return SearchVerdict.NOTHING
        if (a.keys.isEmpty() || b.keys.isEmpty()) {
            val one = if (a.keys.isEmpty()) b else a
            return if (one.share(one.word) >= VISIBLE) SearchVerdict.WORKS else SearchVerdict.UNCLEAR
        }
        val gain = maxOf(a.share(a.word) - b.share(a.word), b.share(b.word) - a.share(b.word))
        if (gain >= VISIBLE) return SearchVerdict.WORKS
        val common = a.keys.count { it in b.keys }.toFloat() / minOf(a.keys.size, b.keys.size)
        return if (common >= SAME) SearchVerdict.IGNORES else SearchVerdict.UNCLEAR
    }
}

/** Adresy wyszukiwania z opisów, które podaje sama strona, i typowe dla znanych silników. */
internal object SiteTemplates {
    private val URL_TAG = Regex("<(?:\\w+:)?Url\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val ATTRIBUTE = Regex("(\\w+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")
    private val OPTIONAL = Regex("[?&][^=&?]+=\\{[^}]*\\}")

    fun fromOpenSearch(xml: String): String? = URL_TAG.findAll(xml).map { m ->
        ATTRIBUTE.findAll(m.value).associate { a -> a.groupValues[1].lowercase() to a.groupValues[2].ifEmpty { a.groupValues[3] } }
    }.firstOrNull { it["type"].equals("text/html", ignoreCase = true) && !it["method"].equals("post", ignoreCase = true) }
        ?.get("template")?.replace("&amp;", "&")?.replace(Regex("\\{searchTerms\\??\\}"), "{q}")
        ?.takeIf { "{q}" in it }?.let { t -> tidy(t) }

    /** Bez pozostałych parametrów w klamrach (`{startPage?}`), bo ich wartości nie znamy. */
    private fun tidy(template: String): String {
        val kept = template.replace("{q}", "\u0001")
        val cut = OPTIONAL.replace(kept, "")
        val fixed = if ('?' !in cut && '&' in cut) cut.replaceFirst('&', '?') else cut
        return fixed.replace("\u0001", "{q}")
    }

    fun typical(origin: String, platform: String): List<String> = when (platform) {
        "wp" -> listOf("$origin/?s={q}")
        "kvs" -> listOf("$origin/search/{q:-}/", "$origin/search/?q={q}")
        else -> emptyList()
    }

    fun common(origin: String): List<String> = listOf("$origin/search/{q:-}/", "$origin/search?q={q}", "$origin/?s={q}")

    /** Adres wpisany przez użytkownika („strona.pl”, pełny adres filmu) jako początek strony; null, gdy to nie adres. */
    fun origin(text: String): String? {
        val t = text.trim()
        val full = if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(t)) t else "https://$t"
        val scheme = full.substringBefore("://").lowercase()
        val host = full.substringAfter("://").takeWhile { it != '/' && it != '?' && it != '#' }.lowercase()
        return if (Regex("^[\\p{L}\\p{N}-]+(\\.[\\p{L}\\p{N}-]+)+(:\\d{1,5})?$").matches(host)) "$scheme://$host" else null
    }
}

/** Czego dowiedzieliśmy się z listy linków: wzorzec, nazwy, które go potwierdzają, i czy adresy zawierają numery osób. */
internal class LearnedNames(val template: String, val names: List<String>, val numbered: Boolean)

/**
 * Wzorzec działu z porównania wielu linków: pasuje ten, w którym różni się tylko nazwa. W odróżnieniu od
 * [SectionPatterns.derive] dopuszcza stałe dopiski (`/jan-nowak-videos/`) i nazwę w środku adresu.
 */
internal object SiteNames {
    private val COUNT = Regex("[\\s(\\[]*\\d[\\d\\s.,]*[kKmM]?[)\\]]*\\s*(videos?|films?|filmy|filmów|clips?|scenes?)?\\s*$", RegexOption.IGNORE_CASE)
    private val EXTENSION = Regex("\\.(html?|php)$", RegexOption.IGNORE_CASE)
    private const val MAX_WORDS = 4

    private class Found(val template: String, val name: String, val numbered: Boolean)

    /** [need]: ile różnych nazw musi dać ten sam wzorzec. */
    fun learn(links: List<Pair<String, String>>, kind: SectionKind, need: Int = 3): LearnedNames? {
        val all = links.mapNotNull { (url, text) -> split(url, text)?.let { url to it } }
        // Adresy z nazwą działu są pewne; bez niej ta sama reguła pasowałaby też do filmów (`/video/tytul/`).
        val named = all.filter { SectionPatterns.rank(it.first, kind) == 0 }.map { it.second }
        val pool = named.ifEmpty { all.filter { SectionPatterns.rank(it.first, kind) == 1 && VideoSearchMatcher.tokens(it.second.name).size <= 3 }.map { it.second } }
        val required = if (named.isEmpty()) maxOf(need, 5) else need
        val best = pool.filter { !it.numbered }.groupBy { it.template }.mapValues { (_, l) -> l.map { it.name }.distinctBy { VideoSearchMatcher.normalize(it) } }
            .maxByOrNull { it.value.size }
        if (best != null && best.value.size >= required) return LearnedNames(best.key, best.value, false)
        val numbers = named.filter { it.numbered }
        return if (numbers.size >= need) LearnedNames("", numbers.map { it.name }.distinct(), true) else null
    }

    /** Wzorzec z jednego wskazanego linku; null, gdy nazwy nie widać w adresie. */
    fun single(url: String, text: String): String? = split(url, text)?.takeIf { !it.numbered }?.template

    /** Nazwa do próby: nie pierwsza z listy, najlepiej dwuczłonowa przy osobach. */
    fun sample(names: List<String>, kind: SectionKind): String? {
        val good = if (kind == SectionKind.PERSON) names.filter { VideoSearchMatcher.tokens(it).size >= 2 }.ifEmpty { names } else names
        return good.getOrNull(2) ?: good.lastOrNull()
    }

    private fun split(url: String, text: String): Found? {
        val name = COUNT.replace(text.trim(), "").trim()
        val words = VideoSearchMatcher.tokens(name)
        if (words.isEmpty() || words.size > MAX_WORDS || words.all { w -> w.all { it.isDigit() } }) return null
        val clean = url.substringBefore('#').substringBefore('?')
        val start = clean.indexOf('/', clean.indexOf("://") + 3)
        if (start < 0) return null
        val segments = clean.substring(start).split('/')
        val at = segments.indices.lastOrNull { i -> i > 0 && starts(segments[i], words) } ?: return null
        val raw = segments[at]
        val extension = EXTENSION.find(raw)?.value.orEmpty()
        val stem = raw.removeSuffix(extension)
        val separator = stem.firstOrNull { !it.isLetterOrDigit() && it != '%' } ?: '-'
        val token = when (separator) { '-' -> "{name}"; '_' -> "{name_}"; '+' -> "{name+}"; else -> return null }
        val tail = stem.split(separator).drop(words.size)
        val rest = if (tail.isEmpty()) "" else separator + tail.joinToString(separator.toString())
        val numbered = tail.any { part -> part.any { it.isDigit() } } || segments.withIndex().any { (i, s) -> i != at && s.isNotEmpty() && s.all { it.isDigit() } }
        val path = segments.mapIndexed { i, s -> if (i == at) token + rest + extension else s }.joinToString("/")
        return Found(clean.substring(0, start) + path, name, numbered)
    }

    private fun starts(segment: String, words: List<String>): Boolean {
        val decoded = if ('%' in segment) runCatching { java.net.URLDecoder.decode(segment.replace("+", "%2B"), "UTF-8") }.getOrDefault(segment) else segment
        val parts = VideoSearchMatcher.tokens(decoded.replace(EXTENSION, ""))
        return parts.size >= words.size && parts.subList(0, words.size) == words
    }
}

/** Jak strona wyglądała przy ostatnim udanym sprawdzeniu, w procentach filmów; punkt odniesienia dla [SiteWatch]. */
internal data class SiteBase(val items: Int, val thumbs: Int, val pages: Boolean)

/** Rozpoznaje w zwykłym szukaniu, że strona działa gorzej niż przy sprawdzeniu, więc pewnie zmieniła układ. */
internal object SiteWatch {
    /** Tyle szukań z rzędu musi pójść źle, żeby zaproponować ponowne sprawdzenie. */
    const val STRIKES = 2
    private const val MIN_ITEMS = 5

    /** true: gorzej niż było, false: jak dawniej, null: to szukanie nic nie mówi (np. brak wyników albo blokada). */
    fun worse(base: SiteBase, items: Int, thumbs: Int, reason: StopReason, pages: Int, found: Int): Boolean? = when {
        reason == StopReason.UNKNOWN_LAYOUT || (reason == StopReason.SITE_ERROR && items == 0) -> true
        items < MIN_ITEMS -> null
        base.thumbs >= 70 && thumbs * 100 / items < 30 -> true
        // Pełna pierwsza strona bez żadnej drogi dalej, choć wcześniej kolejne strony działały. Liczą się filmy pasujące
        // ([found]), bo przy kilku wynikach strony chętnie dopełniają listę polecanymi.
        base.pages && pages == 1 && found * 2 >= base.items && items * 10 >= base.items * 9 && (reason == StopReason.NO_PAGINATION || reason == StopReason.NO_NEW) -> true
        else -> false
    }
}
