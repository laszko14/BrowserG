package com.jhaiian.clint.browser.logs

import com.jhaiian.clint.browser.webview.ClintGecko
import com.jhaiian.clint.browser.webview.ClintWebView
import org.json.JSONArray
import org.json.JSONObject

/** Dane z silnika: rozszerzenie (`logs.js`) mierzy podczas zapisu i co 2 s przysyła same liczby, a tutaj powstają wpisy. */
internal object LogEngine {
    @Volatile private var hz = 60f
    @Volatile private var withPlayers = false
    private val players = LogPlayers { tab, text -> BrowserLogs.event(LogKind.PLAYER, tab, text) }

    /** [playerProbe]: zbadaj też, skąd odtwarzacze stron biorą film (`player_probe.js`). */
    fun start(refreshRate: Float, playerProbe: Boolean) {
        hz = refreshRate
        withPlayers = playerProbe
        players.clear()
        send(on = true)
    }

    /** Wołane, zanim zapis zostanie zamknięty, więc wyniki badania trafiają jeszcze do pliku. */
    fun stop() {
        send(on = false)
        if (withPlayers) players.finishAll()
        withPlayers = false
    }

    /** Rozszerzenie połączyło się (także ponownie, po awarii jego procesu), więc trzeba mu przypomnieć o zapisie. */
    fun onBridgeReady() {
        if (BrowserLogs.active) send(on = true)
    }

    private fun send(on: Boolean) {
        val message = JSONObject().put("k", "logs").put("on", on)
        if (on) message.put("hz", hz.toDouble()).put("players", withPlayers)
        ClintGecko.sendLogs(message)
    }

    fun onMessage(message: JSONObject, viewOf: (Int) -> ClintWebView?) {
        if (!BrowserLogs.active) return
        message.optString("note").takeIf { it.isNotEmpty() }?.let { BrowserLogs.event(LogKind.INFO, null, it, problem = true) }
        fun tab(item: JSONObject) = viewOf(item.optInt("tab", -1))?.let(LogPages::tabName)
        message.optJSONArray("frames").objects().forEach { item ->
            val moving = viewOf(item.optInt("tab", -1))?.let(LogPages::scrolledRecently) == true
            LogEngineText.frames(item, moving).let { (text, problem) -> BrowserLogs.event(LogKind.FRAMES, tab(item), text, problem) }
        }
        message.optJSONArray("network").objects().forEach { item ->
            val view = viewOf(item.optInt("tab", -1))
            if (view?.isPrivate == true) return@forEach
            BrowserLogs.event(LogKind.NETWORK, tab(item), LogEngineText.network(item, view?.let(LogPages::siteName)), problem = true)
        }
        message.optJSONArray("videos").objects().forEach { item ->
            LogEngineText.video(item).let { (text, problem) -> BrowserLogs.event(LogKind.VIDEO, tab(item), text, problem) }
        }
        message.optJSONArray("errors").objects().forEach { item ->
            // Błędy samych stron są zwyczajne, więc nie liczą się jako problem przeglądarki.
            val own = item.optString("from") == "own"
            BrowserLogs.event(if (own) LogKind.ERROR else LogKind.PAGE, null, LogEngineText.scriptError(item), problem = own)
        }
        message.optJSONArray("processes")?.let { BrowserLogs.event(LogKind.SYSTEM, null, LogEngineText.processes(it.objects())) }
        if (!withPlayers) return
        if (message.optBoolean("playersOn")) {
            players.finishOpen()
            BrowserLogs.event(LogKind.PLAYER, null, "badanie włączone, obejmuje strony otwarte lub odświeżone od teraz")
        }
        message.optJSONArray("players").objects().forEach { item ->
            val view = viewOf(item.optInt("tab", -1))
            if (view?.isPrivate != true) players.update(item, tab(item), view?.let(LogPages::siteName))
        }
    }
}

internal fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)

/** Treść wpisów z danych silnika. */
internal object LogEngineText {
    private const val PROBLEM_LATE_PERCENT = 15
    /** Przy dłuższej przerwie wystarczy mniej spóźnionych klatek, żeby uznać ją za zacięcie, a nie postój. */
    private const val PROBLEM_STOP_PERCENT = 5
    private const val MIN_FRAMES = 20

    /** [moving]: strona była przewijana. Sama przerwa od 250 ms bywa postojem między ruchami palca, więc problemem jest dopiero ze spóźnionymi klatkami. */
    fun frames(item: JSONObject, moving: Boolean): Pair<String, Boolean> {
        val count = item.optInt("count")
        val late = item.optInt("late")
        val percent = if (count > 0) late * 100 / count else 0
        val longest = item.optInt("longest")
        val pauses = item.optInt("pauses")
        val stops = item.optInt("stops")
        val text = "${item.optInt("ms")} ms ruchu: $count klatek co ${item.optDouble("typical")} ms, spóźnione $late ($percent%), najdłuższa przerwa $longest ms" +
            (if (stops > 0) ", zacięcie albo postój $stops razy, najdłużej ${item.optInt("stopped")} ms" else "") +
            (if (pauses > 0) ", przerwy ponad 1 s: $pauses" else "") + if (moving) ", przewijanie" else ""
        return text to (moving && late > 1 && (count >= MIN_FRAMES || stops > 0) && percent >= (if (stops > 0) PROBLEM_STOP_PERCENT else PROBLEM_LATE_PERCENT))
    }

    fun network(item: JSONObject, site: String?): String {
        val codes = item.optJSONObject("codes") ?: JSONObject()
        val failures = codes.keys().asSequence().map { "$it, ${codes.optInt(it)} razy" }.toList()
        val slow = item.optInt("slow").takeIf { it > 0 }?.let { "wolne (ponad 5 s) $it, najdłuższe ${item.optInt("slowest")} ms" }
        return (listOfNotNull(site) + failures + listOfNotNull(slow)).joinToString("; ") + "; wszystkich ${item.optInt("all")}, przerwane ${item.optInt("cancelled")}"
    }

    fun video(item: JSONObject): Pair<String, Boolean> {
        val total = item.optInt("total")
        val dropped = item.optInt("dropped")
        val waits = item.optInt("waits")
        val waited = item.optInt("waitedMs")
        val error = item.optInt("error")
        val decoder = item.optString("decoder")
        val text = listOfNotNull(
            "${item.optInt("width")}x${item.optInt("height")}",
            when {
                decoder.isEmpty() -> null
                item.optBoolean("hardware") -> "dekoder sprzętowy ($decoder)"
                else -> "dekoder programowy ($decoder)"
            },
            "zgubione $dropped z $total klatek",
            if (waits > 0 || waited > 0) "czekanie na dane $waits razy, $waited ms" else null,
            if (error > 0) "błąd odtwarzania $error" else null
        ).joinToString()
        return text to (error > 0 || waits > 0 || waited >= 1000 || (total >= 30 && dropped * 100 >= total * 5))
    }

    fun scriptError(item: JSONObject): String {
        val who = when (item.optString("from")) {
            "own" -> "skrypt BrowserG"
            "engine" -> "skrypt silnika"
            else -> "skrypt strony"
        }
        val type = item.optString("type").ifEmpty { "inny błąd" }
        val file = item.optString("file")
        return "$who: $type" + (if (file.isEmpty()) "" else " w $file") + ", ${item.optInt("count", 1)} razy"
    }

    fun processes(items: List<JSONObject>): String {
        if (items.all { it.optInt("mb") == 0 }) return "procesy silnika: niedostępne"
        return "procesy silnika: " + items.sortedByDescending { it.optInt("mb") }.joinToString("; ") {
            val cpu = it.optInt("cpu", -1)
            val count = it.optInt("count", 1)
            it.optString("type") + (if (count > 1) " x$count" else "") + " ${it.optInt("mb")} MB" + if (cpu >= 0) ", procesor $cpu%" else ""
        } + if (items.all { it.optString("type") == "browser" }) "; procesy stron: silnik nie podaje" else ""
    }
}
