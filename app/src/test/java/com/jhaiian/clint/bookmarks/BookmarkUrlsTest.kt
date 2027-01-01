package com.jhaiian.clint.bookmarks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookmarkUrlsTest {
    @Test
    fun keepsCorrectAddress() = assertEquals("https://a.pl/x?y=1#z", normalizeBookmarkInput(" https://a.pl/x?y=1#z\n"))

    @Test
    fun addsMissingScheme() = assertEquals("https://a.pl/x", normalizeBookmarkInput("a.pl/x"))

    @Test
    fun lowersScheme() = assertEquals("http://a.pl", normalizeBookmarkInput("HTTP://a.pl"))

    @Test
    fun encodesCharactersThePanelCannotOpen() = assertEquals("https://a.pl/x?y=1%7C2", normalizeBookmarkInput("https://a.pl/x?y=1|2"))

    @Test
    fun rejectsWhatIsNotAPage() {
        for (text in listOf("", "  ", "dwa słowa", "ftp://a.pl", "https://")) assertNull(text, normalizeBookmarkInput(text))
    }
}
