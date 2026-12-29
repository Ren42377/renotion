package app.absentmotion

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.absentmotion.ui.theme.Am

private val RenotionShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RenotionTheme(editor: Boolean, content: @Composable () -> Unit) {
    val palette = Am.palette
    val light = if (editor) Am.editorIsLight else Am.homeIsLight
    val colors = remember(palette, editor, light) {
        val base = if (light) lightColorScheme() else darkColorScheme()
        if (editor) base.copy(
            primary = palette.Accent,
            onPrimary = palette.OnAccent,
            primaryContainer = palette.Chosen,
            onPrimaryContainer = palette.OnDark,
            secondaryContainer = palette.FieldHi,
            onSecondaryContainer = palette.OnDark,
            surface = palette.Panel,
            onSurface = palette.OnDark,
            surfaceContainerLow = palette.TimelineBg,
            surfaceContainer = palette.PanelInset,
            surfaceContainerHigh = palette.Field,
            surfaceContainerHighest = palette.FieldHi,
            onSurfaceVariant = palette.OnDarkDim,
            outline = palette.Faint,
            outlineVariant = palette.Line,
            scrim = Color.Black,
        ) else base.copy(
            primary = palette.Navy,
            onPrimary = palette.OnNavy,
            primaryContainer = palette.HomePanel,
            onPrimaryContainer = palette.HomeInk,
            secondaryContainer = palette.HomePanel,
            onSecondaryContainer = palette.HomeInk,
            surface = palette.HomeBg,
            onSurface = palette.HomeInk,
            surfaceContainerLow = palette.HomeDrawer,
            surfaceContainer = palette.Card,
            surfaceContainerHigh = palette.HomePanel,
            surfaceContainerHighest = palette.SheetBg,
            onSurfaceVariant = palette.HomeMid,
            outline = palette.HomeDim,
            outlineVariant = palette.HomeLine,
            scrim = Color.Black,
        )
    }
    val motion = remember { MotionScheme.expressive() }
    MaterialExpressiveTheme(colorScheme = colors, shapes = RenotionShapes, motionScheme = motion, content = content)
}
