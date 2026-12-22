package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Test

class RelevanceSortTest {
    private fun r(name: String, score: Float, position: Int, site: String = "a") = SearchResult("https://$site.com/$name", name, "", 60, site, site, score, position)
    private fun order(vararg rows: ResultRow) = ResultAggregator.sort(rows.toList(), ResultSort.RELEVANCE).map { it.primary.title }

    @Test fun equalTitlesFollowSitePosition() {
        assertEquals(listOf("first", "second", "far", "side"),
            order(ResultRow(r("side", 1f, 0)), ResultRow(r("far", 1f, 40)), ResultRow(r("second", 1f, 2)), ResultRow(r("first", 1f, 1, "b"))))
    }

    @Test fun titleStillDecidesBiggerDifferences() {
        assertEquals(listOf("exact", "loose"), order(ResultRow(r("loose", 0.7f, 1)), ResultRow(r("exact", 1f, 60))))
    }

    @Test fun severalSitesHelpButCountOnce() {
        val twoSites = ResultRow(r("both", 1f, 5), listOf(r("both", 1f, 5, "b")))
        assertEquals(listOf("both", "single"), order(ResultRow(r("single", 1f, 1)), twoSites))
        // Powtórki z jednej strony nie dodają nic ponad najlepsze miejsce.
        assertEquals(listOf("single", "repeated"), order(ResultRow(r("repeated", 1f, 2), listOf(r("repeated", 1f, 3), r("repeated", 1f, 4))), ResultRow(r("single", 1f, 1))))
    }

    @Test fun untrustedOrderIsNeutral() {
        val u = SearchResult.UNRANKED
        assertEquals(listOf("top", "untrusted1", "untrusted2", "low"),
            order(ResultRow(r("low", 1f, 50)), ResultRow(r("untrusted1", 1f, u, "b")), ResultRow(r("untrusted2", 1f, u, "b")), ResultRow(r("top", 1f, 1))))
    }

    @Test fun oldSavedResultsKeepScoreOrder() {
        assertEquals(listOf("b", "a", "c"), order(ResultRow(r("a", 0.8f, 0)), ResultRow(r("b", 0.9f, 0)), ResultRow(r("c", 0.8f, 0))))
        assertEquals(emptyList<String>(), order())
    }
}
