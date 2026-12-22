package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewFilterTest {
    private fun r(title: String, sec: Int, site: String = "a") = SearchResult("https://$site.com/$title", title, "", sec, site, site, 0.9f)
    private fun row(vararg r: SearchResult) = ResultRow(r[0], r.drop(1))
    private val none = SearchQuery.parse("kot")

    @Test fun queryIsSplitIntoTextPhrasesAndExclusions() {
        val q = SearchQuery.parse("  spacer \"nad jeziorem\" -deszcz -\"stary most\" Łódź ")
        assertEquals("spacer nad jeziorem Łódź", q.text)
        assertEquals(listOf("nad jeziorem"), q.phrases)
        assertEquals(listOf("deszcz", "stary most"), q.excluded)
        assertEquals(listOf("zimowy las"), SearchQuery.parse("„Zimowy las”").phrases)
    }

    @Test fun ordinaryTextIsNotChanged() {
        for (text in listOf("x-ray 24-105 mm", "film - część 2", "c++ & c#", "#tag", "czas 12:30", "-", "–5 stopni")) assertEquals(text, SearchQuery.parse(text).text)
        // Niezamknięty cudzysłów znika, a słowa zostają; samo wykluczenie jest zwykłym zapytaniem.
        assertEquals("nad jeziorem", SearchQuery.parse("\"nad jeziorem").text)
        assertEquals("-kot", SearchQuery.parse("-kot").text)
        assertTrue(SearchQuery.parse("-kot").excluded.isEmpty())
    }

    @Test fun lengthRangeKeepsUnknownUnlessAsked() {
        val rows = listOf(row(r("krótki", 60)), row(r("średni", 900)), row(r("długi", 7200)), row(r("nieznany", 0)), row(r("grupa", 0), r("grupa", 900, "b")))
        fun kept(f: ViewFilter) = f.apply(rows, none, true).map { it.primary.title }
        assertEquals(listOf("średni", "nieznany", "grupa"), kept(ViewFilter(minSec = 600, maxSec = 1800)))
        assertEquals(listOf("średni", "grupa"), kept(ViewFilter(minSec = 600, maxSec = 1800, onlyKnownDuration = true)))
        assertEquals(listOf("średni", "długi", "nieznany", "grupa"), kept(ViewFilter(minSec = 900)))
        assertEquals(5, kept(ViewFilter()).size)
    }

    @Test fun wordsAreMatchedWhole() {
        val rows = listOf(row(r("Kot na dachu", 60)), row(r("Kotlet schabowy", 60)), row(r("Pies", 60), r("Pies i KOT", 60, "b")))
        assertEquals(listOf("Kotlet schabowy"), ViewFilter(excluded = "kot, ").apply(rows, none, true).map { it.primary.title })
        assertEquals(listOf("Kotlet schabowy"), ViewFilter().apply(rows, SearchQuery.parse("film -kot"), true).map { it.primary.title })
        assertEquals(listOf("Kot na dachu"), ViewFilter().apply(rows, SearchQuery.parse("\"na dachu\""), true).map { it.primary.title })
        assertEquals(2, ViewFilter(excluded = "\"na dachu\"").apply(rows, none, true).size)
    }

    @Test fun severalSitesNeedsMerging() {
        val rows = listOf(row(r("a", 60)), row(r("b", 60), r("b2", 60)), row(r("c", 60), r("c", 60, "b")))
        assertEquals(listOf("c"), ViewFilter(severalSites = true).apply(rows, none, true).map { it.primary.title })
        assertEquals(3, ViewFilter(severalSites = true).apply(rows, none, false).size)
    }

    @Test fun minutesFromFields() {
        assertEquals(600 to 1800, ViewFilter.minutes("10", "30"))
        assertEquals(600 to 1800, ViewFilter.minutes("30", "10"))
        assertEquals(600 to 0, ViewFilter.minutes("10", ""))
        assertEquals(0 to 0, ViewFilter.minutes("", "x"))
    }
}
