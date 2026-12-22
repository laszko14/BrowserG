package com.jhaiian.clint.mediacapture

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Reguły dla list filmów odczytanych z odpowiedzi strony. Bez zależności od Androida. */
internal object CapturedManifest {
    private val DRM_FORMAT = Regex("""KEYFORMAT="(com\.apple\.streamingkeydelivery|com\.microsoft\.playready|com\.widevine|urn:uuid:)""", RegexOption.IGNORE_CASE)
    private val DRM_METHOD = Regex("""^#EXT-X-(SESSION-)?KEY:.*METHOD=SAMPLE-AES""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val DASH_PROTECTION = Regex("""<([\w.-]+:)?ContentProtection[\s/>]""")

    private val DASH_ROOT = Regex("""<([\w.-]+:)?MPD[\s>]""")

    /** Treść listy z wiadomości rozszerzenia. Brak listy przychodzi stamtąd jako tekst „null”, a takie żądanie to zwykły plik. */
    fun listOrNull(body: String): String? = body.takeIf { isHls(it) || DASH_ROOT.containsMatchIn(it) }

    fun isHls(text: String): Boolean = text.trimStart('\uFEFF', ' ', '\t', '\r', '\n').startsWith("#EXTM3U")

    /** DRM. Zwykłe szyfrowanie HLS (AES-128 z kluczem pod adresem w liście) nim nie jest: odtwarzacz radzi sobie z nim sam. */
    fun isProtected(text: String): Boolean =
        if (isHls(text)) DRM_FORMAT.containsMatchIn(text) || DRM_METHOD.containsMatchIn(text) else DASH_PROTECTION.containsMatchIn(text)

    private val BARE_AMPERSAND = Regex("""&(?!(?:#\d{1,7}|#x[0-9a-fA-F]{1,6}|[A-Za-z][A-Za-z0-9]{1,9});)""")

    /** Lista DASH do odczytu: bez znaków przed początkiem i z poprawionym „&” w adresach. Odtwarzacze to wybaczają, a parser Androida nie. */
    fun readableXml(text: String): String = text.substring(text.indexOf('<').coerceAtLeast(0)).replace(BARE_AMPERSAND, "&amp;")

    /** Opis nieczytelnej listy do logu: same liczby, bez treści. */
    fun shapeOf(text: String): String =
        "${text.length} znaków, ${text.count { it == '\n' } + 1} wierszy, " + if (Regex("</([\\w.-]+:)?MPD>\\s*$").containsMatchIn(text)) "cała" else "ucięta"

    /** Zapisana lista zastąpi pobraną na nowo, tylko jeśli się nie starzeje: lista główna albo cały film. */
    fun staysValid(text: String): Boolean = "#EXT-X-ENDLIST" in text || "#EXT-X-STREAM-INF" in text
}

/** Parametry dopisywane przez stronę do adresów kawałków filmu. */
internal object SegmentQuery {
    fun folder(url: String): String = url.substringBefore('#').substringBefore('?').substringBeforeLast('/') + "/"

    /** Adres z brakującymi parametrami z [query] albo null, gdy niczego nie brakuje. */
    fun complete(url: String, query: String?): String? {
        if (query.isNullOrEmpty()) return null
        val target = url.toHttpUrlOrNull() ?: return null
        val missing = query.split('&').filter { it.isNotEmpty() }
            .filter { part -> "http://x/?${part.substringBefore('=')}".toHttpUrlOrNull()?.queryParameterNames?.none { it in target.queryParameterNames } == true }
        if (missing.isEmpty()) return null
        val joined = listOfNotNull(target.encodedQuery?.takeIf { it.isNotEmpty() }).plus(missing).joinToString("&")
        return target.newBuilder().encodedQuery(joined).build().toString()
    }
}
