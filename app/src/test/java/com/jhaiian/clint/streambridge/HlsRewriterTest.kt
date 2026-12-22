package com.jhaiian.clint.streambridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsRewriterTest {
    private val seen = mutableListOf<Triple<String, BridgeKind, String>>()
    private fun rewrite(text: String, base: String = "https://cdn.example/v/film/master.m3u8?t=1") =
        HlsRewriter.rewrite(text, base) { url, kind, ext -> seen += Triple(url, kind, ext); "L${seen.size}" }

    @Test fun masterPlaylist() {
        val out = rewrite(
            "#EXTM3U\r\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",URI=\"audio/pl.m3u8\"\r\n" +
                "#EXT-X-STREAM-INF:BANDWIDTH=1,AUDIO=\"a\"\r\n720/index.m3u8?k=2\r\n#EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=1,URI=\"/i.m3u8\"\r\n"
        )
        assertEquals(
            "#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",URI=\"L1\"\n#EXT-X-STREAM-INF:BANDWIDTH=1,AUDIO=\"a\"\nL2\n" +
                "#EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=1,URI=\"L3\"\n", out
        )
        assertEquals(listOf("https://cdn.example/v/film/audio/pl.m3u8", "https://cdn.example/v/film/720/index.m3u8?k=2", "https://cdn.example/i.m3u8"), seen.map { it.first })
        assertTrue(seen.all { it.second == BridgeKind.PLAYLIST && it.third == "m3u8" })
    }

    @Test fun mediaPlaylistKeepsTagsAndKeys() {
        val out = rewrite(
            "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"https://keys.example/k?id=1\",IV=0x1\n#EXTINF:4,\n//other.example/a.jpg\n#EXTINF:4,\nb.ts\n#EXT-X-ENDLIST"
        )
        assertEquals("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"L1\",IV=0x1\n#EXTINF:4,\nL2\n#EXTINF:4,\nL3\n#EXT-X-ENDLIST", out)
        assertEquals("https://other.example/a.jpg", seen[1].first)
        assertEquals(listOf("ts", "ts"), seen.drop(1).map { it.third })
        assertTrue(seen.all { it.second == BridgeKind.PART })
    }

    @Test fun maskedFragmentsGetFragmentExtension() {
        rewrite("#EXTM3U\n#EXT-X-MAP:URI=\"init.png\"\n#EXTINF:4,\nseg.png")
        assertEquals(listOf("m4s", "m4s"), seen.map { it.third })
    }

    @Test fun otherSchemesStay() {
        val line = "#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://abc\",KEYFORMAT=\"x\"\n#EXT-X-KEY:METHOD=AES-128,URI=\"data:text/plain;base64,AA==\""
        assertEquals("#EXTM3U\n$line", rewrite("#EXTM3U\n$line"))
        assertTrue(seen.isEmpty())
    }

    @Test fun recognisesPlaylist() {
        assertTrue(HlsRewriter.isPlaylist("\uFEFF\n#EXTM3U\n"))
        assertFalse(HlsRewriter.isPlaylist("<html>"))
    }
}
