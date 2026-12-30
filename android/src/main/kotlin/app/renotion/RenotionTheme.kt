package app.renotion

import android.content.Context
import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.renotion.ui.theme.Am
import app.renotion.ui.theme.Accents
import app.renotion.ui.theme.Palette
import app.renotion.library.SystemBackground

private val RenotionShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

private val RenotionType = Typography().let { type ->
    type.copy(
        headlineMedium = type.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = type.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = type.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

internal fun androidSystemPalette(context: Context, systemDark: Boolean, mode: SystemBackground): Palette {
    val dark = mode.dark(systemDark)
    val dynamic = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        runCatching { if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context) }.getOrNull()
    } else null
    val base = dynamic ?: if (dark) darkColorScheme() else lightColorScheme()
    return systemPaletteFrom(tintSystemSurfaces(base, dark, mode.neutral, mode == SystemBackground.Amoled), dark)
}

internal fun tintSystemSurfaces(colors: ColorScheme, dark: Boolean, neutral: Boolean = false, amoled: Boolean = false): ColorScheme {
    // Preserve the lightness steps between surfaces while adding wallpaper hue.
    fun level(night: Int, day: Int): Color {
        val v = if (dark) night else day
        val gray = Color(v, v, v)
        if (neutral) return gray
        val toned = lerp(gray, Accents.shade(colors.primary, gray), if (dark) 0.32f else 0.24f)
        return if (Accents.contrast(toned, colors.onSurface) >= 4.5f &&
            Accents.contrast(toned, colors.onSurfaceVariant) >= 4.5f
        ) toned else gray
    }
    val pure = neutral || (amoled && dark)
    val background = if (pure) {
        if (dark) Color.Black else Color.White
    } else level(16, 250)
    val card = level(40, 232)
    val panel = level(55, 219)
    val primary = Accents.visibleOn(colors.primary, background, card, panel)
    return colors.copy(
        primary = primary,
        onPrimary = if (Accents.contrast(primary, colors.onPrimary) >= 4.5f) colors.onPrimary else Accents.on(primary),
        surface = background,
        surfaceDim = if (dark) background else level(10, 207),
        surfaceBright = if (dark) level(69, 250) else background,
        surfaceContainerLowest = if (pure) background else level(9, 255),
        surfaceContainerLow = card,
        surfaceContainer = level(47, 226),
        surfaceContainerHigh = panel,
        surfaceContainerHighest = level(65, 210),
    )
}

internal fun systemPaletteFrom(colors: ColorScheme, dark: Boolean): Palette {
    val base = if (dark) Palette.Dark else Palette.Renotion
    val press = colors.onSurface.copy(alpha = if (dark) 0.12f else 0.08f)
    return base.copy(
        systemColors = colors,
        TopBar = colors.surfaceContainer,
        PreviewBg = colors.surfaceContainerLowest,
        TimelineBg = colors.surfaceContainerHigh,
        Panel = colors.surfaceContainerLow,
        PanelInset = colors.surfaceContainer,
        Button = colors.surfaceContainerHigh,
        Field = colors.surfaceContainerHigh,
        FieldHi = colors.surfaceContainerHighest,
        Chosen = colors.secondaryContainer,
        Well = colors.surfaceContainerLowest,
        Deepest = colors.surfaceDim,
        Line = colors.outlineVariant,
        MenuLine = colors.outlineVariant,
        KeyDigit = colors.surfaceContainerHigh,
        KeySymbol = colors.secondaryContainer,
        PressEditor = press,
        OnDark = colors.onSurface,
        OnDarkDim = colors.onSurfaceVariant,
        Caption = colors.onSurfaceVariant,
        Faint = colors.outline,
        Inactive = colors.onSurface.copy(alpha = 0.38f),
        Accent = colors.primary,
        AccentLit = colors.primary,
        AccentGlow = colors.primaryContainer,
        AccentDeep = colors.primaryContainer,
        OnAccent = colors.onPrimary,
        Cool = colors.tertiary,
        CoolDeep = colors.tertiaryContainer,
        HomeBg = colors.surface,
        Card = colors.surfaceContainerLow,
        SheetBg = colors.surfaceContainerHigh,
        Navy = colors.primary,
        HomeAccent = colors.primary,
        OnNavy = colors.onPrimary,
        OnNavyAccent = colors.onPrimary,
        NavyHi = colors.primary,
        NavyLine = colors.outline,
        HomeInk = colors.onSurface,
        HomeMid = colors.onSurfaceVariant,
        HomeDim = colors.onSurfaceVariant,
        HomeFaint = colors.outline,
        HomeLine = colors.outlineVariant,
        HomePanel = colors.secondaryContainer,
        HomeDrawer = colors.surfaceContainer,
        SwitchOff = colors.surfaceContainerHighest,
        Thumb = colors.outline,
        MenuScrim = colors.surface.copy(alpha = 0.86f),
        PressHome = press,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RenotionTheme(editor: Boolean, content: @Composable () -> Unit) {
    val palette = Am.palette
    val light = if (editor) Am.editorIsLight else Am.homeIsLight
    val colors = remember(palette, editor, light) {
        val system = palette.systemColors
        val base = system ?: if (light) lightColorScheme() else darkColorScheme()
        if (system != null) system.copy(
            primary = if (editor) palette.Accent else palette.HomeAccent,
            onPrimary = palette.OnAccent,
        ) else if (editor) base.copy(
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
            surfaceContainerLowest = palette.Deepest,
            onSurfaceVariant = palette.OnDarkDim,
            outline = palette.Faint,
            outlineVariant = palette.Line,
            scrim = Color.Black,
        ) else base.copy(
            primary = palette.HomeAccent,
            onPrimary = if (palette.HomeAccent == palette.Navy) palette.OnNavy else Accents.on(palette.HomeAccent),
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
    val editorMotion = remember { MotionScheme.standard() }
    MaterialExpressiveTheme(
        colorScheme = colors,
        typography = RenotionType,
        shapes = RenotionShapes,
        motionScheme = if (editor) editorMotion else motion,
        content = content,
    )
}
