package com.cdtp.mobil.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF14594A), onPrimary = Color.White,
    primaryContainer = Color(0xFFCFE6DE), onPrimaryContainer = Color(0xFF06291F),
    secondary = Color(0xFF3F5F54), secondaryContainer = Color(0xFFDCE7E2), onSecondaryContainer = Color(0xFF14241E),
    background = Color(0xFFF5F7F6), onBackground = Color(0xFF17201D),
    surface = Color(0xFFF5F7F6), onSurface = Color(0xFF17201D), onSurfaceVariant = Color(0xFF55635D),
    surfaceContainer = Color(0xFFEBEFED), surfaceContainerHighest = Color.White, surfaceContainerLow = Color.White,
    outline = Color(0xFF7E8C86), outlineVariant = Color(0xFFD3DBD7), error = Color(0xFFB3261E),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF8AD0BA), onPrimary = Color(0xFF00382B),
    primaryContainer = Color(0xFF1C4B3E), onPrimaryContainer = Color(0xFFCFE6DE),
    secondary = Color(0xFFB3CCC2), secondaryContainer = Color(0xFF2B3A34), onSecondaryContainer = Color(0xFFDCE7E2),
    background = Color(0xFF101513), onBackground = Color(0xFFE3E9E6),
    surface = Color(0xFF101513), onSurface = Color(0xFFE3E9E6), onSurfaceVariant = Color(0xFFA5B2AC),
    surfaceContainer = Color(0xFF181F1C), surfaceContainerHighest = Color(0xFF1F2824), surfaceContainerLow = Color(0xFF1A211E),
    outline = Color(0xFF7E8C86), outlineVariant = Color(0xFF34403B), error = Color(0xFFFFB4AB),
)

/** Durum renkleri: iyi ve dikkat. Kötü durum için [ColorScheme.error] kullanılır. */
val ColorScheme.good: Color get() = if (background.red > 0.5f) Color(0xFF1E7A46) else Color(0xFF7BD39B)
val ColorScheme.warn: Color get() = if (background.red > 0.5f) Color(0xFF8F5B00) else Color(0xFFF0BE6A)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
