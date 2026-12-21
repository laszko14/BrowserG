package com.jhaiian.clint.browser.videosearch

import kotlin.math.abs
import kotlin.math.max

/** Co decyduje o scaleniu dwóch wyników w jedną grupę. */
internal enum class MergeCriterion {
    /** Podobny tytuł. */
    NAME,

    /** Podobna długość filmu. */
    DURATION,

    /** Podobny tytuł i podobna długość. */
    BOTH;

    companion object {
        fun fromIndex(i: Int): MergeCriterion = entries.getOrElse(i) { BOTH }
    }
}

/**
 * Ustawienia scalania. [titleLevel] i [durationLevel] to poziomy 0 (ścisły) .. 2 (tolerancyjny); progi są w [titleThreshold]
 * i [durationTolerance], żeby dało się je później dopracować pod dane konkretnych stron.
 */
internal data class MergeConfig(
    val enabled: Boolean = false,
    val criterion: MergeCriterion = MergeCriterion.BOTH,
    val titleLevel: Int = 1,
    val durationLevel: Int = 1,
    val preferredSourceId: String = ""
) {
    val titleThreshold: Float get() = when (titleLevel) { 0 -> 0.9f; 2 -> 0.65f; else -> 0.8f }

    /** Dopuszczalna różnica długości: większa z wartości w sekundach i procentu dłuższego filmu. */
    fun durationTolerance(a: Int, b: Int): Int {
        val absolute = when (durationLevel) { 0 -> 3; 2 -> 15; else -> 5 }
        val percent = when (durationLevel) { 0 -> 0.0; 2 -> 0.05; else -> 0.02 }
        return max(absolute, (max(a, b) * percent).toInt())
    }
}

/**
 * Scalanie wyników z różnych stron. Każdy wynik porównuje się z pierwszym wynikiem grupy (kotwicą), nie z ostatnim
 * dodanym, więc grupy nie „rozciągają się” łańcuchem. Wyniki wchodzą w kolejności z listy, dzięki czemu dokładanie
 * wyników na bieżąco daje ten sam podział co przeliczenie całości. Funkcje są czyste i można je wołać poza głównym wątkiem.
 */
internal object ResultMerger {
    private val noise = setOf(
        "hd", "fhd", "uhd", "hq", "4k", "8k", "full", "video", "wideo", "film", "movie", "online", "official",
        "free", "watch", "new", "nowy", "caly", "cala", "calosc", "dvd", "dvdrip", "hdrip", "webrip", "mp4"
    )
    private val resolution = Regex("^\\d{3,4}p$")

    /** Tytuł rozbity na słowa (bez szumu) i tokeny z cyframi (numer odcinka, części, rok), które muszą się zgadzać co do znaku. */
    internal class Prepared(val result: SearchResult, val words: List<String>, val numbers: Set<String>)

    internal fun prepare(result: SearchResult, siteNoise: Set<String> = siteNoise(result.sourceName)): Prepared {
        val all = VideoSearchMatcher.tokens(result.title)
        fun keep(t: String) = (t.length > 1 || t[0].isDigit()) && t !in noise && t !in siteNoise && !resolution.matches(t)
        val kept = all.filter(::keep).ifEmpty { all }
        val numbers = LinkedHashSet<String>()
        val words = LinkedHashSet<String>()
        for (t in kept) if (t.any { it.isDigit() }) numbers.add(t) else words.add(t)
        return Prepared(result, words.toList(), numbers)
    }

    /** Tokeny nazwy strony (np. „xvideos”, „com”), które nie niosą treści tytułu. */
    fun siteNoise(sourceName: String): Set<String> = VideoSearchMatcher.tokens(sourceName).toSet()

    /** Podobieństwo tytułów 0..1 (Dice na słowach z tolerancją literówek); 0, gdy numery/lata się różnią. */
    internal fun titleSimilarity(a: Prepared, b: Prepared): Float {
        if (a.numbers != b.numbers) return 0f
        if (a.words.isEmpty() || b.words.isEmpty()) return if (a.words.isEmpty() && b.words.isEmpty() && a.numbers.isNotEmpty()) 1f else 0f
        val used = BooleanArray(b.words.size)
        var matched = 0
        for (x in a.words) {
            var pick = -1
            for (j in b.words.indices) {
                if (used[j]) continue
                if (b.words[j] == x) { pick = j; break }
                if (pick < 0 && closeWords(x, b.words[j])) pick = j
            }
            if (pick >= 0) { used[pick] = true; matched++ }
        }
        return 2f * matched / (a.words.size + b.words.size)
    }

    /** Literówka: słowa min. 4-literowe, odległość 1 (do 7 liter) lub 2 (dłuższe). */
    private fun closeWords(a: String, b: String): Boolean {
        val longest = max(a.length, b.length)
        if (longest < 4 || abs(a.length - b.length) > 2) return false
        return VideoSearchMatcher.levenshtein(a, b) <= (if (longest <= 7) 1 else 2)
    }

    /** Wynik bez wykrytej długości (0) porównuje się po samej nazwie, w każdym kryterium. */
    internal fun similarity(a: Prepared, b: Prepared, cfg: MergeConfig): Float? {
        val da = a.result.durationSec
        val db = b.result.durationSec
        val known = da > 0 && db > 0
        val durationOk = known && abs(da - db) <= cfg.durationTolerance(da, db)
        return when {
            !known || cfg.criterion == MergeCriterion.NAME -> titleSimilarity(a, b).takeIf { it >= cfg.titleThreshold }
            cfg.criterion == MergeCriterion.DURATION -> if (durationOk) 1f else null
            else -> if (durationOk) titleSimilarity(a, b).takeIf { it >= cfg.titleThreshold } else null
        }
    }

    private class Group(val anchor: Prepared, val closed: Boolean) {
        val members = ArrayList<SearchResult>()
        val sourceIds = HashSet<String>()
        fun add(r: SearchResult) { members.add(r); sourceIds.add(r.sourceId) }
    }

    /**
     * Dzieli [results] na wiersze. [detached] to adresy wyników wyłączonych ze scalania („rozdziel grupę”): zostają osobno
     * i nie przyjmują innych. Wynik z tej samej strony co członek grupy nie wchodzi do niej.
     */
    fun group(results: List<SearchResult>, cfg: MergeConfig, detached: Set<String> = emptySet()): List<ResultRow> {
        val groups = ArrayList<Group>()
        val noiseBySource = HashMap<String, Set<String>>()
        for (r in results) {
            if (!cfg.enabled || r.url in detached) {
                groups.add(Group(Prepared(r, emptyList(), emptySet()), closed = true).also { it.add(r) })
                continue
            }
            val p = prepare(r, noiseBySource.getOrPut(r.sourceId) { siteNoise(r.sourceName) })
            var best: Group? = null
            var bestScore = -1f
            for (g in groups) {
                if (g.closed || r.sourceId in g.sourceIds) continue
                val s = similarity(g.anchor, p, cfg) ?: continue
                if (s > bestScore) { best = g; bestScore = s }
            }
            if (best != null) best.add(r) else groups.add(Group(p, closed = false).also { it.add(r) })
        }
        return groups.map { g ->
            val rep = representative(g.members, cfg.preferredSourceId)
            ResultRow(rep, g.members.filter { it !== rep }.sortedByDescending { it.score }, key = g.members.first().url)
        }
    }

    /** Reprezentant grupy: wynik z preferowanej strony, a w razie braku wynik o najlepszej trafności. */
    fun representative(members: List<SearchResult>, preferredSourceId: String): SearchResult =
        members.firstOrNull { preferredSourceId.isNotEmpty() && it.sourceId == preferredSourceId }
            ?: members.maxByOrNull { it.score } ?: members.first()
}
