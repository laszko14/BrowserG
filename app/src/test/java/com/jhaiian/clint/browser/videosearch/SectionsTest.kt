package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SectionsTest {
    private val k = "Krzysztof Krawczyk"

    @Test fun learnsPatternFromRealLink() {
        listOf(
            "https://a.com/models/krzysztof-krawczyk/" to "https://a.com/models/{name}/",
            "https://a.com/pl/actor/krzysztof_krawczyk?x=1#top" to "https://a.com/pl/actor/{name_}",
            "https://a.com/star/krzysztof+krawczyk" to "https://a.com/star/{name+}",
            "https://a.com/actress/Krzysztof-Krawczyk.html" to "https://a.com/actress/{name}.html"
        ).forEach { (url, template) ->
            assertEquals(url, template, SectionPatterns.derive(url, k))
        }
        assertEquals("https://a.com/models/lucja-zolc/", SectionPatterns.urlFor("https://a.com/models/{name}/", "Łucja Żółć"))
        assertEquals("https://a.com/models/{name}/", SectionPatterns.derive("https://a.com/models/shakira/", "Shakira"))
    }

    @Test fun rejectsLinksThatAreNotGeneral() {
        listOf(
            "https://a.com/search/krzysztof-krawczyk/", "https://a.com/video/123/krzysztof-krawczyk/", "https://a.com/models/krzysztof-krawczyk-2/",
            "https://a.com/models/krzysztof/", "https://a.com/krzysztof%20krawczyk", "https://a.com/models/krzysztof%20krawczyk/"
        ).forEach { assertNull(it, SectionPatterns.derive(it, k)) }
        assertFalse(SectionPatterns.usable("https://a.com/search/krzysztof-krawczyk/"))
        assertFalse(SectionPatterns.isValid("https://a.com/{name}/{name_}/"))
        assertFalse(SectionPatterns.isValid("a.com/{name}/"))
    }

    @Test fun prefersTheRightKind() {
        val urls = listOf("https://a.com/tag/x/", "https://a.com/inne/x/", "https://a.com/pornstar/x/")
        assertEquals(listOf(2, 1, 0), urls.map { SectionPatterns.rank(it, SectionKind.PERSON) })
        assertEquals(listOf(0, 1, 2), urls.map { SectionPatterns.rank(it, SectionKind.TAG) })
    }

    @Test fun forgetsPatternAfterThreeDifferentPeople() {
        val s = LearnedSection("https://a.com/models/{name}/")
        assertEquals(s.template, s.failedFor("A").failedFor("A").failedFor("a").template)
        assertEquals("", s.failedFor("A").failedFor("B").failedFor("C").template)
    }

    @Test fun recognisesTheRightPage() {
        val url = "https://a.com/models/krzysztof-krawczyk/"
        assertTrue(ExtraLists.belongsTo(k, url, "Filmy – Krzysztof Krawczyk", ""))
        assertTrue(ExtraLists.belongsTo(k, url, "Strona", "KrzysztofKrawczyk"))
        assertFalse("przekierowanie", ExtraLists.belongsTo(k, "https://a.com/models/", "Krzysztof Krawczyk", ""))
        assertFalse("inna osoba", ExtraLists.belongsTo(k, url, "Jan Krawczyk", "Jan Krawczyk"))
    }

    @Test fun nextPageStaysInTheSection() {
        val first = "https://a.com/models/x/"
        assertEquals("https://a.com/models/x/2/", ExtraLists.nextPage(first, first, "https://a.com/models/x/2/", emptyList(), 1))
        assertEquals("https://a.com/models/x/3/", ExtraLists.nextPage(first, "https://a.com/models/x/2/", "", listOf("https://a.com/models/x/2/" to 2, "https://a.com/models/x/3/" to 3), 2))
        assertNull(ExtraLists.nextPage(first, first, "https://a.com/latest/2/", emptyList(), 1))
        assertNull(ExtraLists.nextPage(first, first, "", emptyList(), 1))
    }
}
