package com.jhaiian.clint.browser.videosearch

import java.text.Normalizer
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Dopasowanie tytułu do wpisanego tekstu: nie zależy od wielkości liter, polskich znaków, kolejności słów
 * ani drobnych literówek (odległość Levenshteina na słowach + trigramy na całości). Wynik 0..1.
 */
internal object VideoSearchMatcher {
    private val combining = Regex("\\p{Mn}+")
    private val nonWord = Regex("[^\\p{L}\\p{N}]+")

    fun normalize(text: String): String {
        if (text.all { it.code < 128 }) return plain(text)
        val lowered = text.lowercase(Locale.ROOT)
            .replace('ł', 'l').replace('ø', 'o').replace('đ', 'd').replace('ß', 's')
        val folded = Normalizer.normalize(lowered, Normalizer.Form.NFD).replace(combining, "")
        return folded.replace(nonWord, " ").trim()
    }

    /** To samo dla tekstu bez znaków spoza ASCII, czyli większości tytułów, w jednym przejściu. */
    private fun plain(text: String): String {
        val out = StringBuilder(text.length)
        for (ch in text) {
            if (ch in 'a'..'z' || ch in '0'..'9') out.append(ch)
            else if (ch in 'A'..'Z') out.append(ch + 32)
            else if (out.isNotEmpty() && out[out.length - 1] != ' ') out.append(' ')
        }
        return if (out.isNotEmpty() && out[out.length - 1] == ' ') out.substring(0, out.length - 1) else out.toString()
    }

    fun tokens(text: String): List<String> = normalize(text).split(' ').filter { it.isNotEmpty() }

    /** Minimalny wynik, od którego wynik zostaje na liście, zależnie od czułości (0 ścisła … 2 bardzo tolerancyjna). */
    fun threshold(sensitivity: Int): Float = when (sensitivity) {
        0 -> 0.8f
        2 -> 0.45f
        else -> 0.62f
    }

    fun score(query: String, title: String): Float {
        val q = tokens(query)
        val t = tokens(title)
        if (q.isEmpty() || t.isEmpty()) return 0f
        // Krótkie spójniki ("w", "i") nie powinny rozstrzygać o trafności, chyba że to jedyne słowa.
        val significant = q.filter { it.length > 2 }.ifEmpty { q }
        var sum = 0f
        for (word in significant) sum += bestWord(word, t)
        val words = sum / significant.size
        val phrase = normalize(query)
        val whole = normalize(title)
        val containsPhrase = whole.contains(phrase)
        val trigram = trigramDice(phrase, whole)
        val base = if (containsPhrase) max(words, 0.95f) else words * 0.8f + trigram * 0.2f
        return base.coerceIn(0f, 1f)
    }

    /** Czy [text] zawiera wszystkie słowa z [query]; słowo może być początkiem dłuższego albo mieć drobną literówkę. */
    fun hasAll(query: String, text: String): Boolean {
        val q = tokens(query)
        val t = tokens(text)
        return q.filter { it.length > 2 }.ifEmpty { q }.all { bestWord(it, t) >= 0.8f }
    }

    fun hasAny(query: String, text: String): Boolean {
        val q = tokens(query)
        val t = tokens(text)
        return q.filter { it.length > 2 }.ifEmpty { q }.any { bestWord(it, t) >= 0.8f }
    }

    /** Czy słowo z zapytania pasuje do słowa z tytułu, według tych samych zasad co [hasAll]. */
    fun matches(word: String, titleWord: String): Boolean = bestWord(word, listOf(titleWord)) >= 0.8f

    private fun bestWord(word: String, titleWords: List<String>): Float {
        var best = 0f
        for (candidate in titleWords) {
            val s = when {
                candidate == word -> 1f
                // Początek słowa ("kot" ~ "kotek") liczy się prawie jak trafienie, o ile wpisano min. 3 litery.
                word.length >= 3 && candidate.startsWith(word) -> 0.92f
                word.length >= 4 && candidate.contains(word) -> 0.8f
                else -> editSimilarity(word, candidate)
            }
            if (s > best) best = s
            if (best == 1f) break
        }
        return best
    }

    /** 1 - odległość Levenshteina / długość dłuższego słowa; dla słów 1-2 literowych bez tolerancji. */
    private fun editSimilarity(a: String, b: String): Float {
        val longest = max(a.length, b.length)
        if (longest <= 2) return 0f
        if (kotlin.math.abs(a.length - b.length) > 3) return 0f
        val d = levenshtein(a, b)
        val allowed = if (longest <= 4) 1 else if (longest <= 8) 2 else 3
        if (d > allowed) return 0f
        return 1f - d.toFloat() / longest
    }

    /** Odległość edycyjna (wstawienie, usunięcie, zamiana, transpozycja sąsiednich liter = 1). */
    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var older = IntArray(b.length + 1)
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = min(min(prev[j] + 1, cur[j - 1] + 1), prev[j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = min(v, older[j - 2] + 1)
                cur[j] = v
            }
            val recycled = older
            older = prev
            prev = cur
            cur = recycled
        }
        return prev[b.length]
    }

    private fun trigramDice(a: String, b: String): Float {
        if (a.isEmpty() || b.isEmpty()) return 0f
        fun grams(s: String): Map<String, Int> {
            val padded = "  $s "
            val out = HashMap<String, Int>()
            for (i in 0..padded.length - 3) out.merge(padded.substring(i, i + 3), 1, Int::plus)
            return out
        }
        val ga = grams(a)
        val gb = grams(b)
        var common = 0
        for ((k, v) in ga) common += min(v, gb[k] ?: 0)
        return 2f * common / (ga.values.sum() + gb.values.sum())
    }
}
