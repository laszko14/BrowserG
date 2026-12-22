package com.jhaiian.clint.browser.logs

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.view.Display
import android.view.FrameMetrics
import android.view.Window
import com.jhaiian.clint.app.ClintApplication
import com.jhaiian.clint.browser.delegates.TabPerfStats

/** Pomiary po stronie aplikacji podczas zapisu: zacięcia, płynność interfejsu, pamięć, temperatura i sieć. */
internal object LogMonitors {
    private const val SYSTEM_EVERY_MS = 5000L
    private const val UI_EVERY_MS = 2000L
    private const val UI_BREAK_MS = 500L
    private const val MB = 1024 * 1024

    private var stalls: StallWatch? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var network: ConnectivityManager.NetworkCallback? = null
    private val windows = HashMap<Window, UiFrames>()
    private var lifecycle: Application.ActivityLifecycleCallbacks? = null

    fun refreshRate(context: Context): Float =
        context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)?.refreshRate ?: 60f

    fun start(context: Context) {
        stalls = StallWatch().also { it.start() }
        val worker = HandlerThread("browser-logs-measure").also { it.start() }
        thread = worker
        val onWorker = Handler(worker.looper)
        handler = onWorker
        val system = SystemSampler(context)
        onWorker.post(object : Runnable {
            override fun run() {
                if (!BrowserLogs.active) return
                runCatching { system.sample() }.logged("pomiar pamięci")
                onWorker.postDelayed(this, SYSTEM_EVERY_MS)
            }
        })
        watchNetwork(context, onWorker)
        watchWindows(context)
    }

    fun stop(context: Context) {
        stalls?.finish()
        stalls = null
        network?.let { callback -> runCatching { context.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(callback) } }
        network = null
        lifecycle?.let { (context as? Application)?.unregisterActivityLifecycleCallbacks(it) }
        lifecycle = null
        windows.toMap().forEach { (window, listener) -> runCatching { window.removeOnFrameMetricsAvailableListener(listener) } }
        windows.clear()
        thread?.quitSafely()
        thread = null
        handler = null
    }

    private fun watchNetwork(context: Context, on: Handler) {
        val callback = object : ConnectivityManager.NetworkCallback() {
            private var last = ""
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                val kind = when {
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "komórkowa"
                    else -> "inna"
                }
                note(kind + if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) "" else ", bez dostępu do internetu")
            }
            override fun onLost(network: Network) = note("brak")
            private fun note(text: String) {
                if (text == last) return
                last = text
                BrowserLogs.event(LogKind.SYSTEM, null, "połączenie: $text", problem = text == "brak")
            }
        }
        runCatching { context.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(callback, on) }
            .onSuccess { network = callback }.logged("nasłuch połączenia")
    }

    private fun watchWindows(context: Context) {
        val application = context as? Application ?: return
        (application as? ClintApplication)?.currentActivity?.let(::watch)
        lifecycle = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                watch(activity)
                BrowserLogs.event(LogKind.ACTION, null, "ekran ${activity.javaClass.simpleName} na wierzchu")
            }
            override fun onActivityPaused(activity: Activity) {
                unwatch(activity)
                BrowserLogs.event(LogKind.ACTION, null, "ekran ${activity.javaClass.simpleName} schowany")
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        }.also(application::registerActivityLifecycleCallbacks)
    }

    private fun watch(activity: Activity) {
        val window = activity.window ?: return
        val on = handler ?: return
        if (window in windows) return
        val listener = UiFrames(1000f / refreshRate(activity))
        runCatching { window.addOnFrameMetricsAvailableListener(listener, on) }
            .onSuccess { windows[window] = listener }.logged("pomiar klatek interfejsu")
    }

    private fun unwatch(activity: Activity) {
        val window = activity.window ?: return
        val listener = windows.remove(window) ?: return
        runCatching { window.removeOnFrameMetricsAvailableListener(listener) }
        handler?.post(listener::report)
    }

    /** Klatki samego interfejsu aplikacji (menu, paski, listy). Obraz strony rysuje silnik i mierzy go [LogEngine]. */
    private class UiFrames(private val frameMs: Float) : Window.OnFrameMetricsAvailableListener {
        private var from = 0L
        private var last = 0L
        private var count = 0
        private var late = 0
        private var longest = 0L
        private var missed = 0

        override fun onFrameMetricsAvailable(window: Window, metrics: FrameMetrics, dropped: Int) {
            // Pierwsza klatka okna zawsze trwa długo.
            if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return
            val now = System.nanoTime() / 1_000_000
            // Interfejs stał, więc wcześniejszy ruch to osobny wpis.
            if (count > 0 && (now - from >= UI_EVERY_MS || now - last >= UI_BREAK_MS)) report()
            if (count == 0) from = now
            last = now
            missed += dropped
            val total = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            val limit = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) metrics.getMetric(FrameMetrics.DEADLINE) else (frameMs * 1_000_000).toLong()
            count++
            if (total > limit) late++
            longest = maxOf(longest, total / 1_000_000)
        }

        fun report() {
            if (count == 0) return
            val percent = late * 100 / count
            if (count >= MIN_FRAMES || longest >= LONG_FRAME_MS) {
                BrowserLogs.event(
                    LogKind.UI, null,
                    "${last - from} ms: $count klatek, spóźnione $late ($percent%), najdłuższa $longest ms" + if (missed > 0) ", niezmierzone $missed" else "",
                    problem = longest >= PROBLEM_FRAME_MS || (count >= MIN_FRAMES && percent >= PROBLEM_PERCENT)
                )
            }
            count = 0
            late = 0
            longest = 0
            missed = 0
        }
    }

    private class SystemSampler(private val context: Context) {
        private val activities = context.getSystemService(ActivityManager::class.java)
        private val power = context.getSystemService(PowerManager::class.java)
        private var lastState = ""

        fun sample() {
            val memory = ActivityManager.MemoryInfo().also(activities::getMemoryInfo)
            val runtime = Runtime.getRuntime()
            BrowserLogs.event(
                LogKind.SYSTEM, null,
                "aplikacja: Java ${(runtime.totalMemory() - runtime.freeMemory()) / MB} z ${runtime.maxMemory() / MB} MB, " +
                    "kod natywny ${Debug.getNativeHeapAllocatedSize() / MB} MB; telefon: wolne ${memory.availMem / MB} z ${memory.totalMem / MB} MB; " +
                    "karty ${TabPerfStats.tabs}, aktywne ${TabPerfStats.liveSessions}",
                problem = memory.lowMemory
            )
            val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) power.currentThermalStatus else -1
            val degrees = (battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10
            val state = listOfNotNull(
                "bateria ${battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)}%, $degrees°C",
                "ładowanie".takeIf { (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0 },
                "oszczędzanie baterii".takeIf { power.isPowerSaveMode },
                thermal.takeIf { it >= 0 }?.let { "nagrzanie $it z 6" },
                "ekran ${Math.round(refreshRate(context))} Hz"
            ).joinToString()
            if (state == lastState) return
            lastState = state
            BrowserLogs.event(LogKind.SYSTEM, null, state, problem = thermal >= HOT)
        }
    }

    private const val MIN_FRAMES = 10
    private const val LONG_FRAME_MS = 100
    private const val PROBLEM_FRAME_MS = 300
    private const val PROBLEM_PERCENT = 15
    private const val HOT = 2
}
