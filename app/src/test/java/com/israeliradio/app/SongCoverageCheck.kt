package com.israeliradio.app

import com.israeliradio.app.songinfo.PeopleLookup
import com.israeliradio.app.songinfo.Person
import com.israeliradio.app.songinfo.RawSong
import com.israeliradio.app.songinfo.SongEnricher
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.songinfo.crossScriptArtistMatch
import com.israeliradio.app.songinfo.normalizeName
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import org.junit.Assume
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * Song details coverage check (GitHub Actions, "Song check"): runs the app's real song-details
 * lookup on a fixed list of songs (song_set.tsv) and writes a report, so a change to the lookup
 * can be measured before and after. Runs only with SONG_CHECK=1; never fails the build.
 */
class SongCoverageCheck {
    private data class Case(val group: String, val artist: String, val title: String, val expected: Map<Char, List<String>>)

    private fun cases(): List<Case> = javaClass.classLoader!!.getResource("song_set.tsv")!!.readText().lines()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .map { line ->
            val f = line.split('\t')
            val exp = f.getOrNull(3).orEmpty().split(' ').filter { it.length > 2 && it[1] == '=' }
                .associate { it[0] to it.substring(2).split(';').map(String::trim) }
            Case(f[0], f[1], f[2], exp)
        }

    private fun same(a: String, b: String): Boolean {
        val x = normalizeName(a); val y = normalizeName(b)
        if (x.isEmpty() || y.isEmpty()) return false
        val surname = y.split(' ').last()
        return x == y || x.contains(y) || y.contains(x) || crossScriptArtistMatch(a, b) ||
            (surname.length >= 4 && x.split(' ').contains(surname) && x.split(' ').size == 2 && !x.contains(' ' + y.split(' ').first()))
    }

    private fun names(list: List<Person>) = list.flatMap { listOfNotNull(it.he, it.en) }

    /** OK / PARTIAL / WRONG / BLANK against the expected names (or "-" when none are known). */
    private fun verdict(c: Case, s: SongInfo): String {
        val all = names(s.lyricists + s.composers + s.writers)
        if (c.expected.isEmpty()) return "-"
        if (all.isEmpty()) return "BLANK"
        var want = 0; var got = 0
        for ((role, list) in c.expected) {
            val pool = when (role) {
                'L' -> names(s.lyricists + s.writers)
                'M' -> names(s.composers + s.writers)
                else -> all
            }
            list.forEach { n -> want++; if (pool.any { same(it, n) }) got++ }
        }
        val expectedAll = c.expected.values.flatten()
        // A person counts once, by any of their names (Hebrew or English).
        val strangers = (s.lyricists + s.composers + s.writers).filter { p -> listOfNotNull(p.he, p.en).none { n -> expectedAll.any { same(it, n) } } }
            .map { it.he ?: it.en ?: "?" }.distinctBy { normalizeName(it) }
        return when {
            got == want && strangers.isEmpty() -> "OK"
            got == 0 -> "WRONG"
            else -> "PARTIAL"
        } + if (strangers.isNotEmpty() && got > 0) " (+${strangers.joinToString("/")})" else ""
    }

    @Test
    fun songCoverage() {
        Assume.assumeTrue(System.getenv("SONG_CHECK") == "1")
        val dir = Files.createTempDirectory("songcheck").toFile()
        val ua = "OnAir/song-check (https://github.com/jeremy344309/OnAir)"
        // As in the app: Wikimedia sites get an identifying User-Agent.
        val http = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { c -> c.proceed(if (c.request().header("User-Agent") == null) c.request().newBuilder().header("User-Agent", ua).build() else c.request()) }
            .build()
        com.israeliradio.app.songinfo.Gates.waitLonger = true
        val songs = SongEnricher(dir, http, ua)
        val people = PeopleLookup(dir, http)
        songs.hebrewName = { people.hebrewName(it) }
        songs.hebrewNames = { people.hebrewNames(it) }
        songs.performerInfo = { n, hint -> people.lookup(n, performer = true, hint = hint) }
        val log = StringBuilder()
        Diag.echo = { synchronized(log) { log.appendLine("    $it") } }

        val rows = StringBuilder()
        val tally = sortedMapOf<String, IntArray>() // group → songs, with credits, album, art, he title
        val verdicts = sortedMapOf<String, Int>()
        val yearCount = sortedMapOf<String, Int>()
        val started = System.currentTimeMillis()
        for ((i, c) in cases().withIndex()) {
            log.setLength(0)
            val t0 = System.currentTimeMillis()
            val s = runBlocking { withTimeoutOrNull(120_000) { songs.enrich(RawSong(c.artist, c.title), israeli = true) {} } }
            val ms = System.currentTimeMillis() - t0
            val t = tally.getOrPut(c.group) { IntArray(5) }
            t[0]++
            if (s == null) {
                rows.appendLine("| ${i + 1} | ${c.group} | ${c.artist} – ${c.title} | TIMEOUT | | | | | ${ms / 1000}s |")
                continue
            }
            val credits = (s.lyricists + s.composers + s.writers).isNotEmpty()
            if (credits) t[1]++
            if (!s.album.isNullOrBlank()) t[2]++
            if (s.artworkUrl != null) t[3]++
            if (s.year != null) yearCount[c.group] = (yearCount[c.group] ?: 0) + 1
            if (!s.titleHe.isNullOrBlank()) t[4]++
            val v = verdict(c, s)
            if (v != "-") verdicts.merge(v.substringBefore(" ("), 1, Int::plus)
            fun ns(l: List<Person>) = l.joinToString(", ") { it.he ?: it.en ?: "?" }.ifEmpty { "-" }
            rows.appendLine(
                "| ${i + 1} | ${c.group} | ${c.artist} – ${c.title} | ${s.artistHe ?: "-"} – ${s.titleHe ?: "-"} | " +
                    "${s.album ?: "-"} ${s.year ?: ""} ${if (s.artworkUrl != null) "🖼" else ""} | L: ${ns(s.lyricists)} · M: ${ns(s.composers)} · W: ${ns(s.writers)} | " +
                    "$v | ${s.creditSource ?: ""} ${if (s.complete) "" else "unfinished"} | ${ms / 1000}s |",
            )
            val notes = log.lines().filter { it.contains("[song]") }
            if (notes.isNotEmpty()) rows.appendLine("<!-- ${notes.joinToString(" ¦ ").take(800)} -->")
        }
        val report = buildString {
            appendLine("# Song details check — ${System.getenv("GITHUB_SHA")?.take(7) ?: "local"}")
            appendLine("Total time: ${(System.currentTimeMillis() - started) / 60000} min")
            appendLine()
            appendLine("| Group | Songs | With credits | Album | Cover | Hebrew title |")
            appendLine("|---|---|---|---|---|---|")
            tally.forEach { (g, t) -> appendLine("| $g | ${t[0]} | ${t[1]} | ${t[2]} | ${t[3]} | ${t[4]} |") }
            val sum = IntArray(5).also { a -> tally.values.forEach { t -> for (k in 0..4) a[k] += t[k] } }
            appendLine("| all | ${sum[0]} | ${sum[1]} | ${sum[2]} | ${sum[3]} | ${sum[4]} |")
            appendLine()
            appendLine("Songs with a year: " + yearCount.entries.joinToString(", ") { "${it.key} ${it.value}" })
            appendLine("Expected-credit songs: " + verdicts.entries.joinToString(", ") { "${it.key} ${it.value}" })
            appendLine()
            appendLine("| # | Group | Input | Hebrew | Album | Credits | Verdict | State | Time |")
            appendLine("|---|---|---|---|---|---|---|---|---|")
            append(rows)
        }
        println(report)
        System.getenv("SONG_REPORT")?.let { File(it).writeText(report) }
    }
}
