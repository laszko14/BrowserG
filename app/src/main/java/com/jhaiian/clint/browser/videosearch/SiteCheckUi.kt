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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors

internal fun ago(at: Long): String = DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

/** Pełny ekran sprawdzania jednej strony: wyniki na bieżąco, dowód po dotknięciu i sposoby naprawy. */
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

    SettingsScreen(target.source.name.ifEmpty { target.origin.substringAfter("://") }, { m.close() }, trailing = {
        if (running) SheetLink(stringResource(R.string.video_search_stop)) { m.stop() }
        else if (results.isNotEmpty()) SheetLink(stringResource(R.string.video_search_check_again)) { m.start() }
    }) {
        if (running) LinearProgressIndicator({ results.count { it.status != CheckStatus.WAITING && it.status != CheckStatus.RUNNING }.toFloat() / results.size.coerceAtLeast(1) },
            Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 10.dp), color = colors.primary, trackColor = colors.divider, drawStopIndicator = {})
        if (results.isEmpty()) Text(stringResource(R.string.video_search_check_intro), color = colors.secondaryText, fontSize = 14.5.sp, lineHeight = 20.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp))
        if (done) Summary(results, profile)
        // Najpierw to, na co trzeba odpowiedzieć, a dopiero pod tym lista kroków.
        if (done && target.isNew) Answer(stringResource(R.string.video_search_check_not_added), R.string.video_search_check_manual, warn = true) { onManual(target.origin) }
        if (done) m.proposal(id)?.let { template -> Answer(stringResource(R.string.video_search_check_proposal, template), R.string.video_search_check_accept) { m.accept(id) } }
        if (done && profile?.before != null) Answer(stringResource(R.string.video_search_check_changed), R.string.video_search_check_undo) { m.undo(id) }
        results.forEach { r -> StepRow(r, onVisit = { open(false) }) }
        if (!running) {
            if (results.isNotEmpty()) SettingsDivider()
            SettingsGroup(stringResource(R.string.video_search_check_word))
            EditBox(m.word, "", stringResource(R.string.video_search_check_word), Modifier.padding(horizontal = 18.dp)) { m.word = it.take(40) }
            FieldNote(stringResource(R.string.video_search_check_word_help))
            SheetButton(stringResource(if (done) R.string.video_search_check_again else R.string.video_search_check_start), strong = !done, modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp)) { m.start() }
            if (!target.isNew) {
                SettingLink(stringResource(R.string.video_search_site_point), stringResource(R.string.video_search_site_point_summary)) { open(true) }
                if (hinted) SettingLine(stringResource(R.string.video_search_pick_forget)) { m.clearHints(id) }
                SettingLink(stringResource(R.string.video_search_check_own_test), stringResource(R.string.video_search_site_own_test_summary)) { onTest(target.source) }
            }
            if (m.hasLog(id)) SettingLine(stringResource(R.string.video_search_site_log), stringResource(R.string.video_search_memory_log_summary)) { copyCheckLog(context, m.log(id)) }
        }
    }
}

internal fun copyCheckLog(context: Context, text: String) {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("BrowserG log", text))
    Toast.makeText(context, R.string.video_search_log_copied, Toast.LENGTH_SHORT).show()
}

/** Wiadomość po sprawdzeniu, z przyciskiem. */
@Composable
private fun Answer(text: String, action: Int, warn: Boolean = false, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp).clip(RoundedCornerShape(18.dp)).background(colors.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(text, color = if (warn) colors.colorError else colors.onSurface, fontSize = 14.5.sp, lineHeight = 20.sp)
        SheetButton(stringResource(action), strong = false, modifier = Modifier.fillMaxWidth(), onClick = onClick)
    }
}

@Composable
private fun Summary(results: List<CheckResult>, profile: SiteProfile?) {
    val colors = LocalClintColors.current
    val score = CheckScore.of(results)
    Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(R.string.video_search_check_score, score.ok, score.of), color = colors.onSurface, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        if (profile != null) Text(if (profile.suspect) stringResource(R.string.video_search_check_suspect) else stringResource(R.string.video_search_site_checked, ago(profile.at)),
            color = if (profile.suspect) colors.colorError else colors.secondaryText, fontSize = 13.5.sp)
        // Wynik z wersji, która nie sprawdzała jeszcze kategorii.
        if (profile != null && results.none { it.step == CheckStep.CATEGORY }) Text(stringResource(R.string.video_search_check_outdated), color = colors.primary, fontSize = 13.5.sp)
    }
}

@Composable
private fun StepRow(r: CheckResult, onVisit: () -> Unit) {
    val colors = LocalClintColors.current
    val trouble = r.status == CheckStatus.FAIL || r.status == CheckStatus.PART || r.status == CheckStatus.UNCHECKED
    var expanded by remember(r.step) { mutableStateOf(false) }
    val visit = r.notes.any { it.id == CheckNote.AGE || it.id == CheckNote.BLOCKED || it.id == CheckNote.CONSENT || it.id == CheckNote.NO_ANSWER }
    val state = statusLabel(r.status)?.let { stringResource(it) }
    Row(Modifier.fillMaxWidth().clickable(enabled = r.notes.size > 1 && !trouble) { expanded = !expanded }.padding(horizontal = 18.dp, vertical = 9.dp).semantics { if (state != null) stateDescription = state }) {
        StepMark(r.status)
        Column(Modifier.weight(1f).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(stepLabel(r.step)), color = if (r.status == CheckStatus.WAITING) colors.secondaryText else colors.onSurface, fontSize = 16.sp, lineHeight = 21.sp)
            if (r.status == CheckStatus.RUNNING) StepNote(stringResource(R.string.video_search_check_running))
            if (r.notes.isEmpty() && r.status == CheckStatus.NONE && state != null) StepNote(state.replaceFirstChar { it.uppercase() })
            // Przy kłopocie widać wszystko od razu, przy powodzeniu wystarczy główny dowód.
            (if (expanded || trouble) r.notes else r.notes.take(1)).forEach { n -> StepNote(noteText(n)) }
            if (visit) Text(stringResource(R.string.video_search_open_page), color = colors.primary, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onVisit).padding(vertical = 9.dp))
        }
    }
}

@Composable
private fun StepNote(text: String) = Text(text, color = LocalClintColors.current.secondaryText, fontSize = 13.5.sp, lineHeight = 18.sp)

/** Znak wyniku w kółku: pełne, gdy krok się powiódł, puste, gdy jeszcze czeka. */
@Composable
private fun StepMark(status: CheckStatus) {
    val colors = LocalClintColors.current
    val tint = checkColor(status)
    Box(Modifier.padding(top = 1.dp).size(24.dp), contentAlignment = Alignment.Center) {
        when (status) {
            CheckStatus.RUNNING -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = colors.primary)
            CheckStatus.WAITING -> Box(Modifier.size(22.dp).border(1.5.dp, tint, CircleShape))
            CheckStatus.NONE, CheckStatus.UNCHECKED -> {
                Box(Modifier.size(22.dp).border(1.5.dp, tint, CircleShape))
                if (status == CheckStatus.NONE) Icon(Icons.Filled.Remove, null, tint = colors.secondaryText, modifier = Modifier.size(14.dp))
                else Text("?", color = colors.secondaryText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
            else -> {
                Box(Modifier.size(24.dp).clip(CircleShape).background(tint))
                Icon(if (status == CheckStatus.OK) Icons.Filled.Check else if (status == CheckStatus.PART) Icons.Filled.Remove else Icons.Filled.Close, null, tint = colors.background, modifier = Modifier.size(16.dp))
            }
        }
    }
}

internal fun stepLabel(step: CheckStep): Int = when (step) {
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
    CheckStep.CATEGORY -> R.string.video_search_step_category
    CheckStep.COMBINE -> R.string.video_search_step_combine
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
    CheckNote.CATALOG -> R.string.video_search_note_catalog
    CheckNote.CATALOG_COUNTS -> R.string.video_search_note_catalog_counts
    CheckNote.CATEGORY_OK -> R.string.video_search_note_category_ok
    CheckNote.CATEGORY_SHORT -> R.string.video_search_note_category_short
    CheckNote.CATEGORY_ONE_PAGE -> R.string.video_search_note_category_one_page
    CheckNote.CATEGORY_FAILED -> R.string.video_search_note_category_failed
    CheckNote.PAIR_PERSON -> R.string.video_search_note_pair_person
    CheckNote.PAIR_PERSON_UNSURE -> R.string.video_search_note_pair_person_unsure
    CheckNote.PAIR_PERSON_NONE -> R.string.video_search_note_pair_person_none
    CheckNote.PAIR_TAG -> R.string.video_search_note_pair_tag
    CheckNote.PAIR_TAG_UNSURE -> R.string.video_search_note_pair_tag_unsure
    CheckNote.PAIR_TAG_NONE -> R.string.video_search_note_pair_tag_none
    CheckNote.PAIR_NO_FILM -> R.string.video_search_note_pair_no_film
    CheckNote.LIGHT_OK -> R.string.video_search_note_light_ok
    CheckNote.LIGHT_DIFFERENT -> R.string.video_search_note_light_different
    CheckNote.LIGHT_IMAGES -> R.string.video_search_note_light_images
    CheckNote.LIGHT_MANUAL -> R.string.video_search_note_light_manual
    else -> R.string.video_search_note_not_reached
}
