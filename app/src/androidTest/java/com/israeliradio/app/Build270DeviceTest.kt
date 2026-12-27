package com.israeliradio.app

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import com.israeliradio.app.data.Station
import com.israeliradio.app.playback.NowPlaying
import com.israeliradio.app.playback.PlaybackService
import com.israeliradio.app.songid.SongIdMode
import com.israeliradio.app.songinfo.Person
import com.israeliradio.app.songinfo.PersonInfo
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.songinfo.normalizeName
import com.israeliradio.app.ui.PlayerLayout
import com.israeliradio.app.ui.VIZ_ORDER
import com.israeliradio.app.ui.VisualizerStyle
import com.israeliradio.app.ui.VizMarker
import com.israeliradio.app.ui.knowsSong
import com.israeliradio.app.ui.label
import com.israeliradio.app.ui.traitsForTest
import com.israeliradio.app.viz.Look
import com.israeliradio.app.viz.Painter
import com.israeliradio.app.viz.Played
import com.israeliradio.app.viz.SongTraits
import com.israeliradio.app.viz.Tool
import com.israeliradio.app.viz.Voice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 2.7: the moving picture under the cover, its arrows, the buttons in their own bar, pictures that follow the song, and the quality of a TV channel in one tap. */
@RunWith(AndroidJUnit4::class)
class Build270DeviceTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val s = Screen(ctx, "270")
    private val c get() = ctx.container
    private lateinit var controller: MediaController
    private lateinit var server: TestTv
    private suspend fun until(ms: Long, ok: suspend () -> Boolean): Boolean { val t = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < t) { if (ok()) return true; delay(150) }; return false }
    private suspend fun <T> main(f: suspend () -> T): T = withContext(Dispatchers.Main) { f() }
    private suspend fun language(tag: String) { c.user.setAppLanguage(tag); s.ins.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags(tag)) }; delay(3_000) }
    private fun cast(vararg t: Tool) = t.mapIndexed { i, x -> Played(x, .9f - i * .1f) }
    /** Made-up songs, each unlike the others. */
    private val songs = listOf(
        SongTraits("t1", Look.SOUL, true, .3f, .5f, romantic = .8f, bpm = 88f, tonic = 10, minor = true, cast = cast(Tool.KEYBOARD, Tool.BASS, Tool.DRUMS, Tool.TRUMPET), voice = Voice.WOMAN, singing = .8f, language = "en", country = "US", city = "New York", place = "New York", title = "Paper Boats", artist = "Noa Arbel"),
        SongTraits("t2", Look.JAZZ, true, .1f, .35f, calm = .5f, bpm = 92f, tonic = 5, cast = cast(Tool.SAX, Tool.DOUBLE_BASS, Tool.PIANO, Tool.DRUMS), country = "FR", city = "Paris", place = "Paris", title = "Blue Lamps", artist = "Mia Holm"),
        SongTraits("t3", Look.FOLK, true, -.5f, .2f, sad = .9f, bpm = 72f, tonic = 9, minor = true, cast = cast(Tool.GUITAR, Tool.CELLO, Tool.HARMONICA), voice = Voice.MAN, singing = .8f, language = "he", country = "IL", city = "Haifa", place = "חיפה", title = "סירות נייר", artist = "נועה ארבל"),
        SongTraits("t4", Look.LATIN, true, .7f, .85f, bpm = 104f, tonic = 2, cast = cast(Tool.CONGAS, Tool.TRUMPET, Tool.PIANO, Tool.TROMBONE, Tool.GUITAR), voice = Voice.MAN, singers = 3, singing = .9f, language = "es", country = "MX", place = "México", title = "Corazón", artist = "Los del Puerto"),
        SongTraits("t5", Look.KIDS, true, .9f, .6f, kids = 1f, bpm = 120f, tonic = 0, cast = cast(Tool.PIANO, Tool.CONGAS, Tool.FLUTE), voice = Voice.WOMAN, singers = 2, singing = .8f, language = "en", country = "NL", place = "Amsterdam", title = "Ten Red Boats", artist = "Tilly and Tom"),
        SongTraits("t6", Look.EASTERN, true, .4f, .65f, romantic = .3f, bpm = 96f, tonic = 2, minor = true, cast = cast(Tool.LUTE, Tool.CONGAS, Tool.VIOLIN, Tool.ACCORDION), voice = Voice.MAN, singing = .8f, language = "he", country = "IL", city = "Tel Aviv", place = "תל אביב", title = "לילה חם", artist = "דן פרץ"),
    )
    private fun rect(desc: String, exact: Boolean = true): Rect? { repeat(4) { s.fresh(); try { return s.dev.findObjects(if (exact) By.desc(desc) else By.descStartsWith(desc)).map { it.visibleBounds }.maxByOrNull { it.width() * it.height() } } catch (_: androidx.test.uiautomator.StaleObjectException) { Thread.sleep(500) } }; return null }
    /** The moving picture, its two arrows and the play buttons: none covers another. */
    private fun apart(v: VisualizerStyle, name: String, before: String = "Previous moving picture", after: String = "Next moving picture", pause: String = "Pause") {
        val pic = rect(ctx.getString(v.label)); val l = rect(before, false); val r = rect(after, false); val p = rect(pause)
        if (!s.must(pic != null && l != null && r != null && p != null, "$name: picture, arrows and pause are in sight ($pic $l $r $p)")) return
        s.must(!Rect.intersects(pic!!, p!!) && !Rect.intersects(pic, l!!) && !Rect.intersects(pic, r!!), "$name: nothing covers the picture ($pic, pause $p)"); s.must(l!!.right <= pic.left && r!!.left >= pic.right, "$name: an arrow on each side"); s.must(l.height() >= 48 && l.width() >= 48, "$name: arrows large enough ${l.width()}×${l.height()}")
        val dp = ctx.resources.displayMetrics.density; s.log("$name: picture ${(pic.width() / dp).toInt()}×${(pic.height() / dp).toInt()} dp at ${(pic.top / dp).toInt()}")
    }
    private fun moved(v: VisualizerStyle): Pair<Double, Double> {
        val r = rect(ctx.getString(v.label)) ?: return 0.0 to 0.0; val a = s.ins.uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false); Thread.sleep(900); val b = s.ins.uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false); var d = 0.0; val g = ArrayList<Int>()
        for (i in 0 until 60) for (j in 0 until 40) { val x = r.left + 8 + (r.width() - 16) * i / 60; val y = r.top + 8 + (r.height() - 16) * j / 40; val p = a.getPixel(x, y); val q = b.getPixel(x, y); for (k in intArrayOf(0, 8, 16)) d += kotlin.math.abs((p shr k and 255) - (q shr k and 255)) / 3.0; g += (p shr 16 and 255) + (p shr 8 and 255) + (p and 255) }
        val m = g.average(); return d / g.size to kotlin.math.sqrt(g.sumOf { (it - m) * (it - m) } / g.size) / 3
    }
    private val song get() = SongInfo("Noa Arbel", "Paper Boats", year = 2019, artworkUrl = "${server.base}/face/4", lyricists = listOf(Person("Lior Katz")), composers = listOf(Person("Dan Peretz")), complete = true)
    private suspend fun plays(x: SongInfo?, host: String? = null, program: String? = null) = main { c.nowPlaying.value = NowPlaying("custom:harbor270", program = program, host = host, song = x) }

    private fun set(work: suspend () -> Unit): Unit = runBlocking {
        server = TestTv(s.ins.context.assets.open("audio/one.mp3").use { it.readBytes() }); s.noUpdates(ctx); s.sh("settings put global animator_duration_scale 1"); s.sh("settings put secure immersive_mode_confirmations confirmed")
        listOf("Noa Arbel", "Lior Katz", "Dan Peretz", "Yael Stern").forEachIndexed { i, n -> for (k in listOf(normalizeName(n), "host:" + normalizeName(n))) c.people.cachePut(k, PersonInfo(query = k, found = true, qid = "Q$i", nameEn = n, imageUrl = "${server.base}/face/$i", born = "19${60 + i}-05-01", checkedAt = System.currentTimeMillis(), deezerTried = true)) }
        val st = Station("custom:harbor270", "Harbor FM", streams = listOf("${server.base}/harbor.mp3")); val north = Station("custom:north270", "North FM", streams = listOf("${server.base}/north.mp3")); for (x in listOf(st, north)) { c.registry.remember(x); if (!c.user.isFavorite(x.id)) c.user.toggleFavorite(x) }
        c.user.setSongIdMode(SongIdMode.OFF); c.user.setPeoplePhotos(true); c.user.setPlayerLayout(PlayerLayout.ROW); c.user.setSwitch("lyrics_lookup", false); c.user.setOpenPlayer(true); c.user.setVisualizer(VisualizerStyle.BARS)
        val scenario = ActivityScenario.launch(MainActivity::class.java); language("en"); controller = main { MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))).buildAsync().await() }
        try { main { controller.setMediaItem(MediaItem.Builder().setMediaId(st.id).build()); controller.prepare(); controller.play() }; s.must(until(20_000) { main { controller.isPlaying } }, "the station plays"); delay(1_500); plays(song); delay(1_500); s.openPlayer(); delay(1_500); work() }
        finally { s.step("putting things back") { traitsForTest = null; s.sh("settings put system font_scale 1.0"); s.dev.setOrientationNatural(); s.dev.unfreezeRotation(); main { controller.stop(); controller.clearMediaItems(); controller.release() }; for (x in listOf(st, north)) c.user.removeFavorite(x.id); c.user.resetFavorites(); c.user.setPlayerLayout(PlayerLayout.ROW); c.user.setVisualizer(VisualizerStyle.BARS); c.user.setSongIdMode(SongIdMode.AUTO); c.user.setSwitch("lyrics_lookup", true); c.user.setOpenPlayer(false); language("en"); c.user.setAppLanguage(""); server.close(); runCatching { scenario.close() } } }
        s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty())
    }

    /** Where everything stands, and that the arrows, the name and the bar do what they say. */
    @Test fun player() = set {
        traitsForTest = songs[0]
        s.step("under the cover, with arrows") {
            s.shot("01_bars"); apart(VisualizerStyle.BARS, "bars"); s.tap("Next moving picture: The band"); s.must(until(4_000) { c.user.visualizer.value == VisualizerStyle.BAND }, "the arrow brings the band (${c.user.visualizer.value})"); delay(6_000); s.shot("02_band"); apart(VisualizerStyle.BAND, "band")
            rect("Next moving picture", false)?.let { r -> s.dev.click(r.centerX(), r.centerY()); Thread.sleep(180); s.dev.click(r.centerX(), r.centerY()) }; s.must(until(5_000) { c.user.visualizer.value == VisualizerStyle.PARADE }, "two quick taps go two further (${c.user.visualizer.value})"); delay(5_000); s.shot("03_parade")
            s.tap("Previous moving picture: Instrument close-up"); s.must(until(4_000) { c.user.visualizer.value == VisualizerStyle.CLOSE_UP }, "back (${c.user.visualizer.value})"); rect(ctx.getString(VisualizerStyle.CLOSE_UP.label))?.let { r -> s.dev.swipe(r.right - 30, r.centerY(), r.left + 30, r.centerY(), 10) }; s.must(until(4_000) { c.user.visualizer.value == VisualizerStyle.PARADE }, "a swipe does the same (${c.user.visualizer.value})"); delay(1_000)
        }
        s.step("what it follows") { s.find("New York")?.click() ?: s.problem("the line under the picture"); delay(1_500); s.seen("What it follows now, and what you see"); s.shot("05_why"); s.up(.4f); s.shot("05_why_2"); s.back(); delay(600) }
        s.step("the buttons in every tab") { for (t in listOf("Lyrics", "Insights", "Song")) { s.tap(t); delay(1_200); val p = rect("Pause"); s.must(p != null && p.top > s.h * .6f, "$t: pause stands below ($p)"); s.shot("06_${t.lowercase()}") }; s.tap("Pause"); s.must(until(5_000) { !main { controller.isPlaying } }, "it pauses"); s.shot("07_paused"); s.tap("Play"); s.must(until(8_000) { main { controller.isPlaying } }, "and plays on") }
        s.step("other arrangements") { c.user.setVisualizer(VisualizerStyle.BICYCLE); for (l in PlayerLayout.entries) { c.user.setPlayerLayout(l); delay(4_500); s.shot("10_${l.name.lowercase()}"); apart(VisualizerStyle.BICYCLE, "$l") }; c.user.setPlayerLayout(PlayerLayout.ROW) }
        s.step("somebody talks, no song, off") {
            traitsForTest = songs[0].copy(talk = true, singing = 0f); plays(null, "Yael Stern", "Morning on the Pier"); delay(5_000); s.shot("12_talk"); apart(VisualizerStyle.BICYCLE, "talk"); plays(null); delay(3_000); s.shot("13_station"); apart(VisualizerStyle.BICYCLE, "station"); traitsForTest = songs[0]; plays(song); c.user.setVisualizer(VisualizerStyle.OFF); delay(2_500); s.shot("14_off"); s.must(rect("Next moving picture", false) == null, "off: no arrows")
        }
        s.step("the whole screen") { c.user.setVisualizer(VisualizerStyle.PLANET); delay(4_000); rect(ctx.getString(VisualizerStyle.PLANET.label))?.let { s.dev.click(it.centerX(), it.centerY()) }; delay(2_500); s.dev.findObject(By.text("Got it"))?.let { it.click(); delay(1_500); s.dev.click(s.w / 2, s.h / 2); delay(400) }; s.shot("16_full_buttons"); for (go in 0..5) { if (go % 2 == 1) { s.dev.click(s.w / 2, s.h / 2); delay(250) }; s.dev.click(s.w * 91 / 100, s.h / 2); if (until(2_500) { c.user.visualizer.value != VisualizerStyle.PLANET }) break }; s.must(until(4_000) { c.user.visualizer.value == VisualizerStyle.BICYCLE }, "its arrow (${c.user.visualizer.value})"); delay(6_500); s.shot("17_full"); s.back(); delay(1_000) }
        s.step("large text and Hebrew") { s.sh("settings put system font_scale 1.3"); delay(5_000); s.shot("20_text13"); apart(VisualizerStyle.BICYCLE, "text 1.3"); s.sh("settings put system font_scale 1.0"); delay(3_000); traitsForTest = songs[5]; language("iw"); delay(3_000); s.shot("21_he"); apart(VisualizerStyle.BICYCLE, "Hebrew", "התמונה הקודמת", "התמונה הבאה", "השהיה"); s.find("תל אביב")?.click(); delay(1_500); s.shot("22_he_why"); s.back(); language("en") }
        s.step("on its side") { traitsForTest = songs[3]; s.dev.setOrientationLeft(); delay(5_000); s.shot("25_side"); apart(VisualizerStyle.BICYCLE, "side"); s.dev.setOrientationNatural(); delay(3_000); s.dev.unfreezeRotation() }
    }

    /** Every picture that follows the song, each with songs that are unlike each other. */
    @Test fun songs() = set {
        for ((i, v) in VIZ_ORDER.filter { it.knowsSong }.withIndex()) s.step("$v") {
            c.user.setVisualizer(v); for (k in listOf(i % 6, (i + 2) % 6)) { traitsForTest = songs[k]; delay(8_000); s.shot("30_${v.name.lowercase()}_${songs[k].look.name.lowercase()}"); val (d, much) = moved(v); s.log("$v with ${songs[k].look}: moved ${"%.1f".format(d)}, has ${"%.1f".format(much)}; ${Painter.lately}"); s.must(much > 8, "$v shows something"); s.must(d > .4, "$v moves"); s.must(v.name !in VizMarker.broken(ctx), "$v works here") }
        }
        s.step("what the phone itself hears") { traitsForTest = null; c.user.setVisualizer(VisualizerStyle.BAND); delay(30_000); s.shot("40_own_ear"); s.log("music: ${c.music.state.value.let { m -> "${m.available} ${m.kind} levels ${m.levels.filterValues { it > .2f }} ${m.summary?.styles?.take(2)}" }}"); s.log(Painter.lately) }
    }

    /** TV: how good picture and sound are, in sight and in one tap. */
    @Test fun quality() = runBlocking {
        server = TestTv(s.ins.context.assets.open("audio/one.mp3").use { it.readBytes() }); s.noUpdates(ctx); c.tvChannels.awaitLoaded(); for (l in c.tvChannels.lists.value) c.tvChannels.remove(l.id); c.tvChannels.add(server.list(), "Test", null)
        val scenario = ActivityScenario.launch(MainActivity::class.java); language("en")
        try {
            s.step("one tap") {
                until(20_000) { c.tvChannels.channels.value.isNotEmpty() }; s.front(); s.tap("TV"); delay(1_500); main { c.tv.play(c.tvChannels.channels.value.first()) }; delay(1_000); if (s.find("Picture and sound now", 3_000) == null) s.dev.click(s.w / 2, s.h * 85 / 100); s.must(until(20_000) { c.tv.state.value.playing }, "a channel plays"); delay(3_000); s.shot("50_tv")
                s.seen("Picture and sound now"); s.tap("Picture and sound now"); s.find("Close", 6_000); delay(1_500); s.shot("51_details"); s.must(s.find("Resolution", 2_000) != null || s.find("Format", 500) != null, "every detail is there"); s.tap("Close"); delay(800); s.must(s.find("Picture and sound now", 2_000) != null, "back at the channel"); s.log("info: ${c.tv.info.value}")
            }
            s.step("Hebrew") { language("iw"); delay(1_500); s.shot("52_he"); language("en") }
            s.step("my listening") { main { c.tv.stop() }; s.front(); repeat(3) { if (s.find("My media", 700) == null) s.back() }; s.tap("My media"); delay(1_000); s.reach("My listening"); s.tap("My listening"); delay(1_200); s.shot("55_listening"); s.seen("My listening"); s.back() }
        } finally { runCatching { main { c.tv.stop() } }; for (l in c.tvChannels.lists.value) c.tvChannels.remove(l.id); language("en"); c.user.setAppLanguage(""); server.close(); runCatching { scenario.close() } }
        s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty())
    }
}
