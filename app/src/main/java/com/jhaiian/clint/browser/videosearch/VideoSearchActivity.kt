package com.jhaiian.clint.browser.videosearch

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import com.jhaiian.clint.base.ClintActivity
import com.jhaiian.clint.browser.webview.ClintGecko
import com.jhaiian.clint.profiles.ActiveProfile
import com.jhaiian.clint.ui.rememberMaxContentWidth
import com.jhaiian.clint.ui.theme.ClintComposeTheme
import com.jhaiian.clint.ui.theme.LocalClintColors

/**
 * „Szukaj wideo” (akcja dolnego paska): wpisujesz tekst, aplikacja szuka filmów na wybranych stronach i pokazuje listę miniatur.
 * Ukryte karty wyszukiwania żyją w [HiddenHost] pod interfejsem tego ekranu i znikają razem z nim.
 */
internal class VideoSearchActivity : ClintActivity() {

    private var controller: VideoSearchController? = null
    private var engine: VideoSearchEngine? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ClintGecko.init(this)
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val profile = ActiveProfile.id(this)
        val theme = prefs.getString("app_theme", "system") ?: "system"

        val hidden = HiddenHost(this)
        val compose = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                ClintComposeTheme(theme = theme) {
                    val maxWidth = rememberMaxContentWidth(this@VideoSearchActivity)
                    val scope = rememberCoroutineScope()
                    val c = remember {
                        VideoSearchController(
                            context = applicationContext, scope = scope, prefs = prefs, profile = profile,
                            onOpen = { url -> openInBrowser(url) }
                        ).also { controller = it; it.engine = engine; it.load() }
                    }
                    Box(Modifier.fillMaxSize().background(LocalClintColors.current.background), contentAlignment = Alignment.TopCenter) {
                        Box(
                            Modifier.widthIn(max = maxWidth ?: androidx.compose.ui.unit.Dp.Unspecified)
                                .fillMaxWidth().fillMaxHeight().statusBarsPadding().navigationBarsPadding().imePadding()
                        ) {
                            VideoSearchContent(c, onBack = { finish() }, onSettings = {
                                startActivity(Intent(this@VideoSearchActivity, VideoSearchSettingsActivity::class.java))
                            })
                        }
                    }
                }
            }
        }
        val root = FrameLayout(this)
        // Ukryte karty leżą pod ekranem (rysowane pierwsze), interfejs je całkowicie zasłania.
        root.addView(hidden, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(compose, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        // Pokazanie i schowanie klawiatury potrafi odsłonić schowany pasek stanu (rysowany wtedy nad treścią, bez odstępu):
        // po każdej zmianie klawiatury ustawiamy paski jeszcze raz według ustawień.
        var imeVisible = false
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val ime = insets.isVisible(WindowInsetsCompat.Type.ime())
            if (ime != imeVisible) {
                imeVisible = ime
                v.post { if (!isFinishing) applyStatusBarVisibility() }
            }
            insets
        }
        engine = VideoSearchEngine(this, hidden, prefs, lifecycleScope)
        controller?.engine = engine
    }

    override fun onResume() {
        super.onResume()
        // Po powrocie z ustawień odśwież listę stron i zaznaczenie.
        controller?.load()
    }

    override fun onDestroy() {
        engine?.release()
        engine = null
        super.onDestroy()
    }

    private fun openInBrowser(url: String) {
        engine?.cancel()
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(packageName))
        finish()
    }
}
