package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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

    @Test fun similarTagsFit() {
        val row = rows(film(1, listOf("Beach Parties", "Na żywo"), "Letni koncert"))[0]
        assertTrue(listOf("beach party", "beachparty", "beach", "party", "NA ZYWO", "koncert").all { row.fits(it) })
        assertTrue(listOf("bea", "live", "party time").none { row.fits(it) })
    }

    @Test fun oneOfTheChosenTagsIsEnough() {
        val list = rows(film(1, listOf("Lato")), film(2, listOf("Zima", "Koncert plenerowy")), film(3, listOf("Jesień")))
        val chosen = listOf("lato", "zima", "koncert").map { TagIndex.Wanted(it) }
        assertEquals(listOf(listOf("lato"), listOf("zima", "koncert"), emptyList()), list.map { TagIndex.matched(it, chosen) })
        val order = TagIndex.mostFirst(list.map { it.row }, list.associate { it.row.key to TagIndex.matched(it, chosen) })
        assertEquals(listOf("Film 2", "Film 1", "Film 3"), order.map { it.primary.title })
    }

    @Test fun countsMatchTheFilteredList() {
        val list = rows(film(1, listOf("Koncert", "Lato")), film(2, listOf("koncerty", "koncert", "zima")), film(3, listOf("koncert plenerowy", "Jan Nowak"), people = listOf("Jan Nowak")), film(4, name = "Koncert w parku"))
        val counts = TagIndex.count(list, listOf("lato"))
        // „Koncert” pasuje do wszystkich, więc niczego nie zawęża i jest na końcu.
        assertEquals(TagCount("koncert", 4), counts.last().copy(name = counts.last().name.lowercase()))
        assertTrue(counts.none { it.name == "Jan Nowak" || it.name == "Lato" })
        counts.forEach { t -> assertEquals(t.count, list.count { it.fits(t.name) }) }
    }
}
