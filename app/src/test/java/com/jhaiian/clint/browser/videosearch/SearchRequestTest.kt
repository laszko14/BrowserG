package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRequestTest {
    private fun person(main: String, extra: String = "", any: Boolean = false) = SearchRequest(SearchForm(SearchMode.PERSON, main, extra, any))
    private fun SearchRequest.proof(title: String, people: List<String> = emptyList(), tags: List<String> = emptyList(), sections: Set<Int> = emptySet(), side: Boolean = false) =
        judge(title, people, tags, sections, side)?.proof

    @Test fun formSurvivesHistory() {
        listOf(
            SearchForm(SearchMode.ALL, "kot \"na płocie\" -pies"), SearchForm(SearchMode.TITLE, "kot na płocie"), SearchForm(SearchMode.TAG, "koncert, na żywo"),
            SearchForm(SearchMode.PERSON, "Krzysztof Krawczyk", "koncert #lata80 -karaoke"), SearchForm(SearchMode.PERSON, "Jan Nowak, Anna Kowalska", "", true),
            SearchForm(SearchMode.PERSON, "Shakira")
        ).forEach { assertEquals(it, SearchForm.parse(it.toText())) }
        assertEquals("aktorka:\"Krzysztof Krawczyk\" koncert #lata80 -karaoke", SearchForm(SearchMode.PERSON, "Krzysztof Krawczyk", "koncert #lata80 -karaoke").toText())
        assertEquals(SearchForm(SearchMode.ALL, "stary wpis: bez składni"), SearchForm.parse("stary wpis: bez składni"))
        assertTrue(person(" , ").isEmpty)
    }

    @Test fun splitsWordsTagsAndExclusions() {
        val r = person("Krzysztof Krawczyk", "koncert #lata80 #\"na żywo\" -karaoke")
        assertEquals("Krzysztof Krawczyk", r.siteText)
        assertEquals("koncert", r.words.text)
        assertEquals(listOf("lata80", "na żywo"), r.tags)
        assertEquals(listOf("karaoke"), r.words.excluded)
        assertEquals("", person("Shakira", "-karaoke").words.text)
        assertEquals("Krzysztof Krawczyk koncert", r.narrowText)
        assertNull(person("Krzysztof Krawczyk", "#lata80 -karaoke").narrowText)
        assertEquals("krzysztofkrawczyk", r.fallbackText)
        assertEquals("krzysztofkrawczyk", person("Krzysztof Krawczyk").fallbackText)
        assertNull(person("Shakira").fallbackText)
    }

    @Test fun provesThePerson() {
        val r = person("Krzysztof Krawczyk")
        assertEquals(Proof.TITLE, r.proof("Krzysztof Krawczyk - Parostatek"))
        assertEquals(Proof.FIELD, r.proof("Parostatek", people = listOf("Krzysztof Krawczyk & Orkiestra")))
        assertEquals(Proof.FIELD, r.proof("Parostatek", tags = listOf("krzysztof krawczyk", "pop")))
        assertEquals(Proof.SECTION, r.proof("Parostatek", sections = setOf(0)))
        assertEquals(Proof.UNSURE, r.proof("Parostatek"))
        assertEquals(Proof.UNSURE, r.proof("Wywiad z Krzysztofem Krawczykiem"))
        assertEquals(Proof.OTHER, r.proof("Krzysztof Nowak na żywo"))
        assertEquals(Proof.OTHER, r.proof("Parostatek", people = listOf("Jan Nowak")))
        assertNull("polecane bez dowodu", r.proof("Parostatek", side = true))
        assertEquals(Proof.TITLE, r.proof("Krzysztof Krawczyk", side = true))
    }

    @Test fun wordsAndTagsNarrowTheList() {
        val r = person("Krzysztof Krawczyk", "koncert #lata80")
        assertEquals(Proof.NO_WORDS, r.proof("Krzysztof Krawczyk wywiad", tags = listOf("lata80")))
        assertNull("nie wiadomo ani kto, ani o czym", r.proof("Wywiad"))
        assertNull(r.proof("Krzysztof Krawczyk wywiad", tags = listOf("lata80"), side = true))
        assertEquals(Proof.UNSURE, r.proof("Krzysztof Krawczyk koncert"))
        assertEquals(Proof.TITLE, r.proof("Krzysztof Krawczyk koncert", tags = listOf("Lata 80")))
        // Czerwone słowa muszą być w tytule; sam tag to za mało.
        assertEquals(Proof.NO_WORDS, r.proof("Krzysztof Krawczyk", tags = listOf("koncert", "lata80")))
    }

    @Test fun severalPeople() {
        val title = "Jan Nowak i goście"
        assertEquals(Proof.UNSURE, person("Jan Nowak, Anna Kowalska").proof(title))
        assertEquals(Proof.TITLE, person("Jan Nowak, Anna Kowalska").proof("Jan Nowak i Anna Kowalska"))
        assertEquals(Proof.TITLE, person("Jan Nowak, Anna Kowalska", any = true).proof(title))
        assertEquals(Proof.SECTION, person("Jan Nowak, Anna Kowalska").proof("Film", sections = setOf(0, 1)))
        assertEquals(Proof.UNSURE, person("Jan Nowak, Anna Kowalska").proof("Film", sections = setOf(0)))
    }

    @Test fun tagMode() {
        val r = SearchRequest(SearchForm(SearchMode.TAG, "na żywo, koncert"))
        assertEquals("na żywo", r.siteText)
        assertEquals(Proof.FIELD, r.proof("Film", tags = listOf("Koncert", "Na Żywo")))
        assertEquals(Proof.UNSURE, r.proof("Film", tags = listOf("Koncert")))
        assertEquals(Proof.TITLE, r.proof("Koncert na żywo"))
    }

    @Test fun titleWithTag() {
        val r = SearchRequest(SearchForm(SearchMode.TITLE, "kot płot", "#pop"))
        assertEquals("kot płot", r.siteText)
        assertEquals(listOf("pop"), r.targets)
        assertEquals(Proof.FIELD, r.proof("Kot i płot", tags = listOf("Pop")))
        assertEquals(Proof.UNSURE, r.proof("Kot i płot"))
        assertEquals(Proof.NO_WORDS, r.proof("Kot na dachu", tags = listOf("pop")))
        assertNull(r.proof("Pies", tags = listOf("pop")))
    }

    @Test fun titleOnly() {
        val r = SearchRequest(SearchForm(SearchMode.TITLE, "kot płot"))
        assertTrue(r.sorted)
        assertEquals(Proof.NONE, r.proof("Kot i płot"))
        assertTrue(r.judge("Kot płot", emptyList(), emptyList(), emptySet(), false)!!.score > r.judge("Płot, a na nim siedzi stary kot", emptyList(), emptyList(), emptySet(), false)!!.score)
        assertEquals(Proof.NO_WORDS, r.proof("Kot na dachu"))
        assertNull(r.proof("Pies"))
        assertTrue(Proof.NONE.confirmed && !Proof.NO_WORDS.confirmed)
    }

    @Test fun titleNeedsAllWords() {
        assertTrue(VideoSearchMatcher.hasAll("kot płot", "Koty na płocie i płot"))
        assertFalse(VideoSearchMatcher.hasAll("kot płot", "Kot na dachu"))
    }

    @Test fun groupIsConfirmedByAnySite() {
        fun r(p: Proof) = SearchResult("https://a.com/$p", "t", "", 0, "s", "S", 1f, proof = p)
        assertEquals(Proof.TITLE, ResultRow(r(Proof.OTHER), listOf(r(Proof.UNSURE), r(Proof.TITLE))).proof)
        assertEquals(Proof.UNSURE, ResultRow(r(Proof.OTHER), listOf(r(Proof.UNSURE))).proof)
    }

    @Test fun logHidesEveryFormOfTheNames() {
        val redactor = VideoSearchLogRedactor(person("Łucja Żółćmała, Jan Nowakowski", "koncertowo #sekretny").secrets, emptyList())
        val out = redactor.redact("Łucja Żółćmała | lucja-zolcmala | Żółćmała Łucja | zolcmala_lucja | lucjazolcmala | %C5%81ucja+%C5%BB%C3%B3%C5%82%C4%87ma%C5%82a | jan-nowakowski/ | koncertowo | sekretny").lowercase()
        listOf("ucja", "zolc", "żółć", "nowakow", "koncert", "sekret", "%c5").forEach { assertFalse("$it w: $out", it in out) }
    }

    @Test fun oneOfTheTagsAddedToAPersonIsEnough() {
        val r = person("Krzysztof Krawczyk", "#lata80 #plaża")
        fun proof(vararg tags: String) = r.judge("Krzysztof Krawczyk - występ", emptyList(), tags.toList(), emptySet(), false)!!.proof
        assertTrue(proof("plaża").confirmed)
        assertTrue(proof("lata80", "plaża").confirmed)
        assertEquals(Proof.UNSURE, proof("zima"))
        // Sam tag bez osoby nie wystarcza.
        assertFalse(r.judge("Anna Nowak - występ", listOf("Anna Nowak"), listOf("plaża"), emptySet(), false)!!.proof.confirmed)
    }
}
