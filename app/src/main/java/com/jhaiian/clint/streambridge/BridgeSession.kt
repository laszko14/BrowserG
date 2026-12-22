package com.jhaiian.clint.streambridge

import java.io.Closeable
import java.io.InputStream
import java.security.MessageDigest
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Odpowiedź serwera filmu. Nazwy nagłówków są małymi literami. */
internal class Upstream(
    val status: Int,
    val url: String,
    private val headers: Map<String, String>,
    val body: InputStream,
    /** Sieć Gecko trzyma nieodebrane dane w pamięci, więc nie nadaje się do dużych odpowiedzi. */
    val buffersInMemory: Boolean = false
) : Closeable {
    val length: Long? get() = header("content-length")?.trim()?.toLongOrNull()?.takeIf { it >= 0 }
    fun header(name: String): String? = headers[name]
    override fun close() { runCatching { body.close() } }
}

internal fun interface UpstreamFetcher {
    /** Blokuje wątek; rzuca [java.io.IOException], gdy nie ma odpowiedzi. [large]: odpowiedź może być dużym plikiem. */
    fun fetch(url: String, range: String?, large: Boolean): Upstream
}

/** To, co strona już wie o swoim filmie. */
internal interface PageHints {
    /** Lista, którą dostała strona, na wypadek gdy serwer nie wyda jej drugi raz. */
    fun playlist(url: String): String? = null

    /** Adres kawałka uzupełniony o parametry, które dopisuje strona, albo null, gdy nic nie brakuje. */
    fun segmentAddress(url: String): String? = null

    object None : PageHints
}

/**
 * Jeden film w moście. Wydaje tylko adres startowy i adresy, które znalazły się w jego listach;
 * w adresach lokalnych jest numer, a nie prawdziwy adres.
 */
internal class BridgeSession(val key: String, rootUrl: String, hls: Boolean, val fetcher: UpstreamFetcher, val hints: PageHints = PageHints.None) {
    class Resource(val url: String, val kind: BridgeKind)

    private val rootHost = rootUrl.toHttpUrlOrNull()?.host
    private val ids = HashMap<String, Int>()
    private val resources = object : LinkedHashMap<Int, Resource>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Resource>): Boolean {
            if (size <= MAX_RESOURCES) return false
            ids.remove(eldest.value.url)
            return true
        }
    }
    private var nextId = 0

    val root = Resource(rootUrl, if (hls) BridgeKind.PLAYLIST else BridgeKind.FILE)
    val rootPath = "/$key/film" + if (hls) ".m3u8" else ".mp4"

    /** Ścieżka w moście dla adresu z listy albo null, gdy most nie powinien go pobierać. */
    @Synchronized
    fun register(url: String, kind: BridgeKind, extension: String): String? {
        val host = url.toHttpUrlOrNull()?.host ?: return null
        if (host != rootHost && isLocalHost(host)) return null
        val id = ids.getOrPut(url) { nextId++ }
        if (resources[id]?.kind != kind) resources[id] = Resource(url, kind)
        return "/$key/$id.$extension"
    }

    @Synchronized
    fun find(path: String): Resource? {
        val parts = path.substringBefore('?').split('/')
        if (parts.size != 3 || parts[0].isNotEmpty() || !MessageDigest.isEqual(parts[1].toByteArray(), key.toByteArray())) return null
        if (path == rootPath) return root
        return parts[2].substringBefore('.').toIntOrNull()?.let { resources[it] }
    }

    companion object {
        private const val MAX_RESOURCES = 60_000
        private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

        /** Adres tego telefonu lub sieci domowej wpisany wprost w listę filmu z internetu. */
        fun isLocalHost(host: String): Boolean {
            val name = host.lowercase().trim('[', ']')
            if (name == "localhost" || name.endsWith(".localhost") || name.endsWith(".local")) return true
            if (':' in name) return name == "::" || name == "::1" || name.startsWith("::ffff:") || name.startsWith("fe80:") || name.startsWith("fc") || name.startsWith("fd")
            if (!IPV4.matches(name)) return false
            val (a, b) = name.split('.').map { it.toInt() }
            return a == 0 || a == 10 || a == 127 || (a == 169 && b == 254) || (a == 172 && b in 16..31) || (a == 192 && b == 168)
        }
    }
}
