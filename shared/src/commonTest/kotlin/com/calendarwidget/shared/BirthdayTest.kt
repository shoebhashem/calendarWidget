package com.calendarwidget.shared

import com.calendarwidget.shared.model.Birthday
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BirthdayTest {
    private val anna = Birthday("1", "Anna", 5, 3, 1990)

    @Test
    fun birthdayTodayIsTheNextOne() {
        assertEquals(LocalDate(2027, 5, 3), anna.nextOccurrence(LocalDate(2027, 5, 3)))
    }

    @Test
    fun passedBirthdayMovesToNextYear() {
        val next = anna.nextOccurrence(LocalDate(2027, 5, 4))
        assertEquals(LocalDate(2028, 5, 3), next)
        assertEquals(38, anna.ageOn(next))
    }

    @Test
    fun leapDayFallsOnThe28thInOtherYears() {
        val leap = Birthday("2", "Leo", 2, 29)
        assertEquals(LocalDate(2027, 2, 28), leap.nextOccurrence(LocalDate(2027, 1, 1)))
        assertEquals(LocalDate(2028, 2, 29), leap.nextOccurrence(LocalDate(2027, 3, 1)))
    }

    @Test
    fun ageIsUnknownWithoutYearAndOnTheDayOfBirth() {
        assertNull(anna.copy(birthYear = null).ageOn(LocalDate(2027, 5, 3)))
        assertNull(anna.ageOn(LocalDate(1990, 5, 3)))
    }
}
