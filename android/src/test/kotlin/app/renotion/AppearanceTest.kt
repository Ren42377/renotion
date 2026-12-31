package app.renotion

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import app.renotion.fonts.FontName
import app.renotion.ui.theme.Accents
import app.renotion.library.SystemBackground
import app.renotion.ui.theme.Palette
import app.renotion.ui.theme.UiFonts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class AppearanceTest {
    @Test fun adjacentSurfacesAndMorphContentsStayDistinct() {
        for (palette in listOf(monochromePalette(0f), monochromePalette(1f))) {
            val scheme = requireNotNull(palette.systemColors)
            val surfaces = listOf(palette.HomeBg, palette.Card, palette.PanelInset, palette.Field)
            assertEquals(surfaces.size, surfaces.distinct().size)
            assertEquals(palette.HomeBg, palette.PreviewBg)
            assertEquals(palette.Accent, scheme.primary)
            for (bg in listOf(palette.Accent, palette.Card, scheme.secondaryContainer)) {
                val fg = app.renotion.ui.theme.morphInk(bg, scheme.primary, scheme.onPrimary)
                assertTrue(Accents.contrast(fg, bg) >= 4.5f)
            }
        }
    }

    @Test fun paletteCodesUseTheBetterContrastingInk() {
        for (rgb in listOf(0x000000, 0xFFFFFF, 0xE5484D, 0x8634EA, 0xF5DB00)) {
            val background = Color(rgb or 0xFF000000.toInt())
            assertTrue(Accents.contrast(background, app.renotion.ui.editor.panels.textOn(rgb)) >= 4.5f)
        }
    }

    @Test fun previewThemeChangeInvalidatesViewAndSurvivesFrameCopies() {
        val day = app.renotion.engine.PreviewView(0, 1f, 5f, 6f, backgroundArgb = 0xfffafafa.toInt())
        val night = day.copy(backgroundArgb = 0xff000000.toInt())
        assertTrue(day != night)
        assertEquals(night.backgroundArgb, night.copy(timeMs = 150, scale = 2f).backgroundArgb)
        assertEquals(day.dx, night.dx, 0f)
    }

    @Test fun draggingThemePreservesTextContrastBetweenStops() {
        for (i in 0..20) {
            val p = monochromePalette(i / 20f)
            assertTrue(Accents.contrast(p.HomeInk, p.HomeBg) >= 4.5f)
            assertTrue(Accents.contrast(p.HomeMid, p.Card) >= 4.5f)
            assertTrue(Accents.contrast(p.OnAccent, p.Accent) >= 4.5f)
        }
    }

    @Test fun monochromeRemainsLegibleAndGoogleSansIsBundled() {
        assertEquals(Color.Black, monochromePalette(1f).HomeBg)
        assertEquals(Color(0xFF303030), monochromePalette(1f).Card)
        assertEquals(Color(0xFFFAFAFA), monochromePalette(0f).HomeBg)
        for (p in listOf(monochromePalette(0f), monochromePalette(1f))) {
            assertTrue(Accents.contrast(p.HomeInk, p.HomeBg) >= 4.5f)
            assertTrue(Accents.contrast(p.HomeMid, p.Card) >= 4.5f)
            assertTrue(Accents.contrast(p.OnAccent, p.Accent) >= 4.5f)
            assertEquals(p.HomeAccent, p.Accent)
        }
        val res = TestData.project.resolve("android/src/main/res")
        assertTrue(res.resolve("font/google_sans.ttf").length() > 0)
        assertTrue(res.resolve("raw/google_sans_ofl.txt").readText().contains("Google Sans"))
        assertEquals(GoogleSans, UiFonts.typography(androidx.compose.material3.Typography(), GoogleSans).bodyLarge.fontFamily)
    }

    @Test fun migrationRespectsForcedModesAndCustomBrightness() {
        fun mode(saved: String?, bg: SystemBackground, dark: Boolean = false) =
            app.renotion.library.migrateAppearance(saved, bg) { dark }
        assertEquals("system", mode(null, SystemBackground.Adaptive))
        assertEquals("system", mode("system", SystemBackground.Amoled))
        assertEquals("Dark", mode("system", SystemBackground.Black))
        assertEquals("Dark", mode("custom", SystemBackground.White, true))
        assertEquals(app.renotion.ui.theme.Themes.DEFAULT, mode("system", SystemBackground.Light))
    }

    private val dark = Color(0xFF17181B)
    private val accentKeys = setOf("Accent", "AccentLit", "AccentGlow", "AccentDeep", "OnAccent", "HomeAccent", "OnNavyAccent", "SelectionBorder")

    @Test fun theDefaultAccentLeavesEveryPaletteExactlyAsItWas() {
        for ((_, palette) in Palette.BuiltIn) assertSame(palette, Accents.apply(palette, null))
    }

    @Test fun backgroundModesKeepControlsVisibleOnBothSystemThemes() {
        for (systemDark in listOf(true, false)) {
            for (mode in SystemBackground.entries) {
                val dark = mode.dark(systemDark)
                when (mode) {
                    SystemBackground.Adaptive, SystemBackground.Neutral, SystemBackground.Amoled -> assertEquals(systemDark, dark)
                    SystemBackground.Dark, SystemBackground.Black -> assertTrue(dark)
                    SystemBackground.Light, SystemBackground.White -> assertTrue(!dark)
                }
                val base = if (dark) darkColorScheme(primary = Color(0xFF181121)) else lightColorScheme(primary = Color.White)
                val scheme = tintSystemSurfaces(base, dark, mode.neutral, mode == SystemBackground.Amoled)
                if (mode == SystemBackground.Amoled) {
                    val adaptive = tintSystemSurfaces(base, dark)
                    assertEquals(if (dark) Color.Black else adaptive.surface, scheme.surface)
                    assertEquals(if (dark) Color.Black else adaptive.surfaceContainerLowest, scheme.surfaceContainerLowest)
                    assertEquals(adaptive.surfaceContainerLow, scheme.surfaceContainerLow)
                }
                if (mode.neutral) assertEquals(if (dark) Color.Black else Color.White, scheme.surface)
                assertTrue(Accents.contrast(scheme.surface, scheme.surfaceContainerLow) > 1.1f)
                assertTrue(Accents.contrast(scheme.primary, scheme.surfaceContainerLow) >= 4.5f)
                assertTrue(Accents.contrast(scheme.primary, scheme.surfaceContainerHigh) >= 3f)
                assertTrue(Accents.contrast(scheme.primary, scheme.onPrimary) >= 4.5f)
            }
        }
    }

    @Test fun systemSurfacesKeepWallpaperHueAndTextContrast() {
        val blue = Color(0xFF769BFF)
        val green = Color(0xFF4AC680)
        val dark = darkColorScheme(primary = blue, surface = Color.Black)
        val blueSurfaces = tintSystemSurfaces(dark, dark = true)
        val greenSurfaces = tintSystemSurfaces(dark.copy(primary = green), dark = true)
        assertTrue(blueSurfaces.surface.blue > blueSurfaces.surface.green)
        assertTrue(greenSurfaces.surface.green > greenSurfaces.surface.blue)
        assertTrue(blueSurfaces.surface.luminance() in 0.001f..0.1f)
        val light = tintSystemSurfaces(lightColorScheme(primary = green, surface = Color.White), dark = false)
        assertTrue(light.surface.green > light.surface.red && light.surface.luminance() > 0.5f)
        for (scheme in listOf(blueSurfaces, greenSurfaces, light)) {
            for (surface in listOf(scheme.surface, scheme.surfaceContainerLow, scheme.surfaceContainerHigh, scheme.surfaceContainerHighest)) {
                assertTrue(Accents.contrast(scheme.onSurface, surface) >= 4.5f)
                assertTrue(Accents.contrast(scheme.onSurfaceVariant, surface) >= 4.5f)
            }
        }
        assertEquals(blue, blueSurfaces.primary)
    }

    @Test fun systemColorsReachHomeAndEditorWithoutChangingTrackColors() {
        for (dark in listOf(false, true)) {
            val colors = if (dark) darkColorScheme(primary = Color(0xFF9CD68F)) else lightColorScheme(primary = Color(0xFF346632))
            val system = systemPaletteFrom(colors, dark)
            assertEquals(colors.primary, system.HomeAccent)
            assertEquals(colors.primary, system.Accent)
            assertEquals(colors.onPrimary, system.OnAccent)
            assertEquals(colors.surface, system.HomeBg)
            assertEquals(colors.surfaceContainer, system.TopBar)
            assertEquals(colors.onSurface, system.OnDark)
            assertEquals(Palette.Renotion.AudioBar, system.AudioBar)
            assertEquals(Palette.Renotion.TextBar, system.TextBar)
            assertEquals(Palette.Renotion.LayerBar, system.LayerBar)
            val chosen = 0xFF6750A4.toInt()
            val withAccent = Accents.apply(system, chosen)
            assertEquals(Color(chosen), withAccent.Accent)
            assertEquals(Color(chosen), withAccent.HomeAccent)
            assertEquals(system.HomeBg, withAccent.HomeBg)
            assertSame(colors, Palette.from(withAccent.toMap(), withAccent).systemColors)
        }
    }

    @Test fun textOnTheAccentPicksBlackOrWhiteForContrast() {
        assertEquals(dark, Accents.on(Color(0xFFFFD65C)))
        assertEquals(dark, Accents.on(Color.White))
        assertEquals(Color.White, Accents.on(Color(0xFF1F2F8F)))
        assertEquals(Color.White, Accents.on(Color.Black))
        for (preset in Accents.Presets) {
            val c = Color(preset)
            val picked = Accents.on(c)
            val other = if (picked == dark) Color.White else dark
            assertTrue(Accents.contrast(c, picked) >= Accents.contrast(c, other))
            assertTrue("preset ${preset.toUInt().toString(16)} text contrast", Accents.contrast(c, picked) >= 4.5f)
        }
    }

    @Test fun aChosenAccentReachesEveryAccentColourInLightAndDark() {
        for ((name, palette) in Palette.BuiltIn) for (preset in Accents.Presets + 0xFFFFEE00.toInt() + 0xFF202060.toInt()) {
            val c = Color(preset)
            val themed = Accents.apply(palette, preset)
            assertEquals(c, themed.Accent)
            assertEquals(c, themed.HomeAccent)
            assertEquals(Accents.on(c), themed.OnAccent)
            val before = palette.toMap()
            for ((key, colour) in themed.toMap()) if (key !in accentKeys) assertEquals("$name $key", before[key], colour)
            for (key in listOf("AccentLit", "AccentGlow", "AccentDeep", "OnNavyAccent")) {
                val shade = themed.toMap().getValue(key)
                val old = before.getValue(key)
                fun light(x: Color) = (maxOf(x.red, x.green, x.blue) + minOf(x.red, x.green, x.blue)) / 2f
                assertTrue("$name $key keeps its lightness", abs(light(shade) - light(old)) < 0.02f)
            }
        }
    }

    @Test fun theUiFontFallsBackToTheDefaultWhenItsFileIsGone() {
        val regular = File("Inter-Regular.ttf")
        val bold = File("Inter-Bold.ttf")
        val files = mapOf(400 to regular, 700 to bold)
        assertEquals(emptyList<Pair<File, Int>>(), UiFonts.files(null) { regular })
        assertEquals(emptyList<Pair<File, Int>>(), UiFonts.files(FontName("imported", "gone.ttf")) { null })
        assertEquals(listOf(regular to 400, bold to 700), UiFonts.files(FontName("googlefonts", "Inter")) { files[it.weight] })
        assertEquals(listOf(regular to 400), UiFonts.files(FontName("googlefonts", "Bebas Neue")) { regular })
        assertEquals(listOf(regular to 400), UiFonts.files(FontName("imported", "mine.ttf")) { files[it.weight] })
        assertEquals(listOf(regular to 400), UiFonts.files(FontName("googlefonts", "Inter", 700, italic = true)) { if (it.weight == 400 && !it.italic) regular else null })
    }

    @Test fun everyBundledFontIsOfferedOnceAtRegularWeight() {
        val fonts = UiFonts.bundled()
        assertEquals(50, fonts.size)
        assertEquals(fonts.size, fonts.map { it.family }.toSet().size)
        assertTrue(fonts.all { it.source == "googlefonts" && it.weight == 400 && !it.italic })
        assertTrue(fonts.any { it.family == "Hind" } && fonts.any { it.family == "Inter" })
    }
}
