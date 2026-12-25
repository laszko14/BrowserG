package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Strona filmu z krótką listą własnych nazw i długą stopką, taką samą przy każdym filmie. */
class PageFrameTest {
    private val stars = (0 until 60).map { "Gwiazda" + ('a' + it / 26) + ('a' + it % 26) }
    private val topics = (0 until 60).map { "temat " + ('a' + it / 26) + ('a' + it % 26) }
    private val now = System.currentTimeMillis()

    private fun link(section: String, name: String, id: Int) = "<li><a href=\"/$section/${name.lowercase().replace(' ', '-')}-$id\">$name</a></li>"
    private val lists = stars.mapIndexed { i, n -> link("model", n, i) }.joinToString("") + topics.mapIndexed { i, n -> link("tag", n, i) }.joinToString("")
    private fun film(i: Int, title: String = "Ewka idzie nad wodę $i") = SearchResult("https://a.example/video/f$i", title, "", 0, "s", "S", 1f, i, proof = Proof.UNSURE)
    private fun page(r: SearchResult, star: String, topic: String, footer: String) =
        "<html><head><title>${r.title}</title></head><body><nav><a href=\"/tags/menu-1\">z menu</a></nav><div class=\"chips\">${link("model", star, 900)}${link("category", topic, 901)}</div>$footer</body></html>"

    private fun check(star: String, topic: String, footer: String, title: String = "Ewka idzie nad wodę") {
        val store = FilmStore(File(""))
        val request = SearchRequest(SearchForm(SearchMode.PERSON, star))
        val films = (1..6).map { film(it, "$title $it") }
        films.forEachIndexed { i, r ->
            FilmFiller.read(store, r, page(r, star, topic, footer), "")
            // Działa od pierwszego filmu, a nie dopiero po poznaniu menu.
            val l = store.labels(r, listOf(star, topic), false)
            assertEquals("film $i", listOf(star), l.people)
            assertEquals("film $i", listOf(topic), l.tags)
        }
        assertTrue(films.all { FilmJudge.apply(it, store.labels(it, listOf(star), false), request).proof.confirmed })
    }

    @Test fun footerIsNotFilmData() {
        for (footer in listOf("<footer><ul>$lists</ul></footer>", "<div class=\"site\"><ul class=\"footer-models-col\">$lists</ul></div>", "<footer><ul>$lists")) {
            check("Ewka", "nad wodą", footer)
            // Nazwa, która jest i przy filmie, i w stopce.
            check(stars[5], topics[3], footer, "Bez nazwy w tytule")
        }
    }

    @Test fun nameOnlyInTheFooterProvesNothing() {
        val store = FilmStore(File(""))
        val films = (1..5).map { film(it, "Zwykły film $it") }
        films.forEach { FilmFiller.read(store, it, page(it, "Ola$it", "temat", "<footer>$lists</footer>"), "") }
        val request = SearchRequest(SearchForm(SearchMode.PERSON, stars[7]))
        assertFalse(films.any { FilmJudge.apply(it, store.labels(it, listOf(stars[7]), false), request).proof.confirmed })
    }

    @Test fun searchedNameSurvivesUnknownMenu() {
        // Długa lista bez żadnego znaku, że to stopka: poznaje ją dopiero porównanie filmów.
        val store = FilmStore(File(""))
        val films = (1..6).map { film(it) } + film(7, "Inny film")
        films.forEach { FilmFiller.read(store, it, page(it, "Ewka", "nad wodą", "<div class=\"box\">$lists</div>"), "") }
        assertEquals(listOf("Ewka"), store.labels(films[0], listOf("Ewka"), false).people)
        assertTrue("sam tytuł bez nazwy", store.labels(films[6], listOf("Ewka"), false).people.isEmpty())
    }

    @Test fun filmPartsStay() {
        val tags = "<a href=\"/tag/lato\">lato</a>"
        for (html in listOf("<article><h1>x</h1><footer class=\"entry-footer\">$tags</footer></article>", "<main><nav>$tags</nav></main>", "<header><h1>x</h1>$tags</header>", "<nav class=\"video-tags\">$tags</nav>", "<header><p>$tags", "<div>$tags</div>"))
            assertTrue(html, tags in PageFrame.own(html))
        assertEquals("<p>a</p> <p>b</p>", PageFrame.own("<p>a</p><nav><nav>$tags</nav><i>x</i></nav><p>b</p>"))
        assertEquals("a b c", PageFrame.own("a<nav data-x=\"1 > 0\">$tags</nav>b<footer>$tags</footer>c").replace("  ", " "))
    }

    @Test fun filmPageTeachesSectionAddresses() {
        SectionMemory.clear()
        val file = File.createTempFile("films", ".txt").apply { delete() }
        val r = film(1)
        val html = page(r, "Ewka", "nad wodą", "<footer>$lists</footer>").replace("nad-wodą-901", "nw-901").replace("</body>", "<a href=\"https://b.example/tag/obcy\">obcy</a></body>")
        FilmStore(file).apply { FilmFiller.read(this, r, html, ""); save() }
        fun check() {
            assertEquals("https://a.example/model/ewka-900", SectionMemory.get("s", SectionKind.PERSON, "Ewka"))
            assertEquals("https://a.example/category/nw-901", SectionMemory.get("s", SectionKind.TAG, "nad wodą"))
            assertEquals(null, SectionMemory.get("s", SectionKind.TAG, "obcy"))
            assertEquals("stopka", null, SectionMemory.get("s", SectionKind.TAG, topics[3]))
        }
        check()
        SectionMemory.clear()
        FilmStore(file).load()
        check()
        SectionMemory.clear()
        file.delete()
    }

    @Test fun sitesWithoutTagsOnTheList() {
        fun row(r: SearchResult) = ResultRow(r)
        val rows = (1..5).map { film(it) }.map { row(it) } + (6..10).map { film(it).copy(sourceId = "z", tags = listOf("lato")) }.map { row(it) }
        assertEquals(setOf("s"), FilmQueue.withoutTags(rows) { false })
        // Tagi odczytane ze stron filmów nie znaczą, że podaje je lista.
        val mixed = rows.take(5).mapIndexed { i, x -> if (i < 3) row(x.members[0].copy(tags = listOf("lato"))) else x }
        assertEquals(setOf("s"), FilmQueue.withoutTags(mixed) { it.tags.isNotEmpty() })
    }

    @Test fun oldListsWithFooterAreReadAgain() {
        val file = File.createTempFile("films", ".txt").apply { delete() }
        FilmStore(file).apply {
            put("s", film(1).url, FilmInfo(people = PageTags(listOf("Ewka"), 0)), now)
            put("s", film(2).url, FilmInfo(people = PageTags(stars, 0)), now)
            save()
        }
        FilmStore(file).apply { load() }.let { assertTrue(it.known(film(2), setOf(FilmField.PEOPLE))) }
        file.writeText(file.readText().replace("\nh\t", "\ng\t"))
        val store = FilmStore(file).apply { load() }
        assertTrue(store.known(film(1), setOf(FilmField.PEOPLE)))
        assertFalse(store.known(film(2), setOf(FilmField.PEOPLE)))
        file.delete()
    }
}
