package com.jhaiian.clint.browser.videosearch

import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
        val secrets = (listOf(input.person, input.tag) + tester?.secrets.orEmpty()).filter { it.isNotBlank() }.distinct().sortedByDescending { it.length }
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
    Column(Modifier.fillMaxSize().background(colors.background)) {
        Row(Modifier.fillMaxWidth().height(52.dp).background(colors.surface).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { m.close() }, modifier = Modifier.size(40.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = colors.onSurface) }
            Text(stringResource(R.string.site_test_title, source.name), color = colors.onSurface, fontSize = 17.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 4.dp).weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = { if (running) m.stop() else m.start() }) { Text(stringResource(if (running) R.string.video_search_stop else R.string.site_test_start), color = colors.primary) }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.site_test_intro), color = colors.secondaryText, fontSize = 13.sp)
            Field(R.string.site_test_person, m.input.person, !running) { m.input = m.input.copy(person = it.take(60)) }
            Field(R.string.site_test_tag, m.input.tag, !running) { m.input = m.input.copy(tag = it.take(60)) }
            Field(R.string.site_test_film, m.input.film, !running) { m.input = m.input.copy(film = it.take(500)) }
            m.stage?.let { stage ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.primary)
                    Text(stringResource(stageLabel(stage)), color = colors.onSurface, fontSize = 14.sp, modifier = Modifier.padding(start = 10.dp))
                }
            }
            listOf(SectionKind.PERSON, SectionKind.TAG, null).forEach { kind ->
                val own = m.results.filter { it.name == kind }
                if (own.isEmpty()) return@forEach
                Text(stringResource(when (kind) { SectionKind.PERSON -> R.string.site_test_group_person; SectionKind.TAG -> R.string.site_test_group_tag; else -> R.string.site_test_group_both }),
                    color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp))
                own.forEach { r ->
                    Row {
                        Text(if (r.finding.good) "✓" else "✕", color = if (r.finding.good) colors.primary else colors.colorError, fontSize = 14.sp)
                        Text(findingText(r), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
            if (!running && m.hasLog) {
                Text(stringResource(R.string.site_test_log_help), color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                TextButton(onClick = { copyCheckLog(context, m.log()) }) { Text(stringResource(R.string.video_search_copy_log), color = colors.primary, fontSize = 15.sp) }
            }
        }
    }
}

@Composable
private fun Field(label: Int, value: String, enabled: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onChange, enabled = enabled, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(label), fontSize = 12.sp) })
}

private fun stageLabel(stage: TestStage): Int = when (stage) {
    TestStage.SITE -> R.string.site_test_stage_site
    TestStage.PERSON -> R.string.site_test_stage_person
    TestStage.TAG -> R.string.site_test_stage_tag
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
    TestFinding.BOTH_OK -> R.string.site_test_both_ok
    TestFinding.BOTH_AFTER_PAGES -> R.string.site_test_both_after_pages
    TestFinding.BOTH_NONE -> R.string.site_test_both_none
    TestFinding.BOTH_NO_TAG -> R.string.site_test_both_no_tag
}, r.detail)
