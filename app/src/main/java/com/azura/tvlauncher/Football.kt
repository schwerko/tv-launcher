package com.azura.tvlauncher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * "Football this week": a league's matches for the coming seven days, each with where it is
 * usually shown and a way into that app.
 *
 * A TRIAL, off unless Gradle is run with -Psports=true (BuildConfig.SPORTS_TRIAL), until it has
 * been lived with. Nothing here is licensed data that a store build could not carry:
 *
 *  - Without a key the fixtures come from openfootball's football.json, which is in the public
 *    domain. Only the English leagues there carry real kick-off times, so only those are offered.
 *  - With the viewer's own free key from football-data.org the other competitions open up, with
 *    exact times. Its terms ask for a credit line where the data is shown, and for the key to be
 *    kept private, which is why each TV uses its owner's key and none is built in.
 *
 * Neither source says where a match is shown. That comes from a table kept here by hand: which
 * services hold a competition's rights in the United States this season. It names where a league
 * lives, not which channel has a given match (the Premier League is split between Peacock and USA
 * Network, and the split is decided a couple of weeks ahead), so the text says "usually". It is
 * shown only on TVs set to the United States, and needs looking at each summer.
 */
object Football {
    const val OPEN = "https://raw.githubusercontent.com/openfootball/football.json/master"
    const val FD = "https://api.football-data.org/v4"
    /** The line football-data.org's terms ask to be shown with its data. */
    const val FD_CREDIT = "Football data provided by the Football-Data.org API"
    const val OPEN_CREDIT = "Fixtures: openfootball (public domain)"
    const val DAYS = 7
    /** How many days of results are kept beside the week ahead, for their highlights. */
    const val RECENT_DAYS = 3
    /** A match is taken to be over this long after kick-off, whether or not the source has its score yet. */
    private const val MATCH_MILLIS = 150 * 60_000L

    /**
     * @param zone where the league plays; openfootball writes kick-off as local time there.
     * @param openFile the league's file in openfootball, when its times there can be trusted.
     * @param fdCode the competition's code at football-data.org.
     * @param us where it is usually shown in the United States in 2026-27 (names from [OUTLETS]); empty when not known.
     */
    class League(val key: String, val name: String, val zone: String, val openFile: String?, val fdCode: String?, val us: List<String>)

    val LEAGUES = listOf(
        League("pl", "Premier League", "Europe/London", "en.1", "PL", listOf("Peacock", "USA Network")),
        League("laliga", "La Liga", "Europe/Madrid", null, "PD", listOf("ESPN")),
        League("bundesliga", "Bundesliga", "Europe/Berlin", null, "BL1", listOf("Fandango at Home", "USA Network")),
        League("seriea", "Serie A", "Europe/Rome", null, "SA", listOf("Paramount+")),
        League("ligue1", "Ligue 1", "Europe/Paris", null, "FL1", listOf("beIN Sports")),
        League("cl", "Champions League", "Europe/Zurich", null, "CL", listOf("Paramount+")),
        League("championship", "Championship", "Europe/London", "en.2", "ELC", listOf("Paramount+")),
        League("eredivisie", "Eredivisie", "Europe/Amsterdam", null, "DED", emptyList()),
        League("primeira", "Primeira Liga", "Europe/Lisbon", null, "PPL", emptyList()),
        League("brasileirao", "Brasileirão", "America/Sao_Paulo", null, "BSA", emptyList()),
    )

    fun league(key: String) = LEAGUES.firstOrNull { it.key == key } ?: LEAGUES.first()

    /** The leagues that can be shown: all of them with a key, else those openfootball times properly. */
    fun available(hasKey: Boolean) = LEAGUES.filter { (hasKey && it.fdCode != null) || it.openFile != null }

    /**
     * A place a match is shown. [app] matches the name of its app as the TV lists it, so the app
     * is found by what it is called, whatever its package; null means a TV channel with no app
     * of its own here, which a live-TV app carries.
     */
    class Outlet(val name: String, val app: Regex?)

    val OUTLETS = listOf(
        Outlet("Peacock", Regex("Peacock.*", RegexOption.IGNORE_CASE)),
        Outlet("ESPN", Regex("ESPN.*", RegexOption.IGNORE_CASE)),
        Outlet("Paramount+", Regex("Paramount ?(\\+|Plus).*", RegexOption.IGNORE_CASE)),
        Outlet("Fandango at Home", Regex("Fandango.*|Vudu.*", RegexOption.IGNORE_CASE)),
        Outlet("beIN Sports", Regex("beIN.*", RegexOption.IGNORE_CASE)),
        Outlet("USA Network", null),
    ).associateBy { it.name }

    /** Apps that carry ordinary TV channels such as USA Network. */
    val LIVE_TV = Regex("YouTube TV|Sling.*|Fubo.*|Hulu.*|DIRECTV.*|Xfinity.*|Spectrum.*", RegexOption.IGNORE_CASE)

    data class Match(
        val league: String,
        /** Kick-off, in milliseconds since 1970. For a match whose time is not fixed yet, midday of its day where it is played. */
        val kickoff: Long,
        /** False while only the day is known. */
        val timed: Boolean,
        val home: String,
        val away: String,
        /** "2–1" once played, else blank. */
        val score: String = "",
        val round: String = "",
    )

    /** European seasons run from summer to summer: "2026-27" from July 2026 to June 2027. */
    fun season(today: LocalDate): String {
        val start = if (today.monthValue >= 7) today.year else today.year - 1
        return "$start-${"%02d".format((start + 1) % 100)}"
    }

    fun openPath(league: League, today: LocalDate) = "/${season(today)}/${league.openFile}.json"

    /** A day's margin either side, since the service counts days in UTC and the TV in its own time. */
    fun fdPath(league: League, today: LocalDate) =
        "/competitions/${league.fdCode}/matches?dateFrom=${today.minusDays(RECENT_DAYS.toLong() + 1)}&dateTo=${today.plusDays(DAYS.toLong() + 1)}"

    /** Reads an openfootball season file: every match, its local kick-off turned into a moment in time. */
    fun parseOpen(json: String, league: League): List<Match> = runCatching {
        val zone = ZoneId.of(league.zone)
        val matches = JSONObject(json).optJSONArray("matches") ?: return emptyList()
        (0 until matches.length()).mapNotNull { i ->
            val m = matches.getJSONObject(i)
            val day = runCatching { LocalDate.parse(text(m, "date")) }.getOrNull() ?: return@mapNotNull null
            val time = runCatching { LocalTime.parse(text(m, "time")) }.getOrNull()
            val home = tidy(text(m, "team1")); val away = tidy(text(m, "team2"))
            if (home.isBlank() || away.isBlank()) return@mapNotNull null
            val ft = m.optJSONObject("score")?.optJSONArray("ft")
            Match(league.key, ZonedDateTime.of(day, time ?: LocalTime.NOON, zone).toInstant().toEpochMilli(), time != null, home, away,
                if (ft != null && ft.length() == 2) "${ft.optInt(0)}\u2013${ft.optInt(1)}" else "", text(m, "round"))
        }
    }.getOrDefault(emptyList())

    /** Reads football-data.org's answer for a competition's matches. */
    fun parseFd(json: String, league: League): List<Match> = runCatching {
        val matches = JSONObject(json).optJSONArray("matches") ?: return emptyList()
        (0 until matches.length()).mapNotNull { i ->
            val m = matches.getJSONObject(i)
            val at = runCatching { Instant.parse(text(m, "utcDate")) }.getOrNull() ?: return@mapNotNull null
            fun team(side: String) = m.optJSONObject(side)?.let { t -> text(t, "shortName").ifBlank { tidy(text(t, "name")) } }.orEmpty()
            val home = team("homeTeam"); val away = team("awayTeam")
            if (home.isBlank() || away.isBlank()) return@mapNotNull null
            val full = m.optJSONObject("score")?.optJSONObject("fullTime")
            val played = full != null && !full.isNull("home") && !full.isNull("away")
            // "SCHEDULED" is a match with a day but no confirmed time; it is given as midnight.
            val timed = text(m, "status") != "SCHEDULED" || at.atZone(ZoneId.of("UTC")).toLocalTime() != LocalTime.MIDNIGHT
            val round = if (!m.isNull("matchday")) "Matchday ${m.optInt("matchday")}" else text(m, "stage").replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
            Match(league.key, at.toEpochMilli(), timed, home, away, if (played) "${full!!.optInt("home")}\u2013${full.optInt("away")}" else "", round)
        }
    }.getOrDefault(emptyList())

    /** The matches whose day, on this TV's clock, falls in the seven days from today; earliest first. */
    fun thisWeek(matches: List<Match>, today: LocalDate, zone: ZoneId): List<Match> =
        matches.filter { val day = Instant.ofEpochMilli(it.kickoff).atZone(zone).toLocalDate(); !day.isBefore(today) && day.isBefore(today.plusDays(DAYS.toLong())) }
            .sortedWith(compareBy({ it.kickoff }, { it.home }))

    /** The last few days' matches, the latest first: what there may be highlights of. */
    fun recent(matches: List<Match>, today: LocalDate, zone: ZoneId): List<Match> =
        matches.filter { val day = Instant.ofEpochMilli(it.kickoff).atZone(zone).toLocalDate(); day.isBefore(today) && !day.isBefore(today.minusDays(RECENT_DAYS.toLong())) }
            .sortedWith(compareByDescending<Match> { it.kickoff }.thenBy { it.home })

    fun isOver(match: Match, now: Long): Boolean = match.score.isNotBlank() || (match.timed && now > match.kickoff + MATCH_MILLIS)

    /** "Tottenham Hotspur FC" is "Tottenham Hotspur" on a card. */
    fun tidy(name: String): String = name.trim()
        .replace(Regex("^(AFC|FC|CF|SC|AC|AS|SSC|US|OGC|RC|CA|UD|RCD|SV|VfL|VfB|TSG|1\\.) (?=\\S+ ?\\S*$)"), "")
        .replace(Regex(" (AFC|FC|CF|SC|AC|BC|CFC|UD)$"), "").trim()

    /** Where a league is usually shown, as words: "Peacock or USA Network". Blank when not known. */
    fun usuallyOn(league: League): String = league.us.joinToString(" or ")

    fun toJson(matches: List<Match>): String = JSONArray().apply {
        matches.forEach { m ->
            put(JSONObject().put("league", m.league).put("kickoff", m.kickoff).put("timed", m.timed).put("home", m.home).put("away", m.away)
                .put("score", m.score).put("round", m.round))
        }
    }.toString()

    fun fromJson(json: String): List<Match> = runCatching {
        val a = JSONArray(json)
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Match(o.getString("league"), o.getLong("kickoff"), o.getBoolean("timed"), o.getString("home"), o.getString("away"), o.optString("score"), o.optString("round"))
        }
    }.getOrDefault(emptyList())

    /** Thrown with a message that is safe to log or show: it never carries the address or the key. */
    class Failure(message: String) : Exception(message)

    /**
     * A league's matches for the week ahead, followed by the last few days' results. With a key football-data.org is asked; without one, or for a
     * league it does not cover, openfootball's file is read. The second value says which credit applies.
     */
    suspend fun fetch(
        league: League, key: String, today: LocalDate, zone: ZoneId, open: String = OPEN, fd: String = FD,
        /** Told what the service said when it refused; its own words, never the key or the address. */
        note: (String) -> Unit = {},
    ): Pair<List<Match>, Boolean> =
        withContext(Dispatchers.IO) {
            val useFd = key.isNotBlank() && league.fdCode != null
            if (!useFd && league.openFile == null) throw Failure("this league needs a football-data.org key")
            fun ask(): Net.Response = try {
                if (useFd) Net.request("GET", fd + fdPath(league, today), mapOf("X-Auth-Token" to key.trim()))
                else Net.request("GET", open + openPath(league, today))
            } catch (e: Exception) {
                throw Failure("the fixtures could not be reached (${e.javaClass.simpleName})")
            }
            var response = ask()
            // The service now and then refuses a request it accepts a moment later; one more try settles most of those.
            if (response.code == 400 || response.code == 429 || response.code >= 500) {
                note("${league.key}: answered ${response.code} (${reason(response.body)}); trying once more")
                Thread.sleep(RETRY_MILLIS)
                response = ask()
            }
            if (response.code !in 200..299) note("${league.key}: answered ${response.code} (${reason(response.body)})")
            when (response.code) {
                in 200..299 -> Unit
                400, 401, 403 -> throw Failure(if (useFd) "football-data.org refused this league for the key (${response.code})" else "the fixtures were refused (${response.code})")
                404 -> throw Failure("no fixtures were found for this season")
                429 -> throw Failure("the fixtures service asked to slow down")
                else -> throw Failure("the fixtures service answered ${response.code}")
            }
            val all = if (useFd) parseFd(response.body, league) else parseOpen(response.body, league)
            (thisWeek(all, today, zone) + recent(all, today, zone)) to useFd
        }

    /** The service's own explanation of a refusal, cut short; "no reason given" when there is none to read. */
    fun reason(body: String): String =
        runCatching { text(JSONObject(body), "message") }.getOrDefault("").ifBlank { "no reason given" }.replace(Regex("\\s+"), " ").take(160)

    private const val RETRY_MILLIS = 1500L

    private fun text(o: JSONObject, name: String): String = if (o.isNull(name)) "" else o.optString(name).trim()
}
