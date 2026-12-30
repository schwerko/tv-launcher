package com.azura.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ReleasesTest {
    private val today = LocalDate.of(2026, 12, 28)
    private fun service(label: String) = Releases.SERVICES.first { it.label == label }

    private val providers = """{"results":[
        {"provider_id":8,"provider_name":"Netflix","display_priority":0},
        {"provider_id":1796,"provider_name":"Netflix Standard with Ads"},
        {"provider_id":175,"provider_name":"Netflix Kids"},
        {"provider_id":9,"provider_name":"Amazon Prime Video"},
        {"provider_id":119,"provider_name":"Amazon Prime Video"},
        {"provider_id":10,"provider_name":"Amazon Video"},
        {"provider_id":384,"provider_name":"HBO Max"},
        {"provider_id":1899,"provider_name":"Max"},
        {"provider_id":1825,"provider_name":"Max Amazon Channel"},
        {"provider_id":2,"provider_name":"Apple TV"},
        {"provider_id":350,"provider_name":"Apple TV Plus"},
        {"provider_id":337,"provider_name":"Disney Plus"},
        {"provider_id":531,"provider_name":"Paramount Plus"},
        {"provider_id":582,"provider_name":"Paramount+ Amazon Channel"},
        {"provider_id":386,"provider_name":"Peacock"},
        {"provider_id":387,"provider_name":"Peacock Premium"}]}"""

    @Test
    fun providersAreMatchedByWholeName() {
        assertEquals(listOf(8), Releases.providerIds(providers, service("Netflix").names))
        assertEquals(listOf(9, 119), Releases.providerIds(providers, service("Prime Video").names))
        assertEquals(listOf(384, 1899), Releases.providerIds(providers, service("HBO Max").names))
        // Apple's subscription has been listed as "Apple TV Plus" and, since its renaming, as plain "Apple TV".
        // Under the old naming that also catches the store, which the subscription-only filter then ignores.
        assertEquals(listOf(2, 350), Releases.providerIds(providers, service("Apple TV").names))
        val renamed = """{"results":[{"provider_id":350,"provider_name":"Apple TV"},{"provider_id":2,"provider_name":"Apple TV Store"},
            {"provider_id":2243,"provider_name":"Apple TV Amazon Channel"}]}"""
        assertEquals(listOf(350), Releases.providerIds(renamed, service("Apple TV").names))
        assertEquals(listOf("Apple TV", "Apple TV Store", "Apple TV Amazon Channel"), Releases.similarNames(renamed, "Apple TV"))
        assertEquals(listOf("Paramount Plus", "Paramount+ Amazon Channel"), Releases.similarNames(providers, "Paramount+"))
        assertEquals(listOf(337), Releases.providerIds(providers, service("Disney+").names))
        assertEquals(listOf(531), Releases.providerIds(providers, service("Paramount+").names))
        assertEquals(listOf(386, 387), Releases.providerIds(providers, service("Peacock").names))
        assertEquals(emptyList<Int>(), Releases.providerIds(providers, service("Hulu").names))
        assertEquals(emptyList<Int>(), Releases.providerIds("{}", service("Netflix").names))
    }

    @Test
    fun filmsGoByReleaseDateAndSeriesByFirstEpisode() {
        val film = Releases.discoverPath(false, listOf(9, 119), "US", "en-US", today.minusDays(120), today, false)
        assertEquals("/discover/movie?with_watch_providers=9%7C119&watch_region=US&with_watch_monetization_types=flatrate" +
            "&primary_release_date.gte=2026-08-30&primary_release_date.lte=2026-12-28&sort_by=popularity.desc" +
            "&include_adult=false&language=en-US&page=1", film)
        val ahead = Releases.discoverPath(true, listOf(8), "GB", "en-GB", today.plusDays(1), today.plusDays(45), true)
        assertEquals("/discover/tv?with_watch_providers=8&watch_region=GB&with_watch_monetization_types=flatrate" +
            "&first_air_date.gte=2026-12-29&first_air_date.lte=2027-02-11&sort_by=first_air_date.asc" +
            "&include_adult=false&language=en-GB&page=1", ahead)
        assertFalse("no key in the path", film.contains("api_key"))
    }

    @Test
    fun parsingSkipsWhatCannotBeShown() {
        val json = """{"page":1,"results":[
            {"id":1,"title":"Harbour Lights","release_date":"2026-11-02","backdrop_path":"/a.jpg","popularity":88.5},
            {"id":2,"title":"No Picture","release_date":"2026-11-03","backdrop_path":null,"poster_path":null},
            {"id":3,"title":"","release_date":"2026-11-03","backdrop_path":"/c.jpg"},
            {"id":4,"title":"No Date","release_date":"","backdrop_path":"/d.jpg"},
            {"id":5,"title":"Next Year","release_date":"2027-01-09","backdrop_path":"/e.jpg"}]}"""
        val films = Releases.parse(json, false, "Netflix", today)
        assertEquals(listOf(1, 5), films.map { it.id })
        assertEquals(Releases.Title(1, "Harbour Lights", "2026-11-02", "/a.jpg", false, "Netflix", false, 88.5), films[0])
        assertTrue(films[1].upcoming)
        val series = Releases.parse("""{"results":[{"id":9,"name":"Tide Table","first_air_date":"2026-12-28","backdrop_path":"/t.jpg"}]}""", true, "Hulu", today)
        assertEquals("Tide Table", series.single().name)
        assertFalse("today is not upcoming", series.single().upcoming)
        assertEquals(emptyList<Releases.Title>(), Releases.parse("{}", true, "Hulu", today))
    }

    private fun t(id: Int, service: String, popularity: Double, date: String = "2026-12-01", tv: Boolean = false) =
        Releases.Title(id, "T$id", date, "/$id.jpg", tv, service, LocalDate.parse(date).isAfter(today), popularity)

    @Test
    fun servicesTakeTurnsAndComingUpFollowsTheFirstTwoTurns() {
        val netflix = listOf(t(1, "Netflix", 50.0), t(2, "Netflix", 90.0), t(3, "Netflix", 70.0), t(30, "Netflix", 1.0, "2027-01-20", tv = true))
        val disney = listOf(t(4, "Disney+", 10.0), t(2, "Disney+", 95.0), t(31, "Disney+", 1.0, "2027-01-05", tv = true),
            t(31, "Disney+", 1.0, "2027-01-05", tv = true))
        val row = Releases.arrange(listOf(netflix, disney))
        // Turn one: Netflix's best; Disney's best is the same title, already taken. Turn two: 3 and 4.
        // Then what is coming, by date and once each; then the rest of what is out.
        assertEquals(listOf(2, 3, 4, 31, 30, 1), row.map { it.id })
        assertEquals(3, Releases.arrange(listOf(netflix, disney), limit = 3).size)
        // Of many announced series a service's most looked-for three are kept, then shown by date.
        val many = (1..5).map { t(40 + it, "Netflix", it.toDouble(), "2027-01-%02d".format(20 - it), tv = true) }
        assertEquals(listOf(45, 44, 43), Releases.arrange(listOf(many)).map { it.id })
        // For "Load more" nothing is held back: the same first cards, then everything else, the rest of the upcoming last.
        val busy = (1..6).map { t(60 + it, "Netflix", it.toDouble()) } + many
        val everything = Releases.arrange(listOf(busy), limit = Int.MAX_VALUE, all = true).map { it.id }
        assertEquals(listOf(66, 65, 45, 44, 43, 64, 63, 62, 61, 42, 41), everything)
        assertEquals(Releases.arrange(listOf(busy)).take(5).map { it.id }, everything.take(5))
        // A film and a series may share an id; both stay.
        assertEquals(2, Releases.arrange(listOf(listOf(t(7, "Netflix", 5.0), t(7, "Netflix", 4.0, tv = true)))).size)
    }

    @Test
    fun upcomingSeriesComeFromTheServicesOwnNetwork() {
        assertEquals("/discover/tv?with_networks=213&first_air_date.gte=2026-12-29&first_air_date.lte=2027-02-26" +
            "&sort_by=first_air_date.asc&include_adult=false&language=en-US&page=1",
            Releases.networkPath(213, "en-US", today.plusDays(1), today.plusDays(60)))
        assertEquals("Netflix", Releases.networkName("""{"id":213,"name":"Netflix","origin_country":"US"}"""))
        assertEquals("", Releases.networkName("not json"))
        // A wrong id must not pass for the service: the name decides.
        assertTrue(service("Netflix").networkNames.matches("Netflix"))
        assertFalse(service("Netflix").networkNames.matches("Nickelodeon"))
        assertTrue(service("Prime Video").networkNames.matches("Prime Video"))
        assertTrue(service("Apple TV").networkNames.matches("Apple TV+"))
        assertTrue(service("HBO Max").networkNames.matches("HBO"))
        assertFalse(service("HBO Max").networkNames.matches("HBO Latino"))
        // No wide picture yet, as is common before a series starts: the poster stands in.
        val early = Releases.parse("""{"results":[{"id":3,"name":"Not Out Yet","first_air_date":"2027-01-09","backdrop_path":null,"poster_path":"/p.jpg"}]}""", true, "Netflix", today)
        assertEquals("/p.jpg", early.single().image)
        assertTrue(early.single().upcoming)
    }

    @Test
    fun ownPageLinksComeFromWikidataIds() {
        val q = Releases.wikidataQuery(true, listOf(66732, 95396, 66732), Releases.SERVICES)
        assertEquals("SELECT ?tmdb ?P1874 ?P8298 ?P9751 WHERE { VALUES ?tmdb { \"66732\" \"95396\" } ?item wdt:P4983 ?tmdb . " +
            "OPTIONAL { ?item wdt:P1874 ?P1874 } OPTIONAL { ?item wdt:P8298 ?P8298 } OPTIONAL { ?item wdt:P9751 ?P9751 } }", q)
        assertTrue(Releases.wikidataQuery(false, listOf(5), Releases.SERVICES).contains("wdt:P4947 ?tmdb . OPTIONAL { ?item wdt:P1874 ?P1874 } OPTIONAL { ?item wdt:P8298 ?P8298 } OPTIONAL { ?item wdt:P9586 ?P9586 }"))
        val answer = """{"results":{"bindings":[
            {"tmdb":{"value":"66732"},"P1874":{"value":"80057281"},"P9751":{"value":"umc.cmc.6a4s868u4ocy2a9zg6ochi2nd"}},
            {"tmdb":{"value":"95396"},"P9751":{"value":"umc.cmc.1srk2goyh2q2zdxcx605w8vtx"}},
            {"tmdb":{"value":"7"},"P8298":{"value":"series/urn:hbo:series:GXw35cQHtSrnDHQEAAAfA"}},
            {"tmdb":{"value":"8"},"P8298":{"value":"show/9ec0e921-f78f-42e9-a461-5237794afd78"}},
            {"tmdb":{"value":"9"},"P1874":{"value":"javascript:alert(1)"}}]}}"""
        val ids = Releases.wikidataIds(answer)
        assertEquals("80057281", ids[66732]?.get("P1874"))
        fun series(id: Int, service: String, name: String = "Tide Table") = Releases.Title(id, name, "2026-12-01", "/x.jpg", true, service, false)
        val row = Releases.withLinks(listOf(series(66732, "Netflix"), series(95396, "Apple TV", "Séance: The Long Night"), series(66732, "Prime Video"),
            series(7, "HBO Max"), series(8, "HBO Max"), series(9, "Netflix"), series(123, "Netflix")), emptyMap(), ids, "US")
        assertEquals("https://www.netflix.com/title/80057281", row[0].link)
        assertEquals("https://tv.apple.com/us/show/seance-the-long-night/umc.cmc.1srk2goyh2q2zdxcx605w8vtx", row[1].link)
        assertEquals("a service whose search works is left alone", "", row[2].link)
        assertEquals("an old-style id the app cannot open", "", row[3].link)
        assertEquals("https://play.hbomax.com/show/9ec0e921-f78f-42e9-a461-5237794afd78", row[4].link)
        assertEquals("an id that is not an id never becomes a link", "", row[5].link)
        assertEquals("", row[6].link)
        assertEquals(emptyMap<Int, Map<String, String>>(), Releases.wikidataIds("<html>busy</html>"))
    }

    @Test
    fun theOtherListsAskForTheRightThings() {
        assertEquals("/discover/movie?with_watch_providers=8&watch_region=US&with_watch_monetization_types=flatrate" +
            "&sort_by=popularity.desc&include_adult=false&language=en-US&page=1", Releases.rankedPath(false, listOf(8), "US", "en-US", top = false))
        assertTrue(Releases.rankedPath(false, listOf(8), "US", "en-US", top = false, page = 3).endsWith("&page=3"))
        assertTrue(Releases.discoverPath(true, listOf(8), "US", "en-US", today, today, false, page = 2).endsWith("&page=2"))
        assertEquals("/discover/tv?with_watch_providers=9%7C119&watch_region=US&with_watch_monetization_types=flatrate" +
            "&sort_by=vote_average.desc&vote_count.gte=500&include_adult=false&language=en-US&page=1", Releases.rankedPath(true, listOf(9, 119), "US", "en-US", top = true))
        assertEquals(Releases.Mode.TRENDING, Releases.Mode.of("trending"))
        assertEquals("anything unknown is the first list", Releases.Mode.NEW, Releases.Mode.of("nonsense"))
    }

    @Test
    fun aGenreCanBeNarrowedToADecade() {
        val comedy = Releases.GENRES.first { it.key == "comedy" }
        val scifi = Releases.GENRES.first { it.key == "scifi" }
        assertEquals("/discover/movie?with_watch_providers=8&watch_region=US&with_watch_monetization_types=flatrate&with_genres=35" +
            "&primary_release_date.gte=1990-01-01&primary_release_date.lte=1999-12-31&sort_by=popularity.desc&include_adult=false&language=en-US&page=1",
            Releases.genrePath(false, listOf(8), comedy.film, "US", "en-US", Releases.decadeSpan(1990)))
        // Films split science fiction and fantasy, series do not: either counts, and any time means no dates at all.
        assertEquals("/discover/movie?with_watch_providers=8&watch_region=US&with_watch_monetization_types=flatrate&with_genres=878%7C14" +
            "&sort_by=popularity.desc&include_adult=false&language=en-US&page=1", Releases.genrePath(false, listOf(8), scifi.film, "US", "en-US", Releases.decadeSpan(0)))
        assertTrue(Releases.genrePath(true, listOf(8), scifi.tv, "US", "en-US", Releases.decadeSpan(2010))
            .contains("with_genres=10765&first_air_date.gte=2010-01-01&first_air_date.lte=2019-12-31"))
        assertEquals(LocalDate.of(1900, 1, 1) to LocalDate.of(1969, 12, 31), Releases.decadeSpan(1960))
        assertEquals(null, Releases.decadeSpan(0))
        assertEquals("every genre has a different key", Releases.GENRES.size, Releases.GENRES.map { it.key }.toSet().size)
        assertTrue("every genre exists for films or for series", Releases.GENRES.all { it.film.isNotEmpty() || it.tv.isNotEmpty() })
        assertEquals(Releases.Mode.GENRE, Releases.Mode.of("genre"))
    }

    @Test
    fun trendingKeepsItsOrderAndLeavesPeopleOut() {
        val json = """{"results":[
            {"id":5,"media_type":"tv","name":"Tide Table","first_air_date":"2026-11-01","backdrop_path":"/t.jpg","vote_average":8.44},
            {"id":6,"media_type":"person","name":"Someone Famous"},
            {"id":7,"media_type":"movie","title":"Harbour Lights","release_date":"2027-02-01","backdrop_path":"/h.jpg"}]}"""
        val found = Releases.trending(json, today)
        assertEquals(listOf(5, 7), found.map { it.id })
        assertTrue(found[0].tv); assertFalse(found[1].tv)
        assertEquals(8.44, found[0].rating, 0.001)
        assertEquals("no service is known yet", "", found[0].service)
        assertTrue(found[1].upcoming)
        assertEquals("/tv/5/watch/providers", Releases.watchPath(found[0]))
        assertEquals("/movie/7/watch/providers", Releases.watchPath(found[1]))
    }

    @Test
    fun aTitleIsPlacedOnTheFirstInstalledServiceThatStreamsIt() {
        val watch = """{"id":5,"results":{
            "US":{"link":"x","rent":[{"provider_id":2}],"flatrate":[{"provider_id":350},{"provider_id":9}]},
            "GB":{"flatrate":[{"provider_id":8}]}}}"""
        val mine = listOf("Netflix" to listOf(8), "Prime Video" to listOf(9, 119), "Apple TV" to listOf(2, 350))
        assertEquals("Prime Video", Releases.serviceIn(watch, "US", mine))
        assertEquals("the country decides", "Netflix", Releases.serviceIn(watch, "gb", mine))
        assertEquals("only for rent is not streaming", "", Releases.serviceIn("""{"results":{"US":{"rent":[{"provider_id":2}]}}}""", "US", mine))
        assertEquals("", Releases.serviceIn(watch, "FR", mine))
        assertEquals("", Releases.serviceIn("not json", "US", mine))
    }

    @Test
    fun waysToWatchAreNamedOnceBestKnownFirst() {
        val watch = """{"results":{"US":{"link":"https://www.themoviedb.org/movie/7-harbour-lights/watch?locale=US",
            "flatrate":[{"provider_id":15,"provider_name":"Hulu","display_priority":9},{"provider_id":386,"provider_name":"Peacock","display_priority":3}],
            "ads":[{"provider_id":73,"provider_name":"Tubi TV","display_priority":20}],
            "free":[{"provider_id":300,"provider_name":"Pluto TV","display_priority":12}],
            "rent":[{"provider_id":2,"provider_name":"Apple TV Store","display_priority":4},{"provider_id":10,"provider_name":"Amazon Video","display_priority":5}],
            "buy":[{"provider_id":10,"provider_name":"Amazon Video","display_priority":5},{"provider_id":3,"provider_name":"Google Play Movies","display_priority":8}]}}}"""
        val ways = Releases.ways(watch, "us")
        assertEquals(listOf("Peacock", "Hulu"), ways.stream)
        assertEquals(listOf("Pluto TV", "Tubi TV"), ways.free)
        assertEquals(listOf("Apple TV Store", "Amazon Video"), ways.rent)
        assertEquals("a shop already named for renting is not named again", listOf("Google Play Movies"), ways.buy)
        assertFalse(ways.none)
        assertEquals("https://www.themoviedb.org/movie/7-harbour-lights/watch?locale=US", ways.link)
        // Only TMDB's own address may end up in the code for the phone.
        assertEquals("", Releases.ways("""{"results":{"US":{"link":"https://example.com/x","rent":[{"provider_name":"Shop"}]}}}""", "US").link)
        assertEquals("", Releases.ways("""{"results":{"US":{"link":"javascript:alert(1)"}}}""", "US").link)
        assertTrue(Releases.ways(watch, "FR").none)
        assertTrue(Releases.ways("not json", "US").none)
    }

    @Test
    fun theTrailerIsAnOfficialOneWhereThereIs() {
        val videos = """{"results":[
            {"site":"Vimeo","type":"Trailer","official":true,"key":"123456789"},
            {"site":"YouTube","type":"Featurette","official":true,"key":"aaaaaaaaaaa"},
            {"site":"YouTube","type":"Teaser","official":true,"key":"bbbbbbbbbbb"},
            {"site":"YouTube","type":"Trailer","official":false,"key":"ccccccccccc"},
            {"site":"YouTube","type":"Trailer","official":true,"key":"dQw4w9WgXcQ"}]}"""
        assertEquals("dQw4w9WgXcQ", Releases.trailer(videos))
        assertEquals("bbbbbbbbbbb", Releases.trailer("""{"results":[{"site":"YouTube","type":"Teaser","key":"bbbbbbbbbbb"}]}"""))
        assertEquals("a key that is not a video id is not used", "", Releases.trailer("""{"results":[{"site":"YouTube","type":"Trailer","key":"x&list=evil"}]}"""))
        assertEquals("", Releases.trailer("""{"results":[]}"""))
        assertEquals("", Releases.trailer("nonsense"))
        val film = Releases.Title(7, "Harbour Lights", "2026-11-02", "/a.jpg", false, "", false)
        assertEquals("/movie/7/videos?language=en-US&include_video_language=en,en,null", Releases.videosPath(film, "en-US"))
        assertEquals("/tv/7/videos?language=de-DE&include_video_language=de,en,null", Releases.videosPath(film.copy(tv = true), "de-DE"))
    }

    @Test
    fun rankedListsGiveEachServiceItsTurn() {
        val netflix = listOf(t(1, "Netflix", 50.0), t(2, "Netflix", 90.0), t(3, "Netflix", 70.0))
        val disney = listOf(t(2, "Disney+", 95.0), t(4, "Disney+", 10.0), t(5, "Disney+", 5.0))
        // Disney's best is Netflix's too and already taken, so Disney gives its next instead of losing the turn.
        assertEquals(listOf(2, 4, 3, 5), Releases.takeTurns(listOf(netflix, disney), each = 2) { it.popularity }.map { it.id })
        val byRating = listOf(t(1, "Netflix", 99.0).copy(rating = 6.1), t(2, "Netflix", 1.0).copy(rating = 9.2))
        assertEquals(listOf(2, 1), Releases.takeTurns(listOf(byRating), each = 6) { it.rating }.map { it.id })
        assertEquals(1, Releases.takeTurns(listOf(netflix, disney), each = 6, limit = 1) { it.popularity }.size)
    }

    @Test
    fun aStoredRowIsReadBackWithTodaysEyes() {
        val row = listOf(t(1, "Netflix", 9.0).copy(overview = "A lighthouse keeper's last winter.", link = "https://www.netflix.com/title/1"),
            t(2, "Netflix", 1.0, "2027-01-05", tv = true))
        assertEquals(row, Releases.fromJson(Releases.toJson(row), today))
        assertFalse(Releases.fromJson(Releases.toJson(row), LocalDate.of(2027, 1, 5))[1].upcoming)
        assertEquals(emptyList<Releases.Title>(), Releases.fromJson("not json", today))
    }

    @Test
    fun theTwoKindsOfKeyAreToldApart() {
        assertTrue(Releases.isShortKey("0123456789abcdef0123456789abcdef"))
        assertFalse(Releases.isShortKey("eyJhbGciOiJIUzI1NiJ9.eyJhdWQiOiJ4In0.abc"))
        assertFalse(Releases.isShortKey(""))
    }
}
