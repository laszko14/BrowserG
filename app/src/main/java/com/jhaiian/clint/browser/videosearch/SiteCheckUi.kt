package com.jhaiian.clint.browser.videosearch

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.runtime.remember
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

/** Krótki ślad sprawdzenia w wierszu strony: „6 z 8, 2 godz. temu” albo zachęta do ponownego sprawdzenia. */
@Composable
internal fun CheckTrace(profile: SiteProfile, modifier: Modifier = Modifier) {
    val colors = LocalClintColors.current
    val score = CheckScore.of(profile.results)
    Text(
        if (profile.suspect) stringResource(R.string.video_search_check_suspect) else stringResource(R.string.video_search_check_trace, score.ok, score.of, ago(profile.at)),
        color = if (profile.suspect) colors.colorError else colors.secondaryText, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier
    )
}

private fun ago(at: Long): String = DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

/** Pełny ekran sprawdzania jednej strony: wyniki na bieżąco, dowód po dotknięciu i sposoby naprawy. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SiteCheckScreen(m: SiteCheckModel, prefs: android.content.SharedPreferences, onTest: (SearchSource) -> Unit, onManual: (String) -> Unit) {
    val target = m.open ?: return
    val id = target.source.id
    val colors = LocalClintColors.current
    val context = LocalContext.current
    BackHandler { m.close() }
    val profile = remember(id, m.version) { m.profile(id) }
    val hinted = remember(id, m.version) { SiteProfileStore.hint(prefs, id) != null }
    val running = m.running == id
    val results = if (running || (profile == null && m.live.isNotEmpty() && m.running == null)) m.live else profile?.results.orEmpty()
    val done = results.isNotEmpty() && !running
    // Po wskazaniu albo odpowiedzi na pytanie strony sprawdzamy ją od nowa.
    val visit = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == android.app.Activity.RESULT_OK) m.start() }
    fun open(pick: Boolean) = visit.launch(SitePickActivity.intent(context, id, if (pick && !target.isNew) target.source.urlFor(m.word.ifBlank { "video" }, 1) else target.origin + "/", pick))

    Column(Modifier.fillMaxSize().background(colors.background)) {
        Row(Modifier.fillMaxWidth().height(52.dp).background(colors.surface).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { m.close() }, modifier = Modifier.size(40.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = colors.onSurface) }
            Text(target.source.name.ifEmpty { target.origin.substringAfter("://") }, color = colors.onSurface, fontSize = 17.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 4.dp).weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = { if (running) m.stop() else m.start() }) {
                Text(stringResource(if (running) R.string.video_search_stop else if (done) R.string.video_search_check_again else R.string.video_search_check_start), color = colors.primary)
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (results.isEmpty()) Text(stringResource(R.string.video_search_check_intro), color = colors.secondaryText, fontSize = 14.sp)
            if (done) Summary(results, profile)
            results.forEach { r -> StepRow(r, onVisit = { open(false) }) }
            if (done) {
                if (target.isNew) {
                    Text(stringResource(R.string.video_search_check_not_added), color = colors.colorError, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                    Action(R.string.video_search_check_manual) { onManual(target.origin) }
                }
                m.proposal(id)?.let { template ->
                    Text(stringResource(R.string.video_search_check_proposal, template), color = colors.onSurface, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                    Action(R.string.video_search_check_accept) { m.accept(id) }
                }
                if (profile?.before != null) {
                    Text(stringResource(R.string.video_search_check_changed), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                    Action(R.string.video_search_check_undo) { m.undo(id) }
                }
            }
            if (!running) {
                OutlinedTextField(value = m.word, onValueChange = { m.word = it.take(40) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    label = { Text(stringResource(R.string.video_search_check_word)) })
                Text(stringResource(R.string.video_search_check_word_help), color = colors.secondaryText, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    if (!target.isNew) {
                        Action(R.string.video_search_pick_title) { open(true) }
                        if (hinted) Action(R.string.video_search_pick_forget) { m.clearHints(id) }
                        Action(R.string.video_search_check_own_test) { onTest(target.source) }
                    }
                    if (m.hasLog(id)) Action(R.string.video_search_copy_log) { copyCheckLog(context, m.log(id)) }
                }
            }
        }
    }
}

internal fun copyCheckLog(context: Context, text: String) {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("BrowserG log", text))
    Toast.makeText(context, R.string.video_search_log_copied, Toast.LENGTH_SHORT).show()
}

@Composable
private fun Action(label: Int, onClick: () -> Unit) {
    Text(stringResource(label), color = LocalClintColors.current.primary, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clickable(onClick = onClick).padding(vertical = 8.dp))
}

@Composable
private fun Summary(results: List<CheckResult>, profile: SiteProfile?) {
    val colors = LocalClintColors.current
    val score = CheckScore.of(results)
    Text(stringResource(R.string.video_search_check_score, score.ok, score.of), color = colors.onSurface, fontSize = 17.sp, fontWeight = FontWeight.Medium)
    if (profile != null) Text(if (profile.suspect) stringResource(R.string.video_search_check_suspect) else ago(profile.at),
        color = if (profile.suspect) colors.colorError else colors.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
    // Wynik z wersji, która nie sprawdzała jeszcze daty dodania.
    if (profile != null && results.none { it.step == CheckStep.DATE })
        Text(stringResource(R.string.video_search_check_outdated), color = colors.primary, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
}

@Composable
private fun StepRow(r: CheckResult, onVisit: () -> Unit) {
    val colors = LocalClintColors.current
    val trouble = r.status == CheckStatus.FAIL || r.status == CheckStatus.PART || r.status == CheckStatus.UNCHECKED
    var expanded by remember(r.step) { mutableStateOf(false) }
    val visit = r.notes.any { it.id == CheckNote.AGE || it.id == CheckNote.BLOCKED || it.id == CheckNote.CONSENT || it.id == CheckNote.NO_ANSWER }
    Row(Modifier.fillMaxWidth().clickable(enabled = r.notes.size > 1) { expanded = !expanded }.padding(vertical = 6.dp)) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            if (r.status == CheckStatus.RUNNING) CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp, color = colors.primary)
            else Text(
                when (r.status) { CheckStatus.OK -> "✓"; CheckStatus.PART -> "◐"; CheckStatus.FAIL -> "✕"; CheckStatus.NONE -> "–"; CheckStatus.UNCHECKED -> "?"; else -> "·" },
                color = when (r.status) { CheckStatus.OK -> colors.primary; CheckStatus.FAIL -> colors.colorError; else -> colors.secondaryText }, fontSize = 17.sp, fontWeight = FontWeight.Medium
            )
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(stepLabel(r.step)), color = colors.onSurface, fontSize = 15.sp, modifier = Modifier.weight(1f))
                statusLabel(r.status)?.let { Text(stringResource(it), color = if (r.status == CheckStatus.FAIL) colors.colorError else colors.secondaryText, fontSize = 12.sp) }
            }
            // Przy kłopocie widać wszystko od razu, przy powodzeniu wystarczy główny dowód.
            (if (expanded || trouble) r.notes else r.notes.take(1)).forEach { n -> Text(noteText(n), color = colors.secondaryText, fontSize = 13.sp) }
            if (visit) Text(stringResource(R.string.video_search_open_page), color = colors.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clickable(onClick = onVisit).padding(vertical = 5.dp))
        }
    }
}

private fun stepLabel(step: CheckStep): Int = when (step) {
    CheckStep.ENTRY -> R.string.video_search_step_entry
    CheckStep.SEARCH -> R.string.video_search_step_search
    CheckStep.FILMS -> R.string.video_search_step_films
    CheckStep.PAGES -> R.string.video_search_step_pages
    CheckStep.VIDEO -> R.string.video_search_step_video
    CheckStep.DESCRIPTION -> R.string.video_search_step_description
    CheckStep.DATE -> R.string.video_search_step_date
    CheckStep.PERSON -> R.string.video_search_step_person
    CheckStep.STUDIO -> R.string.video_search_step_studio
    CheckStep.TAG -> R.string.video_search_step_tag
    CheckStep.SPEED -> R.string.video_search_step_speed
}

private fun statusLabel(status: CheckStatus): Int? = when (status) {
    CheckStatus.OK -> R.string.video_search_state_ok
    CheckStatus.PART -> R.string.video_search_state_part
    CheckStatus.FAIL -> R.string.video_search_state_fail
    CheckStatus.NONE -> R.string.video_search_state_none
    CheckStatus.UNCHECKED -> R.string.video_search_state_unchecked
    else -> null
}

@Composable
private fun noteText(n: Note): String = when (n.id) {
    CheckNote.ENTRY_OK -> when (n.args.firstOrNull()) {
        "wp" -> stringResource(R.string.video_search_note_entry_platform, "WordPress")
        "kvs" -> stringResource(R.string.video_search_note_entry_platform, "KVS")
        else -> stringResource(R.string.video_search_note_entry_ok)
    }
    CheckNote.PAGES_OK -> stringResource(R.string.video_search_note_pages_ok, modeLabel(PagingMode.parse(n.args.getOrNull(0))), n.args.getOrNull(1).orEmpty())
    CheckNote.PAGES_END -> stringResource(R.string.video_search_note_pages_end, modeLabel(PagingMode.parse(n.args.getOrNull(0))))
    CheckNote.SECTION_OK, CheckNote.SECTION_UNCONFIRMED -> n.args.firstOrNull().orEmpty().let { path ->
        val ok = n.id == CheckNote.SECTION_OK
        if (path.isEmpty()) stringResource(if (ok) R.string.video_search_note_section_link else R.string.video_search_note_section_link_unconfirmed)
        else stringResource(if (ok) R.string.video_search_note_section_ok else R.string.video_search_note_section_unconfirmed, path)
    }
    else -> stringResource(plainNote(n.id), *n.args.toTypedArray())
}

private fun plainNote(id: CheckNote): Int = when (id) {
    CheckNote.MOVED -> R.string.video_search_note_moved
    CheckNote.BLOCKED -> R.string.video_search_note_blocked
    CheckNote.AGE -> R.string.video_search_note_age
    CheckNote.CONSENT -> R.string.video_search_note_consent
    CheckNote.HTTP -> R.string.video_search_note_http
    CheckNote.NO_ANSWER -> R.string.video_search_note_no_answer
    CheckNote.TOO_MANY -> R.string.video_search_note_too_many
    CheckNote.NEED_WORD -> R.string.video_search_note_need_word
    CheckNote.SEARCH_OK -> R.string.video_search_note_search_ok
    CheckNote.SEARCH_ONE -> R.string.video_search_note_search_one
    CheckNote.SEARCH_FOUND -> R.string.video_search_note_search_found
    CheckNote.SEARCH_IGNORES -> R.string.video_search_note_search_ignores
    CheckNote.SEARCH_NO_WORD -> R.string.video_search_note_search_no_word
    CheckNote.SEARCH_NOTHING -> R.string.video_search_note_search_nothing
    CheckNote.EMPTY_FILLED -> R.string.video_search_note_empty_filled
    CheckNote.EMPTY_CLEAN -> R.string.video_search_note_empty_clean
    CheckNote.FILMS -> R.string.video_search_note_films
    CheckNote.THUMBS -> R.string.video_search_note_thumbs
    CheckNote.DURATIONS -> R.string.video_search_note_durations
    CheckNote.SIDE -> R.string.video_search_note_side
    CheckNote.IMAGES_NEEDED -> R.string.video_search_note_images_needed
    CheckNote.NO_FILMS -> R.string.video_search_note_no_films
    CheckNote.PAGES_SHORT -> R.string.video_search_note_pages_short
    CheckNote.PAGES_FAILED -> R.string.video_search_note_pages_failed
    CheckNote.VIDEO_DURATION -> R.string.video_search_note_video_duration
    CheckNote.VIDEO_NO_DURATION -> R.string.video_search_note_video_no_duration
    CheckNote.VIDEO_PEOPLE -> R.string.video_search_note_video_people
    CheckNote.VIDEO_TAGS -> R.string.video_search_note_video_tags
    CheckNote.VIDEO_NOTHING -> R.string.video_search_note_video_nothing
    CheckNote.VIDEO_COMPARED -> R.string.video_search_note_video_compared
    CheckNote.VIDEO_DURATIONS -> R.string.video_search_note_video_durations
    CheckNote.DESCRIPTION_OK -> R.string.video_search_note_description_ok
    CheckNote.DESCRIPTION_NONE -> R.string.video_search_note_description_none
    CheckNote.DATE_LIST -> R.string.video_search_note_date_list
    CheckNote.DATE_FILM -> R.string.video_search_note_date_film
    CheckNote.DATE_ROUGH -> R.string.video_search_note_date_rough
    CheckNote.DATE_NONE -> R.string.video_search_note_date_none
    CheckNote.ON_LIST -> R.string.video_search_note_on_list
    CheckNote.ON_FILM -> R.string.video_search_note_on_film
    CheckNote.NOT_ON_FILM -> R.string.video_search_note_not_on_film
    CheckNote.SECTION_NUMBERS -> R.string.video_search_note_section_numbers
    CheckNote.SECTION_NO_INDEX -> R.string.video_search_note_section_no_index
    CheckNote.SECTION_UNKNOWN -> R.string.video_search_note_section_unknown
    CheckNote.SECTION_REJECTED -> R.string.video_search_note_section_rejected
    CheckNote.SECTION_OFF -> R.string.video_search_note_section_off
    CheckNote.BY_SEARCH -> R.string.video_search_note_by_search
    CheckNote.NOT_BY_SEARCH -> R.string.video_search_note_not_by_search
    CheckNote.LABELS -> R.string.video_search_note_labels
    CheckNote.NO_LABELS -> R.string.video_search_note_no_labels
    CheckNote.JOINED -> R.string.video_search_note_joined
    CheckNote.NOT_JOINED -> R.string.video_search_note_not_joined
    CheckNote.LIGHT_OK -> R.string.video_search_note_light_ok
    CheckNote.LIGHT_DIFFERENT -> R.string.video_search_note_light_different
    CheckNote.LIGHT_IMAGES -> R.string.video_search_note_light_images
    CheckNote.LIGHT_MANUAL -> R.string.video_search_note_light_manual
    else -> R.string.video_search_note_not_reached
}
