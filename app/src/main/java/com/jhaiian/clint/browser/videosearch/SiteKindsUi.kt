package com.jhaiian.clint.browser.videosearch

import android.content.SharedPreferences
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jhaiian.clint.R
import kotlinx.coroutines.launch

/** Zapis ręcznego wyboru: sam z siebie, zawsze widoczny, zawsze ukryty. */
private enum class Shown(val value: Boolean?) { AUTO(null), YES(true), NO(false) }

/** Rodzaje, od których można zacząć szukanie na stronie, w jednym wierszu. Zmiana [version] albo [edit] liczy je od nowa. */
@Composable
internal fun kindsSummary(prefs: SharedPreferences, site: SearchSource, version: Int, edit: Any?): String {
    val abilities by loadedAbilities(prefs, site, version to edit)
    val map = abilities ?: return stringResource(R.string.video_search_kinds_summary)
    val names = SectionKind.entries.filter { map[it]?.start == Ability.YES }.map { stringResource(sectionName(it)).lowercase() }
    return if (names.isEmpty()) stringResource(R.string.video_search_kinds_summary) else names.joinToString(", ")
}

/** Karta możliwości strony po wczytaniu jej spisu z dysku. */
@Composable
private fun loadedAbilities(prefs: SharedPreferences, site: SearchSource, key: Any?) = remember(site) { mutableStateOf<Map<SectionKind, KindAbility>?>(null) }.also { state ->
    LaunchedEffect(site, key) {
        SiteCatalogs.load(site.id)
        state.value = SiteCatalogs.abilities(prefs, site)
    }
}

/** Co można szukać na stronie: wynik sprawdzenia, ręczne pokazanie albo ukrycie rodzaju i odświeżenie spisu. */
@Composable
internal fun KindsSheet(prefs: SharedPreferences, site: SearchSource, engine: VideoSearchEngine?, busy: Boolean, onDismiss: () -> Unit) {
    var version by remember { mutableStateOf(0) }
    var reading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val abilities by loadedAbilities(prefs, site, version)
    val forced = remember(version) { SiteCatalogs.forced(prefs, site.id) }
    val catalog = remember(version, abilities) { SiteCatalogs.get(site.id) }
    val scope = rememberCoroutineScope()
    SearchSheet(stringResource(R.string.video_search_kinds_title), onDismiss) {
        FieldNote(stringResource(R.string.video_search_kinds_help))
        Box(Modifier.height(8.dp))
        val labels = listOf(Shown.AUTO to stringResource(R.string.video_search_kinds_auto), Shown.YES to stringResource(R.string.video_search_kinds_show), Shown.NO to stringResource(R.string.video_search_kinds_hide))
        SectionKind.entries.forEach { kind ->
            val count = catalog?.entries(kind)?.size ?: 0
            val state = listOfNotNull(abilities?.get(kind)?.let { stringResource(abilityLabel(it)) }, if (count > 0) pluralStringResource(R.plurals.video_search_kinds_listed, count, count) else null).joinToString(", ")
            SettingSegments(stringResource(sectionName(kind)), state.ifEmpty { null }, labels, Shown.entries.first { it.value == forced[kind] }) { SiteCatalogs.saveForced(prefs, site.id, kind, it.value); version++ }
        }
        SettingsDivider()
        SettingLine(stringResource(R.string.video_search_catalog_refresh), when {
            reading -> stringResource(R.string.video_search_list_reading)
            failed -> stringResource(R.string.video_search_list_failed)
            catalog != null -> stringResource(R.string.video_search_catalog_at, ago(catalog.at))
            else -> stringResource(R.string.video_search_catalog_none)
        }) {
            if (engine == null || reading || busy) return@SettingLine
            reading = true
            failed = false
            engine.readCatalog(site, true, { _, _ -> }) { found -> scope.launch { reading = false; failed = found == null; version++ } }
        }
        Box(Modifier.height(14.dp))
    }
}

private fun abilityLabel(a: KindAbility): Int = when {
    a.start == Ability.YES -> R.string.video_search_kinds_yes
    a.missing -> R.string.video_search_kinds_no
    a.narrow == Ability.YES -> R.string.video_search_kinds_narrow
    a.start == Ability.NO -> R.string.video_search_kinds_no
    else -> R.string.video_search_kinds_unknown
}
