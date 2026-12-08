package com.jhaiian.clint.settings.toolbarcustomization

import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.preference.PreferenceManager
import com.jhaiian.clint.R
import com.jhaiian.clint.base.ClintActivity
import com.jhaiian.clint.browser.sheets.LinkContextAction
import com.jhaiian.clint.browser.sheets.LinkContextLayout
import com.jhaiian.clint.browser.sheets.LinkContextStore
import com.jhaiian.clint.browser.sheets.icon
import com.jhaiian.clint.browser.sheets.titleRes
import com.jhaiian.clint.ui.listscreen.ConfirmDialogConfig
import com.jhaiian.clint.ui.listscreen.ConfirmDialogHost
import com.jhaiian.clint.ui.theme.ClintComposeTheme
import com.jhaiian.clint.ui.theme.LocalClintColors

class LinkContextCustomizationActivity : ClintActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val theme = prefs.getString("app_theme", "system") ?: "system"
        val hideStatusBar = prefs.getBoolean("hide_status_bar", false)
        val hideSystemNavigation = prefs.getBoolean("hide_system_navigation", false)
        setLocalizedContent {
            ClintComposeTheme(theme = theme) {
                var layout by remember { mutableStateOf(LinkContextStore.read(prefs)) }
                var confirm by remember { mutableStateOf<ConfirmDialogConfig?>(null) }

                LinkContextEditor(
                    layout = layout,
                    onExit = ::finish,
                    onChange = {
                        layout = it
                        LinkContextStore.write(prefs, it)
                    },
                    onReset = {
                        confirm = ConfirmDialogConfig(
                            title = getString(R.string.link_context_reset_title),
                            message = getString(R.string.link_context_reset_message),
                            positiveLabel = getString(R.string.menu_customization_reset_action),
                            negativeLabel = getString(R.string.action_cancel),
                            onPositive = {
                                LinkContextStore.reset(prefs)
                                layout = LinkContextStore.read(prefs)
                            }
                        )
                    }
                )
                ConfirmDialogHost(confirm, hideStatusBar, hideSystemNavigation) { confirm = null }
            }
        }
    }
}

@Composable
private fun LinkContextEditor(
    layout: LinkContextLayout,
    onExit: () -> Unit,
    onChange: (LinkContextLayout) -> Unit,
    onReset: () -> Unit
) {
    val colors = LocalClintColors.current
    val visible = remember(layout) {
        mutableStateListOf<LinkContextAction>().apply { addAll(layout.order.filterNot { it in layout.hidden }) }
    }
    val scroll = rememberScrollState()
    var viewport by remember { mutableStateOf<Rect?>(null) }

    Surface(color = colors.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(
                Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onExit) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = colors.onSurface)
                }
                Text(
                    stringResource(R.string.link_context_title),
                    modifier = Modifier.weight(1f).padding(start = 4.dp),
                    color = colors.onSurface,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                IconButton(onClick = onReset) {
                    Icon(Icons.Filled.RestartAlt, stringResource(R.string.menu_customization_reset_desc), tint = colors.iconTint)
                }
            }
            HorizontalDivider(color = colors.divider)
            Box(
                Modifier.fillMaxSize().onGloballyPositioned { viewport = it.boundsInWindow() },
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    Modifier.widthIn(max = 640.dp).fillMaxWidth()
                        .verticalScroll(scroll).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(stringResource(R.string.link_context_summary), color = colors.secondaryText)
                    Text(stringResource(R.string.link_context_visible), color = colors.onSurface, fontWeight = FontWeight.SemiBold)
                    if (visible.isEmpty()) {
                        Text(stringResource(R.string.link_context_empty_editor), color = colors.secondaryText)
                    }
                    ReorderableList(
                        items = visible,
                        onChanged = { onChange(layout.withVisibleOrder(visible)) },
                        icon = { it.icon() },
                        title = { stringResource(it.titleRes()) },
                        scrollState = scroll,
                        viewportInWindow = { viewport }
                    ) { action ->
                        IconButton(onClick = { onChange(layout.copy(hidden = layout.hidden + action)) }) {
                            Icon(
                                Icons.Filled.Remove,
                                stringResource(R.string.link_context_hide, stringResource(action.titleRes())),
                                tint = colors.iconTint
                            )
                        }
                    }
                    if (layout.hidden.isNotEmpty()) {
                        Text(stringResource(R.string.link_context_hidden), color = colors.onSurface, fontWeight = FontWeight.SemiBold)
                        layout.order.filter { it in layout.hidden }.forEach { action ->
                            val label = stringResource(action.titleRes())
                            Row(
                                Modifier.fillMaxWidth().background(colors.surfaceVariant, RoundedCornerShape(14.dp))
                                    .padding(start = 12.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(action.icon(), null, tint = colors.primary)
                                Text(label, Modifier.weight(1f).padding(horizontal = 12.dp), color = colors.onSurface)
                                IconButton(onClick = { onChange(layout.copy(hidden = layout.hidden - action)) }) {
                                    Icon(Icons.Filled.Add, stringResource(R.string.link_context_add, label), tint = colors.iconTint)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
