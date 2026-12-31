package app.renotion.ui.home

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlin.math.abs
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    Destination(R.string.settings, R.drawable.symbol_settings, R.drawable.symbol_settings),
)

internal fun homeNavTarget(bounds: List<Rect?>, position: Offset): Int? =
    bounds.indexOfFirst { it?.contains(position) == true }.takeIf { it >= 0 }

@Composable
internal fun HomeFloatingAction(
    action: HomeAction, onClick: () -> Unit, modifier: Modifier = Modifier, expanded: Boolean = false,
) {
    if (action == HomeAction.None) return
    val customize = action == HomeAction.Customize
    val label = stringResource(if (customize) R.string.tools_customize else R.string.home_new_project)
    val glyph: @Composable (String?) -> Unit = { description ->
        if (customize) Icon(app.renotion.ui.editor.DrawingIcons.Tune, description)
        else Icon(painterResource(R.drawable.symbol_add), description)
    }
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    if (expanded) {
        ExtendedFloatingActionButton(
            text = { Text(label) },
            icon = { glyph(null) },
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            containerColor = colors.primary,
            contentColor = colors.onPrimary,
        )
    } else {
        FloatingActionButton(onClick = onClick, modifier = modifier, shape = shape,
            containerColor = colors.primary, contentColor = colors.onPrimary,
        ) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                glyph(label)
                HoldName(label)
            }
        }
    }
}

internal val homeDestinationCount get() = destinations.size
internal val settingsDestination get() = destinations.lastIndex

internal enum class HomeAction { Create, Customize, None }

internal fun homeAction(page: Int) = when (page) {
    0, 1 -> HomeAction.Create
    2 -> HomeAction.Customize
    else -> HomeAction.None
}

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
    val glassTint = if (light) Color(0xFFFFFFFF) else Color(0xFF303030)
    val innerTint = colors.primary.copy(alpha = 1f)
    var pull by remember { mutableFloatStateOf(0f) }
    val resistance = remember { androidx.compose.animation.core.Animatable(0f) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val haptics = LocalHapticFeedback.current
    val feedback by rememberUpdatedState(vibrate)
    var pressed by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(0f) }
    val press by animateFloatAsState(if (pressed) 1f else 0f, spring(1f, 1000f), label = "lens")
    val bounce by animateFloatAsState(if (pressed) 1f else 0f, spring(.65f, 250f), label = "lift")
    val stretchVelocity by animateFloatAsState(speed, spring(.5f, 300f), label = "stretch")
    val lensLayer = rememberGraphicsLayer()
    val lens = if (android.os.Build.VERSION.SDK_INT >= 33 && backdrop != null)
        remember { runCatching { PillLens() }.getOrNull() } else null
    fun bounds(width: Float, height: Float, inset: Float): Rect {
        val progress = pager.currentPage + pager.currentPageOffsetFraction
        return pillBounds(width, height, inset, entries.size, progress, rtl, pull + resistance.value, bounce, stretchVelocity)
    }
    Row(
        modifier.heightIn(min = HomeNavHeight)
            .shadow(5.dp, CircleShape, clip = false).clip(CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(false, PointerEventPass.Initial)
                    pressed = bounds(size.width.toFloat(), size.height.toFloat(), 5.dp.toPx()).contains(down.position)
                    try {
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Final)
                        } while (event.changes.any { it.pressed })
                    } finally {
                        pressed = false
                        speed = 0f
                    }
                }
            }
            .drawWithCache {
                onDrawWithContent {
                    if (press <= .001f || lens == null || android.os.Build.VERSION.SDK_INT < 33) {
                        drawContent()
                    } else {
                        val area = bounds(size.width, size.height, 5.dp.toPx())
                        lensLayer.record { this@onDrawWithContent.drawContent() }
                        lensLayer.renderEffect = lens.effect(area, press, density)
                        drawLayer(lensLayer)
                    }
                }
            }
            .glassBackdrop(backdrop, backdropOrigin, glassTint, 0.55f, blurRadius = 19.dp)
            .drawWithCache {
                onDrawBehind {
                    val area = bounds(size.width, size.height, 5.dp.toPx())
                    val round = CornerRadius(area.height / 2f)
                    drawRoundRect(innerTint, area.topLeft, area.size, round, alpha = 1f - .89f * press)
                    if (press > 0f) drawRoundRect(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            listOf(Color.White.copy(alpha = .26f), Color.Transparent, Color.Black.copy(alpha = .08f)),
                            area.top, area.bottom),
                        area.topLeft, area.size, round, alpha = press)
                }
            }
            .pointerInput(pager, rtl, haptics) {
                var updates: Channel<Float>? = null
                val velocity = VelocityTracker()
                var lastMove = 0L
                var excess = 0f
                var position = 0f
                var last = 0
                var finishDrag: ((Boolean) -> Unit)? = null
                try {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            pressed = true
                            velocity.resetTracking()
                            lastMove = 0L
                            excess = 0f
                            val start = pager.settledPage
                            position = pager.currentPage + pager.currentPageOffsetFraction
                            last = position.roundToInt()
                            val positions = Channel<Float>(Channel.CONFLATED)
                            updates = positions
                            var destination = start
                            finishDrag = { cancelled ->
                                val slot = ((size.width - 10.dp.toPx()) / entries.size).coerceAtLeast(1f)
                                val speed = if (lastMove == 0L || System.nanoTime() - lastMove > 90_000_000L) 0f
                                    else velocity.calculateVelocity().x / slot * (if (rtl) -1f else 1f)
                                destination = if (cancelled) start else homeReleasePage(position, speed, entries.lastIndex)
                                val release = pull
                                pull = 0f
                                scope.launch {
                                    resistance.snapTo(release)
                                    resistance.animateTo(0f, spring(dampingRatio = 1f, stiffness = 420f))
                                }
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
                            velocity.addPosition(change.uptimeMillis, change.position)
                            speed = (abs(delta) / slot * 6f).coerceAtMost(1f)
                            lastMove = System.nanoTime()
                            val raw = position + (if (rtl) -delta else delta) / slot
                            position = homeDragPosition(position, delta, slot, rtl, entries.lastIndex)
                            excess = if (raw == position) 0f else excess + raw - position
                            pull = (if (rtl) -1f else 1f) * 0.12f * excess / (0.25f + abs(excess))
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
            val strength = (1f - abs(pager.currentPage + pager.currentPageOffsetFraction - index)).coerceIn(0f, 1f)
            val tint = if (pager.currentPage == index && press < .5f) colors.onPrimary else colors.onSurface
            Column(
                Modifier.weight(1f).heightIn(min = HomeNavHeight).clip(CircleShape)
                    .selectable(selected, role = Role.Tab) { onPage(index) }
                    .padding(horizontal = 3.dp, vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            ) {
                val zoom = Modifier.size(22.dp).graphicsLayer {
                    scaleX = 1f + .2f * strength * bounce
                    scaleY = scaleX
                }
                if (destination.icon == destination.selectedIcon) {
                    Icon(painterResource(destination.icon), null, zoom, tint = tint)
                } else Box(zoom) {
                    Icon(painterResource(destination.icon), null, Modifier.size(22.dp), tint = tint.copy(alpha = 1f - strength))
                    Icon(painterResource(destination.selectedIcon), null, Modifier.size(22.dp), tint = tint.copy(alpha = strength))
                }
                Text(stringResource(destination.label), color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium,
                    autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(10.sp, 12.sp))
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

internal fun homeReleasePage(position: Float, velocity: Float, last: Int): Int =
    (position + (velocity * 0.095f).coerceIn(-0.42f, 0.42f)).roundToInt().coerceIn(0, last)

internal fun pillBounds(
    width: Float, height: Float, inset: Float, count: Int, progress: Float, rtl: Boolean,
    pull: Float, lift: Float, speed: Float,
): Rect {
    val step = ((width - 2 * inset) / count).coerceAtLeast(1f)
    val position = progress.coerceIn(0f, count - 1f)
    val visual = if (rtl) count - 1f - position else position
    val stretch = abs(position - position.roundToInt()) * .22f + abs(pull) + speed.coerceIn(0f, 1f) * .18f
    val w = (step * (1f + stretch + lift * .08f) - inset * .8f).coerceIn(1f, width.coerceAtLeast(1f))
    val h = ((height - 2 * inset + inset * lift) / (1f + stretch * .55f)).coerceAtLeast(1f)
    val x = (inset + step * (visual + .5f + pull * .42f) - w / 2).coerceIn(0f, (width - w).coerceAtLeast(0f))
    return Rect(Offset(x, (height - h) / 2), Size(w, h))
}

@androidx.annotation.RequiresApi(33)
internal class PillLens {
    private val shader = android.graphics.RuntimeShader("""
        uniform shader content;
        uniform float4 capsule;
        uniform float pressure;
        uniform float dp;
        uniform float2 optics;
        half4 main(float2 p) {
            float2 q = p - capsule.xy;
            float r = min(capsule.z, capsule.w);
            float span = capsule.z - r;
            q.x -= clamp(q.x, -span, span);
            float depth = r - length(q);
            if (depth <= 0.0) return content.eval(p);
            float edge = 1.0 - smoothstep(0.0, optics.x * dp, depth);
            float2 offset = q / max(1.0, r) * (optics.y * dp * pressure * edge);
            half4 pixel = content.eval(p - offset);
            pixel.r = content.eval(p - offset * 1.04).r;
            pixel.b = content.eval(p - offset * 0.96).b;
            float shade = 1.0 - smoothstep(0.0, 8.0 * dp, depth);
            float reflection = (-q.y / max(r, 1.0) * 0.16 - 0.03) * shade;
            return mix(content.eval(p), half4(clamp(pixel.rgb + half3(reflection), 0.0, 1.0), pixel.a),
                half(pressure * smoothstep(0.0, dp, depth)));
        }
    """)
    fun effect(rect: Rect, pressure: Float, density: Float, edge: Float = 10f, bend: Float = 14f): androidx.compose.ui.graphics.RenderEffect {
        shader.setFloatUniform("capsule", rect.center.x, rect.center.y, rect.width / 2, rect.height / 2)
        shader.setFloatUniform("pressure", pressure.coerceIn(0f, 1f))
        shader.setFloatUniform("dp", density)
        shader.setFloatUniform("optics", edge, bend)
        return android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
    }
}
