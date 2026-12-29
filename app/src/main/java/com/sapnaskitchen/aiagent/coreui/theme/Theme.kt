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

// =====================================================================================================================
// Design tokens: Sapna's Kitchen ("Obsidian & Champagne Gold"). Every colour in the app comes from here.
// =====================================================================================================================

/** Raw brand palette. Components never use these directly; they read the scheme / [SkBrand] below. */
object Palette {
    val Gold = Color(0xFFD4AF37)        // Champagne Gold Primary Accent
    val GoldDeep = Color(0xFFB5922B)
    val GoldSoft = Color(0x26D4AF37)
    val WarmSand = Color(0xFFF3E5AB)    // Warm Sand Secondary Accent
    val WarmSandSoft = Color(0x26F3E5AB)
    val Cream = Color(0xFFF8FAFC)       // Crisp Ivory
    val CreamDeep = Color(0xFFE2E8F0)
    val White = Color(0xFFFFFFFF)
    val Ink = Color(0xFF0B0D10)
    val InkSoft = Color(0xFF64748B)
    val Line = Color(0xFFE2E8F0)
    val Night = Color(0xFF0B0D10)       // Rich Obsidian Main Background
    val NightSurface = Color(0xFF15181E) // Deep Charcoal Cards, Sidebars & Nav
    val NightRaised = Color(0xFF1C2028) // Subtle Row Hover
    val NightLine = Color(0xFF22262F)   // Graphite Elevated Surfaces, Inputs & Borders
    val NightInk = Color(0xFFF8FAFC)    // Crisp Ivory Text
    val NightInkSoft = Color(0xFF94A3B8) // Cool Slate Muted Text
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
    onPrimary = Palette.Night,
    primaryContainer = Color(0xFF2B2412),
    onPrimaryContainer = Palette.WarmSand,
    secondary = Palette.WarmSand,
    onSecondary = Palette.Night,
    secondaryContainer = Palette.NightLine,
    onSecondaryContainer = Palette.WarmSand,
    tertiary = Palette.Gold,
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
    hero = Brush.linearGradient(listOf(Palette.NightSurface, Palette.NightRaised, Palette.NightLine)),
    heroOn = Palette.NightInk,
    heroMuted = Palette.WarmSand,
    warm = Brush.linearGradient(listOf(Palette.Gold, Palette.WarmSand)),
    cardBorder = Palette.NightLine,
    shadow = Color.Transparent,
    chart = listOf(Palette.Gold, Palette.WarmSand, Palette.Warning, Palette.Success, Palette.NightInkSoft),
    navBar = Palette.NightSurface,
    navIndicator = Color(0x26D4AF37),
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
fun SkTheme(themeMode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    CompositionLocalProvider(
        LocalStatusColors provides if (dark) DarkStatus else LightStatus,
        LocalBrand provides if (dark) DarkBrand else LightBrand,
    ) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = SkTypography,
            shapes = SkShapes,
            content = content,
        )
    }
}
