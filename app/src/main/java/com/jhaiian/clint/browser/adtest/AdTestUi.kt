package com.jhaiian.clint.browser.adtest

import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.logs.LogFiles
import com.jhaiian.clint.browser.logs.shareLog
import com.jhaiian.clint.browser.webview.ClintGecko
import com.jhaiian.clint.browser.webview.TabSwapGuard
import com.jhaiian.clint.crash.CrashHandler
import com.jhaiian.clint.extensions.ClintExtensions
import com.jhaiian.clint.extensions.ExtensionStatus
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlinx.coroutines.delay
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Gotowy wynik do pokazania po teście. [file] jest null, gdy zapis się nie udał. */
internal class AdTestResult(val summary: List<String>, val advice: List<String>, val file: File?, val inDownloads: Boolean)

private var result by mutableStateOf<AdTestResult?>(null)

/** Pasek widoczny podczas testu i okno z wynikiem. */
@Composable
internal fun AdTestUi(activity: MainActivity, modifier: Modifier = Modifier) {
    if (AdTest.running) RunningBar(activity, modifier)
    result?.let { shown -> ResultWindow(activity, shown) { result = null } }
}

@Composable
private fun RunningBar(activity: MainActivity, modifier: Modifier) {
    val colors = LocalClintColors.current
    var seconds by remember { mutableLongStateOf(0L) }
    LaunchedEffect(AdTest.startedElapsed) {
        while (true) {
            seconds = (SystemClock.elapsedRealtime() - AdTest.startedElapsed) / 1000
            delay(1000)
        }
    }
    Surface(modifier = modifier, shape = RoundedCornerShape(14.dp), color = colors.cardBackground, shadowElevation = 4.dp) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.ad_test_bar, seconds / 60, seconds % 60, AdTest.windowCount, AdTest.adCount),
                color = colors.secondaryText
            )
            TextButton(onClick = { activity.finishAdTest() }) { Text(stringResource(R.string.ad_test_stop)) }
        }
    }
}

@Composable
private fun ResultWindow(activity: MainActivity, shown: AdTestResult, onClose: () -> Unit) {
    val colors = LocalClintColors.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.ad_test_result)) },
        text = {
            SelectionContainer {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    shown.summary.forEach { Text(it, color = colors.onSurface) }
                    if (shown.advice.isNotEmpty()) {
                        Text(stringResource(R.string.ad_test_advice), color = colors.onSurface, fontWeight = FontWeight.SemiBold)
                        shown.advice.forEach { Text(it.trim(), color = colors.secondaryText) }
                    }
                    val saved = when {
                        shown.file == null -> R.string.logs_failed
                        shown.inDownloads -> R.string.ad_test_saved
                        else -> R.string.logs_saved_in_app
                    }
                    Text(stringResource(saved), color = colors.secondaryText)
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.logs_close)) } },
        dismissButton = {
            shown.file?.let { file -> TextButton(onClick = { activity.shareLog(file) }) { Text(stringResource(R.string.ad_test_share)) } }
        }
    )
}

/** Wczytuje bieżącą stronę od nowa i zaczyna test. */
internal fun MainActivity.beginAdTest() {
    val tab = tabManager.activeTab
    val page = tab?.webView?.url?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        ?.let { android.net.Uri.parse(it).host?.lowercase() }
    if (tab == null || page.isNullOrEmpty() || tab.isIncognito) {
        Toast.makeText(this, R.string.ad_test_needs_page, Toast.LENGTH_LONG).show()
        return
    }
    result = null
    AdTest.start(tab.webView, page, prefs.getBoolean("popup_extensions_first", true), prefs.getBoolean(TabSwapGuard.PREF, true))
}

private fun MainActivity.finishAdTest() {
    val app = applicationContext
    val settings = listOf(
        "Rozszerzenia obsługują okna: ${yesNo(prefs.getBoolean("popup_extensions_first", true))}, blokada okien bez dotknięcia: ${yesNo(prefs.getBoolean("popup_require_user_gesture", true))}, blokada podmiany karty: ${yesNo(prefs.getBoolean(TabSwapGuard.PREF, true))}",
        "Włączone dodatki: " + ClintExtensions.extensions.toList().filter { it.status == ExtensionStatus.ON }.joinToString { it.name }.ifEmpty { "żadne" }
    )
    AdTest.stop { data ->
        ClintGecko.io.execute {
            val report = AdTestReport(data)
            val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(Date(data.startedAt))
            val header = listOf("BrowserG: test reklam i okien", "Początek: ${stamp.replace('_', ' ')}") +
                CrashHandler.buildDeviceInfo(app).lines().filter { it.isNotBlank() } + settings
            val file = File(LogFiles.dir(app), "${LogFiles.AD_TEST_PREFIX}$stamp.txt")
            val saved = try {
                file.writeText(report.text(header))
                LogFiles.prune(app)
                true
            } catch (_: IOException) {
                false
            }
            val copied = saved && LogFiles.copyToDownloads(app, file)
            val shown = AdTestResult(report.summary(), report.advice(), file.takeIf { saved }, copied)
            ClintGecko.main.post { result = shown }
        }
    }
}

private fun yesNo(value: Boolean) = if (value) "tak" else "nie"
