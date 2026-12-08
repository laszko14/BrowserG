package com.jhaiian.clint.tabs

import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import com.jhaiian.clint.ui.FaviconCache
import com.jhaiian.clint.ui.SharpFavicon
import kotlin.math.roundToInt

internal val FolderBackground = Color(0xFF141620)
private val FolderSurface = Color(0xFF20232E)
private val FolderBorder = Color(0xFF373B49)
private val FolderText = Color(0xFFF0F1F7)
private val FolderMuted = Color(0xFFA9AFBF)
private val FolderAccent = Color(0xFF70E9BF)
private val FolderRow = Color(0xFF252B36)
private val FolderBar = Color(0xFF191C25)
private val FolderDrop = Color(0xFFFFE19A)

@Composable
internal fun FolderTabTheme(content: @Composable () -> Unit) {
    val scheme = remember {
        darkColorScheme(
            primary = FolderAccent, onPrimary = FolderBackground,
            background = FolderBackground, onBackground = FolderText,
            surface = FolderSurface, onSurface = FolderText,
            surfaceVariant = FolderRow, onSurfaceVariant = FolderMuted,
            outline = FolderBorder
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
internal fun FolderMenuAction(@StringRes label: Int, enabled: Boolean = true, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = onClick, enabled = enabled)
}

@Composable
internal fun FolderIcon(
    icon: ImageVector, label: String, enabled: Boolean = true, modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = modifier.size(48.dp)) {
        Icon(icon, contentDescription = label, tint = if (enabled) FolderText else FolderMuted.copy(alpha = 0.45f))
    }
}

@Composable
internal fun FolderHeader(
    @StringRes title: Int, tabCount: Int, groupCount: Int,
    searching: Boolean, query: String, onQuery: (String) -> Unit,
    onCloseSearch: () -> Unit, menu: @Composable () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(title),
                    modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                    color = FolderText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
                )
                val tabs = pluralStringResource(R.plurals.tab_menu_tab_count, tabCount, tabCount)
                val groups = pluralStringResource(R.plurals.tab_folders_group_count, groupCount, groupCount)
                Text("$tabs · $groups", Modifier.weight(1.3f, fill = false), color = FolderMuted, fontSize = 12.sp)
            }
            menu()
        }
        if (searching) {
            val requester = remember { FocusRequester() }
            val hint = stringResource(R.string.tab_menu_search_hint)
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query, onValueChange = onQuery, singleLine = true,
                    modifier = Modifier.weight(1f).focusRequester(requester),
                    label = { Text(hint) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = FolderText, unfocusedTextColor = FolderText,
                        focusedLabelColor = FolderAccent, unfocusedLabelColor = FolderMuted,
                        focusedBorderColor = FolderAccent, unfocusedBorderColor = FolderBorder,
                        cursorColor = FolderAccent
                    )
                )
                FolderIcon(Icons.Filled.Close, stringResource(R.string.action_close), onClick = onCloseSearch)
            }
            LaunchedEffect(Unit) { requester.requestFocus() }
        }
    }
}

@Composable
internal fun FolderSection(title: String, count: Int, highlighted: Boolean = false) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier.fillMaxWidth().then(if (highlighted) Modifier.border(2.dp, FolderDrop, shape) else Modifier)
            .padding(horizontal = 3.dp, vertical = 7.dp).semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, Modifier.weight(1f), color = FolderText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(count.toString(), color = FolderMuted, fontSize = 13.sp)
    }
}

@Composable
internal fun FolderEmpty(@StringRes label: Int, group: TabGroup? = null, highlighted: Boolean = false) {
    val shape = RoundedCornerShape(8.dp)
    Text(
        stringResource(label), Modifier.fillMaxWidth()
            .background(group?.let { panelTint(it) } ?: FolderBackground, shape)
            .then(if (highlighted) Modifier.border(2.dp, FolderDrop, shape) else Modifier)
            .padding(12.dp),
        color = FolderMuted, fontSize = 13.sp
    )
}

@Composable
internal fun FolderTile(
    group: TabGroup, tabs: List<TabPreview>, active: Boolean, expanded: Boolean, highlighted: Boolean,
    labelHeight: Dp, onClick: () -> Unit, onOptions: () -> Unit, menu: @Composable () -> Unit
) {
    val name = tabGroupDisplayName(group)
    val color = Color(group.color)
    val shape = RoundedCornerShape(13.dp)
    val state = listOfNotNull(
        stringResource(if (expanded) R.string.tab_folders_expanded else R.string.tab_folders_collapsed),
        if (active) stringResource(R.string.tab_folders_active_group) else null
    ).joinToString(", ")
    val options = stringResource(R.string.tab_folders_group_options, name)
    Box(
        Modifier.fillMaxWidth().clip(shape).background(lerp(FolderSurface, color, if (active) 0.18f else 0.09f))
            .border(if (active || highlighted) 2.dp else 1.dp,
                when { highlighted -> FolderDrop; active || expanded -> color; else -> lerp(FolderBorder, color, 0.23f) },
                shape)
            .semantics { stateDescription = state }
            .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onOptions, onLongClickLabel = options)
            .padding(horizontal = 7.dp, vertical = 9.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().height(labelHeight), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(4.dp, 16.dp).background(color, RoundedCornerShape(3.dp)))
                Text(name, Modifier.weight(1f).padding(horizontal = 4.dp), color = FolderText, fontSize = 12.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(tabs.size.toString(), color = FolderText, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            Spacer(Modifier.height(7.dp))
            repeat(2) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    repeat(2) { column -> FolderFavicon(tabs.getOrNull(row * 2 + column), 22.dp) }
                }
                if (row == 0) Spacer(Modifier.height(4.dp))
            }
        }
        menu()
    }
}

private fun panelTint(group: TabGroup) = lerp(FolderSurface, Color(group.color), 0.09f)

@Composable
internal fun FolderPanelHeader(
    group: TabGroup, count: Int, canAdd: Boolean, onAdd: () -> Unit, onOptions: () -> Unit,
    onCollapse: () -> Unit, menu: @Composable () -> Unit
) {
    val name = tabGroupDisplayName(group)
    val shape = RoundedCornerShape(topStart = 13.dp, topEnd = 13.dp)
    Box(Modifier.fillMaxWidth().padding(top = 7.dp).clip(shape).background(panelTint(group))
        .border(1.dp, Color(group.color), shape).padding(horizontal = 7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 5.dp).semantics(mergeDescendants = true) { heading() }) {
                Text(name, color = FolderText, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(pluralStringResource(R.plurals.tab_menu_tab_count, count, count), color = FolderMuted, fontSize = 12.sp)
            }
            FolderIcon(Icons.Filled.Add, stringResource(R.string.tab_group_new_tab_in_group), enabled = canAdd, onClick = onAdd)
            FolderIcon(Icons.Filled.MoreVert, stringResource(R.string.tab_folders_group_options, name), onClick = onOptions)
            FolderIcon(Icons.Filled.ExpandLess, stringResource(R.string.tab_group_collapse), onClick = onCollapse)
        }
        Box(Modifier.align(Alignment.TopEnd)) { menu() }
    }
}

@Composable
internal fun FolderPanelEnd(group: TabGroup) {
    val shape = RoundedCornerShape(bottomStart = 13.dp, bottomEnd = 13.dp)
    Spacer(Modifier.fillMaxWidth().height(6.dp).background(panelTint(group), shape))
}

@Composable
internal fun FolderTabRow(
    tab: TabPreview, group: TabGroup?, showGroup: Boolean, active: Boolean, highlighted: Boolean,
    selected: Boolean, selecting: Boolean, onOpen: () -> Unit, onSelect: () -> Unit,
    onClose: () -> Unit, onOptions: () -> Unit, onGrip: () -> Unit, canDrag: Boolean,
    onOrigin: (Offset) -> Unit, onLift: (Offset) -> Unit, onDrag: (Offset) -> Unit,
    onDrop: () -> Unit, onCancel: () -> Unit, isDragging: Boolean, menu: @Composable () -> Unit
) {
    val title = tab.title.ifBlank { stringResource(R.string.new_tab) }
    val host = remember(tab.url) { folderTabHost(tab.url) }
    val groupName = if (showGroup && group != null) tabGroupDisplayName(group) else null
    val profile = rememberTabProfile(tab)
    val context = listOfNotNull(host.takeIf { it.isNotBlank() }, groupName, profile?.name).joinToString(" · ")
    val lift by rememberUpdatedState(onLift)
    val drag by rememberUpdatedState(onDrag)
    val drop by rememberUpdatedState(onDrop)
    val cancel by rememberUpdatedState(onCancel)
    val isCurrent = if (active) stringResource(R.string.tab_folders_current) else null
    val actionLabel = stringResource(when {
        !selecting -> R.string.tab_folders_open
        selected -> R.string.tab_folders_deselect
        else -> R.string.tab_folders_select
    }, title)
    val pin = LocalPinnableContainer.current
    DisposableEffect(isDragging, pin) {
        val handle = if (isDragging) pin?.pin() else null
        onDispose { handle?.release() }
    }

    val shape = RoundedCornerShape(9.dp)
    val accent = group?.let { Color(it.color) } ?: FolderAccent
    val stroke = when { highlighted -> FolderDrop; active -> accent; else -> Color.Transparent }
    BoxWithConstraints(Modifier.fillMaxWidth().then(
        if (group != null && !showGroup) Modifier.background(panelTint(group), shape).padding(horizontal = 4.dp)
        else Modifier
    ).clip(shape).background(FolderRow).border(if (highlighted) 2.dp else 1.dp, stroke, shape)
        .alpha(if (isDragging) 0.55f else 1f)) {
        val density = LocalDensity.current
        val stacked = !selecting && maxWidth < 144.dp + 104.dp * density.fontScale.coerceAtLeast(1f)
        val primary: @Composable (Modifier) -> Unit = { modifier ->
            Row(
                modifier.heightIn(min = 48.dp)
                    .semantics {
                        if (selecting) toggleableState = if (selected) ToggleableState.On else ToggleableState.Off
                        else if (isCurrent != null) stateDescription = isCurrent
                    }
                    .combinedClickable(role = if (selecting) Role.Checkbox else Role.Button, onClickLabel = actionLabel,
                        onClick = onOpen, onLongClick = if (selecting) null else onSelect)
                    .padding(horizontal = 7.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (selecting) Checkbox(checked = selected, onCheckedChange = null, modifier = Modifier.clearAndSetSemantics {})
                FolderFavicon(tab, 25.dp)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (tab.isPinned) Icon(Icons.Rounded.PushPin, stringResource(R.string.tab_pinned),
                            Modifier.size(14.dp).padding(end = 2.dp), tint = accent)
                        Text(title, Modifier.weight(1f), color = FolderText, fontSize = 14.sp,
                            fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (context.isNotEmpty()) Text(context, color = FolderMuted, fontSize = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        val controls: @Composable () -> Unit = {
            Row {
                val handleModifier = if (canDrag) Modifier.onGloballyPositioned { onOrigin(it.positionInRoot()) }
                    .pointerInput(tab.id) {
                        detectDragGestures(
                            onDragStart = { lift(it) }, onDragEnd = { drop() }, onDragCancel = { cancel() }
                        ) { change, amount ->
                            change.consume()
                            drag(amount)
                        }
                    } else Modifier
                FolderIcon(Icons.Filled.DragIndicator, stringResource(R.string.tab_folders_drag, title),
                    enabled = !tab.isPinned, modifier = handleModifier, onClick = onGrip)
                FolderIcon(Icons.Filled.MoreVert, stringResource(R.string.tab_folders_options, title), onClick = onOptions)
                FolderIcon(Icons.Filled.Close, stringResource(R.string.tab_folders_close, title), onClick = onClose)
            }
        }
        if (stacked) {
            Column {
                primary(Modifier.fillMaxWidth())
                Box(Modifier.align(Alignment.End)) { controls() }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                primary(Modifier.weight(1f))
                if (!selecting) controls()
            }
        }
        Box(Modifier.align(Alignment.TopEnd)) { menu() }
    }
}

@Composable
internal fun FolderFooter(
    inGroup: Boolean, groupsEnabled: Boolean, addEnabled: Boolean,
    onAdd: () -> Unit, onGroup: () -> Unit, onDone: () -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth().background(FolderBar).padding(horizontal = 10.dp, vertical = 6.dp)) {
        val density = LocalDensity.current
        val add: @Composable (Modifier) -> Unit = { modifier ->
            FolderButton(if (inGroup) R.string.tab_folders_add else R.string.new_tab, modifier,
                primary = true, showPlus = true, enabled = addEnabled, onClick = onAdd)
        }
        val other: @Composable RowScope.() -> Unit = {
            if (groupsEnabled) FolderButton(R.string.tab_folders_heading_singular, Modifier.weight(1f),
                showPlus = true, onClick = onGroup)
            FolderButton(R.string.tab_folders_done, Modifier.weight(1f), onClick = onDone)
        }
        if (groupsEnabled && maxWidth < 286.dp * density.fontScale.coerceAtLeast(1f)) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                add(Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), content = other)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                add(Modifier.weight(1.35f))
                other()
            }
        }
    }
}

@Composable
private fun FolderButton(
    @StringRes label: Int, modifier: Modifier, primary: Boolean = false,
    showPlus: Boolean = false, enabled: Boolean = true, onClick: () -> Unit
) {
    val text = stringResource(label)
    Button(
        onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(13.dp), contentPadding = PaddingValues(horizontal = 5.dp, vertical = 6.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (primary) FolderAccent else Color(0xFF2A2D39),
            contentColor = if (primary) FolderBackground else FolderText,
            disabledContainerColor = FolderSurface, disabledContentColor = FolderMuted
        )
    ) {
        Text(if (showPlus) "+ $text" else text)
    }
}

@Composable
internal fun FolderDragLabel(title: String, offset: Offset, viewport: IntSize) {
    val density = LocalDensity.current
    val maxOffset = with(density) { (viewport.width - 130.dp.toPx()).coerceAtLeast(0f) }
    val shown = title.ifBlank { stringResource(R.string.new_tab) }
    Text(
        shown,
        Modifier.offset {
            IntOffset(offset.x.coerceIn(0f, maxOffset).roundToInt(),
                offset.y.coerceIn(0f, viewport.height.toFloat()).roundToInt())
        }.clearAndSetSemantics {}.widthIn(max = 160.dp)
            .background(FolderSurface, RoundedCornerShape(9.dp))
            .border(1.dp, FolderDrop, RoundedCornerShape(9.dp)).padding(8.dp),
        color = FolderText, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
    )
}

@Composable
internal fun FolderFavicon(tab: TabPreview?, size: Dp) {
    val context = LocalContext.current
    val ordinaryUrl = tab?.takeUnless { it.isIncognito }?.url.orEmpty()
    val sharp = remember(ordinaryUrl) { SharpFavicon.cached(ordinaryUrl) }
    var ordinary by remember(ordinaryUrl) { mutableStateOf<Bitmap?>(null) }
    DisposableEffect(ordinaryUrl, context) {
        var current = true
        if (ordinaryUrl.isNotEmpty() && sharp == null) {
            FaviconCache.load(context, FaviconCache.faviconUrlFor(ordinaryUrl), cacheOnly = true) { bitmap ->
                if (current) ordinary = bitmap
            }
        }
        onDispose { current = false }
    }
    val favicon = sharp ?: ordinary
    val shape = RoundedCornerShape(5.dp)
    Box(
        Modifier.size(size).clip(shape).background(Color(0xFF272B37))
            .then(if (tab == null) Modifier.border(1.dp, FolderBorder, shape) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (favicon != null) {
            Image(favicon.asImageBitmap(), contentDescription = null, modifier = Modifier.size(size * 0.8f))
        } else if (tab != null) {
            Icon(if (tab.isIncognito) Icons.Filled.VisibilityOff else Icons.Filled.Public, null,
                modifier = Modifier.size(size * 0.65f), tint = FolderMuted)
        }
    }
}
