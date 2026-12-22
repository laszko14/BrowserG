package com.jhaiian.clint.mediacapture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CapturedManifestTest {
    @Test fun plainKeyIsNotDrm() {
        assertFalse(CapturedManifest.isProtected("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"k\",KEYFORMAT=\"identity\"\n#EXTINF:4,\na.ts"))
        assertFalse(CapturedManifest.isProtected("<?xml version=\"1.0\"?><MPD><Period/></MPD>"))
    }

    @Test fun drmIsRecognised() {
        assertTrue(CapturedManifest.isProtected("#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://1\"\n"))
        assertTrue(CapturedManifest.isProtected("#EXTM3U\n#EXT-X-SESSION-KEY:METHOD=SAMPLE-AES-CTR,URI=\"x\",KEYFORMAT=\"urn:uuid:edef8ba9\"\n"))
        assertTrue(CapturedManifest.isProtected("<MPD><cenc:ContentProtection schemeIdUri=\"x\"/></MPD>"))
    }

    /** Zwykły plik wideo przychodzi bez listy, a brak pola dociera jako „null”. */
    @Test fun missingListIsNotAList() {
        for (text in listOf("null", "", "undefined", "<html></html>")) assertNull(CapturedManifest.listOrNull(text))
        for (text in listOf("#EXTM3U\n#EXTINF:4,\na.ts", "\uFEFF<?xml version=\"1.0\"?><MPD type=\"static\"></MPD>", "<x:MPD></x:MPD>")) assertEquals(text, CapturedManifest.listOrNull(text))
    }

    @Test fun livePlaylistIsNotKept() {
        assertFalse(CapturedManifest.staysValid("#EXTM3U\n#EXTINF:4,\na.ts"))
        assertTrue(CapturedManifest.staysValid("#EXTM3U\n#EXTINF:4,\na.ts\n#EXT-X-ENDLIST"))
        assertTrue(CapturedManifest.staysValid("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\na.m3u8"))
    }

    @Test fun pageQueryIsCompleted() {
        assertEquals("https://a.example/v/", SegmentQuery.folder("https://a.example/v/s1.ts?x=/1#y"))
        assertEquals("https://a.example/s.ts?n=1&token=a%2Fb", SegmentQuery.complete("https://a.example/s.ts?n=1", "n=7&token=a%2Fb"))
        assertEquals("https://a.example/s.ts?token=1", SegmentQuery.complete("https://a.example/s.ts", "token=1"))
        assertNull(SegmentQuery.complete("https://a.example/s.ts?token=2", "token=1"))
        assertNull(SegmentQuery.complete("https://a.example/s.ts", null))
    }
}
