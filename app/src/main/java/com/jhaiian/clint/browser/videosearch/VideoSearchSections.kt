package com.jhaiian.clint.browser.videosearch

import org.json.JSONArray
import org.json.JSONObject

/** Rodzaj działu strony: filmy jednej osoby albo jednego tagu. */
internal enum class SectionKind(val key: String) {
    PERSON("p"), TAG("t");

    companion object {
        fun of(mode: SearchMode): SectionKind = if (mode == SearchMode.TAG) TAG else PERSON
    }
}

/**
 * Adresy działów, np. `https://strona/models/{name}/`. Wzorzec powstaje z prawdziwego linku znalezionego na stronie, nigdy
 * ze zgadywania. `{name}` to nazwa z myślnikami, `{name_}` z podkreśleniami, `{name+}` z plusami. Czyste funkcje.
 */
internal object SectionPatterns {
    private val TOKENS = mapOf('-' to "{name}", '_' to "{name_}", '+' to "{name+}")
    // Muszą odpowiadać PERSON_SECTION i TAG_SECTION w video_search_extract.js.
    fun kindOf(word: String): SectionKind? = if (PERSON.matches(word)) SectionKind.PERSON else if (TAG.matches(word)) SectionKind.TAG else null

    private val PERSON = Regex("^(actors?|actress(es)?|pornstars?|models?|performers?|casts?|stars?|modelki|modelka|aktorki|aktorka|aktorzy|gwiazdy)$", RegexOption.IGNORE_CASE)
    private val TAG = Regex("^(tags?|tagi|categor(y|ies)|genres?|kategori[ae]|gatunki)$", RegexOption.IGNORE_CASE)
    private val SEARCH = Regex("^(search|szukaj|find|query|results?|wyniki)$", RegexOption.IGNORE_CASE)
    private val EXTENSION = Regex("\\.(html?|php)$", RegexOption.IGNORE_CASE)

    fun isValid(template: String): Boolean =
        (template.startsWith("https://") || template.startsWith("http://")) && TOKENS.values.count { it in template } == 1

    fun urlFor(template: String, name: String): String {
        val words = VideoSearchMatcher.tokens(name)
        return TOKENS.entries.fold(template) { t, (separator, token) -> t.replace(token, words.joinToString(separator.toString())) }
    }

    /** Czy ostatnia część adresu [url] to dokładnie [name]. */
    fun names(url: String, name: String): Boolean = VideoSearchMatcher.tokens(lastPart(url).replace(EXTENSION, "")) == VideoSearchMatcher.tokens(name)

    /** Wzorzec z linku [url] do działu [name]; null, gdy adres nie jest ogólny (numer osoby, wyszukiwarka) albo to nie ta nazwa. */
    fun derive(url: String, name: String): String? {
        if (!names(url, name) || !usable(url)) return null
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

    /** Czy link może być działem, a nie wyszukiwarką strony. */
    fun usable(url: String): Boolean = segments(url).let { p -> p.size >= 2 && p.none { SEARCH.matches(it) } }

    /** Kolejność prób: 0 dział właściwego rodzaju, 1 nieznany, 2 drugi rodzaj. */
    fun rank(url: String, kind: SectionKind): Int {
        val before = segments(url).dropLast(1)
        val person = before.any { PERSON.matches(it) }
        val tag = before.any { TAG.matches(it) }
        return when {
            if (kind == SectionKind.PERSON) person else tag -> 0
            person || tag -> 2
            else -> 1
        }
    }

    private fun segments(url: String): List<String> = url.substringAfter("://").substringBefore('#').substringBefore('?').split('/').drop(1).filter { it.isNotEmpty() }

    private fun lastPart(url: String): String = segments(url).lastOrNull()?.let { s ->
        if ('%' in s) runCatching { java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s) else s
    }.orEmpty()
}

/** Czego aplikacja nauczyła się o działach jednej strony. Bez nazwisk: nieudane próby są liczone po skrótach. */
internal data class LearnedSection(val template: String = "", val failed: Set<Int> = emptySet(), val retryAt: Long = 0L) {
    /** Dział nie istnieje dla tej nazwy. Wzorzec odpada dopiero, gdy zawiódł dla [MAX_FAILED] różnych nazw z rzędu. */
    fun failedFor(name: String): LearnedSection {
        val next = failed + VideoSearchMatcher.normalize(name).hashCode()
        return if (next.size >= MAX_FAILED) LearnedSection() else copy(failed = next)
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
        LearnedSection(o.optString("t"), (0 until (failed?.length() ?: 0)).map { failed!!.getInt(it) }.toSet(), o.optLong("r"))
    }.getOrDefault(LearnedSection())

    fun put(raw: String?, id: String, kind: SectionKind, value: LearnedSection?): String {
        val root = runCatching { JSONObject(raw ?: "{}") }.getOrDefault(JSONObject())
        val site = root.optJSONObject(id) ?: JSONObject()
        if (value == null || value == LearnedSection()) site.remove(kind.key)
        else site.put(kind.key, JSONObject().put("t", value.template).put("f", JSONArray(value.failed.toList())).put("r", value.retryAt))
        if (site.length() == 0) root.remove(id) else root.put(id, site)
        return root.toString()
    }
}
