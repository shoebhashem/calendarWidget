package com.calendarwidget.android

import android.content.Context
import android.text.format.DateFormat
import com.calendarwidget.shared.timeline.EntryText
import com.calendarwidget.shared.timeline.Phrase
import com.calendarwidget.shared.timeline.Plural
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toJavaLocalTime

/** Words from strings.xml, and dates the way the phone writes them. */
class AndroidEntryText(private val context: Context) : EntryText() {
    private val locale: Locale = context.resources.configuration.locales[0]
    private val shortDay = pattern("EEEMMMd")
    private val fullDay = pattern("EEEEMMMMdy")
    private val monthYear = pattern("LLLLy")
    private val dayMonth = pattern("MMMd")
    private val hour = DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH" else "h a", locale)
    private val time = pattern(if (DateFormat.is24HourFormat(context)) "Hm" else "hma")

    override fun phrase(phrase: Phrase, value: Any?): String {
        val id = when (phrase) {
            Phrase.BUSY -> R.string.busy
            Phrase.UNTITLED -> R.string.untitled
            Phrase.TODAY -> R.string.today
            Phrase.TOMORROW -> R.string.tomorrow
            Phrase.ONGOING -> R.string.ongoing
            Phrase.HOURS_SHORT -> R.string.hours_short
            Phrase.MINUTES_SHORT -> R.string.minutes_short
            Phrase.UNIT_MINUTES -> R.string.unit_minutes
            Phrase.ALL_DAY -> R.string.all_day
            Phrase.UNTIL_DATE -> R.string.until_date
            Phrase.ENDS_AT -> R.string.ends_at
            Phrase.LAST_DAY -> R.string.last_day
            Phrase.BIRTHDAY -> R.string.birthday
            Phrase.TURNS_AGE -> R.string.turns_age
            Phrase.SHARED_BY -> R.string.shared_by
            Phrase.TIMELINE_LATER -> R.string.timeline_later
        }
        return if (value == null) context.getString(id) else context.getString(id, value)
    }

    override fun plural(plural: Plural, count: Int): String {
        val id = when (plural) {
            Plural.DAYS_LEFT -> R.plurals.days_left
            Plural.UNIT_HOURS -> R.plurals.unit_hours
            Plural.UNIT_DAYS -> R.plurals.unit_days
        }
        return context.resources.getQuantityString(id, count, count)
    }

    override fun shortDay(date: LocalDate): String = shortDay.format(date.toJavaLocalDate())
    override fun dayMonth(date: LocalDate): String = dayMonth.format(date.toJavaLocalDate())
    override fun fullDay(date: LocalDate): String = fullDay.format(date.toJavaLocalDate()).replaceFirstChar { it.titlecase(locale) }
    override fun monthYear(date: LocalDate): String = monthYear.format(date.toJavaLocalDate()).replaceFirstChar { it.titlecase(locale) }
    override fun time(value: LocalTime): String = time.format(value.toJavaLocalTime())
    override fun hour(value: LocalTime): String = hour.format(value.toJavaLocalTime())

    private fun pattern(skeleton: String): DateTimeFormatter =
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
}
