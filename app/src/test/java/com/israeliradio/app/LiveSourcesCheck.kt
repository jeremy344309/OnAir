package com.israeliradio.app

import com.israeliradio.app.data.RadioBrowserClient
import com.israeliradio.app.data.StationCatalogFile
import com.israeliradio.app.data.TuneInClient
import com.israeliradio.app.schedule.ISRAEL
import com.israeliradio.app.schedule.ScheduleRepository
import com.israeliradio.app.songinfo.DeezerParser
import com.israeliradio.app.songinfo.ITunesParser
import com.israeliradio.app.songinfo.KanTrackParser
import com.israeliradio.app.songinfo.RawSong
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assume
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * The weekly website check (GitHub Actions, "Website check"): asks every outside website and
 * service the app depends on, using the app's own reading code, and writes a report. Runs only
 * when LIVE_CHECK=1 (never in normal builds) and never fails: the workflow reads the report.
 */
class LiveSourcesCheck {
    private val ua = "OnAir/weekly-check (https://github.com/jeremy344309/OnAir)"
    private val browserUa = "Mozilla/5.0 (Linux; Android 15; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"
    private val http = OkHttpClient.Builder().callTimeout(25, TimeUnit.SECONDS).build()
    private val lines = mutableListOf<String>()

    private fun get(url: String, agent: String = ua, headers: Map<String, String> = emptyMap()): String =
        http.newCall(Request.Builder().url(url).header("User-Agent", agent).apply { headers.forEach { (k, v) -> header(k, v) } }.build())
            .execute().use { r ->
                if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
                r.body?.string().orEmpty()
            }

    /** A site answering "busy / too many requests" to GitHub's shared servers. */
    private fun busy(e: Throwable) = e.message?.let { it == "HTTP 503" || it == "HTTP 429" } == true

    private fun check(name: String, block: suspend () -> String) {
        fun once() = runBlocking { block() }
        val line = try {
            "| $name | OK | ${once()} |"
        } catch (e: Throwable) {
            if (busy(e)) {
                // One more try after a pause; still busy is reported as BUSY (not checked), not as a failure.
                Thread.sleep(20_000)
                try {
                    "| $name | OK | ${once()} (after a retry) |"
                } catch (e2: Throwable) {
                    if (busy(e2)) "| $name | BUSY | ${e2.message} twice; not checked this week |"
                    else "| $name | FAIL | ${(e2.message ?: e2.javaClass.simpleName).replace("|", "/").take(150)} |"
                }
            } else "| $name | FAIL | ${(e.message ?: e.javaClass.simpleName).replace("|", "/").take(150)} |"
        }
        lines += line
    }

    @Test
    fun liveSources() {
        Assume.assumeTrue(System.getenv("LIVE_CHECK") == "1")
        val catalog = Json { ignoreUnknownKeys = true }
            .decodeFromString(StationCatalogFile.serializer(), File("src/main/assets/stations.json").readText())
        val schedules = ScheduleRepository(http)
        val today = LocalDate.now(ISRAEL)

        // Program schedules (the stations' own websites).
        for (st in catalog.stations.filter { it.schedule != null }) {
            check("Schedule: ${st.name}") {
                val n = (0..2).sumOf { d -> schedules.programsForDay(st, today.plusDays(d.toLong()), ISRAEL).size }
                if (n == 0) error("no programs found for the next 3 days") else "$n programs in 3 days"
            }
        }
        // Live "now playing" feeds.
        for (st in catalog.stations.filter { it.schedule?.startsWith("glz") == true }) {
            check("Live feed: ${st.name}") {
                val live = schedules.live(st, fresh = true) ?: error("no live data")
                "${live.segments.size} items, next: ${live.nextTitle ?: "-"}"
            }
        }
        for ((name, ch) in listOf("Kan Gimel" to "9", "Kan 88" to "4")) {
            check("Kan song feed: $name") {
                val text = get(
                    "https://www.kan.org.il/api/arc-cloud/get-live-track-data?channelId=$ch", browserUa,
                    mapOf("Referer" to "https://www.kan.org.il/", "X-Requested-With" to "XMLHttpRequest"),
                )
                val t = KanTrackParser.parse(text)
                if (t != null) "song: ${t.artists.joinToString()} – ${t.title}" else "reachable (no song right now)"
            }
        }
        // Station directories.
        check("radio-browser.info") {
            val n = RadioBrowserClient(http, ua).search(name = "galgalatz").size
            if (n == 0) error("no results") else "$n results"
        }
        check("TuneIn directory") {
            val n = TuneInClient(http, ua).search("magic 98.3").size
            if (n == 0) error("no results") else "$n results"
        }
        // Song details.
        check("iTunes search") {
            val text = get("https://itunes.apple.com/search?term=billy+joel+piano+man&entity=song&limit=25")
            ITunesParser.parse(text, RawSong("Billy Joel", "Piano Man"))?.let { "found: ${it.album} (${it.year})" } ?: error("no match")
        }
        check("Deezer search") {
            val text = get("https://api.deezer.com/search?q=" + java.net.URLEncoder.encode("artist:\"Gotye\" track:\"Somebody That I Used to Know\"", "UTF-8"))
            DeezerParser.parse(text, RawSong("Gotye", "Somebody That I Used to Know"))?.let { "found: ${it.album}" } ?: error("no match")
        }
        check("MusicBrainz") {
            val text = get("https://musicbrainz.org/ws/2/recording?query=" + java.net.URLEncoder.encode("recording:\"Piano Man\" AND artist:\"Billy Joel\"", "UTF-8") + "&fmt=json&limit=5")
            if (!text.contains("\"recordings\"") || !text.contains("Piano Man")) error("unexpected answer") else "ok"
        }
        check("Wikipedia (he)") {
            val text = get("https://he.wikipedia.org/w/api.php?action=query&format=json&titles=%D7%92%D7%9C%D7%92%D7%9C%D7%A6&prop=info")
            if (!text.contains("\"pages\"")) error("unexpected answer") else "ok"
        }
        check("Wikidata") {
            val text = get("https://www.wikidata.org/w/api.php?action=wbsearchentities&search=Billy%20Joel&language=en&format=json")
            if (!text.contains("Q")) error("unexpected answer") else "ok"
        }
        // Podcasts, map, updates, online station list.
        check("Apple podcast charts (new)") { get("https://rss.applemarketingtools.com/api/v2/il/podcasts/top/10/podcasts.json").let { if ("results" in it) "ok" else error("unexpected answer") } }
        check("Apple podcast charts (old)") { get("https://itunes.apple.com/il/rss/toppodcasts/limit=10/json").let { if ("feed" in it) "ok" else error("unexpected answer") } }
        check("Map tiles (OpenFreeMap)") { get("https://tiles.openfreemap.org/styles/liberty").let { if ("sources" in it) "ok" else error("unexpected answer") } }
        check("App updates (GitHub releases)") { get("https://api.github.com/repos/jeremy344309/OnAir/releases/latest").let { if ("OnAir.apk" in it) "ok" else error("no OnAir.apk in the latest release") } }
        check("Online station list") {
            val text = get("https://github.com/jeremy344309/OnAir/releases/latest/download/stations.json")
            val n = Json { ignoreUnknownKeys = true }.decodeFromString(StationCatalogFile.serializer(), text).stations.size
            "$n stations"
        }

        val report = buildString {
            appendLine("| Check | Result | Details |")
            appendLine("|---|---|---|")
            lines.forEach { appendLine(it) }
        }
        println(report)
        System.getenv("LIVE_REPORT")?.let { File(it).writeText(report) }
    }
}
