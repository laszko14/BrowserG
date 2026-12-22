package com.jhaiian.clint.browser.video

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.R
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay

/*
 * Przyciski z opcjami przeniesione z MpvG (GestureButtons.kt, licencja Apache 2.0) i dopasowane do odtwarzacza BrowserG.
 * Dotknięcie = czynność podstawowa, przytrzymanie albo przesunięcie = opcje wokół przycisku.
 */

private val Accent = Color(0xFF5CC4C0)
private const val OPEN_SLOP_DP = 8f
private const val LONG_PRESS_MS = 350L
private const val OPTIONS_WAIT_MS = 3000
private const val MIN_OPTION_DP = 44
private const val MAX_OPTION_DP = 52

/** Od góry, w kolejności na ekranie. [options] to sekundy przewinięcia albo prędkość. */
internal enum class QuickButton(val setting: VideoButton, val tapValue: Float, val options: List<Float>) {
    SPEED(VideoButton.QUICK_SPEED, 1.5f, listOf(1f, 1.25f, 1.5f, 1.75f, 2f)),
    BACK(VideoButton.QUICK_BACK, 10f, listOf(30f, 60f, 90f)),
    FORWARD(VideoButton.QUICK_FORWARD, 10f, listOf(30f, 60f, 90f));

    /** Wartość dla zwykłego dotknięcia; prędkość przełącza się między 1,5 i 1. */
    fun tapFor(rate: Float): Float = if (this == SPEED && abs(rate - tapValue) < 0.01f) 1f else tapValue
}

/** Liczba bez zbędnych zer, z separatorem dziesiętnym języka telefonu (1; 1,25; 1,5). */
internal fun formatQuickNumber(value: Float): String =
    String.format(Locale.getDefault(), "%.2f", value).trimEnd('0').trimEnd(',', '.', '٫')

internal fun quickValueLabel(button: QuickButton, value: Float): String = when (button) {
    QuickButton.FORWARD -> "+${value.roundToInt()} s"
    QuickButton.BACK -> "\u2212${value.roundToInt()} s"
    QuickButton.SPEED -> formatQuickNumber(value) + "\u00D7"
}

/** Przyciski w miejscach z [look] (na początku kolumna przy lewej krawędzi), razem z opcjami otwartego przycisku. */
@Composable
internal fun VideoQuickButtons(buttons: List<QuickButton>, rate: Float, look: QuickLook, menu: QuickMenuState, onChoose: (QuickButton, Float) -> Unit) {
    val density = LocalDensity.current
    val d = density.density
    val insetLeft = WindowInsets.displayCutout.getLeft(density, LocalLayoutDirection.current).toFloat()
    DisposableEffect(Unit) { onDispose { menu.close() } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val size = look.sizeDp * d
        val centers = look.centers(buttons, width, height, insetLeft, d)
        fun layoutOf(index: Int) = quickMenuLayout(
            button = buttons[index],
            center = centers[index],
            buttonSize = size,
            // Opcje przy małym guziku muszą zostać czytelne, a przy dużym zmieścić się na ekranie.
            optionSize = look.sizeDp.coerceIn(MIN_OPTION_DP, MAX_OPTION_DP) * d,
            widthPx = width,
            heightPx = height,
            marginPx = 4f * d
        )
        if (menu.waitingSince != 0L) {
            // Dotknięcie obrazu zamyka opcje.
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { menu.close() } })
        }
        buttons.forEachIndexed { index, button ->
            if (menu.button != null && menu.button != button) return@forEachIndexed
            key(button) {
                val layout = layoutOf(index)
                val corner = layout.anchor - Offset(size / 2f, size / 2f)
                // Przy krawędzi otwarty przycisk odsuwa się od niej, żeby opcje zmieściły się po obu stronach.
                val moved by animateFloatAsState(if (menu.button == button) 1f else 0f, tween(130), label = "quickButton")
                val shift = (layout.center - layout.anchor) * moved
                val source = remember { MutableInteractionSource() }
                val label = stringResource(button.setting.label)
                val choose = { value: Float -> onChoose(button, value) }
                Box(
                    Modifier
                        .offset { corner.toIntOffset() }
                        .size(look.sizeDp.dp)
                        .semantics {
                            contentDescription = label
                            role = Role.Button
                            onClick { choose(button.tapFor(rate)); true }
                        }
                        .quickButtonInput(button, menu, layout, corner, source, onTap = { choose(button.tapFor(rate)) }, onChoose = choose)
                )
                QuickButtonFace(button, rate, look, Modifier.offset { (corner + shift).toIntOffset() }, source)
            }
        }
        val open = buttons.indexOf(menu.button)
        if (open >= 0) key(buttons[open]) {
            QuickMenuLayer(
                button = buttons[open],
                menu = menu,
                layout = layoutOf(open),
                heightPx = height,
                currentSpeed = rate,
                onTap = { onChoose(buttons[open], buttons[open].tapFor(rate)) },
                onChoose = { onChoose(buttons[open], it) }
            )
        }
    }
}

/** Sam wygląd przycisku, bez obsługi dotyku. */
@Composable
internal fun QuickButtonFace(button: QuickButton, rate: Float, look: QuickLook, modifier: Modifier = Modifier, source: MutableInteractionSource? = null) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(look.sizeDp.dp)
            .graphicsLayer { alpha = look.opacityPercent / 100f }
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(Color(0x8C14141C), Color(0x6614141C))))
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.08f))), CircleShape)
            .then(if (source != null) Modifier.indication(source, ripple()) else Modifier)
    ) {
        val icon = Modifier.size((look.sizeDp * 0.6f).dp)
        when (button) {
            QuickButton.SPEED -> SpeedGauge(rate, look.sizeDp.toFloat(), Color.White)
            QuickButton.BACK -> Icon(Icons.Filled.FastRewind, null, tint = Color.White, modifier = icon)
            QuickButton.FORWARD -> Icon(Icons.Filled.FastForward, null, tint = Color.White, modifier = icon)
        }
    }
}

/** Układ opcji wokół przycisku. Kąty w stopniach od pionu, dodatnie w prawo. */
internal data class QuickMenuLayout(
    /** Środek przycisku na siatce: od niego liczy się kierunek palca. */
    val anchor: Offset,
    /** Środek otwartego układu: przy krawędzi odsunięty od niej razem z przyciskiem. */
    val center: Offset,
    val angles: List<Float>,
    val radius: Float,
    val optionSize: Float,
    val buttonSize: Float,
) {
    fun optionCenter(index: Int, progress: Float = 1f): Offset {
        val a = angles[index] * PI.toFloat() / 180f
        return center + Offset(sin(a), -cos(a)) * (radius * progress)
    }

    /** Opcja wskazywana kierunkiem palca (względem [anchor]) albo -1. */
    fun pick(position: Offset): Int {
        val v = position - anchor
        if (v.getDistance() < buttonSize * 0.6f) return -1
        return optionInDirection(v)
    }

    /** Opcja leżąca w kierunku ruchu [v] (do 45 stopni odchyłki) albo -1. */
    fun optionInDirection(v: Offset): Int {
        val a = atan2(v.x, -v.y) * 180f / PI.toFloat()
        val best = angles.indices.minByOrNull { angleDistance(angles[it], a) } ?: return -1
        return if (angleDistance(angles[best], a) <= 45f) best else -1
    }

    private fun angleDistance(a: Float, b: Float): Float {
        val d = abs(a - b) % 360f
        return if (d > 180f) 360f - d else d
    }
}

/**
 * Przewijanie: zawsze 60 wprost w lewo, 30 w górę i 90 wprost w prawo; przy krawędzi cały układ odsuwa się od niej.
 * Prędkość: łuk nad przyciskiem, a gdy się nie mieści: w stronę środka ekranu, w dół albo ćwiartka w rogu.
 * Gdy żaden układ się nie mieści, przycisk odsuwa się od krawędzi tak jak przy przewijaniu.
 */
internal fun quickMenuLayout(
    button: QuickButton,
    center: Offset,
    buttonSize: Float,
    optionSize: Float,
    widthPx: Float,
    heightPx: Float,
    marginPx: Float,
): QuickMenuLayout {
    val base = maxOf(buttonSize, optionSize)
    val half = optionSize / 2f + marginPx
    if (button != QuickButton.SPEED) {
        val radius = base * 1.6f
        val need = radius + half
        val shifted = Offset(
            center.x.coerceAtMost(widthPx - need).coerceAtLeast(need),
            center.y.coerceAtMost(heightPx - half).coerceAtLeast(need),
        )
        return QuickMenuLayout(center, shifted, listOf(0f, -90f, 90f), radius, optionSize, buttonSize)
    }
    val side = if (center.x < widthPx / 2f) 1f else -1f
    val near = 1.9f
    val far = 3.3f
    val candidates: List<Pair<List<Float>, Float>> = listOf(
        listOf(-80f, -40f, 0f, 40f, 80f) to near,
        listOf(10f, 50f, 90f, 130f, 170f).map { it * side } to near,
        listOf(-100f, -140f, 180f, 140f, 100f) to near,
        listOf(0f, 22.5f, 45f, 67.5f, 90f).map { it * side } to far,
        listOf(90f, 112.5f, 135f, 157.5f, 180f).map { it * side } to far,
    )
    val layouts = candidates.map { (angles, r) ->
        val options = QuickMenuLayout(center, center, angles, base * r, optionSize, buttonSize)
        val all = angles.indices.map { options.optionCenter(it) - center } + Offset.Zero
        val shifted = Offset(
            center.x.coerceAtMost(widthPx - half - all.maxOf { it.x }).coerceAtLeast(half - all.minOf { it.x }),
            center.y.coerceAtMost(heightPx - half - all.maxOf { it.y }).coerceAtLeast(half - all.minOf { it.y }),
        )
        options.copy(center = shifted)
    }
    // Najpierw układ, który mieści się bez ruszania przycisku, a w ostateczności ten z najmniejszym odsunięciem.
    return layouts.minBy { (it.center - it.anchor).getDistance() }
}

/** Stan otwartych opcji (najwyżej jeden przycisk naraz). */
internal class QuickMenuState {
    var button by mutableStateOf<QuickButton?>(null)
        private set
    var selected by mutableIntStateOf(-1)

    /** Czas rozpoczęcia oczekiwania na dotknięcie opcji; 0 = palec jest na przycisku. */
    var waitingSince by mutableLongStateOf(0L)
        private set

    fun open(target: QuickButton) {
        button = target
        selected = -1
        waitingSince = 0L
    }

    fun holdTimer() {
        waitingSince = 0L
    }

    fun waitForTap() {
        selected = -1
        waitingSince = SystemClock.uptimeMillis()
    }

    fun close() {
        button = null
        selected = -1
        waitingSince = 0L
    }
}

private class QuickContext(
    val layout: QuickMenuLayout,
    val areaOrigin: Offset,
    val onTap: () -> Unit,
    val onChoose: (Float) -> Unit,
)

/** Obsługa dotyku przycisku z opcjami. [areaOrigin] = lewy górny róg obszaru dotyku na ekranie odtwarzacza. */
@Composable
internal fun Modifier.quickButtonInput(
    button: QuickButton,
    menu: QuickMenuState,
    layout: QuickMenuLayout,
    areaOrigin: Offset,
    interactionSource: MutableInteractionSource,
    onTap: () -> Unit,
    onChoose: (Float) -> Unit,
): Modifier {
    val haptic = LocalHapticFeedback.current
    val current by rememberUpdatedState(QuickContext(layout, areaOrigin, onTap, onChoose))
    return this.pointerInput(button) {
        val slop = OPEN_SLOP_DP.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            val press = PressInteraction.Press(down.position)
            interactionSource.tryEmit(press)
            if (menu.button == button) menu.holdTimer()

            var last = down.position
            var choosing = false
            var finished = false
            val longPressAt = SystemClock.uptimeMillis() + LONG_PRESS_MS

            fun select() {
                val index = current.layout.pick(last + current.areaOrigin)
                if (index != menu.selected) {
                    menu.selected = index
                    if (index >= 0) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }

            fun startChoosing() {
                choosing = true
                menu.open(button)
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                select()
            }

            try {
                while (!finished) {
                    val event = if (!choosing) {
                        val left = (longPressAt - SystemClock.uptimeMillis()).coerceAtLeast(1L)
                        withTimeoutOrNull(left) { awaitPointerEvent() }
                    } else {
                        awaitPointerEvent()
                    }
                    if (event == null) {
                        startChoosing()
                        continue
                    }
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    // Przerwanie dotyku przez system przychodzi jako zużyte puszczenie palca.
                    if (change.isConsumed) break
                    last = change.position
                    if (!change.pressed) {
                        change.consume()
                        finished = true
                        val index = menu.selected
                        if (!choosing) {
                            menu.close()
                            current.onTap()
                        } else if (index >= 0) {
                            menu.close()
                            current.onChoose(button.options[index])
                        } else {
                            menu.waitForTap()
                        }
                    } else {
                        change.consume()
                        if (!choosing) {
                            val move = last - down.position
                            if (move.getDistance() > slop && current.layout.optionInDirection(move) >= 0) startChoosing()
                        } else {
                            select()
                        }
                    }
                }
            } finally {
                interactionSource.tryEmit(PressInteraction.Release(press))
                if (!finished && menu.button == button) menu.close()
            }
        }
    }
}

/** Opcje po łuku, etykieta wybranej wartości i pierścień odliczania. Rysowane w układzie całego odtwarzacza. */
@Composable
internal fun QuickMenuLayer(
    button: QuickButton,
    menu: QuickMenuState,
    layout: QuickMenuLayout,
    heightPx: Float,
    currentSpeed: Float,
    onTap: () -> Unit,
    onChoose: (Float) -> Unit,
) {
    val density = LocalDensity.current
    val options = button.options
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(130)) }

    val waitingSince = menu.waitingSince
    val ring = remember { Animatable(1f) }
    LaunchedEffect(waitingSince) {
        if (waitingSince == 0L) return@LaunchedEffect
        ring.snapTo(1f)
        ring.animateTo(0f, tween(OPTIONS_WAIT_MS, easing = LinearEasing))
    }
    // Osobny zegar: animacje mogą być w telefonie wyłączone, a opcje mają czekać pełny czas.
    LaunchedEffect(waitingSince) {
        if (waitingSince == 0L) return@LaunchedEffect
        delay(OPTIONS_WAIT_MS.toLong())
        menu.close()
    }

    if (waitingSince != 0L) {
        val ringSize = layout.buttonSize + with(density) { 8.dp.toPx() }
        Canvas(
            Modifier
                .offset { (layout.center - Offset(ringSize / 2f, ringSize / 2f)).toIntOffset() }
                .size(with(density) { ringSize.toDp() }),
        ) {
            val w = 2.5.dp.toPx()
            drawArc(
                color = Accent,
                startAngle = -90f,
                sweepAngle = 360f * ring.value,
                useCenter = false,
                topLeft = Offset(w / 2f, w / 2f),
                size = Size(size.width - w, size.height - w),
                style = Stroke(w, cap = StrokeCap.Round),
            )
        }
    }

    if (waitingSince != 0L && layout.center != layout.anchor) {
        // Odsunięty przycisk ma działać tam, gdzie go widać
        Box(
            Modifier
                .offset { (layout.center - Offset(layout.buttonSize / 2f, layout.buttonSize / 2f)).toIntOffset() }
                .size(with(density) { layout.buttonSize.toDp() })
                .clip(CircleShape)
                .clickable {
                    menu.close()
                    onTap()
                },
        )
    }

    options.forEachIndexed { index, value ->
        val selected = menu.selected == index
        val active = button == QuickButton.SPEED && abs(currentSpeed - value) < 0.01f
        Box(
            modifier = Modifier
                .offset {
                    (layout.optionCenter(index, progress.value) - Offset(layout.optionSize / 2f, layout.optionSize / 2f)).toIntOffset()
                }
                .size(with(density) { layout.optionSize.toDp() })
                .graphicsLayer {
                    alpha = progress.value
                    val k = if (selected) 1.16f else 1f
                    scaleX = k
                    scaleY = k
                }
                .clip(CircleShape)
                .background(if (selected) Accent else Color(0xF214141C))
                .border(
                    if (active) 2.dp else 1.dp,
                    if (active) Accent else Color.White.copy(alpha = 0.28f),
                    CircleShape,
                )
                .clickable {
                    menu.close()
                    onChoose(value)
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = formatQuickNumber(value),
                color = if (selected) Color(0xFF0D2322) else Color.White,
                fontSize = with(density) { (layout.optionSize * 0.35f).toSp() },
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }

    // Palec zasłania opcję, więc wybrana wartość jest też nad łukiem.
    val index = menu.selected
    if (index in options.indices) {
        val top = options.indices.minOf { layout.optionCenter(it).y } - layout.optionSize * 0.6f
        val bottom = maxOf(options.indices.maxOf { layout.optionCenter(it).y }, layout.center.y) + layout.optionSize * 0.6f
        val gap = with(density) { 6.dp.toPx() }
        Text(
            text = quickValueLabel(button, options[index]),
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .layout { measurable, constraints ->
                    val p = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                    val maxX = (constraints.maxWidth - p.width).coerceAtLeast(0)
                    val maxY = (heightPx.roundToInt() - p.height).coerceAtLeast(0)
                    val above = top - gap - p.height
                    val y = if (above >= 0f) above else bottom + gap
                    layout(p.width, p.height) {
                        p.place(
                            (layout.center.x - p.width / 2f).roundToInt().coerceIn(0, maxX),
                            y.roundToInt().coerceIn(0, maxY),
                        )
                    }
                }
                .clip(RoundedCornerShape(50))
                .background(Color(0xF214141C))
                .padding(horizontal = 14.dp, vertical = 5.dp),
        )
    }
}

/** Prędkościomierz z małą bieżącą wartością pod spodem. [side] = krótszy bok przycisku w dp. */
@Composable
internal fun SpeedGauge(speed: Float, side: Float, color: Color, modifier: Modifier = Modifier) {
    val level by animateFloatAsState((speed - 1f).coerceIn(0f, 1f), tween(250), label = "speedGauge")
    val valueSize = with(LocalDensity.current) { (side * 0.27f).dp.toSp() }
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Canvas(Modifier.size((side * 0.56f).dp, (side * 0.45f).dp)) {
            // Rysunek w polu 20 x 16: środek tarczy (10, 11), promień 9
            val k = size.width / 20f
            val stroke = Stroke(2f * k, cap = StrokeCap.Round)
            val hub = Offset(10f * k, 10.5f * k)
            val topLeft = hub - Offset(9f * k, 9f * k)
            val arc = Size(18f * k, 18f * k)
            drawArc(color.copy(alpha = color.alpha * 0.45f), 150f, 240f, false, topLeft, arc, style = stroke)
            if (level > 0.001f) drawArc(Accent, 150f, 240f * level, false, topLeft, arc, style = stroke)
            val a = (-110f + 220f * level) * PI.toFloat() / 180f
            drawLine(color, hub, hub + Offset(sin(a), -cos(a)) * (5.4f * k), 2f * k, StrokeCap.Round)
            drawCircle(color, 2f * k, hub)
        }
        Text(
            text = formatQuickNumber(speed),
            color = color,
            fontSize = valueSize,
            lineHeight = valueSize,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

private fun Offset.toIntOffset() = IntOffset(x.roundToInt(), y.roundToInt())
