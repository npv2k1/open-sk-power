package io.github.npv2k1.openskpower.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import io.github.npv2k1.openskpower.data.ThemeMode

data class SkColors(
    val voltage: Color,
    val current: Color,
    val power: Color,
    val outputOn: Color,
    val outputOff: Color,
    val cvBadge: Color,
    val ccBadge: Color,
    val cpBadge: Color,
    val warning: Color,
    val warningContainer: Color
)

private val DarkSkColors = SkColors(
    voltage = Color(0xFF38BDF8),
    current = Color(0xFFFBBF24),
    power = Color(0xFF34D399),
    outputOn = Color(0xFF10B981),
    outputOff = Color(0xFFEF4444),
    cvBadge = Color(0xFF0EA5E9),
    ccBadge = Color(0xFFF59E0B),
    cpBadge = Color(0xFFA855F7),
    warning = Color(0xFFFBBF24),
    warningContainer = Color(0xFF3B2F0C)
)

private val LightSkColors = SkColors(
    voltage = Color(0xFF0284C7),
    current = Color(0xFFD97706),
    power = Color(0xFF059669),
    outputOn = Color(0xFF059669),
    outputOff = Color(0xFFDC2626),
    cvBadge = Color(0xFF0284C7),
    ccBadge = Color(0xFFD97706),
    cpBadge = Color(0xFF7C3AED),
    warning = Color(0xFFB45309),
    warningContainer = Color(0xFFFEF3C7)
)

val LocalSkColors = staticCompositionLocalOf { LightSkColors }

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF052736),
    primaryContainer = Color(0xFF0C4A6E),
    onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = Color(0xFF34D399),
    onSecondary = Color(0xFF042F1F),
    tertiary = Color(0xFFFBBF24),
    background = Color(0xFF0B1218),
    onBackground = Color(0xFFE2E8F0),
    surface = Color(0xFF111B24),
    onSurface = Color(0xFFE2E8F0),
    surfaceVariant = Color(0xFF1A2835),
    onSurfaceVariant = Color(0xFF94A3B8),
    error = Color(0xFFF87171),
    errorContainer = Color(0xFF450A0A),
    onErrorContainer = Color(0xFFFECACA),
    outline = Color(0xFF334155)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF0284C7),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0F2FE),
    onPrimaryContainer = Color(0xFF082F49),
    secondary = Color(0xFF059669),
    onSecondary = Color.White,
    tertiary = Color(0xFFD97706),
    background = Color(0xFFF4F7FA),
    onBackground = Color(0xFF0F172A),
    surface = Color.White,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE8EEF5),
    onSurfaceVariant = Color(0xFF475569),
    error = Color(0xFFDC2626),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
    outline = Color(0xFFCBD5E1)
)

@Composable
fun OpenSkPowerTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val scheme = if (isDark) DarkColorScheme else LightColorScheme
    val skColors = if (isDark) DarkSkColors else LightSkColors
    CompositionLocalProvider(LocalSkColors provides skColors) {
        MaterialTheme(
            colorScheme = scheme,
            content = content
        )
    }
}
