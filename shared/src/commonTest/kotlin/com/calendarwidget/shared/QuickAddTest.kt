package com.calendarwidget.shared

import com.calendarwidget.shared.calendar.QuickAdd
import com.calendarwidget.shared.calendar.parseQuickAdd
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals

class QuickAddTest {
    /** A Sunday. */
    private val now = LocalDateTime(2027, 1, 10, 9, 20)

    private fun check(input: String, title: String, date: LocalDate? = null, time: LocalTime? = null, end: LocalTime? = null) =
        assertEquals(QuickAdd(title, date, time, end), parseQuickAdd(input, now), input)

    private fun january(day: Int) = LocalDate(2027, 1, day)

    @Test
    fun findsDayAndTime() {
        check("Dentist Thursday 14:00", "Dentist", january(14), LocalTime(14, 0))
        check("tandläkare på torsdag kl 14", "Tandläkare", january(14), LocalTime(14, 0))
        check("Dinner at Sam's tomorrow at 7pm", "Dinner at Sam's", january(11), LocalTime(19, 0))
        check("Middag imorgon 18.30", "Middag", january(11), LocalTime(18, 30))
        check("Film i kväll", "Film", january(10), LocalTime(19, 0))
        check("Call mum in 2 hours", "Call mum", january(10), LocalTime(11, 20))
        check("Nyår 31 dec kl 23.30", "Nyår", LocalDate(2027, 12, 31), LocalTime(23, 30))
    }

    @Test
    fun findsDays() {
        check("Pay rent today", "Pay rent", january(10))
        check("Vacation in 3 weeks", "Vacation", january(31))
        check("Semester om en månad", "Semester", LocalDate(2027, 2, 10))
        check("Match 16 jan", "Match", january(16))
        check("Wedding June 12, 2028", "Wedding", LocalDate(2028, 6, 12))
        check("Exam the 5th", "Exam", LocalDate(2027, 2, 5))
        check("Möte den 12", "Möte", january(12))
        check("Meeting next friday", "Meeting", january(15))
        check("Brunch sunday", "Brunch", january(17))
        check("Besiktning 5/6", "Besiktning", LocalDate(2027, 6, 5))
        check("Trip 2027-03-01", "Trip", LocalDate(2027, 3, 1))
        assertEquals(LocalDate(2027, 5, 6), parseQuickAdd("Trip 5/6", now, dayFirst = false).date)
    }

    @Test
    fun findsFromAndTo() {
        check("Football saturday 13:30-15:00", "Football", january(16), LocalTime(13, 30), LocalTime(15, 0))
        check("Party friday 3-5 pm", "Party", january(15), LocalTime(15, 0), LocalTime(17, 0))
        check("Lunch friday 11-1 pm", "Lunch", january(15), LocalTime(11, 0), LocalTime(13, 0))
        check("Möte onsdag kl 9-10", "Möte", january(13), LocalTime(9, 0), LocalTime(10, 0))
        check("Work monday 9-17", "Work", january(11), LocalTime(9, 0), LocalTime(17, 0))
    }

    @Test
    fun aTimeAloneIsTheNextTimeItComes() {
        check("Lunch 12:00", "Lunch", january(10), LocalTime(12, 0))
        check("Run 7:00", "Run", january(11), LocalTime(7, 0))
    }

    @Test
    fun leavesOtherWordsAlone() {
        check("Buy milk", "Buy milk")
        check("Read pages 3-5", "Read pages 3-5")
        check("Pick up 2 tickets", "Pick up 2 tickets")
        check("Sunglasses and marching band", "Sunglasses and marching band")
        check("Bus 14", "Bus 14")
        check("Meeting 31 feb", "Meeting 31 feb")
        check("", "")
    }

    @Test
    fun findsBirthdays() {
        fun birthday(input: String, name: String, date: LocalDate?, year: Int? = null) =
            assertEquals(QuickAdd(name, date, birthday = true, birthYear = year), parseQuickAdd(input, now), input)
        birthday("Anna's birthday 12 March", "Anna", LocalDate(2027, 3, 12))
        birthday("Annas födelsedag 12 mars", "Anna", LocalDate(2027, 3, 12))
        birthday("Lars födelsedag 5 jan", "Lars", LocalDate(2028, 1, 5))
        birthday("Leo birthday 12 June 2015", "Leo", LocalDate(2027, 6, 12), 2015)
        birthday("Mormor fyller år 3/3", "Mormor", LocalDate(2027, 3, 3))
        birthday("Kim birthday 29 feb 2020", "Kim", LocalDate(2028, 2, 29), 2020)
        birthday("Sam's birthday", "Sam", null)
    }
}
