package com.azura.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {
    private val cals = Calendars.toJson(listOf(Cal("https://cal.example/secret/basic.ics", "Mia", 2)))
    private val layout = HomeLayout.toJson(listOf(Entry.App("a"), Entry.Group(Folder("f1", "Kids", listOf("b")))))
    private val stored: Map<String, Any> = mapOf(
        "layout" to layout, "city" to "Denver", "theme" to "dark", "calendars" to cals, "ha_url" to "http://ha.local:8123",
        "fahrenheit" to true, "hidden" to setOf("x", "y"),
        // None of these may ever leave the TV.
        "gemini_key" to "AIza-secret", "claude_key" to "sk-ant-secret", "cielo_key" to "c-secret", "cielo_token" to "t-secret",
        "unsplash_key" to "u-secret", "ha_token" to "eyJ-secret", "kumo_units" to "[{\"password\":\"p-secret\"}]",
        "kumo_refresh" to "r-secret", "kumo_email" to "someone@example.com",
        // State, not settings.
        "home_wanted" to true, "home_awaiting" to true, "guide_step" to 3, "tonight_text" to "cached",
    )

    @Test
    fun roundTripKeepsTheSettings() {
        val read = Backup.read(Backup.export(stored, "2.0.0"))!!
        assertEquals(layout, read["layout"])
        assertEquals("Denver", read["city"])
        assertEquals("dark", read["theme"])
        assertEquals(cals, read["calendars"])
        assertEquals(true, read["fahrenheit"])
        assertEquals(setOf("x", "y"), read["hidden"])
    }

    @Test
    fun aSetupFromBeforeNamedCalendarsStillBacksUpItsLinks() {
        val old: Map<String, Any> = mapOf("ics" to "https://a.example/x.ics https://b.example/y.ics", "city" to "Denver")
        val read = Backup.read(Backup.export(old, "2.0.0"))!!
        assertEquals(listOf(Cal("https://a.example/x.ics", "", 0), Cal("https://b.example/y.ics", "", 1)),
            Calendars.fromJson(read["calendars"] as String))
        // Once calendars have names, those are what is saved.
        val named = old + ("calendars" to cals)
        assertEquals(cals, Backup.read(Backup.export(named, "2.0.0"))!!["calendars"])
    }

    @Test
    fun navigationSoundsSwitchedOffComeBackSwitchedOff() {
        val read = Backup.read(Backup.export(mapOf("nav_sounds" to false, "city" to "Denver"), "2.0.0"))!!
        assertEquals(false, read["nav_sounds"])
    }

    @Test
    fun keysTokensAndStateNeverGoIntoABackup() {
        val text = Backup.export(stored, "2.0.0")
        for (secret in listOf("secret", "someone@example.com", "home_wanted", "home_awaiting", "guide_step", "cached", "kumo", "token", "_key")) {
            assertFalse("$secret leaked into the backup", text.contains(secret, ignoreCase = true) && secret != "secret")
        }
        assertFalse(text.contains("AIza") || text.contains("sk-ant") || text.contains("eyJ") || text.contains("-secret"))
        // The calendar link is the one private thing that is meant to be in it.
        assertTrue(text.contains("cal.example"))
    }

    @Test
    fun aBackupCannotSmuggleInKeysOrState() {
        val forged = """{"app":"tv-launcher-backup","format":1,"settings":{"city":"Paris","gemini_key":"x","home_wanted":true,
            "license":"y","theme":"neon","assistant":7,"fahrenheit":"yes","hidden":["a",5,"b"],"layout":"not json","calendars":"{}"}}"""
        assertEquals(mapOf("city" to "Paris", "hidden" to setOf("a", "b")), Backup.read(forged))
    }

    @Test
    fun otherTextIsNotABackup() {
        assertNull(Backup.read(""))
        assertNull(Backup.read("hello"))
        assertNull(Backup.read("{}"))
        assertNull(Backup.read("""{"app":"tv-launcher-backup","format":99,"settings":{}}"""))
        assertNull(Backup.read("""{"app":"something-else","format":1,"settings":{}}"""))
        assertEquals(emptyMap<String, Any>(), Backup.read("""{"app":"tv-launcher-backup","format":1,"settings":{}}"""))
    }
}
