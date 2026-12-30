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
        "lists":[{"from":"blob","kind":"hls","parts":467,"seconds":2238,"end":true,"at":"http","key":"","heights":[]}],
        "blobs":{"hls":4,"script":1},"keys":[],"decrypt":{"n":0},"video":{"src":"blob","played":$played,"length":2238,"w":1920,"h":1080},
        "net":{"n":6,"fromPage":6,"bytes":3145728,"kinds":{"ts":{"n":6,"bytes":3145728}}}$more}"""

    private fun page(frames: String, more: String = "") = JSONObject("""{"tab":7,"load":1,"frames":[$frames]$more}""")

    @Test
    fun kazdaInformacjaRazAWynikNaKoncu() {
        repeat(5) { players.update(page(frame("B", "none", played = 20 + it)), "k1", "strona1") }
        assertEquals(3, lines.size)
        assertTrue(lines[0], lines[0].endsWith("strona1, ramka · odtwarzacz MSE: video/mp4 (vp09 + mp4a.40.2), dane: MP4"))
        assertTrue(lines[1], "lista HLS w pamięci strony, części: 467, 37 min 18 s, kompletna, części pod adresem sieciowym, bez szyfrowania w opisie" in lines[1])
        assertTrue(lines[2], "wstępnie B: lista w pamięci strony" in lines[2])
        players.finishAll()
        assertEquals(4, lines.size)
        assertTrue(lines[3], "wynik B: lista w pamięci strony, części z sieci czytelne · szyfrowania części nie stwierdzono" in lines[3])
        assertTrue(lines[3], "sieć: TS 6 (3 MB), kod strony pobrał 6 z 6, razem 3 MB · do odtwarzacza: 3 MB · w pamięci strony: lista HLS x4, skrypt x1" in lines[3])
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
        val page = LogPlayersText.result(JSONObject(frame("E", "page")), JSONObject())
        assertTrue(page, "związek z filmem niepotwierdzony" in page && "szyfrowanie potwierdzone" !in page)
    }

    @Test
    fun przelotneStronyNieZasmiecajaAZapisBezStronPodpowiada() {
        players.update(page("", ""","final":true,"quiet":true"""), "k1", "strona1")
        assertEquals(0, lines.size)
        players.finishAll()
        assertTrue(lines.single(), "nie zbadano żadnej strony" in lines.single())
    }

    @Test
    fun listaJakosciWpisanaWGlownaMaOpisBezAdresow() {
        val lists = """"lists":[{"from":"data","kind":"hls","parts":467,"seconds":2238,"end":true,"at":"http","query":true,"hosts":1,"key":"AES-128","keyAt":"http","keys":1}]"""
        val line = LogPlayersText.steps(JSONObject("{$lists}")).single()
        assertEquals("lista HLS wpisana w listę główną, części: 467, 37 min 18 s, kompletna, części pod adresem sieciowym, adresy z parametrami, serwerów: 1, szyfrowanie AES-128, klucz pod adresem sieciowym", line)
    }

    @Test
    fun odpowiedziBezRozmiaruSaWidoczne() {
        val more = JSONObject("""{"grade":"E","enc":"unknown","net":{"n":3,"bytes":24576,"unsized":3,"fromPage":0,"kinds":{"?":{"n":3,"bytes":24576}}}}""")
        val text = LogPlayersText.result(more, JSONObject())
        assertTrue(text, "format nierozpoznany 3 (24 KB), nie widać ich wśród żądań okna strony (możliwy worker albo inny mechanizm), razem co najmniej 24 KB, bez podanego rozmiaru 3" in text)
    }

    @Test
    fun najdluzszyWynikMiesciSieWLogu() {
        val frame = JSONObject("""{"grade":"E","enc":"page","appended":90177536,"video":{"src":"blob","played":68,"length":2237,"w":3840,"h":2160},
            "blobs":{"hls":1,"script":1,"unknown":2},"decrypt":{"n":61,"bytes":92274688,"name":"AES-CBC"},
            "net":{"n":61,"bytes":499712,"unsized":61,"fromPage":0,"ranges":61,"media":1,"kinds":{"?":{"n":61,"bytes":499712}}}}""")
        val text = "strona1, ramka · " + LogPlayersText.result(frame, JSONObject("""{"errors":{"403":7,"404":1}}"""))
        assertTrue("${text.length}: $text", text.length < 700)
        assertEquals(text, LogCleaner.clean(text))
        assertTrue(text, "szyfrowanie potwierdzone" !in text && "odmowy serwera: 403 x7" in text)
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
