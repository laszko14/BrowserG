package com.jhaiian.clint.browser.videosearch

/**
 * Skraca log „Dokładnego testu strony” do rozmiaru, który mieści się przy wklejaniu: wnioski na początku, bez wierszy, które
 * opisują tę samą budowę strony drugi raz, a gdy to za mało, bez najmniej ważnych. Bez zależności od Androida.
 */
internal object SiteTestLog {
    const val MAX_CHARS = 17_000
    private val PLACE = Regex("^test (?:home|\\w+ (?:index|list|film)) (?=(?:links|ld|meta|itemprop|where|dates|sort) )")
    private val COUNT = Regex("(?<=^(?:links|dates) )\\d+x")
    private val NUMBER = Regex("(?<=[-(])\\d+")
    /** Od najmniej ważnych: linki spoza działów, dane opisowe strony, opis kart i czasów. */
    private val DROPS = listOf(Regex("^test .* links .* kind=- "), Regex("^test .* (?:ld|meta|itemprop) "), Regex("^test .* (?:dom|links|where) |^p\\d+ (?:doc|page|paging|items:)"))

    fun compact(lines: List<String>, max: Int = MAX_CHARS): List<String> {
        val findings = lines.filter { it.startsWith("=>") }
        val seen = HashSet<String>()
        var rest = lines.filterNot { it.startsWith("=>") }.filter { line ->
            val place = PLACE.find(line) ?: return@filter true
            // Kolejne karty i filmy różnią się tylko numerem w klasie i długością adresu.
            seen.add(line.substring(place.range.last + 1).replace(COUNT, "").replace(NUMBER, "N"))
        }
        val room = max - size(findings)
        for (drop in DROPS) if (size(rest) > room) rest = rest.filterNot { drop.containsMatchIn(it) }
        if (size(rest) > room) {
            // Koniec logu to wynik całego testu, więc ubywa środek.
            val head = ArrayList<String>()
            val tail = ArrayDeque<String>()
            var left = room - 40
            for (l in rest) { if (left - l.length - 3 < room / 2) break; left -= l.length + 3; head += l }
            for (l in rest.drop(head.size).asReversed()) { if (left - l.length - 3 < 0) break; left -= l.length + 3; tail.addFirst(l) }
            rest = head + "… ${rest.size - head.size - tail.size} lines left out" + tail
        }
        return findings + rest
    }

    private fun size(lines: List<String>) = lines.sumOf { it.length + 3 }
}
