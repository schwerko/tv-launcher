package com.azura.tvlauncher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * Minimal iCalendar reader: enough to show "what's next" from a Google Calendar or Outlook
 * private ICS feed. Supports DTSTART (date or date-time, with TZID or UTC), DTEND/DURATION,
 * SUMMARY, STATUS, EXDATE, RDATE, single occurrences moved or cancelled through RECURRENCE-ID,
 * and RRULE with FREQ=DAILY/WEEKLY/MONTHLY/YEARLY, INTERVAL, COUNT, UNTIL, BYDAY (with ordinals
 * such as 2TU or -1FR), BYMONTHDAY, BYMONTH, BYSETPOS and WKST.
 */
object CalendarService {

    data class Event(
        val start: ZonedDateTime,
        val allDay: Boolean,
        val title: String,
        val end: ZonedDateTime? = null,
        val location: String = "",
        val description: String = "",
        /** The address of the feed it came from. */
        val source: String = "",
    )

    /** [complete] is false when at least one of several feeds could not be read. */
    data class Agenda(val events: List<Event>, val complete: Boolean)

    /** Merges every feed; returns null only if none of them could be read. */
    suspend fun upcoming(urls: List<String>, days: Long = 7, max: Int = 4): Agenda? =
        withContext(Dispatchers.IO) {
            val now = ZonedDateTime.now()
            val results = urls.map { url -> runCatching { parse(Net.get(url), now, days).map { it.copy(source = url) } } }
            if (results.none { it.isSuccess }) return@withContext null
            val events = merge(results.mapNotNull { it.getOrNull() }).take(max)
            Agenda(events, complete = results.all { it.isSuccess })
        }

    /**
     * One list in time order; a meeting that sits in several calendars is shown once, as the
     * calendar that comes first in the list of feeds.
     */
    fun merge(feeds: List<List<Event>>): List<Event> =
        feeds.flatten().sortedBy { it.start }
            .distinctBy { listOf(it.start.toInstant(), it.end?.toInstant(), it.allDay, it.title.trim().lowercase()) }

    /**
     * The events of each of [days] days from [today] on. Something that lasts several days is
     * listed on each of them; what began before [today] and is still going on starts there.
     */
    fun byDay(events: List<Event>, today: LocalDate, days: Int): List<List<Event>> = (0 until days).map { i ->
        val day = today.plusDays(i.toLong())
        events.filter { e ->
            val first = e.start.toLocalDate()
            val end = e.end
            val last = when {
                end == null -> first
                // An end at midnight (always so for all-day events) belongs to the day before.
                end.toLocalTime() == java.time.LocalTime.MIDNIGHT && end.toLocalDate() > first -> end.toLocalDate().minusDays(1)
                else -> end.toLocalDate()
            }
            day in first..last
        }
    }

    /** A property's parameters and value. */
    private class Prop(val params: Map<String, String>, val value: String)

    private class Component {
        val props = HashMap<String, Prop>()
        val exdates = ArrayList<Prop>()
        val rdates = ArrayList<Prop>()
        val uid: String get() = props["UID"]?.value.orEmpty()
        val cancelled: Boolean get() = props["STATUS"]?.value?.trim().equals("CANCELLED", ignoreCase = true)
    }

    fun parse(text: String, now: ZonedDateTime, days: Long): List<Event> {
        val components = components(text)
        val (overrides, masters) = components.partition { "RECURRENCE-ID" in it.props }
        // An occurrence that was moved, edited or cancelled is listed separately, so the series
        // must leave out the occurrence it replaces.
        val replaced = overrides.filter { it.uid.isNotEmpty() }
            .groupBy({ it.uid }, { it.props.getValue("RECURRENCE-ID") })
        val out = ArrayList<Event>()
        for (c in masters) if (!c.cancelled) expand(c, replaced[c.uid].orEmpty(), now, now.plusDays(days), out)
        for (c in overrides) if (!c.cancelled) {
            c.props.remove("RRULE")
            expand(c, emptyList(), now, now.plusDays(days), out)
        }
        return out
    }

    private fun components(text: String): List<Component> {
        val out = ArrayList<Component>()
        var event: Component? = null
        var nested = 0   // depth inside an event, e.g. its VALARM, whose properties are not the event's
        for (line in unfold(text)) {
            val c = event
            when {
                c == null -> if (line == "BEGIN:VEVENT") { event = Component(); nested = 0 }
                line.startsWith("BEGIN:") -> nested++
                line == "END:VEVENT" -> { out.add(c); event = null }
                line.startsWith("END:") -> nested--
                nested > 0 -> Unit
                else -> {
                    val idx = valueSeparator(line)
                    if (idx < 0) continue
                    val parts = line.substring(0, idx).split(';')
                    val params = parts.drop(1).mapNotNull { p ->
                        val e = p.indexOf('=')
                        if (e < 0) null else p.substring(0, e).uppercase() to p.substring(e + 1).trim('"')
                    }.toMap()
                    val value = line.substring(idx + 1)
                    when (val name = parts[0].uppercase()) {
                        "EXDATE" -> value.split(',').forEach { c.exdates.add(Prop(params, it.trim())) }
                        "RDATE" -> value.split(',').forEach { c.rdates.add(Prop(params, it.trim())) }
                        else -> c.props[name] = Prop(params, value)
                    }
                }
            }
        }
        return out
    }

    /** The colon that ends the name and parameters; one inside a quoted parameter doesn't count. */
    private fun valueSeparator(line: String): Int {
        var quoted = false
        for (i in line.indices) {
            if (line[i] == '"') quoted = !quoted
            else if (line[i] == ':' && !quoted) return i
        }
        return -1
    }

    /** RFC 5545 line unfolding: a line starting with a space or tab continues the previous one. */
    private fun unfold(text: String): List<String> {
        val out = ArrayList<StringBuilder>()
        for (raw in text.split("\r\n", "\n")) {
            if ((raw.startsWith(" ") || raw.startsWith("\t")) && out.isNotEmpty()) out.last().append(raw, 1, raw.length)
            else out.add(StringBuilder(raw))
        }
        return out.map { it.toString().trimEnd() }
    }

    private fun expand(c: Component, replaced: List<Prop>, now: ZonedDateTime, windowEnd: ZonedDateTime, out: MutableList<Event>) {
        val system = now.zone
        fun date(p: Prop) = parseDate(p.value, p.params["TZID"], system)

        val startProp = c.props["DTSTART"] ?: return
        val allDay = startProp.params["VALUE"] == "DATE" || startProp.value.length == 8
        val start = date(startProp) ?: return
        val title = unescape(c.props["SUMMARY"]?.value.orEmpty()).replace('\n', ' ').trim().ifBlank { "(no title)" }
        val location = unescape(c.props["LOCATION"]?.value.orEmpty()).replace('\n', ' ').trim()
        val description = unescape(c.props["DESCRIPTION"]?.value.orEmpty()).trim()

        // How long each occurrence lasts: DTEND, else DURATION, else nothing (one day for all-day).
        val declaredEnd = c.props["DTEND"]?.let { date(it) } ?: c.props["DURATION"]?.let { parseDuration(it.value) }?.let { start.plus(it) }
        val length: Duration? = declaredEnd?.let { Duration.between(start, it) }?.takeIf { !it.isNegative && !it.isZero }
        val lengthDays = declaredEnd?.let { ChronoUnit.DAYS.between(start.toLocalDate(), it.toLocalDate()) }?.coerceAtLeast(1) ?: 1L

        val skip = c.exdates + replaced
        // Some feeds name a skipped occurrence of a timed event by its date alone.
        val skipDates = skip.filter { it.value.length == 8 }.mapNotNull { date(it)?.toLocalDate() }.toSet()
        val skipInstants = skip.filter { it.value.length != 8 }.mapNotNull { date(it)?.toInstant() }.toSet()

        // Candidates stay in the event's own zone while the series is expanded (so a weekly
        // 10:30 stays 10:30 across daylight-saving changes) and are converted only for display.
        val offered = HashSet<Any>()
        fun offer(candidate: ZonedDateTime) {
            if (candidate > windowEnd) return
            if (candidate.toLocalDate() in skipDates || candidate.toInstant() in skipInstants) return
            val shown = if (allDay) candidate else candidate.withZoneSameInstant(system)
            val end = if (allDay) shown.plusDays(lengthDays) else length?.let { shown.plus(it) }
            // Shown until it ends; one without an end stays for an hour.
            if ((end ?: shown.plusHours(1)) <= now) return
            if (!offered.add(candidate.toInstant())) return
            out.add(Event(shown, allDay, title, end, location, description))
        }

        c.rdates.forEach { p -> date(p)?.let { offer(it) } }
        val rule = c.props["RRULE"]?.value?.let { Rule.parse(it, start, system, startProp.params["TZID"]) }
        if (rule == null) {
            offer(start)
            return
        }

        // Walk day by day. When COUNT is set we must start at DTSTART to count correctly;
        // otherwise skip to just before the first occurrence that could still be running.
        val time = start.toLocalTime()
        val startDate = start.toLocalDate()
        val reach = if (allDay) lengthDays else (length?.toDays() ?: 0L) + 1
        val firstUseful = now.withZoneSameInstant(start.zone).toLocalDate().minusDays(reach + 1)
        var day = if (rule.count != null || startDate > firstUseful) startDate else firstUseful
        val lastDay = windowEnd.withZoneSameInstant(start.zone).toLocalDate()
        var matched = 0
        while (day <= lastDay) {
            if (rule.count != null && matched >= rule.count) break
            // DTSTART is always the first occurrence, whatever the rule says.
            if (day == startDate || rule.matches(day)) {
                val candidate = day.atTime(time).atZone(start.zone)
                if (rule.endsBefore(candidate)) break
                matched++
                offer(candidate)
            }
            day = day.plusDays(1)
        }
    }

    private class Rule(
        private val freq: String,
        private val interval: Int,
        val count: Int?,
        private val untilDate: LocalDate?,
        private val until: ZonedDateTime?,
        /** Weekday with its ordinal in the month (2nd = 2, last = -1), or 0 for every one. */
        private val byDay: List<Pair<Int, DayOfWeek>>,
        private val byMonthDay: List<Int>,
        private val byMonth: Set<Int>,
        private val bySetPos: List<Int>,
        private val weekStart: DayOfWeek,
        private val start: LocalDate,
    ) {
        private val weekdays = byDay.map { it.second }.toSet()
        private var cachedMonth: YearMonth? = null
        private var cachedDays: Set<Int> = emptySet()

        fun endsBefore(candidate: ZonedDateTime): Boolean =
            (untilDate != null && candidate.toLocalDate() > untilDate) || (until != null && candidate > until)

        fun matches(d: LocalDate): Boolean = when (freq) {
            "DAILY" -> ChronoUnit.DAYS.between(start, d) % interval == 0L && inMonth(d) &&
                (weekdays.isEmpty() || d.dayOfWeek in weekdays) && (byMonthDay.isEmpty() || d.dayOfMonth in monthDays(d))
            "WEEKLY" -> weeksApart(d) % interval == 0L && inMonth(d) &&
                (if (weekdays.isEmpty()) d.dayOfWeek == start.dayOfWeek else d.dayOfWeek in weekdays)
            "MONTHLY" -> ChronoUnit.MONTHS.between(YearMonth.from(start), YearMonth.from(d)) % interval == 0L &&
                inMonth(d) && d.dayOfMonth in monthDays(d)
            "YEARLY" -> (d.year - start.year) % interval == 0 &&
                (if (byMonth.isEmpty()) d.month == start.month else inMonth(d)) && d.dayOfMonth in monthDays(d)
            else -> false
        }

        private fun inMonth(d: LocalDate) = byMonth.isEmpty() || d.monthValue in byMonth

        private fun weeksApart(d: LocalDate): Long {
            val first = TemporalAdjusters.previousOrSame(weekStart)
            return ChronoUnit.DAYS.between(start.with(first), d.with(first)) / 7
        }

        /** Days of [d]'s month picked by BYMONTHDAY, BYDAY and BYSETPOS, else DTSTART's day. */
        private fun monthDays(d: LocalDate): Set<Int> {
            val month = YearMonth.from(d)
            if (month == cachedMonth) return cachedDays
            val size = month.lengthOfMonth()
            var days = (1..size).toList()
            if (byMonthDay.isNotEmpty()) days = days.filter { it in byMonthDay || it - size - 1 in byMonthDay }
            if (byDay.isNotEmpty()) days = days.filter { day ->
                val weekday = month.atDay(day).dayOfWeek
                val fromStart = (day - 1) / 7 + 1
                val fromEnd = -((size - day) / 7 + 1)
                byDay.any { (n, w) -> w == weekday && (n == 0 || n == fromStart || n == fromEnd) }
            }
            if (byMonthDay.isEmpty() && byDay.isEmpty()) days = days.filter { it == start.dayOfMonth }
            if (bySetPos.isNotEmpty()) {
                days = bySetPos.mapNotNull { p -> days.getOrNull(if (p > 0) p - 1 else days.size + p) }
            }
            cachedMonth = month
            cachedDays = days.toSet()
            return cachedDays
        }

        companion object {
            fun parse(rrule: String, start: ZonedDateTime, system: ZoneId, tzid: String?): Rule? {
                val rule = rrule.trim().split(';').mapNotNull { kv ->
                    val e = kv.indexOf('=')
                    if (e < 0) null else kv.substring(0, e).uppercase() to kv.substring(e + 1).trim().uppercase()
                }.toMap()
                fun numbers(key: String) = rule[key]?.split(',')?.mapNotNull { it.trim().toIntOrNull() }.orEmpty()
                val until = rule["UNTIL"]
                return Rule(
                    freq = rule["FREQ"] ?: return null,
                    interval = rule["INTERVAL"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                    count = rule["COUNT"]?.toIntOrNull(),
                    untilDate = until?.takeIf { it.length == 8 }?.let { parseDate(it, null, system)?.toLocalDate() },
                    until = until?.takeIf { it.length != 8 }?.let { parseDate(it, tzid, system) },
                    byDay = rule["BYDAY"]?.split(',')?.mapNotNull { token ->
                        val t = token.trim()
                        weekday(t.takeLast(2))?.let { (t.dropLast(2).removePrefix("+").toIntOrNull() ?: 0) to it }
                    }.orEmpty(),
                    byMonthDay = numbers("BYMONTHDAY"),
                    byMonth = numbers("BYMONTH").toSet(),
                    bySetPos = numbers("BYSETPOS").filter { it != 0 },
                    weekStart = rule["WKST"]?.let { weekday(it) } ?: DayOfWeek.MONDAY,
                    start = start.toLocalDate(),
                )
            }

            private fun weekday(s: String): DayOfWeek? = when (s) {
                "MO" -> DayOfWeek.MONDAY; "TU" -> DayOfWeek.TUESDAY; "WE" -> DayOfWeek.WEDNESDAY
                "TH" -> DayOfWeek.THURSDAY; "FR" -> DayOfWeek.FRIDAY; "SA" -> DayOfWeek.SATURDAY
                "SU" -> DayOfWeek.SUNDAY; else -> null
            }
        }
    }

    private val basicDateTime: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

    /** Parses an iCalendar date or date-time, keeping it in the zone the feed declared. */
    private fun parseDate(raw: String, tzid: String?, system: ZoneId): ZonedDateTime? = runCatching {
        val value = raw.trim()
        when {
            value.length == 8 -> LocalDate.parse(value, DateTimeFormatter.BASIC_ISO_DATE).atStartOfDay(system)
            value.endsWith("Z") -> LocalDateTime.parse(value.dropLast(1), basicDateTime).atZone(ZoneOffset.UTC)
            else -> LocalDateTime.parse(value, basicDateTime).atZone(tzid?.let { resolveZone(it) } ?: system)
        }
    }.getOrNull()

    /** java.time reads P1DT2H but not the weeks form (P1W) iCalendar also allows. */
    private fun parseDuration(raw: String): Duration? {
        val value = raw.trim()
        Regex("\\+?P(\\d+)W").matchEntire(value)?.let { return Duration.ofDays(it.groupValues[1].toLong() * 7) }
        return runCatching { Duration.parse(value) }.getOrNull()
    }

    /** Outlook feeds use Windows zone names; map the common ones onto IANA ids. */
    private fun resolveZone(tzid: String): ZoneId? {
        runCatching { ZoneId.of(tzid) }.getOrNull()?.let { return it }
        val iana = when (tzid) {
            "Mountain Standard Time" -> "America/Denver"
            "US Mountain Standard Time" -> "America/Phoenix"
            "Pacific Standard Time" -> "America/Los_Angeles"
            "Central Standard Time" -> "America/Chicago"
            "Eastern Standard Time" -> "America/New_York"
            "Alaskan Standard Time" -> "America/Anchorage"
            "Hawaiian Standard Time" -> "Pacific/Honolulu"
            "Atlantic Standard Time" -> "America/Halifax"
            "UTC", "Coordinated Universal Time", "GMT" -> "UTC"
            "GMT Standard Time" -> "Europe/London"
            "W. Europe Standard Time" -> "Europe/Berlin"
            "Central Europe Standard Time", "Central European Standard Time" -> "Europe/Belgrade"
            "Romance Standard Time" -> "Europe/Paris"
            "E. Europe Standard Time", "GTB Standard Time" -> "Europe/Athens"
            "FLE Standard Time" -> "Europe/Helsinki"
            "Turkey Standard Time" -> "Europe/Istanbul"
            "Russian Standard Time" -> "Europe/Moscow"
            "India Standard Time" -> "Asia/Kolkata"
            "China Standard Time" -> "Asia/Shanghai"
            "Tokyo Standard Time" -> "Asia/Tokyo"
            "Singapore Standard Time" -> "Asia/Singapore"
            "AUS Eastern Standard Time" -> "Australia/Sydney"
            "New Zealand Standard Time" -> "Pacific/Auckland"
            "Arabian Standard Time" -> "Asia/Dubai"
            "Israel Standard Time" -> "Asia/Jerusalem"
            "South Africa Standard Time" -> "Africa/Johannesburg"
            "E. South America Standard Time" -> "America/Sao_Paulo"
            "SA Pacific Standard Time" -> "America/Bogota"
            // Android's own table knows the rest.
            else -> runCatching { android.icu.util.TimeZone.getIDForWindowsID(tzid, null) }.getOrNull()
        } ?: return null
        return runCatching { ZoneId.of(iana) }.getOrNull()
    }

    private fun unescape(s: String): String =
        Regex("\\\\(.)").replace(s) { m ->
            when (val c = m.groupValues[1]) { "n", "N" -> "\n"; else -> c }
        }
}
