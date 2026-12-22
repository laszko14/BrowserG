package com.jhaiian.clint.streambridge

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal enum class BridgeKind {
    /** Lista HLS: adresy w środku są zamieniane na adresy mostu. */
    PLAYLIST,

    /** Kawałek filmu, klucz lub napisy: przekazywane bez zmian. */
    PART,

    /** Cały film w jednym pliku: pobierany po trochu, w miarę oglądania. */
    FILE
}

/** Zamiana adresów w liście HLS. Bez zależności od Androida. */
internal object HlsRewriter {
    private val URI_ATTRIBUTE = Regex("""([:,]\s*URI=")([^"]*)(")""")
    private val PLAYLIST_TAGS = listOf("#EXT-X-MEDIA:", "#EXT-X-I-FRAME-STREAM-INF:", "#EXT-X-RENDITION-REPORT:")
    private val PART_EXTENSIONS = setOf(
        "ts", "m2ts", "mts", "m4s", "mp4", "m4v", "m4a", "cmfv", "cmfa", "aac", "ac3", "ec3", "mp3", "vtt", "webvtt"
    )

    fun isPlaylist(text: String): Boolean = text.trimStart('\uFEFF', ' ', '\t', '\r', '\n').startsWith("#EXTM3U")

    /** [localUrl] zwraca adres mostu dla pełnego adresu, rodzaju i rozszerzenia albo null, gdy adres ma zostać bez zmian. */
    fun rewrite(text: String, baseUrl: String, localUrl: (String, BridgeKind, String) -> String?): String {
        val base = baseUrl.toHttpUrlOrNull() ?: return text
        val fragmented = "#EXT-X-MAP" in text
        var variantNext = false

        fun replace(link: String, kind: BridgeKind): String {
            val target = base.resolve(link.trim()) ?: return link
            return localUrl(target.toString(), kind, extension(target.pathSegments.last(), kind, fragmented)) ?: link
        }

        return text.lineSequence().joinToString("\n") { raw ->
            val line = raw.trimEnd('\r')
            when {
                line.isBlank() -> line
                line.trimStart('\uFEFF').startsWith("#") -> {
                    if (line.startsWith("#EXT-X-STREAM-INF")) variantNext = true
                    val kind = if (PLAYLIST_TAGS.any(line::startsWith)) BridgeKind.PLAYLIST else BridgeKind.PART
                    if (!line.startsWith("#EXT")) line
                    else URI_ATTRIBUTE.replace(line) { it.groupValues[1] + replace(it.groupValues[2], kind) + it.groupValues[3] }
                }
                else -> {
                    val kind = if (variantNext) BridgeKind.PLAYLIST else BridgeKind.PART
                    variantNext = false
                    replace(line, kind)
                }
            }
        }
    }

    /** Odtwarzacz oparty na FFmpeg odrzuca kawałki o nieznanym rozszerzeniu, a strony maskują je np. jako .jpg. */
    private fun extension(name: String, kind: BridgeKind, fragmented: Boolean): String {
        if (kind == BridgeKind.PLAYLIST) return "m3u8"
        val own = name.substringAfterLast('.', "").lowercase()
        return if (own in PART_EXTENSIONS) own else if (fragmented) "m4s" else "ts"
    }
}
