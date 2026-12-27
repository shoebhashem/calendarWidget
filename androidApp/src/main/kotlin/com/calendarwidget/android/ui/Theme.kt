package com.calendarwidget.android.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.calendarwidget.android.R
import com.calendarwidget.android.timeline.color
import com.calendarwidget.shared.timeline.SkyTheme

val LocalSkyTheme = staticCompositionLocalOf { SkyTheme.DAWN }

@OptIn(ExperimentalTextApi::class)
val Figtree = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold, FontWeight.ExtraBold).map {
        Font(R.font.figtree, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
    },
)

private val AppTypography = Typography().run {
    fun TextStyle.figtree() = copy(fontFamily = Figtree)
    Typography(
        displayLarge.figtree(), displayMedium.figtree(), displaySmall.figtree(),
        headlineLarge.figtree(), headlineMedium.figtree(), headlineSmall.figtree(),
        titleLarge.figtree(), titleMedium.figtree(), titleSmall.figtree(),
        bodyLarge.figtree(), bodyMedium.figtree(), bodySmall.figtree(),
        labelLarge.figtree(), labelMedium.figtree(), labelSmall.figtree(),
    )
}

/** Light surfaces with a hint of the theme's main colour. */
fun lightColors(theme: SkyTheme): ColorScheme {
    val primary = theme.primary.color
    fun tint(amount: Float) = lerp(Color.White, primary, amount)
    val ink = lerp(Color(0xFF15161A), primary, 0.12f)
    val muted = lerp(Color(0xFF5A5C63), primary, 0.12f)
    return lightColorScheme(
        primary = primary,
        onPrimary = Color.White,
        primaryContainer = tint(0.14f),
        onPrimaryContainer = lerp(primary, Color.Black, 0.4f),
        secondary = muted,
        onSecondary = Color.White,
        secondaryContainer = tint(0.14f),
        onSecondaryContainer = lerp(primary, Color.Black, 0.4f),
        tertiary = muted,
        background = tint(0.02f),
        onBackground = ink,
        surface = tint(0.02f),
        onSurface = ink,
        surfaceVariant = tint(0.09f),
        onSurfaceVariant = muted,
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = tint(0.04f),
        surfaceContainer = tint(0.05f),
        surfaceContainerHigh = tint(0.07f),
        surfaceContainerHighest = tint(0.10f),
        outline = lerp(Color(0xFF85878E), primary, 0.12f),
        outlineVariant = tint(0.16f),
    )
}

fun darkColors(theme: SkyTheme): ColorScheme {
    val primary = theme.primaryDark.color
    fun tint(amount: Float) = lerp(Color(0xFF0E0F13), primary, amount)
    val muted = lerp(Color(0xFFB2B4BB), primary, 0.12f)
    return darkColorScheme(
        primary = primary,
        onPrimary = lerp(theme.primary.color, Color.Black, 0.65f),
        primaryContainer = tint(0.28f),
        onPrimaryContainer = lerp(primary, Color.White, 0.4f),
        secondary = muted,
        onSecondary = Color(0xFF15161A),
        secondaryContainer = tint(0.28f),
        onSecondaryContainer = lerp(primary, Color.White, 0.4f),
        tertiary = muted,
        background = tint(0.03f),
        onBackground = Color(0xFFF1F2F5),
        surface = tint(0.03f),
        onSurface = Color(0xFFF1F2F5),
        surfaceVariant = tint(0.15f),
        onSurfaceVariant = muted,
        surfaceContainerLowest = Color(0xFF0B0C0F),
        surfaceContainerLow = tint(0.06f),
        surfaceContainer = tint(0.08f),
        surfaceContainerHigh = tint(0.12f),
        surfaceContainerHighest = tint(0.16f),
        outline = lerp(Color(0xFF8C8E95), primary, 0.12f),
        outlineVariant = tint(0.2f),
    )
}

@Composable
fun AppTheme(
    theme: SkyTheme = SkyTheme.DAWN,
    dark: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = remember(theme, dark) { if (dark) darkColors(theme) else lightColors(theme) }
    CompositionLocalProvider(LocalSkyTheme provides theme) {
        MaterialTheme(colorScheme = colors, typography = AppTypography, content = content)
    }
}
