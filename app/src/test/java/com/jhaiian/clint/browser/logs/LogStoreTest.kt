package com.jhaiian.clint.browser.logs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LogStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun line(at: Long, kind: LogKind, text: String, problem: Boolean = false) = LogLine.format(at, kind, "k1", text, problem)
    private fun store(dir: File) = LogStore(dir, partBytes = 1000, maxParts = 3, keptBytes = 2000)
    private fun LogStore.write(at: Long, kind: LogKind, text: String) = add(line(at, kind, text), kind.kept)

    @Test
    fun limitUsuwaNajstarszeZwykleWpisyAleNieWazne() {
        val dir = folder.newFolder("a")
        val store = store(dir)
        store.write(0, LogKind.STALL, "stare zacięcie")
        repeat(300) { store.write(it + 1L, LogKind.ACTION, "wpis numer $it") }
        val target = File(folder.root, "wynik.txt")
        store.merge(listOf("naglowek"), target)
        val text = target.readText()
        assertTrue(text.startsWith("naglowek\nLimit pliku"))
        assertTrue("stare zacięcie" in text)
        assertTrue("wpis numer 299" in text)
        assertFalse("wpis numer 5\n" in text)
        assertTrue(dir.listFiles()!!.filter { it.name.startsWith("czesc-") }.sumOf { it.length() } <= 3200)
    }

    @Test
    fun wpisySaPoKoleiMimoDwochPlikow() {
        val store = store(folder.newFolder("b"))
        store.write(10, LogKind.ACTION, "pierwszy")
        store.write(20, LogKind.ERROR, "drugi")
        store.write(30, LogKind.ACTION, "trzeci")
        store.write(100 * 60_000L, LogKind.MARK, "czwarty")
        val target = File(folder.root, "wynik.txt")
        store.merge(emptyList(), target)
        val order = target.readLines().mapNotNull { LogLine.parse(it)?.text }
        assertEquals(listOf("pierwszy", "drugi", "trzeci", "czwarty"), order)
    }

    @Test
    fun poAwariiZapisIdzieDalejWTymSamymMiejscu() {
        val dir = folder.newFolder("c")
        store(dir).apply { write(1, LogKind.ACTION, "przed"); flush() }
        File(dir, "czesc-1.log").appendText("00:00.0")
        val target = File(folder.root, "wynik.txt")
        store(dir).apply {
            write(2, LogKind.CRASH, "nowy proces")
            merge(emptyList(), target)
        }
        assertEquals(listOf("przed", "nowy proces"), target.readLines().mapNotNull { LogLine.parse(it)?.text })
    }

    @Test
    fun podsumowanieLiczyProblemyIPowtorzenia() {
        val lines = listOf(
            line(1, LogKind.STALL, "800 ms, 9 z 12 próbek · A.a:1 < B.b:2", true),
            line(2, LogKind.STALL, "300 ms, 4 z 5 próbek · A.a:1 < B.b:2"),
            line(3, LogKind.ERROR, "most: IOException", true),
            line(4, LogKind.ERROR, "most: IOException, 7 razy", true),
            line(5, LogKind.ACTION, "przewijanie")
        )
        val summary = LogSummary.of(lines)
        assertEquals("Problemów: 3 (BLAD 2, ZACIECIE 1)", summary[1])
        assertTrue("  2 x A.a:1 < B.b:2" in summary)
        assertTrue("  8 x most: IOException" in summary)
        assertEquals("Wpisów: 5", summary.last())
    }
}
