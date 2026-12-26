package com.israeliradio.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.israeliradio.app.R

/** One spacing scale for every screen. */
object Spacing {
    /** Between a page's content and the sides of the screen. */
    val side = 20.dp
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}

/** The app's looks (Settings → Appearance → Theme). WALLPAPER is Android's own colours. */
enum class Look { WALLPAPER, NIGHT, DAY, STUDIO, RETRO, NEON, SEA, BLOCKS;
    /** Whether the look is dark (WALLPAPER follows the light/dark choice). */
    fun isDark(wallpaperDark: Boolean) = when (this) {
        WALLPAPER -> wallpaperDark
        NIGHT, NEON -> true
        else -> false
    }
    companion object { fun of(s: String?) = entries.firstOrNull { it.name == s } ?: NIGHT }
}

/** How station tiles are drawn in a look. */
enum class TileStyle { SQUARE, ROUND, LIST, OUTLINE }

/** The tab bar and the small player in a look's colours. */
@Immutable
data class BarColors(
    val container: Color, val on: Color,
    /** Behind the chosen tab's icon, and the icon on it. */
    val selected: Color, val onSelected: Color,
    val selectedText: Color = on,
    /** Line along the bar's top edge. */
    val line: Color? = null, val lineWidth: Dp = 0.dp,
)

/** What a look adds beyond Material colours, fonts and shapes. */
@Immutable
data class OnAirStyle(
    val look: Look,
    val dark: Boolean,
    /** The now-playing card on Home; null = the station's own colours. */
    val heroBrush: Brush?,
    val onHero: Color,
    /** Behind every screen (a soft glow, a grid); null = plain background. */
    val backdrop: Brush?,
    val corner: Dp,
    /** Outlines on cards and buttons (Studio, Retro, Blocks). */
    val border: Dp,
    val borderColor: Color,
    /** Offset "cut-out" shadow (Retro, Blocks). */
    val hardShadow: Dp,
    /** Neon glow around outlined things. */
    val glow: Boolean,
    val tiles: TileStyle,
    /** Station tiles in each station's own colours. */
    val stationColors: Boolean,
    /** Section titles in capitals with letter spacing. */
    val capsHeaders: Boolean,
    val display: FontFamily,
    /** Numbers in a mono font (Studio). */
    val mono: FontFamily?,
    /** null = Material's own bar. */
    val bar: BarColors? = null,
)

val LocalOnAirStyle = staticCompositionLocalOf { styleFor(Look.WALLPAPER, false) }

// ---------------------------------------------------------------- fonts (bundled, all with Hebrew)

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun variable(res: Int, vararg weights: Int) = FontFamily(
    weights.map { w -> Font(res, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w))) },
)
private val Rubik by lazy { variable(R.font.rubik_variable, 400, 500, 600, 700, 800) }
private val Assistant by lazy { variable(R.font.assistant_variable, 400, 600, 700, 800) }
private val PlexHebrew by lazy {
    FontFamily(
        Font(R.font.plex_hebrew_regular, FontWeight.Normal),
        Font(R.font.plex_hebrew_medium, FontWeight.Medium),
        Font(R.font.plex_hebrew_medium, FontWeight.SemiBold),
        Font(R.font.plex_hebrew_bold, FontWeight.Bold),
    )
}
private val PlexMono by lazy { FontFamily(Font(R.font.plex_mono_medium, FontWeight.Medium)) }
private val SecularOne by lazy { FontFamily(Font(R.font.secular_one, FontWeight.Normal), Font(R.font.secular_one, FontWeight.Bold)) }
private val VarelaRound by lazy { FontFamily(Font(R.font.varela_round, FontWeight.Normal), Font(R.font.varela_round, FontWeight.Bold)) }

// ---------------------------------------------------------------- colours

/** OnAir's own colours, for "My wallpaper" on phones without wallpaper colours (Android 8–11). */
private val BrandLight = lightColorScheme(
    primary = Color(0xFF305DA8), onPrimary = Color.White, primaryContainer = Color(0xFFD7E3FF), onPrimaryContainer = Color(0xFF001B3F),
    secondary = Color(0xFF565E71), onSecondary = Color.White, secondaryContainer = Color(0xFFDAE2F9), onSecondaryContainer = Color(0xFF131C2B),
    tertiary = Color(0xFF705575), onTertiary = Color.White, tertiaryContainer = Color(0xFFFAD8FD), onTertiaryContainer = Color(0xFF28132E),
    background = Color(0xFFF9F9FF), onBackground = Color(0xFF1A1B20), surface = Color(0xFFF9F9FF), onSurface = Color(0xFF1A1B20),
    surfaceVariant = Color(0xFFE0E2EC), onSurfaceVariant = Color(0xFF44474F), outline = Color(0xFF74777F), outlineVariant = Color(0xFFC4C6D0),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF3F3FA), surfaceContainer = Color(0xFFEDEDF4),
    surfaceContainerHigh = Color(0xFFE7E8EE), surfaceContainerHighest = Color(0xFFE2E2E9),
)
private val BrandDark = darkColorScheme(
    primary = Color(0xFFABC7FF), onPrimary = Color(0xFF002F65), primaryContainer = Color(0xFF13448F), onPrimaryContainer = Color(0xFFD7E3FF),
    secondary = Color(0xFFBEC6DC), onSecondary = Color(0xFF283141), secondaryContainer = Color(0xFF3E4759), onSecondaryContainer = Color(0xFFDAE2F9),
    tertiary = Color(0xFFDDBCE0), onTertiary = Color(0xFF3F2844), tertiaryContainer = Color(0xFF573E5C), onTertiaryContainer = Color(0xFFFAD8FD),
    background = Color(0xFF111318), onBackground = Color(0xFFE2E2E9), surface = Color(0xFF111318), onSurface = Color(0xFFE2E2E9),
    surfaceVariant = Color(0xFF44474F), onSurfaceVariant = Color(0xFFC4C6D0), outline = Color(0xFF8E9099), outlineVariant = Color(0xFF44474F),
    surfaceContainerLowest = Color(0xFF0C0E13), surfaceContainerLow = Color(0xFF1A1B20), surfaceContainer = Color(0xFF1E1F25),
    surfaceContainerHigh = Color(0xFF282A2F), surfaceContainerHighest = Color(0xFF33353A),
)

/** A full Material scheme from a look's few colours; the surface steps are mixed from surface and text. */
private fun scheme(
    dark: Boolean, bg: Color, surface: Color, on: Color, onVariant: Color,
    primary: Color, onPrimary: Color, primaryContainer: Color, onPrimaryContainer: Color,
    secondary: Color, secondaryContainer: Color, onSecondaryContainer: Color,
    tertiary: Color, outline: Color, error: Color = if (dark) Color(0xFFFFB4AB) else Color(0xFFBA1A1A),
): ColorScheme {
    fun step(f: Float) = lerp(surface, on, f)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = primary, onPrimary = onPrimary, primaryContainer = primaryContainer, onPrimaryContainer = onPrimaryContainer,
        inversePrimary = primaryContainer,
        secondary = secondary, onSecondary = if (dark) bg else Color.White,
        secondaryContainer = secondaryContainer, onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary, onTertiary = if (dark) bg else Color.White,
        tertiaryContainer = lerp(surface, tertiary, .25f), onTertiaryContainer = on,
        background = bg, onBackground = on, surface = surface, onSurface = on,
        surfaceVariant = step(.10f), onSurfaceVariant = onVariant, surfaceTint = primary,
        inverseSurface = on, inverseOnSurface = surface,
        outline = outline, outlineVariant = lerp(surface, outline, .35f),
        error = error,
        surfaceContainerLowest = if (dark) lerp(surface, Color.Black, .3f) else Color.White,
        surfaceContainerLow = step(.03f), surfaceContainer = step(.06f),
        surfaceContainerHigh = step(.09f), surfaceContainerHighest = step(.13f),
        surfaceDim = step(.05f), surfaceBright = step(.02f), scrim = Color.Black,
    )
}

private fun c(hex: Long) = Color(hex)

/** The look's colour scheme; WALLPAPER uses the phone's own (Android 12+). */
@Composable
private fun schemeFor(look: Look, dark: Boolean): ColorScheme {
    val ctx = LocalContext.current
    return when (look) {
        Look.WALLPAPER -> when {
            Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
            dark -> BrandDark
            else -> BrandLight
        }
        Look.NIGHT -> scheme(true, c(0xFF14122B), c(0xFF17152F), c(0xFFF3F0FF), c(0xFFB9B1D6),
            c(0xFFFFD45C), c(0xFF2A1640), c(0xFF4A2378), c(0xFFFFE9A8),
            c(0xFFC9B6F2), c(0xFF2E2754), c(0xFFE6DEFF), c(0xFF2FB9B9), c(0xFF6E6690))
        Look.DAY -> scheme(false, c(0xFFF5F3FA), c(0xFFFFFFFF), c(0xFF1C1730), c(0xFF5F5875),
            c(0xFF5B2DB5), c(0xFFFFFFFF), c(0xFFE9E0FA), c(0xFF2A1458),
            c(0xFFC23A4A), c(0xFFF0E9FB), c(0xFF2A1458), c(0xFFE8641E), c(0xFF8C84A6))
        Look.STUDIO -> scheme(false, c(0xFFFAFAF7), c(0xFFFAFAF7), c(0xFF111111), c(0xFF555555),
            c(0xFF111111), c(0xFFFAFAF7), c(0xFFE9E9E2), c(0xFF111111),
            c(0xFFE5341D), c(0xFFEDEDE6), c(0xFF111111), c(0xFFE5341D), c(0xFF111111))
        Look.RETRO -> scheme(false, c(0xFFEFDDB8), c(0xFFF7EAD0), c(0xFF3B2618), c(0xFF6B5340),
            c(0xFFB8461F), c(0xFFF7EAD0), c(0xFFE3A72F), c(0xFF3B2618),
            c(0xFF6B7A3A), c(0xFFE8D2A4), c(0xFF3B2618), c(0xFF3F7F7A), c(0xFF3B2618))
        Look.NEON -> scheme(true, c(0xFF05050A), c(0xFF0B0B14), c(0xFFEDEBFF), c(0xFF9C97C2),
            c(0xFF00F0FF), c(0xFF001A1C), c(0xFF0A2E33), c(0xFF9CFBFF),
            c(0xFFFF2BD6), c(0xFF2A0B26), c(0xFFFFB7F0), c(0xFF7CFF6B), c(0xFF00B8C4))
        Look.SEA -> scheme(false, c(0xFFFFFFFF), c(0xFFFFFFFF), c(0xFF0B2D40), c(0xFF4D6573),
            c(0xFF0E5A8A), c(0xFFFFFFFF), c(0xFFD3E9F5), c(0xFF08405F),
            c(0xFFD9663F), c(0xFFF4EFE4), c(0xFF0B2D40), c(0xFF2E8C6A), c(0xFF7E95A3))
        Look.BLOCKS -> scheme(false, c(0xFFFFF6D6), c(0xFFFFFFFF), c(0xFF111111), c(0xFF444444),
            c(0xFF1F5BFF), c(0xFFFFFFFF), c(0xFFFFD400), c(0xFF111111),
            c(0xFFFF3B30), c(0xFFFFEBA0), c(0xFF111111), c(0xFF2BD67B), c(0xFF111111))
    }
}


fun styleFor(look: Look, dark: Boolean): OnAirStyle {
    val lin = { a: Long, b: Long, cc: Long? -> Brush.linearGradient(listOfNotNull(c(a), c(b), cc?.let { c(it) })) }
    return when (look) {
        Look.WALLPAPER -> OnAirStyle(look, dark, null, Color.Unspecified, null, 28.dp, 0.dp, Color.Transparent, 0.dp, false, TileStyle.SQUARE, false, false, FontFamily.Default, null)
        Look.NIGHT -> OnAirStyle(look, true, lin(0xFF5A2A86, 0xFF3A1C5E, 0xFF24163F), Color.White,
            Brush.radialGradient(listOf(c(0x996A35B8), Color.Transparent), radius = 1400f, center = androidx.compose.ui.geometry.Offset(150f, 0f)),
            28.dp, 0.dp, Color.Transparent, 0.dp, false, TileStyle.SQUARE, true, false, Rubik, null,
            BarColors(c(0xFF1E1A3D), c(0xFFF3F0FF), c(0xFFFFD45C), c(0xFF2A1640), c(0xFFFFD45C), c(0x33FFD45C), 1.dp))
        Look.DAY -> OnAirStyle(look, false, lin(0xFFE8641E, 0xFFC23A4A, 0xFF5A2A86), Color.White,
            Brush.radialGradient(listOf(c(0x33E8641E), c(0x1F5A2A86), Color.Transparent), radius = 1300f, center = androidx.compose.ui.geometry.Offset(150f, 0f)),
            28.dp, 0.dp, Color.Transparent, 0.dp, false, TileStyle.SQUARE, true, false, Rubik, null,
            BarColors(Color.White, c(0xFF1C1730), c(0xFFE8641E), Color.White, c(0xFFB04410), c(0x33C23A4A), 1.dp))
        Look.STUDIO -> OnAirStyle(look, false, null, c(0xFF111111), null,
            0.dp, 1.5.dp, c(0xFF111111), 0.dp, false, TileStyle.LIST, false, true, PlexHebrew, PlexMono,
            BarColors(c(0xFFFAFAF7), c(0xFF111111), c(0xFF111111), c(0xFFFAFAF7), c(0xFFC4240F), c(0xFF111111), 1.5.dp))
        Look.RETRO -> OnAirStyle(look, false, Brush.linearGradient(listOf(c(0xFF5A3A24), c(0xFF4A2E1C))), c(0xFFF7EAD0), null,
            22.dp, 3.dp, c(0xFF3B2618), 4.dp, false, TileStyle.ROUND, true, false, SecularOne, null,
            BarColors(c(0xFF4A2E1C), c(0xFFF7EAD0), c(0xFFE3A72F), c(0xFF3B2618), c(0xFFE3A72F), c(0xFF3B2618), 3.dp))
        Look.NEON -> OnAirStyle(look, true, Brush.linearGradient(listOf(c(0xFF120A22), c(0xFF07070F))), c(0xFFEDEBFF),
            Brush.verticalGradient(listOf(c(0x2200F0FF), Color.Transparent, c(0x18FF2BD6))),
            24.dp, 1.dp, c(0xFF00F0FF), 0.dp, true, TileStyle.OUTLINE, true, true, Rubik, null,
            BarColors(c(0xFF07070F), c(0xFFEDEBFF), c(0x3300F0FF), c(0xFF00F0FF), c(0xFF00F0FF), c(0xFF00F0FF), 1.dp))
        Look.SEA -> OnAirStyle(look, false, Brush.linearGradient(listOf(c(0xFF0E5A8A), c(0xFF0A4A73))), Color.White,
            Brush.verticalGradient(0f to c(0xFFD9EEF7), .35f to Color.Transparent),
            24.dp, 0.dp, Color.Transparent, 0.dp, false, TileStyle.LIST, true, false, Assistant, null,
            BarColors(c(0xFF0E5A8A), Color.White, Color.White, c(0xFF0E5A8A), Color.White))
        Look.BLOCKS -> OnAirStyle(look, false, Brush.linearGradient(listOf(c(0xFF1F5BFF), c(0xFF1F5BFF))), Color.White, null,
            20.dp, 3.dp, c(0xFF111111), 4.dp, false, TileStyle.SQUARE, true, false, VarelaRound, null,
            BarColors(c(0xFFFFD400), c(0xFF111111), c(0xFFFF3B30), Color.White, c(0xFF111111), c(0xFF111111), 3.dp))
    }
}

private fun typographyFor(look: Look): Typography {
    val t = Typography()
    val body: FontFamily = when (look) {
        Look.WALLPAPER -> FontFamily.Default
        Look.STUDIO -> PlexHebrew
        Look.SEA -> Assistant
        else -> Rubik
    }
    val display: FontFamily = styleFor(look, false).display
    fun TextStyle.f(fam: FontFamily, w: FontWeight? = null) = copy(fontFamily = fam, fontWeight = w ?: fontWeight)
    val bold = if (look == Look.RETRO || look == Look.BLOCKS) FontWeight.Normal else FontWeight.Bold
    return t.copy(
        displayLarge = t.displayLarge.f(display, bold), displayMedium = t.displayMedium.f(display, bold), displaySmall = t.displaySmall.f(display, bold),
        headlineLarge = t.headlineLarge.f(display, bold), headlineMedium = t.headlineMedium.f(display, bold),
        headlineSmall = t.headlineSmall.f(display, if (bold == FontWeight.Normal) bold else FontWeight.SemiBold),
        titleLarge = t.titleLarge.f(body, FontWeight.SemiBold), titleMedium = t.titleMedium.f(body, FontWeight.SemiBold).copy(fontSize = 17.sp, lineHeight = 24.sp, letterSpacing = 0.sp),
        titleSmall = t.titleSmall.f(body, FontWeight.SemiBold),
        bodyLarge = t.bodyLarge.f(body), bodyMedium = t.bodyMedium.f(body), bodySmall = t.bodySmall.f(body),
        labelLarge = t.labelLarge.copy(fontFamily = body, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
        labelMedium = t.labelMedium.f(body), labelSmall = t.labelSmall.f(body),
    )
}

private fun shapesFor(corner: Dp): Shapes = if (corner == 0.dp) {
    val s = RoundedCornerShape(2.dp)
    Shapes(extraSmall = s, small = s, medium = s, large = s, extraLarge = s)
} else Shapes(
    extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(22.dp), extraLarge = RoundedCornerShape(corner),
)

/**
 * [mode] "SYSTEM"/"LIGHT"/"DARK" (used by "My wallpaper"); [look] one of [Look].
 * Every screen reads Material colours, fonts and shapes; the redesigned ones also read [LocalOnAirStyle].
 */
@Composable
fun OnAirTheme(mode: String = "SYSTEM", look: String = "NIGHT", content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    val l = Look.of(look)
    val wallpaperDark = when (mode) { "LIGHT" -> false; "DARK" -> true; else -> systemDark }
    val dark = l.isDark(wallpaperDark)
    val scheme = schemeFor(l, dark)
    val style = remember(l, dark) { styleFor(l, dark) }
    val typo = remember(l) { typographyFor(l) }
    val shapes = remember(style.corner) { shapesFor(style.corner) }
    CompositionLocalProvider(LocalOnAirStyle provides style) {
        MaterialTheme(colorScheme = scheme, shapes = shapes, typography = typo, content = content)
    }
}
