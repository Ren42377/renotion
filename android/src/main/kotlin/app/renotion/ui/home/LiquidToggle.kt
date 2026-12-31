// Adapted from Agent Bayu f3c5697a
package app.renotion.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import kotlinx.coroutines.flow.collectLatest

@Composable
internal fun GlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactive: Boolean = true,
    backdrop: Backdrop = LocalGlassBackdrop.current
) {
    val darkFraction = if (MaterialTheme.colorScheme.primary == Color.White) 1f else 0f
    val accentColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    val density = LocalDensity.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val hardware = androidx.compose.ui.platform.LocalView.current.isHardwareAccelerated
    androidx.compose.foundation.layout.BoxWithConstraints(modifier, contentAlignment = Alignment.CenterStart) {
        val ratio = if (constraints.hasBoundedWidth) (maxWidth / 64.dp).coerceIn(.45f, 1f) else 1f
        val dragWidth = with(density) { (20.dp * ratio).toPx() }

        val animationScope = rememberCoroutineScope()
        val currentChecked by rememberUpdatedState(checked)
        val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)
        val slop = androidx.compose.ui.platform.LocalViewConfiguration.current.touchSlop
        var distance by remember { mutableFloatStateOf(0f) }
        var fraction by remember { mutableFloatStateOf(if (checked) 1f else 0f) }

        val dampedDragAnimation = remember(animationScope, isLtr, dragWidth, enabled) {
            DampedDragAnimation(
                animationScope = animationScope,
                initialValue = fraction,
                valueRange = 0f..1f,
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = 1.5f,
                onDragStarted = { distance = 0f },
                onDragStopped = {
                    val next = if (kotlin.math.abs(distance) >= slop) fraction >= .5f else !currentChecked
                    fraction = if (currentChecked) 1f else 0f
                    if (next != currentChecked) currentOnCheckedChange(next)
                },
                onDrag = { _, dragAmount ->
                    distance += dragAmount.x
                    val delta = dragAmount.x / dragWidth
                    fraction =
                        if (isLtr) {
                            (fraction + delta).fastCoerceIn(0f, 1f)
                        } else {
                            (fraction - delta).fastCoerceIn(0f, 1f)
                        }
                },
                onDragCanceled = {
                    distance = 0f
                    fraction = if (currentChecked) 1f else 0f
                }
            )
        }

        LaunchedEffect(dampedDragAnimation) {
            snapshotFlow { fraction }.collectLatest { value ->
                dampedDragAnimation.updateValue(value)
            }
        }
        LaunchedEffect(dampedDragAnimation, checked) {
            val target = if (checked) 1f else 0f
            if (target != fraction) {
                fraction = target
                dampedDragAnimation.animateToValue(target)
            }
        }

        val trackBackdrop = rememberLayerBackdrop()
        val thumbBackdrop = rememberCombinedBackdrop(
            backdrop,
            rememberBackdrop(trackBackdrop) { drawBackdrop ->
                val progress = dampedDragAnimation.pressProgress
                scale(lerp(2f / 3f, 0.75f, progress), lerp(0f, 0.75f, progress)) {
                    drawBackdrop()
                }
            }
        )

        Box(
            modifier = Modifier
                .alpha(if (enabled) 1f else 0.4f)
                .then(if (enabled && interactive) dampedDragAnimation.modifier else Modifier)
                .then(
                    if (interactive) {
                        Modifier.semantics {
                            role = Role.Switch
                            toggleableState = ToggleableState(checked)
                            if (!enabled) disabled() else {
                                onClick {
                                    currentOnCheckedChange(!currentChecked)
                                    true
                                }
                            }
                        }
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .layerBackdrop(trackBackdrop)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .drawBehind {
                        drawRect(lerp(trackColor, accentColor, dampedDragAnimation.value))
                    }
                    .size(64.dp * ratio, 28.dp * ratio)
            )

            Box(
                modifier = Modifier
                    .graphicsLayer {
                        val padding = 2.dp.toPx() * ratio
                        translationX =
                            if (isLtr) {
                                lerp(padding, padding + dragWidth, dampedDragAnimation.value)
                            } else {
                                lerp(-padding, -(padding + dragWidth), dampedDragAnimation.value)
                            }
                    }
                    .drawBackdrop(
                        backdrop = thumbBackdrop,
                        shape = { androidx.compose.foundation.shape.CircleShape },
                        effects = {
                            val progress = dampedDragAnimation.pressProgress
                            if (hardware && android.os.Build.VERSION.SDK_INT >= 33 && progress > 0f) lens(5.dp.toPx() * progress, 10.dp.toPx() * progress, chromaticAberration = true)
                        },
                        highlight = {
                            Highlight.Ambient.copy(
                                width = Highlight.Ambient.width / 1.5f,
                                blurRadius = Highlight.Ambient.blurRadius / 1.5f,
                                alpha = dampedDragAnimation.pressProgress
                            )
                        },
                        innerShadow = {
                            val progress = dampedDragAnimation.pressProgress
                            InnerShadow(radius = 4.dp * progress, alpha = progress)
                        },
                        layerBlock = {
                            scaleX = dampedDragAnimation.scaleX
                            scaleY = dampedDragAnimation.scaleY
                            val velocity = dampedDragAnimation.velocity / 50f
                            scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                            scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                        },
                        onDrawSurface = {
                            val thumbFraction = darkFraction * dampedDragAnimation.value
                            val surfaceColor = lerp(Color.White, Color.Black, thumbFraction)
                            drawRect(surfaceColor.copy(alpha = 1f - dampedDragAnimation.pressProgress))
                        }
                    )
                    .size(40.dp * ratio, 24.dp * ratio)
            )
        }
    }
}
