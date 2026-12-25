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

    @Test fun numberInTheSectionAddress() {
        listOf("https://a.com/model/krzysztof-krawczyk-123", "https://a.com/tags/45-krzysztof-krawczyk/", "https://a.com/pl/category/krzysztof_krawczyk_7.html").forEach { assertTrue(it, SectionPatterns.names(it, k)) }
        listOf("https://a.com/video/krzysztof-krawczyk-123", "https://a.com/model/krzysztof-krawczyk-junior", "https://a.com/model/krzysztof-krawczyk-1-2", "https://a.com/model/jan-krawczyk-3").forEach { assertFalse(it, SectionPatterns.names(it, k)) }
        val url = "https://a.com/model/ewka-900"
        // Adresu z numerem nie da się zbudować dla innej nazwy, więc nie ma wzorca, ale dział jest dobry.
        assertNull(SectionPatterns.derive(url, "Ewka"))
        assertTrue(ExtraLists.belongsTo("Ewka", url, "Ewka – filmy", "Ewka"))
        assertFalse("inna osoba", ExtraLists.belongsTo("Ewka", url, "Strona", "Ola"))
        assertFalse("numer należy do nazwy", ExtraLists.belongsTo("Top", "https://a.com/tag/top-10", "Top 10 filmów", "Top 10"))
    }

    @Test fun sectionProvenByLinkText() {
        val url = "https://a.com/category/kr-pl/"
        assertFalse(ExtraLists.belongsTo(k, url, k, k))
        assertTrue(ExtraLists.belongsTo(k, url, k, "", requested = "https://a.com/category/kr-pl"))
        assertFalse("przekierowanie", ExtraLists.belongsTo(k, "https://a.com/category/", k, "", requested = url))
        assertFalse("inny nagłówek", ExtraLists.belongsTo(k, url, "Inne filmy", "", requested = url))
    }

    @Test fun otherKindOfSection() {
        assertTrue(SectionPatterns.otherKind("https://a.com/actor/{name}/", SectionKind.STUDIO))
        assertTrue(SectionPatterns.otherKind("https://a.com/studio/{name}/", SectionKind.TAG))
        listOf("https://a.com/tag/{name}/", "https://a.com/inne/{name}/", "https://a.com/actor/{name}/").forEach { assertFalse(it, SectionPatterns.otherKind(it, SectionKind.PERSON)) }
    }

    @Test fun filmAddressDoesNotReplaceTheCheckedOne() {
        SectionMemory.clear()
        SectionMemory.put("s", SectionKind.TAG, "lato", null)
        SectionMemory.offer("s", SectionAddress(SectionKind.TAG, "Lato", "https://a.com/category/lt/"))
        SectionMemory.offer("s", SectionAddress(SectionKind.TAG, "lato", "https://a.com/tag/inne/"))
        assertEquals("https://a.com/category/lt/", SectionMemory.get("s", SectionKind.TAG, "lato"))
        SectionMemory.put("s", SectionKind.TAG, "zima", null)
        SectionMemory.retry("s")
        assertFalse(SectionMemory.missing("s", SectionKind.TAG, "zima"))
        assertEquals("https://a.com/category/lt/", SectionMemory.get("s", SectionKind.TAG, "lato"))
        SectionMemory.clear()
    }

    @Test fun remembersSectionsOnlyByName() {
        SectionMemory.clear()
        SectionMemory.put("s", SectionKind.PERSON, "Ewka", "https://a.com/model/ewka-900")
        SectionMemory.put("s", SectionKind.TAG, "lato", null)
        assertEquals("https://a.com/model/ewka-900", SectionMemory.get("s", SectionKind.PERSON, "ewka"))
        assertNull(SectionMemory.get("s", SectionKind.TAG, "Ewka"))
        assertNull(SectionMemory.get("s", SectionKind.TAG, "lato"))
        assertTrue(SectionMemory.missing("s", SectionKind.TAG, "Lato"))
        SectionMemory.clear("s")
        assertFalse(SectionMemory.missing("s", SectionKind.TAG, "lato"))
        assertNull(SectionMemory.get("s", SectionKind.PERSON, "ewka"))
    }

    @Test fun nextPageStaysInTheSection() {
        val first = "https://a.com/models/x/"
        assertEquals("https://a.com/models/x/2/", ExtraLists.nextPage(first, first, "https://a.com/models/x/2/", emptyList(), 1))
        assertEquals("https://a.com/models/x/3/", ExtraLists.nextPage(first, "https://a.com/models/x/2/", "", listOf("https://a.com/models/x/2/" to 2, "https://a.com/models/x/3/" to 3), 2))
        assertNull(ExtraLists.nextPage(first, first, "https://a.com/latest/2/", emptyList(), 1))
        assertNull(ExtraLists.nextPage(first, first, "", emptyList(), 1))
    }
}
