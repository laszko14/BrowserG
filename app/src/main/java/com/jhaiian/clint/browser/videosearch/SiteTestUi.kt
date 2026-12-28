package com.jhaiian.clint.browser.videosearch

import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors

/** Stan „Dokładnego testu strony” w ustawieniach wyszukiwarki; log zostaje do zamknięcia ekranu. */
internal class SiteTestModel(private val engine: VideoSearchEngine, private val prefs: SharedPreferences, private val sources: () -> List<SearchSource>) {
    var open by mutableStateOf<SearchSource?>(null)
        private set
    var input by mutableStateOf(TestInput())
    /** Trwająca część testu; null, gdy test nie działa. */
    var stage by mutableStateOf<TestStage?>(null)
        private set
    var results by mutableStateOf<List<TestResult>>(emptyList())
        private set
    var hasLog by mutableStateOf(false)
        private set
    private val lines = ArrayList<String>()
    private var tester: SiteTester? = null

    /** Pola wypełnia ostatnio szukaną aktorką i tagiem, bo użytkownik zwykle testuje właśnie to, czego nie znalazł. */
    fun show(source: SearchSource) {
        open = source
        results = emptyList()
        lines.clear()
        hasLog = false
        val forms = VideoSearchPrefs.history(prefs).map { SearchForm.parse(it.query) }
        val last = forms.firstOrNull { it.people.isNotEmpty() }
        val tag = last?.let { it.tagNames.firstOrNull() ?: TagChoices.load(prefs, it).wanted.firstOrNull() } ?: forms.firstNotNullOfOrNull { it.tagNames.firstOrNull() }
        input = TestInput(last?.people?.firstOrNull().orEmpty(), tag.orEmpty())
    }

    fun start() {
        val source = open ?: return
        stop()
        lines.clear()
        results = emptyList()
        hasLog = true
        stage = TestStage.SITE
        val listener = SearchListener(onProgress = { _, _ -> }, onBatch = {}, onFinished = {}, onLog = { _, line -> if (lines.size < MAX_LINES) lines += line.take(MAX_LINE) })
        lateinit var made: SiteTester
        made = SiteTester(engine, prefs, source, input, listener, { if (tester === made) stage = it }) { r ->
            if (tester === made) results = results + r
            lines += "=> ${r.name ?: "SITE"} ${r.finding} ${r.detail}".trim()
        }
        tester = made
        engine.check(listener) {
            made.run()
            if (tester === made) stage = null
        }
    }

    fun stop() {
        // Od razu, a nie dopiero gdy przebieg się zwinie: następny mógłby już korzystać z ustawień strony.
        tester?.restore()
        if (stage != null) engine.cancel()
        stage = null
    }

    fun close() {
        stop()
        open = null
        tester = null
    }

    /** Log bez adresów, nazw stron oraz użytych nazw. */
    fun log(): String {
        val source = open ?: return ""
        val raw = buildString {
            append("BrowserG site test (adresy, nazwy stron i nazwiska ukryte)\napp=").append(com.jhaiian.clint.BuildConfig.VERSION_NAME).append('\n')
            append("[").append(source.name).append("] ").append(source.template).append('\n')
            SiteTestLog.compact(lines.toList()).forEach { append("  ").append(it).append('\n') }
        }
        val secrets = (listOf(input.person, input.tag, input.category) + tester?.secrets.orEmpty()).filter { it.isNotBlank() }.distinct().sortedByDescending { it.length }
        return VideoSearchLogRedactor(secrets, sources().map { it.name to it.template }).redact(raw)
    }

    private companion object {
        const val MAX_LINES = 900
        const val MAX_LINE = 600
    }
}

@Composable
internal fun SiteTestScreen(m: SiteTestModel) {
    val source = m.open ?: return
    val colors = LocalClintColors.current
    val context = LocalContext.current
    BackHandler { m.close() }
    val running = m.stage != null
    SettingsScreen(stringResource(R.string.site_test_title, source.name), { m.close() }, trailing = { if (running) SheetLink(stringResource(R.string.video_search_stop)) { m.stop() } }) {
        Text(stringResource(R.string.site_test_intro), color = colors.secondaryText, fontSize = 14.5.sp, lineHeight = 20.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp))
        Field(R.string.site_test_person, m.input.person, !running) { m.input = m.input.copy(person = it.take(60)) }
        Field(R.string.site_test_tag, m.input.tag, !running) { m.input = m.input.copy(tag = it.take(60)) }
        Field(R.string.site_test_category, m.input.category, !running) { m.input = m.input.copy(category = it.take(60)) }
        Field(R.string.site_test_film, m.input.film, !running, KeyboardType.Uri) { m.input = m.input.copy(film = it.take(500)) }
        val stage = m.stage
        if (stage == null) SheetButton(stringResource(R.string.site_test_start), strong = m.results.isEmpty(), modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)) { m.start() }
        else Row(Modifier.heightIn(min = 76.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = colors.primary)
            Text(stringResource(stageLabel(stage)), color = colors.onSurface, fontSize = 15.sp, modifier = Modifier.padding(start = 12.dp))
        }
        listOf(SectionKind.PERSON, SectionKind.TAG, SectionKind.CATEGORY, null).forEach { kind ->
            val own = m.results.filter { it.name == kind }
            if (own.isEmpty()) return@forEach
            SettingsGroup(stringResource(when (kind) { SectionKind.PERSON -> R.string.site_test_group_person; SectionKind.TAG -> R.string.site_test_group_tag; SectionKind.CATEGORY -> R.string.site_test_group_category; else -> R.string.site_test_group_both }))
            own.forEach { r ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)) {
                    Icon(if (r.finding.good) Icons.Filled.Check else Icons.Filled.Close, null, tint = checkColor(if (r.finding.good) CheckStatus.OK else CheckStatus.FAIL), modifier = Modifier.size(20.dp))
                    Text(findingText(r), color = colors.onSurface, fontSize = 14.5.sp, lineHeight = 20.sp, modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
        if (!running && m.hasLog) SettingLine(stringResource(R.string.video_search_copy_log), stringResource(R.string.site_test_log_help), Icons.Filled.ContentCopy) { copyCheckLog(context, m.log()) }
    }
}

@Composable
private fun Field(label: Int, value: String, enabled: Boolean, keyboard: KeyboardType = KeyboardType.Text, onChange: (String) -> Unit) {
    SettingsGroup(stringResource(label))
    EditBox(value, "", stringResource(label), Modifier.padding(horizontal = 18.dp), enabled = enabled, keyboard = keyboard, onChange = onChange)
}

private fun stageLabel(stage: TestStage): Int = when (stage) {
    TestStage.SITE -> R.string.site_test_stage_site
    TestStage.PERSON -> R.string.site_test_stage_person
    TestStage.TAG -> R.string.site_test_stage_tag
    TestStage.CATEGORY -> R.string.site_test_stage_category
    TestStage.BOTH -> R.string.site_test_stage_both
}

@Composable
private fun findingText(r: TestResult): String = stringResource(when (r.finding) {
    TestFinding.BLOCKED -> R.string.site_test_blocked
    TestFinding.NO_NAME -> R.string.site_test_no_name
    TestFinding.SEARCH_OK -> R.string.site_test_search_ok
    TestFinding.SEARCH_UNSURE -> R.string.site_test_search_unsure
    TestFinding.SEARCH_NONE -> R.string.site_test_search_none
    TestFinding.SECTION_OK -> R.string.site_test_section_ok
    TestFinding.SECTION_UNCONFIRMED -> R.string.site_test_section_unconfirmed
    TestFinding.SECTION_NONE -> R.string.site_test_section_none
    TestFinding.FILM_READ -> R.string.site_test_film_read
    TestFinding.FILM_NO_ANSWER -> R.string.site_test_film_no_answer
    TestFinding.FILM_OTHER_PAGE -> R.string.site_test_film_other_page
    TestFinding.FILM_WITHOUT_NAME -> R.string.site_test_film_without_name
    TestFinding.ONLY_SCRIPT -> R.string.site_test_only_script
    TestFinding.CUT_OFF -> R.string.site_test_cut_off
    TestFinding.UNKNOWN_SECTION -> R.string.site_test_unknown_section
    TestFinding.WRONG_KIND -> R.string.site_test_wrong_kind
    TestFinding.NOT_A_LINK -> R.string.site_test_not_a_link
    TestFinding.NOT_READ -> R.string.site_test_not_read
    TestFinding.SKIPPED_FIELD -> R.string.site_test_skipped_field
    TestFinding.SECTION_PAUSED -> R.string.site_test_section_paused
    TestFinding.BOTH_OK -> if (r.with == SectionKind.CATEGORY) R.string.site_test_category_ok else R.string.site_test_both_ok
    TestFinding.BOTH_AFTER_PAGES -> if (r.with == SectionKind.CATEGORY) R.string.site_test_category_after_pages else R.string.site_test_both_after_pages
    TestFinding.BOTH_NONE -> if (r.with == SectionKind.CATEGORY) R.string.site_test_category_none else R.string.site_test_both_none
    TestFinding.BOTH_NO_TAG -> if (r.with == SectionKind.CATEGORY) R.string.site_test_category_no_name else R.string.site_test_both_no_tag
}, r.detail)
