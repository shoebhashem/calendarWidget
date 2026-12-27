package com.calendarwidget.shared.ios

import com.calendarwidget.shared.calendar.Countdown
import com.calendarwidget.shared.calendar.PhoneCalendar
import com.calendarwidget.shared.calendar.countdown
import com.calendarwidget.shared.calendar.startsAt
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.category
import com.calendarwidget.shared.timeline.EntryText
import com.calendarwidget.shared.timeline.Rgba
import com.calendarwidget.shared.timeline.SkyTheme
import com.calendarwidget.shared.timeline.mix
import com.calendarwidget.shared.timeline.rgb
import kotlinx.datetime.TimeZone
import platform.Foundation.NSDate
import platform.UIKit.UIColor
import kotlin.time.Instant

/** An entry in the words and colours it is shown with. */
class EntryItem internal constructor(entry: CalendarEntry, text: EntryText, theme: SkyTheme, now: Instant, zone: TimeZone, live: Boolean) {
    val id: String = entry.id
    val title: String = text.title(entry)
    val icon: String = entry.category.iconName
    val color: UIColor = theme.color(entry).toUIColor()

    /** "3 h 20 min" or "4 days". */
    val countdown: String = text.countdown(entry, now, zone)

    /** The countdown as a large value with a small unit below it. */
    val left: String
    val unit: String?
    val shortDay: String = text.shortDay(entry.date)
    val dayAndDetails: String = text.dayAndDetails(entry)
    val fullDay: String = text.fullDay(entry.date)
    val time: String? = text.whenText(entry)
    val location: String? = entry.location
    val source: String = text.source(entry)

    /** Set for birthdays that can be edited here. */
    val birthdayId: String? = entry.birthdayId
    val onPhone: Boolean = entry.phoneEventId != null

    /** Set when it starts within a day, for a countdown that ticks. */
    val startsSoon: NSDate? = entry.startsAt(zone)
        ?.takeIf { (entry.countdown(now, zone) as? Countdown.Hours)?.let { left -> left.hours < 24 } == true }?.toNSDate()

    init {
        val timeLeft = text.timeLeft(entry, now, zone, live)
        left = timeLeft.value
        unit = timeLeft.unit
    }
}

class CalendarItem internal constructor(calendar: PhoneCalendar, val enabled: Boolean) {
    val key: String = calendar.key
    val name: String = calendar.name
    val account: String = calendar.accountName
    val color: UIColor = Rgba(calendar.color or (0xFF shl 24)).toUIColor()
}

/** The entries of one month in the list. */
class MonthItem internal constructor(val title: String, val entries: List<EntryItem>)

/** A theme as it looks in the settings. */
class ThemeItem internal constructor(theme: SkyTheme) {
    val name: String = theme.name

    /** Its key in the translated strings. */
    val label: String = "theme_" + theme.name.lowercase()
    val sky: List<UIColor> = listOf(theme.twilight.top, theme.twilight.horizon, theme.golden.horizon).map { it.toUIColor() }
    val sun: UIColor = theme.sun.toUIColor()
    val land: UIColor = theme.day.land.toUIColor()
    val night: UIColor = theme.night.top.toUIColor()
    val primary: UIColor = theme.primary.toUIColor()
    val light = Palette(theme, dark = false)
    val dark = Palette(theme, dark = true)

    companion object {
        val all: List<ThemeItem> = SkyTheme.entries.map(::ThemeItem)
        fun named(name: String?): ThemeItem = SkyTheme.named(name).let { theme -> all.first { it.name == theme.name } }
    }
}

/** Surfaces with a hint of the theme's main colour. The same as on Android, see its Theme.kt. */
class Palette internal constructor(theme: SkyTheme, dark: Boolean) {
    private val main = if (dark) theme.primaryDark else theme.primary
    private val paper = if (dark) rgb(0x0E0F13) else Rgba.White
    private fun tint(amount: Float) = mix(paper, main, amount).toUIColor()

    val primary: UIColor = main.toUIColor()
    val onPrimary: UIColor = (if (dark) mix(theme.primary, Rgba.Black, 0.65f) else Rgba.White).toUIColor()
    val background: UIColor = tint(if (dark) 0.03f else 0.02f)
    val card: UIColor = tint(if (dark) 0.08f else 0.05f)
    val field: UIColor = tint(if (dark) 0.15f else 0.09f)
    val chip: UIColor = tint(if (dark) 0.28f else 0.14f)
    val onChip: UIColor = (if (dark) mix(main, Rgba.White, 0.4f) else mix(main, Rgba.Black, 0.4f)).toUIColor()
    val text: UIColor = (if (dark) rgb(0xF1F2F5) else mix(rgb(0x15161A), main, 0.12f)).toUIColor()
    val muted: UIColor = mix(if (dark) rgb(0xB2B4BB) else rgb(0x5A5C63), main, 0.12f).toUIColor()

    /** For buttons that can't be used now. */
    val faded: UIColor = tint(0.35f)
}
