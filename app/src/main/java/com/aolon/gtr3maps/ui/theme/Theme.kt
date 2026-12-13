package com.aolon.gtr3maps.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

data class SemanticStatusColors(
    val okBg: Color,
    val okText: Color,
    val warnBg: Color,
    val warnText: Color,
    val errorBg: Color,
    val errorText: Color,
    val cardBorder: Color
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF1D4ED8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = Color(0xFF374151),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF7F8FA),
    onBackground = Color(0xFF111827),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFF1F3F6),
    onSurfaceVariant = Color(0xFF4B5563),
    outline = Color(0xFFD8DCE3),
    outlineVariant = Color(0xFFE5E7EB),
    error = Color(0xFFB91C1C),
    onError = Color(0xFFFFFFFF)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF93C5FD),
    onPrimary = Color(0xFF0F172A),
    primaryContainer = Color(0xFF1E3A8A),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = Color(0xFFD1D5DB),
    onSecondary = Color(0xFF111827),
    background = Color(0xFF0F1216),
    onBackground = Color(0xFFF3F4F6),
    surface = Color(0xFF181D24),
    onSurface = Color(0xFFF3F4F6),
    surfaceVariant = Color(0xFF212730),
    onSurfaceVariant = Color(0xFF9CA3AF),
    outline = Color(0xFF2D3542),
    outlineVariant = Color(0xFF262D38),
    error = Color(0xFFFECACA),
    onError = Color(0xFF7F1D1D)
)

private val LightSemantic = SemanticStatusColors(
    okBg = Color(0xFFDCFCE7),
    okText = Color(0xFF14532D),
    warnBg = Color(0xFFFEF3C7),
    warnText = Color(0xFF78350F),
    errorBg = Color(0xFFFEE2E2),
    errorText = Color(0xFF7F1D1D),
    cardBorder = Color(0xFFD8DCE3)
)

private val DarkSemantic = SemanticStatusColors(
    okBg = Color(0xFF14532D),
    okText = Color(0xFFBBF7D0),
    warnBg = Color(0xFF78350F),
    warnText = Color(0xFFFDE68A),
    errorBg = Color(0xFF7F1D1D),
    errorText = Color(0xFFFECACA),
    cardBorder = Color(0xFF2D3542)
)

val LocalSemanticColors = staticCompositionLocalOf { LightSemantic }

private val AppTypography = Typography(
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
)

@Composable
fun Gtr3BridgeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colors = if (darkTheme) DarkColors else LightColors
    val semantic = if (darkTheme) DarkSemantic else LightSemantic

    CompositionLocalProvider(LocalSemanticColors provides semantic) {
        MaterialTheme(
            colorScheme = colors,
            typography = AppTypography,
            content = content
        )
    }
}
