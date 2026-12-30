package com.sapnaskitchen.aiagent.coreui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sapnaskitchen.aiagent.R
import com.sapnaskitchen.aiagent.domain.model.ThemeMode

@Immutable
data class DaisyTheme(
    val name: String,
    val isDark: Boolean,
    val base100: Color,
    val base200: Color,
    val base300: Color,
    val baseContent: Color,
    val primary: Color,
    val primaryContent: Color,
    val secondary: Color,
    val accent: Color,
    val success: Color,
    val warning: Color,
    val error: Color,
)

val DAISY_THEMES: List<DaisyTheme> = listOf(
    DaisyTheme("light", false, Color(0xFFFFFFFF), Color(0xFFF8F8F8), Color(0xFFEEEEEE), Color(0xFF18181B), Color(0xFF422AD5), Color(0xFFE0E7FF), Color(0xFFF43098), Color(0xFF00D3BB), Color(0xFF00D390), Color(0xFFFCB700), Color(0xFFFF627D)),
    DaisyTheme("dark", true, Color(0xFF1D232A), Color(0xFF191E24), Color(0xFF15191E), Color(0xFFECF9FF), Color(0xFF605DFF), Color(0xFFEDF1FE), Color(0xFFF43098), Color(0xFF00D3BB), Color(0xFF00D390), Color(0xFFFCB700), Color(0xFFFF627D)),
    DaisyTheme("cupcake", false, Color(0xFFFAF7F5), Color(0xFFEFEAE6), Color(0xFFE7E2DF), Color(0xFF291334), Color(0xFF44EBD3), Color(0xFF005D58), Color(0xFFF9CBE5), Color(0xFFFFD6A7), Color(0xFF00BA7B), Color(0xFFEEAF00), Color(0xFFFE1C55)),
    DaisyTheme("bumblebee", false, Color(0xFFFFFFFF), Color(0xFFF5F5F5), Color(0xFFE4E4E4), Color(0xFF161616), Color(0xFFFDC700), Color(0xFF733E0A), Color(0xFFFF8904), Color(0xFF000000), Color(0xFF00D390), Color(0xFFFCB700), Color(0xFFFF6266)),
    DaisyTheme("emerald", false, Color(0xFFFFFFFF), Color(0xFFE8E8E8), Color(0xFFD1D1D1), Color(0xFF333C4D), Color(0xFF66CC8A), Color(0xFF223D30), Color(0xFF377CFB), Color(0xFFF68067), Color(0xFF00A96E), Color(0xFFFFBE00), Color(0xFFFF5861)),
    DaisyTheme("corporate", false, Color(0xFFFFFFFF), Color(0xFFE8E8E8), Color(0xFFD1D1D1), Color(0xFF181A2A), Color(0xFF0082CE), Color(0xFFFFFFFF), Color(0xFF61738D), Color(0xFF009689), Color(0xFF00A43B), Color(0xFFFDC700), Color(0xFFFF6266)),
    DaisyTheme("synthwave", true, Color(0xFF09002F), Color(0xFF120B3D), Color(0xFF1C184B), Color(0xFFA1B1FF), Color(0xFFF861B4), Color(0xFF500323), Color(0xFF71D1FE), Color(0xFFFF8904), Color(0xFF00D3BB), Color(0xFFFEDE1C), Color(0xFFEC8C78)),
    DaisyTheme("retro", false, Color(0xFFECE3CA), Color(0xFFE4D8B4), Color(0xFFDBCA9B), Color(0xFF793205), Color(0xFFFF9FA0), Color(0xFF801518), Color(0xFFB7F6CD), Color(0xFFD08700), Color(0xFF00776F), Color(0xFFF34700), Color(0xFFFF6266)),
    DaisyTheme("cyberpunk", false, Color(0xFFFFF248), Color(0xFFF7E83A), Color(0xFFE3D40E), Color(0xFF000000), Color(0xFFFF6596), Color(0xFF180408), Color(0xFF00E8FF), Color(0xFFCE74FF), Color(0xFF00A96E), Color(0xFFFFBE00), Color(0xFFFF5861)),
    DaisyTheme("valentine", false, Color(0xFFFCF2F8), Color(0xFFF9E4F0), Color(0xFFF9CBE5), Color(0xFFC5005A), Color(0xFFF43098), Color(0xFFFFFFFF), Color(0xFFAB44FF), Color(0xFF71D1FE), Color(0xFF5CE8B3), Color(0xFFFF8904), Color(0xFFF82834)),
    DaisyTheme("halloween", true, Color(0xFF1B1816), Color(0xFF0B0908), Color(0xFF000000), Color(0xFFCDCDCD), Color(0xFFFF8F00), Color(0xFF131616), Color(0xFF7A00C2), Color(0xFF42AA00), Color(0xFF18A34A), Color(0xFFD97708), Color(0xFFF35248)),
    DaisyTheme("garden", false, Color(0xFFE9E7E7), Color(0xFFD4D2D2), Color(0xFFBEBDBD), Color(0xFF100F0F), Color(0xFFFE0075), Color(0xFFFFFFFF), Color(0xFF8E4162), Color(0xFF5C7F67), Color(0xFF00A96E), Color(0xFFFFBE00), Color(0xFFFF5861)),
    DaisyTheme("forest", true, Color(0xFF1B1717), Color(0xFF161212), Color(0xFF110D0D), Color(0xFFCAC9C9), Color(0xFF1FB854), Color(0xFF000000), Color(0xFF1EB88E), Color(0xFF1FB8AB), Color(0xFF00A96E), Color(0xFFFFBE00), Color(0xFFFF5861)),
    DaisyTheme("aqua", true, Color(0xFF1A368B), Color(0xFF162455), Color(0xFF091444), Color(0xFFB8E6FE), Color(0xFF13ECF3), Color(0xFF015355), Color(0xFF966FB3), Color(0xFFFFE999), Color(0xFF18A34A), Color(0xFFD97708), Color(0xFFFF7265)),
    DaisyTheme("lofi", false, Color(0xFFFFFFFF), Color(0xFFF5F5F5), Color(0xFFEBEBEB), Color(0xFF000000), Color(0xFF0D0D0D), Color(0xFFFFFFFF), Color(0xFF1A1919), Color(0xFF262626), Color(0xFF69FEC3), Color(0xFFFFCE69), Color(0xFFFF9181)),
    DaisyTheme("pastel", false, Color(0xFFFFFFFF), Color(0xFFF9FAFB), Color(0xFFE5E6E7), Color(0xFF161616), Color(0xFFE9D4FF), Color(0xFF8000D9), Color(0xFFFECCD2), Color(0xFFA3F2CE), Color(0xFF7AF1A7), Color(0xFFFFB667), Color(0xFFFF9FA0)),
    DaisyTheme("fantasy", false, Color(0xFFFFFFFF), Color(0xFFE8E8E8), Color(0xFFD1D1D1), Color(0xFF1F2937), Color(0xFF6D0076), Color(0xFFE3CEE4), Color(0xFF0075C2), Color(0xFFFF8600), Color(0xFF00A96E), Color(0xFFFFBE00), Color(0xFFFF5861)),
    DaisyTheme("wireframe", false, Color(0xFFFFFFFF), Color(0xFFF5F5F5), Color(0xFFEBEBEB), Color(0xFF161616), Color(0xFFD4D4D4), Color(0xFF242424), Color(0xFFD4D4D4), Color(0xFFD4D4D4), Color(0xFF006044), Color(0xFF963B00), Color(0xFF9D0410)),
    DaisyTheme("black", true, Color(0xFF000000), Color(0xFF141414), Color(0xFF1B1B1B), Color(0xFFD6D6D6), Color(0xFF3A3A3A), Color(0xFFFFFFFF), Color(0xFF3A3A3A), Color(0xFF3A3A3A), Color(0xFF028002), Color(0xFFFFFF00), Color(0xFFFF0301)),
    DaisyTheme("luxury", true, Color(0xFF09090B), Color(0xFF171618), Color(0xFF1E1D1F), Color(0xFFDCA54D), Color(0xFFFFFFFF), Color(0xFF161616), Color(0xFF152747), Color(0xFF513448), Color(0xFF87D03A), Color(0xFFE2D563), Color(0xFFFF6F6F)),
    DaisyTheme("dracula", true, Color(0xFF282A36), Color(0xFF232530), Color(0xFF1F202A), Color(0xFFF8F8F3), Color(0xFFFF79C6), Color(0xFF16050E), Color(0xFFBD93F9), Color(0xFFFFB86C), Color(0xFF51FA7B), Color(0xFFF1FA8C), Color(0xFFFF5555)),
    DaisyTheme("cmyk", false, Color(0xFFFFFFFF), Color(0xFFEEEEEE), Color(0xFFDEDEDE), Color(0xFF161616), Color(0xFF45AEEE), Color(0xFF020B13), Color(0xFFE8488A), Color(0xFFFFF234), Color(0xFF823290), Color(0xFFEE8134), Color(0xFFE93F33)),
    DaisyTheme("autumn", false, Color(0xFFF1F1F1), Color(0xFFDBDBDB), Color(0xFFC5C5C5), Color(0xFF141414), Color(0xFF8C0327), Color(0xFFEDD0D0), Color(0xFFD85251), Color(0xFFD59B6B), Color(0xFF499380), Color(0xFFE97F16), Color(0xFFD40014)),
    DaisyTheme("business", true, Color(0xFF202020), Color(0xFF1C1C1C), Color(0xFF181818), Color(0xFFCDCDCD), Color(0xFF1C4E80), Color(0xFFD0DAE5), Color(0xFF7C909A), Color(0xFFEA6947), Color(0xFF6BB187), Color(0xFFDBAE5A), Color(0xFFAC3E31)),
    DaisyTheme("acid", false, Color(0xFFF8F8F8), Color(0xFFEEEEEE), Color(0xFFE1E1E1), Color(0xFF000000), Color(0xFFFF00FF), Color(0xFF180017), Color(0xFFFF6E00), Color(0xFFC8FF00), Color(0xFF00FF8A), Color(0xFFFFE200), Color(0xFFFF0000)),
    DaisyTheme("lemonade", false, Color(0xFFF8FDEF), Color(0xFFE1E6D9), Color(0xFFCBCFC3), Color(0xFF151614), Color(0xFF419400), Color(0xFF010800), Color(0xFFBDC000), Color(0xFFEDD000), Color(0xFFB9DBC6), Color(0xFFD7D3B0), Color(0xFFEFC6C2)),
    DaisyTheme("night", true, Color(0xFF0F172A), Color(0xFF0C1425), Color(0xFF0A1120), Color(0xFFC9CBD0), Color(0xFF3ABDF7), Color(0xFF010D15), Color(0xFF818CF8), Color(0xFFF471B5), Color(0xFF2FD4BF), Color(0xFFF4BF51), Color(0xFFFB7085)),
    DaisyTheme("coffee", true, Color(0xFF261B25), Color(0xFF1E151D), Color(0xFF120A11), Color(0xFFC59F61), Color(0xFFDB924C), Color(0xFF110802), Color(0xFF273E3F), Color(0xFF11576D), Color(0xFF9DB787), Color(0xFFFFD260), Color(0xFFFC9581)),
    DaisyTheme("winter", false, Color(0xFFFFFFFF), Color(0xFFF2F7FE), Color(0xFFE3E9F4), Color(0xFF394E6A), Color(0xFF0069FF), Color(0xFFCEE4FF), Color(0xFF463AA2), Color(0xFFC148AC), Color(0xFF81CFD1), Color(0xFFEFD7BC), Color(0xFFE58B8B)),
    DaisyTheme("dim", true, Color(0xFF2A303C), Color(0xFF242933), Color(0xFF20252E), Color(0xFFB2CCD6), Color(0xFF9FE88D), Color(0xFF091307), Color(0xFFFF7D5D), Color(0xFFC792E9), Color(0xFF62EFBD), Color(0xFFEFD057), Color(0xFFFFAE9B)),
    DaisyTheme("nord", false, Color(0xFFECEFF4), Color(0xFFE5E9F0), Color(0xFFD8DEE9), Color(0xFF2E3440), Color(0xFF5E81AC), Color(0xFF03060B), Color(0xFF81A1C1), Color(0xFF88C0D0), Color(0xFFA3BE8D), Color(0xFFEBCB8B), Color(0xFFBF616A)),
    DaisyTheme("sunset", true, Color(0xFF121C22), Color(0xFF0E171E), Color(0xFF091319), Color(0xFF9FB9D0), Color(0xFFFF865B), Color(0xFF160603), Color(0xFFFD6F9C), Color(0xFFB387FA), Color(0xFFADDFAD), Color(0xFFF1C892), Color(0xFFFFBBBD)),
    DaisyTheme("caramellatte", false, Color(0xFFFFF7ED), Color(0xFFFEECD3), Color(0xFFFFD6A7), Color(0xFF7C2808), Color(0xFF000000), Color(0xFFFFFFFF), Color(0xFF370A00), Color(0xFF8C3F27), Color(0xFF006044), Color(0xFFFCB700), Color(0xFFFF6266)),
    DaisyTheme("abyss", true, Color(0xFF001E29), Color(0xFF00111D), Color(0xFF000611), Color(0xFFFFD6A7), Color(0xFFBDFF00), Color(0xFF427600), Color(0xFFCEBEF4), Color(0xFF505050), Color(0xFF01DF72), Color(0xFFFFBF00), Color(0xFFF04E4F)),
    DaisyTheme("silk", false, Color(0xFFF7F5F3), Color(0xFFF3EDE9), Color(0xFFE2DDD9), Color(0xFF4B4743), Color(0xFF1C1C29), Color(0xFFE1FF00), Color(0xFF1C1C29), Color(0xFF1C1C29), Color(0xFFAFD89E), Color(0xFFEFC375), Color(0xFFFF7878)),
)

fun findDaisyTheme(name: String?): DaisyTheme =
    DAISY_THEMES.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: DAISY_THEMES[1]

// =====================================================================================================================
// Design tokens: Sapna's Kitchen — 4 Curated Restaurant & Luxury Palettes. Every colour in the app comes from here.
// =====================================================================================================================

/** Raw brand palette. Components never use these directly; they read the scheme / [SkBrand] below. */
object Palette {
    val Gold = Color(0xFFF26B3A)        // Default: Sapna Signature Flame Coral
    val GoldDeep = Color(0xFFD95224)
    val GoldSoft = Color(0x26F26B3A)
    val WarmSand = Color(0xFFFBBF24)    // Warm Saffron Secondary
    val WarmSandSoft = Color(0x26FBBF24)
    val Cream = Color(0xFFF8FAFC)
    val CreamDeep = Color(0xFFE2E8F0)
    val White = Color(0xFFFFFFFF)
    val Ink = Color(0xFF0D0B0A)
    val InkSoft = Color(0xFF64748B)
    val Line = Color(0xFFE2E8F0)
    val Night = Color(0xFF0D0B0A)       // Warm Obsidian Background
    val NightSurface = Color(0xFF161312) // Cards & Nav
    val NightRaised = Color(0xFF1E1917) // Row Hover
    val NightLine = Color(0xFF26211F)   // Borders & Inputs
    val NightInk = Color(0xFFF8FAFC)
    val NightInkSoft = Color(0xFFA8A29E)
    val Success = Color(0xFF10B981)
    val Warning = Color(0xFFF59E0B)
    val Error = Color(0xFFEF4444)
}

private val LightColors = lightColorScheme(
    primary = Palette.Gold,
    onPrimary = Palette.Night,
    primaryContainer = Color(0xFFFDF5D7),
    onPrimaryContainer = Color(0xFF3E2F00),
    secondary = Palette.WarmSand,
    onSecondary = Palette.Night,
    secondaryContainer = Color(0xFFFAF1CE),
    onSecondaryContainer = Color(0xFF3E2F00),
    tertiary = Palette.GoldDeep,
    onTertiary = Palette.Night,
    tertiaryContainer = Color(0xFFFCEBCB),
    onTertiaryContainer = Color(0xFF3D2800),
    error = Palette.Error,
    onError = Palette.White,
    errorContainer = Color(0xFFFFDEDA),
    onErrorContainer = Color(0xFF6E1210),
    background = Palette.Cream,
    onBackground = Palette.Ink,
    surface = Palette.Cream,
    onSurface = Palette.Ink,
    surfaceVariant = Palette.CreamDeep,
    onSurfaceVariant = Palette.InkSoft,
    outline = Color(0xFFCBD5E1),
    outlineVariant = Palette.Line,
    surfaceContainerLowest = Palette.White,
    surfaceContainerLow = Palette.White,
    surfaceContainer = Color(0xFFF8FAFC),
    surfaceContainerHigh = Color(0xFFF1F5F9),
    surfaceContainerHighest = Palette.CreamDeep,
    inverseSurface = Palette.Ink,
    inverseOnSurface = Palette.Cream,
    inversePrimary = Palette.Gold,
    scrim = Color(0xFF000000),
)

private val DarkColors = darkColorScheme(
    primary = Palette.Gold,
    onPrimary = Palette.White,
    primaryContainer = Color(0xFF1E1F3B),
    onPrimaryContainer = Color(0xFFC7D2FE),
    secondary = Palette.WarmSand,
    onSecondary = Palette.Night,
    secondaryContainer = Palette.NightLine,
    onSecondaryContainer = Palette.WarmSand,
    tertiary = Palette.WarmSand,
    onTertiary = Palette.Night,
    tertiaryContainer = Palette.NightLine,
    onTertiaryContainer = Palette.WarmSand,
    error = Palette.Error,
    onError = Palette.White,
    errorContainer = Color(0x26EF4444),
    onErrorContainer = Color(0xFFFCA5A5),
    background = Palette.Night,
    onBackground = Palette.NightInk,
    surface = Palette.NightSurface,
    onSurface = Palette.NightInk,
    surfaceVariant = Palette.NightLine,
    onSurfaceVariant = Palette.NightInkSoft,
    outline = Palette.NightLine,
    outlineVariant = Palette.NightLine,
    surfaceContainerLowest = Palette.Night,
    surfaceContainerLow = Palette.NightSurface,
    surfaceContainer = Palette.NightSurface,
    surfaceContainerHigh = Palette.NightRaised,
    surfaceContainerHighest = Palette.NightLine,
    inverseSurface = Palette.NightInk,
    inverseOnSurface = Palette.Night,
    inversePrimary = Palette.Gold,
    scrim = Color(0xFF000000),
)

/** Semantic status colours that Material's scheme does not provide. */
@Immutable
data class StatusColors(
    val successContainer: Color, val onSuccessContainer: Color,
    val warningContainer: Color, val onWarningContainer: Color,
    val dangerContainer: Color, val onDangerContainer: Color,
    val infoContainer: Color, val onInfoContainer: Color,
    val neutralContainer: Color, val onNeutralContainer: Color,
    val success: Color, val warning: Color, val danger: Color,
)

private val LightStatus = StatusColors(
    successContainer = Color(0xFFDDF3E7), onSuccessContainer = Color(0xFF145C3B),
    warningContainer = Color(0xFFFDF0D5), onWarningContainer = Color(0xFF7A4E00),
    dangerContainer = Color(0xFFFDE1DE), onDangerContainer = Color(0xFF9C1F1B),
    infoContainer = Color(0xFFE4ECFA), onInfoContainer = Color(0xFF234A86),
    neutralContainer = Color(0xFFF3EAE0), onNeutralContainer = Color(0xFF5E544C),
    success = Palette.Success, warning = Palette.Warning, danger = Palette.Error,
)

private val DarkStatus = StatusColors(
    successContainer = Color(0x2610B981), onSuccessContainer = Palette.Success,
    warningContainer = Color(0x26F59E0B), onWarningContainer = Palette.Warning,
    dangerContainer = Color(0x26EF4444), onDangerContainer = Palette.Error,
    infoContainer = Color(0x26F3E5AB), onInfoContainer = Palette.WarmSand,
    neutralContainer = Palette.NightLine, onNeutralContainer = Palette.NightInkSoft,
    success = Palette.Success, warning = Palette.Warning, danger = Palette.Error,
)

val LocalStatusColors = staticCompositionLocalOf { LightStatus }

/** Brand extras: hero gradients, card hairline and shadow tint, chart series. */
@Immutable
data class BrandTokens(
    val hero: Brush,
    val heroOn: Color,
    val heroMuted: Color,
    val warm: Brush,
    val cardBorder: Color,
    val shadow: Color,
    val chart: List<Color>,
    val navBar: Color,
    val navIndicator: Color,
    val isDark: Boolean,
)

private val LightBrand = BrandTokens(
    hero = Brush.linearGradient(listOf(Palette.NightSurface, Palette.NightLine)),
    heroOn = Palette.NightInk,
    heroMuted = Palette.WarmSand,
    warm = Brush.linearGradient(listOf(Palette.Gold, Palette.WarmSand)),
    cardBorder = Palette.Line,
    shadow = Color.Transparent,
    chart = listOf(Palette.Gold, Palette.WarmSand, Palette.Warning, Palette.Success, Palette.InkSoft),
    navBar = Palette.White,
    navIndicator = Color(0xFFFDF5D7),
    isDark = false,
)

private val DarkBrand = BrandTokens(
    hero = Brush.linearGradient(listOf(Palette.NightRaised, Palette.NightSurface, Palette.NightLine)),
    heroOn = Palette.NightInk,
    heroMuted = Palette.WarmSand,
    warm = Brush.linearGradient(listOf(Palette.Gold, Palette.WarmSand)),
    cardBorder = Palette.NightLine,
    shadow = Color.Transparent,
    chart = listOf(Palette.WarmSand, Palette.Gold, Palette.Warning, Palette.Success, Palette.NightInkSoft),
    navBar = Palette.NightSurface,
    navIndicator = Color(0x266366F1),
    isDark = true,
)

val LocalBrand = staticCompositionLocalOf { LightBrand }

/** Shortcut: `SkBrand.tokens.hero` etc. */
object SkBrand {
    val tokens: BrandTokens @Composable @ReadOnlyComposable get() = LocalBrand.current
    val status: StatusColors @Composable @ReadOnlyComposable get() = LocalStatusColors.current
}

// ---------------------------------------------------------------- Typography (DM Sans, bundled offline, OFL)

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun dmSans(weight: Int) = Font(
    R.font.dm_sans, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** The only font family used in the app. Weights: 400 Regular, 500 Medium, 600 SemiBold, 700 Bold. */
val DmSans = FontFamily(dmSans(400), dmSans(500), dmSans(600), dmSans(700))
val SpaceGrotesk = DmSans

/** Centralised typography tokens. Every Material slot below is built from these. */
object SkType {
    val display = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.Bold, fontSize = 40.sp, lineHeight = 46.sp, letterSpacing = (-1.2).sp)
    val screenHeading = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.6).sp)
    val sectionHeading = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 25.sp, letterSpacing = (-0.2).sp)
    val cardTitle = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 23.sp)
    val body = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 23.sp)
    val supporting = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.Normal, fontSize = 14.5.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp)
    val label = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.25.sp)
    val button = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = 0.2.sp)
    val stat = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.6).sp,
        fontFeatureSettings = "tnum")
}

private val SkTypography = Typography().run {
    fun TextStyle.m(w: FontWeight, size: Int, lh: Int, ls: Float = 0f) =
        copy(fontFamily = SpaceGrotesk, fontWeight = w, fontSize = size.sp, lineHeight = lh.sp, letterSpacing = ls.sp)
    copy(
        displayLarge = displayLarge.m(FontWeight.Bold, 52, 58, -1.6f),
        displayMedium = displayMedium.m(FontWeight.Bold, 44, 50, -1.4f),
        displaySmall = SkType.display,
        headlineLarge = headlineLarge.m(FontWeight.Bold, 32, 38, -0.8f),
        headlineMedium = SkType.stat.copy(fontFeatureSettings = null),
        headlineSmall = SkType.screenHeading,
        titleLarge = titleLarge.m(FontWeight.Bold, 22, 28, -0.3f),
        titleMedium = SkType.sectionHeading,
        titleSmall = SkType.cardTitle,
        bodyLarge = bodyLarge.m(FontWeight.Normal, 16, 24),
        bodyMedium = SkType.body,
        bodySmall = SkType.supporting,
        labelLarge = SkType.button,
        labelMedium = labelMedium.m(FontWeight.Medium, 13, 18, 0.2f),
        labelSmall = SkType.label,
    )
}

private val SkShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** Spacing scale used across the app (4-pt grid). */
object Spacing {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val xxxl = 32.dp
    val screen = 20.dp
}

/** Corner radii and elevation. */
object Radius {
    val chip = 999.dp
    val card = 24.dp
    val tile = 18.dp
    val control = 16.dp
}

/** Tabular figures for money and counts. */
val MonoNumberStyle = TextStyle(fontFeatureSettings = "tnum", fontFamily = SpaceGrotesk)

@Composable
fun SkTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    daisyThemeName: String? = null,
    content: @Composable () -> Unit,
) {
    val chosen = daisyThemeName?.takeIf { it.isNotBlank() }?.let { findDaisyTheme(it) }
    val dark = chosen?.isDark ?: when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val d = chosen ?: if (dark) findDaisyTheme("dark") else findDaisyTheme("light")
    val mutedFg = d.baseContent.copy(alpha = 0.68f)
    val bgMain = if (d.isDark) d.base200 else d.base200
    val cardBg = d.base100
    val borderCol = d.base300
    val baseScheme = if (d.isDark) DarkColors else LightColors
    val scheme = baseScheme.copy(
        primary = d.primary,
        onPrimary = d.primaryContent,
        primaryContainer = d.primary.copy(alpha = 0.16f),
        onPrimaryContainer = d.primary,
        secondary = d.secondary,
        onSecondary = d.primaryContent,
        tertiary = d.accent,
        error = d.error,
        background = bgMain,
        onBackground = d.baseContent,
        surface = cardBg,
        onSurface = d.baseContent,
        surfaceVariant = d.base300,
        onSurfaceVariant = mutedFg,
        outline = borderCol,
        outlineVariant = borderCol,
        surfaceContainerLowest = bgMain,
        surfaceContainerLow = cardBg,
        surfaceContainer = cardBg,
        surfaceContainerHigh = d.base300,
        surfaceContainerHighest = d.base300,
    )
    val status = StatusColors(
        successContainer = d.success.copy(alpha = 0.15f),
        onSuccessContainer = d.success,
        warningContainer = d.warning.copy(alpha = 0.15f),
        onWarningContainer = d.warning,
        dangerContainer = d.error.copy(alpha = 0.15f),
        onDangerContainer = d.error,
        infoContainer = d.accent.copy(alpha = 0.15f),
        onInfoContainer = d.accent,
        neutralContainer = d.base300,
        onNeutralContainer = mutedFg,
        success = d.success,
        warning = d.warning,
        danger = d.error,
    )
    val brand = (if (d.isDark) DarkBrand else LightBrand).copy(
        hero = Brush.linearGradient(listOf(d.base100, d.base300)),
        heroOn = d.baseContent,
        heroMuted = mutedFg,
        warm = Brush.linearGradient(listOf(d.primary, d.secondary)),
        cardBorder = borderCol,
        chart = listOf(d.primary, d.secondary, d.accent, d.success, mutedFg),
        navBar = d.base100,
        navIndicator = d.primary.copy(alpha = 0.16f),
        isDark = d.isDark,
    )
    CompositionLocalProvider(
        LocalStatusColors provides status,
        LocalBrand provides brand,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = SkTypography,
            shapes = SkShapes,
            content = content,
        )
    }
}
