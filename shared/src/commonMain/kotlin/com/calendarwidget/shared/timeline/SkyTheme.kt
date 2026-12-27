package com.calendarwidget.shared.timeline

import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.EntryKind
import com.calendarwidget.shared.model.EntrySource
import kotlin.math.roundToInt

/** The colours of one moment. [top] and [land] carry white text, so keep them dark. */
data class SkyColors(
    val top: Rgba,
    val horizon: Rgba,
    val farHills: Rgba,
    val land: Rgba,
) {
    fun mix(other: SkyColors, fraction: Float) = SkyColors(
        mix(top, other.top, fraction),
        mix(horizon, other.horizon, fraction),
        mix(farHills, other.farHills, fraction),
        mix(land, other.land, fraction),
    )
}

/**
 * Every colour in the app and the widget. To restyle the app, change a theme
 * below; to add one, add an entry and its name in the strings of both apps. ThemeTest checks
 * that text stays readable.
 */
enum class SkyTheme(
    val night: SkyColors,
    val twilight: SkyColors,
    val golden: SkyColors,
    val day: SkyColors,
    /** What clouds pull the sky towards. Dark enough for white text. */
    val overcast: Rgba,
    val sun: Rgba,
    /** Buttons, links and countdowns, in light and dark mode. */
    val primary: Rgba,
    val primaryDark: Rgba,
    /** Icon tiles for the four sorts of dates. They carry a white icon. */
    val birthday: Rgba,
    val own: Rgba,
    val shared: Rgba,
    val external: Rgba,
) {
    DAWN(
        night = SkyColors(rgb(0x0B1036), rgb(0x2E3A80), rgb(0x1B2358), rgb(0x0A0E2C)),
        twilight = SkyColors(rgb(0x2C2C72), rgb(0xE07A8B), rgb(0x56407F), rgb(0x1A1840)),
        golden = SkyColors(rgb(0x3B5BA5), rgb(0xFFC08A), rgb(0x7A6A9C), rgb(0x23264F)),
        day = SkyColors(rgb(0x1D68B8), rgb(0xA9DDF7), rgb(0x5C93BD), rgb(0x17395C)),
        overcast = rgb(0x55647F),
        sun = rgb(0xFFC94D),
        primary = rgb(0x3F4BB8),
        primaryDark = rgb(0xB4BCFF),
        birthday = rgb(0xC93A72),
        own = rgb(0x3F5BD0),
        shared = rgb(0x7B46C2),
        external = rgb(0x0E7C74),
    ),
    AURORA(
        night = SkyColors(rgb(0x051A24), rgb(0x17806F), rgb(0x0C3B42), rgb(0x041318)),
        twilight = SkyColors(rgb(0x1D2A5C), rgb(0x9A7BDB), rgb(0x34457A), rgb(0x0D1A33)),
        golden = SkyColors(rgb(0x22607F), rgb(0xF6D49A), rgb(0x4D7F86), rgb(0x0F3140)),
        day = SkyColors(rgb(0x12708A), rgb(0xB2EBDD), rgb(0x4C9C9C), rgb(0x0D3F48)),
        overcast = rgb(0x4A6A74),
        sun = rgb(0xFFE08A),
        primary = rgb(0x0B6E66),
        primaryDark = rgb(0x7FE3D0),
        birthday = rgb(0xB8447F),
        own = rgb(0x0B7A70),
        shared = rgb(0x6A55C4),
        external = rgb(0x2C6FA8),
    ),
    EMBER(
        night = SkyColors(rgb(0x240A18), rgb(0x7A2136), rgb(0x4A1428), rgb(0x190711)),
        twilight = SkyColors(rgb(0x611838), rgb(0xF0704A), rgb(0x8A2A40), rgb(0x330C1F)),
        golden = SkyColors(rgb(0xA2331F), rgb(0xFFCB7D), rgb(0xB8553A), rgb(0x4A1519)),
        day = SkyColors(rgb(0xBE3A20), rgb(0xFFDDB0), rgb(0xD27C54), rgb(0x5E1E1A)),
        overcast = rgb(0x7C5550),
        sun = rgb(0xFFD35C),
        primary = rgb(0xC2331B),
        primaryDark = rgb(0xFFB4A0),
        birthday = rgb(0xC0306A),
        own = rgb(0xC2331B),
        shared = rgb(0x8A3FA0),
        external = rgb(0x9A5B00),
    ),
    PAPER(
        night = SkyColors(rgb(0x1B1D22), rgb(0x454A54), rgb(0x2E3138), rgb(0x141519)),
        twilight = SkyColors(rgb(0x3A3E48), rgb(0xA9A5AB), rgb(0x5B5E68), rgb(0x212328)),
        golden = SkyColors(rgb(0x555B66), rgb(0xE6DCCB), rgb(0x85868B), rgb(0x2C2F35)),
        day = SkyColors(rgb(0x5B6675), rgb(0xE3E7EB), rgb(0x939CA8), rgb(0x343A43)),
        overcast = rgb(0x656B75),
        sun = rgb(0xF2B544),
        primary = rgb(0x3A414C),
        primaryDark = rgb(0xD3D8E0),
        birthday = rgb(0xB04A3C),
        own = rgb(0x4A5362),
        shared = rgb(0x6B5B7E),
        external = rgb(0x56694F),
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

    fun color(entry: CalendarEntry): Rgba = when {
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
