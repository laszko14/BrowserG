package com.jhaiian.clint.mediacapture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.xml.parsers.DocumentBuilderFactory

class ReadableXmlTest {
    private fun url(text: String): String = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(CapturedManifest.readableXml(text).byteInputStream()).getElementsByTagName("BaseURL").item(0).textContent

    @Test fun listaZeZnakamiPrzedPoczatkiemIAdresemZParametrami() {
        val broken = "\uFEFF\n <?xml version=\"1.0\"?><MPD><BaseURL>https://example.com/v?a=1&b=2&amp;c=3&#38;d=4</BaseURL></MPD>"
        assertEquals("https://example.com/v?a=1&b=2&c=3&d=4", url(broken))
    }

    @Test fun opisListyNieMaTresci() {
        assertTrue(CapturedManifest.shapeOf("<MPD>\n</MPD>\n").endsWith("cała"))
        assertTrue(CapturedManifest.shapeOf("<MPD><Per").endsWith("ucięta"))
    }
}
