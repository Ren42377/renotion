package app.renotion.ui.theme

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import app.renotion.globalState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

object Motion {
    const val FastMs = 150
    const val EnterMs = 210
    const val ExitMs = 150

    val EaseOut = CubicBezierEasing(0f, 0f, 0.2f, 1f)
    val EaseIn = CubicBezierEasing(0.4f, 0f, 1f, 1f)

    fun <T> enter() = tween<T>(EnterMs, easing = EaseOut)
    fun <T> exit() = tween<T>(ExitMs, easing = EaseIn)
    fun <T> fast() = tween<T>(FastMs, easing = EaseOut)

    fun press(pressed: Boolean) = androidx.compose.animation.core.spring<Float>(
        dampingRatio = if (pressed) 1f else 0.88f,
        stiffness = if (pressed) 1000f else 560f,
        visibilityThreshold = 0.001f,
    )
}

@Composable
fun animatedColor(target: Color): Color = animateColorAsState(target, Motion.fast(), label = "tint").value

@Composable
fun Modifier.animatedBackground(color: Color): Modifier {
    val c = animateColorAsState(color, Motion.enter(), label = "background")
    return drawBehind { drawRect(c.value) }
}

@Composable
fun Modifier.fadeBackground(on: Boolean, color: Color): Modifier {
    val a = animateFloatAsState(if (on) 1f else 0f, Motion.fast(), label = "highlight")
    return drawBehind { drawRect(color, alpha = a.value) }
}

@Composable
fun Modifier.enterFade(rise: Dp = 0.dp, delayMs: Int = 0, skip: Boolean = false): Modifier {
    if (skip) return this
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(Motion.EnterMs, delayMs, Motion.EaseOut)) }
    val risePx = with(LocalDensity.current) { rise.toPx() }
    return graphicsLayer {
        alpha = p.value
        translationY = (1f - p.value) * risePx
    }
}

@Composable
fun Modifier.enterOnce(seen: MutableSet<Any>, id: Any, index: Int = 0): Modifier {
    val first = remember { seen.add(id) }
    return if (first) enterFade(10.dp, minOf(index, 6) * 30) else this
}

object Scrims {
    var closes by globalState { androidx.compose.runtime.mutableStateOf(true) }
}

@Composable
fun Modifier.scrimClose(onClose: (() -> Unit)?): Modifier {
    val close by androidx.compose.runtime.rememberUpdatedState(onClose)
    return pointerInput(Unit) { detectTapGestures(onLongPress = {}) { if (Scrims.closes) close?.invoke() } }
}

// Use the measured panel height so interruption and reversal preserve position.
@Composable
internal fun drawerProgress(open: Boolean): androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D> {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(open) {
        val end = if (open) 1f else 0f
        val duration = if (open) 300 else 200
        progress.animateTo(end, tween((duration * kotlin.math.abs(end - progress.value)).toInt(),
            easing = if (open) Motion.EaseOut else Motion.EaseIn))
    }
    return progress
}

// Keep the blur inside the margins of floating surfaces. Clip the content
// separately, after drawing the shadow.
internal fun Modifier.softShadow(elevation: Dp, shape: Shape): Modifier {
    if (app.renotion.platform.PlatformFeatures.desktop) return shadow(elevation, shape)
    val blur = elevation.coerceAtMost(10.dp)
    return dropShadow(shape) {
        radius = blur.toPx()
        offset = Offset(0f, (blur * .25f).toPx())
        color = Color.Black
        alpha = if (elevation >= 12.dp) .24f else .16f
    }
}

@Composable
internal fun FloatingActionVisibility(visible: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    androidx.compose.animation.AnimatedVisibility(
        visible, modifier,
        enter = fadeIn(tween(150, easing = Motion.EaseOut)),
        exit = fadeOut(tween(110, easing = Motion.EaseIn)),
    ) {
        // The fade layer clips at its bounds. Bottom/end clearance comes from the button.
        Box(Modifier.padding(start = 10.dp, top = 10.dp)) { content() }
    }
}

const val WindowFadeMs = 140

private const val StillOpenMs = 250L

class WindowFade internal constructor(private val scope: kotlinx.coroutines.CoroutineScope, private val morph: Boolean, private val onClose: () -> Unit) {
    internal val alpha = Animatable(0f)
    private var closing = false

    fun close() {
        if (closing) return
        closing = true
        scope.launch {
            if (morph) alpha.animateTo(0f, tween((MorphMillis * alpha.value).toInt(), easing = androidx.compose.animation.core.LinearEasing))
            else alpha.animateTo(0f, tween(Motion.ExitMs, easing = Motion.EaseIn))
            onClose()
            kotlinx.coroutines.delay(StillOpenMs)
            closing = false
            alpha.animateTo(1f, tween(WindowFadeMs, easing = Motion.EaseOut))
        }
    }
}

@Composable
fun rememberWindowFade(onClose: () -> Unit): WindowFade = rememberWindowFade(onClose, morph = false)

@Composable
internal fun rememberWindowFade(onClose: () -> Unit, morph: Boolean): WindowFade {
    val scope = rememberCoroutineScope()
    val latest by androidx.compose.runtime.rememberUpdatedState(onClose)
    val fade = remember { WindowFade(scope, morph) { latest() } }
    LaunchedEffect(fade) {
        if (morph) fade.alpha.animateTo(1f, tween(MorphMillis, easing = androidx.compose.animation.core.LinearEasing))
        else fade.alpha.animateTo(1f, tween(WindowFadeMs, easing = Motion.EaseOut))
    }
    return fade
}

fun Modifier.windowFade(fade: WindowFade): Modifier = graphicsLayer { alpha = fade.alpha.value }

@Composable
fun Modifier.windowFadeIn(): Modifier {
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(WindowFadeMs, easing = Motion.EaseOut)) }
    return graphicsLayer { alpha = p.value }
}

@Composable
fun Reveal(
    visible: Boolean,
    modifier: Modifier = Modifier,
    top: Dp = 0.dp,
    bottom: Dp = 0.dp,
    spacing: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    AnimatedVisibility(
        visible, modifier,
        enter = expandVertically(Motion.enter(), Alignment.Top) + fadeIn(Motion.enter()),
        exit = shrinkVertically(Motion.exit(), Alignment.Top) + fadeOut(Motion.exit()),
    ) {
        Column(Modifier.fillMaxWidth().padding(PaddingValues(top = top, bottom = bottom)), Arrangement.spacedBy(spacing), content = content)
    }
}

@Stable
class PresenceState internal constructor(val progress: State<Float>, private val transition: MutableTransitionState<Boolean>) {
    val leaving: Boolean get() = !transition.targetState
}

internal val LocalPresence: ProvidableCompositionLocal<PresenceState?> = compositionLocalOf { null }

@Composable
fun Presence(visible: Boolean, content: @Composable () -> Unit) {
    val state = remember { MutableTransitionState(false) }
    state.targetState = visible
    val transition = rememberTransition(state, label = "presence")
    val progress = transition.animateFloat(
        transitionSpec = { if (targetState) Motion.enter() else Motion.exit() },
        label = "presence",
    ) { if (it) 1f else 0f }
    if (state.currentState || state.targetState) {
        val presence = remember(state) { PresenceState(progress, state) }
        CompositionLocalProvider(LocalPresence provides presence, content = content)
    }
}

@Composable
fun Modifier.presence(
    scaleFrom: Float = 1f,
    rise: Dp = 0.dp,
    slide: Float = 0f,
    fade: Boolean = true,
    origin: TransformOrigin = TransformOrigin.Center,
    slideX: Float = 0f,
): Modifier {
    val p = LocalPresence.current ?: return this
    val risePx = with(LocalDensity.current) { rise.toPx() }
    val towardEnd = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -slideX else slideX
    val moving = this.graphicsLayer {
        val t = p.progress.value
        if (fade) alpha = t
        val s = scaleFrom + (1f - scaleFrom) * t
        scaleX = s
        scaleY = s
        transformOrigin = origin
        translationX = (1f - t) * towardEnd * size.width
        translationY = (1f - t) * (risePx + slide * size.height)
    }
    return if (p.leaving) moving.pointerInput(Unit) { consumeAll() } else moving
}

@Composable
fun Modifier.presenceScrim(color: Color): Modifier {
    val p = LocalPresence.current ?: return background(color)
    return drawBehind { drawRect(color, alpha = p.progress.value) }
}

private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.consumeAll() {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}

private class Stage(val layer: GraphicsLayer, shown: Boolean, val shift: Float = 0f) {
    var away = 0f
    val enter = Animatable(if (shown) 1f else 0f)
    val exit = Animatable(0f)
    var started = false
    var leaving = false
}

private class Board {
    var current: Stage? = null
    val ghosts = mutableStateListOf<Stage>()
}

@Composable
fun Swap(
    key: Any?,
    modifier: Modifier = Modifier,
    rise: Dp = 8.dp,
    animateFirst: Boolean = false,
    shift: Dp = 0.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val layers = arrayOf(rememberGraphicsLayer(), rememberGraphicsLayer(), rememberGraphicsLayer())
    val board = remember { Board() }
    val scope = rememberCoroutineScope()
    val risePx = with(LocalDensity.current) { rise.toPx() }
    val shiftPx = with(LocalDensity.current) { shift.toPx() }
    val stage = remember(key) {
        val prev = board.current
        prev?.away = -shiftPx * 0.5f
        if (prev != null && prev !in board.ghosts) board.ghosts.add(prev)
        if (board.ghosts.size >= layers.size) board.ghosts.removeAt(0)
        val layer = layers.first { l -> board.ghosts.none { it.layer === l } }
        Stage(layer, shown = prev == null && !animateFirst, shift = shiftPx).also { board.current = it }
    }
    SideEffect {
        if (!stage.started) {
            stage.started = true
            if (stage.enter.value < 1f) scope.launch { stage.enter.animateTo(1f, Motion.enter()) }
        }
        for (ghost in board.ghosts.toList()) {
            if (ghost.leaving) continue
            ghost.leaving = true
            scope.launch {
                ghost.exit.animateTo(1f, Motion.exit())
                board.ghosts.remove(ghost)
            }
        }
    }
    Box(modifier) {
        Box(
            Modifier.matchParentSize().drawBehind {
                for (ghost in board.ghosts) {
                    val a = ghost.enter.value * (1f - ghost.exit.value)
                    if (a <= 0f) continue
                    ghost.layer.alpha = a
                    translate(left = ghost.exit.value * ghost.away) { drawLayer(ghost.layer) }
                }
            },
        )
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    val t = stage.enter.value
                    alpha = t
                    translationY = (1f - t) * risePx
                    translationX = (1f - t) * stage.shift
                }
                .drawWithContent { recordInto(stage.layer) },
            content = content,
        )
    }
}

private fun ContentDrawScope.recordInto(layer: GraphicsLayer) {
    layer.record { this@recordInto.drawContent() }
    layer.alpha = 1f
    drawLayer(layer)
}

internal object HoverTargets {
    var count by globalState { mutableIntStateOf(0) }
}

class PressIndication(private val tint: Color, private val hover: Boolean = false, private val soft: Boolean = false) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressNode(interactionSource, tint, hover, soft)
    override fun equals(other: Any?) = other is PressIndication && other.tint == tint && other.hover == hover && other.soft == soft
    override fun hashCode() = (tint.hashCode() * 31 + hover.hashCode()) * 31 + soft.hashCode()

    private class PressNode(private val source: InteractionSource, private val tint: Color, private val hover: Boolean, private val soft: Boolean) : Modifier.Node(), DrawModifierNode {
        private val level = Animatable(0f)
        private val spread = Animatable(0f)
        private var touch = Offset.Unspecified
        private var fade: kotlinx.coroutines.Job? = null
        private val mask = Path()
        private val glow = if (hover) Animatable(0f) else null
        private val hovers = if (hover) mutableListOf<HoverInteraction.Enter>() else null

        override fun onAttach() {
            coroutineScope.launch {
                val presses = mutableListOf<PressInteraction.Press>()
                source.interactions.collect { i ->
                    when (i) {
                        is PressInteraction.Press -> {
                            presses.add(i)
                            touch = i.pressPosition
                            launch {
                                spread.snapTo(0f)
                                spread.animateTo(1f, tween(260, easing = Motion.EaseOut))
                            }
                        }
                        is PressInteraction.Release -> presses.remove(i.press)
                        is PressInteraction.Cancel -> presses.remove(i.press)
                        is HoverInteraction.Enter -> {
                            if (hovers != null && glow != null) {
                                hovers.add(i)
                                HoverTargets.count++
                                launch { glow.animateTo(1f, tween(80)) }
                            }
                            return@collect
                        }
                        is HoverInteraction.Exit -> {
                            if (hovers != null && glow != null && hovers.remove(i.enter)) {
                                HoverTargets.count--
                                if (hovers.isEmpty()) launch { glow.animateTo(0f, tween(120)) }
                            }
                            return@collect
                        }
                        else -> return@collect
                    }
                    fade?.cancel()
                    fade = launch {
                        if (presses.isNotEmpty()) level.animateTo(1f, tween(60))
                        else {
                            if (i is PressInteraction.Release && level.value < .7f) level.animateTo(.7f, tween(40))
                            level.animateTo(0f, Motion.exit())
                        }
                    }
                }
            }
        }

        override fun onDetach() {
            if (hovers == null) return
            HoverTargets.count -= hovers.size
            hovers.clear()
        }

        override fun ContentDrawScope.draw() {
            drawContent()
            if (glow != null) {
                val g = glow.value
                if (g > 0f) drawRect(tint, alpha = g * 0.7f)
            }
            val l = level.value
            if (l <= 0f) return
            if (app.renotion.platform.PlatformFeatures.desktop) {
                drawRect(tint, alpha = l)
                return
            }
            val point = if (touch.isSpecified) touch else center
            val reach = Offset(maxOf(point.x, size.width - point.x), maxOf(point.y, size.height - point.y))
            val radius = minOf((if (soft) 18.dp else 16.dp).toPx(), size.minDimension / 2f)
            mask.reset()
            mask.addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(radius)))
            clipPath(mask) { drawCircle(tint, reach.getDistance() * spread.value, point, alpha = l) }
        }
    }
}

const val TilePress = 0.97f

@Composable
fun Modifier.pressShape(source: InteractionSource, shape: Shape): Modifier = clip(shape).indication(source, LocalIndication.current)

@Composable
fun Modifier.pressScale(source: InteractionSource, pressed: Float = 0.97f): Modifier {
    val down by source.collectIsPressedAsState()
    val s = animateFloatAsState(if (down) pressed else 1f, Motion.press(down), label = "press")
    return graphicsLayer {
        scaleX = s.value
        scaleY = s.value
    }
}

object ThemeFade {
    internal var request by androidx.compose.runtime.mutableStateOf<(() -> Unit)?>(null)
    internal var hosted = false

    fun change(block: () -> Unit) {
        if (hosted) request = block else block()
    }

    private val jobs = java.util.concurrent.atomic.AtomicInteger()

    val busy: Boolean
        get() = jobs.get() > 0 || app.renotion.export.ExportRun.running ||
            app.renotion.editor.PreviewCache.phase == app.renotion.editor.PreviewCache.Phase.Rendering

    @Composable
    fun Hold(running: Boolean) {
        androidx.compose.runtime.DisposableEffect(running) {
            if (running) jobs.incrementAndGet()
            onDispose { if (running) jobs.decrementAndGet() }
        }
    }
}

@Composable
fun FollowSystemTheme(settings: app.renotion.library.AppSettings) {
    if (settings.theme != Themes.SYSTEM) return
    val dark = app.renotion.platform.systemDarkLive()
    LaunchedEffect(dark) {
        while (ThemeFade.busy) kotlinx.coroutines.delay(500)
        settings.refreshSystemAppearance(dark)
    }
}

@Composable
fun ThemeFadeHost(content: @Composable () -> Unit) {
    androidx.compose.runtime.DisposableEffect(Unit) {
        ThemeFade.hosted = true
        onDispose { ThemeFade.hosted = false }
    }
    LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { ThemeFade.request }.collect { change ->
            if (change == null) return@collect
            val from = Am.palette
            try { change() } finally { ThemeFade.request = null }
            val to = Am.palette
            if (from == to) return@collect
            val start = from.toMap()
            val end = to.toMap()
            try {
                Animatable(0f).animateTo(1f, tween(400, easing = Motion.EaseOut)) {
                    Am.palette = Palette.from(start.mapValues { (k, c) -> androidx.compose.ui.graphics.lerp(c, end[k] ?: c, value) }, to)
                }
            } finally {
                Am.palette = to
            }
        }
    }
    content()
}

@Composable
fun Modifier.enterZoom(): Modifier {
    val p = androidx.compose.runtime.remember { Animatable(0f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(320, easing = Motion.EaseOut)) }
    return graphicsLayer {
        alpha = p.value
        val s = 0.94f + 0.06f * p.value
        scaleX = s
        scaleY = s
    }
}

@Composable
internal fun <T> IconSwap(value: T, content: @Composable (T) -> Unit) {
    androidx.compose.animation.AnimatedContent(value, transitionSpec = {
        (fadeIn(tween(125, 25)) + androidx.compose.animation.scaleIn(tween(150), initialScale = 0.82f)) togetherWith
            (fadeOut(tween(95)) + androidx.compose.animation.scaleOut(tween(110), targetScale = 0.85f))
    }, contentAlignment = Alignment.Center, label = "icon") { content(it) }
}

@Composable
internal fun RollingText(value: String, modifier: Modifier, color: Color, fontSize: androidx.compose.ui.unit.TextUnit) {
    Row(modifier.clearAndSetSemantics { text = androidx.compose.ui.text.AnnotatedString(value) }) {
        value.forEachIndexed { i, c ->
            androidx.compose.runtime.key(value.length - i) {
                androidx.compose.animation.AnimatedContent(c, transitionSpec = {
                    (androidx.compose.animation.slideInVertically(tween(140)) { it } + fadeIn(tween(110))) togetherWith
                        (androidx.compose.animation.slideOutVertically(tween(140)) { -it } + fadeOut(tween(110)))
                }, modifier = Modifier.clipToBounds(), label = "digit") {
                    androidx.compose.material3.Text(it.toString(), color = color, fontSize = fontSize, maxLines = 1)
                }
            }
        }
    }
}

class LaunchBounds {
    var rect = androidx.compose.ui.geometry.Rect.Zero
    private var pending = androidx.compose.ui.geometry.Rect.Zero
    private var time = 0L
    fun capture(from: LaunchBounds = this) { pending = from.rect; time = System.nanoTime() }
    fun take(): androidx.compose.ui.geometry.Rect {
        val result = pending
        pending = androidx.compose.ui.geometry.Rect.Zero
        return if (System.nanoTime() - time < 3_000_000_000L) result else androidx.compose.ui.geometry.Rect.Zero
    }
}

internal val LocalLaunch = compositionLocalOf { LaunchBounds() }
internal val LocalToolLaunch = compositionLocalOf { LaunchBounds() }

internal class ProjectLaunch {
    var id: String? = null
    var image: androidx.compose.ui.graphics.ImageBitmap? = null
    val preview = LaunchBounds()
    var source = androidx.compose.ui.geometry.Rect.Zero
}

internal val LocalProjectLaunch = compositionLocalOf<ProjectLaunch?> { null }

@Composable
internal fun ProjectTransition(id: String, modifier: Modifier) {
    val launch = LocalProjectLaunch.current ?: return
    val picture = remember(id) { launch.image?.takeIf { launch.id == id } } ?: return
    val source = remember(id) { launch.source }
    var target by remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    Box(modifier.onGloballyPositioned {
        target = it.boundsInWindow()
        launch.preview.rect = target
    })
    if (!target.isEmpty) ThumbnailFlight(picture, source, target, modifier, returning = false)
}

@Composable
internal fun ProjectReturn() {
    val launch = LocalProjectLaunch.current ?: return
    val picture = remember { launch.image }
    val from = remember { launch.preview.rect }
    val to = remember { launch.source }
    LaunchedEffect(Unit) {
        launch.image = null
        launch.id = null
        launch.preview.rect = androidx.compose.ui.geometry.Rect.Zero
    }
    if (picture != null) ThumbnailFlight(picture, from, to, Modifier.fillMaxSize(), returning = true)
}

@Composable
private fun ThumbnailFlight(
    image: androidx.compose.ui.graphics.ImageBitmap, start: androidx.compose.ui.geometry.Rect,
    end: androidx.compose.ui.geometry.Rect, modifier: Modifier, returning: Boolean,
) {
    if (start.isEmpty || end.isEmpty) return
    val p = remember { Animatable(0f) }
    var origin by remember { androidx.compose.runtime.mutableStateOf(Offset.Unspecified) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(if (returning) 260 else 380, easing = Motion.EaseOut)) }
    androidx.compose.foundation.Canvas(modifier.onGloballyPositioned { origin = it.positionInWindow() }) {
        val t = p.value
        if (origin == Offset.Unspecified || t >= 1f) return@Canvas
        val centre = start.center + (end.center - start.center) * t - origin
        val w = start.width + (end.width - start.width) * t
        val h = start.height + (end.height - start.height) * t
        val factor = minOf(w / image.width, h / image.height)
        val width = (image.width * factor).toInt().coerceAtLeast(1)
        val height = (image.height * factor).toInt().coerceAtLeast(1)
        val opacity = ((1f - t) * 5f).coerceIn(0f, 1f)
        drawRoundRect(Am.PreviewBg, centre - Offset(w / 2, h / 2), androidx.compose.ui.geometry.Size(w, h),
            androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()), alpha = opacity)
        drawImage(image, dstOffset = androidx.compose.ui.unit.IntOffset(centre.x.toInt() - width / 2, centre.y.toInt() - height / 2),
            dstSize = androidx.compose.ui.unit.IntSize(width, height), alpha = opacity)
    }
}

internal fun Modifier.measureLaunch(bounds: LaunchBounds) = onGloballyPositioned { bounds.rect = it.boundsInWindow() }

@Composable
internal fun TemplateTransition(origin: LaunchBounds, close: () -> Unit, content: @Composable (() -> Unit) -> Unit) {
    val rect = remember { origin.take() }
    val p = remember { Animatable(0f) }
    var closing by remember { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(closing) {
        if (closing) {
            p.animateTo(0f, tween((MorphMillis * p.value).toInt(), easing = androidx.compose.animation.core.LinearEasing))
            close()
        } else p.animateTo(1f, tween(MorphMillis, easing = androidx.compose.animation.core.LinearEasing))
    }
    Box(Modifier.fillMaxSize().morphSurface(rect, Am.Card, { p.value }).background(Am.Card)) {
        content { closing = true }
    }
}
