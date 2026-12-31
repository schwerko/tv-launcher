package com.azura.tvlauncher

import org.json.JSONArray
import org.json.JSONObject

/**
 * A backup of how the launcher is set up, as a small JSON text the phone page can download and
 * hand back. It carries a fixed list of settings and nothing else: no API keys, tokens,
 * passwords or account details ever go into it, so the promise that stored keys are never shown
 * holds for backups too. It does include the calendar links, which are private.
 */
object Backup {
    private const val MARK = "tv-launcher-backup"
    private const val FORMAT = 1
    private const val MAX_TEXT = 60_000

    /** Text settings that are carried over, by their preference key. */
    val TEXTS = listOf("layout", "city", "theme", "wallpaper", "news", "calendars", "ha_url", "ha_entities", "tonight_interests", "assistant", "card_style")
    val FLAGS = listOf("fahrenheit", "tonight_enabled", "support_tucked", "nav_sounds")
    val SETS = listOf("hidden", "pinned")

    /** [all] is every stored preference; only the listed ones are taken from it. */
    fun export(all: Map<String, *>, version: String): String {
        val settings = JSONObject()
        for (key in TEXTS) (all[key] as? String)?.let { settings.put(key, it) }
        // A setup that came from before 2.0 has its calendar links only under the old key.
        if (!settings.has("calendars")) (all["ics"] as? String)?.takeIf { it.isNotBlank() }
            ?.let { settings.put("calendars", Calendars.toJson(Calendars.parse(it, emptyList()))) }
        for (key in FLAGS) (all[key] as? Boolean)?.let { settings.put(key, it) }
        for (key in SETS) (all[key] as? Set<*>)?.let { set -> settings.put(key, JSONArray(set.filterIsInstance<String>().sorted())) }
        return JSONObject().put("app", MARK).put("format", FORMAT).put("version", version).put("settings", settings).toString(2)
    }

    /**
     * The settings in a backup text, checked: String, Boolean or Set<String> by key. Unknown
     * keys and values of the wrong kind are left out. Null if the text is not a backup at all.
     */
    fun read(text: String): Map<String, Any>? {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return null
        if (root.optString("app") != MARK || root.optInt("format") != FORMAT) return null
        val settings = root.optJSONObject("settings") ?: return null
        val out = LinkedHashMap<String, Any>()
        for (key in TEXTS) (settings.opt(key) as? String)?.takeIf { it.length <= MAX_TEXT && valid(key, it) }?.let { out[key] = it }
        for (key in FLAGS) (settings.opt(key) as? Boolean)?.let { out[key] = it }
        for (key in SETS) (settings.opt(key) as? JSONArray)?.let { a ->
            out[key] = (0 until a.length()).mapNotNull { a.opt(it) as? String }.filter { it.length < 256 }.toSet()
        }
        return out
    }

    private fun valid(key: String, value: String): Boolean = when (key) {
        "theme" -> value == "photo" || value == "dark"
        "assistant" -> value == "gemini" || value == "claude"
        "card_style" -> value == "standard" || value == "glass" || value == "clear"
        "calendars" -> value.isBlank() || Calendars.fromJson(value).isNotEmpty() || value.trim() == "[]"
        "layout" -> value.isBlank() || HomeLayout.parse(value).isNotEmpty() || value.trim() == "[]"
        else -> true
    }
}
