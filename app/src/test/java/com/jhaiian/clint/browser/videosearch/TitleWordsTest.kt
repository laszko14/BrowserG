package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TitleWordsTest {
    private fun film(i: Int, tags: List<String> = emptyList()) = SearchResult("https://a.pl/film-$i/", "Spacer numer $i", "", 0, "a", "a.pl", 0.5f, tags = tags, proof = Proof.TITLE)
    private val texts = listOf("Stary Hamulec i rower.", "Hamulcowy sprawdza hamulec, a hamulec działa.", "Hamulec ręczny w aucie", "Miasto Birmingham nocą").map { TitleText(it) }

    @Test fun findsWordsByTheirPart() {
        val found = WordIndex.find(texts.map { listOf(it) }, WordPick.part("Ham")!!)
        assertEquals(listOf(TagCount("hamulec", 3), TagCount("hamulcowy", 1), TagCount("birmingham", 1)), found)
        assertEquals(listOf(TagCount("hamulec ręczny", 1)), WordIndex.find(texts.map { listOf(it) }, WordPick.part("ham recz")!!))
        // Kilka stron tego samego filmu to jedna pozycja listy.
        assertEquals(listOf(TagCount("hamulec", 1), TagCount("hamulcowy", 1)).toSet(), WordIndex.find(listOf(texts.take(2)), WordPick.part("ham")!!).toSet())
        assertNull(WordPick.part("h"))
        assertNull(WordPick.part(" . "))
        assertEquals("…ham…", WordPick.part(" Ham! ")!!.label)
    }

    @Test fun pickFitsWholeWordOrBeginning() {
        fun fits(stored: String) = texts.map { WordPick(stored).fits(it) }
        assertEquals(listOf(true, true, true, true), fits("ham*"))
        assertEquals(listOf(false, true, false, false), fits("hamulcowy"))
        assertEquals(listOf(false, false, false, false), fits("ham"))
        assertEquals(listOf(false, false, true, false), fits("hamulec ręczny"))
        assertEquals("hamulcowy", WordPick("ham*").found(texts[1]).first())
    }

    @Test fun lettersInsideWordCount() {
        val about = TitleText("Długa łyżkahamłyżka na stole")
        assertEquals(listOf("łyżkahamłyżka"), WordPick("ham*").found(about).toList())
        assertEquals(listOf("łyżkahamłyżka na"), WordPick("ham na*").found(about).toList())
        // Litery z dwóch sąsiednich słów to nie jedno słowo.
        assertFalse(WordPick("gałyż*").fits(about))
        assertFalse(WordPick("ham").fits(about))
        assertTrue(WordPick("ham*").covers(WordPick("łyżkahamłyżka")))
    }

    @Test fun titlesOfAllSitesCount() {
        val both = TagIndex.Prepared(ResultRow(film(1)), listOf(TitleText("Nocny Hamulec"), TitleText("Rower i hamulec")))
        assertEquals(listOf(true, true, false), listOf("nocny", "rower", "auto").map { both.fits(WordPick(it)) })
        // Słowo z dwóch tytułów tego samego filmu to nadal jeden film.
        assertEquals(listOf(TagCount("hamulec", 1)), WordIndex.find(listOf(both.texts), WordPick.part("ham")!!))
    }

    @Test fun everySiteOfTheFilmIsRead() {
        val a = ResultRow(film(1, listOf("lato")), listOf(film(2, listOf("lato"))))
        val b = ResultRow(film(3, listOf("lato")))
        val request = SearchRequest(SearchForm.parse("spacer"))
        fun urls(total: Int) = FilmQueue.missing(listOf(a, b), request, emptySet(), 9, total, everyFilm = true) { _, _ -> true }.map { it.url.takeLast(2).take(1) }
        assertEquals(listOf("1", "3", "2"), urls(9))
        assertEquals(listOf("1", "3"), urls(2))
        assertEquals(3 to 2, FilmQueue.total(listOf(a, b), emptySet(), true) to FilmQueue.total(listOf(a, b), emptySet()))
    }

    @Test fun choiceKeepsWordsAndTagsApart() {
        val c = TagChoice(listOf("hamulec"), listOf("noc")).toggledWord("hamulec").toggledWord("rower")
        assertEquals(TagChoice(listOf("hamulec"), listOf("noc"), listOf("hamulec", "rower")), c)
        assertEquals(listOf("rower", "ham*"), c.toggledWord("ham*").words)
        assertEquals(listOf("rower"), c.toggledWord("ham*").toggledWord("ham*").words)
        assertEquals(c.words, c.toggled("lato").excluding("zima").words)
        val all = c.adding(listOf("Hamulec", "noc", "plaża"))
        assertEquals(listOf("hamulec", "noc", "plaża") to emptyList<String>(), all.wanted to all.excluded)
        assertEquals(listOf("noc"), all.dropping(listOf("hamulec", "plaża")).wanted)
        assertFalse(TagChoice(words = listOf("a")).isEmpty)
    }
}
