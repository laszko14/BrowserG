package com.jhaiian.clint.streambridge

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.Socket
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamBridgeServerTest {
    private class Asked(val url: String, val range: String?, val large: Boolean)

    private val asked = CopyOnWriteArrayList<Asked>()
    private var server: StreamBridgeServer? = null
    private val film = ByteArray((StreamBridgeServer.CHUNK_BYTES * 2 + 12_345).toInt()) { (it * 31 + it / 257).toByte() }

    @After fun stop() { server?.close() }

    private fun start(root: String, hls: Boolean, hints: PageHints = PageHints.None, answer: (Asked) -> Upstream): StreamBridgeServer {
        val fetcher = UpstreamFetcher { url, range, large -> Asked(url, range, large).let { asked += it; answer(it) } }
        return StreamBridgeServer(BridgeSession("abc", root, hls, fetcher, hints)).also { server = it }
    }

    private fun ok(url: String, body: ByteArray, type: String = "video/mp2t", status: Int = 200, extra: Map<String, String> = emptyMap(), memory: Boolean = false) =
        Upstream(status, url, mapOf("content-type" to type, "content-length" to body.size.toString()) + extra, ByteArrayInputStream(body), memory)

    /** Serwer pliku z obsługą zakresów. */
    private fun ranged(request: Asked, wrap: (ByteArray) -> InputStream = { ByteArrayInputStream(it) }): Upstream {
        val (from, to) = request.range!!.removePrefix("bytes=").split('-')
        val start = from.toInt()
        val end = minOf(to.toIntOrNull() ?: Int.MAX_VALUE, film.size - 1)
        val part = film.copyOfRange(start, end + 1)
        return Upstream(206, request.url, mapOf("content-type" to "video/mp4", "content-length" to part.size.toString(), "content-range" to "bytes $start-$end/${film.size}"), wrap(part), true)
    }

    private fun get(url: String, range: String? = null, method: String = "GET"): HttpURLConnection =
        (URL(url).openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply { requestMethod = method; range?.let { setRequestProperty("Range", it) } }

    @Test fun playlistPartsAndRedirectsGoThroughBridge() {
        val s = start("https://a.example/m.m3u8", true) {
            when (it.url) {
                "https://a.example/m.m3u8" -> ok("https://cdn.example/x/m.m3u8", "#EXTM3U\n#EXTINF:4,\nseg.ts?token=secret\n".toByteArray(), "text/plain")
                "https://cdn.example/x/seg.ts?token=secret" -> ok(it.url, byteArrayOf(1, 2, 3))
                else -> ok(it.url, ByteArray(0), status = 404)
            }
        }
        assertTrue(s.works())
        val text = get(s.url).inputStream.reader().readText()
        assertFalse(text, "secret" in text || "cdn.example" in text)
        val part = text.lines()[2]
        assertTrue(part, part.startsWith("http://127.0.0.1:") && part.endsWith(".ts"))
        assertArrayEquals(byteArrayOf(1, 2, 3), get(part).inputStream.readBytes())
    }

    @Test fun wholeFileIsFetchedInPieces() {
        val s = start("https://a.example/f.mp4", false) { ranged(it) }
        val all = get(s.url)
        assertEquals(200, all.responseCode)
        assertEquals(film.size, all.contentLength)
        assertArrayEquals(film, all.inputStream.readBytes())
        assertEquals(3, asked.size)

        val tail = get(s.url, "bytes=5000000-")
        assertEquals(206, tail.responseCode)
        assertEquals("bytes 5000000-${film.size - 1}/${film.size}", tail.getHeaderField("Content-Range"))
        assertArrayEquals(film.copyOfRange(5_000_000, film.size), tail.inputStream.readBytes())

        val small = get(s.url, "bytes=10-19")
        assertEquals("bytes 10-19/${film.size}", small.getHeaderField("Content-Range"))
        assertArrayEquals(film.copyOfRange(10, 20), small.inputStream.readBytes())
        assertEquals(film.size, get(s.url, method = "HEAD").contentLength)
    }

    @Test fun brokenConnectionIsResumed() {
        var broken = false
        val s = start("https://a.example/f.mp4", false) { request ->
            ranged(request) { part ->
                if (broken) ByteArrayInputStream(part) else {
                    broken = true
                    object : InputStream() {
                        private val inner = ByteArrayInputStream(part, 0, 1000)
                        override fun read(): Int = inner.read().also { if (it < 0) throw IOException("cut") }
                        override fun read(b: ByteArray, off: Int, len: Int): Int = inner.read(b, off, len).also { if (it < 0) throw IOException("cut") }
                    }
                }
            }
        }
        assertArrayEquals(film, get(s.url).inputStream.readBytes())
        assertEquals("bytes=1000-${1000 + StreamBridgeServer.CHUNK_BYTES - 1}", asked[1].range)
    }

    @Test fun serverWithoutRangesUsesStreamingClient() {
        val s = start("https://a.example/f.mp4", false) { ok(it.url, film, "video/mp4", extra = if (it.large) emptyMap() else mapOf("content-length" to "99000000"), memory = !it.large) }
        assertArrayEquals(film, get(s.url).inputStream.readBytes())
        assertEquals(listOf(false, true), asked.map { it.large })
    }

    @Test fun refusalIsPassedOn() {
        val s = start("https://a.example/f.mp4", false) { ok(it.url, ByteArray(0), status = 403) }
        assertFalse(s.works())
        assertEquals(403, get(s.url).responseCode)
    }

    @Test fun htmlInsteadOfFilmDoesNotWork() {
        assertFalse(start("https://a.example/f.mp4", false) { ok(it.url, "<html>".toByteArray(), "text/html") }.works())
        server?.close()
        assertFalse(start("https://a.example/m.m3u8", true) { ok(it.url, "<html>".toByteArray(), "text/html") }.works())
    }

    @Test fun unreachableServerGivesError() {
        val s = start("https://a.example/m.m3u8", true) { throw IOException("down") }
        assertFalse(s.works())
        assertEquals(502, get(s.url).responseCode)
    }

    @Test fun playlistFromPageReplacesRefusedOne() {
        val hints = object : PageHints { override fun playlist(url: String) = "#EXTM3U\n#EXTINF:4,\nseg.ts\n#EXT-X-ENDLIST" }
        val s = start("https://a.example/x/once.m3u8", true, hints) {
            if (it.url == "https://a.example/x/seg.ts") ok(it.url, byteArrayOf(9)) else ok(it.url, ByteArray(0), status = 403)
        }
        assertTrue(s.works())
        val part = get(s.url).inputStream.reader().readText().lines()[2]
        assertArrayEquals(byteArrayOf(9), get(part).inputStream.readBytes())
    }

    @Test fun missingPageQueryIsAddedToParts() {
        val hints = object : PageHints { override fun segmentAddress(url: String) = "$url?token=1" }
        val s = start("https://a.example/m.m3u8", true, hints) {
            when {
                it.url.endsWith("m3u8") -> ok(it.url, "#EXTM3U\n#EXTINF:4,\na.ts\n#EXTINF:4,\nb.ts".toByteArray())
                it.url.endsWith("?token=1") -> ok(it.url, byteArrayOf(5))
                else -> ok(it.url, ByteArray(0), status = 403)
            }
        }
        val lines = get(s.url).inputStream.reader().readText().lines()
        assertArrayEquals(byteArrayOf(5), get(lines[2]).inputStream.readBytes())
        assertArrayEquals(byteArrayOf(5), get(lines[4]).inputStream.readBytes())
        assertEquals(listOf("a.ts", "a.ts?token=1", "b.ts?token=1"), asked.drop(1).map { it.url.substringAfterLast('/') })
    }

    @Test fun onlyKnownAddressesAreServed() {
        val s = start("https://a.example/f.mp4", false) { ranged(it) }
        assertEquals(404, get(s.url.replace("/abc/", "/abd/")).responseCode)
        assertEquals(404, get(s.url.replace("film.mp4", "7.ts")).responseCode)
        assertEquals(404, get(s.url.substringBefore("/abc/") + "/").responseCode)
        val port = URL(s.url).port
        Socket("127.0.0.1", port).use {
            it.getOutputStream().write("GET /abc/film.mp4 HTTP/1.1\r\nHost: evil.example:$port\r\n\r\n".toByteArray())
            assertTrue(it.getInputStream().bufferedReader().readLine().contains("400"))
        }
        assertTrue(asked.isEmpty())
    }

    @Test fun homeNetworkAddressesFromPlaylistAreNotFetched() {
        val session = BridgeSession("k", "https://a.example/m.m3u8", true, { _, _, _ -> throw IOException() })
        listOf("http://192.168.1.1/a.ts", "http://127.0.0.1/a.ts", "http://localhost/a.ts", "http://[::1]/a.ts", "http://10.0.0.2/a.ts").forEach {
            assertEquals(it, null, session.register(it, BridgeKind.PART, "ts"))
        }
        assertTrue(session.register("https://172.64.1.1/a.ts", BridgeKind.PART, "ts") != null)
        val home = BridgeSession("k", "http://192.168.1.5/m.m3u8", true, { _, _, _ -> throw IOException() })
        assertTrue(home.register("http://192.168.1.5/a.ts", BridgeKind.PART, "ts") != null)
    }
}
