package app.renotion.ui.home

import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.renotion.R
import app.renotion.ui.HoldName
import app.renotion.ui.theme.Am
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

internal enum class HomeNavigation { BottomVertical, BottomHorizontal, Rail }

internal fun homeNavigation(width: Dp, height: Dp): HomeNavigation = when {
    width >= 840.dp && height >= 480.dp -> HomeNavigation.Rail
    width >= 600.dp -> HomeNavigation.BottomHorizontal
    else -> HomeNavigation.BottomVertical
}

private data class Destination(val label: Int, val icon: Int, val selectedIcon: Int)

private val destinations = listOf(
    Destination(R.string.home_tab_projects, R.drawable.symbol_folder, R.drawable.symbol_folder_selected),
    Destination(R.string.home_tab_templates, R.drawable.symbol_dashboard, R.drawable.symbol_dashboard_selected),
    Destination(R.string.home_tab_tools, R.drawable.symbol_build, R.drawable.symbol_build_selected),
)

internal fun homeNavTarget(bounds: List<Rect?>, position: Offset): Int? =
    bounds.indexOfFirst { it?.contains(position) == true }.takeIf { it >= 0 }

@Composable
internal fun NewProjectAction(onNew: () -> Unit, modifier: Modifier = Modifier, expanded: Boolean = false) {
    val label = stringResource(R.string.home_new_project)
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    if (expanded) {
        ExtendedFloatingActionButton(
            text = { Text(label) },
            icon = { Icon(painterResource(R.drawable.symbol_add), null) },
            onClick = onNew,
            modifier = modifier,
            shape = shape,
            containerColor = colors.primary,
            contentColor = colors.onPrimary,
        )
    } else {
        FloatingActionButton(onClick = onNew, modifier = modifier, shape = shape,
            containerColor = colors.primary, contentColor = colors.onPrimary,
        ) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.symbol_add), label)
                HoldName(label)
            }
        }
    }
}

internal val homeDestinationCount get() = if (app.renotion.platform.PlatformFeatures.tools) destinations.size else 2
internal val HomeNavHeight = 64.dp
internal val HomeNavBottomGap = 8.dp

internal fun homeDragPosition(position: Float, distance: Float, slotWidth: Float, rtl: Boolean, last: Int): Float =
    (position + if (rtl) -distance / slotWidth else distance / slotWidth).coerceIn(0f, last.toFloat())

internal suspend fun PagerState.settleHomePage(page: Int) {
    animateScrollToPage(page.coerceIn(0, pageCount - 1), animationSpec = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
    ))
}

internal fun Modifier.recordHomeBackdrop(layer: GraphicsLayer?): Modifier =
    if (layer == null) this else drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
    }

@Composable
internal fun rememberHomeBackdrop(enabled: Boolean): GraphicsLayer? =
    if (enabled && Build.VERSION.SDK_INT >= 31 && LocalView.current.isHardwareAccelerated) rememberGraphicsLayer() else null

@Composable
internal fun HomeBottomNavigation(
    pager: PagerState,
    onPage: (Int) -> Unit,
    vibrate: Boolean,
    scope: CoroutineScope,
    backdrop: GraphicsLayer?,
    backdropOrigin: () -> Offset,
    modifier: Modifier = Modifier,
) {
    val entries = destinations.take(pager.pageCount)
    val colors = MaterialTheme.colorScheme
    val light = Am.homeIsLight
    val glassTint = lerp(colors.surfaceContainerHigh, colors.primaryContainer, if (light) 0.14f else 0.22f)
    val outline = lerp(colors.outlineVariant, colors.primary, if (light) 0.16f else 0.24f)
    val innerTint = lerp(colors.secondaryContainer, colors.primaryContainer, 0.60f)
    val innerRim = lerp(colors.outline, colors.primary, 0.55f)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val haptics = LocalHapticFeedback.current
    val feedback by rememberUpdatedState(vibrate)
    val frosted = if (backdrop != null) rememberGraphicsLayer() else null
    var origin by remember { mutableStateOf(Offset.Unspecified) }
    Row(
        modifier.heightIn(min = HomeNavHeight)
            .onGloballyPositioned { origin = it.positionInRoot() }
            .shadow(5.dp, CircleShape, clip = false).clip(CircleShape)
            .drawWithCache {
                val blurRadius = 13.dp.toPx()
                val overscan = 24.dp.roundToPx()
                val sampleSize = IntSize(size.width.roundToInt() + overscan * 2, size.height.roundToInt() + overscan * 2)
                val blur = if (frosted != null) BlurEffect(blurRadius, blurRadius, TileMode.Clamp) else null
                val sheen = Brush.verticalGradient(listOf(
                    Color.White.copy(alpha = if (light) 0.36f else 0.14f),
                    Color.Transparent,
                    Color.Black.copy(alpha = if (light) 0.02f else 0.13f),
                ))
                onDrawBehind {
                    val behind = backdropOrigin()
                    val sampled = if (backdrop != null && frosted != null && origin != Offset.Unspecified &&
                        behind != Offset.Unspecified && backdrop.size != IntSize.Zero
                    ) {
                        val offset = origin - behind
                        frosted.record(size = sampleSize) {
                            translate(overscan - offset.x, overscan - offset.y) { drawLayer(backdrop) }
                        }
                        frosted.renderEffect = blur
                        translate(-overscan.toFloat(), -overscan.toFloat()) { drawLayer(frosted) }
                        true
                    } else false
                    drawRect(glassTint.copy(alpha = if (sampled) 0.72f else 0.98f))
                    drawRect(sheen)
                    val rim = 1.dp.toPx()
                    drawRoundRect(outline.copy(alpha = 0.82f), topLeft = Offset(rim / 2, rim / 2),
                        size = Size(size.width - rim, size.height - rim), cornerRadius = CornerRadius(size.height / 2), style = Stroke(rim))
                    val inset = 5.dp.toPx()
                    val step = (size.width - 2 * inset) / entries.size
                    val progress = (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, entries.lastIndex.toFloat())
                    val visual = if (rtl) entries.lastIndex - progress else progress
                    val pill = Size((step - 4.dp.toPx()).coerceAtLeast(1f), size.height - 2 * inset)
                    val place = Offset(inset + step * visual + (step - pill.width) / 2, inset)
                    val round = CornerRadius(pill.height / 2)
                    drawRoundRect(innerTint, topLeft = place, size = pill, cornerRadius = round)
                    drawRoundRect(innerRim, topLeft = place, size = pill, cornerRadius = round, style = Stroke(1.2.dp.toPx()))
                }
            }
            .pointerInput(pager, rtl, haptics) {
                var updates: Channel<Float>? = null
                var position = 0f
                var last = 0
                var finishDrag: ((Boolean) -> Unit)? = null
                try {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            val start = pager.settledPage
                            position = pager.currentPage + pager.currentPageOffsetFraction
                            last = position.roundToInt()
                            val positions = Channel<Float>(Channel.CONFLATED)
                            updates = positions
                            var destination = start
                            finishDrag = { cancelled ->
                                destination = if (cancelled) start else position.roundToInt()
                                positions.close()
                                updates = null
                            }
                            scope.launch {
                                with(pager) {
                                    scroll(MutatePriority.UserInput) {
                                        for (offset in positions) {
                                            val closest = offset.roundToInt()
                                            updateCurrentPage(closest, offset - closest)
                                        }
                                    }
                                }
                                pager.settleHomePage(destination)
                            }
                        },
                        onDragEnd = { finishDrag?.invoke(false); finishDrag = null },
                        onDragCancel = { finishDrag?.invoke(true); finishDrag = null },
                        onHorizontalDrag = { change, delta ->
                            change.consume()
                            val slot = ((size.width - 10.dp.toPx()) / entries.size).coerceAtLeast(1f)
                            position = homeDragPosition(position, delta, slot, rtl, entries.lastIndex)
                            updates?.trySend(position)
                            val target = position.roundToInt()
                            if (target != last && feedback) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            last = target
                        },
                    )
                } finally {
                    finishDrag?.invoke(true)
                }
            }
            .padding(horizontal = 5.dp)
            .selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        entries.forEachIndexed { index, destination ->
            val selected = pager.settledPage == index
            val underPill = pager.currentPage == index
            val tint = if (underPill) colors.onPrimaryContainer else colors.onSurface
            Column(
                Modifier.weight(1f).heightIn(min = HomeNavHeight).clip(CircleShape)
                    .selectable(selected, role = Role.Tab) { onPage(index) }
                    .padding(horizontal = 3.dp, vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            ) {
                Icon(painterResource(if (underPill) destination.selectedIcon else destination.icon), null, Modifier.size(22.dp), tint = tint)
                Text(stringResource(destination.label), color = tint, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun HomeNavigationRail(
    page: Int,
    onPage: (Int) -> Unit,
    vibrate: Boolean,
    modifier: Modifier = Modifier,
) {
    val entries = destinations.take(homeDestinationCount)
    val bounds = remember(entries.size) { MutableList<Rect?>(entries.size) { null } }
    val origin = remember { arrayOf(Offset.Zero) }
    val haptics = LocalHapticFeedback.current
    val currentPage by rememberUpdatedState(page)
    val navigate by rememberUpdatedState(onPage)
    val feedback by rememberUpdatedState(vibrate)
    val drag = modifier.onGloballyPositioned { origin[0] = it.positionInRoot() }.pointerInput(haptics) {
        var last = currentPage
        fun pick(position: Offset) {
            val target = homeNavTarget(bounds, origin[0] + position) ?: return
            if (target == last) return
            last = target
            navigate(target)
            if (feedback) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
        detectDragGesturesAfterLongPress(
            onDragStart = {
                last = currentPage
                if (feedback) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                pick(it)
            },
            onDrag = { change, _ -> pick(change.position) },
        )
    }
    WideNavigationRail(modifier = drag) {
        entries.forEachIndexed { index, destination ->
            val selected = index == page
            WideNavigationRailItem(
                selected, { onPage(index) },
                icon = { Icon(painterResource(if (selected) destination.selectedIcon else destination.icon), null, Modifier.size(24.dp)) },
                label = { Text(stringResource(destination.label), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                railExpanded = false, modifier = Modifier.onGloballyPositioned { bounds[index] = it.boundsInRoot() },
            )
        }
    }
}
