package com.jhaiian.clint.browser.videosearch

import android.app.Activity
import android.content.SharedPreferences
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors

/** Lista stron: dotknięcie otwiera ustawienia strony, przełącznik włącza ją do szukania. */
@Composable
internal fun SitesSettings(prefs: SharedPreferences, sources: List<SearchSource>, check: SiteCheckModel?, list: LazyListState, onBack: () -> Unit, onAdd: () -> Unit, onChange: (SearchSource) -> Unit, onOpen: (String) -> Unit) {
    val colors = LocalClintColors.current
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().background(colors.background)) {
        SettingsBar(stringResource(R.string.video_search_sites_title), onBack) {
            if (check != null && sources.any { it.enabled }) SheetLink(check.batch?.let { (i, n) -> stringResource(R.string.video_search_check_all_running, i, n) } ?: stringResource(R.string.video_search_check_all)) {
                if (check.running != null) check.stop() else check.startAll()
            }
        }
        Box(Modifier.fillMaxSize()) {
            if (sources.isEmpty()) Text(stringResource(R.string.video_search_sources_empty), color = colors.secondaryText, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp))
            // Ostatnia strona musi dać się przewinąć nad przycisk dodawania.
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 92.dp)) {
                items(sources, key = { it.id }) { s ->
                    val profile = remember(s.id, s.template, check?.version) { SiteProfileStore.get(prefs, s.id) }
                    val state = when {
                        check?.running == s.id -> stringResource(R.string.video_search_check_running)
                        !s.enabled -> stringResource(R.string.video_search_site_off)
                        profile == null -> stringResource(R.string.video_search_site_unchecked)
                        profile.suspect -> stringResource(R.string.video_search_check_suspect)
                        else -> CheckScore.of(profile.results).let { stringResource(R.string.video_search_check_score, it.ok, it.of) }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        SettingText(s.name, state, Modifier.weight(1f).clickable(role = Role.Button) { onOpen(s.id) }.padding(start = 18.dp, end = 12.dp), warn = s.enabled && profile?.suspect == true && check?.running != s.id, lines = 1)
                        Box(Modifier.width(1.dp).height(30.dp).background(colors.divider))
                        Switch(checked = s.enabled, onCheckedChange = { onChange(s.copy(enabled = it)) }, modifier = Modifier.padding(start = 14.dp, end = 18.dp).semantics { contentDescription = s.name })
                    }
                }
                if (check != null && check.running == null && check.hasLog(null)) item(key = "log") { SettingLine(stringResource(R.string.video_search_site_log), icon = Icons.Filled.ContentCopy) { copyCheckLog(context, check.log(null)) } }
            }
            SheetButton(stringResource(R.string.video_search_add_title), strong = true, modifier = Modifier.align(Alignment.BottomEnd).padding(18.dp).widthIn(min = 170.dp), icon = Icons.Filled.Add, onClick = onAdd)
        }
    }
}

private enum class SiteEdit { NAME, ADDRESS, KINDS, TESTS, DELETE }

/** Jedna strona: wynik sprawdzenia, nazwa, adres i wejścia do testów oraz ustawień zaawansowanych. */
@Composable
internal fun SiteSettings(prefs: SharedPreferences, site: SearchSource, check: SiteCheckModel?, engine: VideoSearchEngine?, onBack: () -> Unit, onChange: (SearchSource) -> Unit, onDelete: () -> Unit, onAdvanced: () -> Unit, onOwnTest: () -> Unit, onFullTest: () -> Unit) {
    val context = LocalContext.current
    var edit by rememberSaveable { mutableStateOf<SiteEdit?>(null) }
    // Po wskazaniu filmów na stronie od razu sprawdza ją od nowa.
    val point = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) { check?.show(site); check?.start() } }
    SettingsScreen(site.name, onBack, trailing = { Switch(checked = site.enabled, onCheckedChange = { onChange(site.copy(enabled = it)) }, modifier = Modifier.padding(end = 14.dp).semantics { contentDescription = site.name }) }) {
        if (check != null) CheckCard(prefs, site, check)
        SettingEdit(stringResource(R.string.video_search_source_name), site.name) { edit = SiteEdit.NAME }
        SettingEdit(stringResource(R.string.video_search_source_template), site.template.substringAfter("://")) { edit = SiteEdit.ADDRESS }
        SettingSwitch(stringResource(R.string.video_search_trust_order), stringResource(R.string.video_search_trust_order_help), site.trustOrder) { onChange(site.copy(trustOrder = it)) }
        SettingLink(stringResource(R.string.video_search_kinds_title), kindsSummary(prefs, site, check?.version ?: 0, edit)) { edit = SiteEdit.KINDS }
        SettingsDivider()
        if (check != null) {
            SettingLink(stringResource(R.string.video_search_site_point), stringResource(R.string.video_search_site_point_summary)) { point.launch(SitePickActivity.intent(context, site.id, site.urlFor("video", 1), true)) }
            SettingLink(stringResource(R.string.video_search_site_tests), stringResource(R.string.video_search_site_tests_summary)) { edit = SiteEdit.TESTS }
        }
        SettingLink(stringResource(R.string.video_search_site_advanced), stringResource(R.string.video_search_site_advanced_summary), onClick = onAdvanced)
        SettingsDivider()
        SettingLine(stringResource(R.string.video_search_site_delete), danger = true) { edit = SiteEdit.DELETE }
    }
    val close = { edit = null }
    when (edit) {
        SiteEdit.NAME -> TextSheet(stringResource(R.string.video_search_source_name), site.name, site.host, null, 40, close) { onChange(site.copy(name = it.ifEmpty { site.host.ifEmpty { site.template } })) }
        SiteEdit.ADDRESS -> TextSheet(stringResource(R.string.video_search_source_template), site.template, stringResource(R.string.video_search_source_template_hint),
            stringResource(R.string.video_search_source_template_help) + " " + stringResource(R.string.video_search_site_address_changed), 500, close, KeyboardType.Uri, lines = 5,
            problem = { if (VideoSearchPrefs.isValidTemplate(it)) null else stringResource(R.string.video_search_source_invalid) }) { onChange(site.copy(template = it)) }
        SiteEdit.KINDS -> KindsSheet(prefs, site, engine, busy = check?.running != null, onDismiss = close)
        SiteEdit.TESTS -> SearchSheet(stringResource(R.string.video_search_site_tests), close) { done ->
            TestLine(Icons.Filled.PlayArrow, R.string.video_search_check_own_test, R.string.video_search_site_own_test_summary) { done { close(); onOwnTest() } }
            TestLine(Icons.Filled.BugReport, R.string.site_test_open, R.string.video_search_site_full_test_summary) { done { close(); onFullTest() } }
            if (check?.hasLog(site.id) == true) SettingLine(stringResource(R.string.video_search_site_log), stringResource(R.string.video_search_memory_log_summary), Icons.Filled.ContentCopy) { done { copyCheckLog(context, check.log(site.id)); close() } }
            Box(Modifier.height(14.dp))
        }
        SiteEdit.DELETE -> ConfirmSheet(stringResource(R.string.video_search_site_delete), stringResource(R.string.video_search_site_delete_message, site.name), stringResource(R.string.video_search_source_delete), close, onDelete)
        null -> Unit
    }
}

@Composable
private fun TestLine(icon: ImageVector, title: Int, summary: Int, onClick: () -> Unit) = SettingLine(stringResource(title), stringResource(summary), icon, onClick = onClick)

/** Wynik ostatniego sprawdzenia: ile działa, pasek kroków i to, czego brakuje. */
@Composable
private fun CheckCard(prefs: SharedPreferences, site: SearchSource, check: SiteCheckModel) {
    val colors = LocalClintColors.current
    val profile = remember(site.id, site.template, check.version) { SiteProfileStore.get(prefs, site.id) }
    val running = check.running == site.id
    val results = if (running) check.live else profile?.results.orEmpty()
    fun open(start: Boolean) { check.show(site); if (start) check.start() }
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 10.dp).clip(RoundedCornerShape(18.dp)).background(colors.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val score = CheckScore.of(results)
        Column {
            Text(stringResource(if (running) R.string.video_search_check_running else if (profile == null) R.string.video_search_site_unchecked else R.string.video_search_check_score, score.ok, score.of), color = colors.onSurface, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            if (!running && profile != null) Text(if (profile.suspect) stringResource(R.string.video_search_check_suspect) else stringResource(R.string.video_search_site_checked, ago(profile.at)),
                color = if (profile.suspect) colors.colorError else colors.secondaryText, fontSize = 13.5.sp, lineHeight = 18.sp)
        }
        if (results.isNotEmpty()) CheckBar(results)
        val note = when {
            running -> null
            profile == null -> stringResource(R.string.video_search_site_check_short)
            check.proposal(site.id) != null -> stringResource(R.string.video_search_site_other_address)
            else -> summaryText(profile.results)
        }
        if (note != null) Text(note, color = colors.secondaryText, fontSize = 13.5.sp, lineHeight = 18.sp)
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (running) SheetButton(stringResource(R.string.video_search_site_progress), strong = true, modifier = Modifier.weight(1f)) { open(false) }
            else {
                if (profile != null) SheetButton(stringResource(R.string.video_search_site_details), strong = false, modifier = Modifier.weight(1f)) { open(false) }
                SheetButton(stringResource(if (profile != null) R.string.video_search_check_again else R.string.video_search_check_title), strong = true, modifier = Modifier.weight(1f)) { open(true) }
            }
        }
    }
}

/** Kolor kroku: zielony działa, żółty częściowo, czerwony nie działa, szary nie ma albo nie sprawdzono. */
@Composable
internal fun checkColor(status: CheckStatus): Color {
    val colors = LocalClintColors.current
    return when (status) {
        CheckStatus.OK -> partColors().getValue(PartKind.PERSON)
        CheckStatus.PART -> if (partColors().getValue(PartKind.PERSON) == Color(0xFF81C995)) Color(0xFFFDD663) else Color(0xFFB06000)
        CheckStatus.FAIL -> colors.colorError
        else -> colors.divider
    }
}

@Composable
private fun CheckBar(results: List<CheckResult>) =
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        results.forEach { Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(checkColor(it.status))) }
    }

@Composable
private fun summaryText(results: List<CheckResult>): String {
    val s = remember(results) { SiteSummary.of(results) }
    if (s.allGood) return stringResource(R.string.video_search_site_all_good)
    return listOf(s.failing to R.string.video_search_site_failing, s.partly to R.string.video_search_site_partly, s.untested to R.string.video_search_site_untested, s.missing to R.string.video_search_site_missing)
        .filter { it.first.isNotEmpty() }.map { (steps, text) -> stringResource(text, steps.map { stringResource(stepLabel(it)).replaceFirstChar { c -> c.lowercase() } }.joinToString(", ")) }.joinToString(" ")
}

/** Rzadziej potrzebne ustawienia strony: przechodzenie dalej, ukryta karta i adresy działów. */
@Composable
internal fun AdvancedSettings(prefs: SharedPreferences, site: SearchSource, onBack: () -> Unit, onChange: (SearchSource) -> Unit) {
    val context = LocalContext.current
    var version by remember { mutableStateOf(0) }
    var editStep by rememberSaveable { mutableStateOf(false) }
    var editSection by rememberSaveable { mutableStateOf<SectionKind?>(null) }
    val learned = remember(site, version) { VideoSearchPrefs.learnedPaging(prefs, site.id) }
    val sections = remember(site, version) { SectionKind.entries.associateWith { VideoSearchPrefs.section(prefs, site.id, it).template } }
    val fields = remember(site, version) { SiteFieldsStore.get(prefs, site.id) != SiteFields() }
    SettingsScreen(stringResource(R.string.video_search_site_advanced_title, site.name), onBack) {
        SettingsGroup(stringResource(R.string.video_search_mode_title))
        PagingMode.entries.forEach { m ->
            ChoiceLine(modeLabel(m), site.mode == m, if (m == PagingMode.AUTO && site.mode == m && learned != null) stringResource(R.string.video_search_learned_note, learnedLabel(learned)) else null) { onChange(site.copy(mode = m)) }
        }
        if (site.mode == PagingMode.URL && !site.template.contains("{page}")) FieldNote(stringResource(R.string.video_search_mode_url_hint))
        if (site.template.contains("{page}")) {
            SettingSegments(stringResource(R.string.video_search_page_start), null, listOf(0 to "0", 1 to "1"), site.pageStart) { onChange(site.copy(pageStart = it)) }
            SettingEdit(stringResource(R.string.video_search_page_step), site.pageStep.toString()) { editStep = true }
        }
        SettingsDivider()
        SettingSwitch(stringResource(R.string.video_search_always_tab), stringResource(R.string.video_search_always_tab_help), site.alwaysTab) { onChange(site.copy(alwaysTab = it)) }
        SettingsDivider()
        SettingsGroup(stringResource(R.string.video_search_sections_group))
        SectionKind.entries.forEach { kind ->
            SettingEdit(stringResource(sectionName(kind)), site.sectionTemplate(kind).ifEmpty { sections[kind].orEmpty() }.substringAfter("://").ifEmpty { stringResource(R.string.video_search_section_auto) }) { editSection = kind }
        }
        if (learned != null || fields || sections.values.any { it.isNotEmpty() }) SettingLine(stringResource(R.string.video_search_forget_learned), stringResource(R.string.video_search_forget_learned_summary)) {
            VideoSearchPrefs.saveLearnedPaging(prefs, site.id, null)
            SectionKind.entries.forEach { VideoSearchPrefs.saveSection(prefs, site.id, it, null) }
            VideoSearchPrefs.forgetSectionPaging(prefs, site.id)
            SiteFieldsStore.save(prefs, site.id, null)
            version++
            Toast.makeText(context, R.string.video_search_forget_learned_done, Toast.LENGTH_SHORT).show()
        }
    }
    if (editStep) TextSheet(stringResource(R.string.video_search_page_step), site.pageStep.toString(), "1", stringResource(R.string.video_search_page_step_help), 4, { editStep = false }, KeyboardType.Number,
        problem = { if (it.toIntOrNull() in 1..1000) null else stringResource(R.string.video_search_number_range, 1000) }) { onChange(site.copy(pageStep = it.toInt())) }
    editSection?.let { kind ->
        TextSheet(stringResource(sectionName(kind)), site.sectionTemplate(kind), sections[kind].orEmpty().ifEmpty { "https://…/{name}/" }, stringResource(R.string.video_search_section_help), 500, { editSection = null }, KeyboardType.Uri, lines = 5,
            problem = { if (it.isEmpty() || SectionPatterns.isValid(it)) null else stringResource(R.string.video_search_section_wrong) }) {
            onChange(site.withSection(kind, it))
        }
    }
}

internal fun sectionName(kind: SectionKind) = when (kind) {
    SectionKind.PERSON -> R.string.video_search_section_person_short
    SectionKind.TAG -> R.string.video_search_section_tag_short
    SectionKind.STUDIO -> R.string.video_search_section_studio_short
    SectionKind.CATEGORY -> R.string.video_search_section_category_short
}

/** Nauczony sposób przechodzenia dalej razem z wzorem adresu, gdy jest znany. */
@Composable
private fun learnedLabel(learned: LearnedPaging): String {
    val path = learned.pattern?.template?.substringAfter("://")?.substringAfter('/', "").orEmpty()
    return modeLabel(learned.mode).replaceFirstChar { it.lowercase() } + if (path.isEmpty()) "" else " /$path"
}

/** „Dodaj stronę”: wystarczy adres, wyszukiwarkę strony aplikacja znajdzie sama. [onAddress] zwraca false, gdy to nie adres. */
@Composable
internal fun AddSiteSheet(onDismiss: () -> Unit, onOpenPage: () -> Unit, onManual: () -> Unit, onAddress: (String) -> Boolean) {
    var text by rememberSaveable { mutableStateOf("") }
    var wrong by rememberSaveable { mutableStateOf(false) }
    SearchSheet(stringResource(R.string.video_search_add_title), onDismiss, footer = { close ->
        SheetButton(stringResource(R.string.action_cancel), strong = false, modifier = Modifier.weight(1f)) { close(onDismiss) }
        SheetButton(stringResource(R.string.video_search_find_check), strong = true, enabled = text.isNotBlank(), modifier = Modifier.weight(1f)) {
            if (SiteTemplates.origin(text.trim()) == null) wrong = true else close { wrong = !onAddress(text.trim()); if (!wrong) onDismiss() }
        }
    }) { close ->
        Text(stringResource(R.string.video_search_add_help), color = LocalClintColors.current.secondaryText, fontSize = 14.5.sp, lineHeight = 20.sp, modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 12.dp))
        EditBox(text, "strona.pl", stringResource(R.string.video_search_add_address), Modifier.padding(horizontal = 18.dp), wrong = wrong, keyboard = KeyboardType.Uri) { text = it.take(300); wrong = false }
        if (wrong) FieldNote(stringResource(R.string.video_search_add_wrong), wrong = true)
        Box(Modifier.height(8.dp))
        AddLine(Icons.Filled.Add, R.string.video_search_add_open_page) { close { onDismiss(); onOpenPage() } }
        AddLine(Icons.Filled.Edit, R.string.video_search_check_manual) { close { onDismiss(); onManual() } }
    }
}

@Composable
private fun AddLine(icon: ImageVector, text: Int, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 46.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, tint = colors.primary, modifier = Modifier.size(20.dp))
        Text(stringResource(text), color = colors.primary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

/** Nowa strona z ręcznie wpisanym adresem wyszukiwania; resztę ustawia się potem na jej ekranie. */
@Composable
internal fun ManualSiteSheet(draft: NewSite, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(draft.name) }
    var template by rememberSaveable { mutableStateOf(draft.template) }
    val valid = VideoSearchPrefs.isValidTemplate(template.trim())
    val wrong = !valid && template.trim().length > "https://".length
    SearchSheet(stringResource(R.string.video_search_add_title), onDismiss, footer = { close ->
        SheetButton(stringResource(R.string.action_cancel), strong = false, modifier = Modifier.weight(1f)) { close(onDismiss) }
        SheetButton(stringResource(R.string.video_search_save), strong = true, enabled = valid, modifier = Modifier.weight(1f)) {
            val address = template.trim()
            val host = runCatching { android.net.Uri.parse(address.replace("{q}", "x")).host }.getOrNull()?.removePrefix("www.").orEmpty()
            onSave(name.trim().ifEmpty { host.ifEmpty { address } }, address)
            close(onDismiss)
        }
    }) {
        if (draft.note) Text(stringResource(R.string.video_search_source_detected_none), color = LocalClintColors.current.secondaryText, fontSize = 14.5.sp, lineHeight = 20.sp, modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 6.dp))
        SheetSection(stringResource(R.string.video_search_source_name))
        EditBox(name, stringResource(R.string.video_search_source_name), stringResource(R.string.video_search_source_name), Modifier.padding(horizontal = 18.dp)) { name = it.take(40) }
        SheetSection(stringResource(R.string.video_search_source_template))
        EditBox(template, stringResource(R.string.video_search_source_template_hint), stringResource(R.string.video_search_source_template), Modifier.padding(horizontal = 18.dp), wrong = wrong, keyboard = KeyboardType.Uri, lines = 5) { template = it.take(500) }
        FieldNote(stringResource(if (wrong) R.string.video_search_source_invalid else R.string.video_search_source_template_help), wrong = wrong)
    }
}
