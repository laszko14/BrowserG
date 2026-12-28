package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Wytwórni i kanałów wyszukiwarka nie czyta, ale musi je rozpoznać, żeby nie wzięła ich za tagi, osoby ani filmy. */
class ForeignSectionsTest {
    @Test fun listsMatchTheScripts() {
        fun list(file: String, name: String) = Regex("var $name = /(.*)/i;").find(File("src/main/assets/$file").readText())!!.groupValues[1]
        val extract = "clint-ext/video_search_extract.js"
        val site = "JavaScript/video_search_site.js"
        mapOf("PERSON" to SectionPatterns.PERSON, "TAG" to SectionPatterns.TAG, "CATEGORY" to SectionPatterns.CATEGORY, "STUDIO" to SectionPatterns.STUDIO, "CHANNEL" to SectionPatterns.CHANNEL).forEach { (name, kotlin) ->
            assertEquals(name, kotlin.pattern, list(extract, "${name}_SECTION"))
            assertEquals(name, kotlin.pattern, list(site, name))
            assertEquals(name, kotlin.pattern, list("JavaScript/video_search_probe.js", name))
        }
    }

    @Test fun studiosAndChannelsAreNoSection() {
        listOf("Wytwórnie", "studios", "channels").forEach { assertNull(it, SectionPatterns.kindOf(it)) }
        for (url in listOf("https://a.example/studios/dobra/", "https://a.example/channels/dobra/")) for (kind in SectionKind.entries) {
            assertTrue("$url $kind", SectionPatterns.rank(url, kind) > 0)
        }
        assertTrue(SectionPatterns.isForeign("https://a.example/studios/dobra/"))
        assertFalse(SectionPatterns.isForeign("https://a.example/tags/dobra/"))
        val html = "<html><head><title>Spacer</title></head><body><a href=\"/studios/dobra/\">Dobra Wytwórnia</a><a href=\"/channels/k/\">Kanał</a><a href=\"/tags/lato/\">lato</a></body></html>"
        val info = FilmReader.read(html, "Spacer")!!
        assertEquals(listOf(listOf("lato"), emptyList<String>(), emptyList()), listOf(info.tags.names, info.people.names, info.categories.names))
    }

    @Test fun oldQueriesWithStudiosStillWork() {
        SearchForm.parse("aktorka:\"Jan Nowak\" #koncert @\"Dobra Wytwórnia\"").let {
            assertEquals(SearchMode.PERSON, it.mode)
            assertEquals(listOf("koncert"), it.tagNames)
            assertFalse(it.toText(), "Dobra" in it.toText())
        }
        // Samej wytwórni nie da się już szukać osobno, więc jej nazwa trafia do zwykłych słów.
        assertTrue("Dobra Wytwórnia" in SearchForm.parse("wytwórnia:\"Dobra Wytwórnia\"").toText())
        assertEquals(SearchForm(SearchMode.ALL, "poczta @jan studio:x"), SearchForm.parse("poczta @jan studio:x"))
    }

    @Test fun formsRoundTrip() {
        val chips = listOf(SearchChip(PartKind.PERSON, "Jan Nowak"), SearchChip(PartKind.TITLE, "nocny rejs"), SearchChip(PartKind.TAG, "na żywo"), SearchChip(PartKind.CATEGORY, "Koncerty"), SearchChip(PartKind.EXCLUDED, "zwiastun"))
        // Każdy podzbiór etykiet wraca z zapisu taki sam.
        for (mask in 1 until (1 shl chips.size)) {
            val some = chips.filterIndexed { i, _ -> mask and (1 shl i) != 0 }
            if (some.all { it.kind == PartKind.EXCLUDED }) continue
            assertEquals(some.toSet(), SearchChips.restore(SearchForm.parse(SearchChips.form(some, false).toText())).toSet())
        }
        assertEquals(SearchMode.PERSON, SearchChips.form(chips, false).mode)
        assertEquals(SearchMode.TITLE, SearchChips.form(chips.drop(1), false).mode)
    }
}
