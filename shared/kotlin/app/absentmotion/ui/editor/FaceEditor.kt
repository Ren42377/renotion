package app.absentmotion.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.absentmotion.R
import app.absentmotion.editor.EditorState
import app.absentmotion.editor.FaceMode
import app.absentmotion.editor.FacePick
import app.absentmotion.editor.ObjectPick
import app.absentmotion.editor.leaveDrawing
import app.absentmotion.editor.lookForFaces
import app.absentmotion.editor.runFaceTracking
import app.absentmotion.editor.runObjectTracking
import app.absentmotion.model.Pt
import app.absentmotion.platform.LocalContext
import app.absentmotion.ui.theme.Am
import kotlinx.coroutines.delay
import kotlin.math.abs

@Composable
internal fun FaceOverlay(state: EditorState, mode: FaceMode, modifier: Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var size by remember { mutableStateOf(IntSize.Zero) }
    val current by rememberUpdatedState(rememberTrackingView(state, mode.layerId, size))
    LaunchedEffect(mode, state.frame, mode.running) {
        if (mode.running || mode.again != null) return@LaunchedEffect
        delay(150)
        state.lookForFaces(context, mode, state.frame)
    }
    Canvas(
        modifier.onSizeChanged { size = it }.pointerInput(mode) {
            detectTapGestures { tap ->
                if (mode.running || mode.facesFrame != state.frame) return@detectTapGestures
                val at = current?.video(tap) ?: return@detectTapGestures
                val face = mode.faces.orEmpty().filter { abs(it.x - at.x) <= it.size * 0.7f && abs(it.y - at.y) <= it.size * 0.7f }
                    .minByOrNull { abs(it.x - at.x) + abs(it.y - at.y) } ?: return@detectTapGestures
                state.runFaceTracking(context, mode, FacePick(mode.facesPts, face), scope)
            }
        },
    ) {
        val m = current ?: return@Canvas
        if (mode.facesFrame != state.frame) return@Canvas
        for (face in mode.faces.orEmpty()) {
            val half = face.size * 0.6f
            trackingBox(m.screen(Pt(face.x - half, face.y - half)), m.screen(Pt(face.x + half, face.y - half)),
                m.screen(Pt(face.x + half, face.y + half)), m.screen(Pt(face.x - half, face.y + half)), Am.Accent, 2.dp.toPx())
        }
    }
}

@Composable
internal fun ObjectOverlay(state: EditorState, mode: FaceMode, modifier: Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var size by remember { mutableStateOf(IntSize.Zero) }
    val current by rememberUpdatedState(rememberTrackingView(state, mode.layerId, size))
    val frame = state.frame
    var box by remember(mode, frame) { mutableStateOf<Pair<Offset, Offset>?>(null) }
    Canvas(
        modifier.onSizeChanged { size = it }.pointerInput(mode, frame) {
            detectDragGestures(
                onDragStart = { at -> if (!mode.running) box = at to at },
                onDragCancel = { if (!mode.running) box = null },
                onDrag = { change, _ -> if (!mode.running) box = box?.let { it.first to change.position } },
                onDragEnd = {
                    val (a, b) = box ?: return@detectDragGestures
                    if (mode.running) return@detectDragGestures
                    val m = current ?: return@detectDragGestures
                    val corners = listOf(a, b, Offset(a.x, b.y), Offset(b.x, a.y)).map { m.video(it) ?: return@detectDragGestures }
                    val left = corners.minOf { it.x }
                    val top = corners.minOf { it.y }
                    val width = corners.maxOf { it.x } - left
                    val height = corners.maxOf { it.y } - top
                    if (width < 4 || height < 4) {
                        box = null
                        return@detectDragGestures
                    }
                    state.runObjectTracking(context, mode, ObjectPick(frame, left + width / 2, top + height / 2, width, height), scope)
                },
            )
        },
    ) {
        val (a, b) = box ?: return@Canvas
        trackingBox(a, Offset(b.x, a.y), b, Offset(a.x, b.y), Am.Accent, 2.dp.toPx())
    }
}

@Composable
internal fun FacePanel(state: EditorState, mode: FaceMode) {
    app.absentmotion.ui.theme.ThemeFade.Hold(mode.running)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    DisposableEffect(mode) { onDispose { mode.job?.cancel() } }
    LaunchedEffect(mode) {
        val again = mode.again ?: return@LaunchedEffect
        mode.again = null
        state.runFaceTracking(context, mode, again, scope)
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).fillMaxHeight(), Alignment.CenterStart) {
                if (mode.running) {
                    TrackingProgress { mode.progress }
                } else {
                    Text(if (mode.looking) stringResource(R.string.face_tracking_looking) else mode.message, color = Am.Caption, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 4)
                }
            }
            ActionChip(stringResource(R.string.cancel), mode.running) { mode.job?.cancel() }
            ActionChip(stringResource(R.string.done), !mode.running) { state.leaveDrawing() }
        }
    }
}
