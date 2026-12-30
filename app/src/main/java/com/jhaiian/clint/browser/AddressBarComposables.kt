package com.jhaiian.clint.browser
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VisibilityOff

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.delegates.clipboardHasText
import com.jhaiian.clint.browser.delegates.copyCurrentPageLink
import com.jhaiian.clint.browser.delegates.pasteAndGo
import com.jhaiian.clint.browser.delegates.pasteIntoSearch
import com.jhaiian.clint.browser.delegates.navGoBack
import com.jhaiian.clint.browser.delegates.navRefreshOrStop
import com.jhaiian.clint.browser.delegates.openTranslatePage
import com.jhaiian.clint.browser.delegates.canCloseCurrentTabFromToolbar
import com.jhaiian.clint.browser.delegates.closeCurrentTabFromToolbar
import com.jhaiian.clint.browser.toolbar.ToolbarButton
import com.jhaiian.clint.browser.toolbar.AddressFieldMinWidth
import com.jhaiian.clint.browser.toolbar.ToolbarTileGap
import com.jhaiian.clint.browser.toolbar.ToolbarTileIcon
import com.jhaiian.clint.browser.toolbar.ToolbarTileSize
import com.jhaiian.clint.browser.toolbar.addressFieldWidth
import com.jhaiian.clint.browser.toolbar.icon
import com.jhaiian.clint.browser.toolbar.toolbarTile
import com.jhaiian.clint.browser.toolbar.toolbarTileWidth
import com.jhaiian.clint.extensions.ClintExtensions
import com.jhaiian.clint.extensions.ExtensionIconTile
import com.jhaiian.clint.extensions.ExtensionInfo
import com.jhaiian.clint.extensions.ExtensionStatus
import com.jhaiian.clint.ui.theme.LocalClintColors

@Composable
internal fun AddressBarRow(
    activity: MainActivity,
    isIncognito: Boolean,
    addressBarText: String,
    isSecure: Boolean,
    tabCountText: String,
    isMediaCaptureEnabled: Boolean,
    activeTabId: String?,
    onAddressBarClick: () -> Unit,
    onTabCountClick: () -> Unit,
    onMediaCaptureClick: () -> Unit,
    onNewTabClick: (String?, Int) -> Unit,
    onSwipeTabChange: (Int) -> Boolean,
    onSiteInfoClick: () -> Unit = {},
    showHomeButton: Boolean = false,
    stripUrlScheme: Boolean = false,
    onHomeClick: () -> Unit = {},
    openTabsSwipeDirection: Int = 0,
    isBottomBar: Boolean = false,
    modifier: Modifier = Modifier
) {
    val colors = LocalClintColors.current
    val density = LocalDensity.current
    val capturedProfileRevision = activity.uiState.profileRevision
    val mediaCaptureCount = if (isMediaCaptureEnabled && activeTabId != null) {
        val items by com.jhaiian.clint.mediacapture.MediaCaptureStore.observe(activeTabId).collectAsState()
        items.size
    } else 0
    val addressBarHint = stringResource(
        R.string.search_bar_hint,
        engineDisplayName(
            searchEngineFor(activity.prefs, activity.uiState.isIncognito),
            customSearchEngineName(activity.prefs, activity.uiState.isIncognito)
        )
    )
    val haptic = LocalHapticFeedback.current
    var showEditMenu by remember { mutableStateOf(false) }
    var canPaste by remember { mutableStateOf(false) }
    val activeWebView = remember(activeTabId, activity.uiState.tabsRevision) {
        activity.tabManager.tabs.firstOrNull { it.id == activeTabId }?.webView
    }
    val translationState by (activeWebView?.translator?.state ?: com.jhaiian.clint.translation.EmptyPageTranslationState).collectAsState()
    val showTranslateButton = activity.uiState.showTranslateButton && addressBarText.isNotEmpty() &&
        (translationState.canTranslate || translationState.isRequested)
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var swipeDirection by remember { mutableIntStateOf(0) }
    val swipeThresholdPx = with(density) { 56.dp.toPx() }
    val maxDragPx = with(density) { 72.dp.toPx() }
    var verticalDrag by remember { mutableFloatStateOf(0f) }
    val openTabsThresholdPx = with(density) { 40.dp.toPx() }
    val openTabsFlingPx = with(density) { 600.dp.toPx() }
    val maxVerticalNudgePx = with(density) { 10.dp.toPx() }
    val verticalDragState = rememberDraggableState { delta -> verticalDrag += delta }
    LaunchedEffect(addressBarText) {
        if (swipeDirection != 0) {
            kotlinx.coroutines.delay(240)
            swipeDirection = 0
        }
    }
    val layout = activity.uiState.toolbarLayout
    val showMediaButton = isMediaCaptureEnabled && ToolbarButton.MEDIA_CAPTURE !in layout.hidden
    val pinnedExtensions = visiblePinnedExtensions(isIncognito)
    val pinnedLimit = ClintExtensions.pinnedLimit(LocalConfiguration.current.screenWidthDp)
    val showExtensionsButton = ClintExtensions.buttonPinned || pinnedExtensions.size > pinnedLimit
    val barButtons = layout.visibleButtons.filter { button ->
        when (button) {
            ToolbarButton.MEDIA_CAPTURE -> false
            ToolbarButton.PROFILE -> !isIncognito
            ToolbarButton.CLOSE_TAB -> activity.canCloseCurrentTabFromToolbar(activeTabId)
            else -> true
        }
    }
    val tileCount = 1 + (if (showHomeButton) 1 else 0) + (if (showMediaButton) 1 else 0) + barButtons.sumOf { button ->
        if (button == ToolbarButton.EXTENSIONS) minOf(pinnedExtensions.size, pinnedLimit) + (if (showExtensionsButton) 1 else 0) else 1
    }
    val addressMin = AddressFieldMinWidth + (if (showTranslateButton) 36.dp else 0.dp)
    val rowWidth = LocalConfiguration.current.screenWidthDp.dp - 16.dp - (if (isIncognito) 28.dp else 0.dp)
    val tileSize = ToolbarTileSize(toolbarTileWidth(rowWidth, addressMin, tileCount), if (layout.compact) 36.dp else 44.dp)
    val narrowField = addressFieldWidth(rowWidth, addressMin, tileSize.width, tileCount) < 180.dp
    Row(
        modifier = modifier.fillMaxWidth()
            // Kafelki mają odstęp z lewej strony, więc gdy to one stoją przy krawędzi, margines jest o niego mniejszy.
            .padding(start = if (layout.addressOnRight) 8.dp - ToolbarTileGap else 8.dp, end = 8.dp)
            .padding(vertical = if (layout.compact) 3.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isIncognito) {
            Icon(
                imageVector = androidx.compose.material.icons.Icons.Filled.VisibilityOff,
                contentDescription = stringResource(R.string.incognito),
                tint = colors.iconTint,
                modifier = Modifier.padding(start = if (layout.addressOnRight) ToolbarTileGap else 0.dp, end = 8.dp).size(20.dp)
            )
        }
        if (showHomeButton) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .padding(start = if (layout.addressOnRight) ToolbarTileGap else 0.dp, end = if (layout.addressOnRight) 0.dp else ToolbarTileGap)
                    .toolbarTile(tileSize, colors.iconTint)
                    .clickable(onClick = onHomeClick)
            ) {
                Icon(
                    imageVector = androidx.compose.material.icons.Icons.Rounded.Home,
                    contentDescription = stringResource(R.string.home),
                    tint = colors.iconTint,
                    modifier = Modifier.size(ToolbarTileIcon)
                )
            }
        }
        val addressField: @Composable RowScope.() -> Unit = { Surface(
            color = colors.addressBarColor,
            shape = com.jhaiian.clint.browser.toolbar.searchBarShape(activity.uiState.toolbarLayout.searchShape),
            modifier = Modifier
                .padding(start = if (layout.addressOnRight) ToolbarTileGap else 0.dp)
                .weight(1f)
                .height(if (activity.uiState.toolbarLayout.compact) 40.dp else 48.dp)
                .combinedClickable(
                    onClick = onAddressBarClick,
                    onLongClick = {
                        canPaste = activity.clipboardHasText()
                        if (addressBarText.isNotEmpty() || canPaste) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            showEditMenu = true
                        }
                    }
                )
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta ->
                        dragOffset = (dragOffset + delta).coerceIn(-maxDragPx, maxDragPx)
                    },
                    onDragStopped = {
                        val value = dragOffset
                        val settle: suspend (Float) -> Unit = { start ->
                            androidx.compose.animation.core.animate(start, 0f, animationSpec = tween(220)) { v, _ -> dragOffset = v }
                        }
                        when {
                            value <= -swipeThresholdPx -> {
                                swipeDirection = -1
                                if (onSwipeTabChange(-1)) dragOffset = 0f else settle(value)
                            }
                            value >= swipeThresholdPx -> {
                                swipeDirection = 1
                                if (onSwipeTabChange(1)) dragOffset = 0f else settle(value)
                            }
                            else -> settle(value)
                        }
                    }
                )
                .draggable(
                    orientation = Orientation.Vertical,
                    enabled = openTabsSwipeDirection != 0,
                    state = verticalDragState,
                    onDragStopped = { velocity ->
                        val distance = verticalDrag * openTabsSwipeDirection
                        val fling = velocity * openTabsSwipeDirection
                        verticalDrag = 0f
                        if (distance >= openTabsThresholdPx || (distance > 0f && fling >= openTabsFlingPx)) onTabCountClick()
                    }
                )
        ) {
            if (showEditMenu) {
                AddressBarEditMenu(
                    above = isBottomBar,
                    showCopy = addressBarText.isNotEmpty(),
                    showPaste = canPaste,
                    onCopy = {
                        showEditMenu = false
                        activity.copyCurrentPageLink(addressBarText)
                    },
                    onPaste = {
                        showEditMenu = false
                        activity.pasteIntoSearch(isBottomBar)
                    },
                    onPasteAndGo = {
                        showEditMenu = false
                        activity.pasteAndGo(isBottomBar)
                    },
                    onDismiss = { showEditMenu = false }
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .padding(start = if (narrowField) 2.dp else 6.dp, end = if (narrowField) 8.dp else 16.dp)
                    .graphicsLayer {
                        translationX = dragOffset
                        translationY = (verticalDrag * openTabsSwipeDirection).coerceIn(0f, maxVerticalNudgePx) * openTabsSwipeDirection
                    }
            ) {
                val hasSiteInfo = addressBarText.isNotEmpty()
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .then(
                            if (hasSiteInfo) {
                                Modifier.clickable(
                                    onClickLabel = stringResource(R.string.site_info_title),
                                    onClick = onSiteInfoClick
                                )
                            } else Modifier
                        )
                ) {
                    Icon(
                        imageVector = if (!hasSiteInfo) androidx.compose.material.icons.Icons.Filled.Search else if (isSecure) androidx.compose.material.icons.Icons.Filled.Lock else androidx.compose.material.icons.Icons.Filled.LockOpen,
                        contentDescription = if (hasSiteInfo) stringResource(R.string.site_info_title) else null,
                        tint = colors.iconTint,
                        modifier = Modifier.size(20.dp)
                    )
                }
                AnimatedContent(
                    targetState = addressBarText,
                    transitionSpec = {
                        if (swipeDirection < 0) {
                            (slideInHorizontally(tween(220)) { it } + fadeIn(tween(220))) togetherWith
                                (slideOutHorizontally(tween(220)) { -it } + fadeOut(tween(220)))
                        } else if (swipeDirection > 0) {
                            (slideInHorizontally(tween(220)) { -it } + fadeIn(tween(220))) togetherWith
                                (slideOutHorizontally(tween(220)) { it } + fadeOut(tween(220)))
                        } else {
                            fadeIn(tween(180)) togetherWith fadeOut(tween(180))
                        }
                    },
                    modifier = Modifier.padding(start = if (narrowField) 0.dp else 4.dp).weight(1f)
                ) { text ->
                    Text(
                        text = if (text.isEmpty()) addressBarHint else if (narrowField) com.jhaiian.clint.util.stripUrlForDisplay(text).removePrefix("www.") else if (stripUrlScheme) com.jhaiian.clint.util.stripUrlForDisplay(text) else text,
                        color = if (text.isEmpty()) colors.secondaryText else colors.onSurface,
                        fontSize = if (narrowField) 14.sp else 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (showTranslateButton) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .padding(start = 4.dp)
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable(
                                onClickLabel = stringResource(R.string.translation_menu_translate),
                                onClick = { activity.openTranslatePage() }
                            )
                    ) {
                        if (translationState.isTranslating) {
                            CircularProgressIndicator(
                                color = colors.primary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Icon(
                                imageVector = androidx.compose.material.icons.Icons.Filled.Translate,
                                contentDescription = stringResource(R.string.translation_menu_translate),
                                tint = if (translationState.isTranslated) colors.primary else colors.iconTint,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        } }
        if (!layout.addressOnRight) addressField()
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .padding(start = ToolbarTileGap)
                .toolbarTile(tileSize, colors.iconTint)
                .clickable(
                    onClickLabel = stringResource(R.string.new_tab),
                    onClick = { onNewTabClick(activeTabId, capturedProfileRevision) }
                )
        ) {
            Icon(
                imageVector = androidx.compose.material.icons.Icons.Rounded.Add,
                contentDescription = stringResource(R.string.new_tab),
                tint = colors.iconTint,
                modifier = Modifier.size(26.dp)
            )
        }
        if (showMediaButton) {
            AddressBarMediaCaptureButton(mediaCaptureCount, tileSize, onMediaCaptureClick)
        }
        BoxWithConstraints {
            val addressWidth = minOf(addressMin, maxWidth / 2)
            Row(
                modifier = Modifier
                    .widthIn(max = maxWidth - addressWidth)
                    .horizontalScroll(rememberScrollState(), reverseScrolling = true),
                verticalAlignment = Alignment.CenterVertically
            ) {
                barButtons.forEach { button ->
                    when (button) {
                        ToolbarButton.BACK -> ToolbarIconTile(button.icon(), stringResource(R.string.back), tileSize, enabled = activity.uiState.canGoBack) {
                            activity.navGoBack()
                        }
                        ToolbarButton.RELOAD -> ToolbarIconTile(
                            if (activity.uiState.isPageLoading) androidx.compose.material.icons.Icons.Rounded.Close else button.icon(),
                            stringResource(R.string.refresh),
                            tileSize
                        ) { activity.navRefreshOrStop() }
                        ToolbarButton.EXTENSIONS -> {
                            val overflowIds = pinnedExtensions.drop(pinnedLimit).map { it.id }.toSet()
                            PinnedExtensionButtons(activity, tileSize, pinnedExtensions.take(pinnedLimit))
                            if (showExtensionsButton) {
                                com.jhaiian.clint.browser.menu.ExtensionsSearchBarButton(activity, tileSize, overflowIds)
                            }
                        }
                        ToolbarButton.MEDIA_CAPTURE -> {
                            Unit
                        }
                        ToolbarButton.PROFILE -> {
                            com.jhaiian.clint.profiles.ProfileToolbarButton(activity, tileSize)
                        }
                        ToolbarButton.TAB_COUNT -> {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .padding(start = ToolbarTileGap)
                                    .toolbarTile(tileSize, colors.iconTint)
                                    .combinedClickable(
                                        onClick = onTabCountClick,
                                        onLongClickLabel = stringResource(if (isIncognito) R.string.new_incognito_tab else R.string.new_tab),
                                        onLongClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            if (isIncognito) activity.onNewIncognitoTab() else activity.onNewTab()
                                        }
                                    )
                                    .padding(horizontal = 2.dp)
                                    .wrapContentSize()
                                    .defaultMinSize(minWidth = 26.dp, minHeight = 26.dp)
                                    .border(2.dp, colors.iconTint, RoundedCornerShape(7.dp))
                                    .padding(horizontal = 2.dp)
                            ) {
                                Text(
                                    text = tabCountText,
                                    color = colors.iconTint,
                                    fontSize = 13.sp,
                                    lineHeight = 13.sp,
                                    letterSpacing = 0.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    softWrap = false,
                                    style = LocalTextStyle.current.copy(
                                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                                        lineHeightStyle = LineHeightStyle(
                                            alignment = LineHeightStyle.Alignment.Center,
                                            trim = LineHeightStyle.Trim.Both
                                        )
                                    )
                                )
                            }
                        }
                        ToolbarButton.CLOSE_TAB -> {
                            ToolbarIconTile(button.icon(), stringResource(R.string.close_tab), tileSize) {
                                activity.closeCurrentTabFromToolbar(activeTabId)
                            }
                        }
                        ToolbarButton.MENU -> {
                            com.jhaiian.clint.browser.menu.MenuTriggerButton(activity) { openMenu ->
                                ToolbarIconTile(button.icon(), stringResource(R.string.menu), tileSize, onClick = openMenu)
                            }
                        }
                    }
                }
            }
        }
        if (layout.addressOnRight) addressField()
    }
}

@Composable
internal fun ToolbarIconTile(
    icon: ImageVector,
    description: String,
    size: ToolbarTileSize,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val tint = LocalClintColors.current.iconTint
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .padding(start = ToolbarTileGap)
            .toolbarTile(size, tint)
            .clickable(enabled = enabled, onClickLabel = description, role = Role.Button, onClick = onClick)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = if (enabled) tint else tint.copy(alpha = 0.38f),
            modifier = Modifier.size(ToolbarTileIcon)
        )
    }
}

@Composable
private fun AddressBarMediaCaptureButton(count: Int, size: ToolbarTileSize, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    Box {
        ToolbarIconTile(ToolbarButton.MEDIA_CAPTURE.icon(), stringResource(R.string.menu_media_capture), size, onClick = onClick)
        if (count > 0) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp)
                    .defaultMinSize(minWidth = 13.dp).height(13.dp).clip(RoundedCornerShape(6.5.dp))
                    .background(colors.primary).padding(horizontal = 3.dp)
            ) {
                Text(
                    text = com.jhaiian.clint.ui.status.formatCompactCount(count.toLong()),
                    color = colors.onPrimary,
                    fontSize = 9.sp,
                    lineHeight = 9.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

private fun visiblePinnedExtensions(isIncognito: Boolean): List<ExtensionInfo> {
    val pinnedIds = ClintExtensions.pinnedIds
    if (pinnedIds.isEmpty()) return emptyList()
    return ClintExtensions.extensions.filter {
        it.id in pinnedIds && it.status == ExtensionStatus.ON && (!isIncognito || it.allowedInPrivate)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PinnedExtensionButtons(activity: MainActivity, size: ToolbarTileSize, pinned: List<ExtensionInfo>) {
    val colors = LocalClintColors.current
    pinned.forEach { info ->
        val action = ClintExtensions.actionFor(info.id)
        val actionable = action != null && action.enabled != false
        val badge = action?.badgeText?.takeIf { it.isNotBlank() }
        val bitmap = ClintExtensions.actionIcons[info.id] ?: ClintExtensions.icons[info.id]
        Box(
            modifier = Modifier
                .padding(start = ToolbarTileGap)
                .size(size.width, size.height)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .toolbarTile(size, colors.iconTint)
                    .combinedClickable(
                        onClickLabel = info.name,
                        onClick = { activity.onMenuExtensionClick(info.id, actionable) },
                        onLongClick = { activity.onMenuOpenExtensionSettings(info.id) }
                    )
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = info.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(ToolbarTileIcon).alpha(if (actionable || action == null) 1f else 0.5f)
                    )
                } else {
                    ExtensionIconTile(null, info.id, info.name, ToolbarTileIcon)
                }
            }
            if (badge != null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 2.dp, y = (-2).dp)
                        .defaultMinSize(minWidth = 13.dp)
                        .height(13.dp)
                        .clip(RoundedCornerShape(6.5.dp))
                        .background(colors.primary)
                        .padding(horizontal = 3.dp)
                ) {
                    Text(
                        text = badge,
                        color = colors.onPrimary,
                        fontSize = 9.sp,
                        lineHeight = 9.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private class AddressBarEditMenuPositionProvider(
    private val above: Boolean,
    private val gapPx: Int,
    private val insetPx: Int
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val x = if (layoutDirection == LayoutDirection.Ltr) {
            anchorBounds.left + insetPx
        } else {
            anchorBounds.right - insetPx - popupContentSize.width
        }
        val y = if (above) anchorBounds.top - gapPx - popupContentSize.height else anchorBounds.bottom + gapPx
        return IntOffset(
            x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0))
        )
    }
}

@Composable
private fun AddressBarEditMenu(
    above: Boolean,
    showCopy: Boolean,
    showPaste: Boolean,
    onCopy: () -> Unit,
    onPaste: () -> Unit,
    onPasteAndGo: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalClintColors.current
    val density = LocalDensity.current
    val positionProvider = remember(above, density) {
        with(density) {
            AddressBarEditMenuPositionProvider(above, 6.dp.roundToPx(), 16.dp.roundToPx())
        }
    }
    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true)
    ) {
        Surface(
            color = colors.popupBackground,
            contentColor = colors.popupText,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, colors.popupStroke),
            shadowElevation = 6.dp
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                if (showCopy) AddressBarEditMenuAction(stringResource(R.string.action_copy), onCopy)
                if (showPaste) {
                    AddressBarEditMenuAction(stringResource(R.string.address_bar_paste), onPaste)
                    AddressBarEditMenuAction(stringResource(R.string.address_bar_paste_and_go), onPasteAndGo)
                }
            }
        }
    }
}

@Composable
private fun AddressBarEditMenuAction(text: String, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(
            text = text,
            color = colors.popupText,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}
