package com.zhhach.mediaplus.desktop.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DesktopDarkColors = darkColorScheme(
    primary = Color(0xFF8BB4FF),
    onPrimary = Color(0xFF0B2552),
    primaryContainer = Color(0xFF1F3B6D),
    onPrimaryContainer = Color(0xFFD9E6FF),
    secondary = Color(0xFF7AD7D2),
    onSecondary = Color(0xFF003735),
    secondaryContainer = Color(0xFF1A4E4C),
    onSecondaryContainer = Color(0xFFC2F3F0),
    tertiary = Color(0xFFF3B8FF),
    background = Color(0xFF101318),
    surface = Color(0xFF151921),
    surfaceVariant = Color(0xFF212632),
    onBackground = Color(0xFFE9EDF5),
    onSurface = Color(0xFFE9EDF5),
    onSurfaceVariant = Color(0xFFB5BECB)
)

private val DesktopLightColors = lightColorScheme(
    primary = Color(0xFF2563EB),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = Color(0xFF0D9488),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCFBF1),
    onSecondaryContainer = Color(0xFF134E4A),
    background = Color(0xFFF7F9FC),
    surface = Color.White,
    surfaceVariant = Color(0xFFEEF2F7)
)

@Composable
fun MediaPlusDesktopTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DesktopDarkColors else DesktopLightColors,
        content = content
    )
}
