package com.calendarwidget.shared.calendar

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/** What a line such as "Dentist Thursday 14:00" says. Whatever wasn't mentioned is null. */
data class QuickAdd(
    val title: String,
    val date: LocalDate? = null,
    val time: LocalTime? = null,
    /** Before [time] when it ends after midnight. */
    val endTime: LocalTime? = null,
    val birthday: Boolean = false,
    /** Only for birthdays: "Leo birthday 12 June 2015". */
    val birthYear: Int? = null,
)

/**
 * Finds the day and time in a line of English or Swedish and leaves the rest as the title.
 * [dayFirst] decides what 5/6 means: 5 June, or May 6.
 */
fun parseQuickAdd(input: String, now: LocalDateTime, dayFirst: Boolean = true): QuickAdd =
    QuickAddParser(input, now, dayFirst).parse()

private fun words(vararg names: Pair<String, Int>) = names.flatMap { (all, value) -> all.split(" ").map { it to value } }.toMap()

private val WEEKDAYS = words(
    "monday mon måndag mån" to 1, "tuesday tues tue tisdag tis" to 2, "wednesday wed onsdag ons" to 3,
    "thursday thurs thur thu torsdag tors tor" to 4, "friday fri fredag fre" to 5,
    "saturday sat lördag lör" to 6, "sunday sun söndag sön" to 7,
)

private val MONTHS = words(
    "january jan januari" to 1, "february feb februari" to 2, "march mar mars" to 3, "april apr" to 4,
    "may maj" to 5, "june jun juni" to 6, "july jul juli" to 7, "august aug augusti" to 8,
    "september sept sep" to 9, "october oct oktober okt" to 10, "november nov" to 11, "december dec" to 12,
)

private val NUMBERS = words(
    "a an one en ett" to 1, "two två" to 2, "three tre" to 3, "four fyra" to 4, "five fem" to 5, "six sex" to 6,
    "seven sju" to 7, "eight åtta" to 8, "nine nio" to 9, "ten tio" to 10,
)

/** The longest first, so that "mon" doesn't win over "monday". */
private fun anyOf(names: Set<String>) = names.sortedByDescending { it.length }.joinToString("|")

private val WEEKDAY = anyOf(WEEKDAYS.keys)
private val MONTH = anyOf(MONTHS.keys)
private val NUMBER = "\\d{1,3}|" + anyOf(NUMBERS.keys)

/** Names that end in s by themselves; "Annas födelsedag" is about Anna, but "Lars födelsedag" is about Lars. */
private val NAMES_ENDING_IN_S = setOf(
    "lars", "hans", "jens", "mats", "nils", "jonas", "andreas", "tobias", "mattias", "mathias", "marcus", "markus", "magnus",
    "anders", "thomas", "tomas", "elias", "lukas", "lucas", "linus", "rasmus", "niklas", "niclas", "johannes", "klas", "claes",
    "agnes", "iris", "doris", "james", "chris", "alexis", "silas", "matthias", "pontus", "hampus", "linnéas",
)

private const val CLOCK = "(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm|a\\.m\\.|p\\.m\\.)?"

private class QuickAddParser(input: String, private val now: LocalDateTime, private val dayFirst: Boolean) {
    private var rest = " ${input.trim().replace(Regex("\\s+"), " ")} "
    private val today = now.date

    private var date: LocalDate? = null
    private var time: LocalTime? = null
    private var end: LocalTime? = null
    private var year: Int? = null

    fun parse(): QuickAdd {
        val birthday = takeBirthday()
        // Dates written with digits come first, or their digits would be read as a time.
        relative() || namedDate(birthday) || numericDate(birthday) || dayWord() || weekday() || dayOfMonth()
        clockRange() || clock() || timeWord()
        if (date == null && time != null && !birthday) {
            date = if (time!! > now.time) today else today.plus(1, DateTimeUnit.DAY)
        }
        return QuickAdd(title(birthday), date, time.takeIf { !birthday }, end.takeIf { !birthday }, birthday, year.takeIf { birthday })
    }

    /** Removes the first match that [use] can make sense of. */
    private fun take(pattern: String, use: (MatchResult) -> Boolean): Boolean {
        val regex = Regex("(?<![\\p{L}\\d])(?:$pattern)(?![\\p{L}\\d])", RegexOption.IGNORE_CASE)
        val match = regex.findAll(rest).firstOrNull(use) ?: return false
        rest = rest.replaceRange(match.range, " ")
        return true
    }

    private fun MatchResult.text(group: Int): String? = groups[group]?.value?.lowercase()
    private fun MatchResult.number(group: Int): Int? = text(group)?.let { it.toIntOrNull() ?: NUMBERS[it] }

    private fun takeBirthday(): Boolean {
        if (take("(\\p{L}+?)['’]?s\\s+(?:birthday|bday|b-day|födelsedag)") { match ->
                val whole = match.value.substringBefore(' ')
                val own = whole.lowercase() in NAMES_ENDING_IN_S && !whole.contains(Regex("['’]"))
                name = if (own) whole else match.groupValues[1]
                true
            }
        ) return true
        return take("birthday|bday|b-day|födelsedag|fyller år|fyller") { true }
    }

    private var name: String? = null

    private fun set(value: LocalDate?): Boolean {
        date = value
        return value != null
    }

    private fun relative(): Boolean =
        take("(?:in|om)\\s+($NUMBER)\\s+(days?|dagar|dag|weeks?|veckor|vecka|months?|månader|månad)") { match ->
            val count = match.number(1) ?: return@take false
            val unit = match.text(2)!!
            set(
                when {
                    unit.startsWith("da") -> today.plus(count, DateTimeUnit.DAY)
                    unit.startsWith("w") || unit.startsWith("v") -> today.plus(count, DateTimeUnit.WEEK)
                    else -> today.plus(count, DateTimeUnit.MONTH)
                },
            )
        } || take("(?:in|om)\\s+($NUMBER)\\s*(hours?|h|timmar|timme|tim|minutes?|min|minuter)") { match ->
            val count = match.number(1) ?: return@take false
            val away = if (match.text(2)!!.first() == 'm') count.minutes else count.hours
            // Counted without a time zone, which only matters in the night when clocks change.
            val at = (now.toInstant(TimeZone.UTC) + away).toLocalDateTime(TimeZone.UTC)
            time = LocalTime(at.hour, at.minute)
            set(at.date)
        }

    private fun namedDate(birthday: Boolean): Boolean =
        take("(?:(?:on|the|den)\\s+)*(\\d{1,2})(?:st|nd|rd|th|:e|:a|\\.)?\\s+(?:of\\s+)?($MONTH)\\.?(?:,?\\s+(\\d{4}))?") {
            dated(it.number(3), MONTHS[it.text(2)], it.number(1), birthday)
        } || take("(?:on\\s+)?($MONTH)\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?(?:,?\\s+(\\d{4}))?(?![:.]\\d)") {
            dated(it.number(3), MONTHS[it.text(1)], it.number(2), birthday)
        }

    private fun numericDate(birthday: Boolean): Boolean =
        take("(\\d{4})-(\\d{1,2})-(\\d{1,2})") { dated(it.number(1), it.number(2), it.number(3), birthday) } ||
            take("(?:(?:on|den)\\s+)?(\\d{1,2})/(\\d{1,2})(?:[/ ](\\d{4}))?") {
                val first = it.number(1)
                val second = it.number(2)
                // A number over 12 can only be the day.
                val dayIsFirst = if (first!! > 12) true else if (second!! > 12) false else dayFirst
                dated(it.number(3), if (dayIsFirst) second else first, if (dayIsFirst) first else second, birthday)
            }

    /** Without a year it's the next time that day comes. A birthday's year is the year of birth. */
    private fun dated(writtenYear: Int?, month: Int?, day: Int?, birthday: Boolean): Boolean {
        if (month == null || day == null) return false
        if (writtenYear != null && !birthday) return set(LocalDate.orNull(writtenYear, month, day))
        if (writtenYear != null && (writtenYear !in 1900..today.year || LocalDate.orNull(writtenYear, month, day) == null)) return false
        year = writtenYear
        // Up to eight years, because of 29 February.
        return set((0..8).firstNotNullOfOrNull { ahead -> LocalDate.orNull(today.year + ahead, month, day)?.takeIf { it >= today } })
    }

    private fun dayWord(): Boolean =
        take("(?:the )?day after tomorrow|i?\\s?övermorgon") { set(today.plus(2, DateTimeUnit.DAY)) } ||
            take("tomorrow|tmrw|i\\s?morgon") { set(today.plus(1, DateTimeUnit.DAY)) } ||
            take("today|i\\s?dag") { set(today) }

    private fun weekday(): Boolean =
        take("(?:(?:on|på)\\s+)?(?:(next|nästa|this|nu på|på)\\s+)?($WEEKDAY)") { match ->
            val wanted = WEEKDAYS.getValue(match.text(2)!!)
            val current = today.dayOfWeek.isoDayNumber
            val ahead = when (match.text(1)) {
                "next", "nästa" -> 7 - current + wanted
                else -> (wanted - current + 6) % 7 + 1
            }
            set(today.plus(ahead, DateTimeUnit.DAY))
        } || take("next week|nästa vecka") {
            set(today.plus(8 - today.dayOfWeek.isoDayNumber, DateTimeUnit.DAY))
        } || take("(?:this |the )?weekend|i helgen|helgen") {
            set(today.plus((DayOfWeek.SATURDAY.isoDayNumber - today.dayOfWeek.isoDayNumber).coerceAtLeast(0), DateTimeUnit.DAY))
        }

    /** "The 12th" and "den 12". */
    private fun dayOfMonth(): Boolean =
        take("(?:on\\s+)?the\\s+(\\d{1,2})(?:st|nd|rd|th)|(?:på\\s+)?den\\s+(\\d{1,2})(?::e|:a|e)?(?![:.]\\d)") { match ->
            val day = match.number(1) ?: match.number(2) ?: return@take false
            val month = LocalDate(today.year, today.month, 1)
            set((0..2).firstNotNullOfOrNull { ahead ->
                val at = month.plus(ahead, DateTimeUnit.MONTH)
                LocalDate.orNull(at.year, at.month.ordinal + 1, day)?.takeIf { it >= today }
            })
        }

    /** A range needs a colon, am or pm, or a word in front, so that "Read pages 3-5" stays a title. */
    private fun clockRange(): Boolean =
        take("(?:(at|from|kl\\.?|klockan|från)\\s*)?$CLOCK\\s*(?:-|–|to|till|until)\\s*$CLOCK") { match ->
            val marked = match.text(1) != null || listOf(3, 4, 6, 7).any { match.text(it) != null }
            // "3-5 pm" means both in the afternoon.
            val to = clockTime(match.number(5), match.number(6), match.text(7))
            val from = clockTime(match.number(2), match.number(3), match.text(4) ?: match.text(7))
            // "11-1 pm" starts in the morning.
            val start = if (from != null && to != null && match.text(4) == null && from > to) {
                clockTime(match.number(2), match.number(3), null)
            } else {
                from
            }
            if (!marked && date == null || start == null || to == null) return@take false
            time = start
            end = to
            true
        }

    private fun clock(): Boolean =
        time != null ||
            take("(?:at|kl\\.?|klockan|from|från)\\s*$CLOCK") { setTime(clockTime(it.number(1), it.number(2), it.text(3))) } ||
            take("(\\d{1,2})[:.](\\d{2})\\s*(am|pm|a\\.m\\.|p\\.m\\.)?") { setTime(clockTime(it.number(1), it.number(2), it.text(3))) } ||
            take("(\\d{1,2})\\s*(am|pm|a\\.m\\.|p\\.m\\.)") { setTime(clockTime(it.number(1), null, it.text(2))) }

    private fun timeWord(): Boolean =
        time != null ||
            take("tonight|i\\s?kväll") { date = date ?: today; setTime(LocalTime(19, 0)) } ||
            take("(?:at )?noon") { setTime(LocalTime(12, 0)) }

    private fun setTime(value: LocalTime?): Boolean {
        time = value
        return value != null
    }

    private fun clockTime(hour: Int?, minute: Int?, half: String?): LocalTime? {
        if (hour == null || (minute ?: 0) > 59) return null
        val hours = when {
            half == null -> hour.takeIf { it <= 23 }
            hour !in 1..12 -> null
            half.startsWith("p") -> hour % 12 + 12
            else -> hour % 12
        } ?: return null
        return LocalTime(hours, minute ?: 0)
    }

    private fun title(birthday: Boolean): String {
        val left = listOfNotNull(name.takeIf { birthday }, rest).joinToString(" ")
            .replace(Regex("\\s+"), " ")
            .trim { it.isWhitespace() || it in ",;-–." }
            // Words that led to a date or time which is gone now.
            .replace(Regex("(?:\\s+(?:on|at|the|på|den|kl\\.?|,))+$", RegexOption.IGNORE_CASE), "")
        return left.trim().replaceFirstChar { it.uppercase() }
    }
}

private fun LocalDate.Companion.orNull(year: Int, month: Int, day: Int): LocalDate? =
    try {
        LocalDate(year, month, day)
    } catch (_: IllegalArgumentException) {
        null
    }
