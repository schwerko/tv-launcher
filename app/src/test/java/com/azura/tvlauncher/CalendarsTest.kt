package com.azura.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class CalendarsTest {
    private val a = "https://calendar.example.com/a/basic.ics"
    private val b = "webcal://example.org/b.ics"
    private val c = "https://example.net/c.ics"

    @Test
    fun namesComeBeforeTheLinkAndColoursAreHandedOutInOrder() {
        val cals = Calendars.parse("Mia $a\nSam: $b\n$c", emptyList())
        assertEquals(listOf(Cal(a, "Mia", 0), Cal(b, "Sam", 1), Cal(c, "", 2)), cals)
    }

    @Test
    fun linksStoredOnOneLineByOlderVersionsEachBecomeACalendar() {
        assertEquals(listOf(Cal(a, "", 0), Cal(b, "", 1)), Calendars.parse("$a $b", emptyList()))
        assertEquals(emptyList<Cal>(), Calendars.parse("  \n", emptyList()))
    }

    @Test
    fun aKnownLinkKeepsItsColourAndNameWhenLinesAreReordered() {
        val before = Calendars.parse("Mia $a\nSam $b", emptyList())
        val after = Calendars.parse("$b\nDad $c\nMia $a", before)
        assertEquals(listOf(Cal(b, "Sam", 1), Cal(c, "Dad", 2), Cal(a, "Mia", 0)), after)
        // Removing one frees its colour for the next newcomer.
        assertEquals(listOf(Cal(b, "Sam", 1), Cal(c, "", 0)), Calendars.parse("$b\n$c", before))
    }

    @Test
    fun renamingAndDuplicates() {
        val before = listOf(Cal(a, "Mia", 3))
        assertEquals(listOf(Cal(a, "Maria", 3)), Calendars.parse("Maria $a\n$a", before))
    }

    @Test
    fun textAndJsonRoundTrip() {
        val cals = listOf(Cal(a, "Mia", 4), Cal(b, "", 1))
        assertEquals(cals, Calendars.parse(Calendars.toText(cals), cals))
        assertEquals(cals, Calendars.fromJson(Calendars.toJson(cals)))
        assertEquals(emptyList<Cal>(), Calendars.fromJson("x"))
    }

    @Test
    fun eventsAreListedOnEachDayTheyCover() {
        val zone = ZoneId.of("America/Denver")
        fun at(day: Int, hour: Int) = ZonedDateTime.of(2026, 12, day, hour, 0, 0, 0, zone)
        val ongoing = CalendarService.Event(at(27, 0), true, "Trip", at(30, 0))          // all day 27, 28, 29
        val meeting = CalendarService.Event(at(28, 15), false, "Meeting", at(28, 16))
        val late = CalendarService.Event(at(29, 22), false, "Late", at(30, 1))           // past midnight
        val noEnd = CalendarService.Event(at(30, 9), false, "Call")
        val days = CalendarService.byDay(listOf(ongoing, meeting, late, noEnd), LocalDate.of(2026, 12, 28), 4)
        assertEquals(listOf(listOf("Trip", "Meeting"), listOf("Trip", "Late"), listOf("Late", "Call"), emptyList()),
            days.map { d -> d.map { it.title } })
    }
}
