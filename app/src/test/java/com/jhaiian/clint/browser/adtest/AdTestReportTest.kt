package com.jhaiian.clint.browser.adtest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdTestReportTest {
    private val page = "filmy.example.com"

    private fun report(
        windows: List<WindowEvent> = emptyList(),
        notes: List<PageNote> = emptyList(),
        moves: List<MoveEvent> = emptyList(),
        traffic: List<HostTraffic> = emptyList(),
        addonsFirst: Boolean = false
    ) = AdTestReport(AdTestData(page, 0, 65_000, windows, moves, notes, traffic, addonsFirst = addonsFirst))

    private fun tap(at: Long, layer: String = "", link: String = "", frame: String = "") =
        PageNote("tap", at, frame = frame, element = "div", layer = layer, share = if (layer.isEmpty()) 0 else 100, link = link)

    private fun open(at: Long, host: String, touch: Boolean = true, refused: Boolean = false, scripts: List<String> = listOf("cdn.popads.net/pop.js", page)) =
        PageNote("open", at, host = host, scripts = scripts, how = "window.open", touch = touch, refused = refused)

    private fun cause(window: WindowEvent, vararg notes: PageNote) = report(listOf(window), notes.toList()).findings.single().cause

    @Test
    fun `powod otwarcia okna`() {
        val window = { touch: Boolean -> WindowEvent(5000, "losowe.xyz", touch) }
        assertEquals(AdTestReport.Cause.ALONE, cause(window(false), open(4990, "losowe.xyz", touch = false)))
        assertEquals(AdTestReport.Cause.COVER, cause(window(true), tap(4900, layer = "div#nakladka"), open(4990, "losowe.xyz")))
        assertEquals(AdTestReport.Cause.STOLEN_TAP, cause(window(true), tap(4900), open(4990, "losowe.xyz")))
        assertEquals(AdTestReport.Cause.STOLEN_LINK, cause(window(true), tap(4900, link = page), open(4990, "losowe.xyz")))
        assertEquals(AdTestReport.Cause.LINK, cause(window(true), tap(4900, link = "www.losowe.xyz")))
        assertEquals(AdTestReport.Cause.UNKNOWN, cause(window(true)))
        // Dawne dotknięcie nie tłumaczy okna.
        assertEquals(AdTestReport.Cause.UNKNOWN, cause(window(true), tap(500)))
    }

    @Test
    fun `przewijanie nie jest dotknieciem`() {
        val result = cause(WindowEvent(5000, "losowe.xyz", true), tap(4900, layer = "div#a"), PageNote("scroll", 4900), open(4990, "losowe.xyz"))
        assertEquals(AdTestReport.Cause.STOLEN_TAP, result)
    }

    @Test
    fun `jedno wywolanie nalezy do jednego okna`() {
        val windows = listOf(WindowEvent(5000, "a.xyz", true), WindowEvent(5200, "a.xyz", true))
        val first = open(4990, "a.xyz")
        val second = open(5190, "a.xyz")
        val findings = report(windows, listOf(first, second)).findings
        assertEquals(listOf(first, second), findings.map { it.open })
    }

    @Test
    fun `okno zatrzymane przez dodatek nie znika z raportu`() {
        val result = report(notes = listOf(open(4990, "a.xyz", refused = true)))
        assertEquals(1, result.stoppedEarly.size)
        assertTrue(result.summary().first().contains("Próby otwarcia okna: 1. Otwarte: 0, zatrzymane: 1."))
    }

    @Test
    fun `reguly wskazuja winny skrypt i nakladke`() {
        val window = WindowEvent(5000, "losowe.xyz", true).apply { fate = WindowFate.OPENED_FOR_ADDONS }
        val result = report(
            listOf(window),
            listOf(tap(4900, layer = "div#nakladka"), open(4990, "losowe.xyz", scripts = listOf("ajax.googleapis.com/jquery.js", "cdn.popads.net/pop.js"))),
            traffic = listOf(HostTraffic("s.magsrv.com", 4, 0, false, false, listOf("script")), HostTraffic("ad.doubleclick.net", 3, 3, true, false, listOf("image"))),
            addonsFirst = true
        )
        val advice = result.advice()
        assertTrue(advice.first().contains("Pozwól rozszerzeniom"))
        assertEquals(listOf("*\$popup,3p,domain=example.com", "||cdn.popads.net^", "||magsrv.com^", "example.com##div#nakladka"), advice.filter { it.startsWith("    ") }.map { it.trim() })
    }

    @Test
    fun `zwykly link nie daje rad`() {
        val window = WindowEvent(5000, "inna.pl", true).apply { fate = WindowFate.ACCEPTED }
        assertTrue(report(listOf(window), listOf(tap(4900, link = "inna.pl"))).advice().isEmpty())
    }

    @Test
    fun `film z linku i podmiana karty to nie zwykly link`() {
        // Układ z leakslove.com: jedno dotknięcie, dwa skrypty, dwa okna i dwie podmiany.
        val windows = listOf(WindowEvent(7000, page, true), WindowEvent(7100, page, true).apply { fate = WindowFate.BLOCKED; blockReason = "REPEATED_WINDOW" })
        val moves = listOf(MoveEvent(7050, "go.whitetrafsa.com", false).apply { fate = MoveFate.STOPPED }, MoveEvent(7150, "s.smartfloralab.com", false).apply { fate = MoveFate.LOADED })
        val result = report(windows, listOf(tap(6900, link = page), open(6990, page, scripts = listOf(page)), open(7090, page, scripts = listOf(page))), moves)
        assertEquals(listOf(AdTestReport.Cause.SWAP, AdTestReport.Cause.SWAP), result.findings.map { it.cause })
        val text = result.text(emptyList())
        assertTrue(text.contains("Próby podmiany karty na reklamę: 2, udane: 1."))
        assertTrue(text.contains("Sieci reklamowe: Stripchat, ExoClick."))
        assertTrue(text.contains("drugie takie samo okno"))
        assertTrue(text.contains("zatrzymane przez przeglądarkę"))
    }

    @Test
    fun `zdarzenia w oknie nie mieszaja sie z karta`() {
        val windows = listOf(WindowEvent(5000, page, true), WindowEvent(9000, page, true, source = 1))
        val inWindow = PageNote("tap", 8900, element = "a", link = page, source = 1)
        val notes = listOf(tap(4900, link = page), inWindow, PageNote("open", 8990, host = page, scripts = listOf(page), how = "window.open", touch = true, source = 1))
        val result = report(windows, notes, listOf(MoveEvent(9100, "s.pemsrv.com", true, source = 1).apply { fate = MoveFate.STOPPED }))
        assertEquals(listOf(AdTestReport.Cause.LINK, AdTestReport.Cause.SWAP), result.findings.map { it.cause })
        assertEquals(inWindow, result.findings[1].tap)
        val text = result.text(emptyList())
        assertTrue(text.contains("2. 0:09  otwarte bez pytania, bo to ta sama strona, otworzyło je okno 1"))
        assertTrue(text.contains("przejście na s.pemsrv.com (ExoClick), w oknie 1, po dotknięciu, tuż po otwarciu okna: podmiana na reklamę; zatrzymane przez przeglądarkę"))
    }

    @Test
    fun `tresc raportu`() {
        val window = WindowEvent(12_000, "losowe.xyz", true).apply {
            fate = WindowFate.OPENED_FOR_ADDONS
            closedByAddonAt = 15_000
            route += "syndication.exoclick.com"
        }
        val blocked = WindowEvent(20_000, "", false).apply { fate = WindowFate.BLOCKED; blockReason = "NO_USER_GESTURE" }
        val text = report(
            listOf(window, blocked),
            listOf(
                tap(11_900, layer = "div#nakladka"), open(11_990, "losowe.xyz"),
                PageNote("ad", 3000, host = "a.magsrv.com", kind = "frame", place = "bottom", element = "iframe", width = 300, height = 100),
                PageNote("hook", 1000, scripts = listOf("cdn.popads.net/pop.js"), how = "click")
            ),
            listOf(MoveEvent(12_500, "podmiana.xyz", false), MoveEvent(30_000, "", true, app = "market"))
        ).text(listOf("nagłówek"))
        assertTrue(text.contains("1. 0:12  otwarte bez pytania, zamknięte przez dodatek o 0:15"))
        assertTrue(text.contains("Dokąd: losowe.xyz -> syndication.exoclick.com (ExoClick)"))
        assertTrue(text.contains("Kto: cdn.popads.net/pop.js (PopAds) <- kod wpisany w samą stronę"))
        assertTrue(text.contains("2. 0:20  zablokowane przez przeglądarkę (strona nie czekała na dotknięcie)"))
        assertTrue(text.contains("tuż po otwarciu okna: podmiana na reklamę"))
        assertTrue(text.contains("ramka z a.magsrv.com (ExoClick), 300x100, przyklejone na dole"))
    }

    @Test
    fun `rozpoznawanie sieci`() {
        assertEquals("ExoClick", AdNetworks.of("a.b.magsrv.com")?.name)
        assertEquals(null, AdNetworks.of("notmagsrv.com"))
        assertTrue(AdNetworks.sameSite("www.example.co.uk", "cdn.example.co.uk"))
        assertFalse(AdNetworks.sameSite("a.co.uk", "b.co.uk"))
        assertFalse(AdNetworks.of("mc.yandex.ru")!!.kind.ad)
    }
}
