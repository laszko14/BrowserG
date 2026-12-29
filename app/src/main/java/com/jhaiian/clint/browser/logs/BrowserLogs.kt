package com.jhaiian.clint.browser.logs

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jhaiian.clint.crash.CrashHandler
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Zapis logów działania przeglądarki do pliku. Działa tylko od „Zacznij zapis” do „Zakończ”; poza tym każda funkcja
 * od razu wraca. Do pliku nie trafiają adresy, tytuły, ciasteczka ani treść komunikatów błędów: karty i strony mają
 * oznaczenia k1, strona1, a błędy tylko rodzaj i miejsce w kodzie.
 */
internal object BrowserLogs {
    /** Dla kodu, który ma działać tylko podczas zapisu. */
    @Volatile
    var active = false
        private set

    /** Dla ekranu. */
    var recording by mutableStateOf(false)
        private set
    var startedAt by mutableLongStateOf(0L)
        private set

    private const val TAG = "BrowserGLogs"
    private const val PREFS = "browser_logs"
    private const val KEY_STARTED = "started_elapsed"
    private const val KEY_WALL = "started_wall"
    private const val KEY_RESUMES = "resumes"
    private const val KEY_PLAYERS = "players"
    private const val MAX_RESUMES = 5
    private const val FLUSH_MS = 2000L
    private const val REPEAT_MS = 10_000L

    private val writer = Executors.newSingleThreadScheduledExecutor { Thread(it, "browser-logs").apply { isDaemon = true } }
    private val errors = ErrorCounter()
    private var lastRepeatAt = 0L

    // Tylko wątek zapisu.
    private var store: LogStore? = null
    private var ticker: ScheduledFuture<*>? = null

    val tabs = LogAliases("k")
    val sites = LogAliases("strona")

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun sessionDir(context: Context) = File(LogFiles.dir(context), "nagranie")

    /** Wołane przy starcie aplikacji: kończy albo wznawia zapis przerwany awarią lub zamknięciem przez system. */
    fun install(context: Context) {
        val appContext = context.applicationContext
        val prefs = prefs(appContext)
        val started = prefs.getLong(KEY_STARTED, 0L)
        if (started == 0L) return
        val wall = prefs.getLong(KEY_WALL, 0L)
        val resumes = prefs.getInt(KEY_RESUMES, 0)
        if (started > SystemClock.elapsedRealtime() || resumes >= MAX_RESUMES) {
            writer.execute {
                runCatching { finishFile(appContext, wall, LogStore(sessionDir(appContext))) }.onFailure(::report)
                if (prefs.getLong(KEY_STARTED, 0L) == started) prefs.edit().clear().apply()
            }
            return
        }
        prefs.edit().putInt(KEY_RESUMES, resumes + 1).apply()
        begin(appContext, started, prefs.getBoolean(KEY_PLAYERS, false))
        event(LogKind.CRASH, null, "proces aplikacji zaczął się od nowa podczas zapisu, oznaczenia kart i stron liczą się od początku", problem = true)
        writer.execute { runCatching { LogExits.since(appContext, wall) }.onFailure(::report).getOrNull()?.forEach { event(LogKind.CRASH, null, it) } }
    }

    /** [state]: krótki opis przeglądarki na początek pliku, np. liczba kart. [players]: zbadaj też odtwarzacze stron. */
    fun start(context: Context, state: String, players: Boolean = false) {
        if (active) return
        val appContext = context.applicationContext
        val now = SystemClock.elapsedRealtime()
        val wall = System.currentTimeMillis()
        writer.execute {
            store = null
            sessionDir(appContext).deleteRecursively()
        }
        prefs(appContext).edit().putLong(KEY_STARTED, now).putLong(KEY_WALL, wall).putInt(KEY_RESUMES, 0).putBoolean(KEY_PLAYERS, players).apply()
        begin(appContext, now, players)
        event(LogKind.INFO, null, state)
        writer.execute {
            runCatching { LogExits.recent(appContext, wall) }.onFailure(::report).getOrNull()?.forEach { event(LogKind.INFO, null, "wcześniej: $it") }
        }
    }

    private fun begin(context: Context, started: Long, players: Boolean) {
        startedAt = started
        tabs.clear()
        sites.clear()
        errors.clear()
        writer.execute {
            store = LogStore(sessionDir(context))
            ticker?.cancel(false)
            ticker = writer.scheduleWithFixedDelay(::tick, FLUSH_MS, FLUSH_MS, TimeUnit.MILLISECONDS)
        }
        active = true
        recording = true
        LogMonitors.start(context)
        LogEngine.start(LogMonitors.refreshRate(context), players)
    }

    /** Kończy zapis i oddaje gotowy plik (null, gdy się nie udało). [done] jest wołane w wątku zapisu. */
    fun stop(context: Context, done: (File?) -> Unit) {
        if (!active) return
        val appContext = context.applicationContext
        val started = startedAt
        val wall = prefs(appContext).getLong(KEY_WALL, System.currentTimeMillis())
        LogMonitors.stop(appContext)
        LogEngine.stop()
        event(LogKind.INFO, null, "koniec zapisu")
        active = false
        recording = false
        writer.execute {
            ticker?.cancel(false)
            ticker = null
            val file = runCatching {
                val current = store ?: return@runCatching null
                writeRepeats(current)
                finishFile(appContext, wall, current)
            }.onFailure(::report).getOrNull()
            store = null
            // Dopiero teraz, bo zamknięcie aplikacji w trakcie składania nie może zgubić nagrania.
            val prefs = prefs(appContext)
            if (prefs.getLong(KEY_STARTED, 0L) == started) prefs.edit().clear().apply()
            done(file)
        }
    }

    fun mark(text: String) = event(LogKind.MARK, null, text, problem = true)

    fun event(kind: LogKind, tab: String?, text: String, problem: Boolean = false) {
        if (!active) return
        val at = SystemClock.elapsedRealtime() - startedAt
        execute { store?.add(LogLine.format(at, kind, tab, text, problem), kind.kept) }
    }

    /** Błąd, który kod obsłużył po cichu. [place] to krótka nazwa miejsca, bez danych strony. */
    fun error(place: String, error: Throwable) {
        if (!active || error is CancellationException) return
        problem(place, LogStacks.describe(error))
    }

    /** Niepowodzenie bez wyjątku, np. odmowa serwera albo brak odtwarzacza. */
    fun problem(place: String, detail: String) {
        if (!active) return
        val text = "$place: $detail"
        if (errors.first(text)) event(LogKind.ERROR, null, text, problem = true)
    }

    /** Ostatnie wpisy przed zamknięciem aplikacji przez błąd. Czeka na zapis najwyżej chwilę. */
    fun crashed(thread: Thread, error: Throwable) {
        if (!active) return
        event(LogKind.CRASH, null, "nieobsłużony błąd w wątku ${thread.name}: ${LogStacks.describe(error)}", problem = true)
        runCatching { writer.submit { store?.flush() }.get(500, TimeUnit.MILLISECONDS) }
    }

    private fun tick() {
        try {
            val current = store ?: return
            val now = SystemClock.elapsedRealtime()
            if (now - lastRepeatAt >= REPEAT_MS) {
                lastRepeatAt = now
                writeRepeats(current)
            }
            current.flush()
        } catch (e: RuntimeException) {
            report(e)
        }
    }

    private fun writeRepeats(current: LogStore) {
        val at = SystemClock.elapsedRealtime() - startedAt
        errors.drain().forEach { (text, count) ->
            current.add(LogLine.format(at, LogKind.ERROR, null, "$text, $count razy", problem = true), kept = true)
        }
    }

    private fun finishFile(context: Context, wall: Long, current: LogStore): File {
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(Date(wall))
        val target = File(LogFiles.dir(context), "${LogFiles.LOG_PREFIX}$stamp.txt")
        val header = listOf("BrowserG: log działania", "Początek: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date(wall))}") +
            CrashHandler.buildDeviceInfo(context).lines().filter { it.isNotBlank() } +
            "Oznaczenia: „!” problem, k1 karta, strona1 strona. Adresów, tytułów i ciasteczek w pliku nie ma."
        current.merge(header, target)
        sessionDir(context).deleteRecursively()
        LogFiles.prune(context)
        return target
    }

    private fun execute(task: () -> Unit) {
        writer.execute {
            try { task() } catch (e: RuntimeException) { report(e) }
        }
    }

    private fun report(error: Throwable) {
        Log.w(TAG, "log: ${error.javaClass.simpleName}")
    }
}

/** Zapisuje błąd do logu i oddaje wynik bez zmian. */
internal fun <T> Result<T>.logged(place: String): Result<T> = onFailure { BrowserLogs.error(place, it) }
