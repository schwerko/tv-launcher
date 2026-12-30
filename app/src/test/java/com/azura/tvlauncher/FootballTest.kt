package com.azura.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class FootballTest {
    private val pl = Football.league("pl")
    private val phoenix = ZoneId.of("America/Phoenix")

    @Test
    fun theSeasonTurnsOverInSummer() {
        assertEquals("2026-27", Football.season(LocalDate.of(2026, 12, 29)))
        assertEquals("2026-27", Football.season(LocalDate.of(2027, 6, 30)))
        assertEquals("2027-28", Football.season(LocalDate.of(2027, 7, 1)))
        assertEquals("2099-00", Football.season(LocalDate.of(2099, 9, 1)))
        assertEquals("/2026-27/en.1.json", Football.openPath(pl, LocalDate.of(2026, 12, 29)))
        assertEquals("/competitions/PL/matches?dateFrom=2026-12-25&dateTo=2027-01-06", Football.fdPath(pl, LocalDate.of(2026, 12, 29)))
    }

    @Test
    fun localKickOffBecomesAMomentInTime() {
        val json = """{"name":"English Premier League 2026/27","matches":[
            {"round":"Matchday 18","date":"2026-12-29","time":"19:30","team1":"Tottenham Hotspur FC","team2":"Brighton & Hove Albion FC"},
            {"round":"Matchday 1","date":"2026-08-21","time":"20:00","team1":"Arsenal FC","team2":"AFC Bournemouth","score":{"ft":[2,1]}},
            {"round":"Matchday 30","date":"2027-03-20","team1":"Everton FC","team2":"Fulham FC"},
            {"round":"Matchday 31","date":"nonsense","time":"15:00","team1":"A","team2":"B"}]}"""
        val all = Football.parseOpen(json, pl)
        assertEquals(3, all.size)
        // 19:30 in London in winter is 19:30 UTC; 20:00 in August is 19:00 UTC.
        assertEquals(Instant.parse("2026-12-29T19:30:00Z").toEpochMilli(), all[0].kickoff)
        assertEquals(Instant.parse("2026-08-21T19:00:00Z").toEpochMilli(), all[1].kickoff)
        assertEquals("Tottenham Hotspur", all[0].home); assertEquals("Brighton & Hove Albion", all[0].away)
        assertEquals("Bournemouth", all[1].away)
        assertEquals("2\u20131", all[1].score)
        assertFalse("a match with only a day is marked as not timed", all[2].timed)
        assertEquals(emptyList<Football.Match>(), Football.parseOpen("not json", pl))
    }

    @Test
    fun theServicesAnswerIsReadToo() {
        val json = """{"matches":[
            {"utcDate":"2026-12-30T19:30:00Z","status":"TIMED","matchday":18,"homeTeam":{"name":"Fulham FC","shortName":"Fulham"},"awayTeam":{"name":"Arsenal FC","shortName":"Arsenal"},"score":{"fullTime":{"home":null,"away":null}}},
            {"utcDate":"2026-12-28T15:00:00Z","status":"FINISHED","matchday":17,"homeTeam":{"name":"Leeds United FC"},"awayTeam":{"shortName":"Everton"},"score":{"fullTime":{"home":0,"away":3}}},
            {"utcDate":"2027-01-09T00:00:00Z","status":"SCHEDULED","stage":"LAST_16","homeTeam":{"shortName":"Inter"},"awayTeam":{"shortName":"Porto"},"score":{"fullTime":{"home":null,"away":null}}},
            {"utcDate":"2027-01-10T15:00:00Z","status":"TIMED","homeTeam":{"shortName":""},"awayTeam":{"shortName":"Nobody"}}]}"""
        val all = Football.parseFd(json, pl)
        assertEquals(3, all.size)
        assertEquals(Football.Match("pl", Instant.parse("2026-12-30T19:30:00Z").toEpochMilli(), true, "Fulham", "Arsenal", "", "Matchday 18"), all[0])
        assertEquals("Leeds United", all[1].home); assertEquals("0\u20133", all[1].score)
        assertFalse(all[2].timed); assertEquals("Last 16", all[2].round)
    }

    @Test
    fun theWeekIsCountedOnTheTvsOwnClock() {
        fun at(iso: String, home: String = "A") = Football.Match("pl", Instant.parse(iso).toEpochMilli(), true, home, "B")
        val today = LocalDate.of(2026, 12, 29)
        val all = listOf(
            at("2026-12-29T03:00:00Z", "yesterday evening in Phoenix"),
            at("2026-12-29T19:30:00Z", "today"),
            at("2027-01-05T05:00:00Z", "the seventh day, late evening"),
            at("2027-01-05T07:30:00Z", "the eighth day"),
            at("2026-12-29T12:00:00Z", "today, earlier"))
        assertEquals(listOf("today, earlier", "today", "the seventh day, late evening"), Football.thisWeek(all, today, phoenix).map { it.home })
        // The last three days' matches are kept for their highlights, the latest first.
        val past = listOf(at("2026-12-29T03:00:00Z", "yesterday evening"), at("2026-12-26T20:00:00Z", "three days ago"),
            at("2026-12-26T05:00:00Z", "four days ago, late evening"), at("2026-12-29T19:30:00Z", "today"))
        assertEquals(listOf("yesterday evening", "three days ago"), Football.recent(past, today, phoenix).map { it.home })
    }

    @Test
    fun aMatchIsOverOnceItHasAScoreOrEnoughTimeHasPassed() {
        val kickoff = Instant.parse("2026-12-29T19:30:00Z").toEpochMilli()
        val match = Football.Match("pl", kickoff, true, "A", "B")
        assertFalse(Football.isOver(match, kickoff + 100 * 60_000L))
        assertTrue(Football.isOver(match, kickoff + 151 * 60_000L))
        assertTrue(Football.isOver(match.copy(score = "1\u20130"), kickoff))
        assertFalse("a match with only a day cannot be timed out", Football.isOver(match.copy(timed = false), kickoff + 300 * 60_000L))
    }

    @Test
    fun namesAreTidiedWithoutLosingTheClub() {
        assertEquals("Arsenal", Football.tidy("Arsenal FC"))
        assertEquals("Bournemouth", Football.tidy("AFC Bournemouth"))
        assertEquals("Hull City", Football.tidy("Hull City AFC"))
        assertEquals("Real Madrid", Football.tidy("Real Madrid CF"))
        assertEquals("Manchester United", Football.tidy("Manchester United FC"))
        assertEquals("a name that is only the short form stays", "FC", Football.tidy("FC"))
    }

    @Test
    fun whereItIsShownAndWhatCanBeChosen() {
        assertEquals("Peacock or USA Network", Football.usuallyOn(pl))
        assertEquals("", Football.usuallyOn(Football.league("eredivisie")))
        assertTrue("every service named in the table is known", Football.LEAGUES.flatMap { it.us }.all { it in Football.OUTLETS })
        assertEquals(listOf("pl", "championship"), Football.available(hasKey = false).map { it.key })
        assertEquals(Football.LEAGUES.size, Football.available(hasKey = true).size)
        assertTrue(Football.OUTLETS.getValue("Paramount+").app!!.matches("Paramount+"))
        assertTrue(Football.LIVE_TV.matches("YouTube TV"))
        assertFalse(Football.LIVE_TV.matches("YouTube"))
        assertEquals("an unknown key falls back to the first league", "pl", Football.league("nonsense").key)
    }

    @Test
    fun aRefusalIsExplainedInTheServicesOwnWords() {
        assertEquals("Specified period must not exceed 10 days.", Football.reason("""{"message":"Specified period must not exceed 10 days.","errorCode":400}"""))
        assertEquals("no reason given", Football.reason("<html>Bad Request</html>"))
        assertEquals("no reason given", Football.reason(""))
        assertEquals(160, Football.reason("""{"message":"${"x".repeat(400)}"}""").length)
    }

    @Test
    fun aStoredWeekComesBackTheSame() {
        val week = listOf(Football.Match("pl", 1798572600000, true, "Fulham", "Arsenal", "", "Matchday 18"), Football.Match("pl", 1798500000000, false, "A", "B", "1\u20130"))
        assertEquals(week, Football.fromJson(Football.toJson(week)))
        assertEquals(emptyList<Football.Match>(), Football.fromJson("nonsense"))
    }
}
