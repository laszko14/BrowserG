package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteTestTest {
    private val page = FilmTrail(shown = true, fetched = true, inCode = true, inReadPart = true)
    private fun finding(t: FilmTrail, kind: SectionKind = SectionKind.PERSON) = TestJudge.film(kind, t).finding

    @Test fun namesTheReasonForAMissingName() {
        assertEquals(TestFinding.FILM_READ, finding(page.copy(readAs = setOf(SectionKind.PERSON))))
        assertEquals(TestFinding.UNKNOWN_SECTION, finding(page.copy(link = "/babes/{name-}/")))
        assertEquals("/babes/{name-}/", TestJudge.film(SectionKind.PERSON, page.copy(link = "/babes/{name-}/")).detail)
        assertEquals(TestFinding.WRONG_KIND, finding(page.copy(link = "/tags/{name-}/", linkKind = SectionKind.TAG)))
        assertEquals(TestFinding.NOT_READ, finding(page.copy(link = "/tags/{name}/", linkKind = SectionKind.TAG), SectionKind.TAG))
        assertEquals(TestFinding.NOT_A_LINK, finding(page))
        assertEquals(TestFinding.ONLY_SCRIPT, finding(FilmTrail(shown = true, fetched = true)))
        assertEquals(TestFinding.CUT_OFF, finding(page.copy(inReadPart = false)))
        assertEquals(TestFinding.FILM_OTHER_PAGE, finding(page.copy(sameFilm = false)))
        assertEquals(TestFinding.FILM_WITHOUT_NAME, finding(FilmTrail(fetched = true)))
        assertEquals(TestFinding.FILM_NO_ANSWER, finding(FilmTrail(shown = true)))
    }

    @Test fun findsTheNameInPageCode() {
        assertTrue(TestJudge.contains("<a href=\"/x/jan-nowak/\">", "Jan Nowak"))
        assertTrue(TestJudge.contains("<a href=\"/x/jannowak\">", "Jan Nowak"))
        assertFalse(TestJudge.contains("<b>Jan Nowakowski</b>", "Jan Nowak"))
    }

    @Test fun excludingAndChoosingATagReplaceEachOther() {
        val both = TagChoice().toggled("Lato").toggled("Zima").excluding("lato")
        assertEquals(TagChoice(listOf("Zima"), listOf("lato")), both)
        assertEquals(TagChoice(listOf("Zima", "Lato")), both.toggled("Lato"))
        assertEquals(TagChoice(listOf("Zima")), both.excluding("Lato"))
    }

    @Test fun choicesBelongToTheActress() {
        val key = TagChoices.key(SearchForm(SearchMode.PERSON, "Jan Nowak, Anna Lis", "koncert"))!!
        assertEquals(key, TagChoices.key(SearchForm(SearchMode.PERSON, "anna lis, jan nowak")))
        assertEquals(null, TagChoices.key(SearchForm(SearchMode.TAG, "lato")))
    }
}
