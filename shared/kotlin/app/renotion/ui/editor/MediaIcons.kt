package app.renotion.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke

@Composable
internal fun MediaPlayIcon(modifier: Modifier) = Canvas(modifier) {
    val inset = size.width * 0.1f
    val path = Path().apply { moveTo(inset, inset); lineTo(size.width - inset, size.height / 2); lineTo(inset, size.height - inset); close() }
    drawPath(path, Color.White)
    drawPath(path, Color.White, style = Stroke(inset * 1.6f, join = StrokeJoin.Round, cap = StrokeCap.Round))
}
