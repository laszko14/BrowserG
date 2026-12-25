package com.jhaiian.clint.browser.videosearch

import org.json.JSONArray
import org.json.JSONObject

/**
 * Dodatkowa lista filmów jednej strony obok zwykłych wyników: dział osoby lub tagu ([target] to numer szukanej nazwy)
 * albo dodatkowe zapytanie (`target` = [NO_TARGET]). [next] to adres następnej strony tej listy, null na końcu;
 * z listy [once] czytana jest tylko pierwsza strona.
 */
internal class ExtraList(val label: String, val target: Int, val name: String, var next: String?, val template: String = "", val learned: Boolean = false, val once: Boolean = false) {
    var page = 0
    /** Końcowy adres pierwszej strony listy. */
    var base = ""
    /** Dowodem jest dział, który zgadza się z nazwą i ma choć jeden film potwierdzony w inny sposób. */
    var trusted = false
    val isSection: Boolean get() = target >= 0

    companion object {
        const val NO_TARGET = -1
    }
}

/**
 * Adresy działów, których nie da się zbudować z nazwy (mają numer), i nazwy, których strona nie ma. Tylko w pamięci: zapis na
 * dysku zawierałby nazwiska, a ustawienia strony mają ich nie znać ([LearnedSection]).
 */
internal object SectionMemory {
    private const val MAX = 200
    private const val NONE = ""
    private val urls = LinkedHashMap<String, String>()

    private fun key(id: String, kind: SectionKind, name: String) = "$id|${kind.key}|${VideoSearchMatcher.normalize(name)}"

    @Synchronized fun get(id: String, kind: SectionKind, name: String): String? = urls[key(id, kind, name)]?.takeIf { it != NONE }

    @Synchronized fun missing(id: String, kind: SectionKind, name: String): Boolean = urls[key(id, kind, name)] == NONE

    /** [url] null: strona nie ma działu [name]. */
    @Synchronized fun put(id: String, kind: SectionKind, name: String, url: String?) {
        val k = key(id, kind, name)
        urls.remove(k)
        urls[k] = url ?: NONE
        if (urls.size > MAX) urls.remove(urls.keys.first())
    }

    @Synchronized fun forget(id: String, kind: SectionKind, name: String) { urls.remove(key(id, kind, name)) }

    @Synchronized fun clear(id: String? = null) { if (id == null) urls.clear() else urls.keys.removeAll { it.startsWith("$id|") } }
}

/** Czyste funkcje do czytania działów. */
internal object ExtraLists {
    /**
     * Czy pobrana strona to naprawdę dział [name]: nazwa w końcowym adresie (albo adres dokładnie z [template]) oraz w nagłówku
     * lub tytule. Liczba z adresu, która stoi też w nagłówku („Top 10”), należy do nazwy, więc to inny dział.
     */
    fun belongsTo(name: String, url: String, title: String, heading: String, template: String = ""): Boolean =
        (SectionPatterns.names(url, name) || (template.isNotEmpty() && PagePatterns.canonical(url) == PagePatterns.canonical(SectionPatterns.urlFor(template, name)))) &&
            listOf(title, heading).any { mentions(name, it) } && SectionPatterns.number(url, name).let { n -> n == null || listOf(title, heading).none { mentions("$name $n", it) || mentions("$n $name", it) } }

    private fun mentions(name: String, text: String): Boolean {
        val words = VideoSearchMatcher.tokens(text)
        val n = VideoSearchMatcher.tokens(name)
        val joined = n.joinToString("")
        return joined in words || " ${n.joinToString(" ")} " in " ${words.joinToString(" ")} "
    }

    /** Adres następnej strony działu: link „Następna” albo numer z paginacji, tylko w obrębie tego samego działu. */
    fun nextPage(first: String, current: String, data: JSONObject, page: Int): String? {
        val links = data.optJSONArray("pl")
        val numbered = (0 until (links?.length() ?: 0)).mapNotNull { links?.optJSONObject(it) }.map { it.optString("u") to it.optInt("n") }
        return nextPage(first, current, data.optString("next"), numbered, page)
    }

    fun nextPage(first: String, current: String, next: String, numbered: List<Pair<String, Int>>, page: Int): String? {
        val base = PagePatterns.canonical(first.substringBefore('?')).trimEnd('/')
        return (listOf(next) + numbered.filter { it.second == page + 1 }.map { it.first })
            .firstOrNull { it.startsWith("http") && PagePatterns.canonical(it).startsWith(base) && PagePatterns.canonical(it) !in setOf(PagePatterns.canonical(first), PagePatterns.canonical(current)) }
    }

    /** Adresy działów z odpowiedzi WordPressa (`/wp/v2/search?type=term`), których nazwa to dokładnie [name]. */
    fun wordPressTerms(json: String, name: String): List<String> = runCatching {
        val a = JSONArray(json)
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { NameMatcher.person(name, unescape(it.optString("title"))) == NameFit.YES }
            .map { it.optString("url") }.filter { it.startsWith("http") }
    }.getOrDefault(emptyList())

    private fun unescape(text: String) = text.replace("&amp;", "&").replace("&#8217;", "'").replace("&#039;", "'")
}
