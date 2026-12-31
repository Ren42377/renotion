package app.renotion.ui.home

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

@Composable
internal fun rememberGlassSource(enabled: Boolean): GraphicsLayer? =
    if (enabled && Build.VERSION.SDK_INT >= 31 && LocalView.current.isHardwareAccelerated) rememberGraphicsLayer() else null

internal fun Modifier.recordGlassSource(layer: GraphicsLayer?): Modifier =
    if (layer == null) this else drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
    }

@Composable
internal fun Modifier.glassBackdrop(
    source: GraphicsLayer?,
    sourceOrigin: () -> Offset,
    tint: Color,
    opacity: Float,
    blurRadius: Dp,
    underlay: Color? = null,
): Modifier {
    val sample = if (source != null) rememberGraphicsLayer() else null
    var origin by remember { mutableStateOf(Offset.Unspecified) }
    return onGloballyPositioned { origin = it.positionInRoot() }.drawWithCache {
        val radius = blurRadius.toPx()
        val padding = (radius * 2).roundToInt()
        val sampleSize = IntSize(size.width.roundToInt() + padding * 2, size.height.roundToInt() + padding * 2)
        val blur = if (sample != null) BlurEffect(radius, radius, TileMode.Clamp) else null
        onDrawBehind {
            val behind = sourceOrigin()
            val drawn = if (source != null && sample != null && origin != Offset.Unspecified &&
                behind != Offset.Unspecified && source.size != IntSize.Zero
            ) {
                val offset = origin - behind
                sample.record(size = sampleSize) {
                    // Transparent gaps between cards must not expose the sharp original underneath.
                    underlay?.let { drawRect(it) }
                    translate(padding - offset.x, padding - offset.y) { drawLayer(source) }
                }
                sample.renderEffect = blur
                translate(-padding.toFloat(), -padding.toFloat()) { drawLayer(sample) }
                true
            } else false
            drawRect(tint.copy(alpha = if (drawn) opacity else 1f))
        }
    }
}
