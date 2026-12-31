package app.renotion

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.renotion.ui.theme.Am
import app.renotion.ui.theme.Accents
import app.renotion.ui.theme.Palette

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
internal val GoogleSans = FontFamily((400..700 step 100).map { weight ->
    Font(
        R.font.google_sans,
        weight = FontWeight(weight),
        variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
    )
})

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

internal fun monochromePalette(fraction: Float): Palette {
    val t = fraction.coerceIn(0f, 1f)
    fun tone(day: Long, night: Long) = lerp(Color(day), Color(night), t)
    val bg = tone(0xFFFAFAFA, 0xFF000000)
    fun highContrast(surface: Color) = if (Accents.contrast(surface, Color.Black) >= 4.5f) Color.Black else Color.White
    val dark = highContrast(bg) == Color.White
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val card = tone(0xFFE8E8E8, 0xFF303030)
    val variant = tone(0xFFC2C2C2, 0xFF16161A)
    val ink = if (dark) Color.White else Color.Black
    val inverse = if (dark) Color.Black else Color.White
    val primary = if (dark) Color.White else if (t == 0f) Color(0xFF0A0A0A) else Color.Black
    val muted = tone(0xFF444444, 0xFFB7B7BF).takeIf { Accents.contrast(it, card) >= 4.5f } ?: highContrast(card)
    val scheme = base.copy(
        primary = primary, onPrimary = inverse, surfaceTint = primary,
        primaryContainer = tone(0xFFE2E2E2, 0xFF3A3A3A), onPrimaryContainer = ink,
        secondary = tone(0xFF545454, 0xFFB4B4B4), onSecondary = inverse,
        secondaryContainer = tone(0xFFCCCCCC, 0xFF484848), onSecondaryContainer = ink,
        tertiary = tone(0xFF666666, 0xFFAEAEAE), onTertiary = inverse,
        tertiaryContainer = tone(0xFFF2F2F2, 0xFF242424), onTertiaryContainer = ink,
        background = bg, onBackground = ink, surface = tone(0xFFFFFFFF, 0xFF303030), onSurface = ink,
        surfaceDim = bg, surfaceBright = tone(0xFFFFFFFF, 0xFF3F3F3F),
        surfaceVariant = variant, onSurfaceVariant = muted,
        surfaceContainerLowest = bg, surfaceContainerLow = card,
        surfaceContainer = tone(0xFFDEDEDE, 0xFF242424),
        surfaceContainerHigh = tone(0xFFD4D4D4, 0xFF414141),
        surfaceContainerHighest = tone(0xFFC8C8C8, 0xFF515151),
        outline = tone(0xFF666666, 0xFF929292), outlineVariant = tone(0xFFBBBBBB, 0xFF545454),
        inverseSurface = ink, inverseOnSurface = inverse, inversePrimary = inverse,
    )
    return systemPaletteFrom(scheme, dark).copy(
        HomeBg = bg, PreviewBg = bg, TimelineBg = tone(0xFFFFFFFF, 0xFF141416),
        Button = tone(0xFFFFFFFF, 0xFF484848), SheetBg = scheme.surfaceContainer,
        Field = scheme.surfaceContainerHigh, Well = scheme.surfaceContainerHighest,
        HomeDrawer = card, SelectionBorder = primary,
    )
}

@Composable
internal fun ObserveAppearance(settings: app.renotion.library.AppSettings) {
    val system = app.renotion.platform.systemDarkLive()
    val drag = settings.themeDrag
    val target = settings.darkness(system)
    val animated = remember { androidx.compose.animation.core.Animatable(target) }
    androidx.compose.runtime.LaunchedEffect(target, drag, system) {
        if (drag != null) {
            val mid = if (system) 1f else 0f
            animated.snapTo(if (drag < 1f) mid * (1f - drag) else drag - 1f)
            Am.palette = monochromePalette(animated.value)
        } else {
            animated.animateTo(target, androidx.compose.animation.core.tween(220)) {
                Am.palette = monochromePalette(value)
            }
            Am.palette = monochromePalette(target)
        }
    }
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
