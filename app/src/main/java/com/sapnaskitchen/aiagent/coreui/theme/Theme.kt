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
// Design tokens: Sapna's Kitchen v2 ("Chili & Cream"). Every colour in the app comes from here.
// =====================================================================================================================

/** Raw brand palette. Components never use these directly; they read the scheme / [SkBrand] below. */
object Palette {
    val Chili = Color(0xFFF26B3A)       // Delivo Coral-Orange
    val ChiliDeep = Color(0xFFD95224)
    val ChiliSoft = Color(0xFFFFEDE5)
    val Orange = Color(0xFFF4A974)      // Delivo Soft Peach
    val OrangeSoft = Color(0xFFFFF1E8)
    val Cream = Color(0xFFF8F9FA)       // Delivo Off-White Canvas
    val CreamDeep = Color(0xFFF4F5F7)   // Delivo Soft Cool-Gray Card
    val White = Color(0xFFFFFFFF)
    val Ink = Color(0xFF0A0A0A)         // Delivo Pitch Black Ink
    val InkSoft = Color(0xFF6B7280)
    val Line = Color(0xFFEAECEF)
    val Night = Color(0xFF0A0A0A)       // Delivo Pure Dark Mode
    val NightSurface = Color(0xFF141416)
    val NightRaised = Color(0xFF1E1E22)
    val NightLine = Color(0xFF27272A)
    val NightInk = Color(0xFFFAFAFA)
    val NightInkSoft = Color(0xFFA1A1AA)
    val Success = Color(0xFF16A34A)
    val Warning = Color(0xFFD97706)
    val Error = Color(0xFFEF4444)
}

private val LightColors = lightColorScheme(
    primary = Palette.Chili,
    onPrimary = Palette.White,
    primaryContainer = Palette.ChiliSoft,
    onPrimaryContainer = Color(0xFF5A0F0F),
    secondary = Palette.Orange,
    onSecondary = Palette.White,
    secondaryContainer = Palette.OrangeSoft,
    onSecondaryContainer = Color(0xFF5C2A08),
    tertiary = Color(0xFF8A5A12),
    onTertiary = Palette.White,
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
    outline = Color(0xFFD9CABB),
    outlineVariant = Palette.Line,
    surfaceContainerLowest = Palette.White,
    surfaceContainerLow = Palette.White,
    surfaceContainer = Color(0xFFFFFBF6),
    surfaceContainerHigh = Color(0xFFFBF1E6),
    surfaceContainerHighest = Palette.CreamDeep,
    inverseSurface = Palette.Ink,
    inverseOnSurface = Palette.Cream,
    inversePrimary = Color(0xFFFF8A7A),
    scrim = Color(0xFF000000),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFF6B5E),
    onPrimary = Color(0xFF3B0605),
    primaryContainer = Color(0xFF5E1714),
    onPrimaryContainer = Color(0xFFFFDAD4),
    secondary = Color(0xFFFF9A5C),
    onSecondary = Color(0xFF3F1800),
    secondaryContainer = Color(0xFF4A2410),
    onSecondaryContainer = Color(0xFFFFDCC7),
    tertiary = Color(0xFFF2C15F),
    onTertiary = Color(0xFF3D2800),
    tertiaryContainer = Color(0xFF4A3510),
    onTertiaryContainer = Color(0xFFFCEBCB),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF4A0606),
    errorContainer = Color(0xFF5C1512),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Palette.Night,
    onBackground = Palette.NightInk,
    surface = Palette.Night,
    onSurface = Palette.NightInk,
    surfaceVariant = Palette.NightRaised,
    onSurfaceVariant = Palette.NightInkSoft,
    outline = Color(0xFF51473F),
    outlineVariant = Palette.NightLine,
    surfaceContainerLowest = Color(0xFF110E0C),
    surfaceContainerLow = Palette.NightSurface,
    surfaceContainer = Color(0xFF27221F),
    surfaceContainerHigh = Palette.NightRaised,
    surfaceContainerHighest = Color(0xFF38312C),
    inverseSurface = Palette.NightInk,
    inverseOnSurface = Palette.Night,
    inversePrimary = Palette.Chili,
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
    successContainer = Color(0xFF173A2A), onSuccessContainer = Color(0xFF8FE0B5),
    warningContainer = Color(0xFF453214), onWarningContainer = Color(0xFFF7D08A),
    dangerContainer = Color(0xFF4D1A17), onDangerContainer = Color(0xFFFFAFA7),
    infoContainer = Color(0xFF1D2C45), onInfoContainer = Color(0xFFB4CBF2),
    neutralContainer = Color(0xFF332D29), onNeutralContainer = Color(0xFFCFC3B8),
    success = Color(0xFF5ACB91), warning = Color(0xFFF2C15F), danger = Color(0xFFFF8A80),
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
    hero = Brush.linearGradient(listOf(Color(0xFFB71F1F), Palette.Chili, Color(0xFFDB4A2B))),
    heroOn = Palette.White,
    heroMuted = Color(0xFFFFD9D2),
    warm = Brush.linearGradient(listOf(Palette.Orange, Color(0xFFF29A4A))),
    cardBorder = Palette.Line,
    shadow = Color(0x332B1A10),
    chart = listOf(Palette.Chili, Palette.Orange, Palette.Warning, Palette.Success, Color(0xFF8C6A5A)),
    navBar = Palette.White,
    navIndicator = Palette.ChiliSoft,
    isDark = false,
)

private val DarkBrand = BrandTokens(
    hero = Brush.linearGradient(listOf(Color(0xFF5E1714), Color(0xFF7A1D18), Color(0xFF8A3418))),
    heroOn = Color(0xFFFFF3EE),
    heroMuted = Color(0xFFE8B7AE),
    warm = Brush.linearGradient(listOf(Color(0xFF7A3A12), Color(0xFF8C4A1C))),
    cardBorder = Palette.NightLine,
    shadow = Color(0x66000000),
    chart = listOf(Color(0xFFFF6B5E), Color(0xFFFF9A5C), Color(0xFFF2C15F), Color(0xFF5ACB91), Color(0xFFC9A796)),
    navBar = Palette.NightSurface,
    navIndicator = Color(0xFF5E1714),
    isDark = true,
)

val LocalBrand = staticCompositionLocalOf { LightBrand }

/** Shortcut: `SkBrand.tokens.hero` etc. */
object SkBrand {
    val tokens: BrandTokens @Composable @ReadOnlyComposable get() = LocalBrand.current
    val status: StatusColors @Composable @ReadOnlyComposable get() = LocalStatusColors.current
}

// ---------------------------------------------------------------- Typography (Space Grotesk, bundled offline, OFL)

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun spaceGrotesk(weight: Int) = Font(
    R.font.space_grotesk, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** The only font family used in the app. Weights: 400 Regular, 500 Medium, 600 SemiBold, 700 Bold. */
val SpaceGrotesk = FontFamily(spaceGrotesk(400), spaceGrotesk(500), spaceGrotesk(600), spaceGrotesk(700))

/** Centralised typography tokens. Every Material slot below is built from these. */
object SkType {
    val display = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.Bold, fontSize = 40.sp, lineHeight = 46.sp, letterSpacing = (-1.2).sp)
    val screenHeading = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.6).sp)
    val sectionHeading = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp, letterSpacing = (-0.2).sp)
    val cardTitle = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp)
    val body = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp)
    val supporting = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.1.sp)
    val label = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.3.sp)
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
