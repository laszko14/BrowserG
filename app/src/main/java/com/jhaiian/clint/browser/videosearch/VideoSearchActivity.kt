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
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.webview.ClintGecko
import com.jhaiian.clint.customtab.CustomTabActivity
import com.jhaiian.clint.profiles.ActiveProfile
import com.jhaiian.clint.ui.rememberMaxContentWidth
import com.jhaiian.clint.ui.theme.ClintComposeTheme
import com.jhaiian.clint.ui.theme.LocalClintColors

/**
 * „Szukaj wideo” (akcja dolnego paska): wpisujesz tekst, aplikacja szuka filmów na wybranych stronach i pokazuje listę miniatur.
 * Ukryte karty wyszukiwania żyją w [HiddenHost] pod interfejsem tego ekranu i znikają razem z nim,
 * a wyniki i miejsce na liście czekają w [VideoSearchKeep].
 */
internal class VideoSearchActivity : ClintActivity(), VideoSearchController.Screen {

    private var controller: VideoSearchController? = null
    private var engine: VideoSearchEngine? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ClintGecko.init(this)
        VideoSearchThumbs.init(applicationContext)
        SiteCatalogs.init(this)
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val profile = ActiveProfile.id(this)
        val theme = prefs.getString("app_theme", "system") ?: "system"

        val c = VideoSearchKeep.controller?.takeIf { it.profile == profile } ?: VideoSearchController(applicationContext, prefs, profile)
        VideoSearchKeep.controller = c
        controller = c

        val hidden = HiddenHost(this)
        // Przed pierwszym rysowaniem, żeby lista od razu pokazała się w zapamiętanym miejscu.
        engine = VideoSearchEngine(this, hidden, prefs, lifecycleScope).also { c.attach(this, it) }
        val compose = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                ClintComposeTheme(theme = theme) {
                    val maxWidth = rememberMaxContentWidth(this@VideoSearchActivity)
                    Box(Modifier.fillMaxSize().background(LocalClintColors.current.background), contentAlignment = Alignment.TopCenter) {
                        Box(
                            Modifier.widthIn(max = maxWidth ?: androidx.compose.ui.unit.Dp.Unspecified)
                                .fillMaxWidth().fillMaxHeight().safeTopBarPadding().navigationBarsPadding().imePadding()
                        ) {
                            VideoSearchContent(c, onBack = { finish() }, onSettings = {
                                startActivity(Intent(this@VideoSearchActivity, VideoSearchSettingsActivity::class.java))
                            }, onSites = { startActivity(VideoSearchSettingsActivity.sites(this@VideoSearchActivity)) }, onAdd = { startActivity(VideoSearchSettingsActivity.adding(this@VideoSearchActivity, it)) })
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
    }

    override fun onResume() {
        super.onResume()
        // Po powrocie z ustawień odśwież listę stron i zaznaczenie.
        controller?.load()
        controller?.pageClosed()
    }

    override fun onStart() {
        super.onStart()
        LightWork.setVisible(true)
    }

    override fun onStop() {
        controller?.savePlace()
        LightWork.setVisible(false)
        super.onStop()
    }

    override fun onDestroy() {
        controller?.screenGone(this)
        engine?.release()
        engine = null
        super.onDestroy()
    }

    /** Strona wyszukiwania w zwykłym oknie nad tym ekranem: te same ciasteczka co ukryte karty, więc zgoda lub wiek zostają. */
    override fun openPage(url: String) =
        startActivity(Intent(this, CustomTabActivity::class.java).setData(Uri.parse(url)))

    override fun openFilm(url: String) = goToBrowser(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(packageName))

    override fun openFilms(urls: List<String>) =
        goToBrowser(Intent(this, MainActivity::class.java).putStringArrayListExtra(MainActivity.EXTRA_OPEN_URLS_IN_GROUP, ArrayList(urls)))

    private fun goToBrowser(intent: Intent) {
        controller?.savePlace()
        controller?.detach(this)
        startActivity(intent)
        finish()
    }
}
