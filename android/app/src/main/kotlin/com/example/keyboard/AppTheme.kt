package com.example.keyboard

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Hind = FontFamily(
    Font(R.font.hind_siliguri_regular, FontWeight.Normal),
    Font(R.font.hind_siliguri_medium, FontWeight.Medium),
    Font(R.font.hind_siliguri_semibold, FontWeight.SemiBold),
    Font(R.font.hind_siliguri_bold, FontWeight.Bold),
)
private fun type(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = Hind, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)
private val Type = Typography(
    headlineLarge = type(32, 38, FontWeight.SemiBold),
    headlineMedium = type(26, 34, FontWeight.SemiBold),
    titleLarge = type(22, 28, FontWeight.SemiBold),
    titleMedium = type(17, 24, FontWeight.SemiBold),
    titleSmall = type(15, 22, FontWeight.SemiBold),
    bodyLarge = type(16, 24),
    bodyMedium = type(14, 22),
    bodySmall = type(13, 20),
    labelLarge = type(14, 20, FontWeight.SemiBold),
    labelMedium = type(12, 18, FontWeight.Medium),
    labelSmall = type(11, 16, FontWeight.Medium),
)
private val Light = lightColorScheme(
    primary = Color(0xFF0E6E62), onPrimary = Color.White,
    primaryContainer = Color(0xFFE3F2EE), onPrimaryContainer = Color(0xFF0A574E),
    secondary = Color(0xFF0E6E62), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE3F2EE), onSecondaryContainer = Color(0xFF0A574E),
    background = Color(0xFFF7F8FA), onBackground = Color(0xFF101828),
    surface = Color.White, onSurface = Color(0xFF101828),
    surfaceVariant = Color(0xFFEEF1F6), onSurfaceVariant = Color(0xFF475467),
    surfaceContainer = Color(0xFFEEF1F6), surfaceContainerLow = Color(0xFFF4F6F9),
    outline = Color(0xFF677385), outlineVariant = Color(0xFFDDE2EA),
    error = Color(0xFFA32018),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF57D9BF), onPrimary = Color(0xFF04211C),
    primaryContainer = Color(0xFF12302C), onPrimaryContainer = Color(0xFF86E8D4),
    secondary = Color(0xFF57D9BF), onSecondary = Color(0xFF04211C),
    secondaryContainer = Color(0xFF12302C), onSecondaryContainer = Color(0xFF86E8D4),
    background = Color(0xFF0B0F16), onBackground = Color(0xFFF2F6FB),
    surface = Color(0xFF151B24), onSurface = Color(0xFFF2F6FB),
    surfaceVariant = Color(0xFF1D2532), onSurfaceVariant = Color(0xFFB6C2D2),
    surfaceContainer = Color(0xFF1D2532), surfaceContainerLow = Color(0xFF101620),
    outline = Color(0xFF94A3B8), outlineVariant = Color(0xFF2A3441),
    error = Color(0xFFFF9A8F),
)

@Composable
internal fun KeyboardAppTheme(mode: String, content: @Composable () -> Unit) {
    val dark = when (mode) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Type, content = content)
}
