package com.calendarwidget.android

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.calendarwidget.android.theme.SkyTheme
import com.calendarwidget.android.ui.darkColors
import com.calendarwidget.android.ui.lightColors
import org.junit.Assert.assertTrue
import org.junit.Test

/** Keeps text readable when the colours in SkyTheme are changed. */
class ThemeTest {
    private fun check(what: String, text: Color, background: Color, atLeast: Double) {
        val (dark, light) = listOf(text.luminance(), background.luminance()).sorted()
        val contrast = (light + 0.05) / (dark + 0.05)
        assertTrue("$what: contrast is ${"%.1f".format(contrast)}, needs $atLeast", contrast >= atLeast)
    }

    @Test
    fun skyAndGroundCarryWhiteText() = SkyTheme.entries.forEach { theme ->
        for (altitude in -20..30) {
            val sky = theme.at(altitude.toDouble())
            check("$theme sky at $altitude", Color.White, sky.top, 4.5)
            check("$theme cloudy sky at $altitude", Color.White, lerp(sky.top, theme.overcast, 0.5f), 4.5)
            check("$theme ground at $altitude", Color.White, sky.land, 7.0)
        }
    }

    @Test
    fun iconsAndButtonsStandOut() = SkyTheme.entries.forEach { theme ->
        listOf(theme.birthday, theme.own, theme.shared, theme.external).forEach { check("$theme icon", Color.White, it, 4.5) }
        for ((mode, colors) in listOf("light" to lightColors(theme), "dark" to darkColors(theme))) {
            check("$theme $mode link", colors.primary, colors.surface, 4.5)
            check("$theme $mode button", colors.onPrimary, colors.primary, 4.5)
            check("$theme $mode chip", colors.onPrimaryContainer, colors.primaryContainer, 4.5)
            check("$theme $mode small text", colors.onSurfaceVariant, colors.surface, 4.5)
        }
    }
}
