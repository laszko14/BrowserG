package com.jhaiian.clint.browser.sheets
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Bookmark

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.BrowserSheetNavigationProtection
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.browserLinkSheetInsets
import com.jhaiian.clint.browser.markers.VideoMarkerMenuAction
import com.jhaiian.clint.ui.FaviconCache
import com.jhaiian.clint.ui.rememberSheetFlingConnection
import com.jhaiian.clint.ui.theme.LocalClintColors

data class LinkLongPressRequest(
    val url: String,
    val linkText: String,
    val imageUrl: String = "",
    val imageAlt: String = "",
    val markerAction: VideoMarkerMenuAction? = null
)

@Composable
internal fun VideoMarkerActionRow(action: VideoMarkerMenuAction?, dismiss: () -> Unit) {
    val desired = action?.desired ?: return
    var pickingColor by remember { mutableStateOf(false) }
    LongPressActionRow(
        androidx.compose.material.icons.Icons.Filled.Bookmark,
        stringResource(if (desired) R.string.video_markers_mark else R.string.video_markers_unmark)
    ) {
        if (desired) pickingColor = true
        else {
            action.perform?.invoke(0)
            dismiss()
        }
    }
    if (pickingColor) {
        com.jhaiian.clint.browser.markers.PageMarkDialog(
            currentSlot = null,
            titleRes = R.string.video_markers_color_title,
            onRemove = null,
            onPick = { color, tagIds ->
                pickingColor = false
                action.tagIds = tagIds
                action.perform?.invoke(color)
                dismiss()
            },
            onCancel = { pickingColor = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LinkLongPressSheet(request: LinkLongPressRequest, activity: MainActivity, onDismiss: () -> Unit) {
    val colors = LocalClintColors.current
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val flingBoundaryConnection = rememberSheetFlingConnection(sheetState)
    var favicon by remember(request.url) { mutableStateOf<Bitmap?>(null) }
    val hideStatusBar = remember { PreferenceManager.getDefaultSharedPreferences(activity).getBoolean("hide_status_bar", false) }
    val hideSystemNavigation = remember { PreferenceManager.getDefaultSharedPreferences(activity).getBoolean("hide_system_navigation", false) }

    LaunchedEffect(request.url) {
        val faviconUrl = FaviconCache.faviconUrlFor(request.url)
        if (faviconUrl.isNotEmpty()) FaviconCache.load(context, faviconUrl) { bmp -> favicon = bmp }
    }

    fun dismissAnd(action: () -> Unit) {
        onDismiss()
        action()
    }

    val hasLinkText = request.linkText.isNotEmpty() && request.linkText != request.url
    val incognito = remember { activity.isIncognitoActive() }
    val groupsEnabled = remember { activity.isTabGroupsEnabled() }
    val layout = remember(request) { LinkContextStore.read(activity.prefs) }
    val actions = layout.actions(
        isPreview = false,
        incognito = incognito,
        hasLinkText = hasLinkText,
        groupsEnabled = groupsEnabled,
        hasImage = request.imageUrl.isNotEmpty(),
        hasMarker = request.markerAction?.desired != null
    )
    val listState = rememberLazyListState()
    val configuration = LocalConfiguration.current

    val isPortrait = configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
    val maxSheetHeight = if (isPortrait) {
        (configuration.screenHeightDp.dp * 0.8f).coerceAtLeast(320.dp)
    } else {
        (configuration.screenHeightDp.dp - 96.dp).coerceAtLeast(320.dp)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentWindowInsets = { browserLinkSheetInsets(includeTop = false) },
        containerColor = colors.popupBackground,
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.divider) }
    ) {
        com.jhaiian.clint.ui.ClintDialogStatusBarEffect(hideStatusBar, hideSystemNavigation)
        BrowserSheetNavigationProtection(activity.browserNavigationColor)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = maxSheetHeight).nestedScroll(flingBoundaryConnection), state = listState) {
            item {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    Column(Modifier.fillMaxWidth().widthIn(max = LongPressContentMaxWidth).padding(bottom = 8.dp)) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LinkFaviconChip(favicon, colors)
                            Column(Modifier.padding(start = 14.dp)) {
                                if (hasLinkText) {
                                    Text(request.linkText, color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                                Text(request.url, color = colors.secondaryText, fontSize = 12.5.sp, maxLines = 2)
                            }
                        }

                        LongPressSheetDivider()
                        if (actions.isEmpty()) {
                            EmptyLinkContextActions()
                        }
                        val imageStart = actions.indexOfFirst { it.isImageAction }
                        val separateImages = imageStart > 0 && actions.drop(imageStart).all { it.isImageAction }
                        actions.forEachIndexed { index, action ->
                            if (separateImages && index == imageStart) LongPressSheetDivider()
                            if (action == LinkContextAction.VIDEO_MARKER) {
                                VideoMarkerActionRow(request.markerAction, onDismiss)
                            } else {
                                LongPressActionRow(action.icon(), stringResource(action.titleRes())) {
                                    dismissAnd {
                                        when (action) {
                                            LinkContextAction.OPEN_NEW_TAB -> activity.onLinkOpenInNewTab(request.url)
                                            LinkContextAction.OPEN_BACKGROUND_TAB -> activity.onLinkOpenNewTabBackground(request.url)
                                            LinkContextAction.OPEN_NEW_TAB_IN_GROUP -> activity.onLinkOpenInNewTabInGroup(request.url)
                                            LinkContextAction.OPEN_NORMAL_TAB -> activity.onLinkOpenInNormalTab(request.url)
                                            LinkContextAction.OPEN_INCOGNITO -> activity.onLinkOpenIncognito(request.url)
                                            LinkContextAction.PREVIEW_PAGE -> activity.onLinkPreviewPage(request.url)
                                            LinkContextAction.COPY_LINK_ADDRESS -> activity.onLinkCopyAddress(request.url)
                                            LinkContextAction.COPY_LINK_TEXT -> activity.onLinkCopyText(request.url, request.linkText)
                                            LinkContextAction.SHARE_LINK -> activity.onLinkShare(request.url)
                                            LinkContextAction.DOWNLOAD_IMAGE -> activity.onImageDownload(request.imageUrl, request.imageAlt)
                                            LinkContextAction.PREVIEW_IMAGE -> activity.onImagePreview(request.imageUrl)
                                            LinkContextAction.OPEN_IMAGE_NEW_TAB -> activity.onImageOpenInNewTab(request.imageUrl)
                                            LinkContextAction.COPY_IMAGE -> activity.onImageCopy(request.imageUrl)
                                            LinkContextAction.SHARE_IMAGE -> activity.onImageShare(request.imageUrl)
                                            LinkContextAction.VIDEO_MARKER, LinkContextAction.OPEN_CURRENT_PREVIEW_TAB -> Unit
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun EmptyLinkContextActions() {
    Text(
        stringResource(R.string.link_context_empty),
        color = LocalClintColors.current.secondaryText,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
    )
}

@Composable
private fun LinkFaviconChip(favicon: Bitmap?, colors: com.jhaiian.clint.ui.theme.ClintColors) {
    val chipShape = RoundedCornerShape(11.dp)
    Box(
        Modifier.size(40.dp).clip(chipShape).background(colors.surfaceVariant).border(1.dp, colors.popupStroke, chipShape),
        contentAlignment = Alignment.Center
    ) {
        if (favicon != null) {
            Image(favicon.asImageBitmap(), contentDescription = null, modifier = Modifier.size(22.dp))
        } else {
            Icon(androidx.compose.material.icons.Icons.Filled.Link, contentDescription = null, tint = colors.iconTint, modifier = Modifier.size(20.dp))
        }
    }
}
