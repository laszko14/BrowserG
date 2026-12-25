package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchPanelsTest {
    private val key = { s: String -> s.lowercase() }

    @Test fun readyRangesAreRecognised() {
        LengthRange.entries.forEach { assertEquals(it, LengthRange.of(ViewFilter(minSec = it.from * 60, maxSec = it.to * 60))) }
        assertNull(LengthRange.of(ViewFilter()))
        assertNull(LengthRange.of(ViewFilter(minSec = 5 * 60, maxSec = 10 * 60)))
        assertNull(LengthRange.of(ViewFilter(minSec = 10 * 60)))
    }

    @Test fun chosenComeFirstOnlyAtStart() {
        val start = PickOrder.merge(emptyList(), listOf("c"), listOf("a", "b", "C", "d"), key)
        assertEquals(listOf("c", "a", "b", "d"), start)
        // Zaznaczenie „d” nie przestawia listy.
        assertEquals(start, PickOrder.merge(start, listOf("c", "d"), listOf("a", "b", "c", "d"), key))
    }

    @Test fun newItemsGoLastAndMissingDisappear() {
        assertEquals(listOf("b", "a", "x"), PickOrder.merge(listOf("b", "gone", "a"), emptyList(), listOf("x", "a", "b"), key))
        // Zaznaczona pozycja zostaje, nawet gdy nie ma jej już żaden film.
        assertEquals(listOf("b", "gone"), PickOrder.merge(listOf("b", "gone"), listOf("gone"), listOf("b"), key))
    }

    @Test fun historyMatchesTypedWords() {
        val history = listOf("Zachód słońca", SearchForm(SearchMode.PERSON, "Anna Kowalska", "wieczór").toText()).map { SearchHistoryEntry(it, 0L) }
        assertEquals(history, HistoryPick.matching(history, " "))
        assertEquals(history.take(1), HistoryPick.matching(history, "slon zach"))
        assertEquals(history.drop(1), HistoryPick.matching(history, "kowal wiecz"))
        assertEquals(emptyList<SearchHistoryEntry>(), HistoryPick.matching(history, "aktorka"))
        assertEquals(emptyList<SearchHistoryEntry>(), HistoryPick.matching(history, "#"))
    }

    @Test fun widerSearchDropsOneLabel() {
        val anna = SearchChip(PartKind.PERSON, "Anna"); val word = SearchChip(PartKind.TITLE, "wieczór"); val tag = SearchChip(PartKind.TAG, "zima"); val not = SearchChip(PartKind.EXCLUDED, "trailer")
        assertEquals(listOf(listOf(anna, word, not), listOf(anna, tag, not), listOf(word, tag, not)), WiderSearch.options(listOf(anna, word, tag, not)))
        assertEquals(emptyList<List<SearchChip>>(), WiderSearch.options(listOf(anna, not)))
    }

    @Test fun allSitesCheckedMeansEverySite() {
        val all = setOf("a", "b")
        assertNull(SourceSelection.of(setOf("a", "b"), all))
        assertNull(SourceSelection.of(emptySet(), all))
        assertEquals(setOf("a"), SourceSelection.of(setOf("a", "usunięta"), all))
    }
}
