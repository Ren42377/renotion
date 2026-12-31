package app.renotion.ui.home

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

@Composable
internal fun GlassSwitch(
    checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val change by rememberUpdatedState(onChange)
    var drag by remember(checked, enabled, rtl) { mutableStateOf<Float?>(null) }
    val position by animateFloatAsState(drag ?: if (checked) 1f else 0f,
        spring(.82f, if (drag == null) 650f else 2000f), label = "switch position")
    val pressure by animateFloatAsState(if (pressed || drag != null) 1f else 0f,
        spring(.72f, 750f), label = "switch pressure")
    val layer = rememberGraphicsLayer()
    val hardware = LocalView.current.isHardwareAccelerated
    val optics = remember { lazy {
        if (Build.VERSION.SDK_INT >= 33) runCatching { PillLens() }.getOrNull() else null
    } }

    Canvas(modifier.size(64.dp, 28.dp).alpha(if (enabled) 1f else .4f)
        .toggleable(checked, interactionSource = interactions, indication = null,
            enabled = enabled, role = Role.Switch, onValueChange = onChange)
        .pointerInput(enabled, checked, rtl) {
            if (!enabled) return@pointerInput
            val travel = (size.width * 20f / 64f).coerceAtLeast(1f)
            detectHorizontalDragGestures(
                onDragStart = { drag = if (checked) 1f else 0f },
                onDragCancel = { drag = null },
                onDragEnd = {
                    val next = (drag ?: position) >= .5f
                    drag = null
                    if (next != checked) change(next)
                },
            ) { event, amount ->
                event.consume()
                drag = ((drag ?: position) + (if (rtl) -amount else amount) / travel).coerceIn(0f, 1f)
            }
        }) {
        val unit = minOf(size.width / 64f, size.height / 28f)
        val t = position.coerceIn(0f, 1f)
        val p = pressure.coerceIn(0f, 1f)
        val track = lerp(colors.surfaceVariant, colors.primary, t)
        val trackSize = Size(64f * unit, 28f * unit)
        val trackOrigin = center - Offset(32f * unit, 14f * unit)
        val stretch = ((drag ?: position) - position).coerceIn(-.2f, .2f)
        val w = 40f * unit * (1f + .5f * p + .75f * stretch)
        val h = 24f * unit * (1f + .5f * p - .25f * stretch)
        val x = center.x + (if (rtl) -1f else 1f) * (position - .5f) * 20f * unit
        val thumb = Rect(Offset(x - w / 2, center.y - h / 2), Size(w, h))
        val radius = CornerRadius(h / 2)
        val lens = if (hardware && p > .001f) optics.value else null
        if (lens != null && Build.VERSION.SDK_INT >= 33) {
            layer.record { drawRoundRect(track, trackOrigin, trackSize, CornerRadius(14f * unit)) }
            layer.renderEffect = lens.effect(thumb, p, unit, 5f, 10f)
            drawLayer(layer)
        } else drawRoundRect(track, trackOrigin, trackSize, CornerRadius(14f * unit))
        val fill = lerp(Color.White, colors.onPrimary, t)
        drawRoundRect(fill.copy(alpha = 1f - .84f * p), thumb.topLeft, thumb.size, radius)
        if (p > 0f) {
            val light = Brush.verticalGradient(listOf(Color.White.copy(alpha = .68f * p),
                Color.Transparent, Color.Black.copy(alpha = .25f * p)), thumb.top, thumb.bottom)
            drawRoundRect(light, thumb.topLeft, thumb.size, radius, style = Stroke(1.5f * unit))
        }
    }
}
