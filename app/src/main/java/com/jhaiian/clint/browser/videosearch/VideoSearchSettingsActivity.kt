package com.jhaiian.clint.browser.videosearch

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import com.jhaiian.clint.base.ClintActivity
import com.jhaiian.clint.ui.safeTopBarPadding
import com.jhaiian.clint.browser.webview.ClintGecko
import com.jhaiian.clint.ui.rememberMaxContentWidth
import com.jhaiian.clint.ui.theme.ClintComposeTheme
import com.jhaiian.clint.ui.theme.LocalClintColors

/**
 * Osobne ustawienia dodatku „Wyszukiwarka wideo”: strony do przeszukiwania, limity i czułość dopasowania.
 * Pod interfejsem leży ukryty kontener kart dla przycisku „Testuj” przy stronie.
 */
internal class VideoSearchSettingsActivity : ClintActivity() {
    private var tester: VideoSearchEngine? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ClintGecko.init(this)
        SiteCatalogs.init(this)
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val theme = prefs.getString("app_theme", "system") ?: "system"
        val hidden = HiddenHost(this)
        val engine = VideoSearchEngine(this, hidden, prefs, lifecycleScope)
        tester = engine
        val compose = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                ClintComposeTheme(theme = theme) {
                    val maxWidth = rememberMaxContentWidth(this@VideoSearchSettingsActivity)
                    Box(Modifier.fillMaxSize().background(LocalClintColors.current.background), contentAlignment = Alignment.TopCenter) {
                        Box(
                            Modifier.widthIn(max = maxWidth ?: androidx.compose.ui.unit.Dp.Unspecified)
                                .fillMaxWidth().fillMaxHeight().safeTopBarPadding().navigationBarsPadding()
                        ) { VideoSearchSettingsContent(prefs, onBack = { finish() }, tester = engine, adding = intent.getStringExtra(EXTRA_ADD),
                            start = if (intent.hasExtra(EXTRA_ADD) || intent.getBooleanExtra(EXTRA_SITES, false)) SettingsPage.SITES else SettingsPage.MAIN) }
                    }
                }
            }
        }
        val root = FrameLayout(this)
        root.addView(hidden, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(compose, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
    }

    override fun onDestroy() {
        tester?.release()
        tester = null
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_ADD = "add"
        private const val EXTRA_SITES = "sites"

        /** Ustawienia otwarte od razu na liście stron. */
        fun sites(context: Context): Intent = Intent(context, VideoSearchSettingsActivity::class.java).putExtra(EXTRA_SITES, true)

        /** Ustawienia od razu z dodawaniem strony; pusty [address] oznacza stronę otwartą w przeglądarce. */
        fun adding(context: Context, address: String): Intent = Intent(context, VideoSearchSettingsActivity::class.java).putExtra(EXTRA_ADD, address)
    }
}
