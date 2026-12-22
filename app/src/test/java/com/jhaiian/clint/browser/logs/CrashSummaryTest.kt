package com.jhaiian.clint.browser.logs

import org.junit.Assert.assertEquals
import org.junit.Test

class CrashSummaryTest {
    @Test fun nazwyProcesow() {
        assertEquals("główny", LogExits.processLabel("io.example.app"))
        assertEquals("gpu", LogExits.processLabel("io.example.app:gpu_disable_art_image_"))
        assertEquals("strony (isolatedTab12)", LogExits.processLabel("io.example.app:isolatedTab12_disable_art_image_:org.mozilla.gecko.Service\$isolatedTab12"))
    }

    @Test fun raportSilnika() {
        val report = "BrowserG ENGINE CRASH REPORT\nApp Version   : 0.9.70 (build 79)\nProcess Type  : content\nCrash Reason  : MOZ_CRASH(oom)\n"
        assertEquals("wersja 0.9.70 (build 79), silnik, proces content, MOZ_CRASH(oom)", CrashSummary.of(report))
    }

    @Test fun bladWTleBezTresciKomunikatu() {
        val report = "BrowserG NON-FATAL COROUTINE EXCEPTION\nApp Version   : 0.9.70 (build 79)\n\n--- STACK TRACE ---\n" +
            "java.lang.IllegalStateException: tajne https://example.com/a\n\tat java.util.X.y(X.java:1)\n\tat com.jhaiian.clint.tabs.TabStore.save(TabStore.kt:12)\n"
        assertEquals("wersja 0.9.70 (build 79), zadanie w tle, IllegalStateException, w TabStore.save", CrashSummary.of(report))
    }
}
