package com.jhaiian.clint.browser.videosearch

import android.content.SharedPreferences
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Test jednej strony: wpisujesz frazę, aplikacja czyta kilka stron wyników bez filtra trafności i pokazuje, ile nowych
 * wyników dała każda kolejna strona, jakim sposobem do niej przeszła i dlaczego skończyła. Log można skopiować.
 */
@Composable
internal fun OwnTestSheet(source: SearchSource, prefs: SharedPreferences, engine: VideoSearchEngine, onClose: () -> Unit) {
    val colors = LocalClintColors.current
    val context = LocalContext.current
    var query by remember { mutableStateOf(VideoSearchPrefs.history(prefs).firstOrNull()?.let { SearchRequest(SearchForm.parse(it.query)).siteText } ?: "video") }
    var running by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(false) }
    var runQuery by remember { mutableStateOf("") }
    val reports = remember { mutableStateListOf<PageReport>() }
    val log = remember { mutableStateListOf<String>() }
    var state by remember { mutableStateOf<SourceProgress?>(null) }
    val pages = VideoSearchPrefs.pages(prefs).coerceIn(3, 10)
    val scope = rememberCoroutineScope()
    var sampling by remember { mutableStateOf(false) }
    var sample by remember { mutableStateOf<PageSample?>(null) }
    var sampleNote by remember { mutableStateOf<String?>(null) }
    val sampleSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val made = sample
        sample = null
        if (uri != null && made != null) scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)!!.use { it.write(made.json.toByteArray()) } }.isSuccess
            }
            sampleNote = context.getString(
                if (!saved) R.string.video_search_sample_failed else if (made.faithful) R.string.video_search_sample_saved else R.string.video_search_sample_saved_differs, made.items
            )
        }
    }

    fun saveSample() {
        sampling = true
        sampleNote = null
        engine.sample(source, runQuery) { made ->
            sampling = false
            sample = made
            if (made == null) sampleNote = context.getString(R.string.video_search_sample_failed)
            else runCatching { sampleSaver.launch("video-search-page.json") }.onFailure { sampleNote = context.getString(R.string.video_search_sample_failed) }
        }
    }

    fun start() {
        if (query.isBlank()) return
        reports.clear(); log.clear(); state = null
        running = true; started = true; runQuery = query.trim()
        engine.test(source, runQuery, pages, SearchListener(
            onProgress = { _, p -> state = p },
            onBatch = {},
            onFinished = { running = false },
            onPage = { _, r -> reports += r },
            onLog = { _, line -> if (log.size < 200) log += line }
        ))
    }

    val ready = !running && !sampling
    SearchSheet(stringResource(R.string.video_search_test_title, source.name), onClose, footer = { close ->
        SheetButton(stringResource(R.string.video_search_test_close), strong = false, modifier = Modifier.weight(1f)) { close(onClose) }
        SheetButton(stringResource(R.string.video_search_test_start), strong = true, enabled = ready && query.isNotBlank(), modifier = Modifier.weight(1f)) { start() }
    }) {
        EditBox(query, stringResource(R.string.video_search_test_query), stringResource(R.string.video_search_test_query), Modifier.padding(horizontal = 18.dp), enabled = !running) { query = it.take(100) }
        Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            reports.forEach { r ->
                Text(if (r.mode == null) stringResource(R.string.video_search_test_page_first, r.fresh) else stringResource(R.string.video_search_test_page, r.page, r.fresh, modeLabel(r.mode)), color = colors.popupText, fontSize = 14.5.sp)
            }
            if (running) Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.primary)
                Text(state?.let { stringResource(R.string.video_search_test_running_page, it.page.coerceAtLeast(1)) } ?: stringResource(R.string.video_search_test_running), color = colors.secondaryText, fontSize = 13.5.sp, modifier = Modifier.padding(start = 10.dp))
            } else if (started) {
                val none = stringResource(R.string.video_search_test_none)
                Text(stringResource(R.string.video_search_test_summary, state?.mode?.let { modeLabel(it) } ?: none, state?.let { reasonLabel(it.reason) } ?: none), color = colors.popupText, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
            }
        }
        if (started && !running) {
            if (log.isNotEmpty()) SheetAction(Icons.Filled.ContentCopy, stringResource(R.string.video_search_copy_log)) {
                val raw = "BrowserG video search test (adresy, nazwa strony i zapytanie ukryte)\n[${source.name}] ${source.template} mode=${source.mode}\nquery: {q} (${runQuery.length} znaków)\n" + log.joinToString("\n") { "  $it" }
                copyCheckLog(context, VideoSearchLogRedactor(runQuery, listOf(source.name to source.template)).redact(raw))
            }
            SheetAction(Icons.Filled.Save, stringResource(if (sampling) R.string.video_search_sample_running else R.string.video_search_sample_save)) { if (!sampling) saveSample() }
            FieldNote(sampleNote ?: stringResource(R.string.video_search_sample_help))
        }
    }
}
