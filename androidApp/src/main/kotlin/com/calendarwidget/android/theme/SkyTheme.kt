package com.calendarwidget.android.theme

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.calendarwidget.android.R
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.EntryKind
import com.calendarwidget.shared.model.EntrySource
import kotlin.math.roundToInt

/** The colours of one moment. [top] and [land] carry white text, so keep them dark. */
data class SkyColors(
    val top: Color,
    val horizon: Color,
    val farHills: Color,
    val land: Color,
) {
    fun mix(other: SkyColors, fraction: Float) = SkyColors(
        lerp(top, other.top, fraction),
        lerp(horizon, other.horizon, fraction),
        lerp(farHills, other.farHills, fraction),
        lerp(land, other.land, fraction),
    )
}

/**
 * Every colour in the app and the widget. To restyle the app, change a theme
 * below; to add one, add an entry and its name in strings.xml. ThemeTest checks
 * that text stays readable.
 */
enum class SkyTheme(
    @param:StringRes val label: Int,
    val night: SkyColors,
    val twilight: SkyColors,
    val golden: SkyColors,
    val day: SkyColors,
    /** What clouds pull the sky towards. Dark enough for white text. */
    val overcast: Color,
    val sun: Color,
    /** Buttons, links and countdowns, in light and dark mode. */
    val primary: Color,
    val primaryDark: Color,
    /** Icon tiles for the four sorts of dates. They carry a white icon. */
    val birthday: Color,
    val own: Color,
    val shared: Color,
    val external: Color,
) {
    DAWN(
        label = R.string.theme_dawn,
        night = SkyColors(Color(0xFF0B1036), Color(0xFF2E3A80), Color(0xFF1B2358), Color(0xFF0A0E2C)),
        twilight = SkyColors(Color(0xFF2C2C72), Color(0xFFE07A8B), Color(0xFF56407F), Color(0xFF1A1840)),
        golden = SkyColors(Color(0xFF3B5BA5), Color(0xFFFFC08A), Color(0xFF7A6A9C), Color(0xFF23264F)),
        day = SkyColors(Color(0xFF1D68B8), Color(0xFFA9DDF7), Color(0xFF5C93BD), Color(0xFF17395C)),
        overcast = Color(0xFF55647F),
        sun = Color(0xFFFFC94D),
        primary = Color(0xFF3F4BB8),
        primaryDark = Color(0xFFB4BCFF),
        birthday = Color(0xFFC93A72),
        own = Color(0xFF3F5BD0),
        shared = Color(0xFF7B46C2),
        external = Color(0xFF0E7C74),
    ),
    AURORA(
        label = R.string.theme_aurora,
        night = SkyColors(Color(0xFF051A24), Color(0xFF17806F), Color(0xFF0C3B42), Color(0xFF041318)),
        twilight = SkyColors(Color(0xFF1D2A5C), Color(0xFF9A7BDB), Color(0xFF34457A), Color(0xFF0D1A33)),
        golden = SkyColors(Color(0xFF22607F), Color(0xFFF6D49A), Color(0xFF4D7F86), Color(0xFF0F3140)),
        day = SkyColors(Color(0xFF12708A), Color(0xFFB2EBDD), Color(0xFF4C9C9C), Color(0xFF0D3F48)),
        overcast = Color(0xFF4A6A74),
        sun = Color(0xFFFFE08A),
        primary = Color(0xFF0B6E66),
        primaryDark = Color(0xFF7FE3D0),
        birthday = Color(0xFFB8447F),
        own = Color(0xFF0B7A70),
        shared = Color(0xFF6A55C4),
        external = Color(0xFF2C6FA8),
    ),
    EMBER(
        label = R.string.theme_ember,
        night = SkyColors(Color(0xFF240A18), Color(0xFF7A2136), Color(0xFF4A1428), Color(0xFF190711)),
        twilight = SkyColors(Color(0xFF611838), Color(0xFFF0704A), Color(0xFF8A2A40), Color(0xFF330C1F)),
        golden = SkyColors(Color(0xFFA2331F), Color(0xFFFFCB7D), Color(0xFFB8553A), Color(0xFF4A1519)),
        day = SkyColors(Color(0xFFBE3A20), Color(0xFFFFDDB0), Color(0xFFD27C54), Color(0xFF5E1E1A)),
        overcast = Color(0xFF7C5550),
        sun = Color(0xFFFFD35C),
        primary = Color(0xFFC2331B),
        primaryDark = Color(0xFFFFB4A0),
        birthday = Color(0xFFC0306A),
        own = Color(0xFFC2331B),
        shared = Color(0xFF8A3FA0),
        external = Color(0xFF9A5B00),
    ),
    PAPER(
        label = R.string.theme_paper,
        night = SkyColors(Color(0xFF1B1D22), Color(0xFF454A54), Color(0xFF2E3138), Color(0xFF141519)),
        twilight = SkyColors(Color(0xFF3A3E48), Color(0xFFA9A5AB), Color(0xFF5B5E68), Color(0xFF212328)),
        golden = SkyColors(Color(0xFF555B66), Color(0xFFE6DCCB), Color(0xFF85868B), Color(0xFF2C2F35)),
        day = SkyColors(Color(0xFF5B6675), Color(0xFFE3E7EB), Color(0xFF939CA8), Color(0xFF343A43)),
        overcast = Color(0xFF656B75),
        sun = Color(0xFFF2B544),
        primary = Color(0xFF3A414C),
        primaryDark = Color(0xFFD3D8E0),
        birthday = Color(0xFFB04A3C),
        own = Color(0xFF4A5362),
        shared = Color(0xFF6B5B7E),
        external = Color(0xFF56694F),
    );

    /** Every sky between night and day, because mixing colours well is slow and drawing needs very many. */
    private val steps by lazy { List(STEPS + 1) { mixed(NIGHT + it * (DAY - NIGHT) / STEPS) } }

    /** The sky for a sun this many degrees above the horizon, or below it when negative. */
    fun at(altitude: Double): SkyColors =
        steps[((altitude - NIGHT) / (DAY - NIGHT) * STEPS).roundToInt().coerceIn(0, STEPS)]

    private fun mixed(altitude: Double): SkyColors = when {
        altitude <= NIGHT -> night
        altitude < TWILIGHT -> night.mix(twilight, ((altitude - NIGHT) / (TWILIGHT - NIGHT)).toFloat())
        altitude < GOLDEN -> twilight.mix(golden, ((altitude - TWILIGHT) / (GOLDEN - TWILIGHT)).toFloat())
        altitude < DAY -> golden.mix(day, ((altitude - GOLDEN) / (DAY - GOLDEN)).toFloat())
        else -> day
    }

    fun color(entry: CalendarEntry): Color = when {
        entry.kind == EntryKind.BIRTHDAY -> birthday
        entry.source == EntrySource.SHARED -> shared
        entry.source == EntrySource.EXTERNAL -> external
        else -> own
    }

    companion object {
        private const val NIGHT = -12.0
        private const val TWILIGHT = -4.0
        private const val GOLDEN = 1.0
        private const val DAY = 9.0
        private const val STEPS = 210

        fun named(name: String?): SkyTheme = entries.firstOrNull { it.name == name } ?: DAWN
    }
}
