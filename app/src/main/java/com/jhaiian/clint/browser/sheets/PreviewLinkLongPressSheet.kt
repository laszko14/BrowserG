package com.jhaiian.clint.browser.sheets
import androidx.compose.material.icons.filled.Link
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.BrowserSheetNavigationProtection
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.browserLinkSheetInsets
import com.jhaiian.clint.ui.theme.LocalClintColors

data class PreviewLinkLongPressRequest(val url: String, val linkText: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PreviewLinkLongPressSheet(request: PreviewLinkLongPressRequest, activity: MainActivity, onDismiss: () -> Unit) {
    val colors = LocalClintColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val hideStatusBar = remember { PreferenceManager.getDefaultSharedPreferences(activity).getBoolean("hide_status_bar", false) }
    val hideSystemNavigation = remember { PreferenceManager.getDefaultSharedPreferences(activity).getBoolean("hide_system_navigation", false) }

    fun dismissAnd(action: () -> Unit) {
        onDismiss()
        action()
    }

    val hasLinkText = request.linkText.isNotEmpty() && request.linkText != request.url

    val incognito = activity.isIncognitoActive()
    val actions = remember(request, incognito) {
        LinkContextStore.read(activity.prefs).actions(
            isPreview = true,
            incognito = incognito,
            hasLinkText = hasLinkText
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.popupBackground,
        contentWindowInsets = { browserLinkSheetInsets() }
    ) {
        com.jhaiian.clint.ui.ClintDialogStatusBarEffect(hideStatusBar, hideSystemNavigation)
        BrowserSheetNavigationProtection(activity.browserNavigationColor)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(androidx.compose.material.icons.Icons.Filled.Link, contentDescription = null, tint = colors.iconTint, modifier = Modifier.size(20.dp))
                Column(Modifier.padding(start = 12.dp)) {
                    if (hasLinkText) {
                        Text(request.linkText, color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    Text(request.url, color = colors.secondaryText, fontSize = 13.sp, maxLines = 2)
                }
            }

            if (actions.isEmpty()) {
                ActionSheetDivider()
                EmptyLinkContextActions()
            }
            actions.forEach { action ->
                ActionSheetDivider()
                ActionSheetRow(action.icon(), stringResource(action.titleRes())) {
                    dismissAnd {
                        when (action) {
                            LinkContextAction.OPEN_NEW_TAB -> activity.onPreviewLinkOpenInNewTab(request.url)
                            LinkContextAction.OPEN_NORMAL_TAB -> activity.onPreviewLinkOpenInNormalTab(request.url)
                            LinkContextAction.OPEN_INCOGNITO -> activity.onPreviewLinkOpenIncognito(request.url)
                            LinkContextAction.OPEN_CURRENT_PREVIEW_TAB -> activity.onPreviewLinkOpenInCurrentTab(request.url)
                            LinkContextAction.COPY_LINK_ADDRESS -> activity.onPreviewLinkCopyAddress(request.url)
                            LinkContextAction.COPY_LINK_TEXT -> activity.onPreviewLinkCopyText(request.url, request.linkText)
                            LinkContextAction.SHARE_LINK -> activity.onPreviewLinkShare(request.url)
                            else -> Unit
                        }
                    }
                }
            }
        }
    }
}
