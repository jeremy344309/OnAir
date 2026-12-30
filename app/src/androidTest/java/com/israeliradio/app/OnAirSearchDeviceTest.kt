package com.israeliradio.app

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.israeliradio.app.data.SongsOnAir
import com.israeliradio.app.data.WordMatch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** "Song on air now" asked for real (public stations, a handful of questions), and "On TV now" with an invented guide. */
@RunWith(AndroidJUnit4::class)
class OnAirSearchDeviceTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>(); private val c get() = ctx.container; private val s = Screen(ctx, "find")
    private suspend fun until(ms: Long, ok: suspend () -> Boolean): Boolean { val t = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < t) { if (ok()) return true; delay(250) }; return false }

    @Test fun search() = runBlocking {
        val box = ctx.packageManager.hasSystemFeature("android.software.leanback"); s.noUpdates(ctx); val tv = c.tvChannels; tv.awaitLoaded(); for (l in tv.lists.value) tv.remove(l.id)
        val server = TestTv(); server.games = true; tv.edit { com.israeliradio.app.tv.TvPrefs(guideOnMobile = true) }; tv.add(server.list(), "Test", null)
        try {
            s.step("the song service") {
                for (q in listOf("beatles", "love", "brtiney spears", "queen")) { val f: SongsOnAir.Found = c.songsOnAir.search(q) { emptyList() }.last()
                    s.log("$q: ${f.hits.size} stations, ${f.hits.count { it.match >= WordMatch.WORDS }} exact, failed ${f.failed}, ${f.hits.groupingBy { it.source }.eachCount()}; with logo ${f.hits.count { it.station.logo != null }}; " + f.hits.take(3).joinToString { "${it.artist} – ${it.title} (${it.match})" }); delay(1_500)
                    if (q == "love") s.must(f.hits.isNotEmpty(), "somebody plays a song with \"love\"") }
                s.log("minions in other languages: ${runCatching { c.titleNames.of("minions") }.getOrElse { listOf(it.toString()) }}")
            }
            ActivityScenario.launch(MainActivity::class.java).use { s.step("the guide") { s.must(until(60_000) { c.tvGuide.onNow("volleyball").let { it.live.size + it.soon.size > 0 } }, "finds volleyball"); for (q in listOf("volleyball", "voleyball", "tennis", "weather")) c.tvGuide.onNow(q).let { f -> s.log("$q: now ${f.live.map { it.title }}, soon ${f.soon.take(3).map { it.title }}") } }
                delay(5_000)
                if (!box) {
                    s.step("radio") { s.tap("Radio"); delay(1_500); s.shot("01_radio"); s.tap("Search stations by name"); delay(800); s.tap("Song on air"); delay(1_000); s.shot("02_songs"); s.type("love"); s.must(until(25_000) { s.find("now", 600) != null && s.find("love", 600) != null }, "songs shown"); delay(4_000); s.shot("03_found"); s.back(); delay(500); s.back() }
                    s.step("TV") { s.tap("TV"); delay(1_500); s.shot("04_tv"); s.tap("Search"); delay(800); s.tap("On TV now"); delay(900); s.type("volleyball"); delay(2_500); s.shot("05_tvnow"); s.must(s.find("In the next 12 hours", 2_000) != null || s.find("On now", 1_000) != null, "shows it"); s.type("zzqqx"); delay(2_000); s.shot("06_none"); s.tap("Everything"); delay(800); s.shot("07_every") }
                } else s.step("TV box") { s.tap("Search"); delay(1_500); s.shot("11_box"); s.tap("Song on air"); delay(1_200); s.shot("12_box_songs"); s.tap("On TV now"); delay(1_200); s.shot("13_box_tv"); s.log("on ${s.focused().take(60)}") }
            }
        } finally { for (l in tv.lists.value) tv.remove(l.id); server.close() }
        s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty())
    }
}
