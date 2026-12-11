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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sapnaskitchen.aiagent.domain.model.ThemeMode

// Brand: warm saffron (primary), curry-leaf green (secondary), turmeric (tertiary).
private val LightColors = lightColorScheme(
    primary = Color(0xFFA8431A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDBCD),
    onPrimaryContainer = Color(0xFF380D00),
    secondary = Color(0xFF2F6A55),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFB2F0D6),
    onSecondaryContainer = Color(0xFF002117),
    tertiary = Color(0xFF7A5A00),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDF9C),
    onTertiaryContainer = Color(0xFF261A00),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFFFAF7),
    onBackground = Color(0xFF221A16),
    surface = Color(0xFFFFFAF7),
    onSurface = Color(0xFF221A16),
    surfaceVariant = Color(0xFFF4DED5),
    onSurfaceVariant = Color(0xFF53433D),
    outline = Color(0xFF85736C),
    outlineVariant = Color(0xFFD8C2BA),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFF1EB),
    surfaceContainer = Color(0xFFFBEBE4),
    surfaceContainerHigh = Color(0xFFF5E5DE),
    surfaceContainerHighest = Color(0xFFEFE0D8),
    inverseSurface = Color(0xFF382E2A),
    inverseOnSurface = Color(0xFFFFEDE6),
    inversePrimary = Color(0xFFFFB597),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB597),
    onPrimary = Color(0xFF5A1B00),
    primaryContainer = Color(0xFF842D06),
    onPrimaryContainer = Color(0xFFFFDBCD),
    secondary = Color(0xFF96D4BA),
    onSecondary = Color(0xFF00382A),
    secondaryContainer = Color(0xFF13513F),
    onSecondaryContainer = Color(0xFFB2F0D6),
    tertiary = Color(0xFFF0C048),
    onTertiary = Color(0xFF402D00),
    tertiaryContainer = Color(0xFF5C4300),
    onTertiaryContainer = Color(0xFFFFDF9C),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF1A120F),
    onBackground = Color(0xFFF1DFD8),
    surface = Color(0xFF1A120F),
    onSurface = Color(0xFFF1DFD8),
    surfaceVariant = Color(0xFF53433D),
    onSurfaceVariant = Color(0xFFD8C2BA),
    outline = Color(0xFFA08D86),
    outlineVariant = Color(0xFF53433D),
    surfaceContainerLowest = Color(0xFF140D0A),
    surfaceContainerLow = Color(0xFF221A16),
    surfaceContainer = Color(0xFF271E1A),
    surfaceContainerHigh = Color(0xFF322824),
    surfaceContainerHighest = Color(0xFF3D332F),
    inverseSurface = Color(0xFFF1DFD8),
    inverseOnSurface = Color(0xFF382E2A),
    inversePrimary = Color(0xFFA8431A),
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
    successContainer = Color(0xFFD4F5DF), onSuccessContainer = Color(0xFF0B5129),
    warningContainer = Color(0xFFFFEBC2), onWarningContainer = Color(0xFF6B4500),
    dangerContainer = Color(0xFFFFDAD6), onDangerContainer = Color(0xFF8C1D18),
    infoContainer = Color(0xFFDCE6FF), onInfoContainer = Color(0xFF1B3F86),
    neutralContainer = Color(0xFFEFE0D8), onNeutralContainer = Color(0xFF53433D),
    success = Color(0xFF1E8A4C), warning = Color(0xFFB7791F), danger = Color(0xFFC62828),
)

private val DarkStatus = StatusColors(
    successContainer = Color(0xFF14432A), onSuccessContainer = Color(0xFFA8EBC1),
    warningContainer = Color(0xFF4D3500), onWarningContainer = Color(0xFFFFD98A),
    dangerContainer = Color(0xFF5C1512), onDangerContainer = Color(0xFFFFB4AB),
    infoContainer = Color(0xFF1C3463), onInfoContainer = Color(0xFFB8CCFF),
    neutralContainer = Color(0xFF3D332F), onNeutralContainer = Color(0xFFD8C2BA),
    success = Color(0xFF6FD69A), warning = Color(0xFFF5C25A), danger = Color(0xFFFF8A80),
)

val LocalStatusColors = staticCompositionLocalOf { LightStatus }

private val SkTypography = Typography().run {
    copy(
        displaySmall = displaySmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
        headlineLarge = headlineLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.25).sp),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        titleSmall = titleSmall.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold),
        labelMedium = labelMedium.copy(fontWeight = FontWeight.Medium),
        bodyLarge = bodyLarge.copy(lineHeight = 24.sp),
        bodyMedium = bodyMedium.copy(lineHeight = 20.sp),
    )
}

private val SkShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** Spacing scale used across the app. */
object Spacing {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val xxxl = 32.dp
    val screen = 16.dp
}

val MonoNumberStyle = TextStyle(fontFeatureSettings = "tnum")

@Composable
fun SkTheme(themeMode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    CompositionLocalProvider(LocalStatusColors provides if (dark) DarkStatus else LightStatus) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = SkTypography,
            shapes = SkShapes,
            content = content,
        )
    }
}
