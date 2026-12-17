package com.jhaiian.clint.browser.markers

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.preference.PreferenceManager
import com.jhaiian.clint.base.ClintActivity
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.profiles.ActiveProfile
import com.jhaiian.clint.ui.rememberMaxContentWidth
import com.jhaiian.clint.ui.theme.ClintComposeTheme
import com.jhaiian.clint.ui.theme.LocalClintColors

/** Ustawienia → Oznaczone filmy: pełnoekranowa lista; cały interfejs jest we wspólnym [MarkedVideosContent]. */
internal class MarkedVideosActivity : ClintActivity() {

    private var controller: MarkedVideosController? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val profile = ActiveProfile.id(this)
        onBackPressedDispatcher.addCallback(this) {
            if (controller?.handleBack() != true) { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
        }
        val theme = prefs.getString("app_theme", "system") ?: "system"
        setContent {
            ClintComposeTheme(theme = theme) {
                val maxWidth = rememberMaxContentWidth(this)
                val scope = rememberCoroutineScope()
                val c = remember {
                    MarkedVideosController(
                        context = applicationContext, scope = scope, profile = profile, prefs = prefs,
                        onOpen = { url -> openInBrowser(Intent(Intent.ACTION_VIEW, Uri.parse(url))) },
                        onOpenGroup = { urls ->
                            openInBrowser(Intent(Intent.ACTION_VIEW, Uri.parse(urls.first()))
                                .putStringArrayListExtra(MainActivity.EXTRA_OPEN_URLS_IN_GROUP, ArrayList(urls)))
                        }
                    ).also { controller = it; it.reload() }
                }
                Box(Modifier.fillMaxSize().background(LocalClintColors.current.background), contentAlignment = Alignment.TopCenter) {
                    Box(
                        Modifier.widthIn(max = maxWidth ?: androidx.compose.ui.unit.Dp.Unspecified)
                            .fillMaxWidth().fillMaxHeight().statusBarsPadding().navigationBarsPadding()
                    ) { MarkedVideosContent(c, onBack = { finish() }) }
                }
            }
        }
    }

    private fun openInBrowser(intent: Intent) {
        startActivity(intent.setPackage(packageName))
        finish()
    }
}
