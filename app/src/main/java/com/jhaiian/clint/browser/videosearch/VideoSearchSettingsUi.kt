package com.jhaiian.clint.browser.videosearch

import android.content.SharedPreferences
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.webview.ClintWebView
import org.json.JSONObject

/** Daje wyszukiwarce dostęp do otwartej karty przeglądarki (dla „Dodaj bieżącą stronę”) i do otwierania filmów w tle. Ustawia MainActivity. */
internal object VideoSearchBridge {
    @Volatile var activeView: (() -> ClintWebView?)? = null
    @Volatile var tabs: FilmTabs? = null
}

/** Strona do dopisania ręcznie; [note]: nie znaleziono na niej wyszukiwarki, więc adres trzeba uzupełnić. */
internal data class NewSite(val name: String, val template: String, val note: Boolean = false)

/**
 * Ustawienia wyszukiwarki: lista działów, a za nią osobne ekrany. [start] to ekran, od którego zaczyna użytkownik
 * i z którego „Wstecz” zamyka ustawienia.
 */
@Composable
internal fun VideoSearchSettingsContent(prefs: SharedPreferences, onBack: () -> Unit, tester: VideoSearchEngine? = null, adding: String? = null, start: SettingsPage = SettingsPage.MAIN) {
    val context = LocalContext.current
    var sources by remember { mutableStateOf(VideoSearchPrefs.sources(prefs)) }
    var page by rememberSaveable { mutableStateOf(start) }
    var siteId by rememberSaveable { mutableStateOf("") }
    var newSite by remember { mutableStateOf<NewSite?>(null) }
    var addSheet by rememberSaveable { mutableStateOf(false) }
    var ownTest by remember { mutableStateOf<SearchSource?>(null) }
    // Przed wczesnym wyjściem niżej, żeby powrót ze sprawdzania nie dodał strony drugi raz.
    var toAdd by rememberSaveable { mutableStateOf(adding) }
    val sitesList = rememberLazyListState()

    fun persist(list: List<SearchSource>) { sources = list; VideoSearchPrefs.saveSources(prefs, list) }

    val check = remember(tester) { tester?.let { SiteCheckModel(context, it, prefs, { sources }, ::persist) } }
    val test = remember(tester) { tester?.let { SiteTestModel(it, prefs) { sources } } }

    /** Zapis zmienionej strony. Inny adres wyszukiwania albo ręczny sposób: to, czego nauczono się wcześniej, przestaje obowiązywać. */
    fun update(changed: SearchSource) {
        val old = sources.firstOrNull { it.id == changed.id } ?: return
        if (changed.template != old.template) {
            if (check?.running == changed.id) check.stop()
            VideoSearchPrefs.forgetSource(prefs, changed.id)
        } else if (changed.mode != old.mode && changed.mode != PagingMode.AUTO) VideoSearchPrefs.saveLearnedPaging(prefs, changed.id, null)
        persist(sources.map { if (it.id == changed.id) changed else it })
    }

    fun delete(id: String) {
        if (check?.running == id) check.stop()
        persist(sources.filter { it.id != id })
        VideoSearchPrefs.forgetSource(prefs, id)
        VideoSearchPrefs.selectedIds(prefs)?.let { VideoSearchPrefs.saveSelected(prefs, it - id) }
        page = SettingsPage.SITES
    }

    fun addOpenPage() {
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
            val detected = parsed?.optString("template").orEmpty()
            val origin = parsed?.optString("origin").orEmpty().ifBlank { "https://$host" }
            newSite = NewSite(parsed?.optString("name").orEmpty().ifBlank { host }, detected.ifBlank { "$origin/search?q={q}" }, note = detected.isBlank())
        }
    }

    LaunchedEffect(Unit) {
        val address = toAdd ?: return@LaunchedEffect
        toAdd = null
        if (address.isEmpty()) addOpenPage() else check?.add(address)
    }

    val testing = ownTest
    if (testing != null && tester != null) OwnTestSheet(testing, prefs, tester) { tester.cancel(); ownTest = null }

    if (test?.open != null) {
        SiteTestScreen(test)
        return
    }
    if (check?.open != null) {
        SiteCheckScreen(check, prefs, onTest = { check.stop(); ownTest = it }, onManual = { origin ->
            check.close()
            newSite = NewSite("", "$origin/search?q={q}")
        })
        return
    }

    val back: () -> Unit = { page.up?.takeIf { page != start }?.let { page = it } ?: onBack() }
    BackHandler(enabled = page != start && page.up != null) { back() }
    val site = sources.firstOrNull { it.id == siteId }
    when (page) {
        SettingsPage.MAIN -> MainSettings(prefs, sources, back) { page = it }
        SettingsPage.SITES -> SitesSettings(prefs, sources, check, sitesList, back, onAdd = { addSheet = true }, onChange = ::update) { siteId = it; page = SettingsPage.SITE }
        SettingsPage.SITE -> if (site != null) SiteSettings(prefs, site, check, tester, back, onChange = ::update, onDelete = { delete(site.id) }, onAdvanced = { page = SettingsPage.ADVANCED },
            onOwnTest = { check?.stop(); ownTest = site }, onFullTest = { check?.stop(); test?.show(site) })
        else LaunchedEffect(Unit) { page = SettingsPage.SITES }
        SettingsPage.ADVANCED -> if (site != null) AdvancedSettings(prefs, site, back, ::update) else LaunchedEffect(Unit) { page = SettingsPage.SITES }
        SettingsPage.RESULTS -> ResultsSettings(prefs, back)
        SettingsPage.MERGE -> MergeSettings(prefs, sources, back)
        SettingsPage.SPEED -> SpeedSettings(prefs, back)
    }

    if (addSheet) AddSiteSheet(onDismiss = { addSheet = false }, onOpenPage = ::addOpenPage, onManual = { newSite = NewSite("", "https://") }, onAddress = { check?.add(it) ?: false })
    newSite?.let { draft ->
        ManualSiteSheet(draft, onDismiss = { newSite = null }) { name, template ->
            val made = SearchSource(VideoSearchPrefs.newId(), name, template)
            persist(sources + made)
            siteId = made.id
            page = SettingsPage.SITE
        }
    }
}
