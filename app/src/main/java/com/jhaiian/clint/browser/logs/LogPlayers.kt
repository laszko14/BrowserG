package com.jhaiian.clint.browser.logs

import org.json.JSONObject

/**
 * Wpisy „Badaj odtwarzacz strony”. Rozszerzenie (`player_probe.js`) przysyła stan każdej badanej strony, a tutaj powstają
 * krótkie linie bez powtórzeń i jeden wynik, gdy strona zostaje zamknięta albo zapis się kończy.
 */
internal class LogPlayers(private val write: (tab: String?, text: String) -> Unit) {
    private class Page(val tab: String?, val site: String) {
        var last: JSONObject? = null
        val written = HashSet<String>()
    }

    private val pages = LinkedHashMap<String, Page>()
    private var results = 0

    /** [site]: oznaczenie strony, np. strona1. Nigdy prawdziwa nazwa. */
    @Synchronized
    fun update(item: JSONObject, tab: String?, site: String?) {
        val key = "${item.optInt("tab")}/${item.optInt("load")}"
        val page = pages.getOrPut(key) { Page(tab, site ?: "strona") }
        page.last = item
        item.optJSONArray("frames").objects().forEach { frame ->
            LogPlayersText.steps(frame).forEach { line ->
                if (page.written.size < MAX_LINES && page.written.add(line)) write(page.tab, "${page.place(frame)} · $line")
            }
        }
        if (item.optBoolean("final")) {
            finish(page)
            pages.remove(key)
        }
    }

    /** Koniec zapisu: strony nadal otwarte też dostają wynik. */
    @Synchronized
    fun finishAll() {
        finishOpen()
        if (results == 0) write(null, "nie zbadano żadnej strony. Po włączeniu badania trzeba otworzyć albo odświeżyć stronę z filmem.")
        clear()
    }

    /** Tło rozszerzenia zaczęło od nowa i liczy strony od początku, więc dotychczasowe trzeba zamknąć. */
    @Synchronized
    fun finishOpen() {
        pages.values.forEach(::finish)
        pages.clear()
    }

    @Synchronized
    fun clear() {
        pages.clear()
        results = 0
    }

    private fun Page.place(frame: JSONObject) = if (frame.optBoolean("frame")) "$site, ramka" else site

    private fun finish(page: Page) {
        val item = page.last ?: return
        val graded = item.optJSONArray("frames").objects().filter { it.optString("grade").isNotEmpty() }
        if (graded.isEmpty()) {
            if (item.optBoolean("quiet")) return
            write(page.tab, "${page.site} · ${LogPlayersText.noData(item)}")
        }
        graded.forEach { write(page.tab, "${page.place(it)} · ${LogPlayersText.result(it, item)}") }
        results++
    }

    private companion object {
        const val MAX_LINES = 40
    }
}

/** Treść wpisów. Oceny A–H i rodzaje szyfrowania ustala `player_probe.js`. */
internal object LogPlayersText {
    private const val EARLY_SECONDS = 10

    private val GRADES = mapOf(
        "A" to "lista i części filmu przychodzą z sieci",
        "B" to "lista w pamięci strony, części z sieci czytelne",
        "C" to "części z sieci czytelne, listy nie znaleziono",
        "D" to "części nieczytelne, lista podaje standardowe AES-128 z kluczem z sieci",
        "E" to "części z sieci mają nierozpoznany format, a do odtwarzacza trafiają inne dane",
        "F" to "film nie przychodzi zwykłymi żądaniami strony",
        "G" to "zwykły plik, bez listy części",
        "H" to "film chroniony DRM"
    )
    private val ENCRYPTION = mapOf(
        "drm" to "szyfrowanie potwierdzone (DRM)",
        "list" to "szyfrowanie potwierdzone (podaje je lista)",
        "page" to "strona odszyfrowuje dane, rozmiarem podobne do pobranych części (związek z filmem niepotwierdzony)",
        "none" to "szyfrowania części nie stwierdzono",
        "unknown" to "szyfrowanie nieustalone"
    )
    private val KINDS = mapOf(
        "mp4" to "MP4", "webm" to "WebM", "ts" to "TS", "aac" to "AAC", "mp3" to "MP3", "image+ts" to "TS za nagłówkiem obrazu", "?" to "format nierozpoznany", "inne" to "inne dane"
    )

    /** Linie opisujące, co już wiadomo. Bez liczników, które rosną, żeby każda pojawiła się raz. */
    fun steps(frame: JSONObject): List<String> = buildList {
        frame.optJSONArray("buffers").objects().filter { it.optInt("n") > 0 }.forEach { add("odtwarzacz MSE: ${buffer(it)}") }
        frame.optJSONArray("lists").objects().forEach { add(list(it)) }
        frame.optJSONArray("keys")?.let { keys ->
            if (keys.length() > 0) add("strona pytała o DRM: " + (0 until keys.length()).joinToString { keys.optString(it) } + " (samo pytanie nie znaczy, że film jest chroniony)")
        }
        val played = frame.optJSONObject("video")?.optInt("played") ?: 0
        val grade = GRADES[frame.optString("grade")]
        if (grade != null && played >= EARLY_SECONDS) add("wstępnie ${frame.optString("grade")}: $grade")
    }

    fun result(frame: JSONObject, page: JSONObject): String {
        val grade = frame.optString("grade")
        val parts = mutableListOf("wynik $grade: ${GRADES[grade] ?: "nieznany"}", ENCRYPTION[frame.optString("enc")] ?: "szyfrowanie nieustalone")
        frame.optJSONObject("video")?.let { parts += video(it) }
        parts += net(frame.optJSONObject("net") ?: JSONObject())
        val appended = frame.optLong("appended")
        if (appended > 0) parts += "do odtwarzacza: ${size(appended)}"
        blobs(frame.optJSONObject("blobs"))?.let { parts += "w pamięci strony: $it" }
        frame.optJSONObject("decrypt")?.takeIf { it.optInt("n") > 0 }?.let {
            parts += "odszyfrowania na stronie: ${it.optInt("n")}, ${size(it.optLong("bytes"))}" + it.optString("name").let { name -> if (name.isEmpty()) "" else ", $name" }
        }
        if (grade == "F" && (frame.optBoolean("sw") || page.optInt("outside") > 0)) {
            parts += "możliwy service worker (duże żądania poza kartami: ${page.optInt("outside")})"
        }
        errors(page)?.let { parts += it }
        return parts.joinToString(" · ")
    }

    /** Brak odtwarzania to brak danych, a nie ocena strony. */
    fun noData(page: JSONObject): String = listOfNotNull(
        "wynik: brak danych diagnostycznych, " + if (page.optBoolean("player")) "film się nie zaczął" else "nie było odtwarzania",
        errors(page)
    ).joinToString(" · ")

    private fun errors(page: JSONObject): String? {
        val codes = page.optJSONObject("errors") ?: return null
        val text = codes.keys().asSequence().sorted().joinToString { "$it x${codes.optInt(it)}" }
        return if (text.isEmpty()) null else "odmowy serwera: $text"
    }

    private fun buffer(item: JSONObject): String {
        val type = item.optString("type").ifEmpty { "nieznany typ" }
        val codecs = item.optString("codecs").split(" + ").joinToString(" + ") { if (it.startsWith("vp0")) it.substringBefore('.') else it }.let { if (it.isEmpty()) "" else " ($it)" }
        val kinds = item.optJSONArray("kinds")
        // Drugi i dalsze fragmenty bywają środkiem pliku, więc liczą się tylko rozpoznane.
        val names = if (kinds == null) emptyList() else (0 until kinds.length()).map { kinds.optString(it) }
        val known = names.filter { it != "?" && it != "inne" }
        val shown = known.ifEmpty { names.take(1) }.joinToString { KINDS[it] ?: "inne dane" }
        return type + codecs + (if (shown.isEmpty()) "" else ", dane: $shown") + if (item.optBoolean("locked")) ", ścieżka oznaczona jako zaszyfrowana" else ""
    }

    private fun list(item: JSONObject): String {
        val from = when (item.optString("from")) {
            "blob" -> "w pamięci strony"
            "data" -> "wpisana w listę główną"
            "text" -> "wewnątrz innej odpowiedzi serwera"
            else -> "z sieci"
        }
        val out = mutableListOf("lista ${if (item.optString("kind") == "dash") "DASH" else "HLS"} $from")
        val heights = item.optJSONArray("heights")
        if (item.optBoolean("master")) out += "główna"
        if (heights != null && heights.length() > 0) out += "jakości " + (0 until heights.length()).joinToString("/") { "${heights.optInt(it)}p" }
        val parts = item.optInt("parts")
        if (parts > 0) out += if (item.optBoolean("cut")) "części: co najmniej $parts" else "części: $parts, ${item.optInt("seconds") / 60} min ${item.optInt("seconds") % 60} s"
        if (item.optBoolean("audio")) out += "osobny dźwięk"
        if (item.optBoolean("map")) out += "fMP4"
        if (parts > 0 && !item.optBoolean("cut")) out += if (item.optBoolean("end")) "kompletna" else "bez znacznika końca"
        address(item.optString("at"))?.let { out += (if (item.optBoolean("master")) "listy jakości " else "części ") + it }
        if (item.optBoolean("query")) out += "adresy z parametrami"
        item.optInt("hosts").takeIf { it > 0 }?.let { out += "serwerów: $it" }
        if (item.optBoolean("range")) out += "części jako fragmenty pliku"
        val key = item.optString("key")
        when {
            key.isNotEmpty() -> out += "szyfrowanie $key, klucz ${keyAddress(item.optString("keyAt"))}" + (if (item.optInt("keys") > 1) ", różnych kluczy ${item.optInt("keys")}" else "") + if (item.optBoolean("format")) ", własny format klucza" else ""
            item.optBoolean("drm") -> out += "oznaczona jako DRM"
            parts > 0 -> out += "bez szyfrowania w opisie"
        }
        return out.joinToString()
    }

    private fun keyAddress(kind: String) = if (kind == "data") "wpisany w listę" else address(kind) ?: "bez adresu"

    private fun address(kind: String): String? = when (kind) {
        "http" -> "pod adresem sieciowym"
        "blob" -> "w pamięci strony"
        "data" -> "wpisane w listę"
        "względny" -> "pod adresem względnym, bez serwera"
        "" -> null
        else -> "pod nietypowym adresem"
    }

    private fun video(item: JSONObject): String {
        val source = when (item.optString("src")) {
            "http" -> "adres sieciowy"
            "blob" -> "pamięć strony"
            "stream" -> "strumień na żywo"
            else -> "źródło nieznane"
        }
        val error = item.optInt("error")
        return "film ${item.optInt("w")}x${item.optInt("h")}, obejrzane ${item.optInt("played")} z ${item.optInt("length")} s, $source" + if (error > 0) ", błąd odtwarzania $error" else ""
    }

    private fun net(item: JSONObject): String {
        val kinds = item.optJSONObject("kinds") ?: JSONObject()
        val out = kinds.keys().asSequence().sorted().map { kind ->
            val entry = kinds.optJSONObject(kind) ?: JSONObject()
            "${KINDS[kind] ?: "inne dane"} ${entry.optInt("n")} (${size(entry.optLong("bytes"))})"
        }.toMutableList()
        item.optInt("unread").takeIf { it > 0 }?.let { out += "dalszych bez podglądu $it" }
        val pieces = item.optInt("n")
        if (pieces > 0) out += if (item.optInt("fromPage") == 0) "nie widać ich wśród żądań okna strony (możliwy worker albo inny mechanizm)" else "kod strony pobrał ${item.optInt("fromPage")} z $pieces"
        item.optInt("ranges").takeIf { it > 0 }?.let { out += "pobierane fragmentami $it" }
        item.optInt("media").takeIf { it > 0 }?.let { out += "żądania odtwarzacza przeglądarki $it" }
        item.optInt("ws").takeIf { it > 0 }?.let { out += "WebSocket $it" }
        return if (out.isEmpty()) "sieć: brak danych filmu" else "sieć: ${out.joinToString()}, razem ${if (item.optInt("unsized") > 0) "co najmniej " else ""}${size(item.optLong("bytes"))}" +
            item.optInt("unsized").let { if (it > 0) ", bez podanego rozmiaru $it" else "" }
    }

    private fun blobs(item: JSONObject?): String? {
        if (item == null) return null
        val names = KINDS + mapOf("hls" to "lista HLS", "dash" to "lista DASH", "unknown" to "format nierozpoznany", "script" to "skrypt")
        return item.keys().asSequence().sorted().filter { it != "unread" }.joinToString { "${names[it] ?: "inne dane"} x${item.optInt(it)}" }.ifEmpty { null }
    }

    private fun size(bytes: Long): String = if (bytes >= 1024 * 1024) "${bytes / (1024 * 1024)} MB" else "${bytes / 1024} KB"
}
