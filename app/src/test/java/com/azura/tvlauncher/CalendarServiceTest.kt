package com.azura.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

class CalendarServiceTest {

    private val denver = ZoneId.of("America/Denver")

    private fun at(text: String): ZonedDateTime =
        java.time.LocalDateTime.parse(text).atZone(denver)

    private fun event(vararg lines: String) =
        (listOf("BEGIN:VEVENT") + lines + "END:VEVENT").joinToString("\r\n")

    private fun parse(now: String, days: Long, vararg events: String): List<CalendarService.Event> {
        val text = "BEGIN:VCALENDAR\r\n" + events.joinToString("\r\n") + "\r\nEND:VCALENDAR\r\n"
        return CalendarService.merge(listOf(CalendarService.parse(text, at(now), days)))
    }

    private fun starts(events: List<CalendarService.Event>) =
        events.map { it.start.format(DateTimeFormatter.ofPattern("MM-dd HH:mm")) }

    @Test
    fun movedOccurrenceReplacesTheOriginal() {
        val series = event("UID:a", "SUMMARY:Weekly", "DTSTART;TZID=America/Denver:20261201T100000",
            "DTEND;TZID=America/Denver:20261201T110000", "RRULE:FREQ=WEEKLY;BYDAY=TU")
        val moved = event("UID:a", "SUMMARY:Weekly", "RECURRENCE-ID;TZID=America/Denver:20261222T100000",
            "DTSTART;TZID=America/Denver:20261223T140000", "DTEND;TZID=America/Denver:20261223T150000")
        assertEquals(listOf("12-23 14:00", "12-29 10:00"), starts(parse("2026-12-21T08:00:00", 9, series, moved)))
        // The order in the file doesn't matter, and the id may be given in UTC.
        val movedUtc = moved.replace("RECURRENCE-ID;TZID=America/Denver:20261222T100000", "RECURRENCE-ID:20261222T170000Z")
        assertEquals(listOf("12-23 14:00", "12-29 10:00"), starts(parse("2026-12-21T08:00:00", 9, movedUtc, series)))
    }

    @Test
    fun cancelledEventsAndOccurrencesAreLeftOut() {
        val series = event("UID:a", "SUMMARY:Daily", "DTSTART:20261221T170000Z", "RRULE:FREQ=DAILY;COUNT=4")
        val cancelledOne = event("UID:a", "SUMMARY:Daily", "STATUS:CANCELLED", "RECURRENCE-ID:20261222T170000Z", "DTSTART:20261222T170000Z")
        val cancelledEvent = event("UID:b", "SUMMARY:Gone", "STATUS:CANCELLED", "DTSTART:20261222T180000Z")
        assertEquals(listOf("12-21 10:00", "12-23 10:00", "12-24 10:00"),
            starts(parse("2026-12-21T08:00:00", 7, series, cancelledOne, cancelledEvent)))
    }

    @Test
    fun exdatesSkipOccurrences() {
        val series = event("UID:a", "SUMMARY:S", "DTSTART;TZID=Mountain Standard Time:20261221T090000",
            "EXDATE;TZID=Mountain Standard Time:20261222T090000,20261223T090000", "RRULE:FREQ=DAILY;UNTIL=20261224")
        // UNTIL given as a date includes that day.
        assertEquals(listOf("12-21 09:00", "12-24 09:00"), starts(parse("2026-12-21T08:00:00", 7, series)))
    }

    @Test
    fun monthlyByWeekdayAndPosition() {
        fun monthly(rule: String, start: String = "20260113T100000") =
            starts(parse("2026-12-01T00:00:00", 60, event("UID:a", "SUMMARY:S", "DTSTART;TZID=America/Denver:$start", "RRULE:FREQ=MONTHLY;$rule")))
        assertEquals(listOf("12-08 10:00", "01-12 10:00"), monthly("BYDAY=2TU"))
        assertEquals("Outlook's spelling", listOf("12-08 10:00", "01-12 10:00"), monthly("BYDAY=TU;BYSETPOS=2"))
        assertEquals(listOf("12-25 10:00", "01-29 10:00"), monthly("BYDAY=-1FR"))
        assertEquals(listOf("12-31 10:00", "01-29 10:00"), monthly("BYDAY=MO,TU,WE,TH,FR;BYSETPOS=-1"))
        assertEquals(listOf("12-15 10:00", "01-15 10:00"), monthly("BYMONTHDAY=15"))
        assertEquals(listOf("12-31 10:00"), monthly("BYMONTHDAY=-1").take(1))
        assertEquals(listOf("12-13 10:00", "01-13 10:00"), monthly("INTERVAL=1"))
    }

    @Test
    fun yearlyAndWeekdayRules() {
        val thanksgiving = event("UID:a", "SUMMARY:T", "DTSTART;VALUE=DATE:20201126", "RRULE:FREQ=YEARLY;BYMONTH=11;BYDAY=4TH")
        assertEquals(listOf("11-26 00:00"), starts(parse("2026-11-20T08:00:00", 10, thanksgiving)))
        val weekdays = event("UID:b", "SUMMARY:W", "DTSTART;TZID=America/Denver:20261201T080000", "RRULE:FREQ=DAILY;BYDAY=MO,TU,WE,TH,FR")
        assertEquals(listOf("12-18 08:00", "12-21 08:00"), starts(parse("2026-12-18T07:00:00", 4, weekdays).take(2)))
    }

    @Test
    fun everyOtherWeekHonoursTheWeekStart() {
        // RFC 5545's own example: the answer differs with WKST.
        fun dates(wkst: String) = starts(parse("1997-08-01T00:00:00", 60,
            event("UID:a", "SUMMARY:S", "DTSTART;TZID=America/Denver:19970805T090000", "RRULE:FREQ=WEEKLY;INTERVAL=2;COUNT=4;BYDAY=TU,SU;WKST=$wkst")))
        assertEquals(listOf("08-05 09:00", "08-10 09:00", "08-19 09:00", "08-24 09:00"), dates("MO"))
        assertEquals(listOf("08-05 09:00", "08-17 09:00", "08-19 09:00", "08-31 09:00"), dates("SU"))
    }

    @Test
    fun weeklyTimeSurvivesDaylightSaving() {
        val series = event("UID:a", "SUMMARY:S", "DTSTART;TZID=America/Denver:20261020T103000", "RRULE:FREQ=WEEKLY")
        assertEquals(listOf("10-27 10:30", "11-03 10:30"), starts(parse("2026-10-26T00:00:00", 9, series)))
    }

    @Test
    fun eventsStayUntilTheyEnd() {
        val long = event("UID:a", "SUMMARY:Long", "DTSTART;TZID=America/Denver:20261222T090000", "DTEND;TZID=America/Denver:20261222T170000")
        val over = event("UID:b", "SUMMARY:Over", "DTSTART;TZID=America/Denver:20261222T140000", "DURATION:PT30M")
        val noEnd = event("UID:c", "SUMMARY:NoEnd", "DTSTART;TZID=America/Denver:20261222T143000")
        val holiday = event("UID:d", "SUMMARY:Holiday", "DTSTART;VALUE=DATE:20261220", "DTEND;VALUE=DATE:20261224")
        val past = event("UID:e", "SUMMARY:Past", "DTSTART;VALUE=DATE:20261220", "DTEND;VALUE=DATE:20261222")
        val weekly = event("UID:f", "SUMMARY:Shift", "DTSTART;TZID=America/Denver:20261207T200000", "DURATION:P1DT20H", "RRULE:FREQ=WEEKLY")
        val now = parse("2026-12-22T15:00:00", 5, long, over, noEnd, holiday, past, weekly)
        assertEquals(listOf("Holiday", "Shift", "Long", "NoEnd"), now.map { it.title })
        assertEquals("12-24", now[0].end!!.format(DateTimeFormatter.ofPattern("MM-dd")))
    }

    @Test
    fun alarmsDoNotOverwriteTheEvent() {
        val e = event("UID:a", "SUMMARY:Dentist\\, checkup", "DESCRIPTION:Bring card\\nRoom 4", "DTSTART:20261223T170000Z", "DTEND:20261223T180000Z",
            "BEGIN:VALARM", "ACTION:DISPLAY", "DESCRIPTION:This is an event reminder", "SUMMARY:Alarm", "DURATION:PT5M", "TRIGGER:-PT30M", "END:VALARM",
            "LOCATION;ALTREP=\"http://x.example/a\":Main St")
        val shown = parse("2026-12-22T15:00:00", 5, e).single()
        assertEquals("Dentist, checkup", shown.title)
        assertEquals("Bring card\nRoom 4", shown.description)
        assertEquals("Main St", shown.location)
        assertEquals(60, java.time.Duration.between(shown.start, shown.end).toMinutes())
    }

    @Test
    fun sameMeetingInTwoCalendarsIsShownOnce() {
        val a = event("UID:a", "SUMMARY:Review", "DTSTART:20261223T170000Z", "DTEND:20261223T180000Z")
        val b = event("UID:b", "SUMMARY:Review", "DTSTART;TZID=America/Denver:20261223T100000", "DTEND;TZID=America/Denver:20261223T110000")
        val other = event("UID:c", "SUMMARY:Lunch", "DTSTART:20261223T170000Z", "DTEND:20261223T180000Z")
        assertEquals(listOf("Review", "Lunch"), parse("2026-12-22T15:00:00", 5, a, b, other).map { it.title })
    }

    @Test
    fun brokenEventsAreSkipped() {
        val good = event("UID:g", "SUMMARY:Good", "DTSTART:20261223T170000Z")
        val shown = parse("2026-12-22T15:00:00", 5, event("UID:x", "SUMMARY:No date"), event("UID:y", "DTSTART:garbage"), good)
        assertEquals(listOf("Good"), shown.map { it.title })
        assertTrue(parse("2026-12-22T15:00:00", 5).isEmpty())
    }
}
