package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VideoTagsTest {
    private val title = "Spacer nad jeziorem"
    private fun page(body: String, head: String = "", name: String = "$title - Serwis") = "<html><head><title>$name</title>$head</head><body>$body</body></html>"
    private fun film(id: Int, tags: List<String> = emptyList(), name: String = "Film $id", source: String = "s", people: List<String> = emptyList()) =
        SearchResult("https://strona.example/film/$id", name, "", 0, source, source, 1f, people = people, tags = tags)
    private fun rows(vararg r: SearchResult) = r.map { TagIndex.Prepared(ResultRow(it)) }

    @Test fun readsTagsFromTheVideoPage() {
        val html = page(
            "<nav><a href=\"/\">Home</a><a href='/categories/'>Categories</a></nav>" +
                "<a href=\"/tags/jezioro/\"><span>Jezioro</span> (1 234)</a><a class=t href=https://strona.example/tag/na-zywo/>Na żywo</a>" +
                "<a href=\"/kategoria/x\" rel=\"tag\">Natura &amp; woda</a><a href=\"/models/jan-nowak\" rel=\"tag\">Jan Nowak</a><a href=\"/film/7\">Inny film</a><a href=\"/tag/sam\">$title</a>",
            "<script type=\"application/ld+json\">{\"@type\":\"VideoObject\",\"name\":\"$title\",\"keywords\":\"lato, \\u0142\\u00f3dka\",\"genre\":[\"Przyroda\"]}</script><meta property=\"video:tag\" content=\"Kajak\">")
        val tags = TagReader.read(html, title)!!
        assertEquals(listOf("lato", "łódka", "Przyroda", "Kajak", "Natura & woda"), tags.names.take(tags.sure))
        assertEquals(listOf("Jezioro", "Na żywo"), tags.names.drop(tags.sure))
        assertNull(TagReader.read(page("<a href=\"/tag/lato\">lato</a>", name = "Zaloguj się"), title))
        assertEquals(PageTags(emptyList(), 0), TagReader.read(page("bez tagów"), title))
    }

    @Test fun siteMenuIsNotATag() {
        val file = File.createTempFile("tags", ".txt").apply { delete() }
        val store = TagStore(file)
        val now = System.currentTimeMillis()
        (1..3).forEach { store.put("s", film(it).url, PageTags(listOf("tag$it") + (1..30).map { m -> "menu $m" }, 1), now) }
        // Za mało filmów, żeby poznać menu: zostają tylko pewne.
        assertEquals(listOf("tag1"), store.tagsOf(film(1)))
        store.put("s", film(4).url, PageTags(listOf("tag4", "wspólny") + (1..30).map { m -> "menu $m" }, 1), now)
        assertEquals(listOf("tag4", "wspólny"), store.tagsOf(film(4)))
        assertEquals(listOf("z listy", "tag1"), store.tagsOf(film(1, listOf("z listy", "Menu 3"))))
        store.put("s", film(5).url, PageTags(emptyList(), 0), now)
        // Pewny tag zostaje, nawet gdy mają go wszystkie filmy.
        (6..10).forEach { store.put("p", film(it).url, PageTags(listOf("koncert"), 1), now) }
        assertEquals(listOf("koncert"), store.tagsOf(film(6, source = "p")))
        store.save()
        val again = TagStore(file).apply { load() }
        assertTrue(again.known(film(4)))
        assertEquals(listOf("tag4", "wspólny"), again.tagsOf(film(4)))
        assertTrue(again.known(film(5)) && again.tagsOf(film(5)).isEmpty() && again.tagsOf(film(6, source = "p")) == listOf("koncert"))
        again.clear()
        assertTrue(!again.known(film(4)) && !file.exists())
    }

    @Test fun similarTagsFit() {
        val row = rows(film(1, listOf("Beach Parties", "Na żywo"), "Letni koncert"))[0]
        assertTrue(listOf("beach party", "beachparty", "beach", "party", "NA ZYWO", "koncert").all { row.fits(it) })
        assertTrue(listOf("bea", "live", "party time").none { row.fits(it) })
    }

    @Test fun countsMatchTheFilteredList() {
        val list = rows(film(1, listOf("Koncert", "Lato")), film(2, listOf("koncerty", "koncert", "zima")), film(3, listOf("koncert plenerowy", "Jan Nowak"), people = listOf("Jan Nowak")), film(4, name = "Koncert w parku"))
        val counts = TagIndex.count(list, listOf("lato"))
        // „Koncert” pasuje do wszystkich, więc niczego nie zawęża i jest na końcu.
        assertEquals(TagCount("koncert", 4), counts.last().copy(name = counts.last().name.lowercase()))
        assertTrue(counts.none { it.name == "Jan Nowak" || it.name == "Lato" })
        counts.forEach { t -> assertEquals(t.count, list.count { it.fits(t.name) }) }
    }

    @Test fun opensOnePagePerFilm() {
        val group = ResultRow(film(1, source = "a"), listOf(film(1, source = "b")))
        val list = listOf(ResultRow(film(9, listOf("x"), source = "a")), group, ResultRow(film(2, source = "a")), ResultRow(film(3, source = "a")), ResultRow(film(4, source = "c")))
        fun pick(per: Int, total: Int, skip: Set<String> = emptySet(), known: Set<String> = emptySet()) =
            TagIndex.missing(list, skip, per, total) { it.sourceId + it.title in known }.map { it.sourceId + it.title.last() }
        assertEquals(listOf("a1", "a2", "c4"), pick(2, 10))
        assertEquals(listOf("a1"), pick(2, 1))
        assertEquals(listOf("b1", "c4"), pick(5, 10, skip = setOf("a")))
        assertEquals(listOf("b1", "a2", "a3", "c4"), pick(5, 10, known = setOf("aFilm 1")))
    }
}
