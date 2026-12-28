package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageCutTest {
    private val tags = "<div><a href=\"/tag/lato/\">lato</a><a href=\"/models/ola-lis/\">Ola Lis</a></div>"
    private fun filler(chars: Int) = "<p>komentarz</p>".repeat(chars / 16)
    private fun page(before: Int = 5_000, after: Int = 400_000, data: String = tags) = "<html><head><title>Spacer</title></head><body>${filler(before)}$data${filler(after)}</body></html>"

    private fun PageCut.sizes(vararg pages: String): Pair<List<FilmInfo?>, List<Int>> {
        val read = ArrayList<Int>()
        val found = pages.map { p -> read(p) { read += it.length; FilmReader.read(it, "Spacer") } }
        return found to read
    }

    @Test fun laterPagesAreReadOnlyFromTheBeginning() {
        val cut = PageCut()
        cut.sizes(page(), page(), page())
        assertEquals(36_000, cut.limit)
        val (found, sizes) = cut.sizes(page())
        assertTrue("$sizes", sizes.single() <= 36_000)
        assertEquals(listOf("lato") to listOf("Ola Lis"), found[0]!!.let { it.tags.names to it.people.names })
    }

    @Test fun dataFurtherThanUsualIsStillFound() {
        val cut = PageCut()
        cut.sizes(page(), page(), page())
        val (found, sizes) = cut.sizes(page(before = 100_000))
        assertEquals(listOf("lato"), found[0]!!.tags.names)
        assertEquals(2, sizes.size)
        // Trzy takie strony i skracanie się wyłącza.
        cut.sizes(page(before = 100_000), page(before = 100_000))
        assertNull(cut.limit)
    }

    @Test fun dataAtTheEndTurnsCuttingOff() {
        val cut = PageCut()
        cut.sizes(page(before = 300_000), page(), page(), page())
        assertNull(cut.limit)
        assertNotNull(cut.read(page()) { FilmReader.read(it, "Spacer") })
    }

    @Test fun shortPagesAreAlwaysWhole() {
        val cut = PageCut()
        val short = page(after = 2_000)
        val (_, sizes) = cut.sizes(short, short, short, short)
        assertEquals(List(4) { short.length }, sizes)
        assertNull(cut.limit)
    }
}
