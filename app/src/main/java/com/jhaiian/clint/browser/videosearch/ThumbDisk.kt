package com.jhaiian.clint.browser.videosearch

import java.io.File
import java.security.MessageDigest

/**
 * Miniatury zapamiętane na dysku, do [maxBytes] i najwyżej przez [KEEP_MS]. Nazwa pliku to skrót adresu, więc katalog
 * nie zdradza, z jakich stron są. Wołać poza głównym wątkiem. Bez zależności od Androida.
 */
internal class ThumbDisk(private val dir: File, private val maxBytes: Long) {
    private var written = maxBytes

    fun get(url: String): ByteArray? {
        val file = File(dir, name(url))
        val bytes = runCatching { if (file.isFile) file.readBytes() else null }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        // Data pliku mówi, kiedy był ostatnio potrzebny.
        file.setLastModified(System.currentTimeMillis())
        return bytes
    }

    fun put(url: String, bytes: ByteArray) {
        val saved = runCatching {
            dir.mkdirs()
            // Przerwany zapis nie może zostawić uszkodzonej miniatury.
            val part = File.createTempFile("new", null, dir)
            part.writeBytes(bytes)
            part.renameTo(File(dir, name(url))) || !part.delete()
        }.getOrDefault(false)
        if (saved && synchronized(this) { written += bytes.size; (written > maxBytes / 8).also { if (it) written = 0 } }) trim()
    }

    fun remove(url: String) { runCatching { File(dir, name(url)).delete() } }

    fun clear() { runCatching { dir.listFiles()?.forEach { it.delete() } } }

    /** Usuwa przeterminowane, a potem najdawniej używane, aż zostanie najwyżej [maxBytes]. */
    internal fun trim(now: Long = System.currentTimeMillis()) {
        var left = maxBytes
        runCatching {
            dir.listFiles().orEmpty().map { it to it.lastModified() }.sortedByDescending { it.second }.forEach { (file, at) ->
                left -= file.length()
                if (left < 0 || now - at > KEEP_MS) file.delete()
            }
        }
    }

    private fun name(url: String): String = UrlHash.of(url, 16)

    companion object {
        const val KEEP_MS = 14L * 24 * 60 * 60 * 1000
    }
}

/** Skrót adresu zapisywany zamiast niego samego. */
internal object UrlHash {
    private const val HEX = "0123456789abcdef"
    private const val MAX = 4000
    private val videos = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > MAX
    }

    fun of(text: String, bytes: Int): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        return buildString(bytes * 2) { for (i in 0 until bytes) { val b = digest[i].toInt(); append(HEX[(b shr 4) and 15]).append(HEX[b and 15]) } }
    }

    /** Klucz filmu w pamięci długości i danych. Lista pyta o te same filmy przy każdym przeliczeniu, więc wynik zostaje w pamięci. */
    fun video(url: String): String {
        synchronized(videos) { videos[url] }?.let { return it }
        return of(PagePatterns.canonical(url), 8).also { synchronized(videos) { videos[url] = it } }
    }
}
