package com.calendarwidget.shared.model

import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable

@Serializable
data class Birthday(
    val id: String,
    val name: String,
    val month: Int,
    val day: Int,
    val birthYear: Int? = null,
) {
    /** The next birthday on or after [from]. 29 February falls on the 28th in other years. */
    fun nextOccurrence(from: LocalDate): LocalDate {
        val thisYear = inYear(from.year)
        return if (thisYear >= from) thisYear else inYear(from.year + 1)
    }

    /** Null when the year is unknown or [date] is not after the birth year. */
    fun ageOn(date: LocalDate): Int? = birthYear?.let { date.year - it }?.takeIf { it > 0 }

    private fun inYear(year: Int): LocalDate =
        if (month == 2 && day == 29 && !isLeapYear(year)) LocalDate(year, 2, 28)
        else LocalDate(year, month, day)
}

fun isLeapYear(year: Int): Boolean = (year % 4 == 0 && year % 100 != 0) || year % 400 == 0

/** Longest the month can be; February allows the 29th because the year is optional. */
fun maxDayOfMonth(month: Int): Int = when (month) {
    2 -> 29
    4, 6, 9, 11 -> 30
    else -> 31
}
