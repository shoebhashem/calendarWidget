package com.calendarwidget.android.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The one strong colour, used for the next date in the app and the widget in both themes. */
val CalendarRed = Color(0xFFD2341B)

private val LightColors = lightColorScheme(
    primary = CalendarRed,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDAD2),
    onPrimaryContainer = Color(0xFF410900),
    secondary = Color(0xFF4A4A4A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDAD2),
    onSecondaryContainer = Color(0xFF410900),
    tertiary = Color(0xFF4A4A4A),
    background = Color.White,
    onBackground = Color(0xFF1A1A1A),
    surface = Color.White,
    onSurface = Color(0xFF1A1A1A),
    surfaceVariant = Color(0xFFEDEDED),
    onSurfaceVariant = Color(0xFF5E5E5E),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF7F7F7),
    surfaceContainer = Color(0xFFF3F3F3),
    surfaceContainerHigh = Color(0xFFEFEFEF),
    surfaceContainerHighest = Color(0xFFE8E8E8),
    outline = Color(0xFF8A8A8A),
    outlineVariant = Color(0xFFDADADA),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFF8A73),
    onPrimary = Color(0xFF3A0A00),
    primaryContainer = Color(0xFF6E1E0E),
    onPrimaryContainer = Color(0xFFFFDAD2),
    secondary = Color(0xFFCFCFCF),
    onSecondary = Color(0xFF1A1A1A),
    secondaryContainer = Color(0xFF6E1E0E),
    onSecondaryContainer = Color(0xFFFFDAD2),
    tertiary = Color(0xFFCFCFCF),
    background = Color(0xFF141414),
    onBackground = Color(0xFFF2F2F2),
    surface = Color(0xFF141414),
    onSurface = Color(0xFFF2F2F2),
    surfaceVariant = Color(0xFF2E2E2E),
    onSurfaceVariant = Color(0xFFB0B0B0),
    surfaceContainerLowest = Color(0xFF0F0F0F),
    surfaceContainerLow = Color(0xFF1C1C1C),
    surfaceContainer = Color(0xFF202020),
    surfaceContainerHigh = Color(0xFF2A2A2A),
    surfaceContainerHighest = Color(0xFF343434),
    outline = Color(0xFF8F8F8F),
    outlineVariant = Color(0xFF3D3D3D),
)

@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, content = content)
}
