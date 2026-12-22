package com.jhaiian.clint.browser.logs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogLineTest {
    @Test
    fun wpisDaSieOdczytacZPowrotem() {
        val line = LogLine.format(6_123_045, LogKind.STALL, null, "612 ms · TabDatabase.write:10 < MainActivity.onStop:790", problem = true)
        assertEquals("102:03.045 ! ZACIECIE   -    612 ms · TabDatabase.write:10 < MainActivity.onStop:790", line)
        assertEquals(6_123_045L, LogLine.timeOf(line))
        val parts = LogLine.parse(line)!!
        assertTrue(parts.problem)
        assertEquals("ZACIECIE", parts.kind)
        assertEquals("-", parts.tab)
        assertEquals("612 ms · TabDatabase.write:10 < MainActivity.onStop:790", parts.text)
    }

    @Test
    fun wieloliniowyTekstZostajeJednaLinia() {
        val line = LogLine.format(5, LogKind.ACTION, "k1", "a\nb\r\nc", problem = false)
        assertFalse('\n' in line)
        assertEquals("a b c", LogLine.parse(line)!!.text)
    }

    @Test
    fun adresyITokenyZnikaja() {
        val secrets = listOf(
            "https://example.com/film?token=abc123", "blob:https://strona.pl/uuid", "www.przyklad.pl", "cdn-12.serwer.net/plik.m3u8?x=1",
            "jan.kowalski@poczta.pl", "192.168.1.20:8080/a", "Cookie: sid=tajne; b=2", "authorization=Bearer abc", "a81bc81bdead4e5dabff90865d1e13b1ee"
        )
        val leaked = Regex("example|strona\\.pl|przyklad|serwer|kowalski|192\\.168|tajne|Bearer|a81bc81b")
        secrets.forEach { assertFalse(LogCleaner.clean("przed $it"), leaked.containsMatchIn(LogCleaner.clean("przed $it"))) }
    }

    @Test
    fun nazwyKoduILiczbyZostaja() {
        listOf(
            "most MpvG: SocketTimeoutException < IOException w StreamBridgeServer.fetch:210",
            "java.net.SocketException w ClintWebView\$progressDelegate\$1.onPageStart:1155",
            "strona1: NS_ERROR_CONNECTION_REFUSED, 2 razy; wszystkich 41, przerwane 3",
            "dekoder sprzętowy (android hardware video decoder c2.qti.avc.decoder)",
            "2001 ms ruchu: 231 klatek co 8.3 ms, spóźnione 9 (3%), najdłuższa przerwa 48 ms"
        ).forEach { assertEquals(it, LogCleaner.clean(it)) }
    }

    @Test
    fun oznaczeniaSaStaleIOdPoczatkuPoWyczyszczeniu() {
        val names = LogAliases("strona")
        assertEquals("strona1", names.of("a"))
        assertEquals("strona2", names.of("b"))
        assertEquals("strona1", names.of("a"))
        names.clear()
        assertEquals("strona1", names.of("b"))
    }
}
