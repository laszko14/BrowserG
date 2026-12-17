package com.jhaiian.clint.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import com.jhaiian.clint.R
import com.jhaiian.clint.bookmarks.BookmarksSidePanel
import com.jhaiian.clint.browser.delegates.openNewTab
import com.jhaiian.clint.browser.delegates.openUrlsInNewGroup
import com.jhaiian.clint.browser.markers.MarkedVideosContent
import com.jhaiian.clint.browser.markers.MarkedVideosController
import com.jhaiian.clint.browser.markers.MarkedVideosPrefs
import com.jhaiian.clint.ui.theme.LocalClintColors

/** Prawy panel boczny: u góry przełącznik „Zakładki / Znaczniki”, pod nim odpowiednia lista. */
@Composable
internal fun RightDrawerPanel(activity: MainActivity, source: DrawerSource) {
    val colors = LocalClintColors.current
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(activity) }
    var tab by remember { mutableStateOf(prefs.getInt(MarkedVideosPrefs.PREF_PANEL_TAB, 0).coerceIn(0, 1)) }
    fun select(value: Int) { tab = value; prefs.edit().putInt(MarkedVideosPrefs.PREF_PANEL_TAB, value).apply() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(44.dp).background(colors.surface)) {
            PanelTab(stringResource(R.string.bookmarks_title), tab == 0, Modifier.weight(1f)) { select(0) }
            PanelTab(stringResource(R.string.marked_videos_panel_tab), tab == 1, Modifier.weight(1f)) { select(1) }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (tab == 0) BookmarksSidePanel(activity, source) else MarkedVideosPanel(activity, source)
        }
    }
}

@Composable
private fun PanelTab(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    Column(modifier.fillMaxSize().clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(text, color = if (selected) colors.primary else colors.secondaryText, fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal)
        }
        Box(Modifier.fillMaxWidth().height(3.dp).background(if (selected) colors.primary else colors.surface))
    }
}

@Composable
private fun MarkedVideosPanel(activity: MainActivity, source: DrawerSource) {
    val colors = LocalClintColors.current
    if (source.privateTab) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.marked_videos_private_unavailable), color = colors.secondaryText, fontSize = 14.sp)
        }
        return
    }
    val drawer = activity.sideDrawer
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(activity) }
    val c = remember(source, drawer.session) {
        MarkedVideosController(
            context = context.applicationContext, scope = scope, profile = source.profileId, prefs = prefs,
            onOpen = { url ->
                drawer.close()
                activity.openNewTab(isIncognito = false, url = url, profileId = source.profileId)
            },
            onOpenGroup = { urls ->
                drawer.close()
                activity.openUrlsInNewGroup(urls)
            }
        ).also { it.reload() }
    }
    // Przycisk „wstecz” najpierw cofa zaznaczenie i wyszukiwanie, dopiero potem zamyka panel.
    val hasBack = c.hasBackState()
    SideEffect { drawer.onContentBack = if (hasBack) ({ c.handleBack(); Unit }) else null }
    // Okna dialogowe panelu zabierają fokus oknu aktywności, więc panel musi je zgłosić, inaczej szuflada się zresetuje.
    DrawerOwnedWindow(c.anyDialogOpen)
    MarkedVideosContent(c, onBack = null)
}
