package com.azura.tvlauncher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDate

/**
 * "New and coming up": recent films and new series on the streaming apps that are installed,
 * from TMDB, whose streaming-service data comes from JustWatch.
 *
 * A TRIAL, and off in every build unless Gradle is run with -Ptmdb=true (BuildConfig.TMDB_TRIAL).
 * TMDB's API is free for non-commercial use only, and TMDB decides what counts; they have been
 * asked in writing (28 Dec 2026) whether a free app with a tip jar qualifies. Until they agree,
 * this must not be in a build that goes to Google Play: the bundle task refuses the flag.
 *
 * It uses the viewer's own TMDB key, kept on the TV like the other keys. Per installed service
 * it asks for popular films released in the last few months, series that began recently, and
 * series about to begin. TMDB can filter by release date but not by the day a title reached a
 * service, so "new" is an approximation, and "coming up" depends on a service being listed for
 * a title before it starts, which is often not the case. Titles and pictures go nowhere else.
 */
object Releases {
    const val API = "https://api.themoviedb.org/3"
    const val IMAGES = "https://image.tmdb.org/t/p/"
    /** A 16:9 backdrop size TMDB offers; the cards are about 240dp wide. */
    const val IMAGE_SIZE = "w780"

    /** What TMDB requires an app to say, shown in the credits. */
    const val NOTICE = "This product uses the TMDB API but is not endorsed or certified by TMDB. " +
        "Streaming availability is provided by JustWatch."

    private const val NEW_FILM_DAYS = 120L
    private const val NEW_SERIES_DAYS = 60L
    private const val AHEAD_DAYS = 60L
    private const val PER_SERVICE_NEW = 4
    private const val PER_SERVICE_AHEAD = 3
    /** How many turns of "out now" lead the row before what is coming; the rest of "out now" follows. */
    private const val LEAD_ROUNDS = 2
    const val MAX_CARDS = 18
    private const val MAX_OVERVIEW = 500
    private const val MAX_WAYS = 5
    private const val TOP_MIN_VOTES = 500

    /**
     * A streaming app: its packages (TV edition first), the names TMDB lists it under (ids are
     * looked up at run time, since one service can have several entries and they differ by
     * country), and a link that opens the app's own search where it has one.
     */
    class Service(
        val label: String, val packages: List<String>, val names: Regex, val search: ((String) -> String)? = null,
        /**
         * TMDB ids of the service's own network (the studio side: "Netflix" as the maker of a
         * series), with the name each must carry. A series is tied to its network as soon as it is
         * announced, long before any streaming service is listed for it, so this is where "coming
         * up" comes from. Each id's name is checked at run time and a mismatch is skipped.
         */
        val networks: List<Int> = emptyList(), val networkNames: Regex = names,
        /**
         * For a service whose app ignores search text sent from outside: the Wikidata properties
         * holding its own id for a film and for a series, and the link that id makes. The link
         * opens the title itself (see [exactLinks]).
         */
        val exact: Exact? = null,
    )

    class Exact(val filmProperty: String, val seriesProperty: String, val link: (id: String, tv: Boolean, name: String, region: String) -> String?)

    val SERVICES = listOf(
        Service("Netflix", listOf("com.netflix.ninja", "com.netflix.mediaclient"), Regex("Netflix"), { "https://www.netflix.com/search?q=$it" },
            listOf(213), exact = Exact("P1874", "P1874") { id, _, _, _ -> if (id.all { it.isDigit() }) "https://www.netflix.com/title/$id" else null }),
        Service("Disney+", listOf("com.disney.disneyplus"), Regex("Disney ?(Plus|\\+)"), { "https://www.disneyplus.com/search?q=$it" },
            listOf(2739)),
        Service("Prime Video", listOf("com.amazon.amazonvideo.livingroom", "com.amazon.avod.thirdpartyclient"), Regex("Amazon Prime Video"), { "https://app.primevideo.com/search?phrase=$it" },
            listOf(1024), Regex("(Amazon )?Prime Video|Amazon( Studios)?")),
        Service("HBO Max", listOf("com.wbd.stream"), Regex("(HBO )?Max"), { "https://play.max.com/search?q=$it" },
            listOf(49, 3186), Regex("HBO|(HBO )?Max"),
            // Older entries are "series/urn:hbo:…", which today's app does not open.
            Exact("P8298", "P8298") { id, _, _, _ -> if (Regex("(show|movie)/[A-Za-z0-9-]+").matches(id)) "https://play.hbomax.com/$id" else null }),
        Service("Apple TV", listOf("com.apple.atve.androidtv.appletv", "com.apple.atve.android.appletv"), Regex("Apple TV( ?(Plus|\\+))?"), { "https://tv.apple.com/search?term=$it" },
            listOf(2552), exact = Exact("P9586", "P9751") { id, tv, name, region ->
                if (!Regex("umc\\.cmc\\.[a-z0-9]+").matches(id)) null
                else "https://tv.apple.com/${region.lowercase()}/${if (tv) "show" else "movie"}/${slug(name)}/$id"
            }),
        Service("Hulu", listOf("com.hulu.livingroomplus", "com.hulu.plus"), Regex("Hulu"), null, listOf(453)),
        Service("Paramount+", listOf("com.cbs.ott", "com.cbs.app"), Regex("Paramount ?(Plus|\\+)( Premium| Essential| with Showtime)?"), null,
            listOf(4330), Regex("Paramount ?(Plus|\\+)")),
        Service("Peacock", listOf("com.peacocktv.peacockandroid"), Regex("Peacock( Premium( Plus)?)?"), null, listOf(3353), Regex("Peacock")),
    )

    data class Title(
        val id: Int,
        val name: String,
        /** ISO date of release (films) or first episode (series). */
        val date: String,
        /** TMDB image path, starting with a slash. */
        val image: String,
        val tv: Boolean,
        /** Label of the [Service] it was found on. */
        val service: String,
        /** True when [date] is still ahead. */
        val upcoming: Boolean,
        val popularity: Double = 0.0,
        val overview: String = "",
        /** A link that opens this very title in its service's app, when one is known; else blank. */
        val link: String = "",
        /** TMDB's average vote out of ten, or 0 when it has none. */
        val rating: Double = 0.0,
    )

    /**
     * For the log when a service matched nothing: the names TMDB does list that share the
     * service's first word, so a renamed service shows up at once. Provider names are public.
     */
    fun similarNames(providersJson: String, label: String): List<String> {
        val word = label.substringBefore(' ').trimEnd('+')
        val results = runCatching { JSONObject(providersJson).optJSONArray("results") }.getOrNull() ?: return emptyList()
        return (0 until results.length()).map { results.getJSONObject(it).optString("provider_name").trim() }
            .filter { it.contains(word, ignoreCase = true) }.distinct().take(8)
    }

    /** Bump when what is fetched changes, so a stored row from the older logic is fetched afresh. */
    const val VERSION = 7

    /** What the row shows; chosen with the button that is the row's title. */
    enum class Mode(val key: String) {
        /** Recent films and new series on the installed services, and series announced by their networks. */
        NEW("new"),
        /** What the world is watching this week, whichever service it is on; each title is then looked up on the installed ones. */
        TRENDING("trending"),
        /** The most looked-for titles on the installed services, of any age. */
        POPULAR("popular"),
        /** The best-rated titles on the installed services, among those with enough votes to mean something. */
        TOP("top"),
        /** One kind of film and series on the installed services, from one decade or from any time. */
        GENRE("genre");

        companion object { fun of(key: String) = values().firstOrNull { it.key == key } ?: NEW }
    }

    /** TMDB hands out a short v3 key and a long read-access token; either may be pasted in. */
    fun isShortKey(key: String) = Regex("[0-9a-fA-F]{32}").matches(key.trim())

    /** Ids of every TMDB provider entry whose name is one of the service's names. */
    fun providerIds(providersJson: String, names: Regex): List<Int> {
        val results = JSONObject(providersJson).optJSONArray("results") ?: return emptyList()
        return (0 until results.length()).mapNotNull { i ->
            val p = results.getJSONObject(i)
            if (names.matches(p.optString("provider_name").trim())) p.optInt("provider_id", -1).takeIf { it > 0 } else null
        }.distinct().sorted()
    }

    /** Path and query (no key) for one list. Films go by release date, series by the date of their first episode. */
    fun discoverPath(tv: Boolean, providers: List<Int>, region: String, language: String, from: LocalDate, to: LocalDate, ascending: Boolean, page: Int = 1): String {
        val date = if (tv) "first_air_date" else "primary_release_date"
        val sort = if (ascending) "$date.asc" else "popularity.desc"
        return "/discover/${if (tv) "tv" else "movie"}" +
            "?with_watch_providers=${providers.joinToString("%7C")}" +
            "&watch_region=${enc(region)}&with_watch_monetization_types=flatrate" +
            "&$date.gte=$from&$date.lte=$to&sort_by=$sort" +
            "&include_adult=false&language=${enc(language)}&page=$page"
    }

    /** Series from one network that begin between the two dates, soonest first. */
    fun networkPath(network: Int, language: String, from: LocalDate, to: LocalDate, page: Int = 1): String =
        "/discover/tv?with_networks=$network&first_air_date.gte=$from&first_air_date.lte=$to" +
            "&sort_by=first_air_date.asc&include_adult=false&language=${enc(language)}&page=$page"

    /** The name in a /network/{id} answer, or blank. */
    fun networkName(json: String): String = runCatching { text(JSONObject(json), "name") }.getOrDefault("")

    /** Reads one result page. Entries without a picture, a name or a date are left out; an upright poster stands in for a missing wide picture. */
    fun parse(json: String, tv: Boolean, service: String, today: LocalDate): List<Title> {
        val results = JSONObject(json).optJSONArray("results") ?: return emptyList()
        return (0 until results.length()).mapNotNull { i -> item(results.getJSONObject(i), tv, service, today) }
    }

    private fun item(o: JSONObject, tv: Boolean, service: String, today: LocalDate): Title? {
        val name = text(o, if (tv) "name" else "title")
        val date = text(o, if (tv) "first_air_date" else "release_date")
        val image = text(o, "backdrop_path").ifBlank { text(o, "poster_path") }
        val day = runCatching { LocalDate.parse(date) }.getOrNull()
        return if (name.isBlank() || image.isBlank() || day == null || !o.has("id")) null
        else Title(o.getInt("id"), name, date, image, tv, service, day.isAfter(today), o.optDouble("popularity", 0.0),
            text(o, "overview").take(MAX_OVERVIEW), rating = o.optDouble("vote_average", 0.0))
    }

    // ---- The other lists ---------------------------------------------------------------------

    const val TRENDING_PATH = "/trending/all/week"

    /**
     * A kind of film and series to choose in the row. TMDB numbers its genres separately for
     * films and for series and cuts them differently (films have "Action" and "Adventure", series
     * one "Action & Adventure"), so each choice here names the numbers on both sides; an empty
     * side means TMDB has no such genre there. The numbers are TMDB's own and have not changed in years.
     */
    class Genre(val key: String, val film: List<Int>, val tv: List<Int>)

    /** In the order of the `release_genres` names in the resources. */
    val GENRES = listOf(
        Genre("action", listOf(28, 12), listOf(10759)),
        Genre("comedy", listOf(35), listOf(35)),
        Genre("drama", listOf(18), listOf(18)),
        Genre("crime", listOf(80), listOf(80)),
        Genre("mystery", listOf(9648), listOf(9648)),
        Genre("thriller", listOf(53), emptyList()),
        Genre("horror", listOf(27), emptyList()),
        Genre("scifi", listOf(878, 14), listOf(10765)),
        Genre("romance", listOf(10749), emptyList()),
        Genre("animation", listOf(16), listOf(16)),
        Genre("family", listOf(10751), listOf(10751, 10762)),
        Genre("documentary", listOf(99), listOf(99)),
        Genre("history", listOf(36, 10752), listOf(10768)),
        Genre("western", listOf(37), listOf(37)),
        Genre("music", listOf(10402), emptyList()),
        Genre("reality", emptyList(), listOf(10764)),
    )

    /** The first year of each decade on offer; 0 is any time, and the last stands for everything before 1970. */
    val DECADES = listOf(0, 2020, 2010, 2000, 1990, 1980, 1970, 1960)

    /** The first and last day a decade choice covers, or null for any time. */
    fun decadeSpan(decade: Int): Pair<LocalDate, LocalDate>? = when {
        decade <= 0 -> null
        decade <= 1960 -> LocalDate.of(1900, 1, 1) to LocalDate.of(1969, 12, 31)
        else -> LocalDate.of(decade, 1, 1) to LocalDate.of(decade + 9, 12, 31)
    }

    /** The most looked-for titles of some genres on these providers, from a span of years if one is given. */
    fun genrePath(tv: Boolean, providers: List<Int>, genres: List<Int>, region: String, language: String, span: Pair<LocalDate, LocalDate>?, page: Int = 1): String {
        val date = if (tv) "first_air_date" else "primary_release_date"
        return "/discover/${if (tv) "tv" else "movie"}" +
            "?with_watch_providers=${providers.joinToString("%7C")}" +
            "&watch_region=${enc(region)}&with_watch_monetization_types=flatrate" +
            "&with_genres=${genres.joinToString("%7C")}" +
            (if (span == null) "" else "&$date.gte=${span.first}&$date.lte=${span.second}") +
            "&sort_by=popularity.desc&include_adult=false&language=${enc(language)}&page=$page"
    }

    /** Titles on these providers of any age: the most looked-for, or the best rated among those with enough votes. */
    fun rankedPath(tv: Boolean, providers: List<Int>, region: String, language: String, top: Boolean, page: Int = 1): String =
        "/discover/${if (tv) "tv" else "movie"}" +
            "?with_watch_providers=${providers.joinToString("%7C")}" +
            "&watch_region=${enc(region)}&with_watch_monetization_types=flatrate" +
            (if (top) "&sort_by=vote_average.desc&vote_count.gte=$TOP_MIN_VOTES" else "&sort_by=popularity.desc") +
            "&include_adult=false&language=${enc(language)}&page=$page"

    /** A trending page, which mixes films, series and people, in its own order. People are left out; no service is known yet. */
    fun trending(json: String, today: LocalDate): List<Title> {
        val results = JSONObject(json).optJSONArray("results") ?: return emptyList()
        return (0 until results.length()).mapNotNull { i ->
            val o = results.getJSONObject(i)
            when (o.optString("media_type")) {
                "movie" -> item(o, false, "", today)
                "tv" -> item(o, true, "", today)
                else -> null
            }
        }
    }

    fun watchPath(title: Title): String = "/${if (title.tv) "tv" else "movie"}/${title.id}/watch/providers"

    // ---- One title looked at closely: where it can be watched, and its trailer ----------------

    /** Where a title can be watched in a country, by the names of the services, the best known first. */
    data class Ways(
        val stream: List<String>, val free: List<String>, val rent: List<String>, val buy: List<String>,
        /** TMDB's own page for this title and country, which carries JustWatch's links to each service; blank if none was given. */
        val link: String = "",
    ) {
        val none: Boolean get() = stream.isEmpty() && free.isEmpty() && rent.isEmpty() && buy.isEmpty()
    }

    /** Reads a title's watch-providers answer for one country; a service is named once, under the cheapest way it offers. */
    fun ways(watchJson: String, region: String): Ways = runCatching {
        val here = JSONObject(watchJson).optJSONObject("results")?.optJSONObject(region.uppercase()) ?: return Ways(emptyList(), emptyList(), emptyList(), emptyList())
        val taken = HashSet<String>()
        fun names(vararg kinds: String): List<String> {
            val found = ArrayList<Pair<Int, String>>()
            for (kind in kinds) {
                val list = here.optJSONArray(kind) ?: continue
                for (i in 0 until list.length()) {
                    val p = list.getJSONObject(i)
                    val name = text(p, "provider_name")
                    if (name.isNotBlank()) found += p.optInt("display_priority", 999) to name
                }
            }
            return found.sortedBy { it.first }.map { it.second }.filter { taken.add(it) }.take(MAX_WAYS)
        }
        // Only TMDB's own address is passed on: it ends up in a QR code for the viewer's phone.
        val link = text(here, "link").takeIf { Regex("https://www\\.themoviedb\\.org/[A-Za-z0-9/_?=&%.-]+").matches(it) }.orEmpty()
        Ways(names("flatrate"), names("free", "ads"), names("rent"), names("buy"), link)
    }.getOrDefault(Ways(emptyList(), emptyList(), emptyList(), emptyList()))

    fun videosPath(title: Title, language: String): String =
        "/${if (title.tv) "tv" else "movie"}/${title.id}/videos?language=${enc(language)}" +
            "&include_video_language=${enc(language.substringBefore('-'))},en,null"

    /** The YouTube id of the trailer to show: an official trailer first, then any trailer, then a teaser. Blank if there is none. */
    fun trailer(videosJson: String): String = runCatching {
        val results = JSONObject(videosJson).optJSONArray("results") ?: return ""
        val onYouTube = (0 until results.length()).map { results.getJSONObject(it) }
            .filter { it.optString("site") == "YouTube" && Regex("[A-Za-z0-9_-]{6,20}").matches(it.optString("key")) }
        fun pick(type: String, officialOnly: Boolean) =
            onYouTube.firstOrNull { it.optString("type") == type && (!officialOnly || it.optBoolean("official")) }
        (pick("Trailer", true) ?: pick("Trailer", false) ?: pick("Teaser", false))?.optString("key").orEmpty()
    }.getOrDefault("")

    /** The link to a title's own page in one service's app, asked of Wikidata; blank when it is not known. */
    suspend fun ownPage(title: Title, service: Service, region: String, wikidata: String = WIKIDATA): String = withContext(Dispatchers.IO) {
        if (service.exact == null) return@withContext ""
        runCatching {
            val q = wikidataQuery(title.tv, listOf(title.id), listOf(service))
            val r = Net.request("GET", "$wikidata?format=json&query=${enc(q)}", mapOf("Accept" to "application/sparql-results+json"))
            val ids = if (r.code in 200..299) wikidataIds(r.body) else emptyMap()
            withLinks(listOf(title.copy(service = service.label)), ids, ids, region).first().link
        }.getOrDefault("")
    }

    /** Looks one title up: where it can be watched (null if that could not be fetched) and its trailer's YouTube id (blank if none). */
    suspend fun details(key: String, title: Title, region: String, language: String, api: String = API): Pair<Ways?, String> =
        withContext(Dispatchers.IO) {
            val where = runCatching { ways(get(api, watchPath(title), key), region) }.getOrNull()
            val video = runCatching { trailer(get(api, videosPath(title, language), key)) }.getOrDefault("")
            where to video
        }

    /**
     * Which of the services (label to its provider ids) streams a title in a country, from the
     * title's watch-providers answer; blank when none does (it may be for rent, in cinemas, or elsewhere).
     */
    fun serviceIn(watchJson: String, region: String, services: List<Pair<String, List<Int>>>): String = runCatching {
        val here = JSONObject(watchJson).optJSONObject("results")?.optJSONObject(region.uppercase()) ?: return ""
        val on = HashSet<Int>()
        for (kind in listOf("flatrate", "free", "ads")) {
            val list = here.optJSONArray(kind) ?: continue
            for (i in 0 until list.length()) on += list.getJSONObject(i).optInt("provider_id", -1)
        }
        services.firstOrNull { (_, ids) -> ids.any { it in on } }?.first.orEmpty()
    }.getOrDefault("")

    /** The services taking turns, each giving its best by [score], a title appearing once. */
    fun takeTurns(perService: List<List<Title>>, each: Int, limit: Int = MAX_CARDS, score: (Title) -> Double): List<Title> {
        val seen = HashSet<Pair<Boolean, Int>>()
        val out = ArrayList<Title>()
        val queues = perService.map { list -> ArrayDeque(list.distinctBy { it.tv to it.id }.sortedByDescending(score)) }
        var round = 0
        while (round < each && queues.any { it.isNotEmpty() }) {
            for (q in queues) {
                // A title another service already gave is passed over, so this one still gets its turn.
                while (q.isNotEmpty()) { val t = q.removeFirst(); if (seen.add(t.tv to t.id)) { out += t; break } }
            }
            round++
        }
        return out.take(limit)
    }

    // ---- Opening the title itself ------------------------------------------------------------
    //
    // Netflix, HBO Max and Apple TV ignore a search sent from outside; they do open a link to a
    // title's own page, which needs the service's id for it. TMDB does not hold those ids.
    // Wikidata (public domain, no key) does for many titles, and files each under its TMDB id, so
    // one question per kind (films, series) covers the whole row. Only TMDB ids are sent.

    const val WIKIDATA = "https://query.wikidata.org/sparql"

    /** The question for Wikidata: for these TMDB ids, each service's own id where it has one. */
    fun wikidataQuery(tv: Boolean, ids: List<Int>, services: List<Service>): String {
        val wanted = services.mapNotNull { it.exact }.map { if (tv) it.seriesProperty else it.filmProperty }.distinct()
        return "SELECT ?tmdb " + wanted.joinToString(" ") { "?$it" } +
            " WHERE { VALUES ?tmdb { " + ids.distinct().joinToString(" ") { "\"$it\"" } + " } " +
            "?item wdt:${if (tv) "P4983" else "P4947"} ?tmdb . " +
            wanted.joinToString(" ") { "OPTIONAL { ?item wdt:$it ?$it }" } + " }"
    }

    /** Wikidata's answer as TMDB id to (property to the service's id). */
    fun wikidataIds(json: String): Map<Int, Map<String, String>> = runCatching {
        val rows = JSONObject(json).getJSONObject("results").getJSONArray("bindings")
        val out = HashMap<Int, HashMap<String, String>>()
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            val tmdb = row.optJSONObject("tmdb")?.optString("value")?.toIntOrNull() ?: continue
            val entry = out.getOrPut(tmdb) { HashMap() }
            for (name in row.keys()) if (name != "tmdb") row.optJSONObject(name)?.optString("value")?.takeIf { it.isNotBlank() }?.let { entry.putIfAbsent(name, it) }
        }
        out
    }.getOrDefault(emptyMap())

    /** Each title with the link to its own page filled in where its service's id is known. */
    fun withLinks(titles: List<Title>, films: Map<Int, Map<String, String>>, series: Map<Int, Map<String, String>>, region: String): List<Title> =
        titles.map { t ->
            val exact = SERVICES.firstOrNull { it.label == t.service }?.exact ?: return@map t
            val id = (if (t.tv) series else films)[t.id]?.get(if (t.tv) exact.seriesProperty else exact.filmProperty) ?: return@map t
            t.copy(link = exact.link(id, t.tv, t.name, region).orEmpty())
        }

    private fun slug(name: String): String =
        java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()
            .replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "title" }

    /**
     * One row from the per-service lists. What is out now leads, the most popular first and the
     * services taking turns so one busy service doesn't fill the row; after two turns comes what
     * is coming (each service's most looked-for few, soonest first), reached without scrolling to the end; then the rest of
     * what is out now. A title on two services appears once.
     */
    fun arrange(perService: List<List<Title>>, limit: Int = MAX_CARDS, all: Boolean = false): List<Title> {
        val seen = HashSet<Pair<Boolean, Int>>()
        val lead = ArrayList<Title>()
        val rest = ArrayList<Title>()
        // With [all] nothing is held back: the row's first cards are the same, and "Load more" has the rest to draw on.
        val queues = perService.map { list -> ArrayDeque(list.filter { !it.upcoming }.sortedByDescending { it.popularity }.take(if (all) Int.MAX_VALUE else PER_SERVICE_NEW)) }
        var round = 0
        while (queues.any { it.isNotEmpty() }) {
            for (q in queues) q.removeFirstOrNull()?.let { if (seen.add(it.tv to it.id)) (if (round < LEAD_ROUNDS) lead else rest) += it }
            round++
        }
        val ahead = perService.flatMap { list -> list.filter { it.upcoming }.distinctBy { it.tv to it.id }.sortedByDescending { it.popularity }.take(PER_SERVICE_AHEAD) }
            .sortedBy { it.date }.filter { seen.add(it.tv to it.id) }
        val later = if (!all) emptyList() else perService.flatten().filter { it.upcoming }.sortedBy { it.date }.filter { seen.add(it.tv to it.id) }
        return (lead + ahead + rest + later).take(limit)
    }

    fun toJson(titles: List<Title>): String = JSONArray().apply {
        titles.forEach { t ->
            put(JSONObject().put("id", t.id).put("name", t.name).put("date", t.date).put("image", t.image)
                .put("tv", t.tv).put("service", t.service).put("upcoming", t.upcoming).put("popularity", t.popularity)
                .put("overview", t.overview).put("link", t.link).put("rating", t.rating))
        }
    }.toString()

    /** A stored row, with "coming up" worked out afresh so yesterday's upcoming title is today's new one. */
    fun fromJson(json: String, today: LocalDate): List<Title> = runCatching {
        val a = JSONArray(json)
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val date = o.getString("date")
            Title(o.getInt("id"), o.getString("name"), date, o.getString("image"), o.getBoolean("tv"), o.getString("service"),
                LocalDate.parse(date).isAfter(today), o.optDouble("popularity", 0.0), o.optString("overview"), o.optString("link"), o.optDouble("rating", 0.0))
        }
    }.getOrDefault(emptyList())

    /** Thrown with a message that is safe to log or show: it never carries the address or the key. */
    class Failure(message: String) : Exception(message)

    /**
     * Fetches the row for the given services (those installed). Roughly two requests to learn
     * the provider ids, then three per service; nothing is sent but the filters themselves.
     */
    suspend fun fetch(
        key: String, services: List<Service>, region: String, language: String, today: LocalDate,
        api: String = API, wikidata: String = WIKIDATA, mode: Mode = Mode.NEW,
        /** For [Mode.GENRE]: which kind, and the first year of the decade (0 for any time). */
        genre: Genre? = null, decade: Int = 0,
        /** Which page of each list to ask for. Everything found on it comes back, in row order; the caller shows as much as it wants. */
        page: Int = 1,
        /** Told, per service, how many provider entries matched and how many titles each list held: counts and the service's name only. */
        note: (String) -> Unit = {},
    ): List<Title> = withContext(Dispatchers.IO) {
        if (services.isEmpty()) return@withContext emptyList()
        val movieProviders = get(api, "/watch/providers/movie?watch_region=${enc(region)}&language=${enc(language)}", key)
        val tvProviders = get(api, "/watch/providers/tv?watch_region=${enc(region)}&language=${enc(language)}", key)
        val lists = if (mode != Mode.NEW) emptyList() else services.map { svc ->
            val found = ArrayList<Title>()
            val filmIds = providerIds(movieProviders, svc.names)
            val tvIds = providerIds(tvProviders, svc.names)
            var films = 0; var series = 0; var ahead = 0
            if (filmIds.isNotEmpty()) {
                found += parse(get(api, discoverPath(false, filmIds, region, language, today.minusDays(NEW_FILM_DAYS), today, false, page), key), false, svc.label, today).also { films = it.size }
            }
            if (tvIds.isNotEmpty()) {
                found += parse(get(api, discoverPath(true, tvIds, region, language, today.minusDays(NEW_SERIES_DAYS), today, false, page), key), true, svc.label, today).also { series = it.size }
                found += parse(get(api, discoverPath(true, tvIds, region, language, today.plusDays(1), today.plusDays(AHEAD_DAYS), true, page), key), true, svc.label, today).also { ahead = it.size }
            }
            // The service's own network: series are tied to it from the day they are announced.
            var networksOk = 0; var announced = 0
            for (network in svc.networks) {
                try {
                    val name = networkName(get(api, "/network/$network", key))
                    if (!svc.networkNames.matches(name)) { note("${svc.label}: network $network is not this service, skipped"); continue }
                    networksOk++
                    found += parse(get(api, networkPath(network, language, today.plusDays(1), today.plusDays(AHEAD_DAYS), page), key), true, svc.label, today).also { announced += it.size }
                } catch (e: Failure) {
                    note("${svc.label}: network $network: ${e.message}")
                }
            }
            note("${svc.label}: provider entries films=${filmIds.size} tv=${tvIds.size}; found films=$films series=$series ahead=$ahead; networks=$networksOk announced=$announced")
            if (filmIds.isEmpty() && tvIds.isEmpty()) note("${svc.label}: no entry by that name; TMDB lists ${similarNames(movieProviders, svc.label)}")
            found
        }
        val row = when (mode) {
            Mode.NEW -> arrange(lists, limit = Int.MAX_VALUE, all = true)
            Mode.POPULAR, Mode.TOP -> {
                val top = mode == Mode.TOP
                val ranked = services.map { svc ->
                    val found = ArrayList<Title>()
                    val filmIds = providerIds(movieProviders, svc.names)
                    val tvIds = providerIds(tvProviders, svc.names)
                    if (filmIds.isNotEmpty()) found += parse(get(api, rankedPath(false, filmIds, region, language, top, page), key), false, svc.label, today)
                    if (tvIds.isNotEmpty()) found += parse(get(api, rankedPath(true, tvIds, region, language, top, page), key), true, svc.label, today)
                    note("${svc.label}: ${mode.key} found=${found.size}")
                    found.filter { !it.upcoming }
                }
                takeTurns(ranked, Int.MAX_VALUE, Int.MAX_VALUE) { if (top) it.rating else it.popularity }
            }
            Mode.GENRE -> {
                val kind = genre ?: GENRES.first()
                val span = decadeSpan(decade)
                val found = services.map { svc ->
                    val list = ArrayList<Title>()
                    val filmIds = providerIds(movieProviders, svc.names)
                    val tvIds = providerIds(tvProviders, svc.names)
                    if (filmIds.isNotEmpty() && kind.film.isNotEmpty()) list += parse(get(api, genrePath(false, filmIds, kind.film, region, language, span, page), key), false, svc.label, today)
                    if (tvIds.isNotEmpty() && kind.tv.isNotEmpty()) list += parse(get(api, genrePath(true, tvIds, kind.tv, region, language, span, page), key), true, svc.label, today)
                    note("${svc.label}: genre ${kind.key} decade=$decade found=${list.size}")
                    list.filter { !it.upcoming }
                }
                takeTurns(found, Int.MAX_VALUE, Int.MAX_VALUE) { it.popularity }
            }
            Mode.TRENDING -> {
                val ids = services.map { svc -> svc.label to (providerIds(movieProviders, svc.names) + providerIds(tvProviders, svc.names)).distinct() }
                val found = trending(get(api, "$TRENDING_PATH?language=${enc(language)}&page=$page", key), today)
                // Trending says what, not where: ask for each title which of the installed services has it.
                val placed = found.map { t ->
                    val where = runCatching { serviceIn(get(api, watchPath(t), key), region, ids) }.getOrDefault("")
                    t.copy(service = where)
                }
                note("trending found=${found.size} on installed services=${placed.count { it.service.isNotBlank() }}")
                placed
            }
        }
        // Where a service only opens a title by its own id, ask Wikidata for the ids. Failing that, the row is as it was.
        val linkable = row.filter { t -> services.any { it.label == t.service && it.exact != null } }
        if (linkable.isEmpty()) return@withContext row
        fun ask(tv: Boolean): Map<Int, Map<String, String>> {
            val ids = linkable.filter { it.tv == tv }.map { it.id }
            if (ids.isEmpty()) return emptyMap()
            return runCatching {
                val q = wikidataQuery(tv, ids, services)
                val r = Net.request("GET", "$wikidata?format=json&query=${enc(q)}", mapOf("Accept" to "application/sparql-results+json"))
                if (r.code in 200..299) wikidataIds(r.body) else emptyMap()
            }.getOrDefault(emptyMap())
        }
        val linked = withLinks(row, ask(false), ask(true), region)
        note("own-page links: ${linked.count { it.link.isNotBlank() }} of ${linkable.size} titles on services that need one")
        linked
    }

    private fun get(api: String, pathAndQuery: String, key: String): String {
        val k = key.trim()
        val short = isShortKey(k)
        val url = api + pathAndQuery + if (short) "&api_key=$k" else ""
        val headers = if (short) emptyMap() else mapOf("Authorization" to "Bearer $k")
        // Not Net.get: its error text carries the address, and with a short key that includes the key.
        val response = try {
            Net.request("GET", url, headers)
        } catch (e: Exception) {
            throw Failure("TMDB could not be reached (${e.javaClass.simpleName})")
        }
        return when (response.code) {
            in 200..299 -> response.body
            401 -> throw Failure("TMDB did not accept the key")
            429 -> throw Failure("TMDB asked to slow down")
            else -> throw Failure("TMDB answered ${response.code}")
        }
    }

    private fun text(o: JSONObject, name: String): String = if (o.isNull(name)) "" else o.optString(name).trim()
    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
