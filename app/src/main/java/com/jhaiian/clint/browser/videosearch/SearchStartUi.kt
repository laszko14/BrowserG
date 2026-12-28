package com.jhaiian.clint.browser.videosearch

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.theme.LocalClintColors

/** Góra ekranu wpisywania; [onClear] null: nie ma czego czyścić. */
@Composable
internal fun StartBar(onBack: () -> Unit, onClear: (() -> Unit)?, onSettings: () -> Unit) {
    val colors = LocalClintColors.current
    Row(Modifier.fillMaxWidth().height(RESULTS_BAR_HEIGHT).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.video_search_back), tint = colors.onSurface) }
        Text(stringResource(R.string.video_search_title), color = colors.onSurface, fontSize = 19.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 6.dp).semantics { heading() })
        if (onClear != null) IconButton(onClick = onClear, modifier = Modifier.size(44.dp)) { Icon(Icons.Filled.DeleteSweep, stringResource(R.string.video_search_clear), tint = colors.iconTint, modifier = Modifier.size(23.dp)) }
        IconButton(onClick = onSettings, modifier = Modifier.size(44.dp)) { Icon(Icons.Filled.Settings, stringResource(R.string.video_search_settings), tint = colors.iconTint, modifier = Modifier.size(23.dp)) }
    }
}

/** „Szukam na 8 z 10 stron”; dotknięcie otwiera wybór stron. */
@Composable
internal fun SitesLine(c: VideoSearchController, onOpen: () -> Unit) {
    val colors = LocalClintColors.current
    val all = c.sources.count { it.enabled }
    val chosen = c.chosenSources()
    if (all == 0) return
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).heightIn(min = 44.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.video_search_on), color = colors.secondaryText, fontSize = 14.sp, modifier = Modifier.padding(end = 5.dp))
        Text(
            if (chosen.size == 1) chosen[0].name else if (chosen.size == all) pluralStringResource(R.plurals.video_search_on_sites, all, all) else stringResource(R.string.video_search_on_some, chosen.size, all),
            color = colors.primary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
        )
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = colors.primary, modifier = Modifier.size(19.dp))
    }
}

/** Pod polem: tagi i wytwórnie znalezionych filmów, podpowiedzi nazw i ostatnie szukania pasujące do wpisanego tekstu. */
@Composable
internal fun StartList(c: VideoSearchController, onFound: (String) -> Unit, onHistory: (String) -> Unit) {
    val colors = LocalClintColors.current
    val hints = remember(c.query, c.kind, c.chips, c.history) { c.hints() }
    val found = remember(c.query, c.kind, c.chips, c.tagCounts, c.tagFilter, c.studioCounts, c.studioFilter, c.categoryCounts, c.categoryFilter) { c.resultHints() }
    val site = c.site
    val listed = c.siteHints()
    val history = remember(c.query, c.history) { HistoryPick.matching(c.history, c.query) }
    val kind = hints.firstOrNull()?.kind ?: c.kind ?: PartKind.TAG
    val tint = partColors().getValue(kind)
    val studio = kind == PartKind.STUDIO
    val typed = c.query.trim().trimStart('#', '@', '~')
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (found.isNotEmpty()) {
            item(key = "found") { SheetSection(stringResource(if (studio) R.string.video_search_studios_found else if (kind == PartKind.CATEGORY) R.string.video_search_categories_found else R.string.video_search_tags_found)) }
            items(found, key = { "found-" + it.key }) { t -> HintRow(t.name, typed, tint, t.count) { onFound(t.name) } }
        }
        if (hints.isNotEmpty()) {
            item(key = "hints") {
                SheetSection(stringResource(when {
                    kind == PartKind.PERSON -> R.string.video_search_names_person
                    kind == PartKind.CATEGORY -> R.string.video_search_names_category_recent
                    studio -> if (found.isEmpty()) R.string.video_search_names_studio else R.string.video_search_studios_other
                    else -> if (found.isEmpty()) R.string.video_search_names_tag else R.string.video_search_tags_other
                }))
            }
            items(hints, key = { "hint-" + it.key }) { h -> HintRow(h.name, typed, tint, null) { c.pickHint(h) } }
        }
        siteList(c, site, listed, typed, tint)
        if (history.isNotEmpty()) {
            item(key = "history") { SheetSection(stringResource(R.string.video_search_recent), if (typed.isEmpty()) stringResource(R.string.video_search_clear_short) else null) { c.clearHistoryDialog = true } }
            items(history, key = { "history-" + it.query }) { entry ->
                Row(Modifier.fillMaxWidth().clickable { onHistory(entry.query) }.heightIn(min = 48.dp).padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.History, null, tint = colors.secondaryText, modifier = Modifier.size(19.dp))
                    Text(historyText(entry.query), color = colors.onSurface, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 14.dp, end = 6.dp))
                    IconButton(onClick = { c.deleteHistory(entry) }, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Filled.Close, stringResource(R.string.video_search_history_delete), tint = colors.secondaryText, modifier = Modifier.size(17.dp))
                    }
                }
            }
        }
        if (found.isEmpty() && hints.isEmpty() && listed.isEmpty() && c.history.isEmpty() && typed.isEmpty()) item(key = "intro") {
            Text(stringResource(R.string.video_search_intro), color = colors.secondaryText, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp))
        }
    }
}

/** Podpowiedź; wpisane litery są pogrubione. [count]: ile znalezionych filmów ma ten tag, null przy nazwach do dołożenia. */
@Composable
internal fun HintRow(name: String, typed: String, tint: Color, count: Int?, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    val text = remember(name, typed) {
        buildAnnotatedString {
            append(name)
            val at = if (typed.isEmpty()) -1 else name.indexOf(typed, ignoreCase = true)
            if (at >= 0) addStyle(SpanStyle(fontWeight = FontWeight.Bold), at, at + typed.length)
        }
    }
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 46.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = tint, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 12.dp))
        if (count != null) Text(count.toString(), color = colors.secondaryText, fontSize = 13.sp)
        else Icon(Icons.Filled.Add, null, tint = colors.secondaryText, modifier = Modifier.size(19.dp))
    }
}

/** Pierwsze uruchomienie: wystarczy adres strony. [onAdd] dostaje adres albo pusty tekst, gdy chodzi o stronę otwartą w przeglądarce. */
@Composable
internal fun FirstSite(onAdd: (String) -> Unit) {
    val colors = LocalClintColors.current
    val context = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    val submit = { if (SiteTemplates.origin(text) == null) wrong = true else onAdd(text) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Filled.Language, null, tint = colors.secondaryText, modifier = Modifier.size(44.dp))
        Text(stringResource(R.string.video_search_first_title), color = colors.onSurface, fontSize = 20.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 14.dp).semantics { heading() })
        Text(stringResource(R.string.video_search_add_help), color = colors.secondaryText, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp, bottom = 18.dp))
        OutlinedTextField(
            value = text, onValueChange = { text = it.trim().take(300); wrong = false }, singleLine = true, isError = wrong, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.video_search_add_address)) }, placeholder = { Text("strona.pl") },
            supportingText = if (wrong) ({ Text(stringResource(R.string.video_search_add_wrong), color = colors.colorError) }) else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { submit() })
        )
        SheetButton(stringResource(R.string.video_search_find_check), strong = true, modifier = Modifier.fillMaxWidth().padding(top = 10.dp), enabled = text.isNotEmpty()) { submit() }
        Text(stringResource(R.string.video_search_first_open), color = colors.secondaryText, fontSize = 14.sp, modifier = Modifier.padding(top = 32.dp, bottom = 10.dp))
        SheetButton(stringResource(R.string.video_search_add_current), strong = false, modifier = Modifier.fillMaxWidth()) {
            val url = VideoSearchBridge.activeView?.invoke()?.url.orEmpty()
            if (url.startsWith("http://") || url.startsWith("https://")) onAdd("") else Toast.makeText(context, R.string.video_search_add_current_none, Toast.LENGTH_SHORT).show()
        }
    }
}
