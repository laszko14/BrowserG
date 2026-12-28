package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class StudiosTest {
    private fun request(text: String) = SearchRequest(SearchForm.parse(text))
    private fun proof(text: String, title: String, people: List<String> = emptyList(), tags: List<String> = emptyList(), studios: List<String> = emptyList(), description: String = "") =
        request(text).judge(title, people, tags, emptySet(), false, studios, description)?.proof

    @Test fun sameStudioInDifferentSpelling() {
        listOf("Dobra Wytwórnia", "DobraWytwornia", "dobra-wytwórnia.com", "Dobra Wytwórnia Studios", "Studio Dobra Wytwórnia", "Dobra Wytwórnia Productions").forEach { assertTrue(it, StudioNames.same("dobra wytwórnia", it)) }
        listOf("Dobra", "Wytwórnia", "Dobra Wytwórnia Plus", "").forEach { assertFalse(it, StudioNames.same("Dobra Wytwórnia", it)) }
        assertTrue(StudioNames.same("Studio", "studio"))
        assertEquals(listOf("Dobra Wytwórnia"), StudioNames.clean(listOf("Filmy Example", "filmy.example", " Dobra Wytwórnia ", "DobraWytwornia.com", "7"), "Filmy Example", "filmy.example"))
    }

    @Test fun titleProvesOnlyInBracketsOrAsItsOwnPart() {
        listOf("[Dobra Wytwórnia] Spacer", "Spacer (DobraWytwornia)", "Dobra Wytwórnia - Spacer", "Dobra Wytwórnia: Spacer").forEach { assertTrue(it, StudioNames.inTitle("Dobra Wytwórnia", it)) }
        listOf("Jan Nowak – Spacer – Dobra Wytwórnia", "Spacer – Dobra Wytwórnia 4238", "Dobra Wytwórnia- Jan Nowak- Spacer", "Jan Nowak - Długi spacer, Dobra Wytwórnia 4840", "Dobra Wytwórnia presents Spacer").forEach { assertTrue(it, StudioNames.inTitle("Dobra Wytwórnia", it)) }
        listOf("Inna Dobra Wytwórnia – Spacer", "Spacer – w stylu Dobra Wytwórnia", "Spacer 4238").forEach { assertFalse(it, StudioNames.inTitle("Dobra Wytwórnia", it)) }
        listOf("Spacer jak dobra wytwórnia", "Dobra Wytwórnia spacer", "[Inna] Dobra Wytwórnia").forEach { assertFalse(it, StudioNames.inTitle("Dobra Wytwórnia", it)) }
    }

    @Test fun formsRoundTrip() {
        val only = SearchForm(SearchMode.STUDIO, "Dobra Wytwórnia, Inna")
        assertEquals("wytwórnia:\"Dobra Wytwórnia, Inna\"", only.toText())
        assertEquals(only, SearchForm.parse(only.toText()))
        val chips = listOf(SearchChip(PartKind.PERSON, "Jan Nowak"), SearchChip(PartKind.TITLE, "nocny rejs"), SearchChip(PartKind.TAG, "na żywo"), SearchChip(PartKind.STUDIO, "Dobra Wytwórnia"), SearchChip(PartKind.EXCLUDED, "zwiastun"))
        // Każdy podzbiór etykiet wraca z zapisu taki sam.
        for (mask in 1 until (1 shl chips.size)) {
            val some = chips.filterIndexed { i, _ -> mask and (1 shl i) != 0 }
            if (some.all { it.kind == PartKind.EXCLUDED }) continue
            val form = SearchForm.parse(SearchChips.form(some, false).toText())
            assertEquals(some.toSet(), SearchChips.restore(form).toSet())
        }
        assertEquals(SearchMode.PERSON, SearchChips.form(chips, false).mode)
        assertEquals(SearchMode.TITLE, SearchChips.form(chips.drop(1), false).mode)
        assertEquals(SearchMode.STUDIO, SearchChips.form(chips.drop(2), false).mode)
        assertEquals("Dobra Wytwórnia", SearchRequest(SearchChips.form(chips.drop(2), false)).siteText)
    }

    @Test fun oldQueriesStayTheSame() {
        assertEquals(SearchForm(SearchMode.ALL, "poczta @jan studio:x"), SearchForm.parse("poczta @jan studio:x"))
        assertTrue(request("poczta @jan").studios.isEmpty())
        SearchForm.parse("aktorka:\"Jan Nowak\" koncert #lata80").let {
            assertEquals(SearchMode.PERSON, it.mode)
            assertEquals(listOf("lata80") to emptyList<String>(), it.tagNames to it.studioNames)
        }
    }

    @Test fun studioIsJudged() {
        val q = "wytwórnia:\"Dobra Wytwórnia\""
        assertEquals(Proof.FIELD, proof(q, "Spacer", studios = listOf("DobraWytwornia")))
        assertEquals(Proof.FIELD, proof(q, "Spacer", tags = listOf("Dobra Wytwórnia")))
        assertEquals(Proof.TITLE, proof(q, "[Dobra Wytwórnia] Spacer"))
        assertEquals(Proof.OTHER, proof(q, "Spacer", studios = listOf("Inna")))
        assertEquals(Proof.OTHER, proof(q, "Spacer", studios = listOf("Inna"), description = "Tak pracuje Dobra Wytwórnia w lesie"))
        assertEquals(Proof.DESCRIPTION, proof(q, "Spacer", description = "Tak pracuje Dobra Wytwórnia w lesie"))
        assertEquals(Proof.UNSURE, proof(q, "Spacer"))
        assertEquals(Proof.FIELD, proof("wytwórnia:\"Inna, Dobra Wytwórnia\"", "Spacer", studios = listOf("Dobra Wytwórnia")))
        assertTrue("Dobra Wytwórnia" in request("aktorka:\"Jan Nowak\" @\"Dobra Wytwórnia\"").secrets)
    }

    @Test fun conditionsJoin() {
        val q = "aktorka:\"Jan Nowak\" #koncert @\"Dobra Wytwórnia\" @Inna"
        val jan = listOf("Jan Nowak")
        assertEquals(Proof.FIELD, proof(q, "Spacer", jan, listOf("koncert"), listOf("Inna")))
        assertEquals(Proof.OTHER, proof(q, "Spacer", jan, listOf("koncert"), listOf("Trzecia")))
        assertEquals(Proof.UNSURE, proof(q, "Spacer", jan, listOf("koncert")))
        assertEquals(Proof.UNSURE, proof(q, "Spacer", jan, emptyList(), listOf("Inna")))
        assertEquals(Proof.DESCRIPTION, proof(q, "Spacer", jan, listOf("koncert"), description = "Nakręciła to Dobra Wytwórnia latem"))
        assertEquals(Proof.OTHER, proof("tytuł:\"spacer\" @Inna", "Spacer", studios = listOf("Trzecia")))
    }

    @Test fun listsMatchTheScripts() {
        fun list(file: String, name: String) = Regex("var $name = /(.*)/i;").find(File("src/main/assets/$file").readText())!!.groupValues[1]
        val extract = "clint-ext/video_search_extract.js"
        val site = "JavaScript/video_search_site.js"
        mapOf("PERSON" to SectionPatterns.PERSON, "TAG" to SectionPatterns.TAG, "CATEGORY" to SectionPatterns.CATEGORY, "STUDIO" to SectionPatterns.STUDIO, "CHANNEL" to SectionPatterns.CHANNEL).forEach { (name, kotlin) ->
            assertEquals(name, kotlin.pattern, list(extract, "${name}_SECTION"))
            assertEquals(name, kotlin.pattern, list(site, name))
            assertEquals(name, kotlin.pattern, list("JavaScript/video_search_probe.js", name))
        }
        assertEquals(SectionKind.STUDIO, SectionPatterns.kindOf("Wytwórnie"))
        assertNull(SectionPatterns.kindOf("channels"))
        assertEquals(0, SectionPatterns.rank("https://a.example/studios/dobra/", SectionKind.STUDIO))
        assertEquals(2, SectionPatterns.rank("https://a.example/tags/dobra/", SectionKind.STUDIO))
        assertEquals(1, SectionPatterns.rank("https://a.example/channels/dobra/", SectionKind.STUDIO))
    }

    @Test fun resultsNarrowToAnyStudio() {
        fun film(i: Int, vararg s: String) = ResultRow(SearchResult("https://a.example/$i", "Film $i", "", 0, "a", "a", 1f, studios = s.toList()))
        val rows = listOf(film(1, "Dobra"), film(2, "Dobra Studio"), film(3, "Inna"), film(4))
        assertEquals(listOf("Dobra" to 2, "Inna" to 1), StudioIndex.count(rows, emptyList()).map { it.name.removeSuffix(" Studio") to it.count })
        assertEquals(3, rows.count { StudioIndex.fits(it, listOf("inna", "dobra")) })
        assertEquals(listOf("Inna"), StudioIndex.count(rows, listOf("dobra")).map { it.name })
    }

    @Test fun titleMarksStudio() {
        val title = "[Dobra Wytwórnia] Spacer"
        assertEquals(listOf("Dobra Wytwórnia" to PartKind.STUDIO, "Spacer" to PartKind.TITLE), TitleMarks.of(title, request("tytuł:\"spacer\" @\"Dobra Wytwórnia\"")).map { (r, k) -> title.substring(r) to k })
    }
}
