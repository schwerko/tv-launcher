package com.azura.tvlauncher

import org.json.JSONArray
import org.json.JSONObject

/** One calendar feed: its private ICS address, whose it is, and which colour marks it. */
data class Cal(val url: String, val name: String, val color: Int)

/** The list of calendar feeds, and the text form used to type or paste it. */
object Calendars {

    /** One colour per calendar, in the order they are handed out. */
    val PALETTE = intArrayOf(0xFF8F87E8.toInt(), 0xFF2DB58A.toInt(), 0xFFE0693F.toInt(), 0xFFDC6690.toInt(), 0xFFE8A53A.toInt(), 0xFF4D9BE6.toInt())

    fun colorOf(cal: Cal): Int = PALETTE[Math.floorMod(cal.color, PALETTE.size)]

    fun fromJson(json: String): List<Cal> = runCatching {
        val a = JSONArray(json)
        (0 until a.length()).map { a.getJSONObject(it) }.map { Cal(it.getString("url"), it.optString("name"), it.optInt("color")) }
    }.getOrDefault(emptyList())

    fun toJson(cals: List<Cal>): String = JSONArray().apply {
        cals.forEach { put(JSONObject().put("url", it.url).put("name", it.name).put("color", it.color)) }
    }.toString()

    /**
     * Reads what was typed or pasted: one calendar per line, an optional name in front of the
     * link ("Mia https://…"). Several links on a line, as older versions stored them, each become
     * a calendar. A link that was already known keeps its colour, and its name unless a new one
     * is given, so reordering the lines never swaps people's colours.
     */
    fun parse(text: String, existing: List<Cal>): List<Cal> {
        val known = existing.associateBy { it.url }
        val out = ArrayList<Cal>()
        for (line in text.lines()) {
            var name = ""
            for (word in line.split(Regex("[\\s,;]+")).filter { it.isNotBlank() }) {
                if (LINK.containsMatchIn(word)) {
                    val url = word.substring(LINK.find(word)!!.range.first)
                    if (out.none { it.url == url }) {
                        val old = known[url]
                        val label = name.trim().trimEnd(':', '=', '|', '-').trim().take(16)
                        out.add(Cal(url, label.ifEmpty { old?.name.orEmpty() }, old?.color ?: -1))
                    }
                    name = ""
                } else name += " $word"
            }
        }
        // New calendars take the colours nobody has yet, then start over.
        val used = out.map { it.color }.filter { it >= 0 }.toMutableSet()
        return out.map { cal ->
            if (cal.color >= 0) cal else {
                val next = PALETTE.indices.firstOrNull { it !in used } ?: (used.size % PALETTE.size)
                used.add(next)
                cal.copy(color = next)
            }
        }
    }

    fun toText(cals: List<Cal>): String = cals.joinToString("\n") { if (it.name.isBlank()) it.url else "${it.name} ${it.url}" }

    private val LINK = Regex("(https?|webcals?)://", RegexOption.IGNORE_CASE)
}
