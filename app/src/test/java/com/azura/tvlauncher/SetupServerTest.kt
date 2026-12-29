package com.azura.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

class SetupServerTest {

    private fun request(url: String, method: String, body: String? = null): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 5000
        conn.readTimeout = 5000
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            conn.outputStream.use { it.write(body.toByteArray()) }
        }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.readText() ?: ""
        conn.disconnect()
        return code to text
    }

    @Test
    fun formRoundTrip() {
        var saved: Map<String, String>? = null
        val server = SetupServer(
            port = 18765,
            current = { mapOf("city" to "Denver", "ics" to "https://cal.example/private-abc/basic.ics", "ha_url" to "http://ha.local:8123") },
            secretsSet = { setOf("gemini_key") },
            onSave = { saved = it },
        )
        assertTrue("server should start on a LAN address", server.start())
        try {
            // Without the code nothing that is already set may be visible.
            val (getCode, first) = request(server.address, "GET")
            assertEquals(200, getCode)
            assertTrue(first.contains("Enter the code shown on the TV"))
            for (private in listOf("Denver", "private-abc", "ha.local", "Already set", server.code)) {
                assertTrue("$private shown before the code", !first.contains(private))
            }

            val (formCode, page) = request(server.address, "POST", "code=${server.code}")
            assertEquals(200, formCode)
            assertEquals("the code alone saves nothing", null, saved)
            assertTrue(page.contains("https://cal.example/private-abc/basic.ics"))
            assertTrue(page.contains("value=\"Denver\""))
            assertTrue("the TMDB field belongs to trial builds only", !page.contains("tmdb_key"))
            assertTrue("secrets are never echoed", !page.contains("value=\"AIza"))
            assertTrue(page.contains("Already set. Leave blank to keep it."))

            val (wrong, wrongPage) = request(server.address, "POST", "code=${if (server.code == "0000") "0001" else "0000"}&save=1&city=Paris")
            assertEquals(403, wrong)
            assertTrue(wrongPage.contains("Wrong code"))
            assertTrue(!wrongPage.contains("private-abc"))
            assertEquals(null, saved)

            val body = "code=${server.code}&save=1&city=Paris%20%26%20Lyon&gemini_key=&claude_key=sk-ant-1&ics=https%3A%2F%2Fa.example%2Fx.ics%0Ahttps%3A%2F%2Fb.example%2Fy.ics"
            val (ok, okPage) = request(server.address, "POST", body)
            assertEquals(200, ok)
            assertTrue(okPage.contains("Saved to the TV"))
            val s = saved!!
            assertEquals("Paris & Lyon", s["city"])
            assertTrue("only settings are passed on", "code" !in s && "save" !in s)
            assertEquals("sk-ant-1", s["claude_key"])
            assertTrue("blank secret is dropped so the old key is kept", !s.containsKey("gemini_key"))
            assertEquals("https://a.example/x.ics\nhttps://b.example/y.ics", s["ics"])

            assertEquals(404, request(server.address + "nope", "GET").first)
        } finally {
            server.stop()
        }
    }

    @Test
    fun trialBuildsOfferTheTmdbKeyAndNeverShowItBack() {
        var saved: Map<String, String>? = null
        val server = SetupServer(18768, { emptyMap() }, { setOf("tmdb_key") }, { saved = it }, tmdb = true)
        assertTrue(server.start())
        try {
            val (_, page) = request(server.address, "POST", "code=${server.code}")
            assertTrue(page.contains("name=\"tmdb_key\""))
            val (_, after) = request(server.address, "POST", "code=${server.code}&save=1&tmdb_key=made-up-token-123")
            assertEquals("made-up-token-123", saved?.get("tmdb_key"))
            assertTrue("a key is never sent back", !after.contains("made-up-token-123"))
        } finally {
            server.stop()
        }
    }

    @Test
    fun backupAndRestoreNeedTheCode() {
        var restored: String? = null
        val server = SetupServer(18767, { emptyMap() }, { emptySet() }, { },
            backup = { "{\"app\":\"tv-launcher-backup\",\"city\":\"Denver\"}" },
            onRestore = { restored = it; it.contains("tv-launcher-backup") })
        assertTrue(server.start())
        try {
            val wrong = if (server.code == "1234") "1235" else "1234"
            val (denied, deniedPage) = request(server.address, "POST", "code=$wrong&backup=1")
            assertEquals(403, denied)
            assertTrue(!deniedPage.contains("Denver"))
            assertEquals(403, request(server.address, "POST", "code=$wrong&restore=%7B%22app%22%3A%22tv-launcher-backup%22%7D").first)
            assertEquals("a wrong code restores nothing", null, restored)
            assertEquals(404, request(server.address + "backup", "GET").first)

            val (ok, file) = request(server.address, "POST", "code=${server.code}&backup=1")
            assertEquals(200, ok)
            assertTrue(file.contains("\"city\":\"Denver\""))

            val (bad, badPage) = request(server.address, "POST", "code=${server.code}&restore=hello")
            assertEquals(200, bad)
            assertTrue(badPage.contains("isn't a TV Launcher backup"))
            assertTrue(request(server.address, "POST", "code=${server.code}&restore=").second.contains("isn't a TV Launcher backup"))

            val (done, donePage) = request(server.address, "POST", "code=${server.code}&restore=%7B%22app%22%3A%22tv-launcher-backup%22%7D")
            assertEquals(200, done)
            assertTrue(donePage.contains("Restored"))
            assertEquals("{\"app\":\"tv-launcher-backup\"}", restored)
        } finally {
            server.stop()
        }
    }

    @Test
    fun locksAfterFiveWrongCodes() {
        val server = SetupServer(18766, { emptyMap() }, { emptySet() }, { })
        assertTrue(server.start())
        try {
            val wrong = if (server.code == "9999") "9998" else "9999"
            repeat(4) { assertEquals(403, request(server.address, "POST", "code=$wrong").first) }
            val (code, page) = request(server.address, "POST", "code=$wrong")
            assertEquals(403, code)
            assertTrue(page.contains("Too many wrong codes"))
        } finally {
            server.stop()
        }
    }
}
