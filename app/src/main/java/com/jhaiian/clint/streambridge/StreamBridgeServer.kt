package com.jhaiian.clint.streambridge

import com.jhaiian.clint.browser.logs.BrowserLogs
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Mały serwer HTTP tylko dla tego telefonu (127.0.0.1). Odtwarzacz pyta go o film, a on pobiera dane
 * od serwera filmu i oddaje je bez zmian, bez zapisywania. Bez zależności od Androida.
 */
internal class StreamBridgeServer(private val session: BridgeSession) : Closeable {
    private class Request(val head: Boolean, val path: String, val range: String?)
    private class Range(val start: Long, val end: Long?)

    private val socket = ServerSocket(0, 50, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
    private val origin = "127.0.0.1:${socket.localPort}"
    private val clients = ConcurrentHashMap.newKeySet<Socket>()
    private val workers = ThreadPoolExecutor(0, MAX_CLIENTS, 30, TimeUnit.SECONDS, SynchronousQueue()) { work ->
        Thread(work, "stream-bridge").apply { isDaemon = true }
    }
    @Volatile private var partsNeedPageQuery = false
    @Volatile private var lastUsed = System.nanoTime()

    /** Adres filmu dla odtwarzacza. */
    val url = "http://$origin${session.rootPath}"

    /** Jak długo nikt nie korzysta z mostu. */
    val idleMillis: Long get() = if (clients.isEmpty()) (System.nanoTime() - lastUsed) / 1_000_000 else 0

    init {
        thread(name = "stream-bridge-accept", isDaemon = true) { acceptLoop() }
    }

    /** Czy serwer filmu wydaje dane przez most. Blokuje wątek. */
    fun works(): Boolean = try {
        if (session.root.kind == BridgeKind.PLAYLIST) {
            readPlaylist(session.root).text != null
        } else {
            fetch(session.root, "bytes=0-1023").use {
                (it.status == 200 || it.status == 206) && it.header("content-type")?.startsWith("text/", ignoreCase = true) != true
            }
        }
    } catch (e: IOException) {
        BrowserLogs.error("most MpvG, próba", e)
        false
    }

    override fun close() {
        runCatching { socket.close() }
        clients.forEach { runCatching { it.close() } }
        workers.shutdownNow()
    }

    private fun acceptLoop() {
        while (!socket.isClosed) {
            val client = try { socket.accept() } catch (_: IOException) { return }
            clients += client
            try {
                workers.execute {
                    try { client.use(::serve) } catch (e: IOException) {
                        // Odtwarzacz przewinął film i zamknął połączenie albo serwer filmu przerwał wysyłanie.
                        if (e !is PlayerGoneException) BrowserLogs.error("most MpvG, wysyłanie", e)
                    } finally { release(client) }
                }
            } catch (e: RejectedExecutionException) {
                BrowserLogs.error("most MpvG, za dużo połączeń", e)
                runCatching { client.close() }
                release(client)
            }
            // close() mogło przejrzeć listę połączeń, zanim doszło to nowe.
            if (socket.isClosed) runCatching { client.close() }
        }
    }

    private fun release(client: Socket) {
        lastUsed = System.nanoTime()
        clients -= client
    }

    private fun serve(client: Socket) {
        client.soTimeout = REQUEST_TIMEOUT_MS
        client.tcpNoDelay = true
        val out = client.getOutputStream()
        val request = readRequest(BufferedInputStream(client.getInputStream()))
        val resource = request?.let { session.find(it.path) }
        if (request == null || resource == null) {
            sendHead(out, if (request == null) 400 else 404, listOf("Content-Length" to "0"))
            return
        }
        try {
            if (resource.kind == BridgeKind.PLAYLIST) sendPlaylist(out, request, resource) else sendData(out, request, resource)
        } catch (e: NoAnswerException) {
            sendHead(out, 502, listOf("Content-Length" to "0"))
        }
    }

    private fun sendPlaylist(out: OutputStream, request: Request, resource: BridgeSession.Resource) {
        val playlist = answer { readPlaylist(resource) }
        if (playlist.text == null) {
            sendHead(out, playlist.status, listOf("Content-Length" to "0"))
            return
        }
        val body = HlsRewriter.rewrite(playlist.text, playlist.url) { url, kind, extension ->
            session.register(url, kind, extension)?.let { path -> "http://$origin$path" }
        }.toByteArray()
        sendHead(out, 200, listOf("Content-Type" to "application/vnd.apple.mpegurl", "Content-Length" to body.size.toString(), "Cache-Control" to "no-store"))
        if (!request.head) out.write(body)
        out.flush()
    }

    private class Playlist(val status: Int, val url: String, val text: String?)

    /** Świeża lista z serwera, a gdy jej nie wydał, ta, którą wcześniej dostała strona. */
    private fun readPlaylist(resource: BridgeSession.Resource): Playlist {
        var failure: IOException? = null
        val fresh = try {
            fetch(resource, null).use {
                if (it.status !in 200..299) Playlist(it.status, it.url, null)
                else Playlist(502, it.url, readText(it.body).takeIf(HlsRewriter::isPlaylist))
            }
        } catch (e: IOException) {
            failure = e
            null
        }
        if (fresh?.text != null) return fresh
        session.hints.playlist(resource.url)?.takeIf(HlsRewriter::isPlaylist)?.let { return Playlist(200, resource.url, it) }
        return fresh ?: throw failure ?: IOException("no playlist")
    }

    private fun sendData(out: OutputStream, request: Request, resource: BridgeSession.Resource) {
        val range = request.range?.let(::parseRange)
        val piecewise = if (request.range == null) resource.kind == BridgeKind.FILE else range != null && (range.end == null || range.end - range.start >= CHUNK_BYTES)
        if (!piecewise) {
            answer { fetch(resource, request.range) }.use { forward(out, request, it) }
            return
        }
        val start = range?.start ?: 0L
        val first = answer { fetch(resource, chunkRange(start, range?.end)) }
        val total = first.header("content-range")?.takeIf { first.status == 206 }?.let { totalIfStartsAt(it, start) }
        if (total == null) {
            if (first.status != 206) {
                first.use { forward(out, request, it) }
                return
            }
            // Serwer nie podał długości pliku, więc nie da się go pobierać po kawałku.
            first.close()
            answer { session.fetcher.fetch(resource.url, request.range, true) }.use { forward(out, request, it) }
            return
        }
        val end = minOf(range?.end ?: (total - 1), total - 1)
        val headers = mutableListOf(
            "Content-Type" to (first.header("content-type") ?: "application/octet-stream"),
            "Content-Length" to (end - start + 1).toString(),
            "Accept-Ranges" to "bytes"
        )
        if (range != null) headers += "Content-Range" to "bytes $start-$end/$total"
        first.use {
            sendHead(out, if (range != null) 206 else 200, headers)
            if (request.head) return
            sendPieces(out, resource, it, start, end)
        }
        out.flush()
    }

    /** Kolejne porcje pliku. Po błędzie próbuje jeszcze raz od miejsca, w którym przerwano. */
    private fun sendPieces(out: OutputStream, resource: BridgeSession.Resource, first: Upstream, start: Long, end: Long) {
        var position = start
        var current: Upstream? = first
        var failures = 0
        while (position <= end) {
            val before = position
            var error: IOException? = null
            try {
                val piece = current ?: fetch(resource, chunkRange(position, end))
                piece.use {
                    if (it !== first && (it.status != 206 || it.header("content-range")?.let { value -> totalIfStartsAt(value, position) } == null)) {
                        throw IOException("unexpected answer")
                    }
                    copy(it.body, out, end - position + 1) { count -> position += count }
                }
            } catch (e: PlayerGoneException) {
                throw e
            } catch (e: IOException) {
                error = e
            }
            current = null
            if (position > before) failures = 0 else if (++failures > MAX_FAILURES) throw error ?: IOException("no data")
        }
    }

    private fun forward(out: OutputStream, request: Request, upstream: Upstream) {
        val headers = FORWARDED_HEADERS.mapNotNull { (key, name) -> upstream.header(key)?.let { name to it } }
        sendHead(out, upstream.status, headers)
        if (request.head || upstream.status == 204 || upstream.status == 304) return
        copy(upstream.body, out, upstream.length ?: Long.MAX_VALUE) {}
        out.flush()
    }

    private fun fetch(resource: BridgeSession.Resource, range: String?): Upstream {
        val completed = if (resource.kind == BridgeKind.PART) session.hints.segmentAddress(resource.url) else null
        val url = if (completed != null && partsNeedPageQuery) completed else resource.url
        val answer = fetch(url, resource.kind, range)
        if (completed == null || url == completed || answer.status !in MISSING_QUERY) return answer
        answer.close()
        return fetch(completed, resource.kind, range).also { if (it.status in 200..299) partsNeedPageQuery = true }
    }

    private fun fetch(url: String, kind: BridgeKind, range: String?): Upstream {
        val answer = session.fetcher.fetch(url, range, false)
        if (!answer.buffersInMemory || kind == BridgeKind.PLAYLIST || answer.status !in 200..299) return answer
        if ((answer.length ?: 0) <= MAX_BUFFERED_BYTES && (answer.length != null || kind == BridgeKind.PART)) return answer
        answer.close()
        return session.fetcher.fetch(url, range, true)
    }

    private fun copy(from: InputStream, to: OutputStream, limit: Long, onCopied: (Int) -> Unit) {
        val buffer = ByteArray(64 * 1024)
        var left = limit
        while (left > 0) {
            val count = from.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
            if (count < 0) return
            try { to.write(buffer, 0, count) } catch (e: IOException) { throw PlayerGoneException(e) }
            left -= count
            onCopied(count)
        }
    }

    private fun readText(body: InputStream): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val count = body.read(buffer)
            if (count < 0) return out.toString("UTF-8")
            out.write(buffer, 0, count)
            if (out.size() > MAX_PLAYLIST_BYTES) throw IOException("playlist too large")
        }
    }

    private fun readRequest(input: InputStream): Request? {
        val start = readLine(input)?.split(' ') ?: return null
        if (start.size != 3 || (start[0] != "GET" && start[0] != "HEAD")) return null
        var range: String? = null
        var host: String? = null
        for (i in 0..MAX_HEADERS) {
            val line = readLine(input) ?: return null
            if (line.isEmpty()) {
                // Inny host oznacza, że to nie odtwarzacz z naszym adresem, tylko np. strona WWW.
                return if (host == origin) Request(start[0] == "HEAD", start[1], range) else null
            }
            val value = line.substringAfter(':', "").trim()
            when (line.substringBefore(':').trim().lowercase()) {
                "range" -> range = value.takeIf { RANGE.matches(it) }
                "host" -> host = value
            }
        }
        return null
    }

    private fun readLine(input: InputStream): String? {
        val line = StringBuilder()
        while (line.length < MAX_LINE) {
            val c = input.read()
            if (c < 0) return null
            if (c == '\n'.code) return line.toString().trimEnd('\r')
            line.append(c.toChar())
        }
        return null
    }

    private fun sendHead(out: OutputStream, status: Int, headers: List<Pair<String, String>>) {
        val head = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(if (status in 200..299) "OK" else "Error").append("\r\n")
            headers.forEach { (name, value) -> append(name).append(": ").append(value.filterNot { it == '\r' || it == '\n' }).append("\r\n") }
            append("Connection: close\r\n\r\n")
        }
        out.write(head.toByteArray(Charsets.ISO_8859_1))
    }

    private class NoAnswerException : IOException("no answer")
    private class PlayerGoneException(cause: IOException) : IOException(cause)

    private inline fun <T> answer(block: () -> T): T =
        try { block() } catch (e: IOException) {
            BrowserLogs.error("most MpvG, serwer filmu", e)
            throw NoAnswerException()
        }

    companion object {
        private const val MAX_CLIENTS = 24
        private val MISSING_QUERY = setOf(400, 401, 403, 404, 410)
        private const val MAX_HEADERS = 60
        private const val MAX_LINE = 8 * 1024
        private const val MAX_FAILURES = 2
        private const val MAX_PLAYLIST_BYTES = 8 * 1024 * 1024
        private const val MAX_BUFFERED_BYTES = 32L * 1024 * 1024
        private const val REQUEST_TIMEOUT_MS = 15_000
        const val CHUNK_BYTES = 4L * 1024 * 1024
        private val RANGE = Regex("""bytes=(\d{1,18}-\d{0,18}|-\d{1,18})""")
        private val CONTENT_RANGE = Regex("""bytes\s+(\d{1,18})-\d{1,18}/(\d{1,18})""", RegexOption.IGNORE_CASE)
        private val FORWARDED_HEADERS = listOf(
            "content-type" to "Content-Type", "content-length" to "Content-Length",
            "content-range" to "Content-Range", "accept-ranges" to "Accept-Ranges"
        )

        /** Null dla zakresu od końca pliku („-500”) i dla błędnego; taki idzie do serwera filmu bez zmian. */
        private fun parseRange(value: String): Range? {
            val (from, to) = value.removePrefix("bytes=").split('-', limit = 2)
            val start = from.toLongOrNull() ?: return null
            val end = to.toLongOrNull()
            return Range(start, end).takeIf { end == null || end >= start }
        }

        private fun chunkRange(start: Long, end: Long?): String =
            "bytes=$start-${minOf(end ?: Long.MAX_VALUE, start + CHUNK_BYTES - 1)}"

        private fun totalIfStartsAt(contentRange: String, start: Long): Long? =
            CONTENT_RANGE.matchEntire(contentRange.trim())?.takeIf { it.groupValues[1].toLong() == start }?.groupValues?.get(2)?.toLong()
    }
}
