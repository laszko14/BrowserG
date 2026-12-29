package com.jhaiian.clint.browser.logs

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogPlayersTest {
    private val lines = mutableListOf<String>()
    private val players = LogPlayers { tab, text -> lines += LogLine.format(0, LogKind.PLAYER, tab, text, false) }

    private fun frame(grade: String, enc: String, played: Int = 60, more: String = "") = """{"frame":true,"grade":"$grade","enc":"$enc","appended":3145728,
        "buffers":[{"type":"video/mp4","codecs":"vp09.00.10.08 + mp4a.40.2","n":5,"bytes":3145728,"kinds":["mp4","?"]}],
        "lists":[{"from":"blob","kind":"hls","parts":467,"seconds":2238,"at":"http","key":"","heights":[]}],
        "blobs":{"hls":4,"script":1},"keys":[],"decrypt":{"n":0},"video":{"src":"blob","played":$played,"length":2238,"w":1920,"h":1080},
        "net":{"n":6,"bytes":3145728,"kinds":{"ts":{"n":6,"bytes":3145728}}}$more}"""

    private fun page(frames: String, more: String = "") = JSONObject("""{"tab":7,"load":1,"frames":[$frames]$more}""")

    @Test
    fun kazdaInformacjaRazAWynikNaKoncu() {
        repeat(5) { players.update(page(frame("B", "none", played = 20 + it)), "k1", "strona1") }
        assertEquals(3, lines.size)
        assertTrue(lines[0], lines[0].endsWith("strona1, ramka · odtwarzacz MSE: video/mp4 (vp09 + mp4a.40.2), dane: MP4"))
        assertTrue(lines[1], "lista HLS w pamięci strony, części: 467, 37 min 18 s, części pod adresem sieciowym, bez szyfrowania w opisie" in lines[1])
        assertTrue(lines[2], "wstępnie B: lista w pamięci strony" in lines[2])
        players.finishAll()
        assertEquals(4, lines.size)
        assertTrue(lines[3], "wynik B: lista w pamięci strony, części z sieci czytelne · szyfrowania części nie stwierdzono" in lines[3])
        assertTrue(lines[3], "sieć: TS 6 (3 MB), razem 3 MB · do odtwarzacza: 3 MB · w pamięci strony: lista HLS x4, skrypt x1" in lines[3])
        assertFalse(lines.any { "[adres]" in it || "[ukryte]" in it })
    }

    @Test
    fun odmowaSerweraToBrakDanychANieOcena() {
        players.update(page("", ""","final":true,"player":true,"errors":{"403":3}"""), "k1", "strona1")
        assertEquals(1, lines.size)
        assertTrue(lines[0], lines[0].endsWith("strona1 · wynik: brak danych diagnostycznych, film się nie zaczął · odmowy serwera: 403 x3"))
        assertFalse("szyfr" in lines[0])
    }

    @Test
    fun nierozpoznanyFormatNieJestSzyfrowaniem() {
        assertTrue("szyfrowanie nieustalone" in LogPlayersText.result(JSONObject(frame("E", "unknown")), JSONObject()))
        assertFalse("potwierdzone" in LogPlayersText.result(JSONObject(frame("E", "unknown")), JSONObject()))
        assertTrue("szyfrowanie potwierdzone (strona sama odszyfrowuje dane)" in LogPlayersText.result(JSONObject(frame("E", "page")), JSONObject()))
    }

    @Test
    fun przelotneStronyNieZasmiecajaAZapisBezStronPodpowiada() {
        players.update(page("", ""","final":true,"quiet":true"""), "k1", "strona1")
        assertEquals(0, lines.size)
        players.finishAll()
        assertTrue(lines.single(), "nie zbadano żadnej strony" in lines.single())
    }

    @Test
    fun podsumowanieMaCzescOdtwarzaczeStron() {
        players.update(page(frame("B", "none"), ""","final":true"""), "k1", "strona1")
        val summary = LogSummary.of(lines)
        val at = summary.indexOf("Odtwarzacze stron:")
        assertTrue(summary.toString(), at > 0)
        assertEquals("  1 x strona1, ramka · wynik B: lista w pamięci strony, części z sieci czytelne · szyfrowania części nie stwierdzono", summary[at + 1])
    }
}
