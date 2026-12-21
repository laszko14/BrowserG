package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResultMergerTest {
    private var n = 0

    private fun r(title: String, dur: Int, source: String, score: Float = 0.9f) =
        SearchResult("https://$source.example/v/${n++}", title, "", dur, source, source, score)

    private val both = MergeConfig(enabled = true, criterion = MergeCriterion.BOTH)
    private val name = MergeConfig(enabled = true, criterion = MergeCriterion.NAME)
    private val length = MergeConfig(enabled = true, criterion = MergeCriterion.DURATION)

    private fun sizes(rows: List<ResultRow>) = rows.map { it.sources }.sortedDescending()

    @Test fun disabledKeepsEveryResultSeparate() {
        val rows = ResultMerger.group(listOf(r("Kot Filemon", 600, "a"), r("Kot Filemon", 600, "b")), MergeConfig(enabled = false))
        assertEquals(listOf(1, 1), sizes(rows))
    }

    @Test fun sameTitleWithDifferentCharactersMerges() {
        val rows = ResultMerger.group(listOf(r("Zażółć gęślą jaźń!", 300, "a"), r("zazolc, gesla jazn", 301, "b")), both)
        assertEquals(listOf(2), sizes(rows))
    }

    @Test fun typoMerges() {
        val rows = ResultMerger.group(listOf(r("Wielka przygoda Kowalskiego", 900, "a"), r("Wielka przygoda Kowlaskiego", 900, "b")), both)
        assertEquals(listOf(2), sizes(rows))
    }

    @Test fun wordOrderDoesNotMatter() {
        val rows = ResultMerger.group(listOf(r("Anna i Jan na wakacjach", 1200, "a"), r("Jan Anna wakacjach na", 1200, "b")), both)
        assertEquals(listOf(2), sizes(rows))
    }

    @Test fun noiseWordsAndSiteNameAreIgnored() {
        val a = r("Podróż w góry HD 1080p", 500, "a").copy(sourceName = "Alfa")
        val b = r("Podróż w góry - Beta FULL", 500, "b").copy(sourceName = "Beta")
        assertEquals(listOf(2), sizes(ResultMerger.group(listOf(a, b), both)))
    }

    @Test fun differentLengthsBlockMergeInBothMode() {
        val rows = ResultMerger.group(listOf(r("Ten sam tytuł", 600, "a"), r("Ten sam tytuł", 1200, "b")), both)
        assertEquals(listOf(1, 1), sizes(rows))
    }

    @Test fun nameOnlyIgnoresLength() {
        val rows = ResultMerger.group(listOf(r("Ten sam tytuł", 600, "a"), r("Ten sam tytuł", 1200, "b")), name)
        assertEquals(listOf(2), sizes(rows))
    }

    @Test fun lengthOnlyMergesDifferentTitles() {
        val rows = ResultMerger.group(listOf(r("Zupełnie inny tytuł", 600, "a"), r("Nic wspólnego", 603, "b")), length)
        assertEquals(listOf(2), sizes(rows))
    }

    @Test fun lengthToleranceHasLimit() {
        val rows = ResultMerger.group(listOf(r("Aaa", 600, "a"), r("Bbb", 640, "b")), length)
        assertEquals(listOf(1, 1), sizes(rows))
    }

    @Test fun missingLengthFallsBackToNameInEveryMode() {
        listOf(both, length, name).forEach { cfg ->
            val rows = ResultMerger.group(listOf(r("Ten sam tytuł filmu", 0, "a"), r("Ten sam tytuł filmu", 777, "b")), cfg)
            assertEquals(listOf(2), sizes(rows))
        }
        val different = ResultMerger.group(listOf(r("Pierwszy film", 0, "a"), r("Drugi obraz", 777, "b")), both)
        assertEquals(listOf(1, 1), sizes(different))
    }

    @Test fun episodeNumbersNeverMerge() {
        val rows = ResultMerger.group(listOf(r("Serial Odcinek 1", 1300, "a"), r("Serial Odcinek 2", 1300, "b")), both)
        assertEquals(listOf(1, 1), sizes(rows))
        val parts = ResultMerger.group(listOf(r("Film część 1/2", 0, "a"), r("Film część 2/2", 0, "b")), name)
        assertEquals(listOf(1, 1), sizes(parts))
    }

    @Test fun sameSourceIsNotMergedIntoOneGroup() {
        val rows = ResultMerger.group(listOf(r("Ten sam tytuł", 600, "a"), r("Ten sam tytuł", 600, "a")), both)
        assertEquals(listOf(1, 1), sizes(rows))
    }

    @Test fun noChainEffect() {
        // A~B i B~C, ale A!~C: C nie może dołączyć przez B, bo porównuje się z kotwicą grupy (A).
        val cfg = both.copy(titleLevel = 1)
        val a = r("alfa beta gamma delta epsilon", 100, "a")
        val b = r("alfa beta gamma delta zeta", 100, "b")
        val c = r("alfa beta gamma eta zeta", 100, "c")
        val rows = ResultMerger.group(listOf(a, b, c), cfg)
        assertEquals(listOf(2, 1), sizes(rows))
    }

    @Test fun representativeIsBestScoreOrPreferredSource() {
        val a = r("Film o psach", 600, "a", 0.7f)
        val b = r("Film o psach", 600, "b", 0.95f)
        assertEquals("b", ResultMerger.group(listOf(a, b), both).single().primary.sourceId)
        val preferred = ResultMerger.group(listOf(a, b), both.copy(preferredSourceId = "a")).single()
        assertEquals("a", preferred.primary.sourceId)
        assertEquals(listOf("b"), preferred.alternates.map { it.sourceId })
    }

    @Test fun detachedResultsStaySeparate() {
        val a = r("Film o psach", 600, "a")
        val b = r("Film o psach", 600, "b")
        val rows = ResultMerger.group(listOf(a, b), both, detached = setOf(a.url, b.url))
        assertEquals(listOf(1, 1), sizes(rows))
    }

    @Test fun incrementalOrderGivesSameGroupsAndStableKeys() {
        val list = listOf(r("Film o psach", 600, "a"), r("Inny film", 100, "a"), r("Film o psach", 601, "b"), r("Inny film", 100, "c"))
        val half = ResultMerger.group(list.take(3), both)
        val full = ResultMerger.group(list, both)
        assertEquals(listOf(2, 2), sizes(full))
        assertTrue(half.map { it.key }.all { it in full.map { row -> row.key } })
    }

    @Test fun handlesHundredsOfResultsQuickly() {
        val list = (0 until 600).map { r("Film numer ${it % 200} o przygodach", 600 + it % 7, "s${it % 6}") }
        val start = System.nanoTime()
        val rows = ResultMerger.group(list, both)
        assertTrue(rows.isNotEmpty())
        assertTrue((System.nanoTime() - start) / 1_000_000 < 3000)
    }

    @Test fun sortBySourcesAndLength() {
        val rows = ResultMerger.group(listOf(r("Aaa film", 100, "a"), r("Zzz obraz", 900, "a"), r("Zzz obraz", 900, "b")), both)
        assertEquals(2, ResultAggregator.sort(rows, ResultSort.SOURCES_DESC).first().sources)
        assertEquals(900, ResultAggregator.sort(rows, ResultSort.DURATION_DESC).first().primary.durationSec)
        assertEquals(100, ResultAggregator.sort(rows, ResultSort.DURATION_ASC).first().primary.durationSec)
    }
}
