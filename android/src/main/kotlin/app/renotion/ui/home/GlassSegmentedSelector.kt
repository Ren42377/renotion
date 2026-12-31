// Adapted from Agent Bayu f3c5697a
package app.renotion.ui.home

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.TextAutoSize
import app.renotion.ui.tutorial.tutorialTarget
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import kotlin.math.abs

// Clear the solid fill before the lens reaches full size, including during slow drags.
internal fun pillFillAlpha(press: Float): Float = (1f - press / .6f).coerceIn(0f, 1f)

internal fun selectorIndex(x: Float, width: Float, count: Int, rtl: Boolean): Int {
    if (count <= 1) return 0
    val index = (x / width.coerceAtLeast(1f)).toInt().coerceIn(0, count - 1)
    return if (rtl) count - 1 - index else index
}

internal fun selectorStop(current: Int, tap: Int, position: Float, dragged: Boolean, cancelled: Boolean, last: Int): Int =
    when {
        cancelled -> current
        dragged -> position.fastRoundToInt()
        else -> tap
    }.coerceIn(0, last.coerceAtLeast(0))

@Composable
internal fun GlassSegmentedSelector(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    icons: List<Painter> = emptyList(),
    onScrub: (reader: (() -> Float)?) -> Unit = {},
    iconOnly: Boolean = false,
    scrollable: Boolean = false,
    enabled: Boolean = true,
    dimmed: Set<Int> = emptySet(),
    targets: Map<Int, String> = emptyMap(),
) {
    if (labels.isEmpty()) {
        return
    }
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val lastIndex = labels.lastIndex
    val safeSelectedIndex = selectedIndex.fastCoerceIn(0, lastIndex)
    val committed by rememberUpdatedState(safeSelectedIndex)
    val backdrop = LocalGlassBackdrop.current
    val containerBackdrop = rememberLayerBackdrop()
    val indicatorBackdrop = rememberCombinedBackdrop(backdrop, containerBackdrop)
    val animationScope = rememberCoroutineScope()
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOnScrub by rememberUpdatedState(onScrub)
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val hasSelection = selectedIndex in labels.indices
    val useLens = supportsRefraction && androidx.compose.ui.platform.LocalView.current.isHardwareAccelerated
    var scrubbing by remember { mutableStateOf(false) }
    var settling by remember { mutableStateOf(false) }
    BoxWithConstraints(
        modifier = modifier
            .widthIn(max = (labels.size * 240).dp)
            .fillMaxWidth()
            .height(if (icons.isEmpty() || iconOnly) SELECTOR_HEIGHT else SELECTOR_WITH_ICONS_HEIGHT)
            .alpha(if (enabled) 1f else .4f)
    ) {
        val segmentWidth = maxWidth / labels.size
        val segmentWidthPx = (constraints.maxWidth.toFloat() / labels.size).coerceAtLeast(1f)
        val dragAnimation = remember(animationScope, segmentWidthPx, lastIndex, rtl, scrollable) {
            var travel = 0f
            var downIndex = safeSelectedIndex
            var dragAnchor = 0f
            var dragDistance = 0f
            DampedDragAnimation(
                animationScope = animationScope,
                initialValue = safeSelectedIndex.toFloat(),
                valueRange = 0f..lastIndex.toFloat(),
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = SELECTOR_PRESSED_SCALE,
                claimDrag = { !scrollable || (lastIndex > 0 && selectorIndex(it.x, segmentWidthPx, lastIndex + 1, rtl) == committed) },
                onDragStarted = { dragPosition ->
                    travel = 0f
                    settling = false
                    scrubbing = false
                    downIndex = selectorIndex(dragPosition.x, segmentWidthPx, lastIndex + 1, rtl)
                    dragAnchor = value
                    dragDistance = 0f
                },
                onDragStopped = {
                    val dragged = travel >= touchSlop
                    val position = (dragAnchor + dragDistance / segmentWidthPx).coerceIn(0f, lastIndex.toFloat())
                    val selected = if (dragged) homeReleasePage(position, velocity * lastIndex, lastIndex)
                        else selectorStop(committed, downIndex, position, false, false, lastIndex)
                    settling = scrubbing
                    currentOnSelect(selected)
                    animateToValue(if (dragged) selected.toFloat() else committed.toFloat(), pressed = false)
                },
                onDrag = { _, dragAmount ->
                    travel += abs(dragAmount.x)
                    dragDistance += if (rtl) -dragAmount.x else dragAmount.x
                    if (!scrubbing && travel >= touchSlop) {
                        scrubbing = true
                    }
                    val target = (dragAnchor + dragDistance / segmentWidthPx)
                        .fastCoerceIn(0f, lastIndex.toFloat())
                    if (scrubbing) follow(target)
                },
                onDragCanceled = {
                    settling = scrubbing
                    animateToValue(selectorStop(committed, downIndex, targetValue, false, true, lastIndex).toFloat(), pressed = false)
                }
            )
        }
        LaunchedEffect(dragAnimation, settling, selectedIndex) {
            if (!settling) return@LaunchedEffect
            // Let a disabled or confirmation-gated choice return to its committed value.
            withFrameNanos { }
            if (dragAnimation.isGestureActive) return@LaunchedEffect
            dragAnimation.animateToValue(committed.toFloat(), pressed = false)
            snapshotFlow { abs(dragAnimation.value - committed) }.first { it < .003f }
            scrubbing = false
            settling = false
        }
        LaunchedEffect(dragAnimation, selectedIndex) {
            val safeIndex = selectedIndex.fastCoerceIn(0, lastIndex)
            if (!dragAnimation.isGestureActive) {
                dragAnimation.animateToValue(safeIndex.toFloat(), pressed = false)
            }
        }
        val positionReader: () -> Float = remember(dragAnimation) { { dragAnimation.value } }
        val scrubActive = scrubbing && enabled
        DisposableEffect(positionReader, scrubActive) {
            if (scrubActive) {
                currentOnScrub(positionReader)
            }
            onDispose {
                if (scrubActive) {
                    currentOnScrub(null)
                }
            }
        }

        SelectorTrack(modifier = Modifier.matchParentSize())
        SelectorMirror(
            labels = labels, iconOnly = iconOnly, dimmed = dimmed,
            icons = icons,
            dragAnimation = dragAnimation,
            segmentWidthPx = segmentWidthPx,
            containerBackdrop = containerBackdrop,
            modifier = Modifier.matchParentSize()
        )
        SelectorLabels(
            labels = labels, iconOnly = iconOnly, dimmed = dimmed, enabled = enabled, targets = targets,
            icons = icons,
            isSelected = { index -> index == selectedIndex },
            onItemClick = { index ->
                currentOnSelect(index)
            },
            // Exclude the lens from the original labels. Only the refracted copy
            // should be visible through clear glass, even on a transparent track.
            modifier = Modifier.matchParentSize().drawWithCache {
                val path = androidx.compose.ui.graphics.Path()
                onDrawWithContent {
                    if (!hasSelection && !scrubActive) {
                        drawContent()
                    } else {
                        val index = if (rtl) lastIndex - dragAnimation.value else dragAnimation.value
                        val w = segmentWidthPx * indicatorScaleX(dragAnimation)
                        val h = size.height * indicatorScaleY(dragAnimation)
                        val left = (index + .5f) * segmentWidthPx - w / 2
                        val top = (size.height - h) / 2
                        path.reset()
                        path.addRoundRect(androidx.compose.ui.geometry.RoundRect(
                            androidx.compose.ui.geometry.Rect(left, top, left + w, top + h),
                            CornerRadius(minOf(w, h) / 2)))
                        clipPath(path, androidx.compose.ui.graphics.ClipOp.Difference) {
                            this@onDrawWithContent.drawContent()
                        }
                    }
                }
            }
        )
        if (hasSelection || scrubActive) Box(
            modifier = Modifier
                .width(segmentWidth)
                .fillMaxHeight()
                .graphicsLayer { translationX = dragAnimation.value * segmentWidthPx * (if (rtl) -1f else 1f) }
                .drawBackdrop(
                    backdrop = indicatorBackdrop,
                    shape = { androidx.compose.foundation.shape.CircleShape },
                    effects = {
                        if (useLens && dragAnimation.pressProgress > .001f) {
                            val strength = dragAnimation.pressProgress
                            lens(
                                SELECTOR_LENS_HEIGHT.toPx() * strength,
                                SELECTOR_LENS_AMOUNT.toPx() * strength,
                                chromaticAberration = true
                            )
                        }
                    },
                    highlight = {
                        Highlight.Default.copy(alpha = dragAnimation.pressProgress)
                    },
                    innerShadow = {
                        val progress = dragAnimation.pressProgress
                        InnerShadow(radius = SELECTOR_INNER_SHADOW * progress, alpha = progress)
                    },
                    layerBlock = {
                        scaleX = indicatorScaleX(dragAnimation)
                        scaleY = indicatorScaleY(dragAnimation)
                    },
                )
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .then(if (enabled) dragAnimation.modifier else Modifier)
        )
    }
}

@Composable
private fun SelectorTrack(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val darkFraction = if (MaterialTheme.colorScheme.primary == Color.White) 1f else 0f
    Box(
        modifier = modifier
            .background(
                color = colors.onSurface.copy(
                    alpha = lerp(TRACK_ALPHA, DARK_TRACK_ALPHA, darkFraction)
                ),
                shape = androidx.compose.foundation.shape.CircleShape
            )
    )
}

@Composable
private fun SelectorMirror(
    iconOnly: Boolean, dimmed: Set<Int>,
    labels: List<String>,
    icons: List<Painter>,
    dragAnimation: DampedDragAnimation,
    segmentWidthPx: Float,
    containerBackdrop: LayerBackdrop,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val darkFraction = if (MaterialTheme.colorScheme.primary == Color.White) 1f else 0f
    val trackAlpha = lerp(TRACK_ALPHA, DARK_TRACK_ALPHA, darkFraction)
    val trackColor = colors.onSurface
    val tintColor = colors.primary
    val solid by remember(dragAnimation) { derivedStateOf { pillFillAlpha(dragAnimation.pressProgress) > .5f } }
    val contentColor = if (solid) colors.onPrimary else colors.onSurface
    Box(
        modifier = modifier
            .clearAndSetSemantics {}
            .alpha(0f)
            .layerBackdrop(containerBackdrop)
            .drawBehind {
                val tintAlpha = pillFillAlpha(dragAnimation.pressProgress)
                if (tintAlpha > 0f) {
                    drawRoundRect(
                        color = trackColor.copy(alpha = trackAlpha * tintAlpha),
                        cornerRadius = CornerRadius(size.height / 2f)
                    )
                    val left = (if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) labels.lastIndex - dragAnimation.value else dragAnimation.value) * segmentWidthPx
                    scale(
                        scaleX = indicatorScaleX(dragAnimation),
                        scaleY = indicatorScaleY(dragAnimation),
                        pivot = Offset(left + segmentWidthPx / 2f, size.height / 2f)
                    ) {
                        drawRoundRect(
                            color = tintColor.copy(alpha = tintAlpha),
                            topLeft = Offset(left, 0f),
                            size = Size(segmentWidthPx, size.height),
                            cornerRadius = CornerRadius(size.height / 2f)
                        )
                    }
                }
            }
    ) {
        SelectorRow(
            labels = labels, iconOnly = iconOnly, dimmed = dimmed,
            icons = icons,
            color = contentColor,
            itemModifier = {
                Modifier.graphicsLayer {
                    val magnify = lerp(1f, SELECTOR_CONTENT_PRESS_SCALE, dragAnimation.pressProgress)
                    scaleX = magnify
                    scaleY = magnify
                }
            }
        )
    }
}

@Composable
private fun SelectorLabels(
    iconOnly: Boolean, dimmed: Set<Int>, targets: Map<Int, String>, enabled: Boolean,
    labels: List<String>,
    icons: List<Painter>,
    isSelected: (Int) -> Boolean,
    onItemClick: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    SelectorRow(
        labels = labels, iconOnly = iconOnly, dimmed = dimmed,
        icons = icons,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.selectableGroup(),
        itemModifier = { index ->
            Modifier.tutorialTarget(targets[index]).semantics(mergeDescendants = true) {
                if (iconOnly) contentDescription = labels[index]
                role = Role.Tab
                selected = isSelected(index)
                if (!enabled) disabled() else onClick {
                    onItemClick(index)
                    true
                }
            }
        }
    )
}

@Composable
private fun SelectorRow(
    iconOnly: Boolean, dimmed: Set<Int>,
    labels: List<String>,
    icons: List<Painter>,
    color: Color,
    modifier: Modifier = Modifier,
    itemModifier: (Int) -> Modifier = { Modifier }
) {
    Row(modifier = modifier.fillMaxSize()) {
        labels.forEachIndexed { index, label ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .then(itemModifier(index)).alpha(if (index in dimmed) .68f else 1f),
                contentAlignment = Alignment.Center
            ) {
                if (iconOnly && index in icons.indices) {
                    Icon(icons[index], null, Modifier.size(24.dp), tint = color)
                } else SelectorLabel(
                    label = label,
                    icon = icons.getOrNull(index),
                    color = color
                )
            }
        }
    }
}

@Composable
private fun SelectorLabel(
    label: String,
    icon: Painter?,
    color: Color,
    modifier: Modifier = Modifier
) {
    if (icon == null) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1, autoSize = TextAutoSize.StepBased(9.sp, 14.sp),
            color = color,
            modifier = modifier.padding(horizontal = 3.dp)
        )
        return
    }
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(
            painter = icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1, autoSize = TextAutoSize.StepBased(9.sp, 14.sp),
            color = color
        )
    }
}

private fun indicatorScaleX(animation: DampedDragAnimation): Float {
    val velocity = animation.velocity / SELECTOR_VELOCITY_SCALE
    val squish = (velocity * 0.75f).fastCoerceIn(-SELECTOR_SQUISH, SELECTOR_SQUISH)
    return animation.scaleX / (1f - squish)
}

private fun indicatorScaleY(animation: DampedDragAnimation): Float {
    val velocity = animation.velocity / SELECTOR_VELOCITY_SCALE
    val squish = (velocity * 0.25f).fastCoerceIn(-SELECTOR_SQUISH, SELECTOR_SQUISH)
    return animation.scaleY * (1f - squish)
}

private const val TRACK_ALPHA = 0.06f
private const val DARK_TRACK_ALPHA = 0.11f
private const val SELECTOR_PRESSED_SCALE = 78f / 56f
private const val SELECTOR_CONTENT_PRESS_SCALE = 1.12f
private const val SELECTOR_VELOCITY_SCALE = 10f
private const val SELECTOR_SQUISH = 0.2f
private val SELECTOR_HEIGHT = 48.dp
private val SELECTOR_WITH_ICONS_HEIGHT = 52.dp
private val SELECTOR_LENS_HEIGHT = 10.dp
private val SELECTOR_LENS_AMOUNT = 14.dp
private val SELECTOR_INNER_SHADOW = 8.dp

private val supportsRefraction = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

// Only page selectors need a live panel. A value selector (codec, rate, etc.)
// keeps its preview in the lens and commits through onSelect on release.
internal class PanelScrub {
    var reader by mutableStateOf<(() -> Float)?>(null)
    fun bind(position: (() -> Float)?) { reader = position }
    fun nearest(selected: Int, count: Int): Int =
        reader?.invoke()?.fastRoundToInt()?.coerceIn(0, count - 1) ?: selected
}

@Composable
internal fun ScrubPages(
    scrub: PanelScrub,
    selected: Int,
    count: Int,
    modifier: Modifier,
    content: @Composable (Int) -> Unit,
) {
    val read = scrub.reader
    val direction = if (androidx.compose.ui.platform.LocalLayoutDirection.current ==
        androidx.compose.ui.unit.LayoutDirection.Rtl) -1f else 1f
    val range by remember(read, selected, count) {
        derivedStateOf {
            val p = read?.invoke()?.coerceIn(0f, count - 1f) ?: selected.toFloat()
            p.toInt()..kotlin.math.ceil(p).toInt()
        }
    }
    Box(modifier.clipToBounds(), propagateMinConstraints = true) {
        for (page in range) key(page) {
            Box(Modifier.fillMaxWidth().graphicsLayer {
                val distance = page - (read?.invoke() ?: selected.toFloat())
                translationX = direction * size.width * distance
                scaleX = 1f - abs(distance) * .035f
                scaleY = scaleX
            }.then(if (read != null) Modifier.clearAndSetSemantics {} else Modifier),
                propagateMinConstraints = true) { content(page) }
        }
    }
}
