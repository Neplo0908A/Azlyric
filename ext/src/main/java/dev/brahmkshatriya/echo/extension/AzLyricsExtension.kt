package dev.brahmkshatriya.echo.extension

import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.LyricsClient
import dev.brahmkshatriya.echo.common.clients.LyricsSearchClient
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.Settings
import java.net.URLEncoder
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * AZLyrics plugin for Echo.
 * Implements current Echo interfaces (Feed<Lyrics>, getSettingItems/setSettings, etc.).
 */
class AzLyricsExtension : ExtensionClient, LyricsClient, LyricsSearchClient {

    // ---- Metadata ----
    override val name: String get() = "AZLyrics"
    override val description: String get() = "Lyrics provider via AZLyrics scraping"
    override val version: String get() = "1.0.1"
    override val author: String get() = "You"

    // ---- Settings API (new interface) ----
    override suspend fun getSettingItems(): List<Setting> = emptyList()
    override fun setSettings(settings: Settings) { /* no-op */ }

    // ---- LyricsClient API ----
    override suspend fun loadLyrics(lyrics: Lyrics): Lyrics = lyrics

    override suspend fun searchTrackLyrics(clientId: String, track: Track): Feed<Lyrics> {
        val query = buildQuery(track)
        val hit = searchOnce(query) ?: return Feed(emptyList())
        val html = fetch(hit.url) ?: return Feed(emptyList())
        val text = extractLyrics(html) ?: return Feed(emptyList())
        return Feed(listOf(Lyrics(text = text.trim(), source = "AZLyrics", synced = false)))
    }

    // ---- LyricsSearchClient API ----
    override suspend fun searchLyrics(query: String): Feed<Lyrics> {
        val hits = searchAll(query).take(5)
        val items = mutableListOf<Lyrics>()
        for (h in hits) {
            val html = fetch(h.url) ?: continue
            val text = extractLyrics(html) ?: continue
            items += Lyrics(text = text.trim(), source = "AZLyrics", synced = false)
        }
        return Feed(items)
    }

    // ---- Internals ----

    private fun buildQuery(track: Track): String {
        val artist = track.artist?.name ?: ""
        val title = track.title ?: ""
        return "$artist $title".trim()
    }

    private data class SearchHit(val title: String, val artist: String, val url: String, val score: Int)

    private fun searchOnce(query: String): SearchHit? =
        searchAll(query).firstOrNull()

    private fun searchAll(query: String): List<SearchHit> {
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
        val html = fetch("https://search.azlyrics.com/search.php?q=$encoded&w=songs") ?: return emptyList()
        return parseSearch(html, query)
    }

    private fun fetch(url: String): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 10000
            setRequestProperty("User-Agent", USER_AGENT)
        }
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    private fun parseSearch(html: String, query: String): List<SearchHit> {
        val results = mutableListOf<SearchHit>()
        val lower = html.lowercase(Locale.ROOT)

        val panelIdx = lower.indexOf("<div class=\"panel\"")
        if (panelIdx == -1) return emptyList()
        val closeIdx = lower.indexOf("</div>", panelIdx)
        val section = html.substring(panelIdx, if (closeIdx > panelIdx) closeIdx else html.length)

        val linkRegex = Regex("""<a\s+href="([^"]+)".*?>(.*?)</a>.*?-\s*<b>(.*?)</b>""", RegexOption.IGNORE_CASE or RegexOption.DOT_MATCHES_ALL)
        for (m in linkRegex.findAll(section)) {
            val url = m.groups[1]?.value ?: continue
            val title = stripTags(m.groups[2]?.value ?: "").trim()
            val artist = stripTags(m.groups[3]?.value ?: "").trim()
            val score = scoreMatch(query, "$artist $title")
            if (url.contains("azlyrics.com/")) {
                results.add(SearchHit(title, artist, url, score))
            }
        }
        return results.sortedBy { it.score }
    }

    private fun stripTags(s: String): String = s.replace(Regex("<.*?>"), "").trim()

    // Simple Levenshtein distance
    private fun scoreMatch(a: String, b: String): Int = levenshtein(a.lowercase(Locale.ROOT), b.lowercase(Locale.ROOT))
    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in a.indices) {
            curr[0] = i + 1
            for (j in b.indices) {
                val cost = if (a[i] == b[j]) 0 else 1
                val del = curr[j] + 1
                val ins = prev[j + 1] + 1
                val sub = prev[j] + cost
                curr[j + 1] = minOf(del, ins, sub)
            }
            for (j in 0..b.length) prev[j] = curr[j]
        }
        return curr[b.length]
    }

    private fun extractLyrics(html: String): String? {
        // Locate AZLyrics usage comment, then first <div> following it
        val marker = "<!-- Usage of azlyrics.com content"
        val idx = html.indexOf(marker, ignoreCase = true)
        if (idx == -1) return null
        val startDiv = html.indexOf("<div", idx)
        if (startDiv == -1) return null
        val m = Regex("""<div[^>]*>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL or RegexOption.IGNORE_CASE).find(html, startDiv)
            ?: return null
        val raw = m.groups[1]?.value ?: return null
        val withNewlines = raw.replace("<br>", "\n").replace("<br/>", "\n").replace("<br />", "\n")
        val cleaned = stripTags(withNewlines)
        return cleaned
            .lines()
            .map { it.trimEnd() }
            .dropWhile { it.isBlank() }
            .joinToString("\n")
            .trim()
    }

    companion object {
        private const val USER_AGENT = "Echo-AZLyrics/1.0 (+https://github.com/brahmkshatriya/echo)"
    }
}