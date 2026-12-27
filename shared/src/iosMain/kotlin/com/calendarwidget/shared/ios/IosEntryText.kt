package com.calendarwidget.shared.ios

import com.calendarwidget.shared.timeline.EntryText
import com.calendarwidget.shared.timeline.Phrase
import com.calendarwidget.shared.timeline.Plural
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import platform.Foundation.NSBundle
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.currentLocale
import platform.Foundation.timeZoneForSecondsFromGMT

/** Words from Localizable.strings, and dates the way the iPhone writes them. */
class IosEntryText : EntryText() {
    private val shortDay = formatter("EEEMMMd")
    private val fullDay = formatter("EEEEMMMMdy")
    private val monthYear = formatter("LLLLy")
    private val dayMonth = formatter("MMMd")
    private val hour = formatter("j")
    private val time = formatter("jmm")

    override fun phrase(phrase: Phrase, value: Any?): String {
        val text = translated(phrase.key)
        return if (value == null) text else text.replace("%@", value.toString())
    }

    /** English and Swedish both have one form for 1 and one for the rest. */
    override fun plural(plural: Plural, count: Int): String =
        translated(plural.key + if (count == 1) "_one" else "_other").replace("%@", count.toString())

    override fun shortDay(date: LocalDate): String = shortDay.format(date)
    override fun dayMonth(date: LocalDate): String = dayMonth.format(date)
    override fun fullDay(date: LocalDate): String = fullDay.format(date).replaceFirstChar { it.uppercase() }
    override fun monthYear(date: LocalDate): String = monthYear.format(date).replaceFirstChar { it.uppercase() }
    override fun time(value: LocalTime): String = time.format(value)
    override fun hour(value: LocalTime): String = hour.format(value)

    private fun translated(key: String) = NSBundle.mainBundle.localizedStringForKey(key, value = null, table = null)

    /** Works in UTC, where every date and time exists exactly once. */
    private fun formatter(template: String) = NSDateFormatter().apply {
        locale = NSLocale.currentLocale
        timeZone = NSTimeZone.timeZoneForSecondsFromGMT(0)
        setLocalizedDateFormatFromTemplate(template)
    }

    private fun NSDateFormatter.format(date: LocalDate) = stringFromDate(date.toNSDate(TimeZone.UTC))
    private fun NSDateFormatter.format(time: LocalTime) =
        stringFromDate(LocalDateTime(LocalDate(2000, 1, 1), time).toInstant(TimeZone.UTC).toNSDate())
}
