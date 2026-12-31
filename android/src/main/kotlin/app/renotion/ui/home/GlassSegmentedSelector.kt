// Adapted from Agent Bayu f3c5697a
package app.renotion.ui.home

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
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
    BoxWithConstraints(
        modifier = modifier
            .widthIn(max = (labels.size * 240).dp)
            .fillMaxWidth()
            .height(if (icons.isEmpty() || iconOnly) SELECTOR_HEIGHT else SELECTOR_WITH_ICONS_HEIGHT)
            .alpha(if (enabled) 1f else .4f)
    ) {
        val segmentWidth = maxWidth / labels.size
        val segmentWidthPx = (constraints.maxWidth.toFloat() / labels.size).coerceAtLeast(1f)
        val dragAnimation = remember(animationScope, segmentWidthPx, lastIndex, rtl) {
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
                onDragStarted = { dragPosition ->
                    travel = 0f
                    scrubbing = false
                    downIndex = selectorIndex(dragPosition.x, segmentWidthPx, lastIndex + 1, rtl)
                    dragAnchor = value
                    dragDistance = 0f
                },
                onDragStopped = {
                    scrubbing = false
                    val selected = selectorStop(committed, downIndex, dragAnchor + dragDistance / segmentWidthPx,
                        travel >= touchSlop, false, lastIndex)
                    currentOnSelect(selected)
                    // Keep an unavailable or confirmation-gated option unselected.
                    animateToValue(committed.toFloat(), pressed = false)
                },
                onDrag = { _, dragAmount ->
                    travel += abs(dragAmount.x)
                    dragDistance += if (rtl) -dragAmount.x else dragAmount.x
                    if (!scrubbing && travel >= touchSlop) {
                        scrubbing = true
                    }
                    val target = (dragAnchor + dragDistance / segmentWidthPx)
                        .fastCoerceIn(0f, lastIndex.toFloat())
                    updateValue(target)
                },
                onDragCanceled = {
                    scrubbing = false
                    animateToValue(selectorStop(committed, downIndex, targetValue, false, true, lastIndex).toFloat(), pressed = false)
                }
            )
        }
        LaunchedEffect(dragAnimation, selectedIndex) {
            val safeIndex = selectedIndex.fastCoerceIn(0, lastIndex)
            if (!dragAnimation.isGestureActive) {
                dragAnimation.animateToValue(safeIndex.toFloat(), pressed = false)
            }
        }
        val positionReader: () -> Float = remember(dragAnimation) { { dragAnimation.value } }
        val scrubActive = scrubbing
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
            modifier = Modifier.matchParentSize()
        )
        if (hasSelection) Box(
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
                    onDrawSurface = {
                        drawRect(
                            Color.Black.copy(alpha = SELECTOR_PRESSED_SHADE_ALPHA * dragAnimation.pressProgress)
                        )
                    }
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
            .border(
                width = 1.dp,
                color = colors.onSurface.copy(
                    alpha = lerp(BORDER_ALPHA, DARK_BORDER_ALPHA, darkFraction)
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
    val surfaceColor = colors.surface
    val trackAlpha = lerp(TRACK_ALPHA, DARK_TRACK_ALPHA, darkFraction)
    val rimAlpha = lerp(BORDER_ALPHA, DARK_BORDER_ALPHA, darkFraction)
    val rimColor = colors.onSurface
    val trackColor = colors.onSurface
    val tintColor = colors.primary
    val flip = ((dragAnimation.pressProgress - CONTENT_FLIP_START) / CONTENT_FLIP_SPAN)
        .fastCoerceIn(0f, 1f)
    val contentColor = lerp(colors.onPrimary, colors.primary, flip)
    Box(
        modifier = modifier
            .clearAndSetSemantics {}
            .alpha(0f)
            .layerBackdrop(containerBackdrop)
            .drawBehind {
                val overflow = MIRROR_OVERFLOW.toPx()
                drawRect(
                    color = surfaceColor,
                    topLeft = Offset(-overflow, -overflow),
                    size = Size(size.width + overflow * 2f, size.height + overflow * 2f)
                )
                val press = dragAnimation.pressProgress
                drawRoundRect(
                    color = trackColor.copy(alpha = trackAlpha),
                    cornerRadius = CornerRadius(size.height / 2f)
                )
                val rimWidth = MIRROR_RIM_WIDTH.toPx()
                drawRoundRect(
                    color = rimColor.copy(alpha = lerp(rimAlpha, MIRROR_RIM_PRESSED_ALPHA, press)),
                    topLeft = Offset(rimWidth / 2f, rimWidth / 2f),
                    size = Size(size.width - rimWidth, size.height - rimWidth),
                    cornerRadius = CornerRadius((size.height - rimWidth) / 2f),
                    style = Stroke(width = rimWidth)
                )
                val tintAlpha = lerp(SELECTOR_TINT_ALPHA, 0f, press)
                if (tintAlpha > 0f) {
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
                    .then(itemModifier(index)).alpha(if (index in dimmed) .45f else 1f),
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
private const val BORDER_ALPHA = 0f
private const val DARK_BORDER_ALPHA = 0f
private const val SELECTOR_TINT_ALPHA = 1f
private const val SELECTOR_PRESSED_SHADE_ALPHA = 0.03f
private const val MIRROR_RIM_PRESSED_ALPHA = 0.3f
private const val SELECTOR_PRESSED_SCALE = 78f / 56f
private const val SELECTOR_CONTENT_PRESS_SCALE = 1.12f
private const val SELECTOR_VELOCITY_SCALE = 10f
private const val SELECTOR_SQUISH = 0.2f
private const val CONTENT_FLIP_START = 0.2f
private const val CONTENT_FLIP_SPAN = 0.5f
private val SELECTOR_HEIGHT = 48.dp
private val SELECTOR_WITH_ICONS_HEIGHT = 52.dp
private val SELECTOR_LENS_HEIGHT = 10.dp
private val SELECTOR_LENS_AMOUNT = 14.dp
private val MIRROR_RIM_WIDTH = 1.5.dp
private val SELECTOR_INNER_SHADOW = 8.dp
private val MIRROR_OVERFLOW = 24.dp

private val supportsRefraction = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
