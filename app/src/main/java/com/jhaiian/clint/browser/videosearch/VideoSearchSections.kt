package com.jhaiian.clint.browser.videosearch

import org.json.JSONArray
import org.json.JSONObject

/** Rodzaj działu strony: filmy jednej osoby, jednego tagu albo jednej kategorii. Klucze są zapisane na dysku; „s” to dawne wytwórnie, a „c” kanały. */
internal enum class SectionKind(val key: String) {
    PERSON("p"), TAG("t"), CATEGORY("g");

    val mode: SearchMode get() = when (this) {
        PERSON -> SearchMode.PERSON
        TAG -> SearchMode.TAG
        CATEGORY -> SearchMode.CATEGORY
    }

    /** Dane filmu, w których strona podaje nazwy tego rodzaju. */
    val field: FilmField get() = when (this) {
        PERSON -> FilmField.PEOPLE
        TAG -> FilmField.TAGS
        CATEGORY -> FilmField.CATEGORIES
    }

    /** Rodzaj, który na części stron pełni tę samą rolę: tagi bywają kategoriami i odwrotnie. */
    val twin: SectionKind? get() = when (this) {
        TAG -> CATEGORY
        CATEGORY -> TAG
        PERSON -> null
    }

    companion object {
        fun of(mode: SearchMode): SectionKind = when (mode) {
            SearchMode.TAG, SearchMode.TITLE -> TAG
            SearchMode.CATEGORY -> CATEGORY
            SearchMode.PERSON, SearchMode.ALL -> PERSON
        }
    }
}

/**
 * Adresy działów, np. `https://strona/models/{name}/`. Wzorzec powstaje z prawdziwego linku znalezionego na stronie, nigdy
 * ze zgadywania. `{name}` to nazwa z myślnikami, `{name_}` z podkreśleniami, `{name+}` z plusami. Czyste funkcje.
 */
internal object SectionPatterns {
    private val TOKENS = mapOf('-' to "{name}", '_' to "{name_}", '+' to "{name+}")
    // Muszą odpowiadać listom w video_search_extract.js, video_search_site.js i video_search_probe.js; pilnuje tego test.
    fun kindOf(word: String): SectionKind? = SectionKind.entries.firstOrNull { regex(it).matches(word) }

    private fun regex(kind: SectionKind) = when (kind) {
        SectionKind.PERSON -> PERSON
        SectionKind.TAG -> TAG
        SectionKind.CATEGORY -> CATEGORY
    }

    val PERSON = Regex("^(actors?|actress(es)?|pornstars?|models?|performers?|casts?|stars?|modelki|modelka|aktorki|aktorka|aktorzy|gwiazdy)$", RegexOption.IGNORE_CASE)
    val TAG = Regex("^(tags?|tagi)$", RegexOption.IGNORE_CASE)
    val CATEGORY = Regex("^(categor(y|ies)|genres?|kategori[ae]|gatunki)$", RegexOption.IGNORE_CASE)
    /** Działy wytwórni. Wyszukiwarka ich nie używa, ale musi je poznać, żeby nie wziąć wytwórni za tag, osobę albo film. */
    val STUDIO = Regex("^(studios?|studia|wytw[oó]rni[ae]|productions?|producers?|labels?|networks?|paysites?|brands?)$", RegexOption.IGNORE_CASE)
    /** Kanały: bywają wytwórniami, profilami albo kategoriami. */
    val CHANNEL = Regex("^(channels?|kana[lł]y|sites?)$", RegexOption.IGNORE_CASE)
    private val SEARCH = Regex("^(search|szukaj|find|query|results?|wyniki)$", RegexOption.IGNORE_CASE)
    private val EXTENSION = Regex("\\.(html?|php)$", RegexOption.IGNORE_CASE)

    fun isValid(template: String): Boolean =
        (template.startsWith("https://") || template.startsWith("http://")) && TOKENS.values.count { it in template } == 1

    fun urlFor(template: String, name: String): String {
        val words = VideoSearchMatcher.tokens(name)
        return TOKENS.entries.fold(template) { t, (separator, token) -> t.replace(token, words.joinToString(separator.toString())) }
    }

    /** Czy ostatnia część adresu [url] to [name], sama albo z numerem działu (`/models/nazwa-123`). */
    fun names(url: String, name: String): Boolean = exact(url, name) || number(url, name) != null

    /** Czy ostatnia część adresu [url] to dokładnie [name]. */
    fun exact(url: String, name: String): Boolean = last(url) == VideoSearchMatcher.tokens(name)

    /**
     * Numer dopisany do nazwy w adresie działu (`/models/nazwa-123`, `/tags/123-nazwa`); null, gdy go nie ma. Tylko przy adresach
     * z nazwą działu, bo gdzie indziej to zwykle film. Tak samo liczy `wantedLinks` w video_search_extract.js.
     */
    fun number(url: String, name: String): String? {
        val words = VideoSearchMatcher.tokens(name)
        val parts = last(url)
        if (words.isEmpty() || parts.size != words.size + 1 || segments(url).dropLast(1).map { decode(it) }.none { kindOf(it) != null || foreign(it) }) return null
        fun id(text: String) = text.takeIf { t -> t.all { it.isDigit() } }
        return if (parts.dropLast(1) == words) id(parts.last()) else if (parts.drop(1) == words) id(parts.first()) else null
    }

    private fun last(url: String): List<String> = VideoSearchMatcher.tokens(lastPart(url).replace(EXTENSION, ""))

    /** Wzorzec z linku [url] do działu [name]; null, gdy adres nie jest ogólny (numer osoby, wyszukiwarka) albo to nie ta nazwa. */
    fun derive(url: String, name: String): String? {
        if (!exact(url, name) || !usable(url)) return null
        val parts = segments(url)
        if (parts.dropLast(1).any { p -> p.all { it.isDigit() } }) return null
        val last = lastPart(url)
        if (parts.last() != last) return null
        val stem = last.replace(EXTENSION, "")
        val separator = stem.firstOrNull { !it.isLetterOrDigit() && it != '%' } ?: '-'
        val token = TOKENS[separator] ?: return null
        val template = url.substringBefore('#').substringBefore('?').let { it.substring(0, it.lastIndexOf(last)) + token + last.removePrefix(stem) + it.substring(it.lastIndexOf(last) + last.length) }
        return template.takeIf { isValid(it) && VideoSearchMatcher.tokens(urlFor(it, name)) == VideoSearchMatcher.tokens(url.substringBefore('#').substringBefore('?')) }
    }

    /** Nazwa działu zapisana w adresie [url], bez numeru na końcu lub początku. */
    fun label(url: String): String = last(url).let { p -> if (p.size > 1 && p.last().all { it.isDigit() }) p.dropLast(1) else if (p.size > 1 && p.first().all { it.isDigit() }) p.drop(1) else p }.joinToString(" ")

    /** Czy link może być działem, a nie wyszukiwarką strony. */
    fun usable(url: String): Boolean = segments(url).let { p -> p.size >= 2 && p.none { SEARCH.matches(it) } }

    /** Kolejność prób: 0 dział właściwego rodzaju, 1 nieznany, 2 innego rodzaju. */
    fun rank(url: String, kind: SectionKind): Int {
        val before = segments(url).dropLast(1).map { decode(it) }
        return when {
            before.any { regex(kind).matches(it) } -> 0
            before.any { kindOf(it) != null || STUDIO.matches(it) } -> 2
            else -> 1
        }
    }

    /**
     * Dział, który na pewno jest czymś innym niż [kind] (np. wytwórni przy szukaniu aktorki). Osoby bywają natomiast
     * w tagach i kategoriach, a tagi w kategoriach.
     */
    fun otherKind(url: String, kind: SectionKind): Boolean {
        val before = segments(url).dropLast(1).map { decode(it) }
        val kinds = before.mapNotNull { kindOf(it) }
        if (kinds.isEmpty()) return before.any { STUDIO.matches(it) }
        return kind !in kinds && if (kind.twin != null) kind.twin !in kinds else SectionKind.TAG !in kinds && SectionKind.CATEGORY !in kinds
    }

    /** Dział zapasowego rodzaju, np. `/category/` przy szukaniu tagu: dobry tylko dla nazwy, dla której zadziałał. */
    fun borrowed(url: String, kind: SectionKind): Boolean = kind.twin?.let { rank(url, it) == 0 && rank(url, kind) != 0 } == true

    /** Link do jednej wytwórni, np. `/studios/nazwa/`. */
    fun isForeign(url: String): Boolean = segments(url).dropLast(1).any { STUDIO.matches(decode(it)) }

    /** Dział, którego wyszukiwarka nie używa: wytwórnie i kanały. */
    private fun foreign(word: String): Boolean = STUDIO.matches(word) || CHANNEL.matches(word)

    private fun decode(segment: String): String =
        if ('%' in segment) runCatching { java.net.URLDecoder.decode(segment.replace("+", "%2B"), "UTF-8") }.getOrDefault(segment) else segment

    private fun segments(url: String): List<String> = url.substringAfter("://").substringBefore('#').substringBefore('?').split('/').drop(1).filter { it.isNotEmpty() }

    private fun lastPart(url: String): String = segments(url).lastOrNull()?.let { decode(it) }.orEmpty()
}

/** Dział [name] rodzaju [kind] pod adresem [url], z linku na stronie. */
internal data class SectionAddress(val kind: SectionKind, val name: String, val url: String)

/** Czego aplikacja nauczyła się o działach jednej strony. Bez nazwisk: nieudane próby są liczone po skrótach. */
internal data class LearnedSection(
    val template: String = "", val failed: Set<Int> = emptySet(), val retryAt: Long = 0L,
    /** Wzorzec, który ostatnio zadziałał zamiast [template] (np. tagi są kategoriami); od niego zaczyna się następne szukanie. */
    val last: String = ""
) {
    /** Dział nie istnieje dla tej nazwy. Wzorzec odpada dopiero, gdy zawiódł dla [MAX_FAILED] różnych nazw z rzędu. */
    fun failedFor(name: String): LearnedSection {
        val next = failed + VideoSearchMatcher.normalize(name).hashCode()
        return if (next.size >= MAX_FAILED) LearnedSection(last) else copy(failed = next)
    }

    companion object {
        const val MAX_FAILED = 3
        /** Po nieudanym szukaniu działów na stronie następna próba dopiero po dobie. */
        const val RETRY_MS = 24 * 3_600_000L
    }
}

/** Zapis [LearnedSection] w ustawieniach: strona → rodzaj działu → dane. */
internal object SectionStore {
    fun get(raw: String?, id: String, kind: SectionKind): LearnedSection = runCatching {
        val o = JSONObject(raw ?: return LearnedSection()).optJSONObject(id)?.optJSONObject(kind.key) ?: return LearnedSection()
        val failed = o.optJSONArray("f")
        LearnedSection(o.optString("t"), (0 until (failed?.length() ?: 0)).map { failed!!.getInt(it) }.toSet(), o.optLong("r"), o.optString("l"))
    }.getOrDefault(LearnedSection())

    fun put(raw: String?, id: String, kind: SectionKind, value: LearnedSection?): String {
        val root = runCatching { JSONObject(raw ?: "{}") }.getOrDefault(JSONObject())
        val site = root.optJSONObject(id) ?: JSONObject()
        if (value == null || value == LearnedSection()) site.remove(kind.key)
        else site.put(kind.key, JSONObject().put("t", value.template).put("f", JSONArray(value.failed.toList())).put("r", value.retryAt).put("l", value.last))
        if (site.length() == 0) root.remove(id) else root.put(id, site)
        return root.toString()
    }
}
