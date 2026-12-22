package com.jhaiian.clint.browser.videosearch

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pary filmów, które użytkownik uznał za różne („Rozdziel grupę”, „To inny film”): scalanie nie połączy ich także
 * w następnych wyszukiwaniach. Klucz filmu to adres bez parametrów śledzących ([PagePatterns.canonical]).
 * Niezmienna; każda zmiana daje nowy obiekt.
 */
internal class NotSame private constructor(
    /** Pary od najstarszej; w każdej mniejszy klucz jest pierwszy. */
    private val pairs: LinkedHashSet<Pair<String, String>>
) {
    private val partners: Map<String, Set<String>> = HashMap<String, MutableSet<String>>().apply {
        for ((a, b) in pairs) { getOrPut(a) { HashSet() } += b; getOrPut(b) { HashSet() } += a }
    }

    val size: Int get() = pairs.size

    /** Klucze filmów, z którymi film [url] nie może być w jednej grupie; pusty zbiór, gdy nie ma decyzji. */
    fun partnersOf(url: String): Set<String> = if (partners.isEmpty()) emptySet() else partners[key(url)].orEmpty()

    /** Rozdziela wszystkie filmy [urls] między sobą. */
    fun separateAll(urls: List<String>): NotSame = plus(urls.indices.flatMap { i -> (i + 1 until urls.size).map { urls[i] to urls[it] } })

    /** Oddziela film [url] od pozostałych filmów grupy; one dalej mogą być razem. */
    fun separate(url: String, others: List<String>): NotSame = plus(others.map { url to it })

    private fun plus(added: List<Pair<String, String>>): NotSame {
        val all = LinkedHashSet(pairs)
        for ((x, y) in added) {
            val a = key(x)
            val b = key(y)
            if (a == b) continue
            val pair = if (a < b) a to b else b to a
            // Ponowiona decyzja jest znów najnowsza.
            all.remove(pair)
            all.add(pair)
        }
        return NotSame(if (all.size <= MAX_PAIRS) all else all.drop(all.size - MAX_PAIRS).toCollection(LinkedHashSet()))
    }

    fun toJson(): String = JSONArray().apply { pairs.forEach { (a, b) -> put(JSONObject().put("a", a).put("b", b)) } }.toString()

    companion object {
        const val MAX_PAIRS = 2000
        val EMPTY = NotSame(LinkedHashSet())

        fun key(url: String): String = PagePatterns.canonical(url)

        fun of(pairs: List<Pair<String, String>>): NotSame = EMPTY.plus(pairs)

        fun parse(json: String): NotSame = runCatching {
            val array = JSONArray(json)
            of((0 until array.length()).mapNotNull { i -> array.optJSONObject(i)?.let { it.getString("a") to it.getString("b") } })
        }.getOrDefault(EMPTY)
    }
}
