package app.renotion.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.renotion.platform.PlatformFeatures

// The first half is reserved for the container. Rows never inherit its transform.
private fun reveal(progress: Float, index: Int) =
    Motion.EaseOut.transform(((progress - .5f - .075f * index.coerceAtMost(4)) / .2f).coerceIn(0f, 1f))

internal fun Modifier.staggerItem(index: Int, progress: () -> Float) =
    graphicsLayer { alpha = reveal(progress(), index) }

private fun Modifier.waitForContainer(progress: () -> Float) = pointerInput(progress) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (progress() < .5f) event.changes.forEach { it.consume() }
        }
    }
}

@Composable
internal fun Modifier.morphSurface(source: Rect, color: Color, progress: () -> Float): Modifier {
    var origin by remember { mutableStateOf(Offset.Unspecified) }
    return onGloballyPositioned { origin = it.positionInWindow() }.waitForContainer(progress).drawWithContent {
        val t = Motion.EaseOut.transform((progress() * 2f).coerceIn(0f, 1f))
        if (t >= 1f) {
            drawContent()
        } else if (origin.isSpecified) {
            val start = if (source.isEmpty) Rect(Offset(center.x, size.height), Size.Zero)
                else source.translate(Offset.Zero - origin)
            val remaining = 1f - t
            val extent = Size(start.width * remaining + size.width * t, start.height * remaining + size.height * t)
            drawRoundRect(color, start.topLeft * remaining, extent, CornerRadius((16 + 12 * t).dp.toPx()))
        }
    }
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

@Composable
internal fun rememberMorphProgress(): () -> Float {
    val presence = LocalPresence.current
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(300, easing = LinearEasing)) }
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
        val t = Motion.EaseOut.transform((progress() * 2f).coerceIn(0f, 1f))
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
    Column(frame.then(modifier)) { StaggeredItems(progress, content) }
}

// Measure once at the final width, then animate only the alpha of each placed layer.
@Composable
internal fun ColumnScope.StaggeredItems(progress: () -> Float, content: @Composable ColumnScope.() -> Unit) {
    val scope = this
    Layout(content = { scope.content() }) { children, constraints ->
        val loose = constraints.copy(minHeight = 0, minWidth = 0)
        val rowThreshold = 20.dp.roundToPx()
        val rows = children.map { it.measure(loose) }
        val width = constraints.constrainWidth(rows.maxOfOrNull { it.width } ?: 0)
        val height = constraints.constrainHeight(rows.sumOf { it.height })
        layout(width, height) {
            var y = 0
            var index = 0
            rows.forEach { row ->
                val slot = index
                row.placeRelativeWithLayer(0, y) { alpha = reveal(progress(), slot) }
                y += row.height
                if (row.height >= rowThreshold) index++
            }
        }
    }
}
