package com.niro.authentication.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF3355D6),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE3FF),
    onPrimaryContainer = Color(0xFF0B1A6B),
    secondaryContainer = Color(0xFFE3E7FA),
    onSecondaryContainer = Color(0xFF1B2250),
    background = Color(0xFFF6F7FB),
    onBackground = Color(0xFF14161C),
    surface = Color.White,
    onSurface = Color(0xFF14161C),
    surfaceVariant = Color(0xFFE8EAF2),
    onSurfaceVariant = Color(0xFF454A5A),
    outlineVariant = Color(0xFFD5D8E3),
    error = Color(0xFFBA1A1A),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFB4C0FF),
    onPrimary = Color(0xFF0B1A6B),
    primaryContainer = Color(0xFF223AA8),
    onPrimaryContainer = Color(0xFFDDE3FF),
    secondaryContainer = Color(0xFF2A3050),
    onSecondaryContainer = Color(0xFFDDE1FA),
    background = Color(0xFF101218),
    onBackground = Color(0xFFE4E5EC),
    surface = Color(0xFF181A21),
    onSurface = Color(0xFFE4E5EC),
    surfaceVariant = Color(0xFF2A2D38),
    onSurfaceVariant = Color(0xFFC3C6D4),
    outlineVariant = Color(0xFF353846),
    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

/** True black background, so pixels switch off on AMOLED screens. */
private val AmoledColors = DarkColors.copy(
    background = Color.Black,
    surface = Color(0xFF0B0B0E),
    surfaceVariant = Color(0xFF1A1B21),
    outlineVariant = Color(0xFF24252C),
    secondaryContainer = Color(0xFF181B2C),
)

@Composable
fun NiroTheme(dark: Boolean, amoled: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = when {
            dark && amoled -> AmoledColors
            dark -> DarkColors
            else -> LightColors
        },
        content = content,
    )
}
