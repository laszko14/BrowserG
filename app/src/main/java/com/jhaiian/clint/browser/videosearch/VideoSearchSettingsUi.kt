package com.jhaiian.clint.browser.videosearch

import android.content.SharedPreferences
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.webview.ClintWebView
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Daje wyszukiwarce dostęp do otwartej karty przeglądarki (dla „Dodaj bieżącą stronę”) i do otwierania filmów w tle. Ustawia MainActivity. */
internal object VideoSearchBridge {
    @Volatile var activeView: (() -> ClintWebView?)? = null
    @Volatile var tabs: FilmTabs? = null
}

/** Edytowana strona: [source] z id ustawionym na pusty ciąg oznacza nową. */
private data class SourceDraft(val source: SearchSource, val isNew: Boolean)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VideoSearchSettingsContent(prefs: SharedPreferences, onBack: () -> Unit, tester: VideoSearchEngine? = null) {
    val colors = LocalClintColors.current
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(VideoSearchPrefs.isEnabled(prefs)) }
    var sources by remember { mutableStateOf(VideoSearchPrefs.sources(prefs)) }
    var limit by remember { mutableStateOf(VideoSearchPrefs.limitSetting(prefs)) }
    var pages by remember { mutableStateOf(VideoSearchPrefs.pagesSetting(prefs)) }
    val cacheContext = androidx.compose.ui.platform.LocalContext.current
    var parallel by remember { mutableStateOf(VideoSearchPrefs.parallel(prefs)) }
    var fillDurations by remember { mutableStateOf(VideoSearchPrefs.fillDurations(prefs)) }
    var readTags by remember { mutableStateOf(VideoSearchPrefs.readTags(prefs)) }
    var useSections by remember { mutableStateOf(VideoSearchPrefs.useSections(prefs)) }
    var fastAccept by remember { mutableStateOf(VideoSearchPrefs.fastAccept(prefs)) }
    var fastFetch by remember { mutableStateOf(VideoSearchPrefs.fastFetch(prefs)) }
    var twoPages by remember { mutableStateOf(VideoSearchPrefs.twoPages(prefs)) }
    var useCache by remember { mutableStateOf(VideoSearchPrefs.useCache(prefs)) }
    var lightTabs by remember { mutableStateOf(VideoSearchPrefs.lightTabs(prefs)) }
    var sensitivity by remember { mutableStateOf(VideoSearchPrefs.sensitivity(prefs)) }
    var merge by remember { mutableStateOf(VideoSearchPrefs.mergeConfig(prefs)) }
    var defaultSort by remember { mutableStateOf(VideoSearchPrefs.defaultSort(prefs)) }
    var draft by remember { mutableStateOf<SourceDraft?>(null) }
    var deleteTarget by remember { mutableStateOf<SearchSource?>(null) }
    var testTarget by remember { mutableStateOf<SearchSource?>(null) }
    var addAddress by remember { mutableStateOf(false) }
    // Zmiana po „Zapomnij”, żeby wiersze stron odczytały nauczony sposób na nowo.
    var learnedVersion by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }

    fun persist(list: List<SearchSource>) { sources = list; VideoSearchPrefs.saveSources(prefs, list) }

    val check = remember(tester) { tester?.let { SiteCheckModel(context, it, prefs, { sources }, ::persist) } }
    val test = remember(tester) { tester?.let { SiteTestModel(it, prefs) { sources } } }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    if (test?.open != null) {
        SiteTestScreen(test)
        return
    }
    if (check?.open != null) {
        SiteCheckScreen(check, prefs, onTest = { check.stop(); testTarget = it }, onManual = { origin ->
            check.close()
            draft = SourceDraft(SearchSource("", "", "$origin/search?q={q}"), isNew = true)
        })
        testTarget?.let { target -> SourceTestDialog(target, prefs, tester!!, onClose = { tester.cancel(); testTarget = null; learnedVersion++ }) }
        return
    }

    fun addCurrentPage() {
        val view = VideoSearchBridge.activeView?.invoke()
        val url = view?.url.orEmpty()
        if (view == null || !(url.startsWith("http://") || url.startsWith("https://"))) {
            Toast.makeText(context, R.string.video_search_add_current_none, Toast.LENGTH_SHORT).show()
            return
        }
        val script = context.assets.open("JavaScript/video_search_form.js").bufferedReader().use { it.readText() }
        view.evaluateJavascript(script) { raw ->
            val parsed = runCatching { if (raw.isNullOrEmpty() || raw == "null") null else JSONObject(raw) }.getOrNull()
            val host = runCatching { android.net.Uri.parse(url).host }.getOrNull()?.removePrefix("www.").orEmpty()
            val name = parsed?.optString("name").orEmpty().ifBlank { host }
            val detected = parsed?.optString("template").orEmpty()
            val origin = parsed?.optString("origin").orEmpty().ifBlank { "https://$host" }
            val template = detected.ifBlank { "$origin/search?q={q}" }
            if (detected.isBlank()) message = context.getString(R.string.video_search_source_detected_none)
            draft = SourceDraft(SearchSource("", name, template), isNew = true)
        }
    }

    Column(Modifier.fillMaxSize().background(colors.background)) {
        Row(Modifier.fillMaxWidth().height(52.dp).background(colors.surface).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = colors.onSurface) }
            Text(stringResource(R.string.video_search_settings_title), color = colors.onSurface, fontSize = 17.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                SettingRow(stringResource(R.string.video_search_enabled_title), stringResource(R.string.video_search_enabled_summary)) {
                    Switch(checked = enabled, onCheckedChange = { enabled = it; prefs.edit().putBoolean(VideoSearchPrefs.PREF_ENABLED, it).apply() })
                }
            }
            item { SectionTitle(stringResource(R.string.video_search_sources_title)) }
            if (sources.isEmpty()) item {
                Text(stringResource(R.string.video_search_sources_empty), color = colors.secondaryText, fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            }
            items(sources, key = { it.id }) { s ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.name, color = colors.onSurface, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(s.host.ifEmpty { s.template }, color = colors.secondaryText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val profile = remember(s.id, check?.version) { SiteProfileStore.get(prefs, s.id) }
                        if (check?.running == s.id) Text(stringResource(R.string.video_search_check_running), color = colors.primary, fontSize = 11.sp)
                        else profile?.let { CheckTrace(it) }
                        // Sposób przechodzenia dalej, którego strona się nauczyła, z możliwością zapomnienia (np. po błędnym zgadnięciu).
                        val learned = remember(s.id, learnedVersion, check?.version) { VideoSearchPrefs.learnedPaging(prefs, s.id) }
                        if (learned != null && s.mode == PagingMode.AUTO) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val detail = learned.pattern?.template?.substringAfter("://")?.substringAfter('/', "")?.let { "/$it" }.orEmpty()
                                Text(stringResource(R.string.video_search_learned_method, modeLabel(learned.mode) + if (detail.isNotEmpty()) " $detail" else ""),
                                    color = colors.secondaryText, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                Text(stringResource(R.string.video_search_learned_forget), color = colors.primary, fontSize = 11.sp,
                                    modifier = Modifier.clickable { VideoSearchPrefs.saveLearnedPaging(prefs, s.id, null); learnedVersion++ }.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                        }
                    }
                    Switch(checked = s.enabled, onCheckedChange = { on -> persist(sources.map { if (it.id == s.id) it.copy(enabled = on) else it }) })
                    if (check != null) {
                        IconButton(onClick = { check.show(s) }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Filled.PlayArrow, stringResource(R.string.video_search_check_title), tint = colors.iconTint, modifier = Modifier.size(20.dp))
                        }
                    }
                    if (test != null) {
                        IconButton(onClick = { check?.stop(); test.show(s) }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Filled.BugReport, stringResource(R.string.site_test_open), tint = colors.iconTint, modifier = Modifier.size(20.dp))
                        }
                    }
                    IconButton(onClick = { draft = SourceDraft(s, isNew = false) }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Filled.Edit, stringResource(R.string.video_search_source_edit), tint = colors.iconTint, modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = { deleteTarget = s }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Filled.Delete, stringResource(R.string.video_search_source_delete), tint = colors.colorError, modifier = Modifier.size(20.dp))
                    }
                }
            }
            item {
                FlowRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = ::addCurrentPage) { Text(stringResource(R.string.video_search_add_current), color = colors.primary) }
                    if (check != null && sources.any { it.enabled }) {
                        TextButton(onClick = { if (check.running != null) check.stop() else check.startAll() }) {
                            Text(check.batch?.let { (i, n) -> stringResource(R.string.video_search_check_all_running, i, n) } ?: stringResource(R.string.video_search_check_all), color = colors.primary)
                        }
                        if (check.running == null && check.hasLog(null)) {
                            TextButton(onClick = { copyCheckLog(context, check.log(null)) }) { Text(stringResource(R.string.video_search_copy_log), color = colors.primary) }
                        }
                    }
                    TextButton(onClick = { if (check != null) addAddress = true else draft = SourceDraft(SearchSource("", "", "https://"), isNew = true) }) {
                        Icon(Icons.Filled.Add, null, tint = colors.primary, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.video_search_add_manual), color = colors.primary)
                    }
                }
            }
            item { SectionTitle(stringResource(R.string.video_search_matching_title)) }
            item {
                NumberSetting(stringResource(R.string.video_search_limit_title), stringResource(R.string.video_search_limit_summary), limit, VideoSearchPrefs.MAX_LIMIT) {
                    limit = it; prefs.edit().putInt(VideoSearchPrefs.PREF_LIMIT, it).apply()
                }
            }
            item {
                NumberSetting(stringResource(R.string.video_search_pages_title), stringResource(R.string.video_search_pages_summary), pages, VideoSearchPrefs.MAX_PAGES) {
                    pages = it; prefs.edit().putInt(VideoSearchPrefs.PREF_PAGES, it).apply()
                }
            }
            item {
                SettingRow(stringResource(R.string.video_search_parallel_title), stringResource(R.string.video_search_parallel_summary)) {
                    Stepper(parallel.toString(), { parallel = (parallel - 1).coerceAtLeast(1); prefs.edit().putInt(VideoSearchPrefs.PREF_PARALLEL, parallel).apply() },
                        { parallel = (parallel + 1).coerceAtMost(4); prefs.edit().putInt(VideoSearchPrefs.PREF_PARALLEL, parallel).apply() })
                }
            }
            item {
                SettingRow(stringResource(R.string.video_search_sections_title), stringResource(R.string.video_search_sections_summary)) {
                    Switch(checked = useSections, onCheckedChange = { useSections = it; prefs.edit().putBoolean(VideoSearchPrefs.PREF_USE_SECTIONS, it).apply() })
                }
            }
            item {
                SettingRow(stringResource(R.string.video_search_fast_title), stringResource(R.string.video_search_fast_summary)) {
                    Switch(checked = fastAccept, onCheckedChange = { fastAccept = it; prefs.edit().putBoolean(VideoSearchPrefs.PREF_FAST_ACCEPT, it).apply() })
                }
            }
            item {
                SettingRow(stringResource(R.string.video_search_fetch_title), stringResource(R.string.video_search_fetch_summary)) {
                    Switch(checked = fastFetch, onCheckedChange = { fastFetch = it; prefs.edit().putBoolean(VideoSearchPrefs.PREF_FAST_FETCH, it).apply() })
                }
            }
            item {
                SettingRow(stringResource(R.string.video_search_two_pages_title), stringResource(R.string.video_search_two_pages_summary)) {
                    Switch(checked = twoPages, onCheckedChange = { twoPages = it; prefs.edit().putBoolean(VideoSearchPrefs.PREF_TWO_PAGES, it).apply() })
                }
            }
            item {
                SettingRow(stringResource(R.string.video_search_cache_title), stringResource(R.string.video_search_cache_summary)) {
                    Switch(checked = useCache, onCheckedChange = { useCache = it; prefs.edit().putBoolean(VideoSearchPrefs.PREF_CACHE, it).apply(); if (!it) VideoSearchCache.clear(cacheContext) })
                }
            }
            item {
                SettingRow(stringResource(R.string.video_search_light_title), stringResource(R.string.video_search_light_summary)) {
                    Switch(checked = lightTabs, onCheckedChange = { lightTabs = it; prefs.edit().putBoolean(VideoSearchPrefs.PREF_LIGHT_TABS, it).apply() })
                }
            }
            item {
                SettingRow(stringResource(R.string.video_search_tags_setting), stringResource(R.string.video_search_tags_setting_summary)) {
                    Switch(checked = readTags, onCheckedChange = { readTags = it; prefs.edit().putBoolean(VideoSearchPrefs.PREF_READ_TAGS, it).apply() })
                }
            }
            item {
                SettingRow(stringResource(R.string.video_search_fill_title), stringResource(R.string.video_search_fill_summary)) {
                    Switch(checked = fillDurations, onCheckedChange = { fillDurations = it; prefs.edit().putBoolean(VideoSearchPrefs.PREF_FILL_DURATIONS, it).apply() })
                }
            }
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(stringResource(R.string.video_search_sensitivity_title), color = colors.onSurface, fontSize = 15.sp)
                    Text(stringResource(R.string.video_search_sensitivity_summary), color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0 to R.string.video_search_sensitivity_strict, 1 to R.string.video_search_sensitivity_normal, 2 to R.string.video_search_sensitivity_loose).forEach { (value, label) ->
                            val selected = sensitivity == value
                            val shape = RoundedCornerShape(50)
                            Box(
                                Modifier.clip(shape).background(if (selected) colors.primary.copy(alpha = 0.18f) else androidx.compose.ui.graphics.Color.Transparent)
                                    .border(1.dp, if (selected) colors.primary else colors.divider, shape)
                                    .clickable { sensitivity = value; prefs.edit().putInt(VideoSearchPrefs.PREF_SENSITIVITY, value).apply() }
                                    .padding(horizontal = 14.dp, vertical = 7.dp)
                            ) { Text(stringResource(label), color = if (selected) colors.primary else colors.onSurface, fontSize = 13.sp) }
                        }
                    }
                }
            }
            item { SectionTitle(stringResource(R.string.video_search_merge_settings_title)) }
            item {
                SettingRow(stringResource(R.string.video_search_merge_enabled_title), stringResource(R.string.video_search_merge_enabled_summary)) {
                    Switch(checked = merge.enabled, onCheckedChange = { VideoSearchPrefs.setMergeEnabled(prefs, it); merge = VideoSearchPrefs.mergeConfig(prefs) })
                }
            }
            item {
                ChipChoice(
                    stringResource(R.string.video_search_merge_criterion_title), stringResource(R.string.video_search_merge_criterion_summary),
                    listOf(MergeCriterion.NAME.ordinal to R.string.video_search_merge_name, MergeCriterion.DURATION.ordinal to R.string.video_search_merge_duration,
                        MergeCriterion.BOTH.ordinal to R.string.video_search_merge_both),
                    merge.criterion.ordinal
                ) { prefs.edit().putInt(VideoSearchPrefs.PREF_MERGE_CRITERION, it).apply(); merge = VideoSearchPrefs.mergeConfig(prefs) }
            }
            item {
                ChipChoice(
                    stringResource(R.string.video_search_merge_title_level_title), stringResource(R.string.video_search_merge_title_level_summary),
                    MERGE_LEVELS, merge.titleLevel
                ) { prefs.edit().putInt(VideoSearchPrefs.PREF_MERGE_TITLE_LEVEL, it).apply(); merge = VideoSearchPrefs.mergeConfig(prefs) }
            }
            item {
                ChipChoice(
                    stringResource(R.string.video_search_merge_duration_level_title), stringResource(R.string.video_search_merge_duration_level_summary),
                    MERGE_LEVELS, merge.durationLevel
                ) { prefs.edit().putInt(VideoSearchPrefs.PREF_MERGE_DURATION_LEVEL, it).apply(); merge = VideoSearchPrefs.mergeConfig(prefs) }
            }
            item {
                val noneLabel = stringResource(R.string.video_search_merge_preferred_none)
                DialogChoice(
                    stringResource(R.string.video_search_merge_preferred_title),
                    listOf("" to noneLabel) + sources.map { it.id to it.name }, merge.preferredSourceId
                ) { prefs.edit().putString(VideoSearchPrefs.PREF_MERGE_PREFERRED, it).apply(); merge = VideoSearchPrefs.mergeConfig(prefs) }
            }
            item {
                DialogChoice(
                    stringResource(R.string.video_search_default_sort_title),
                    listOf(
                        ResultSort.RELEVANCE to R.string.video_search_sort_relevance,
                        ResultSort.DATE_DESC to R.string.video_search_sort_newest, ResultSort.DATE_ASC to R.string.video_search_sort_oldest,
                        ResultSort.DURATION_DESC to R.string.video_search_sort_longest,
                        ResultSort.DURATION_ASC to R.string.video_search_sort_shortest, ResultSort.SOURCES_DESC to R.string.video_search_sort_sources,
                        ResultSort.SOURCE to R.string.video_search_sort_site
                    ).map { it.first.name to stringResource(it.second) }, defaultSort.name
                ) { prefs.edit().putString(VideoSearchPrefs.PREF_DEFAULT_SORT, it).apply(); defaultSort = VideoSearchPrefs.defaultSort(prefs) }
            }
            item { SectionTitle(stringResource(R.string.video_search_data_title)) }
            item {
                ActionRow(stringResource(R.string.video_search_history_clear)) {
                    VideoSearchPrefs.clearHistory(prefs)
                    Toast.makeText(context, R.string.video_search_history_cleared, Toast.LENGTH_SHORT).show()
                }
            }
            item {
                ActionRow(stringResource(R.string.video_search_clear_separated)) {
                    VideoSearchPrefs.saveNotSame(context, NotSame.EMPTY)
                    Toast.makeText(context, R.string.video_search_separated_cleared, Toast.LENGTH_SHORT).show()
                }
            }
            item {
                ActionRow(stringResource(R.string.video_search_clear_results)) {
                    VideoSearchPrefs.clearLast(context)
                    Toast.makeText(context, R.string.video_search_results_cleared, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    draft?.let { d ->
        SourceDialog(d, prefs, onCancel = { draft = null }, onSave = { saved ->
            draft = null
            val list = if (d.isNew) sources + saved.copy(id = VideoSearchPrefs.newId())
            else sources.map { if (it.id == saved.id) saved else it }
            // Inny adres wyszukiwania albo ręczny tryb: wykryty wcześniej sposób paginacji przestaje obowiązywać.
            if (!d.isNew && saved.template != d.source.template) VideoSearchPrefs.forgetSource(prefs, saved.id)
            else if (!d.isNew && saved.mode != PagingMode.AUTO) VideoSearchPrefs.saveLearnedPaging(prefs, saved.id, null)
            persist(list)
        })
    }
    testTarget?.let { target ->
        if (tester != null) SourceTestDialog(target, prefs, tester, onClose = { tester.cancel(); testTarget = null; learnedVersion++ })
    }
    if (addAddress && check != null) {
        AddressDialog(onCancel = { addAddress = false }, onManual = { addAddress = false; draft = SourceDraft(SearchSource("", "", "https://"), isNew = true) }) { text ->
            check.add(text).also { if (it) addAddress = false }
        }
    }
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = colors.popupBackground,
            title = { Text(stringResource(R.string.video_search_source_delete), color = colors.popupText, fontSize = 18.sp) },
            text = { Text(stringResource(R.string.video_search_source_delete_message, target.name), color = colors.popupText, fontSize = 14.sp) },
            confirmButton = {
                TextButton(onClick = {
                    persist(sources.filter { it.id != target.id })
                    VideoSearchPrefs.forgetSource(prefs, target.id)
                    VideoSearchPrefs.selectedIds(prefs)?.let { VideoSearchPrefs.saveSelected(prefs, it - target.id) }
                    deleteTarget = null
                }) { Text(stringResource(R.string.video_search_source_delete), color = colors.colorError) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.action_cancel), color = colors.primary) } }
        )
    }
    message?.let { text ->
        AlertDialog(
            onDismissRequest = { message = null },
            containerColor = colors.popupBackground,
            text = { Text(text, color = colors.popupText, fontSize = 14.sp) },
            confirmButton = { TextButton(onClick = { message = null }) { Text(stringResource(R.string.video_search_ok), color = colors.primary) } }
        )
    }
}

/** Wybór jednej z kilku opcji w rzędzie przycisków; [options] to pary (wartość, napis). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipChoice(title: String, summary: String, options: List<Pair<Int, Int>>, current: Int, onPick: (Int) -> Unit) {
    val colors = LocalClintColors.current
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title, color = colors.onSurface, fontSize = 15.sp)
        Text(summary, color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (value, label) ->
                val selected = current == value
                val shape = RoundedCornerShape(50)
                Box(
                    Modifier.clip(shape).background(if (selected) colors.primary.copy(alpha = 0.18f) else androidx.compose.ui.graphics.Color.Transparent)
                        .border(1.dp, if (selected) colors.primary else colors.divider, shape)
                        .clickable { onPick(value) }.padding(horizontal = 12.dp, vertical = 7.dp)
                ) { Text(stringResource(label), color = if (selected) colors.primary else colors.onSurface, fontSize = 13.sp) }
            }
        }
    }
}

/** Wybór z dłuższej listy w oknie: wiersz pokazuje tytuł i bieżący wybór. */
@Composable
private fun DialogChoice(title: String, options: List<Pair<String, String>>, current: String, onPick: (String) -> Unit) {
    val colors = LocalClintColors.current
    var open by remember { mutableStateOf(false) }
    val label = options.firstOrNull { it.first == current }?.second ?: options.firstOrNull()?.second.orEmpty()
    Column(Modifier.fillMaxWidth().clickable { open = true }.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(title, color = colors.onSurface, fontSize = 15.sp)
        Text(label, color = colors.primary, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            containerColor = colors.popupBackground,
            title = { Text(title, color = colors.popupText, fontSize = 18.sp) },
            text = {
                Column {
                    options.forEach { (value, text) ->
                        Text(
                            text, color = if (value == current) colors.primary else colors.popupText, fontSize = 15.sp,
                            fontWeight = if (value == current) FontWeight.Medium else FontWeight.Normal,
                            modifier = Modifier.fillMaxWidth().clickable { open = false; onPick(value) }.padding(vertical = 12.dp)
                        )
                    }
                }
            },
            confirmButton = {}
        )
    }
}

/** „Dodaj stronę”: wystarczy adres, wyszukiwarkę strony aplikacja znajdzie sama. [onAdd] zwraca false, gdy to nie adres. */
@Composable
private fun AddressDialog(onCancel: () -> Unit, onManual: () -> Unit, onAdd: (String) -> Boolean) {
    val colors = LocalClintColors.current
    var text by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = colors.popupBackground,
        title = { Text(stringResource(R.string.video_search_add_title), color = colors.popupText, fontSize = 18.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = text, onValueChange = { text = it.trim().take(300); wrong = false }, singleLine = true, isError = wrong, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.video_search_add_address)) }, placeholder = { Text("strona.pl") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                Text(stringResource(if (wrong) R.string.video_search_add_wrong else R.string.video_search_add_help), color = if (wrong) colors.colorError else colors.secondaryText, fontSize = 12.sp)
                Text(stringResource(R.string.video_search_check_manual), color = colors.primary, fontSize = 13.sp, modifier = Modifier.clickable(onClick = onManual).padding(vertical = 4.dp))
            }
        },
        confirmButton = {
            TextButton(enabled = text.isNotEmpty(), onClick = { wrong = !onAdd(text) }) {
                Text(stringResource(R.string.video_search_add_find), color = if (text.isNotEmpty()) colors.primary else colors.secondaryText)
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel), color = colors.primary) } }
    )
}

@Composable
private fun SourceDialog(d: SourceDraft, prefs: SharedPreferences, onCancel: () -> Unit, onSave: (SearchSource) -> Unit) {
    val colors = LocalClintColors.current
    var name by remember(d) { mutableStateOf(d.source.name) }
    var template by remember(d) { mutableStateOf(d.source.template) }
    var mode by remember(d) { mutableStateOf(d.source.mode) }
    var start by remember(d) { mutableStateOf(d.source.pageStart) }
    var trustOrder by remember(d) { mutableStateOf(d.source.trustOrder) }
    var alwaysTab by remember(d) { mutableStateOf(d.source.alwaysTab) }
    var person by remember(d) { mutableStateOf(d.source.personTemplate) }
    var tag by remember(d) { mutableStateOf(d.source.tagTemplate) }
    var studio by remember(d) { mutableStateOf(d.source.studioTemplate) }
    var sections by remember(d) { mutableStateOf(if (d.isNew) emptyMap() else SectionKind.entries.associateWith { VideoSearchPrefs.section(prefs, d.source.id, it).template }.filterValues { it.isNotEmpty() }) }
    var fields by remember(d) { mutableStateOf(!d.isNew && SiteFieldsStore.get(prefs, d.source.id) != SiteFields()) }
    var stepText by remember(d) { mutableStateOf(d.source.pageStep.toString()) }
    var learned by remember(d) { mutableStateOf(if (d.isNew) null else VideoSearchPrefs.learnedPaging(prefs, d.source.id)) }
    val sectionsValid = listOf(person, tag, studio).all { it.isEmpty() || SectionPatterns.isValid(it) }
    val valid = VideoSearchPrefs.isValidTemplate(template)
    val step = stepText.toIntOrNull()?.coerceIn(1, 1000) ?: 1
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = colors.popupBackground,
        title = { Text(stringResource(if (d.isNew) R.string.video_search_add_manual else R.string.video_search_source_edit), color = colors.popupText, fontSize = 18.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it.take(40) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.video_search_source_name)) })
                OutlinedTextField(value = template, onValueChange = { template = it.trim().take(500) }, modifier = Modifier.fillMaxWidth(), maxLines = 3,
                    label = { Text(stringResource(R.string.video_search_source_template)) },
                    placeholder = { Text(stringResource(R.string.video_search_source_template_hint)) }, isError = template.isNotEmpty() && !valid)
                Text(stringResource(if (valid || template.isEmpty()) R.string.video_search_source_template_help else R.string.video_search_source_invalid),
                    color = if (valid || template.isEmpty()) colors.secondaryText else colors.colorError, fontSize = 12.sp)
                Text(stringResource(R.string.video_search_mode_title), color = colors.popupText, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                Text(stringResource(R.string.video_search_mode_summary), color = colors.secondaryText, fontSize = 12.sp)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PagingMode.entries.forEach { m -> SmallChip(modeLabel(m), mode == m) { mode = m } }
                }
                if (mode == PagingMode.URL && !template.contains("{page}")) {
                    Text(stringResource(R.string.video_search_mode_url_hint), color = colors.secondaryText, fontSize = 12.sp)
                }
                if (template.contains("{page}")) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.video_search_page_start), color = colors.popupText, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        SmallChip("0", start == 0) { start = 0 }
                        SmallChip("1", start == 1) { start = 1 }
                    }
                    OutlinedTextField(value = stepText, onValueChange = { v -> stepText = v.filter { it.isDigit() }.take(4) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.video_search_page_step)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Text(stringResource(R.string.video_search_page_step_help), color = colors.secondaryText, fontSize = 12.sp)
                }
                Row(Modifier.fillMaxWidth().clickable { trustOrder = !trustOrder }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(stringResource(R.string.video_search_trust_order), color = colors.popupText, fontSize = 14.sp)
                        Text(stringResource(R.string.video_search_trust_order_help), color = colors.secondaryText, fontSize = 12.sp)
                    }
                    Switch(checked = trustOrder, onCheckedChange = { trustOrder = it })
                }
                Row(Modifier.fillMaxWidth().clickable { alwaysTab = !alwaysTab }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(stringResource(R.string.video_search_always_tab), color = colors.popupText, fontSize = 14.sp)
                        Text(stringResource(R.string.video_search_always_tab_help), color = colors.secondaryText, fontSize = 12.sp)
                    }
                    Switch(checked = alwaysTab, onCheckedChange = { alwaysTab = it })
                }
                listOf(
                    Triple(SectionKind.PERSON, R.string.video_search_section_person, person), Triple(SectionKind.TAG, R.string.video_search_section_tag, tag), Triple(SectionKind.STUDIO, R.string.video_search_section_studio, studio)
                ).forEach { (kind, label, value) ->
                    OutlinedTextField(value = value, onValueChange = { v -> v.trim().take(500).let { when (kind) { SectionKind.PERSON -> person = it; SectionKind.TAG -> tag = it; SectionKind.STUDIO -> studio = it } } },
                        modifier = Modifier.fillMaxWidth(), maxLines = 3, label = { Text(stringResource(label)) },
                        placeholder = { Text(sections[kind] ?: "https://…/{name}/") }, isError = value.isNotEmpty() && !SectionPatterns.isValid(value))
                }
                Text(stringResource(R.string.video_search_section_help), color = if (sectionsValid) colors.secondaryText else colors.colorError, fontSize = 12.sp)
                if (sections.isNotEmpty() || fields) {
                    TextButton(onClick = { SectionKind.entries.forEach { VideoSearchPrefs.saveSection(prefs, d.source.id, it, null) }; SiteFieldsStore.save(prefs, d.source.id, null); fields = false; sections = emptyMap() }) {
                        Text(stringResource(R.string.video_search_section_forget), color = colors.primary, fontSize = 12.sp)
                    }
                }
                learned?.let { l ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.video_search_learned, modeLabel(l.mode)), color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { VideoSearchPrefs.saveLearnedPaging(prefs, d.source.id, null); learned = null }) {
                            Text(stringResource(R.string.video_search_learned_forget), color = colors.primary, fontSize = 12.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid && sectionsValid, onClick = {
                val fallback = runCatching { android.net.Uri.parse(template.replace("{q}", "x")).host }.getOrNull()?.removePrefix("www.").orEmpty()
                onSave(d.source.copy(name = name.trim().ifEmpty { fallback.ifEmpty { template } }, template = template.trim(), mode = mode, pageStart = start, pageStep = step, trustOrder = trustOrder,
                    personTemplate = person, tagTemplate = tag, studioTemplate = studio, alwaysTab = alwaysTab))
            }) { Text(stringResource(R.string.video_search_save), color = if (valid && sectionsValid) colors.primary else colors.secondaryText) }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel), color = colors.primary) } }
    )
}

@Composable
private fun SmallChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.clip(shape).background(if (selected) colors.primary.copy(alpha = 0.18f) else androidx.compose.ui.graphics.Color.Transparent)
            .border(1.dp, if (selected) colors.primary else colors.divider, shape)
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp)
    ) { Text(text, color = if (selected) colors.primary else colors.popupText, fontSize = 12.sp, maxLines = 1) }
}

/**
 * Test jednej strony: wpisujesz frazę, aplikacja czyta kilka stron wyników bez filtra trafności i pokazuje, ile nowych
 * wyników dała każda kolejna strona, jakim sposobem do niej przeszła i dlaczego skończyła. Log można skopiować.
 */
@Composable
private fun SourceTestDialog(source: SearchSource, prefs: SharedPreferences, engine: VideoSearchEngine, onClose: () -> Unit) {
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

    AlertDialog(
        onDismissRequest = onClose,
        containerColor = colors.popupBackground,
        title = { Text(stringResource(R.string.video_search_test_title, source.name), color = colors.popupText, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(value = query, onValueChange = { query = it.take(100) }, singleLine = true, enabled = !running,
                    modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.video_search_test_query)) })
                reports.forEach { r ->
                    Text(
                        if (r.mode == null) stringResource(R.string.video_search_test_page_first, r.fresh)
                        else stringResource(R.string.video_search_test_page, r.page, r.fresh, modeLabel(r.mode)),
                        color = colors.popupText, fontSize = 13.sp
                    )
                }
                if (running) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = colors.primary)
                        Text(state?.let { stringResource(R.string.video_search_test_running_page, it.page.coerceAtLeast(1)) } ?: stringResource(R.string.video_search_test_running),
                            color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
                    }
                } else if (started) {
                    val p = state
                    val mode = p?.mode?.let { modeLabel(it) } ?: stringResource(R.string.video_search_test_none)
                    val reason = p?.let { reasonLabel(it.reason) } ?: stringResource(R.string.video_search_test_none)
                    Text(stringResource(R.string.video_search_test_summary, mode, reason), color = colors.popupText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    if (log.isNotEmpty()) {
                        Text(stringResource(R.string.video_search_copy_log), color = colors.primary, fontSize = 13.sp, modifier = Modifier.clickable {
                            val raw = "BrowserG video search test (adresy, nazwa strony i zapytanie ukryte)\n[${source.name}] ${source.template} mode=${source.mode}\nquery: {q} (${runQuery.length} znaków)\n" + log.joinToString("\n") { "  $it" }
                            val text = VideoSearchLogRedactor(runQuery, listOf(source.name to source.template)).redact(raw)
                            (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                                .setPrimaryClip(android.content.ClipData.newPlainText("BrowserG log", text))
                            Toast.makeText(context, R.string.video_search_log_copied, Toast.LENGTH_SHORT).show()
                        }.padding(vertical = 4.dp))
                    }
                    Text(stringResource(if (sampling) R.string.video_search_sample_running else R.string.video_search_sample_save),
                        color = if (sampling) colors.secondaryText else colors.primary, fontSize = 13.sp,
                        modifier = Modifier.clickable(enabled = !sampling) { saveSample() }.padding(vertical = 4.dp))
                    Text(sampleNote ?: stringResource(R.string.video_search_sample_help), color = colors.secondaryText, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !running && !sampling && query.isNotBlank(), onClick = { start() }) {
                Text(stringResource(R.string.video_search_test_start), color = if (!running && !sampling) colors.primary else colors.secondaryText)
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.video_search_test_close), color = colors.primary) } }
    )
}

@Composable
private fun SectionTitle(text: String) {
    val colors = LocalClintColors.current
    Text(text, color = colors.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 4.dp))
}

@Composable
private fun SettingRow(title: String, summary: String, trailing: @Composable () -> Unit) {
    val colors = LocalClintColors.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = colors.onSurface, fontSize = 15.sp)
            Text(summary, color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
        }
        trailing()
    }
}

@Composable
private fun ActionRow(title: String, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    Text(title, color = colors.onSurface, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp))
}

@Composable
private fun Stepper(value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    val colors = LocalClintColors.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onMinus, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.Remove, null, tint = colors.iconTint) }
        Text(value, color = colors.onSurface, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 6.dp))
        IconButton(onClick = onPlus, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.Add, null, tint = colors.iconTint) }
    }
}

/** Stopnie łączenia tytułów i długości: od sztywnego do bardzo luźnego. */
private val MERGE_LEVELS = listOf(
    0 to R.string.video_search_level_strict, 1 to R.string.video_search_level_normal,
    2 to R.string.video_search_level_loose, 3 to R.string.video_search_level_very_loose
)

/** Liczba wpisywana ręcznie; 0 = bez limitu. Dotknięcie wiersza otwiera okno z polem i przełącznikiem „Bez limitu”. */
@Composable
private fun NumberSetting(title: String, summary: String, value: Int, max: Int, onChange: (Int) -> Unit) {
    val colors = LocalClintColors.current
    var open by remember { mutableStateOf(false) }
    val unlimitedLabel = stringResource(R.string.video_search_unlimited)
    Box(Modifier.clickable { open = true }) {
        SettingRow(title, summary) {
            Text(if (value == VideoSearchPrefs.UNLIMITED) unlimitedLabel else value.toString(), color = colors.primary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
    }
    if (!open) return
    var unlimited by remember { mutableStateOf(value == VideoSearchPrefs.UNLIMITED) }
    var text by remember { mutableStateOf(if (value == VideoSearchPrefs.UNLIMITED) "" else value.toString()) }
    val number = text.toIntOrNull()
    val valid = unlimited || (number != null && number in 1..max)
    AlertDialog(
        onDismissRequest = { open = false },
        containerColor = colors.popupBackground,
        title = { Text(title, color = colors.popupText, fontSize = 18.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = text, onValueChange = { t -> text = t.filter { it.isDigit() }.take(6) }, singleLine = true, enabled = !unlimited,
                    isError = !valid, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text(stringResource(R.string.video_search_number_range, max)) }, modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth().clickable { unlimited = !unlimited }, verticalAlignment = Alignment.CenterVertically) {
                    Text(unlimitedLabel, color = colors.popupText, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Switch(checked = unlimited, onCheckedChange = { unlimited = it })
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onChange(if (unlimited) VideoSearchPrefs.UNLIMITED else number ?: value)
                open = false
            }) { Text(stringResource(R.string.video_search_ok), color = if (valid) colors.primary else colors.secondaryText) }
        }
    )
}
