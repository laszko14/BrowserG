package com.jhaiian.clint.browser.videosearch

import org.junit.Assert.assertEquals
import org.junit.Test

class DurationReaderTest {
    private val title = "Spacer nad jeziorem"
    private fun page(head: String, name: String = "$title - Serwis") = "<html><head><title>$name</title>$head</head><body>Czas 45:10</body></html>"
    private fun ld(json: String) = "<script type=\"application/ld+json\">\n$json</script>"

    @Test fun readsKnownFieldsInOrder() {
        assertEquals(750, DurationReader.read(page(ld("{\"@type\":\"VideoObject\",\"name\":\"$title\",\"duration\": \"PT12M30S\"}")), title))
        assertEquals(3725, DurationReader.read(page("<meta content='PT1H2M5S' itemprop='duration'>"), title))
        assertEquals(615, DurationReader.read(page("<meta property=\"og:video:duration\" content=\"615\"/>"), title))
        assertEquals(615, DurationReader.read(page("<META name=video:duration content=615.4>"), title))
        // Zerowa długość w JSON-LD nie zasłania prawdziwej.
        assertEquals(615, DurationReader.read(page(ld("{\"@type\":\"VideoObject\",\"duration\":\"PT0S\"}") + "<meta property=\"video:duration\" content=\"615\">"), title))
    }

    @Test fun doesNotGuess() {
        // Sam czas w tekście, długość spoza opisu filmu i kilka różnych długości (polecane) nic nie znaczą.
        assertEquals(0, DurationReader.read(page(""), title))
        assertEquals(0, DurationReader.read(page(ld("{\"@type\":\"Recipe\",\"duration\":\"PT12M\"}")), title))
        assertEquals(0, DurationReader.read(page(ld("[{\"@type\":\"VideoObject\",\"duration\":\"PT12M\"},{\"@type\":\"VideoObject\",\"duration\":\"PT9M\"}]")), title))
        // Kilka długości w danych, ale jedna w og: ta należy do strony.
        assertEquals(720, DurationReader.read(page("<i itemprop=duration content=PT1M><i itemprop=duration content=PT2M><meta property=\"og:video:duration\" content=\"720\">"), title))
    }

    @Test fun otherPageIsRejected() {
        val head = "<meta property=\"video:duration\" content=\"615\">"
        assertEquals(0, DurationReader.read(page(head, "Zaloguj się"), title))
        assertEquals(615, DurationReader.read(page("$head<meta property=\"og:title\" content=\"Spacer nad jeziorem &amp; molo\">", "Serwis"), title))
        assertEquals(750, DurationReader.read(page(ld("{\"@type\":\"VideoObject\",\"name\":\"\\u0141\\u00f3d\\u017a nocą\",\"duration\":\"PT12M30S\"}"), "x"), "Łódź nocą"))
    }

    @Test fun secondsFormats() {
        assertEquals(listOf(90, 90, 90, 3661, 90, 0, 0, 0, 0), listOf("PT90S", "PT1M30S", "90", "1:01:01", "T1M30S", "", "PT", "abc", "999999").map { DurationReader.seconds(it) })
    }
}
