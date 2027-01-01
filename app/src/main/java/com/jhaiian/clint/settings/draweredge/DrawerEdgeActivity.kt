package com.jhaiian.clint.settings.draweredge

import android.content.res.Configuration
import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.preference.PreferenceManager
import com.jhaiian.clint.R
import com.jhaiian.clint.base.ClintActivity
import com.jhaiian.clint.browser.DrawerEdge
import com.jhaiian.clint.ui.theme.ClintComposeTheme
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlin.math.roundToInt

/** W pionie prawdziwych pasów z boku nie ma, więc podgląd rysuje pasy tej szerokości. */
private val SampleStrip = 48.dp

/** „Margines wysuwania szuflad”: guziki − i + oraz podgląd w prawdziwej wielkości przy bokach ekranu. */
class DrawerEdgeActivity : ClintActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val theme = prefs.getString("app_theme", "system") ?: "system"
        setLocalizedContent {
            ClintComposeTheme(theme = theme) {
                var value by remember { mutableIntStateOf(DrawerEdge.landscapeDp(prefs)) }
                DrawerEdgeEditor(value, onExit = ::finish) {
                    value = it.coerceIn(DrawerEdge.MIN_DP, DrawerEdge.MAX_DP)
                    DrawerEdge.saveLandscapeDp(prefs, value)
                }
            }
        }
    }
}

@Composable
private fun DrawerEdgeEditor(value: Int, onExit: () -> Unit, onChange: (Int) -> Unit) {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val navigation = WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal)
    val cutout = WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
    fun px(value: Int): Dp = with(density) { value.toDp() }
    val navLeft = if (landscape) px(navigation.getLeft(density, direction)) else SampleStrip
    val navRight = if (landscape) px(navigation.getRight(density, direction)) else 0.dp
    val stripLeft = if (landscape) maxOf(navLeft, px(cutout.getLeft(density, direction))) else SampleStrip
    val stripRight = if (landscape) maxOf(navRight, px(cutout.getRight(density, direction))) else SampleStrip

    DrawerEdgeContent(value, landscape, stripLeft, navLeft, stripRight, navRight, onExit, onChange)
}

@Composable
internal fun DrawerEdgeContent(
    value: Int, landscape: Boolean, stripLeft: Dp, navLeft: Dp, stripRight: Dp, navRight: Dp,
    onExit: () -> Unit, onChange: (Int) -> Unit
) {
    val colors = LocalClintColors.current
    Box(Modifier.fillMaxSize().background(colors.background)) {
        EdgePreview(AbsoluteAlignment.CenterLeft, stripLeft, navLeft, value.dp)
        EdgePreview(AbsoluteAlignment.CenterRight, stripRight, navRight, value.dp)
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp), contentAlignment = Alignment.Center) {
            Surface(color = colors.cardBackground, shape = RoundedCornerShape(20.dp), shadowElevation = 6.dp) {
                Column(
                    Modifier.widthIn(max = 360.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(stringResource(R.string.drawer_edge_title), color = colors.onSurface, fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StepButton(Icons.Filled.Remove, R.string.drawer_edge_less, value > DrawerEdge.MIN_DP) { onChange(value - DrawerEdge.STEP_DP) }
                        Column(Modifier.width(120.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("$value", color = colors.onSurface, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                            Text(stringResource(R.string.drawer_edge_size, (value * 25.4f / 160f).roundToInt()),
                                color = colors.secondaryText, fontSize = 13.sp)
                        }
                        StepButton(Icons.Filled.Add, R.string.drawer_edge_more, value < DrawerEdge.MAX_DP) { onChange(value + DrawerEdge.STEP_DP) }
                    }
                    Text(stringResource(R.string.drawer_edge_legend), color = colors.secondaryText, fontSize = 13.sp, textAlign = TextAlign.Center)
                    if (!landscape) {
                        Text(stringResource(R.string.drawer_edge_rotate), color = colors.onSurface, fontSize = 13.sp, textAlign = TextAlign.Center)
                    }
                    Row {
                        TextButton(onClick = { onChange(DrawerEdge.DEFAULT_DP) }, enabled = value != DrawerEdge.DEFAULT_DP) {
                            Text(stringResource(R.string.drawer_edge_default), color = if (value != DrawerEdge.DEFAULT_DP) colors.primary else colors.secondaryText)
                        }
                        Spacer(Modifier.width(12.dp))
                        TextButton(onClick = onExit) { Text(stringResource(R.string.drawer_edge_done), color = colors.primary) }
                    }
                }
            }
        }
    }
}

/** Ciemny pas to miejsce na aparat lub guziki, kolor pokazuje, gdzie ruch wysunie szufladę. Pas z guzikami nie reaguje. */
@Composable
private fun BoxScope.EdgePreview(side: Alignment, strip: Dp, navigation: Dp, zone: Dp) {
    val colors = LocalClintColors.current
    Box(Modifier.align(side).fillMaxHeight().width(strip).background(Color(0xFF17191B)))
    val active = colors.primary.copy(alpha = 0.45f)
    Box(
        Modifier.align(side).fillMaxHeight().width(strip + zone),
        contentAlignment = if (side == AbsoluteAlignment.CenterLeft) AbsoluteAlignment.CenterRight else AbsoluteAlignment.CenterLeft
    ) {
        Box(Modifier.fillMaxHeight().width(strip + zone - navigation).background(active))
    }
}

@Composable
private fun StepButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: Int, enabled: Boolean, onClick: () -> Unit) {
    val colors = LocalClintColors.current
    FilledIconButton(
        onClick = onClick, enabled = enabled, modifier = Modifier.size(56.dp),
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = colors.buttonBackground, contentColor = colors.buttonIconTint)
    ) { Icon(icon, stringResource(label), Modifier.size(28.dp)) }
}
