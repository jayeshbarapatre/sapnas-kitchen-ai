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
    val secondaryContent: Color,
    val accent: Color,
    val accentContent: Color,
    val neutral: Color,
    val neutralContent: Color,
    val info: Color,
    val infoContent: Color,
    val success: Color,
    val successContent: Color,
    val warning: Color,
    val warningContent: Color,
    val error: Color,
    val errorContent: Color,
)

val DAISY_THEMES: List<DaisyTheme> = listOf(
    DaisyTheme("light", false, Color(0xFFFFFFFF), Color(0xFFF8F8F8), Color(0xFFEEEEEE), Color(0xFF18181B), Color(0xFF422AD5), Color(0xFFE0E7FF), Color(0xFFF43098), Color(0xFFF9E4F0), Color(0xFF00D3BB), Color(0xFF084D49), Color(0xFF09090B), Color(0xFFE4E4E7), Color(0xFF00BAFE), Color(0xFF042E49), Color(0xFF00D390), Color(0xFF004C39), Color(0xFFFCB700), Color(0xFF793205), Color(0xFFFF627D), Color(0xFF4D0218)),
    DaisyTheme("dark", true, Color(0xFF1D232A), Color(0xFF191E24), Color(0xFF15191E), Color(0xFFECF9FF), Color(0xFF605DFF), Color(0xFFEDF1FE), Color(0xFFF43098), Color(0xFFF9E4F0), Color(0xFF00D3BB), Color(0xFF084D49), Color(0xFF09090B), Color(0xFFE4E4E7), Color(0xFF00BAFE), Color(0xFF042E49), Color(0xFF00D390), Color(0xFF004C39), Color(0xFFFCB700), Color(0xFF793205), Color(0xFFFF627D), Color(0xFF4D0218)),
    DaisyTheme("cupcake", false, Color(0xFFFAF7F5), Color(0xFFEFEAE6), Color(0xFFE7E2DF), Color(0xFF291334), Color(0xFF44EBD3), Color(0xFF005D58), Color(0xFFF9CBE5), Color(0xFFA0004A), Color(0xFFFFD6A7), Color(0xFF9F2D00), Color(0xFF262629), Color(0xFFE4E4E7), Color(0xFF00A4F2), Color(0xFF042E49), Color(0xFF00BA7B), Color(0xFF002C21), Color(0xFFEEAF00), Color(0xFF411E03), Color(0xFFFE1C55), Color(0xFF4D0218)),
    DaisyTheme("bumblebee", false, Color(0xFFFFFFFF), Color(0xFFF5F5F5), Color(0xFFE4E4E4), Color(0xFF161616), Color(0xFFFDC700), Color(0xFF733E0A), Color(0xFFFF8904), Color(0xFF7C2808), Color(0xFF000000), Color(0xFFFFFFFF), Color(0xFF433F3A), Color(0xFFE6E4E3), Color(0xFF00BAFE), Color(0xFF014A70), Color(0xFF00D390), Color(0xFF004C39), Color(0xFFFCB700), Color(0xFF793205), Color(0xFFFF6266), Color(0xFF801518)),
    DaisyTheme("emerald", false, Color(0xFFFFFFFF), Color(0xFFE8E8E8), Color(0xFFD1D1D1), Color(0xFF333C4D), Color(0xFF66CC8A), Color(0xFF223D30), Color(0xFF377CFB), Color(0xFFFFFFFF), Color(0xFFF68067), Color(0xFF000000), Color(0xFF333C4D), Color(0xFFF9FAFB), Color(0xFF00B5FF), Color(0xFF000000), Color(0xFF00A96E), Color(0xFF000000), Color(0xFFFFBE00), Color(0xFF000000), Color(0xFFFF5861), Color(0xFF000000)),
    DaisyTheme("corporate", false, Color(0xFFFFFFFF), Color(0xFFE8E8E8), Color(0xFFD1D1D1), Color(0xFF181A2A), Color(0xFF0082CE), Color(0xFFFFFFFF), Color(0xFF61738D), Color(0xFFFFFFFF), Color(0xFF009689), Color(0xFFFFFFFF), Color(0xFF000000), Color(0xFFFFFFFF), Color(0xFF0090B5), Color(0xFFFFFFFF), Color(0xFF00A43B), Color(0xFFFFFFFF), Color(0xFFFDC700), Color(0xFF000000), Color(0xFFFF6266), Color(0xFF000000)),
    DaisyTheme("synthwave", true, Color(0xFF09002F), Color(0xFF120B3D), Color(0xFF1C184B), Color(0xFFA1B1FF), Color(0xFFF861B4), Color(0xFF500323), Color(0xFF71D1FE), Color(0xFF042E49), Color(0xFFFF8904), Color(0xFF421104), Color(0xFF422AD5), Color(0xFFC6D2FF), Color(0xFF00BAFE), Color(0xFF042E49), Color(0xFF00D3BB), Color(0xFF002D2C), Color(0xFFFEDE1C), Color(0xFF733E0A), Color(0xFFEC8C78), Color(0xFF201047)),
    DaisyTheme("retro", false, Color(0xFFECE3CA), Color(0xFFE4D8B4), Color(0xFFDBCA9B), Color(0xFF793205), Color(0xFFFF9FA0), Color(0xFF801518), Color(0xFFB7F6CD), Color(0xFF00642E), Color(0xFFD08700), Color(0xFF793205), Color(0xFF56524C), Color(0xFFD4D0CE), Color(0xFF0082CE), Color(0xFFFEF2C6), Color(0xFF00776F), Color(0xFFFEF2C6), Color(0xFFF34700), Color(0xFFFEF2C6), Color(0xFFFF6266), Color(0xFF7C2808)),
    DaisyTheme("cyberpunk", false, Color(0xFFFFF248), Color(0xFFF7E83A), Color(0xFFE3D40E), Color(0xFF000000), Color(0xFFFF6596), Color(0xFF180408), Color(0xFF00E8FF), Color(0xFF001316), Color(0xFFCE74FF), Color(0xFF0F0517), Color(0xFF111A3B), Color(0xFFFFF248), Color(0xFF00B5FF), Color(0xFF000000), Color(0xFF00A96E), Color(0xFF000000), Color(0xFFFFBE00), Color(0xFF000000), Color(0xFFFF5861), Color(0xFF000000)),
    DaisyTheme("valentine", false, Color(0xFFFCF2F8), Color(0xFFF9E4F0), Color(0xFFF9CBE5), Color(0xFFC5005A), Color(0xFFF43098), Color(0xFFFFFFFF), Color(0xFFAB44FF), Color(0xFFF8F3FD), Color(0xFF71D1FE), Color(0xFF014A70), Color(0xFF830C41), Color(0xFFF9CBE5), Color(0xFF51E8FB), Color(0xFF005889), Color(0xFF5CE8B3), Color(0xFF006044), Color(0xFFFF8904), Color(0xFF421104), Color(0xFFF82834), Color(0xFFFEF2F2)),
    DaisyTheme("halloween", true, Color(0xFF1B1816), Color(0xFF0B0908), Color(0xFF000000), Color(0xFFCDCDCD), Color(0xFFFF8F00), Color(0xFF131616), Color(0xFF7A00C2), Color(0xFFE3D4F6), Color(0xFF42AA00), Color(0xFF000000), Color(0xFF2F1B05), Color(0xFFD2CCC7), Color(0xFF2563EB), Color(0xFFD2E2FF), Color(0xFF18A34A), Color(0xFF000A02), Color(0xFFD97708), Color(0xFF110500), Color(0xFFF35248), Color(0xFF140202)),
    DaisyTheme("garden", false, Color(0xFFE9E7E7), Color(0xFFD4D2D2), Color(0xFFBEBDBD), Color(0xFF100F0F), Color(0xFFFE0075), Color(0xFFFFFFFF), Color(0xFF8E4162), Color(0xFFEAD7DE), Color(0xFF5C7F67), Color(0xFFFFFFFF), Color(0xFF291E00), Color(0xFFE9E7E7), Color(0xFF00B5FF), Color(0xFF000000), Color(0xFF00A96E), Color(0xFF000000), Color(0xFFFFBE00), Color(0xFF000000), Color(0xFFFF5861), Color(0xFF000000)),
    DaisyTheme("forest", true, Color(0xFF1B1717), Color(0xFF161212), Color(0xFF110D0D), Color(0xFFCAC9C9), Color(0xFF1FB854), Color(0xFF000000), Color(0xFF1EB88E), Color(0xFF000C07), Color(0xFF1FB8AB), Color(0xFF010C0B), Color(0xFF19362D), Color(0xFFCDD3D1), Color(0xFF00B5FF), Color(0xFF000000), Color(0xFF00A96E), Color(0xFF000000), Color(0xFFFFBE00), Color(0xFF000000), Color(0xFFFF5861), Color(0xFF000000)),
    DaisyTheme("aqua", true, Color(0xFF1A368B), Color(0xFF162455), Color(0xFF091444), Color(0xFFB8E6FE), Color(0xFF13ECF3), Color(0xFF015355), Color(0xFF966FB3), Color(0xFFF2F0FC), Color(0xFFFFE999), Color(0xFF161309), Color(0xFF05176C), Color(0xFF90BAFF), Color(0xFF2563EB), Color(0xFFD2E2FF), Color(0xFF18A34A), Color(0xFF000A02), Color(0xFFD97708), Color(0xFF431700), Color(0xFFFF7265), Color(0xFF180403)),
    DaisyTheme("lofi", false, Color(0xFFFFFFFF), Color(0xFFF5F5F5), Color(0xFFEBEBEB), Color(0xFF000000), Color(0xFF0D0D0D), Color(0xFFFFFFFF), Color(0xFF1A1919), Color(0xFFFFFFFF), Color(0xFF262626), Color(0xFFFFFFFF), Color(0xFF000000), Color(0xFFFFFFFF), Color(0xFF5FCFDD), Color(0xFF031011), Color(0xFF69FEC3), Color(0xFF04160E), Color(0xFFFFCE69), Color(0xFF170F04), Color(0xFFFF9181), Color(0xFF180706)),
    DaisyTheme("pastel", false, Color(0xFFFFFFFF), Color(0xFFF9FAFB), Color(0xFFE5E6E7), Color(0xFF161616), Color(0xFFE9D4FF), Color(0xFF8000D9), Color(0xFFFECCD2), Color(0xFFC50035), Color(0xFFA3F2CE), Color(0xFF007853), Color(0xFF61738D), Color(0xFFDFE5ED), Color(0xFF51E8FB), Color(0xFF007595), Color(0xFF7AF1A7), Color(0xFF008033), Color(0xFFFFB667), Color(0xFFC93400), Color(0xFFFF9FA0), Color(0xFFBF0004)),
    DaisyTheme("fantasy", false, Color(0xFFFFFFFF), Color(0xFFE8E8E8), Color(0xFFD1D1D1), Color(0xFF1F2937), Color(0xFF6D0076), Color(0xFFE3CEE4), Color(0xFF0075C2), Color(0xFFCFE4F4), Color(0xFFFF8600), Color(0xFF180600), Color(0xFF1F2937), Color(0xFFCDD0D3), Color(0xFF00B5FF), Color(0xFF000000), Color(0xFF00A96E), Color(0xFF000000), Color(0xFFFFBE00), Color(0xFF000000), Color(0xFFFF5861), Color(0xFF000000)),
    DaisyTheme("wireframe", false, Color(0xFFFFFFFF), Color(0xFFF5F5F5), Color(0xFFEBEBEB), Color(0xFF161616), Color(0xFFD4D4D4), Color(0xFF242424), Color(0xFFD4D4D4), Color(0xFF242424), Color(0xFFD4D4D4), Color(0xFF242424), Color(0xFFD4D4D4), Color(0xFF242424), Color(0xFF005889), Color(0xFFB8E6FE), Color(0xFF006044), Color(0xFFA3F2CE), Color(0xFF963B00), Color(0xFFFDE484), Color(0xFF9D0410), Color(0xFFFEC8C8)),
    DaisyTheme("black", true, Color(0xFF000000), Color(0xFF141414), Color(0xFF1B1B1B), Color(0xFFD6D6D6), Color(0xFF3A3A3A), Color(0xFFFFFFFF), Color(0xFF3A3A3A), Color(0xFFFFFFFF), Color(0xFF3A3A3A), Color(0xFFFFFFFF), Color(0xFF3A3A3A), Color(0xFFFFFFFF), Color(0xFF0000FF), Color(0xFFC6DBFF), Color(0xFF028002), Color(0xFFD3E6D0), Color(0xFFFFFF00), Color(0xFF161600), Color(0xFFFF0301), Color(0xFF160000)),
    DaisyTheme("luxury", true, Color(0xFF09090B), Color(0xFF171618), Color(0xFF1E1D1F), Color(0xFFDCA54D), Color(0xFFFFFFFF), Color(0xFF161616), Color(0xFF152747), Color(0xFFCBD0D7), Color(0xFF513448), Color(0xFFDAD3D7), Color(0xFF331800), Color(0xFFFFE7A4), Color(0xFF67C6FF), Color(0xFF040E16), Color(0xFF87D03A), Color(0xFF061001), Color(0xFFE2D563), Color(0xFF121003), Color(0xFFFF6F6F), Color(0xFF160404)),
    DaisyTheme("dracula", true, Color(0xFF282A36), Color(0xFF232530), Color(0xFF1F202A), Color(0xFFF8F8F3), Color(0xFFFF79C6), Color(0xFF16050E), Color(0xFFBD93F9), Color(0xFF0D0815), Color(0xFFFFB86C), Color(0xFF160D04), Color(0xFF414558), Color(0xFFD6D7DB), Color(0xFF8BE9FD), Color(0xFF071316), Color(0xFF51FA7B), Color(0xFF021505), Color(0xFFF1FA8C), Color(0xFF141507), Color(0xFFFF5555), Color(0xFF160202)),
    DaisyTheme("cmyk", false, Color(0xFFFFFFFF), Color(0xFFEEEEEE), Color(0xFFDEDEDE), Color(0xFF161616), Color(0xFF45AEEE), Color(0xFF020B13), Color(0xFFE8488A), Color(0xFF130207), Color(0xFFFFF234), Color(0xFF161401), Color(0xFF1A1A1A), Color(0xFFCBCBCB), Color(0xFF4BA8C0), Color(0xFF020A0D), Color(0xFF823290), Color(0xFFE6D5E9), Color(0xFFEE8134), Color(0xFF130601), Color(0xFFE93F33), Color(0xFF130101)),
    DaisyTheme("autumn", false, Color(0xFFF1F1F1), Color(0xFFDBDBDB), Color(0xFFC5C5C5), Color(0xFF141414), Color(0xFF8C0327), Color(0xFFEDD0D0), Color(0xFFD85251), Color(0xFF110202), Color(0xFFD59B6B), Color(0xFF100904), Color(0xFF826A5C), Color(0xFFE5E0DD), Color(0xFF44ADBB), Color(0xFF020B0D), Color(0xFF499380), Color(0xFF020806), Color(0xFFE97F16), Color(0xFF130600), Color(0xFFD40014), Color(0xFFFFD4D1)),
    DaisyTheme("business", true, Color(0xFF202020), Color(0xFF1C1C1C), Color(0xFF181818), Color(0xFFCDCDCD), Color(0xFF1C4E80), Color(0xFFD0DAE5), Color(0xFF7C909A), Color(0xFF050708), Color(0xFFEA6947), Color(0xFF130402), Color(0xFF23282E), Color(0xFFCECFD0), Color(0xFF0291D5), Color(0xFF000710), Color(0xFF6BB187), Color(0xFF040B07), Color(0xFFDBAE5A), Color(0xFF110B03), Color(0xFFAC3E31), Color(0xFFF2D8D4)),
    DaisyTheme("acid", false, Color(0xFFF8F8F8), Color(0xFFEEEEEE), Color(0xFFE1E1E1), Color(0xFF000000), Color(0xFFFF00FF), Color(0xFF180017), Color(0xFFFF6E00), Color(0xFF180400), Color(0xFFC8FF00), Color(0xFF0F1600), Color(0xFF140151), Color(0xFFC7CADC), Color(0xFF007FFF), Color(0xFF000616), Color(0xFF00FF8A), Color(0xFF001607), Color(0xFFFFE200), Color(0xFF161200), Color(0xFFFF0000), Color(0xFF190000)),
    DaisyTheme("lemonade", false, Color(0xFFF8FDEF), Color(0xFFE1E6D9), Color(0xFFCBCFC3), Color(0xFF151614), Color(0xFF419400), Color(0xFF010800), Color(0xFFBDC000), Color(0xFF0D0E00), Color(0xFFEDD000), Color(0xFF141000), Color(0xFF343300), Color(0xFFD2D3C7), Color(0xFFB1D9E9), Color(0xFF0C1113), Color(0xFFB9DBC6), Color(0xFF0D110E), Color(0xFFD7D3B0), Color(0xFF11100C), Color(0xFFEFC6C2), Color(0xFF140E0E)),
    DaisyTheme("night", true, Color(0xFF0F172A), Color(0xFF0C1425), Color(0xFF0A1120), Color(0xFFC9CBD0), Color(0xFF3ABDF7), Color(0xFF010D15), Color(0xFF818CF8), Color(0xFF060715), Color(0xFFF471B5), Color(0xFF14040C), Color(0xFF1E293B), Color(0xFFCDD0D4), Color(0xFF0CA5E9), Color(0xFF000000), Color(0xFF2FD4BF), Color(0xFF01100D), Color(0xFFF4BF51), Color(0xFF140D02), Color(0xFFFB7085), Color(0xFF150406)),
    DaisyTheme("coffee", true, Color(0xFF261B25), Color(0xFF1E151D), Color(0xFF120A11), Color(0xFFC59F61), Color(0xFFDB924C), Color(0xFF110802), Color(0xFF273E3F), Color(0xFFD0D5D5), Color(0xFF11576D), Color(0xFFD0DBE0), Color(0xFF120C12), Color(0xFFC9C7C9), Color(0xFF8ECAC1), Color(0xFF070F0E), Color(0xFF9DB787), Color(0xFF090C07), Color(0xFFFFD260), Color(0xFF161003), Color(0xFFFC9581), Color(0xFF150806)),
    DaisyTheme("winter", false, Color(0xFFFFFFFF), Color(0xFFF2F7FE), Color(0xFFE3E9F4), Color(0xFF394E6A), Color(0xFF0069FF), Color(0xFFCEE4FF), Color(0xFF463AA2), Color(0xFFD5D7EE), Color(0xFFC148AC), Color(0xFF0E020B), Color(0xFF021431), Color(0xFFC5CBD2), Color(0xFF94E7FB), Color(0xFF081315), Color(0xFF81CFD1), Color(0xFF060F10), Color(0xFFEFD7BC), Color(0xFF14110D), Color(0xFFE58B8B), Color(0xFF120707)),
    DaisyTheme("dim", true, Color(0xFF2A303C), Color(0xFF242933), Color(0xFF20252E), Color(0xFFB2CCD6), Color(0xFF9FE88D), Color(0xFF091307), Color(0xFFFF7D5D), Color(0xFF160503), Color(0xFFC792E9), Color(0xFF0E0813), Color(0xFF1C212B), Color(0xFFB2CCD6), Color(0xFF28EBFF), Color(0xFF011316), Color(0xFF62EFBD), Color(0xFF03140D), Color(0xFFEFD057), Color(0xFF141003), Color(0xFFFFAE9B), Color(0xFF160B09)),
    DaisyTheme("nord", false, Color(0xFFECEFF4), Color(0xFFE5E9F0), Color(0xFFD8DEE9), Color(0xFF2E3440), Color(0xFF5E81AC), Color(0xFF03060B), Color(0xFF81A1C1), Color(0xFF06090D), Color(0xFF88C0D0), Color(0xFF070D10), Color(0xFF4C566A), Color(0xFFD8DEE9), Color(0xFFB48EAD), Color(0xFF0C070B), Color(0xFFA3BE8D), Color(0xFF0A0D07), Color(0xFFEBCB8B), Color(0xFF130F07), Color(0xFFBF616A), Color(0xFF0D0304)),
    DaisyTheme("sunset", true, Color(0xFF121C22), Color(0xFF0E171E), Color(0xFF091319), Color(0xFF9FB9D0), Color(0xFFFF865B), Color(0xFF160603), Color(0xFFFD6F9C), Color(0xFF160409), Color(0xFFB387FA), Color(0xFF0C0615), Color(0xFF1B262C), Color(0xFF94A0A9), Color(0xFF89E0EB), Color(0xFF071213), Color(0xFFADDFAD), Color(0xFF0B120B), Color(0xFFF1C892), Color(0xFF140F08), Color(0xFFFFBBBD), Color(0xFF160D0D)),
    DaisyTheme("caramellatte", false, Color(0xFFFFF7ED), Color(0xFFFEECD3), Color(0xFFFFD6A7), Color(0xFF7C2808), Color(0xFF000000), Color(0xFFFFFFFF), Color(0xFF370A00), Color(0xFFFFD6A7), Color(0xFF8C3F27), Color(0xFFFFD6A7), Color(0xFFC93400), Color(0xFFFFF7ED), Color(0xFF193AB7), Color(0xFFFFD6A7), Color(0xFF006044), Color(0xFFFFD6A7), Color(0xFFFCB700), Color(0xFF793205), Color(0xFFFF6266), Color(0xFF801518)),
    DaisyTheme("abyss", true, Color(0xFF001E29), Color(0xFF00111D), Color(0xFF000611), Color(0xFFFFD6A7), Color(0xFFBDFF00), Color(0xFF427600), Color(0xFFCEBEF4), Color(0xFF564775), Color(0xFF505050), Color(0xFFF8F8F8), Color(0xFF003843), Color(0xFFFFD6A7), Color(0xFF00BAFE), Color(0xFF042E49), Color(0xFF01DF72), Color(0xFF022D14), Color(0xFFFFBF00), Color(0xFF854200), Color(0xFFF04E4F), Color(0xFF690000)),
    DaisyTheme("silk", false, Color(0xFFF7F5F3), Color(0xFFF3EDE9), Color(0xFFE2DDD9), Color(0xFF4B4743), Color(0xFF1C1C29), Color(0xFFE1FF00), Color(0xFF1C1C29), Color(0xFFFF7700), Color(0xFF1C1C29), Color(0xFF00FFF8), Color(0xFF161616), Color(0xFFC2BDB9), Color(0xFF78C8FF), Color(0xFF003162), Color(0xFFAFD89E), Color(0xFF052800), Color(0xFFEFC375), Color(0xFF714900), Color(0xFFFF7878), Color(0xFF800001)),
)

fun findDaisyTheme(name: String?): DaisyTheme =
    DAISY_THEMES.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: DAISY_THEMES[1]

// =====================================================================================================================
// Design tokens built strictly from the active DaisyUI v5 theme. No hardcoded legacy primary colors exist outside DAISY_THEMES.
// =====================================================================================================================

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

private fun luminance(c: Color): Float {
    fun lin(v: Float): Float = if (v <= 0.03928f) v / 12.92f else Math.pow(((v + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
    return 0.2126f * lin(c.red) + 0.7152f * lin(c.green) + 0.0722f * lin(c.blue)
}

private fun contrastRatio(a: Color, b: Color): Float {
    val l1 = luminance(a)
    val l2 = luminance(b)
    val hi = maxOf(l1, l2)
    val lo = minOf(l1, l2)
    return (hi + 0.05f) / (lo + 0.05f)
}

private fun ensureReadable(fg: Color, bg: Color, fallback: Color, baseFallback: Color): Color {
    if (contrastRatio(fg, bg) >= 3.0f) return fg
    return if (contrastRatio(fallback, bg) >= contrastRatio(baseFallback, bg)) fallback else baseFallback
}

private fun daisyStatusColors(d: DaisyTheme): StatusColors {
    val okFg = ensureReadable(d.success, d.base100, d.successContent, d.baseContent)
    val warnFg = ensureReadable(d.warning, d.base100, d.warningContent, d.baseContent)
    val errFg = ensureReadable(d.error, d.base100, d.errorContent, d.baseContent)
    val infoFg = ensureReadable(d.info, d.base100, d.infoContent, d.baseContent)
    return StatusColors(
        successContainer = d.success.copy(alpha = 0.16f),
        onSuccessContainer = okFg,
        warningContainer = d.warning.copy(alpha = 0.16f),
        onWarningContainer = warnFg,
        dangerContainer = d.error.copy(alpha = 0.16f),
        onDangerContainer = errFg,
        infoContainer = d.info.copy(alpha = 0.16f),
        onInfoContainer = infoFg,
        neutralContainer = d.base300,
        onNeutralContainer = d.baseContent.copy(alpha = 0.78f),
        success = okFg,
        warning = warnFg,
        danger = errFg,
    )
}

val LocalStatusColors = staticCompositionLocalOf { daisyStatusColors(DAISY_THEMES[1]) }

/** Brand extras derived solely from the active DaisyUI theme. */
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

private fun daisyBrandTokens(d: DaisyTheme) = BrandTokens(
    hero = Brush.linearGradient(listOf(d.base100, d.base300)),
    heroOn = d.baseContent,
    heroMuted = d.baseContent.copy(alpha = 0.68f),
    warm = Brush.linearGradient(listOf(d.primary, d.secondary)),
    cardBorder = d.base300,
    shadow = Color.Transparent,
    chart = listOf(d.primary, d.secondary, d.accent, d.info, d.success),
    navBar = d.base100,
    navIndicator = d.primary.copy(alpha = 0.16f),
    isDark = d.isDark,
)

val LocalBrand = staticCompositionLocalOf { daisyBrandTokens(DAISY_THEMES[1]) }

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
    val mutedFg = d.baseContent.copy(alpha = 0.72f)
    val onPriCont = ensureReadable(d.primary, d.base100, d.primaryContent, d.baseContent)
    val onSecCont = ensureReadable(d.secondary, d.base100, d.secondaryContent, d.baseContent)
    val onTerCont = ensureReadable(d.accent, d.base100, d.accentContent, d.baseContent)
    val onErrCont = ensureReadable(d.error, d.base100, d.errorContent, d.baseContent)
    val scheme = if (d.isDark) {
        darkColorScheme(
            primary = d.primary,
            onPrimary = d.primaryContent,
            primaryContainer = d.primary.copy(alpha = 0.16f),
            onPrimaryContainer = onPriCont,
            secondary = d.secondary,
            onSecondary = d.secondaryContent,
            secondaryContainer = d.secondary.copy(alpha = 0.16f),
            onSecondaryContainer = onSecCont,
            tertiary = d.accent,
            onTertiary = d.accentContent,
            tertiaryContainer = d.accent.copy(alpha = 0.16f),
            onTertiaryContainer = onTerCont,
            error = d.error,
            onError = d.errorContent,
            errorContainer = d.error.copy(alpha = 0.16f),
            onErrorContainer = onErrCont,
            background = d.base200,
            onBackground = d.baseContent,
            surface = d.base100,
            onSurface = d.baseContent,
            surfaceVariant = d.base300,
            onSurfaceVariant = mutedFg,
            outline = d.base300,
            outlineVariant = d.base300,
            surfaceContainerLowest = d.base200,
            surfaceContainerLow = d.base100,
            surfaceContainer = d.base100,
            surfaceContainerHigh = d.base300,
            surfaceContainerHighest = d.base300,
            inverseSurface = d.neutral,
            inverseOnSurface = d.neutralContent,
            inversePrimary = d.primary,
            scrim = d.neutral,
        )
    } else {
        lightColorScheme(
            primary = d.primary,
            onPrimary = d.primaryContent,
            primaryContainer = d.primary.copy(alpha = 0.16f),
            onPrimaryContainer = onPriCont,
            secondary = d.secondary,
            onSecondary = d.secondaryContent,
            secondaryContainer = d.secondary.copy(alpha = 0.16f),
            onSecondaryContainer = onSecCont,
            tertiary = d.accent,
            onTertiary = d.accentContent,
            tertiaryContainer = d.accent.copy(alpha = 0.16f),
            onTertiaryContainer = onTerCont,
            error = d.error,
            onError = d.errorContent,
            errorContainer = d.error.copy(alpha = 0.16f),
            onErrorContainer = onErrCont,
            background = d.base200,
            onBackground = d.baseContent,
            surface = d.base100,
            onSurface = d.baseContent,
            surfaceVariant = d.base300,
            onSurfaceVariant = mutedFg,
            outline = d.base300,
            outlineVariant = d.base300,
            surfaceContainerLowest = d.base200,
            surfaceContainerLow = d.base100,
            surfaceContainer = d.base100,
            surfaceContainerHigh = d.base300,
            surfaceContainerHighest = d.base300,
            inverseSurface = d.neutral,
            inverseOnSurface = d.neutralContent,
            inversePrimary = d.primary,
            scrim = d.neutral,
        )
    }
    val status = daisyStatusColors(d)
    val brand = daisyBrandTokens(d)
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
