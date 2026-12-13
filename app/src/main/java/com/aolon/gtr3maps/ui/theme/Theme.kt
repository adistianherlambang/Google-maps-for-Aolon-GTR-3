package com.aolon.gtr3maps.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape

data class SemanticStatusColors(
    val okBg: Color,
    val okText: Color,
    val warnBg: Color,
    val warnText: Color,
    val errorBg: Color,
    val errorText: Color
)

private val FallbackLightColors = lightColorScheme(
    primary = Color(0xFF1D4ED8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCE4FF),
    onPrimaryContainer = Color(0xFF0E296B),
    secondary = Color(0xFF4F5D75),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE3E8F4),
    onSecondaryContainer = Color(0xFF1B2433),
    background = Color(0xFFF6F7FB),
    onBackground = Color(0xFF12151C),
    surface = Color(0xFFF6F7FB),
    onSurface = Color(0xFF12151C),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFEEF1F7),
    surfaceContainerHigh = Color(0xFFE6EAF2),
    onSurfaceVariant = Color(0xFF475061),
    outlineVariant = Color(0xFFD8DEE8),
    error = Color(0xFFB91C1C),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D)
)

private val FallbackDarkColors = darkColorScheme(
    primary = Color(0xFFADC6FF),
    onPrimary = Color(0xFF0F295F),
    primaryContainer = Color(0xFF1E3A7A),
    onPrimaryContainer = Color(0xFFDCE4FF),
    secondary = Color(0xFFB9C4D8),
    onSecondary = Color(0xFF232D3F),
    secondaryContainer = Color(0xFF2D374A),
    onSecondaryContainer = Color(0xFFDCE4F4),
    background = Color(0xFF101319),
    onBackground = Color(0xFFECEEF5),
    surface = Color(0xFF101319),
    onSurface = Color(0xFFECEEF5),
    surfaceContainerLow = Color(0xFF171B23),
    surfaceContainer = Color(0xFF1D222C),
    surfaceContainerHigh = Color(0xFF242A36),
    onSurfaceVariant = Color(0xFFB0B8C7),
    outlineVariant = Color(0xFF2E3645),
    error = Color(0xFFFCA5A5),
    onError = Color(0xFF7F1D1D),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2)
)

private val LightSemantic = SemanticStatusColors(
    okBg = Color(0xFFDCFCE7),
    okText = Color(0xFF14532D),
    warnBg = Color(0xFFFEF3C7),
    warnText = Color(0xFF78350F),
    errorBg = Color(0xFFFEE2E2),
    errorText = Color(0xFF7F1D1D)
)

private val DarkSemantic = SemanticStatusColors(
    okBg = Color(0xFF14532D),
    okText = Color(0xFFBBF7D0),
    warnBg = Color(0xFF78350F),
    warnText = Color(0xFFFDE68A),
    errorBg = Color(0xFF7F1D1D),
    errorText = Color(0xFFFECACA)
)

val LocalSemanticColors = staticCompositionLocalOf { LightSemantic }

private val ExpressiveShapes = Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

private val AppTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 22.sp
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
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp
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
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> FallbackDarkColors
        else -> FallbackLightColors
    }
    val semantic = if (darkTheme) DarkSemantic else LightSemantic

    CompositionLocalProvider(LocalSemanticColors provides semantic) {
        MaterialTheme(
            colorScheme = colors,
            shapes = ExpressiveShapes,
            typography = AppTypography,
            content = content
        )
    }
}
