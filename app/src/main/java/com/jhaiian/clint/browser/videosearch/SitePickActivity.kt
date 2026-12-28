package com.jhaiian.clint.browser.videosearch

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import com.jhaiian.clint.R
import com.jhaiian.clint.base.ClintActivity
import com.jhaiian.clint.browser.webview.ClintGecko
import com.jhaiian.clint.browser.webview.ClintWebView
import com.jhaiian.clint.browser.webview.ClintWebViewClient
import com.jhaiian.clint.ui.safeTopBarPadding
import com.jhaiian.clint.ui.theme.ClintComposeTheme
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Co użytkownik wskazuje; [key] to nazwa w `video_search_pick.js`. */
private enum class PickKind(val key: String, val label: Int, val help: Int) {
    NONE("", R.string.video_search_pick_browse, R.string.video_search_pick_help_browse),
    FILM("film", R.string.video_search_pick_film, R.string.video_search_pick_help_film),
    NEXT("next", R.string.video_search_pick_next, R.string.video_search_pick_help_next),
    PERSON("person", R.string.video_search_pick_person, R.string.video_search_pick_help_person),
    TAG("tag", R.string.video_search_pick_tag, R.string.video_search_pick_help_tag),
    STUDIO("studio", R.string.video_search_pick_studio, R.string.video_search_pick_help_studio),
    CATEGORY("category", R.string.video_search_pick_category, R.string.video_search_pick_help_category),
    DESCRIPTION("desc", R.string.video_search_pick_description, R.string.video_search_pick_help_description);

    /** Dział, którego adres wynika ze wskazanego linku. */
    val section: SectionKind? get() = when (this) {
        PERSON -> SectionKind.PERSON
        TAG -> SectionKind.TAG
        STUDIO -> SectionKind.STUDIO
        CATEGORY -> SectionKind.CATEGORY
        NONE, FILM, NEXT, DESCRIPTION -> null
    }
}

/**
 * Otwarta strona wyszukiwarki, z tymi samymi ciasteczkami co ukryte karty: do odpowiedzi na pytanie o wiek lub zgodę oraz
 * do wskazania filmu, przycisku „Następna”, linku działu i opisu filmu, gdy aplikacja sama ich nie rozpoznaje.
 */
internal class SitePickActivity : ClintActivity() {
    private lateinit var view: ClintWebView
    private var kind by mutableStateOf(PickKind.NONE)
    private var picked by mutableStateOf<JSONObject?>(null)
    private var template by mutableStateOf<String?>(null)
    private var saved by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ClintGecko.init(this)
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val id = intent.getStringExtra(EXTRA_ID).orEmpty()
        val picking = intent.getBooleanExtra(EXTRA_PICK, false)
        view = ClintWebView(this).apply {
            settings.javaScriptEnabled = prefs.getBoolean("javascript_enabled", true)
            settings.userAgentString = ClintGecko.defaultUserAgent()
            webViewClient = ClintWebViewClient(prefs = prefs, getTabId = { "video_search" })
            webChromeClient = null
            loadUrl(intent.getStringExtra(EXTRA_URL).orEmpty())
        }
        val script = if (picking) assets.open("JavaScript/video_search_pick.js").bufferedReader().use { it.readText() } else ""
        setContent {
            ClintComposeTheme(theme = prefs.getString("app_theme", "system") ?: "system") {
                val colors = LocalClintColors.current
                BackHandler { if (view.canGoBack()) view.goBack() else finish() }
                Column(Modifier.fillMaxSize().background(colors.background).safeTopBarPadding().navigationBarsPadding()) {
                    AndroidView(factory = { FrameLayout(it).apply { addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)) } },
                        modifier = Modifier.weight(1f).fillMaxWidth())
                    Column(Modifier.fillMaxWidth().background(colors.surface).padding(horizontal = 12.dp, vertical = 6.dp)) {
                        if (picking) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PickKind.entries.forEach { k -> Chip(stringResource(k.label), kind == k) { choose(k) } }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(message(picking), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
                            if (usable()) TextButton(onClick = { save(prefs, id) }) { Text(stringResource(R.string.video_search_save), color = colors.primary) }
                            TextButton(onClick = {
                                // Bez wskazań nie ma czego sprawdzać; po samym otwarciu strony sprawdzanie rusza od nowa.
                                setResult(if (!picking || saved > 0) Activity.RESULT_OK else Activity.RESULT_CANCELED)
                                finish()
                            }) { Text(stringResource(R.string.video_search_pick_done), color = colors.primary) }
                        }
                    }
                }
            }
        }
        if (picking) lifecycleScope.launch {
            while (true) {
                delay(POLL_MS)
                val asked = kind
                view.evaluateJavascript("window.__bgvsPickKind=${JSONObject.quote(asked.key)};\n$script") { raw ->
                    val now = runCatching { JSONObject(raw.orEmpty()).optJSONObject("picked") }.getOrNull()
                    if (now != null && asked == kind && now.toString() != picked?.toString()) show(now)
                }
            }
        }
    }

    private fun choose(k: PickKind) {
        kind = k
        picked = null
        template = null
    }

    private fun show(now: JSONObject) {
        picked = now
        template = if (kind.section != null) SiteNames.single(now.optString("href"), now.optString("text")) else null
    }

    private fun usable(): Boolean = picked?.optBoolean("ok") == true && when (kind) {
        PickKind.NONE -> false
        PickKind.FILM -> (picked?.optInt("count") ?: 0) >= MIN_CARDS
        PickKind.NEXT, PickKind.DESCRIPTION -> true
        PickKind.PERSON, PickKind.TAG, PickKind.STUDIO, PickKind.CATEGORY -> template != null
    }

    @Composable
    private fun message(picking: Boolean): String {
        val p = picked
        return when {
            !picking -> stringResource(R.string.video_search_pick_help_visit)
            p == null -> if (saved > 0 && kind == PickKind.NONE) stringResource(R.string.video_search_pick_saved) else stringResource(kind.help)
            !usable() -> stringResource(R.string.video_search_pick_unusable)
            kind == PickKind.FILM -> stringResource(R.string.video_search_pick_found_films, p.optInt("count"))
            kind == PickKind.NEXT -> stringResource(R.string.video_search_pick_found_next)
            kind == PickKind.DESCRIPTION -> stringResource(R.string.video_search_pick_found_description)
            else -> stringResource(R.string.video_search_pick_found_section, template.orEmpty().substringAfter("://").substringAfter('/'))
        }
    }

    private fun save(prefs: android.content.SharedPreferences, id: String) {
        val p = picked ?: return
        when (kind) {
            PickKind.FILM -> SiteProfileStore.saveHint(prefs, id, "card", p.optString("sel"))
            PickKind.NEXT -> {
                SiteProfileStore.saveHint(prefs, id, "next", p.optString("sel"))
                // Dawny sposób przechodzenia dalej nie może wyprzedzić wskazanego przycisku.
                VideoSearchPrefs.saveLearnedPaging(prefs, id, LearnedPaging(if (p.optString("href").startsWith("http")) PagingMode.NEXT else PagingMode.BUTTON))
            }
            PickKind.DESCRIPTION -> SiteProfileStore.saveHint(prefs, id, "desc", p.optString("sel"))
            PickKind.PERSON, PickKind.TAG, PickKind.STUDIO, PickKind.CATEGORY -> template?.let { t -> kind.section?.let { VideoSearchPrefs.saveSection(prefs, id, it, LearnedSection(t)) } }
            PickKind.NONE -> return
        }
        // Układ strony mógł się zmienić razem ze wskazaniem, więc szybki odczyt trzeba sprawdzić od nowa.
        VideoSearchPrefs.saveRoute(prefs, id, null)
        saved++
        choose(PickKind.NONE)
    }

    override fun onDestroy() {
        runCatching { (view.parent as? ViewGroup)?.removeView(view) }
        runCatching { view.destroy() }
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_ID = "id"
        private const val EXTRA_URL = "url"
        private const val EXTRA_PICK = "pick"
        private const val POLL_MS = 500L
        private const val MIN_CARDS = 3

        fun intent(context: Context, id: String, url: String, pick: Boolean): Intent =
            Intent(context, SitePickActivity::class.java).putExtra(EXTRA_ID, id).putExtra(EXTRA_URL, url).putExtra(EXTRA_PICK, pick)
    }
}
