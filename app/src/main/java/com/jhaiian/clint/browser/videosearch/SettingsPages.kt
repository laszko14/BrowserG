package com.jhaiian.clint.browser.videosearch

import android.content.SharedPreferences
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Language
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.jhaiian.clint.R

private fun toast(context: android.content.Context, text: Int) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

private val SORTS = listOf(
    ResultSort.RELEVANCE to R.string.video_search_sort_relevance, ResultSort.DATE_DESC to R.string.video_search_sort_newest, ResultSort.DATE_ASC to R.string.video_search_sort_oldest,
    ResultSort.DURATION_DESC to R.string.video_search_sort_longest, ResultSort.DURATION_ASC to R.string.video_search_sort_shortest,
    ResultSort.SOURCES_DESC to R.string.video_search_sort_sources, ResultSort.SOURCE to R.string.video_search_sort_site, ResultSort.RANDOM to R.string.video_search_sort_random
)

@Composable
private fun sortLabel(sort: ResultSort) = stringResource(SORTS.first { it.first == sort }.second)

@Composable
private fun numberLabel(value: Int) = if (value == VideoSearchPrefs.UNLIMITED) stringResource(R.string.video_search_unlimited) else value.toString()

/** Pierwszy ekran: przełącznik, działy z krótkim stanem oraz pamięć wyszukiwarki. */
@Composable
internal fun MainSettings(prefs: SharedPreferences, sources: List<SearchSource>, onBack: () -> Unit, onOpen: (SettingsPage) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(VideoSearchPrefs.isEnabled(prefs)) }
    var useCache by remember { mutableStateOf(VideoSearchPrefs.useCache(prefs)) }
    var askHistory by remember { mutableStateOf(false) }
    SettingsScreen(stringResource(R.string.video_search_settings_title), onBack) {
        SettingSwitch(stringResource(R.string.video_search_enabled_title), stringResource(R.string.video_search_enabled_summary), enabled) { enabled = it; prefs.edit().putBoolean(VideoSearchPrefs.PREF_ENABLED, it).apply() }
        SettingsDivider()
        SettingLink(stringResource(R.string.video_search_sites_title), sitesSummary(prefs, sources), Icons.Filled.Language) { onOpen(SettingsPage.SITES) }
        val limit = VideoSearchPrefs.limitSetting(prefs)
        SettingLink(stringResource(R.string.video_search_matching_title), stringResource(R.string.video_search_results_line,
            if (limit == VideoSearchPrefs.UNLIMITED) stringResource(R.string.video_search_unlimited) else stringResource(R.string.video_search_results_limit, limit),
            sortLabel(VideoSearchPrefs.defaultSort(prefs)).replaceFirstChar { it.lowercase() }), Icons.AutoMirrored.Filled.List) { onOpen(SettingsPage.RESULTS) }
        val merge = VideoSearchPrefs.mergeConfig(prefs)
        SettingLink(stringResource(R.string.video_search_merge_settings_title), stringResource(when {
            !merge.enabled -> R.string.video_search_merge_off
            merge.criterion == MergeCriterion.NAME -> R.string.video_search_merge_by_name
            merge.criterion == MergeCriterion.DURATION -> R.string.video_search_merge_by_duration
            else -> R.string.video_search_merge_by_both
        }), Icons.Filled.ContentCopy) { onOpen(SettingsPage.MERGE) }
        val parallel = VideoSearchPrefs.parallel(prefs)
        SettingLink(stringResource(R.string.video_search_speed_title), stringResource(if (VideoSearchPrefs.readTags(prefs)) R.string.video_search_speed_line_on else R.string.video_search_speed_line_off,
            pluralStringResource(R.plurals.video_search_sites_at_once, parallel, parallel)), Icons.Filled.Bolt) { onOpen(SettingsPage.SPEED) }
        SettingsDivider()
        SettingsGroup(stringResource(R.string.video_search_memory_group))
        SettingSwitch(stringResource(R.string.video_search_cache_title), stringResource(R.string.video_search_cache_summary), useCache) {
            useCache = it
            prefs.edit().putBoolean(VideoSearchPrefs.PREF_CACHE, it).apply()
            if (!it) VideoSearchCache.clear(context)
        }
        SettingLine(stringResource(R.string.video_search_clear_results), stringResource(R.string.video_search_memory_results_summary)) { SearchMemory.clearResults(context, scope); toast(context, R.string.video_search_results_cleared) }
        SettingLine(stringResource(R.string.video_search_clear_separated), stringResource(R.string.video_search_memory_separated_summary)) {
            VideoSearchPrefs.saveNotSame(context, NotSame.EMPTY)
            toast(context, R.string.video_search_separated_cleared)
        }
        SettingLine(stringResource(R.string.video_search_memory_log), stringResource(R.string.video_search_memory_log_summary)) {
            VideoSearchKeep.controller?.takeIf { it.hasLog }?.copyLog() ?: toast(context, R.string.video_search_memory_log_none)
        }
        SettingLine(stringResource(R.string.video_search_memory_history), stringResource(R.string.video_search_memory_history_summary), danger = true) { askHistory = true }
    }
    if (askHistory) ConfirmSheet(stringResource(R.string.video_search_memory_history), stringResource(R.string.video_search_history_clear_message), stringResource(R.string.video_search_history_clear), { askHistory = false }) {
        SearchMemory.clearHistory(context, prefs, scope)
        toast(context, R.string.video_search_history_cleared)
    }
}

@Composable
private fun sitesSummary(prefs: SharedPreferences, sources: List<SearchSource>): String {
    if (sources.isEmpty()) return stringResource(R.string.video_search_sites_none)
    val on = stringResource(R.string.video_search_sites_enabled, sources.count { it.enabled }, sources.size)
    val suspect = remember(sources) { sources.count { it.enabled && SiteProfileStore.get(prefs, it.id)?.suspect == true } }
    return if (suspect == 0) on else on + ", " + pluralStringResource(R.plurals.video_search_sites_attention, suspect, suspect)
}

@Composable
internal fun ResultsSettings(prefs: SharedPreferences, onBack: () -> Unit) {
    var limit by remember { mutableStateOf(VideoSearchPrefs.limitSetting(prefs)) }
    var pages by remember { mutableStateOf(VideoSearchPrefs.pagesSetting(prefs)) }
    var sort by remember { mutableStateOf(VideoSearchPrefs.defaultSort(prefs)) }
    var thumbs by remember { mutableStateOf(ThumbSize.load(prefs)) }
    var layout by remember { mutableStateOf(ResultLayout.load(prefs)) }
    var sensitivity by remember { mutableStateOf(VideoSearchPrefs.sensitivity(prefs)) }
    var sections by remember { mutableStateOf(VideoSearchPrefs.useSections(prefs)) }
    var typeLimit by remember { mutableStateOf(false) }
    var typePages by remember { mutableStateOf(false) }
    var pickSort by remember { mutableStateOf(false) }
    fun changeLimit(value: Int) { limit = value; prefs.edit().putInt(VideoSearchPrefs.PREF_LIMIT, value).apply() }
    fun changePages(value: Int) { pages = value; prefs.edit().putInt(VideoSearchPrefs.PREF_PAGES, value).apply() }
    SettingsScreen(stringResource(R.string.video_search_matching_title), onBack) {
        SettingStepper(stringResource(R.string.video_search_limit_title), stringResource(R.string.video_search_limit_summary), numberLabel(limit),
            if (limit == 1) null else ({ changeLimit(NumberSteps.less(limit, 10, VideoSearchPrefs.DEFAULT_LIMIT)) }),
            if (limit == VideoSearchPrefs.UNLIMITED || limit >= VideoSearchPrefs.MAX_LIMIT) null else ({ changeLimit(NumberSteps.more(limit, 10, VideoSearchPrefs.MAX_LIMIT)) })) { typeLimit = true }
        SettingStepper(stringResource(R.string.video_search_pages_title), stringResource(R.string.video_search_pages_summary), numberLabel(pages),
            if (pages == 1) null else ({ changePages(NumberSteps.less(pages, 1, VideoSearchPrefs.DEFAULT_PAGES)) }),
            if (pages == VideoSearchPrefs.UNLIMITED || pages >= VideoSearchPrefs.MAX_PAGES) null else ({ changePages(NumberSteps.more(pages, 1, VideoSearchPrefs.MAX_PAGES)) })) { typePages = true }
        SettingLink(stringResource(R.string.video_search_default_sort_title), sortLabel(sort)) { pickSort = true }
        SettingSegments(stringResource(R.string.video_search_layout_title), stringResource(R.string.video_search_layout_summary), ResultLayout.entries.map { it to stringResource(it.label) }, layout) { layout = it; ResultLayout.save(prefs, it) }
        if (layout == ResultLayout.LIST) SettingSegments(stringResource(R.string.video_search_thumbs_title), stringResource(R.string.video_search_thumbs_summary), ThumbSize.entries.map { it to stringResource(it.label) }, thumbs) { thumbs = it; ThumbSize.save(prefs, it) }
        SettingsDivider()
        SettingSegments(stringResource(R.string.video_search_sensitivity_title), stringResource(R.string.video_search_sensitivity_summary),
            listOf(0 to stringResource(R.string.video_search_sensitivity_strict), 1 to stringResource(R.string.video_search_sensitivity_normal), 2 to stringResource(R.string.video_search_sensitivity_loose)), sensitivity
        ) { sensitivity = it; prefs.edit().putInt(VideoSearchPrefs.PREF_SENSITIVITY, it).apply() }
        SettingSwitch(stringResource(R.string.video_search_sections_title), stringResource(R.string.video_search_sections_summary), sections) { sections = it; prefs.edit().putBoolean(VideoSearchPrefs.PREF_USE_SECTIONS, it).apply() }
    }
    if (typeLimit) NumberSheet(stringResource(R.string.video_search_limit_title), limit, VideoSearchPrefs.MAX_LIMIT, { typeLimit = false }, ::changeLimit)
    if (typePages) NumberSheet(stringResource(R.string.video_search_pages_title), pages, VideoSearchPrefs.MAX_PAGES, { typePages = false }, ::changePages)
    if (pickSort) ChoiceSheet(stringResource(R.string.video_search_default_sort_title), SORTS.map { it.first to stringResource(it.second) }, sort, { pickSort = false }) {
        sort = it
        prefs.edit().putString(VideoSearchPrefs.PREF_DEFAULT_SORT, it.name).apply()
    }
}

@Composable
internal fun MergeSettings(prefs: SharedPreferences, sources: List<SearchSource>, onBack: () -> Unit) {
    var merge by remember { mutableStateOf(VideoSearchPrefs.mergeConfig(prefs)) }
    var pickSite by remember { mutableStateOf(false) }
    fun change(key: String, value: Int) { prefs.edit().putInt(key, value).apply(); merge = VideoSearchPrefs.mergeConfig(prefs) }
    val levels = listOf(0 to stringResource(R.string.video_search_level_strict), 1 to stringResource(R.string.video_search_level_normal), 2 to stringResource(R.string.video_search_level_loose), 3 to stringResource(R.string.video_search_level_very_loose))
    val best = stringResource(R.string.video_search_merge_preferred_none)
    SettingsScreen(stringResource(R.string.video_search_merge_settings_title), onBack) {
        SettingSwitch(stringResource(R.string.video_search_join), stringResource(R.string.video_search_join_summary), merge.enabled) { VideoSearchPrefs.setMergeEnabled(prefs, it); merge = VideoSearchPrefs.mergeConfig(prefs) }
        SettingsDivider()
        SettingSegments(stringResource(R.string.video_search_compare), stringResource(R.string.video_search_merge_criterion_summary),
            listOf(MergeCriterion.NAME to stringResource(R.string.video_search_merge_name), MergeCriterion.DURATION to stringResource(R.string.video_search_merge_duration), MergeCriterion.BOTH to stringResource(R.string.video_search_merge_both)), merge.criterion
        ) { change(VideoSearchPrefs.PREF_MERGE_CRITERION, it.ordinal) }
        SettingSegments(stringResource(R.string.video_search_merge_title_level_title), stringResource(R.string.video_search_merge_title_level_summary), levels, merge.titleLevel) { change(VideoSearchPrefs.PREF_MERGE_TITLE_LEVEL, it) }
        SettingSegments(stringResource(R.string.video_search_merge_duration_level_title), stringResource(when (merge.durationLevel) {
            0 -> R.string.video_search_diff_strict
            1 -> R.string.video_search_diff_normal
            2 -> R.string.video_search_diff_loose
            else -> R.string.video_search_diff_very_loose
        }), levels, merge.durationLevel) { change(VideoSearchPrefs.PREF_MERGE_DURATION_LEVEL, it) }
        SettingLink(stringResource(R.string.video_search_merge_preferred_title), sources.firstOrNull { it.id == merge.preferredSourceId }?.name ?: best) { pickSite = true }
    }
    if (pickSite) ChoiceSheet(stringResource(R.string.video_search_merge_preferred_title), listOf("" to best) + sources.map { it.id to it.name }, sources.firstOrNull { it.id == merge.preferredSourceId }?.id.orEmpty(), { pickSite = false }) {
        prefs.edit().putString(VideoSearchPrefs.PREF_MERGE_PREFERRED, it).apply()
        merge = VideoSearchPrefs.mergeConfig(prefs)
    }
}

@Composable
internal fun SpeedSettings(prefs: SharedPreferences, onBack: () -> Unit) {
    var parallel by remember { mutableStateOf(VideoSearchPrefs.parallel(prefs)) }
    fun changeParallel(value: Int) { parallel = value; prefs.edit().putInt(VideoSearchPrefs.PREF_PARALLEL, value).apply() }
    SettingsScreen(stringResource(R.string.video_search_speed_title), onBack) {
        SettingsGroup(stringResource(R.string.video_search_speed_group))
        SettingStepper(stringResource(R.string.video_search_parallel_title), stringResource(R.string.video_search_parallel_summary), parallel.toString(),
            if (parallel > 1) ({ changeParallel(parallel - 1) }) else null, if (parallel < MAX_PARALLEL) ({ changeParallel(parallel + 1) }) else null)
        PrefSwitch(prefs, VideoSearchPrefs.PREF_FAST_ACCEPT, VideoSearchPrefs.fastAccept(prefs), R.string.video_search_fast_title, R.string.video_search_fast_summary)
        PrefSwitch(prefs, VideoSearchPrefs.PREF_FAST_FETCH, VideoSearchPrefs.fastFetch(prefs), R.string.video_search_fetch_title, R.string.video_search_fetch_summary)
        PrefSwitch(prefs, VideoSearchPrefs.PREF_TWO_PAGES, VideoSearchPrefs.twoPages(prefs), R.string.video_search_two_pages_title, R.string.video_search_two_pages_summary)
        PrefSwitch(prefs, VideoSearchPrefs.PREF_LIGHT_TABS, VideoSearchPrefs.lightTabs(prefs), R.string.video_search_light_title, R.string.video_search_light_summary)
        SettingsDivider()
        SettingsGroup(stringResource(R.string.video_search_details_group))
        PrefSwitch(prefs, VideoSearchPrefs.PREF_READ_TAGS, VideoSearchPrefs.readTags(prefs), R.string.video_search_tags_setting, R.string.video_search_tags_setting_summary)
        PrefSwitch(prefs, VideoSearchPrefs.PREF_FILL_DURATIONS, VideoSearchPrefs.fillDurations(prefs), R.string.video_search_fill_title, R.string.video_search_fill_summary)
    }
}

private const val MAX_PARALLEL = 4

@Composable
private fun PrefSwitch(prefs: SharedPreferences, key: String, start: Boolean, title: Int, summary: Int) {
    var on by remember { mutableStateOf(start) }
    SettingSwitch(stringResource(title), stringResource(summary), on) { on = it; prefs.edit().putBoolean(key, it).apply() }
}
