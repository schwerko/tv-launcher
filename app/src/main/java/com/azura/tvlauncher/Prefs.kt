package com.azura.tvlauncher

import android.content.Context
import androidx.core.text.util.LocalePreferences

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    var hidden: Set<String>
        get() = sp.getStringSet("hidden", emptySet())?.toSet() ?: emptySet()
        set(value) = sp.edit().putStringSet("hidden", value.toSet()).apply()

    var pinned: Set<String>
        get() = sp.getStringSet("pinned", emptySet())?.toSet() ?: emptySet()
        set(value) = sp.edit().putStringSet("pinned", value.toSet()).apply()

    /** Everything a backup may carry (see [Backup]); keys and tokens are not among it. */
    fun exportBackup(version: String): String = Backup.export(sp.all, version)

    /** Writes the checked settings of a backup over the current ones; settings it lacks stay. */
    fun restoreBackup(values: Map<String, Any>) {
        val e = sp.edit()
        for ((key, value) in values) when (value) {
            is String -> e.putString(key, value)
            is Boolean -> e.putBoolean(key, value)
            is Set<*> -> e.putStringSet(key, value.filterIsInstance<String>().toSet())
        }
        // Older versions read the calendar addresses from "ics"; keep the two in step.
        (values["calendars"] as? String)?.let { c -> e.putString("ics", Calendars.fromJson(c).joinToString(" ") { it.url }) }
        // A background that needs a key this TV doesn't have would only show an error.
        if (values["wallpaper"] == WallpaperService.UNSPLASH && unsplashKey.isBlank()) e.putString("wallpaper", WallpaperService.COMMONS)
        e.apply()
    }

    /** The home grid's order and folders (HomeLayout JSON); empty until the user rearranges something. */
    var layout: String
        get() = sp.getString("layout", "") ?: ""
        set(value) = sp.edit().putString("layout", value).apply()

    /** Empty means "use WeatherService.defaultCity()" (derived from the box's time zone). */
    var city: String
        get() = sp.getString("city", "") ?: ""
        set(value) = sp.edit().putString("city", value.trim()).apply()

    /** Until the user picks one, whatever the box's region (or its regional preference) uses. */
    var fahrenheit: Boolean
        get() = sp.getBoolean("fahrenheit", LocalePreferences.getTemperatureUnit() == LocalePreferences.TemperatureUnit.FAHRENHEIT)
        set(value) = sp.edit().putBoolean("fahrenheit", value).apply()

    /** Background: WallpaperService.NONE / COMMONS / UNSPLASH, or image URLs. */
    var wallpaper: String
        get() = (sp.getString("wallpaper", "") ?: "").let {
            // 1.0 stored "bing"; those daily photos now come from Wikimedia Commons instead.
            if (it == WallpaperService.LEGACY_BING) WallpaperService.COMMONS else it
        }
        set(value) = sp.edit().putString("wallpaper", value.trim()).apply()

    /** The viewer's own TMDB key or read-access token, for the trial "new and coming up" row. Never in backups. */
    var tmdbKey: String
        get() = sp.getString("tmdb_key", "") ?: ""
        set(value) = sp.edit().putString("tmdb_key", value.trim()).apply()

    var releasesEnabled: Boolean
        get() = sp.getBoolean("releases_enabled", true)
        set(value) = sp.edit().putBoolean("releases_enabled", value).apply()

    /** Which list the "new and coming up" row shows: a [Releases.Mode] key. */
    var releasesMode: String
        get() = sp.getString("releases_mode", "new") ?: "new"
        set(value) = sp.edit().putString("releases_mode", value).apply()

    /** For the genre list: the chosen [Releases.Genre] key, and the first year of the decade (0 for any time). */
    var releasesGenre: String
        get() = sp.getString("releases_genre", "comedy") ?: "comedy"
        set(value) = sp.edit().putString("releases_genre", value).apply()

    var releasesDecade: Int
        get() = sp.getInt("releases_decade", 0)
        set(value) = sp.edit().putInt("releases_decade", value).apply()

    /** The last row fetched for a list (see [Releases.toJson]), so the row is there at once. */
    fun releasesCache(mode: String): String = sp.getString("releases_cache_$mode", "") ?: ""

    /** The day and logic version that row was fetched with. */
    fun releasesStamp(mode: String): String = sp.getString("releases_date_$mode", "") ?: ""

    fun storeReleases(mode: String, json: String, stamp: String) =
        sp.edit().putString("releases_cache_$mode", json).putString("releases_date_$mode", stamp).apply()

    /** The viewer's own football-data.org key, for more leagues in the trial football row. Never in backups. */
    var footballKey: String
        get() = sp.getString("football_key", "") ?: ""
        set(value) = sp.edit().putString("football_key", value.trim()).apply()

    var footballEnabled: Boolean
        get() = sp.getBoolean("football_enabled", true)
        set(value) = sp.edit().putBoolean("football_enabled", value).apply()

    /** A [Football.League] key. */
    var footballLeague: String
        get() = sp.getString("football_league", "pl") ?: "pl"
        set(value) = sp.edit().putString("football_league", value).apply()

    /** The week last fetched for a league, the day it was fetched, and whether it came from football-data.org. */
    fun footballCache(league: String): String = sp.getString("football_cache_$league", "") ?: ""
    fun footballStamp(league: String): String = sp.getString("football_date_$league", "") ?: ""
    fun storeFootball(league: String, json: String, stamp: String) =
        sp.edit().putString("football_cache_$league", json).putString("football_date_$league", stamp).apply()

    val footballOpenOverride: String get() = sp.getString("football_open", "") ?: ""
    val footballFdOverride: String get() = sp.getString("football_fd", "") ?: ""

    /** For testing against a stand-in server; read in debug builds only. */
    val tmdbApiOverride: String get() = sp.getString("tmdb_api", "") ?: ""
    val tmdbImagesOverride: String get() = sp.getString("tmdb_images", "") ?: ""

    /** Unsplash API access key (unsplash.com/developers), for the Unsplash background source. */
    var unsplashKey: String
        get() = sp.getString("unsplash_key", "") ?: ""
        set(value) = sp.edit().putString("unsplash_key", value.trim()).apply()

    /** The welcome guide's current step, or 0 when it isn't running, so it survives a restart. */
    var guideStep: Int
        get() = sp.getInt("guide_step", 0)
        set(value) = sp.edit().putInt("guide_step", value).apply()

    /** True once the Home button option has been offered; after that it waits in Settings. */
    var homeOffered: Boolean
        get() = sp.getBoolean("home_offered", false)
        set(value) = sp.edit().putBoolean("home_offered", value).apply()

    /** True while the user is in Android's settings switching the Home button service on. */
    var homeAwaiting: Boolean
        get() = sp.getBoolean("home_awaiting", false)
        set(value) = sp.edit().putBoolean("home_awaiting", value).apply()

    /** True from when the Home button service was seen running until the user turns it off here. */
    var homeWanted: Boolean
        get() = sp.getBoolean("home_wanted", false)
        set(value) = sp.edit().putBoolean("home_wanted", value).apply()

    /** True once the Support button has been put away from the home screen (it stays under Settings). */
    /** "Navigation sounds" in Settings: the click of a move and of OK, inside the launcher. */
    var navSounds: Boolean
        get() = sp.getBoolean("nav_sounds", true)
        set(value) = sp.edit().putBoolean("nav_sounds", value).apply()

    var supportTucked: Boolean
        get() = sp.getBoolean("support_tucked", false)
        set(value) = sp.edit().putBoolean("support_tucked", value).apply()

    /** True once someone who bought the app has been thanked and told it is now free. */
    var thanksShown: Boolean
        get() = sp.getBoolean("thanks_shown", false)
        set(value) = sp.edit().putBoolean("thanks_shown", value).apply()

    /** True once the first launch is over (named after the hint that versions up to 1.7 showed). */
    var hintShown: Boolean
        get() = sp.getBoolean("hint_shown", false)
        set(value) = sp.edit().putBoolean("hint_shown", value).apply()

    /** Cielo Connect API key from home.cielowigle.com (menu > Home Assistant). */
    var cieloApiKey: String
        get() = sp.getString("cielo_key", "") ?: ""
        set(value) = sp.edit().putString("cielo_key", value.trim()).apply()

    /** MAC of the Cielo device last shown on the card. */
    var cieloDevice: String
        get() = sp.getString("cielo_device", "") ?: ""
        set(value) = sp.edit().putString("cielo_device", value).apply()

    /** Access token Cielo issued for the key; a key only logs in once, so this must persist. */
    var cieloToken: String
        get() = sp.getString("cielo_token", "") ?: ""
        set(value) = sp.edit().putString("cielo_token", value).apply()

    /** Which model answers the Ask panel: "gemini" (free) or "claude". */
    var assistant: String
        get() = sp.getString("assistant", "gemini") ?: "gemini"
        set(value) = sp.edit().putString("assistant", value).apply()

    /** Google AI Studio key for Gemini. */
    var geminiApiKey: String
        get() = sp.getString("gemini_key", "") ?: ""
        set(value) = sp.edit().putString("gemini_key", value.trim()).apply()

    /** Anthropic API key for the Ask panel. */
    var claudeApiKey: String
        get() = sp.getString("claude_key", "") ?: ""
        set(value) = sp.edit().putString("claude_key", value.trim()).apply()

    /**
     * Calendar feeds (Google Calendar "secret address", Outlook "published ICS"), each with a name
     * and colour. Versions before 2.0 kept only the addresses, under "ics"; that key is still
     * written so the two always agree.
     */
    var calendars: List<Cal>
        get() = sp.getString("calendars", null)?.let { Calendars.fromJson(it) }
            ?: Calendars.parse(sp.getString("ics", "") ?: "", emptyList())
        set(value) = sp.edit().putString("calendars", Calendars.toJson(value))
            .putString("ics", value.joinToString(" ") { it.url }).apply()

    /** The feed addresses alone, separated by spaces. */
    val icsUrl: String get() = calendars.joinToString(" ") { it.url }

    /** RSS/Atom feed URLs for the headlines row, separated by whitespace. */
    var newsUrls: String
        get() = sp.getString("news", "") ?: ""
        set(value) = sp.edit().putString("news", value.trim()).apply()

    /** Home Assistant server, e.g. http://homeassistant.local:8123. */
    var haUrl: String
        get() = sp.getString("ha_url", "") ?: ""
        set(value) = sp.edit().putString("ha_url", value.trim()).apply()

    /** Long-lived access token from the user's Home Assistant profile page. */
    var haToken: String
        get() = sp.getString("ha_token", "") ?: ""
        set(value) = sp.edit().putString("ha_token", value.trim()).apply()

    /** Entity ids shown on the Home Assistant row, in display order, separated by spaces. */
    var haEntities: List<String>
        get() = (sp.getString("ha_entities", "") ?: "").split(' ').filter { it.isNotBlank() }
        set(value) = sp.edit().putString("ha_entities", value.joinToString(" ")).apply()

    /** Whether the "What's on tonight" card is wanted (it also needs an Ask key). */
    var tonightEnabled: Boolean
        get() = sp.getBoolean("tonight_enabled", true)
        set(value) = sp.edit().putBoolean("tonight_enabled", value).apply()

    /** Kinds of things the viewer likes, folded into the "What's on tonight" question. */
    var tonightInterests: List<String>
        get() = (sp.getString("tonight_interests", "") ?: "").split('|').map { it.trim() }.filter { it.isNotBlank() }
        set(value) = sp.edit().putString("tonight_interests", value.joinToString("|")).apply()

    /** The "What's on tonight" lines, cached for the day they were written. */
    var tonightDate: String
        get() = sp.getString("tonight_date", "") ?: ""
        set(value) = sp.edit().putString("tonight_date", value).apply()
    var tonightText: String
        get() = sp.getString("tonight_text", "") ?: ""
        set(value) = sp.edit().putString("tonight_text", value).apply()
    var tonightTitles: List<String>
        get() = (sp.getString("tonight_titles", "") ?: "").split('|').map { it.trim() }.filter { it.isNotBlank() }
        set(value) = sp.edit().putString("tonight_titles", value.joinToString("|")).apply()

    /** How see-through the cards are: "standard", "glass" or "clear". */
    var cardStyle: String
        get() = sp.getString("card_style", "standard") ?: "standard"
        set(value) = sp.edit().putString("card_style", value).apply()

    /** Home-screen theme: "photo" (background photos, blue accent) or "dark" (black, grey, white). */
    var theme: String
        get() = sp.getString("theme", "photo") ?: "photo"
        set(value) = sp.edit().putString("theme", value).apply()

    /** Mitsubishi Comfort (Kumo) indoor units with their local-control secrets, as a JSON array. */
    var kumoUnits: List<KumoClient.Unit>
        get() = runCatching {
            val a = org.json.JSONArray(sp.getString("kumo_units", "[]") ?: "[]")
            (0 until a.length()).map { KumoClient.Unit.fromJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList())
        set(value) = sp.edit().putString("kumo_units", org.json.JSONArray().apply { value.forEach { put(it.toJson()) } }.toString()).apply()

    /** Serial of the Mitsubishi unit last shown on the card. */
    var kumoSelected: String
        get() = sp.getString("kumo_selected", "") ?: ""
        set(value) = sp.edit().putString("kumo_selected", value).apply()

    /** Mitsubishi Comfort account email, remembered to pre-fill the next sign-in (the password is never stored). */
    var kumoEmail: String
        get() = sp.getString("kumo_email", "") ?: ""
        set(value) = sp.edit().putString("kumo_email", value.trim()).apply()

    /** Mitsubishi Comfort refresh token, for units controlled through the cloud (renewed on use). */
    var kumoRefresh: String
        get() = sp.getString("kumo_refresh", "") ?: ""
        set(value) = sp.edit().putString("kumo_refresh", value).apply()
}
