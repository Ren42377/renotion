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
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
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

// Editor menus have custom placement. Keep the desktop transitions and
// let Android use the supplied position without covering the trigger.
@Composable
internal fun MenuWindow(
    position: PopupPositionProvider,
    dismiss: () -> Unit,
    origin: TransformOrigin = TransformOrigin(1f, 0f),
    content: @Composable (TransformOrigin) -> Unit,
) {
    if (PlatformFeatures.desktop) MorphPopup(position, dismiss, origin, content)
    else Popup(position, dismiss, PopupProperties(focusable = true)) { content(origin) }
}

@Composable
internal fun MenuColumn(origin: TransformOrigin, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    if (PlatformFeatures.desktop) MorphColumn(origin, modifier, content = content)
    else Column(modifier, content = content)
}

@Composable
internal fun MenuPresence(visible: Boolean, content: @Composable () -> Unit) {
    if (PlatformFeatures.desktop) MorphPresence(visible, content)
    else if (visible) content()
}

private val LocalMenuAnchor = compositionLocalOf<Rect?> { null }
private const val MenuOpenMs = 240
private const val MenuCloseMs = 165

// Position the popup over the trigger. Both share the same window coordinates;
// the anchor keeps its measured slot even if the menu grows upwards.
internal fun menuPosition(anchor: IntRect, window: IntSize, menu: IntSize, preferred: IntOffset): IntOffset {
    val maxX = (window.width - menu.width).coerceAtLeast(0)
    val maxY = (window.height - menu.height).coerceAtLeast(0)
    val x = preferred.x.coerceIn(minOf(anchor.right - menu.width, anchor.left), maxOf(anchor.left, anchor.right - menu.width))
    val above = anchor.top + menu.height > window.height && anchor.top > window.height - anchor.bottom
    return IntOffset(x.coerceIn(0, maxX), (if (above) anchor.bottom - menu.height else anchor.top).coerceIn(0, maxY))
}

@Composable
internal fun MorphPopup(
    position: PopupPositionProvider,
    dismiss: () -> Unit,
    fallback: TransformOrigin = TransformOrigin(1f, 0f),
    content: @Composable (TransformOrigin) -> Unit,
) {
    var pivot by remember { mutableStateOf(fallback) }
    var anchor by remember { mutableStateOf<Rect?>(null) }
    val provider = remember(position) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
                layoutDirection: LayoutDirection, popupContentSize: IntSize) =
                position.calculatePosition(anchorBounds, windowSize, layoutDirection, popupContentSize).let { preferred ->
                    if (PlatformFeatures.desktop || anchorBounds.width > popupContentSize.width * 2 ||
                        anchorBounds.height > popupContentSize.height * 2) preferred
                    else menuPosition(anchorBounds, windowSize, popupContentSize, preferred)
                }.also { at ->
                    anchor = Rect(
                        Offset((anchorBounds.left - at.x).toFloat(), (anchorBounds.top - at.y).toFloat()),
                        Size(anchorBounds.width.toFloat(), anchorBounds.height.toFloat())
                    )
                    pivot = TransformOrigin(
                        ((anchorBounds.center.x - at.x).toFloat() / popupContentSize.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                        ((anchorBounds.center.y - at.y).toFloat() / popupContentSize.height.coerceAtLeast(1)).coerceIn(0f, 1f),
                    )
                }
        }
    }
    Popup(provider, dismiss, PopupProperties(focusable = true)) {
        CompositionLocalProvider(LocalMenuAnchor provides anchor) { content(pivot) }
    }
}

private val LocalMorphClock = compositionLocalOf<(() -> Float)?> { null }

@Composable
internal fun MorphPresence(visible: Boolean, content: @Composable () -> Unit) {
    val animation = remember { Animatable(0f) }
    val clock = remember { { animation.value } }
    LaunchedEffect(visible) {
        val goal = if (visible) 1f else 0f
        val duration = if (visible) MenuOpenMs else MenuCloseMs
        animation.animateTo(goal, tween((duration * kotlin.math.abs(goal - animation.value)).toInt(), easing = LinearEasing))
    }
    if (visible || animation.value > 0f) CompositionLocalProvider(LocalMorphClock provides clock, content = content)
}

@Composable
internal fun rememberMorphProgress(): () -> Float {
    LocalMorphClock.current?.let { return it }
    val presence = LocalPresence.current
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(MenuOpenMs, easing = LinearEasing)) }
    return remember(presence) {
        { if (presence != null && presence.leaving) enter.value * presence.progress.value else enter.value }
    }
}

@Composable
internal fun MorphColumn(
    origin: TransformOrigin,
    modifier: Modifier = Modifier,
    shape: Shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    if (PlatformFeatures.desktop) {
        Column(Modifier.presence(scaleFrom = .94f, origin = origin).then(modifier), content = content)
        return
    }
    val progress = rememberMorphProgress()
    val anchor = LocalMenuAnchor.current
    val mask = remember { Path() }
    val frame = Modifier.waitForContainer(progress).drawWithContent {
        val p = progress()
        if (p >= 1f) drawContent() else if (p > 0f) {
            val t = Motion.EaseOut.transform((p / .78f).coerceIn(0f, 1f))
            val full = Rect(Offset.Zero, size)
            val start = anchor?.intersect(full)?.takeUnless { it.isEmpty }
                ?: Rect(Offset(size.width * origin.pivotFractionX * .05f, size.height * origin.pivotFractionY * .05f),
                    Size(size.width * .95f, size.height * .95f))
            val bounds = androidx.compose.ui.geometry.lerp(start, full, t)
            val outline = shape.createOutline(bounds.size, layoutDirection, this)
            val radius = (outline as? Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 0f
            mask.reset()
            mask.addRoundRect(RoundRect(bounds, CornerRadius(radius)))
            clipPath(mask) { this@drawWithContent.drawContent() }
        }
    }
    Column(frame.then(modifier)) {
        CompositionLocalProvider(LocalMorphClock provides progress) {
            Column(Modifier.graphicsLayer { alpha = Motion.EaseOut.transform(((progress() - .38f) / .38f).coerceIn(0f, 1f)) },
                content = content)
        }
    }
}

// Delay only the ink. Row positions and scroll bounds are final on the first frame.
@Composable
internal fun Modifier.menuItemReveal(index: Int? = null): Modifier {
    val read = LocalMorphClock.current ?: return this
    var order by remember { mutableIntStateOf(0) }
    val row = if (index != null) this else onPlaced {
        order = (it.positionInParent().y / it.size.height.coerceAtLeast(1)).toInt()
    }
    return row.graphicsLayer {
        val start = .43f + .10f * (index ?: order).coerceIn(0, 4)
        alpha = Motion.EaseOut.transform(((read() - start) / .17f).coerceIn(0f, 1f))
    }
}
