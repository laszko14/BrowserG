package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteCheckTest {
    private val titles = listOf(
        "Wycieczka rowerowa nad jezioro", "Wycieczka w Tatry", "Gotowanie zupy pomidorowej", "Gotowanie na ognisku", "Naprawa roweru krok po kroku",
        "Koncert w parku", "Wycieczka do lasu", "Budowa karmnika"
    )

    @Test fun picksTwoWordsThatDoNotMeet() {
        val words = SiteWords.pick(titles, "www.filmy.example")
        assertEquals(listOf("wycieczka", "gotowanie"), words)
        assertTrue(SiteWords.pick(titles.take(3), "a.example").isEmpty())
        // Nazwa strony i słowo z większości tytułów nic nie sprawdzają.
        val same = titles.map { "Wycieczka filmowo $it" }
        assertFalse(SiteWords.pick(same, "filmowo.example").any { it == "wycieczka" || it == "filmowo" })
    }

    private fun probe(word: String, ids: IntRange, vararg t: String) = SearchProbe(word, ids.map { "v$it" }.toSet(), t.toList())

    @Test fun judgesWhetherTheSiteReallySearches() {
        val a = probe("zupa", 1..4, "Zupa A", "Zupa B", "Zupa C", "Inny")
        val b = probe("rower", 5..8, "Rower A", "Rower B", "Rower C", "Inny")
        assertEquals(SearchVerdict.WORKS, SearchJudge.judge(a, b))
        val fixed = arrayOf("Zupa A", "Rower B", "Las", "Park")
        assertEquals(SearchVerdict.IGNORES, SearchJudge.judge(probe("zupa", 1..4, *fixed), probe("rower", 1..4, *fixed)))
        assertEquals(SearchVerdict.UNCLEAR, SearchJudge.judge(probe("zupa", 1..4, "A", "B", "C", "D"), probe("rower", 5..8, "E", "F", "G", "H")))
        assertEquals(SearchVerdict.NOTHING, SearchJudge.judge(probe("zupa", IntRange.EMPTY), probe("rower", IntRange.EMPTY)))
        assertEquals(SearchVerdict.WORKS, SearchJudge.judge(a, probe("rower", IntRange.EMPTY)))
    }

    @Test fun readsTemplatesGivenByTheSite() {
        val xml = """<OpenSearchDescription><Url type="application/json" template="https://a.example/api?q={searchTerms}"/>
            <Url type="text/html" template="https://a.example/find?w={searchTerms}&amp;p={startPage?}"/></OpenSearchDescription>"""
        assertEquals("https://a.example/find?w={q}", SiteTemplates.fromOpenSearch(xml))
        assertEquals("https://a.example/?s={q}", SiteTemplates.fromOpenSearch("<Url type='text/html' template='https://a.example/?p={startPage?}&amp;s={searchTerms}'/>"))
        assertNull(SiteTemplates.fromOpenSearch("<Url type=\"text/html\" template=\"https://a.example/\"/>"))
        assertNull(SiteTemplates.fromOpenSearch(""))
        (SiteTemplates.common("https://a.example") + SiteTemplates.typical("https://a.example", "wp") + SiteTemplates.typical("https://a.example", "kvs"))
            .forEach { assertTrue(it, it.startsWith("https://a.example/") && "{q" in it) }
    }

    @Test fun acceptsBareAddress() {
        assertEquals("https://strona.example", SiteTemplates.origin(" Strona.example "))
        assertEquals("http://www.strona.example:8080", SiteTemplates.origin("http://www.strona.example:8080/film/1?x=2"))
        listOf("", "strona", "dwa slowa.pl", "https://", "javascript:alert(1)").forEach { assertNull(it, SiteTemplates.origin(it)) }
    }

    private fun people(path: (String) -> String) = listOf("Jan Nowak", "Anna Kowalska", "Ewa Lis", "Piotr Wilk")
        .map { "https://a.example/" + path(VideoSearchMatcher.normalize(it).replace(' ', '-')) to "$it (12)" }

    @Test fun learnsSectionsFromManyLinks() {
        val plain = SiteNames.learn(people { "models/$it/" }, SectionKind.PERSON)!!
        assertEquals("https://a.example/models/{name}/", plain.template)
        assertEquals("Jan Nowak", plain.names.first())
        assertFalse(plain.numbered)
        assertEquals("https://a.example/pornstar/{name}-videos.html", SiteNames.learn(people { "pornstar/$it-videos.html" }, SectionKind.PERSON)!!.template)
        assertEquals("https://a.example/actor/{name}/videos", SiteNames.learn(people { "actor/$it/videos" }, SectionKind.PERSON)!!.template)
        // Jeden wyjątek nie zmienia wzorca, a dwa linki to za mało.
        assertEquals(plain.template, SiteNames.learn(people { "models/$it/" } + ("https://a.example/models/ola-kot-2/" to "Ola Kot"), SectionKind.PERSON)!!.template)
        assertNull(SiteNames.learn(people { "models/$it/" }.take(2), SectionKind.PERSON))
    }

    @Test fun seesNumbersInSectionAddresses() {
        var i = 100
        val learned = SiteNames.learn(people { "models/${i++}/$it/" }, SectionKind.PERSON)!!
        assertTrue(learned.numbered)
        assertEquals("", learned.template)
        assertTrue(SiteNames.learn(people { "models/$it-${i++}/" }, SectionKind.PERSON)!!.numbered)
    }

    @Test fun doesNotTakeVideosForSections() {
        val films = listOf("Wycieczka rowerowa nad jezioro", "Gotowanie zupy z grzybami", "Naprawa roweru krok po", "Koncert w parku miejskim", "Budowa karmnika dla ptaków")
            .map { "https://a.example/film/${VideoSearchMatcher.normalize(it).replace(' ', '-')}/" to it }
        assertNull(SiteNames.learn(films, SectionKind.PERSON))
        assertNull(SiteNames.learn(films, SectionKind.TAG))
        assertNull(SiteNames.learn(people { "tags/$it/" }, SectionKind.PERSON))
    }

    @Test fun picksNameForTheTry() {
        assertEquals("Ewa Lis", SiteNames.sample(listOf("Shakira", "Jan Nowak", "Anna Kowalska", "Ewa Lis"), SectionKind.PERSON))
        assertEquals("Shakira", SiteNames.sample(listOf("Shakira"), SectionKind.PERSON))
        assertNull(SiteNames.sample(emptyList(), SectionKind.TAG))
    }

    @Test fun scoreSkipsWhatTheSiteDoesNotHave() {
        val r = CheckStep.entries.mapIndexed { i, s -> CheckResult(s, when (i) { 0, 1, 2 -> CheckStatus.OK; 3 -> CheckStatus.FAIL; 4 -> CheckStatus.UNCHECKED; 5 -> CheckStatus.PART; else -> CheckStatus.NONE }) }
        assertEquals(CheckScore(3, 6), CheckScore.of(r))
    }

    @Test fun noticesThatTheSiteChanged() {
        val base = SiteBase(items = 24, thumbs = 100, pages = true)
        assertEquals(true, SiteWatch.worse(base, 0, 0, StopReason.UNKNOWN_LAYOUT, 1, 0))
        assertEquals(true, SiteWatch.worse(base, 24, 2, StopReason.PAGES, 3, 24))
        assertEquals(true, SiteWatch.worse(base, 24, 24, StopReason.NO_PAGINATION, 1, 24))
        assertEquals(false, SiteWatch.worse(base, 24, 24, StopReason.PAGES, 3, 24))
        // Mało wyników, brak wyników i blokada nic nie mówią o układzie strony.
        assertNull(SiteWatch.worse(base, 3, 3, StopReason.NO_PAGINATION, 1, 3))
        assertNull(SiteWatch.worse(base, 0, 0, StopReason.NO_RESULTS, 1, 0))
        assertNull(SiteWatch.worse(base, 0, 0, StopReason.BLOCKED, 0, 0))
        // Kilka pasujących i lista dopełniona polecanymi to też nie zmiana.
        assertEquals(false, SiteWatch.worse(base, 24, 24, StopReason.NO_PAGINATION, 1, 3))
        assertEquals(false, SiteWatch.worse(base, 12, 12, StopReason.NO_PAGINATION, 1, 12))
    }
}
