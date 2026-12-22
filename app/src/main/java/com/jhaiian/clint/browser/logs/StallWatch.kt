package com.jhaiian.clint.browser.logs

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Pilnuje głównego wątku: co chwilę wysyła mu puste zadanie i mierzy, jak długo czekało. Gdy czeka długo, co 50 ms
 * zapisuje, w którym miejscu kodu wątek stoi.
 */
internal class StallWatch : Thread("browser-logs-stall") {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = true
    @Volatile private var answeredAt = 0L

    init {
        isDaemon = true
    }

    fun finish() {
        running = false
        interrupt()
    }

    override fun run() {
        val target = Looper.getMainLooper().thread
        val samples = ArrayList<Array<StackTraceElement>>()
        var askedAt = ask()
        var last = SystemClock.uptimeMillis()
        var reportedLong = false
        while (running) {
            try { sleep(STEP_MS) } catch (_: InterruptedException) { return }
            val now = SystemClock.uptimeMillis()
            // Android wstrzymuje całą aplikację w tle. Wtedy stoi też ten wątek i to nie jest zacięcie.
            val before = last
            val frozen = now - before > FROZEN_MS
            last = now
            val answered = answeredAt
            if (frozen) {
                BrowserLogs.event(LogKind.SYSTEM, null, "cała aplikacja stała ${now - before} ms (wstrzymana w tle albo przeciążony procesor)")
                samples.clear()
                reportedLong = false
                askedAt = ask()
                continue
            }
            if (answered == 0L) {
                val waiting = now - askedAt
                if (waiting >= SAMPLE_FROM_MS && samples.size < MAX_SAMPLES) samples += target.stackTrace
                if (waiting >= LONG_MS && !reportedLong) {
                    reportedLong = true
                    report(waiting, samples, "trwa już ")
                }
                continue
            }
            val took = answered - askedAt
            if (took >= NOTE_MS) report(took, samples, "")
            samples.clear()
            reportedLong = false
            askedAt = ask()
        }
    }

    private fun ask(): Long {
        answeredAt = 0L
        val now = SystemClock.uptimeMillis()
        main.post { answeredAt = SystemClock.uptimeMillis() }
        return now
    }

    private fun report(tookMs: Long, samples: List<Array<StackTraceElement>>, prefix: String) {
        val place = LogStacks.commonPlace(samples)
        val share = if (place == null) "" else ", ${place.second} z ${samples.size} próbek"
        BrowserLogs.event(LogKind.STALL, null, "$prefix$tookMs ms$share · ${place?.first ?: "miejsce nieznane"}", problem = tookMs >= PROBLEM_MS)
    }

    private companion object {
        const val STEP_MS = 50L
        const val SAMPLE_FROM_MS = 100L
        const val NOTE_MS = 250L
        const val PROBLEM_MS = 700L
        const val LONG_MS = 5000L
        const val FROZEN_MS = 1000L
        const val MAX_SAMPLES = 200
    }
}
