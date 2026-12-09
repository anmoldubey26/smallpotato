package com.smallpotato.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFFB86B27),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFE0C2),
    onPrimaryContainer = Color(0xFF3E1F00),
    secondary = Color(0xFF5B8A58),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD9EED6),
    onSecondaryContainer = Color(0xFF133312),
    tertiary = Color(0xFF8C5A46),
    background = Color(0xFFFFFAF2),
    onBackground = Color(0xFF281D16),
    surface = Color(0xFFFFFAF2),
    onSurface = Color(0xFF281D16),
    surfaceVariant = Color(0xFFF3E7D4),
    onSurfaceVariant = Color(0xFF5D4B3C),
    outline = Color(0xFFD4C1A8)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFECA868),
    onPrimary = Color(0xFF452300),
    primaryContainer = Color(0xFF633708),
    onPrimaryContainer = Color(0xFFFFE0C2),
    secondary = Color(0xFF9CD098),
    onSecondary = Color(0xFF133312),
    secondaryContainer = Color(0xFF2C4D2A),
    onSecondaryContainer = Color(0xFFD9EED6),
    tertiary = Color(0xFFDDB6A4),
    background = Color(0xFF1C1612),
    onBackground = Color(0xFFF4EAE0),
    surface = Color(0xFF1C1612),
    onSurface = Color(0xFFF4EAE0),
    surfaceVariant = Color(0xFF2E241D),
    onSurfaceVariant = Color(0xFFD0C0AE),
    outline = Color(0xFF564739)
)

@Composable
fun SmallPotatoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
