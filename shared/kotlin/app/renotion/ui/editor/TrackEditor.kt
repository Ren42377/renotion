package app.renotion.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.renotion.editor.EditorState
import app.renotion.editor.Affine
import app.renotion.editor.TrackMode
import app.renotion.editor.TrackRange
import app.renotion.editor.leaveDrawing
import app.renotion.editor.runTracking
import app.renotion.editor.setTrackPointCount
import app.renotion.editor.trackTargets
import app.renotion.editor.videoToScene
import app.renotion.media.MotionTracker
import app.renotion.media.trackFactor
import app.renotion.model.Pt
import app.renotion.model.shownName
import app.renotion.platform.LocalContext
import app.renotion.ui.theme.Am
import app.renotion.ui.theme.Presence
import kotlin.math.min
import androidx.compose.ui.res.stringResource
import app.renotion.R

internal class TrackingView(
    private val transform: Affine, private val scale: Float, private val dx: Float, private val dy: Float,
    val width: Int, val height: Int,
) {
    private val inverse = transform.inverse()
    fun screen(p: Pt): Offset = transform.map(p).let { Offset(it.x * scale + dx, it.y * scale + dy) }
    fun video(at: Offset): Pt? = inverse?.map(Pt((at.x - dx) / scale, (at.y - dy) / scale))
}

@Composable
internal fun rememberTrackingView(state: EditorState, layerId: Long, size: IntSize): TrackingView? {
    val scene = state.scene
    val frame = state.frame
    return remember(scene, layerId, size, frame) {
        if (size.width <= 0 || size.height <= 0 || scene.width <= 0 || scene.height <= 0) return@remember null
        val layer = scene.layer(layerId) ?: return@remember null
        val media = layer.mediaFill?.uri?.let(scene::media) ?: return@remember null
        val transform = scene.videoToScene(layer, frame, media.width, media.height) ?: return@remember null
        val scale = min(size.width.toFloat() / scene.width, size.height.toFloat() / scene.height)
        TrackingView(transform, scale, (size.width - scene.width * scale) / 2,
            (size.height - scene.height * scale) / 2, media.width, media.height)
    }
}

internal fun DrawScope.trackingBox(a: Offset, b: Offset, c: Offset, d: Offset, color: Color, stroke: Float) {
    fun edge(start: Offset, end: Offset) {
        drawLine(Color.Black, start, end, stroke + 2.dp.toPx())
        drawLine(color, start, end, stroke)
    }
    edge(a, b)
    edge(b, c)
    edge(c, d)
    edge(d, a)
}

@Composable
internal fun TrackingProgress(progress: () -> Float) {
    Column {
        Text(stringResource(R.string.track_tracking, (progress() * 100).toInt().toString()), color = Am.OnDark, fontSize = 12.sp, maxLines = 1)
        LinearProgressIndicator(progress = progress, Modifier.fillMaxWidth().padding(top = 6.dp), color = Am.Accent)
    }
}

@Composable
internal fun TrackOverlay(state: EditorState, mode: TrackMode, modifier: Modifier) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val current by rememberUpdatedState(rememberTrackingView(state, mode.layerId, size))
    Canvas(
        modifier.onSizeChanged { size = it }.pointerInput(mode) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()
                val m = current ?: return@awaitEachGesture
                if (mode.running) return@awaitEachGesture
                val index = mode.points.indices.minByOrNull { (m.screen(mode.points[it]) - down.position).getDistance() } ?: return@awaitEachGesture
                val grab = m.screen(mode.points[index]) - down.position
                if (grab.getDistance() > 48.dp.toPx()) return@awaitEachGesture
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed || mode.running || index !in mode.points.indices) break
                    val at = change.position + grab
                    val p = m.video(at) ?: break
                    mode.points[index] = Pt(p.x.coerceIn(0f, (m.width - 1f).coerceAtLeast(0f)), p.y.coerceIn(0f, (m.height - 1f).coerceAtLeast(0f)))
                    change.consume()
                }
            }
        },
    ) {
        val m = current ?: return@Canvas
        val shown = mode.live ?: mode.points
        val half = (MotionTracker.PATCH_RADIUS + 0.5f) * trackFactor(m.width, m.height)
        val mint = if (mode.lostFrame != null && !mode.running) Am.Warning else Am.Accent
        if (shown.size == 2) {
            val a = m.screen(shown[0])
            val b = m.screen(shown[1])
            drawLine(Color.Black, a, b, 3.dp.toPx())
            drawLine(Color.White, a, b, 1.dp.toPx())
        }
        for (p in shown) {
            trackingBox(m.screen(Pt(p.x - half, p.y - half)), m.screen(Pt(p.x + half, p.y - half)),
                m.screen(Pt(p.x + half, p.y + half)), m.screen(Pt(p.x - half, p.y + half)), mint, 1.5.dp.toPx())
            val c = m.screen(p)
            val arm = 9.dp.toPx()
            for ((ax, ay) in listOf(arm to 0f, 0f to arm)) {
                drawLine(Color.Black, c - Offset(ax, ay), c + Offset(ax, ay), 3.5.dp.toPx())
                drawLine(Color.White, c - Offset(ax, ay), c + Offset(ax, ay), 1.5.dp.toPx())
            }
            drawCircle(Color.Black, 15.dp.toPx(), c, style = Stroke(4.dp.toPx()))
            drawCircle(mint, 15.dp.toPx(), c, style = Stroke(2.dp.toPx()))
        }
    }
}

private val RangeLabels = mapOf(
    TrackRange.Forward to R.string.track_forward, TrackRange.Backward to R.string.track_backward, TrackRange.Whole to R.string.track_whole_clip,
)

@Composable
internal fun TrackPanel(state: EditorState, mode: TrackMode) {
    app.renotion.ui.theme.ThemeFade.Hold(mode.running)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    DisposableEffect(mode) { onDispose { mode.job?.cancel() } }
    val idle = !mode.running
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Choices(stringResource(R.string.track_track), listOf(stringResource(R.string.track_position) to 1, stringResource(R.string.track_position_rotation_scale) to 2), mode.points.size, idle) { state.setTrackPointCount(mode, it) }
        Choices(stringResource(R.string.track_direction), TrackRange.entries.map { stringResource(RangeLabels.getValue(it)) to it }, mode.range, idle && mode.lostFrame == null) { mode.range = it }
        TargetChoice(state, mode, idle && mode.lostFrame == null)
        Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).fillMaxHeight(), Alignment.CenterStart) {
                if (mode.running) {
                    TrackingProgress { mode.progress }
                } else {
                    Text(
                        mode.message.ifEmpty { stringResource(if (mode.points.size > 1) R.string.track_hint_two else R.string.track_hint_one) },
                        color = if (mode.lostFrame != null) Am.Warning else Am.Caption, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 4,
                    )
                }
            }
            val resume = mode.lostFrame != null
            ActionChip(stringResource(if (mode.running) R.string.cancel else if (resume) R.string.action_continue else R.string.track_track), true) {
                if (mode.running) mode.job?.cancel() else state.runTracking(context, mode, scope, resume)
            }
            ActionChip(stringResource(R.string.done), idle) { state.leaveDrawing() }
        }
    }
}

@Composable
internal fun <T> Choices(label: String, options: List<Pair<String, T>>, chosen: T, enabled: Boolean, onPick: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().height(34.dp).alpha(if (enabled) 1f else DimAlpha), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(72.dp).padding(end = 4.dp), color = Am.Caption, maxLines = 1, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(8.sp, 12.sp, 0.5.sp))
        if (!app.renotion.platform.PlatformFeatures.desktop) {
            app.renotion.ui.home.GlassSegmentedSelector(options.map { it.first }, options.indexOfFirst { it.second == chosen },
                { onPick(options[it].second) }, Modifier.weight(1f), enabled = enabled)
        } else Row(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(6.dp)).background(Am.PanelInset)) {
            for ((text, value) in options) {
                val on = value == chosen
                Box(
                    Modifier.weight(1f).fillMaxHeight().padding(2.dp).clip(RoundedCornerShape(5.dp)).background(if (on) Am.FieldHi else Color.Transparent)
                        .clickable(enabled = enabled && !on) { onPick(value) },
                    Alignment.Center,
                ) { Text(text, Modifier.padding(horizontal = 2.dp), color = if (on) Am.Accent else Am.OnDark, maxLines = 1, textAlign = TextAlign.Center, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(8.sp, 12.sp, 0.5.sp)) }
            }
        }
    }
}

@Composable
private fun TargetChoice(state: EditorState, mode: TrackMode, enabled: Boolean) {
    var open by remember { mutableStateOf(false) }
    val video = state.scene.layer(mode.layerId)
    val targets = video?.let(state.scene::trackTargets).orEmpty()
    val chosen = mode.target?.let { id -> targets.firstOrNull { it.id == id } }
    Row(Modifier.fillMaxWidth().height(34.dp).alpha(if (enabled) 1f else DimAlpha), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.apply_to), Modifier.width(72.dp).padding(end = 4.dp), color = Am.Caption, maxLines = 1, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(8.sp, 12.sp, 0.5.sp))
        Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(6.dp)).background(Am.PanelInset).clickable(enabled = enabled) { open = true }.padding(horizontal = 10.dp), Alignment.CenterStart) {
            Text(chosen?.shownName() ?: stringResource(R.string.track_new_null), color = Am.OnDark, fontSize = 12.sp, maxLines = 1)
            Presence(open) {
                MenuPopup(DropOrRise, { open = false }) {
                    MenuRow(stringResource(R.string.track_new_null)) { mode.target = null; open = false }
                    for (layer in targets) MenuRow(layer.shownName()) { mode.target = layer.id; open = false }
                }
            }
        }
    }
}

@Composable
internal fun ActionChip(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.padding(start = 8.dp).width(84.dp).height(36.dp).clip(RoundedCornerShape(6.dp)).background(Am.Button)
            .alpha(if (enabled) 1f else DimAlpha).clickable(enabled = enabled, onClick = onClick),
        Alignment.Center,
    ) { Text(text, Modifier.padding(horizontal = 4.dp), color = Am.Accent, maxLines = 1, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(9.sp, 13.sp, 0.5.sp)) }
}
