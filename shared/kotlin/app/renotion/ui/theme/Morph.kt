package app.renotion.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.renotion.platform.PlatformFeatures

private val MorphCurve = androidx.compose.animation.core.CubicBezierEasing(.65f, 0f, .35f, 1f)
internal const val MorphMillis = 500
// Local controls can sit directly on an inverted FAB surface. Do not
// change the global editor palette or the colours of project content.
@Composable
internal fun OnMorphSurface(surface: Color, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ink = morphInk(surface, colors.primary, colors.onPrimary)
    MaterialTheme(colorScheme = colors.copy(
        surface = surface, onSurface = ink, primary = ink, onPrimary = surface,
        onSurfaceVariant = ink.copy(alpha = .82f),
    )) {
        CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides ink, content = content)
    }
}

internal fun morphInk(surface: Color, primary: Color, onPrimary: Color) =
    if (surface == primary) onPrimary else Accents.on(surface)

internal data class MorphFrame(val bounds: Rect, val radius: Float, val incoming: Float, val outgoing: Float)

internal fun morphFrame(start: Rect, end: Rect, startRadius: Float, endRadius: Float, progress: Float): MorphFrame {
    val t = MorphCurve.transform(progress.coerceIn(0f, 1f))
    fun mix(a: Float, b: Float) = a + (b - a) * t
    val bounds = Rect(mix(start.left, end.left), mix(start.top, end.top),
        mix(start.right, end.right), mix(start.bottom, end.bottom))
    return MorphFrame(bounds, minOf(mix(startRadius, endRadius), bounds.size.minDimension / 2f),
        incomingAlpha(progress), 1f - MorphCurve.transform((progress / .4f).coerceIn(0f, 1f)))
}

private fun incomingAlpha(t: Float) = MorphCurve.transform(((t - .4f) / .6f).coerceIn(0f, 1f))

private fun Modifier.waitForContainer(progress: () -> Float) = pointerInput(progress) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (progress() < .99f) event.changes.forEach { it.consume() }
        }
    }
}

// Draw the shell in the common window coordinate space. Neither content layer
// inherits its translation or scale, even when the anchor lies outside the panel.
@Composable
internal fun Modifier.morphSurface(
    source: Rect, color: Color, progress: () -> Float,
    glyph: Painter? = null, glyphTint: Color = Am.OnAccent,
    endRadius: androidx.compose.ui.unit.Dp = 24.dp,
): Modifier {
    var origin by remember { mutableStateOf(Offset.Unspecified) }
    val mask = remember { Path() }
    return onGloballyPositioned { origin = it.positionInWindow() }.waitForContainer(progress).drawWithContent {
        val t = progress()
        if (t >= 1f) drawContent() else if (origin.isSpecified) {
            val start = if (source.isEmpty) Rect(Offset(center.x, size.height), Size.Zero)
                else source.translate(Offset.Zero - origin)
            val frame = morphFrame(start, Rect(Offset.Zero, size), 24.dp.toPx(), endRadius.toPx(), t)
            val bounds = frame.bounds
            mask.reset()
            mask.addRoundRect(RoundRect(bounds, CornerRadius(frame.radius)))
            clipPath(mask) {
                drawRect(color, bounds.topLeft, bounds.size)
                if (glyph != null && frame.outgoing > 0f && !source.isEmpty) {
                    val edge = 24.dp.toPx()
                    translate(start.center.x - edge / 2, start.center.y - edge / 2) {
                        with(glyph) { draw(Size(edge, edge), frame.outgoing, ColorFilter.tint(glyphTint)) }
                    }
                }
                if (frame.incoming > 0f) this@drawWithContent.drawContent()
            }
        }
    }.graphicsLayer { alpha = incomingAlpha(progress()) }
}

@Composable
internal fun MorphPopup(
    position: PopupPositionProvider,
    dismiss: () -> Unit,
    fallback: TransformOrigin = TransformOrigin(1f, 0f),
    content: @Composable (TransformOrigin) -> Unit,
) {
    var pivot by remember { mutableStateOf(fallback) }
    val provider = remember(position) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
                layoutDirection: LayoutDirection, popupContentSize: IntSize) =
                position.calculatePosition(anchorBounds, windowSize, layoutDirection, popupContentSize).also { at ->
                    pivot = TransformOrigin(
                        ((anchorBounds.center.x - at.x).toFloat() / popupContentSize.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                        ((anchorBounds.center.y - at.y).toFloat() / popupContentSize.height.coerceAtLeast(1)).coerceIn(0f, 1f),
                    )
                }
        }
    }
    Popup(provider, dismiss, PopupProperties(focusable = true)) { content(pivot) }
}

private val LocalMorphClock = compositionLocalOf<(() -> Float)?> { null }

@Composable
internal fun MorphPresence(visible: Boolean, content: @Composable () -> Unit) {
    val animation = remember { Animatable(0f) }
    val clock = remember { { animation.value } }
    LaunchedEffect(visible) {
        val goal = if (visible) 1f else 0f
        animation.animateTo(goal, tween((MorphMillis * kotlin.math.abs(goal - animation.value)).toInt(), easing = LinearEasing))
    }
    if (visible || animation.value > 0f) CompositionLocalProvider(LocalMorphClock provides clock, content = content)
}

@Composable
internal fun rememberMorphProgress(): () -> Float {
    LocalMorphClock.current?.let { return it }
    val presence = LocalPresence.current
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(MorphMillis, easing = LinearEasing)) }
    return remember(presence) {
        { if (presence != null && presence.leaving) enter.value * presence.progress.value else enter.value }
    }
}

@Composable
internal fun MorphColumn(
    origin: TransformOrigin,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (PlatformFeatures.desktop) {
        Column(Modifier.presence(scaleFrom = .94f, origin = origin).then(modifier), content = content)
        return
    }
    val progress = rememberMorphProgress()
    val mask = remember { Path() }
    val frame = Modifier.waitForContainer(progress).drawWithContent {
        val t = MorphCurve.transform(progress())
        if (t >= 1f) drawContent() else if (t > 0f) {
            val dx = (size.width - 44.dp.toPx()).coerceAtLeast(0f) * (1f - t)
            val dy = (size.height - 40.dp.toPx()).coerceAtLeast(0f) * (1f - t)
            val top = Offset(dx * origin.pivotFractionX, dy * origin.pivotFractionY)
            val bounds = Rect(top, Size(size.width - dx, size.height - dy))
            mask.reset()
            mask.addRoundRect(RoundRect(bounds, CornerRadius(20.dp.toPx() * (1f - t))))
            clipPath(mask) { this@drawWithContent.drawContent() }
        }
    }
    Column(frame.then(modifier)) {
        Column(Modifier.graphicsLayer { alpha = incomingAlpha(progress()) }, content = content)
    }
}
