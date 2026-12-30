package com.jhaiian.clint.browser.webview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TabSwapGuardTest {
    private val page = "https://filmy.example.com/lista?p=2"
    private val film = "https://filmy.example.com/film/1"
    private val ad = "https://s.pemsrv.com/splash.php?idzone=1&x=a|b"

    private fun TabSwapGuard.stops(target: String, now: Long, touched: Boolean = false, direct: Boolean = false) =
        stopsNavigation(page, target, touched, direct, now)

    @Test
    fun `leakslove, dwa skrypty po jednym dotknieciu`() {
        val guard = TabSwapGuard(mutableSetOf())
        guard.onWindowRequested(1000)
        assertNull(guard.windowRejection(page, film, 1000))
        assertTrue(guard.stops("https://go.whitetrafsa.com/api/goToTheRoom?creativeId=Pop", 1010))
        guard.onWindowRequested(1020)
        assertEquals(TabSwapGuard.REPEATED_WINDOW, guard.windowRejection(page, film, 1020))
        assertTrue(guard.stops(ad, 1030))
    }

    @Test
    fun `taboodude, dotkniecie pustego miejsca i podmiana po sekundzie`() {
        val guard = TabSwapGuard(mutableSetOf())
        guard.onWindowRequested(1000)
        assertEquals(TabSwapGuard.PAGE_COPY, guard.windowRejection(page, "$page#gora", 1000))
        assertTrue(guard.stops(ad, 2050))
    }

    @Test
    fun `zwykle przejscia zostaja`() {
        val guard = TabSwapGuard(mutableSetOf())
        assertFalse(guard.stops(ad, 1000))
        guard.onWindowRequested(1000)
        assertFalse("ta sama strona", guard.stops("https://www.example.com/", 1500))
        assertFalse("inna aplikacja ma własne pytanie", guard.stops("market://details?id=x", 1500))
        guard.onTouch(2000)
        assertFalse("po czasie i nowym dotknięciu", guard.stops(ad, 6001))
    }

    @Test
    fun `po dotknieciu linku jego przekierowania przechodza`() {
        val guard = TabSwapGuard(mutableSetOf())
        guard.onTouch(900)
        guard.onWindowRequested(1000)
        guard.onTouch(1900)
        assertFalse(guard.stops("https://skrot.pl/a", 2000, touched = true))
        assertFalse(guard.stops("https://inna.pl/", 2100))
    }

    @Test
    fun `dotkniecie zuzyte na okno nie usprawiedliwia podmiany`() {
        val guard = TabSwapGuard(mutableSetOf())
        guard.onTouch(900)
        guard.onWindowRequested(1000)
        assertTrue(guard.stops(ad, 1500, touched = true))
    }

    @Test
    fun `uspiona karta konczy sztuczke po powrocie`() {
        val guard = TabSwapGuard(mutableSetOf())
        guard.onTouch(900)
        guard.onWindowRequested(1000)
        assertTrue(guard.stops(ad, 120_000))
    }

    @Test
    fun `przewijanie tuz po otwarciu okna nie przepuszcza reklamy`() {
        val guard = TabSwapGuard(mutableSetOf())
        guard.onWindowRequested(1000)
        guard.onTouch(1500)
        assertTrue(guard.stops(ad, 2000))
    }

    @Test
    fun `cofniecie i wpisany adres przechodza`() {
        val guard = TabSwapGuard(mutableSetOf())
        guard.onWindowRequested(1000)
        guard.onOwnNavigation()
        assertFalse(guard.stops("https://www.google.com/", 1500))
        guard.onWindowRequested(3000)
        assertFalse(guard.stops("https://inna.pl/", 3100, direct = true))
        assertFalse(guard.stops("https://inna.pl/przekierowanie", 3200))
    }

    @Test
    fun `rozne filmy i ten sam film pozniej otwieraja sie`() {
        val guard = TabSwapGuard(mutableSetOf())
        assertNull(guard.windowRejection(page, film, 1000))
        assertNull(guard.windowRejection(page, "https://filmy.example.com/film/2", 1100))
        assertNull(guard.windowRejection(page, film, 1200))
        assertNull(guard.windowRejection(page, film, 2300))
        assertNull(guard.windowRejection(null, film, 9000))
    }

    @Test
    fun `taboodude, pierwszy film wraca do karty, nastepny nie tworzy okna`() {
        val sites = mutableSetOf<String>()
        val guard = TabSwapGuard(sites)
        guard.onWindowRequested(1000)
        assertNull(guard.windowRejection(page, film, 1000))
        assertTrue(guard.stops(ad, 1010, touched = true))
        assertEquals(film, guard.onSwapStopped(page, 1010))
        guard.onOwnNavigation(film)
        assertTrue("druga próba przed pokazaniem filmu", guard.stops(ad, 1030))
        assertEquals(film, guard.onSwapStopped(page, 1030))
        guard.onArrived(film)
        assertFalse("po pokazaniu filmu karta działa zwyczajnie", guard.stops(ad, 1500))

        val other = TabSwapGuard(sites)
        val next = "https://filmy.example.com/film/2"
        other.onWindowRequested(9000)
        assertEquals(TabSwapGuard.SAME_TAB, other.windowRejection(page, next, 9000))
        assertTrue(other.isWaiting(next))
        assertTrue(other.stops(ad, 9010))
        assertEquals(next, other.onSwapStopped(page, 9010))
    }

    @Test
    fun `taboofox, po odrzuceniu okna strona sama przechodzi do filmu`() {
        val guard = TabSwapGuard(mutableSetOf("example.com"))
        guard.onWindowRequested(1000)
        assertEquals(TabSwapGuard.SAME_TAB, guard.windowRejection(page, film, 1000))
        assertFalse(guard.stops(film, 1005, touched = true))
        assertFalse("karta nie wczytuje go drugi raz", guard.isWaiting(film))
    }

    @Test
    fun `cofniecie w trakcie czekania porzuca film`() {
        val guard = TabSwapGuard(mutableSetOf("example.com"))
        guard.onWindowRequested(1000)
        guard.windowRejection(page, film, 1000)
        guard.onOwnNavigation()
        assertFalse(guard.isWaiting(film))
    }

    @Test
    fun `strona bez podmian i obce okna zostaja przy nowej karcie`() {
        val sites = mutableSetOf<String>()
        val guard = TabSwapGuard(sites)
        guard.onWindowRequested(1000)
        assertNull(guard.windowRejection(page, "https://logowanie.pl/", 1000))
        assertTrue(guard.stops(ad, 1010))
        assertNull(guard.onSwapStopped(page, 1010))
        assertTrue(sites.isEmpty())
        val known = TabSwapGuard(mutableSetOf("example.com"))
        assertNull(known.windowRejection(page, "https://logowanie.pl/", 3000))
    }

    @Test
    fun `spozniona podmiana nie zabiera ogladanego filmu`() {
        val guard = TabSwapGuard(mutableSetOf())
        guard.onWindowRequested(1000)
        guard.windowRejection(page, film, 1000)
        assertTrue(guard.stops(ad, 120_000))
        assertNull(guard.onSwapStopped(page, 120_000))
    }
}
