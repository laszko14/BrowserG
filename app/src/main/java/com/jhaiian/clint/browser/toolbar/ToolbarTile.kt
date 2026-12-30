package com.jhaiian.clint.browser.toolbar

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Wielkość kafelka przycisku obok paska adresu. */
data class ToolbarTileSize(val width: Dp, val height: Dp)

val ToolbarTileGap = 4.dp
val ToolbarTileIcon = 24.dp
val AddressFieldMinWidth = 96.dp
private val TileMaxWidth = 44.dp
private val TileMinWidth = 38.dp

/**
 * Najpierw zwęża się pole adresu (do [addressMin]), potem przyciski (do 38 dp).
 * Gdy i to nie wystarcza, przyciski przewijają się w bok.
 */
fun toolbarTileWidth(available: Dp, addressMin: Dp, count: Int): Dp =
    if (count <= 0) TileMaxWidth
    else ((available - addressMin) / count - ToolbarTileGap).coerceIn(TileMinWidth, TileMaxWidth)

fun addressFieldWidth(available: Dp, addressMin: Dp, tileWidth: Dp, count: Int): Dp =
    (available - (tileWidth + ToolbarTileGap) * count).coerceAtLeast(addressMin)

/** Tło liczone z koloru ikony, bo `surfaceVariant` w części motywów prawie zlewa się z paskiem. */
fun Modifier.toolbarTile(size: ToolbarTileSize, tint: Color): Modifier = this
    .size(size.width, size.height)
    .clip(RoundedCornerShape(12.dp))
    .background(tint.copy(alpha = 0.16f))
