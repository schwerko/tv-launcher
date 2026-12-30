package com.azura.tvlauncher

import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom

/**
 * "Set up from your phone": a tiny HTTP server that runs only while the matching dialog is open
 * on the TV, listens only on the TV's own LAN address, and serves one HTML form for the long
 * values (calendar links, API keys, Home Assistant token, …) that are painful to type with a
 * remote. The page first asks for the four-digit code shown on the TV and shows nothing else: the
 * form is pre-filled with what is already set, and a private calendar link is as good as a
 * password. Every save carries the code too; five wrong codes close the server. Nothing is sent
 * anywhere but between the phone and the TV.
 */
class SetupServer(
    private val port: Int,
    /** Current non-secret values to pre-fill, keyed by field name. */
    private val current: () -> Map<String, String>,
    /** Which secret fields already have a value (shown as "set, leave blank to keep"). */
    private val secretsSet: () -> Set<String>,
    /** Called on the server thread with the submitted fields (blank secrets already removed). */
    private val onSave: (Map<String, String>) -> Unit,
    /** The backup text to hand out (see [Backup]); it holds no keys. */
    private val backup: () -> String = { "" },
    /** Called on the server thread with an uploaded backup; false if it wasn't one. */
    private val onRestore: (String) -> Boolean = { false },
    /** Offers the TMDB key field; only trial builds pass true (see Releases). */
    private val tmdb: Boolean = false,
    /** Offers the football-data.org key field; only trial builds pass true (see Football). */
    private val football: Boolean = false,
) {
    val code: String = "%04d".format(SecureRandom().nextInt(10_000))
    @Volatile var address: String = ""
        private set

    private var socket: ServerSocket? = null
    private var thread: Thread? = null
    @Volatile private var running = false
    private var failures = 0

    fun start(): Boolean {
        val ip = lanAddress() ?: return false
        return runCatching {
            val s = ServerSocket()
            s.reuseAddress = true
            s.bind(InetSocketAddress(ip, port), 4)
            socket = s
            address = "http://${ip.hostAddress}:$port/"
            running = true
            thread = Thread({ loop(s) }, "setup-server").apply { isDaemon = true; start() }
            true
        }.onFailure { Log.w(TAG, "start failed", it) }.getOrDefault(false)
    }

    fun stop() {
        running = false
        runCatching { socket?.close() }
        socket = null
    }

    private fun loop(server: ServerSocket) {
        while (running) {
            val client = runCatching { server.accept() }.getOrNull() ?: break
            runCatching { client.soTimeout = 10_000; handle(client) }
                .onFailure { Log.w(TAG, "request failed", it) }
            runCatching { client.close() }
        }
    }

    private fun handle(client: Socket) {
        val remote = client.inetAddress
        if (!remote.isSiteLocalAddress && !remote.isLoopbackAddress) {
            respond(client.getOutputStream(), 403, "text/plain", "Local network only"); return
        }
        val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.ISO_8859_1))
        val requestLine = reader.readLine() ?: return
        val parts = requestLine.split(' ')
        val method = parts.getOrNull(0) ?: return
        val path = parts.getOrNull(1)?.substringBefore('?') ?: "/"
        var contentLength = 0
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            if (line.startsWith("Content-Length:", ignoreCase = true)) contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
        }
        val out = client.getOutputStream()
        when {
            method == "GET" && path == "/" -> respond(out, 200, "text/html; charset=utf-8", codePage(null))
            method == "POST" && path == "/" -> {
                if (contentLength > 200_000) { respond(out, 413, "text/plain", "Too large"); return }
                val buf = CharArray(contentLength)
                var read = 0
                while (read < contentLength) {
                    val n = reader.read(buf, read, contentLength - read)
                    if (n < 0) break
                    read += n
                }
                // The body is ISO-8859-1 bytes of a UTF-8, percent-encoded form.
                val body = String(buf, 0, read)
                val fields = parseForm(body)
                if (fields["code"] != code) {
                    failures++
                    if (failures >= MAX_FAILURES) { respond(out, 403, "text/html; charset=utf-8", codePage("Too many wrong codes. Close and reopen the screen on the TV.")); stop(); return }
                    respond(out, 403, "text/html; charset=utf-8", codePage("Wrong code. Look at the TV screen and try again.")); return
                }
                if ("backup" in fields) {
                    respond(out, 200, "application/json; charset=utf-8", backup(), "Content-Disposition: attachment; filename=\"tv-launcher-backup.json\"\r\n"); return
                }
                if ("restore" in fields) {
                    val ok = fields["restore"].orEmpty().isNotBlank() && onRestore(fields["restore"].orEmpty())
                    respond(out, 200, "text/html; charset=utf-8", if (ok) restored() else formPage("That file isn't a TV Launcher backup. Choose the file you downloaded here and try again.")); return
                }
                if ("save" !in fields) { respond(out, 200, "text/html; charset=utf-8", formPage()); return }
                val values = fields.filterKeys { it != "code" && it != "save" }.filter { (k, v) -> k !in SECRETS || v.isNotBlank() }
                onSave(values)
                respond(out, 200, "text/html; charset=utf-8", saved())
            }
            else -> respond(out, 404, "text/plain", "Not found")
        }
    }

    private fun parseForm(body: String): Map<String, String> =
        body.split('&').filter { it.contains('=') }.associate { pair ->
            val k = URLDecoder.decode(pair.substringBefore('='), "UTF-8")
            val v = URLDecoder.decode(pair.substringAfter('='), "UTF-8")
            k to v.trim()
        }

    private fun respond(out: OutputStream, status: Int, type: String, body: String, extraHeaders: String = "") {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val reason = when (status) { 200 -> "OK"; 403 -> "Forbidden"; 404 -> "Not Found"; 413 -> "Payload Too Large"; else -> "OK" }
        val head = "HTTP/1.1 $status $reason\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\n" +
            "Cache-Control: no-store\r\n${extraHeaders}Connection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        out.write(bytes)
        out.flush()
    }

    // ---- HTML --------------------------------------------------------------------------------

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun field(name: String, label: String, hint: String, values: Map<String, String>, set: Set<String>, multiline: Boolean = false, password: Boolean = false): String {
        val secret = name in SECRETS
        val value = if (secret) "" else esc(values[name].orEmpty())
        val placeholder = if (secret && name in set) "Already set. Leave blank to keep it." else hint
        val input = if (multiline)
            "<textarea name=\"$name\" rows=\"3\" placeholder=\"${esc(placeholder)}\">$value</textarea>"
        else
            "<input name=\"$name\"${if (password) " type=\"password\"" else ""} value=\"$value\" placeholder=\"${esc(placeholder)}\" autocomplete=\"off\" autocapitalize=\"off\" spellcheck=\"false\">"
        return "<label>$label$input</label>"
    }

    private fun codePage(error: String?): String {
        val message = if (error == null) "" else "<p class=\"err\">${esc(error)}</p>"
        return HEAD + "<h1>TV Launcher setup</h1><p class=\"sub\">Enter the code shown on the TV to continue.</p>" + message +
            "<form method=\"post\" action=\"/\"><label>Code shown on the TV<input name=\"code\" inputmode=\"numeric\" pattern=\"[0-9]*\" maxlength=\"4\" placeholder=\"4 digits\" autocomplete=\"off\" autofocus required></label>" +
            "<button type=\"submit\">Continue</button></form></main></body></html>"
    }

    /** Only ever sent in answer to the right code. */
    private fun formPage(error: String? = null): String {
        val values = current()
        val set = secretsSet()
        val sb = StringBuilder()
        sb.append(HEAD).append("<h1>TV Launcher setup</h1>").append(if (error == null) "" else "<p class=\"err\">${esc(error)}</p>").append("<p class=\"sub\">Paste the long bits here instead of typing them with the remote. Only the fields you fill in change; blank ones stay as they are. Everything goes straight to the TV over your home network.</p>")
        sb.append("<form method=\"post\" action=\"/\"><input type=\"hidden\" name=\"code\" value=\"$code\"><input type=\"hidden\" name=\"save\" value=\"1\">")
        sb.append("<h2>Basics</h2>")
        sb.append(field("city", "Weather city", "e.g. Denver or Paris", values, set))
        sb.append(field("ics", "Calendars (one per line: a short name, then the ICS link)", "Mia https://calendar.google.com/calendar/ical/…/basic.ics", values, set, multiline = true))
        sb.append(field("news", "News sources (RSS links or YouTube channel links, one per line)", "https://feeds.bbci.co.uk/news/world/rss.xml", values, set, multiline = true))
        sb.append(field("wallpaper_urls", "Background: your own image links (one per line; leave empty to keep the current source)", "https://example.com/photo.jpg", values, set, multiline = true))
        sb.append("<h2>Keys</h2>")
        sb.append(field("gemini_key", "Gemini API key (aistudio.google.com)", "AIza…", values, set))
        sb.append(field("claude_key", "Anthropic API key (console.anthropic.com)", "sk-ant-…", values, set))
        sb.append(field("cielo_key", "Cielo API key (home.cielowigle.com › Home Assistant)", "", values, set))
        sb.append(field("unsplash_key", "Unsplash access key (unsplash.com/developers)", "", values, set))
        if (football) sb.append(field("football_key", "football-data.org key, for more leagues in the trial Football row (free: football-data.org › register)", "", values, set))
        if (tmdb) sb.append(field("tmdb_key", "TMDB key, for the trial New and coming up row (themoviedb.org › Settings › API: the API Read Access Token, or the API Key)", "", values, set))
        sb.append("<h2>Mitsubishi Comfort air conditioners</h2>")
        sb.append("<p class=\"sub\">Sign in once so the TV can fetch each unit's local key; the password is used for this one sign-in and not kept. After that the TV talks to the units directly on your network.</p>")
        sb.append(field("kumo_email", "Mitsubishi Comfort email", "name@example.com", values, set))
        sb.append(field("kumo_password", "Mitsubishi Comfort password", "Only needed to set up or add units", values, set, password = true))
        sb.append("<h2>Home Assistant</h2>")
        sb.append(field("ha_url", "Server address", "http://homeassistant.local:8123", values, set))
        sb.append(field("ha_token", "Long-lived access token (your profile › Security)", "eyJ…", values, set))
        sb.append("<button type=\"submit\">Save to TV</button></form>")
        val hidden = "<input type=\"hidden\" name=\"code\" value=\"$code\">"
        sb.append("<h2>Backup</h2><p class=\"sub\">Keep a copy of this TV's setup on your phone, to bring it back after a reset or to copy it to another TV: app order, folders, hidden apps, city, theme, background, news sources, calendars and the Home Assistant address. Keys and passwords are never included; you enter those again. The file does contain your calendar links, so keep it private.</p>")
        sb.append("<form method=\"post\" action=\"/\">$hidden<input type=\"hidden\" name=\"backup\" value=\"1\"><button type=\"submit\" class=\"second\">Download backup</button></form>")
        sb.append("<form method=\"post\" action=\"/\">$hidden<textarea name=\"restore\" hidden></textarea>")
        sb.append("<label>Restore from a backup file<input type=\"file\" accept=\".json,application/json\" onchange=\"var t=this.form.restore,r=new FileReader();r.onload=function(){t.value=r.result};r.readAsText(this.files[0])\"></label>")
        sb.append("<button type=\"submit\" class=\"second\">Restore to this TV</button></form></main></body></html>")
        return sb.toString()
    }

    private fun saved(): String =
        HEAD + "<h1>Saved to the TV</h1><p class=\"sub\">The home screen is updating. You can close this page.</p>" +
            "<form method=\"post\" action=\"/\"><input type=\"hidden\" name=\"code\" value=\"$code\"><button type=\"submit\">Change something else</button></form></main></body></html>"

    private fun restored(): String =
        HEAD + "<h1>Restored</h1><p class=\"sub\">The TV is reloading with the settings from your backup. Keys and passwords were not part of it; enter those again if this is a new TV.</p></main></body></html>"

    private fun lanAddress(): InetAddress? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
    }.getOrNull()

    companion object {
        private const val TAG = "SetupServer"
        private const val MAX_FAILURES = 5
        val SECRETS = setOf("gemini_key", "claude_key", "cielo_key", "unsplash_key", "tmdb_key", "football_key", "ha_token", "kumo_password")
        private const val HEAD = "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
            "<title>TV Launcher setup</title><style>" +
            "body{margin:0;background:#14161b;color:#f2f1ec;font:16px/1.45 -apple-system,Roboto,Helvetica,Arial,sans-serif}" +
            "main{max-width:560px;margin:0 auto;padding:20px 16px 48px}h1{font-size:24px;margin:8px 0 4px}h2{font-size:14px;letter-spacing:.08em;text-transform:uppercase;color:#9a9a94;margin:28px 0 8px}" +
            ".sub{color:#9a9a94;margin:0 0 8px}.err{background:#5a2323;padding:10px 12px;border-radius:8px}" +
            "label{display:block;margin:12px 0 0;font-size:14px;color:#c9c9c3}input,textarea{display:block;width:100%;box-sizing:border-box;margin-top:6px;padding:10px 12px;border:1px solid #3a3d45;border-radius:8px;background:#262930;color:#f2f1ec;font-size:16px}" +
            "textarea{resize:vertical}button.second{background:#3a3d45;color:#f2f1ec}button{margin-top:24px;width:100%;padding:14px;border:0;border-radius:10px;background:#85b7eb;color:#0b0c10;font-size:17px;font-weight:600}" +
            "</style></head><body><main>"
    }
}
