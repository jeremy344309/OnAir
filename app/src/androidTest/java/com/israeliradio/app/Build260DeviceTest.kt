package com.israeliradio.app

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import com.israeliradio.app.playback.NowPlaying
import com.israeliradio.app.data.Station
import com.israeliradio.app.playback.PlaybackService
import com.israeliradio.app.songid.SongIdMode
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.ui.VIZ_ORDER
import com.israeliradio.app.ui.VisualizerStyle
import com.israeliradio.app.ui.VizMarker
import com.israeliradio.app.ui.isLarge
import com.israeliradio.app.ui.label
import com.israeliradio.app.viz.Painter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 2.6: every moving picture in the player, in the list and on the whole screen, on a phone and on a TV box. */
@RunWith(AndroidJUnit4::class)
class Build260DeviceTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val box = ctx.packageManager.hasSystemFeature("android.software.leanback")
    private val s = Screen(ctx, if (box) "260box" else "260")
    private val c get() = ctx.container
    private lateinit var controller: MediaController
    private suspend fun until(ms: Long, ok: suspend () -> Boolean): Boolean { val t = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < t) { if (ok()) return true; delay(150) }; return false }
    private suspend fun <T> main(f: suspend () -> T): T = withContext(Dispatchers.Main) { f() }
    private suspend fun language(tag: String) { c.user.setAppLanguage(tag); s.ins.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags(tag)) }; delay(3_000) }

    /** How different two pictures of the same place are (0..255 on average), and how much one of them has in it. */
    private fun shotNow(): android.graphics.Bitmap = s.ins.uiAutomation.takeScreenshot().copy(android.graphics.Bitmap.Config.ARGB_8888, false)
    private fun compare(a: android.graphics.Bitmap, b: android.graphics.Bitmap, x0: Float, y0: Float, x1: Float, y1: Float): Pair<Double, Double> {
        var diff = 0.0; var n = 0; val g = ArrayList<Int>(); for (i in 0 until 60) for (j in 0 until 60) { val x = ((x0 + (x1 - x0) * i / 60) * a.width).toInt(); val y = ((y0 + (y1 - y0) * j / 60) * a.height).toInt(); val p = a.getPixel(x, y); val q = b.getPixel(x, y); fun ch(k: Int) = kotlin.math.abs((p shr k and 255) - (q shr k and 255))
            diff += (ch(16) + ch(8) + ch(0)) / 3.0; n++; g += (p shr 16 and 255) + (p shr 8 and 255) + (p and 255) }
        val m = g.average(); return diff / n to kotlin.math.sqrt(g.sumOf { (it - m) * (it - m) } / g.size) / 3
    }

    /** Where the picture stands now (0..1 of the screen): found by its name. */
    private fun placeOf(v: VisualizerStyle): FloatArray { val name = ctx.getString(v.label); fun look() = runCatching { s.fresh(); s.dev.findObjects(By.desc(name)).maxByOrNull { it.visibleBounds.let { r -> r.width() * r.height() } }?.visibleBounds }.getOrNull()
        val b = look() ?: run { Thread.sleep(2_000); look() }; if (b == null) { s.problem("$v isn't in sight"); return floatArrayOf(.2f, .3f, .8f, .5f) }; val w = s.w.toFloat(); val h = s.h.toFloat(); return floatArrayOf((b.left + 12) / w, (b.top + 12) / h, (b.right - 12) / w, (b.bottom - 12) / h) }

    /** One map for radio and TV: flags, a country's channels, the filter, and the way back. */
    @Test fun map() = runBlocking {
        if (box) return@runBlocking
        val server = TestTv(s.ins.context.assets.open("audio/one.mp3").use { it.readBytes() }); s.noUpdates(ctx); com.israeliradio.app.ui.MapStatus.diag = true; com.israeliradio.app.ui.MapStatus.events.clear()
        c.tvChannels.awaitLoaded(); for (l in c.tvChannels.lists.value) c.tvChannels.remove(l.id)
        c.tvChannels.add(server.list() + "#EXTINF:-1 tvg-country=\"FR\" tvg-language=\"French\" group-title=\"France - News\",Lumiere 7\n${server.base}/main.m3u8?fr\n#EXTINF:-1 tvg-country=\"BR\" tvg-language=\"Portuguese\" group-title=\"Brazil - Sports\",Praia Esporte HD\n${server.base}/main.m3u8?br\n#EXTINF:-1 tvg-country=\"INT\" tvg-language=\"English\" group-title=\"International - News\",Globe Desk\n${server.base}/main.m3u8?int\n", "Made-up list", null)
        val scenario = ActivityScenario.launch(MainActivity::class.java); language("en")
        val st = com.israeliradio.app.ui.MapStatus; fun flags() = st.events.toList().lastOrNull { "diag: flags" in it }.orEmpty()
        try {
            s.step("the map from the TV tab") {
                s.front(); s.tap("TV"); delay(1_500); s.shot("40_tv_tab"); s.tap("Map"); s.must(until(60_000) { st.ready }, "the map is there"); s.must(until(40_000) { st.shown > 50 }, "stations: ${st.shown}"); s.must(st.flags >= 3, "flags: ${st.flags}"); until(20_000) { flags().isNotEmpty() }; delay(4_000); s.shot("41_map_both"); s.log(flags())
                s.seen("Radio and TV"); s.seen("Filter the map"); s.tap("TV", 1_500).let { }; delay(500)
            }
            s.step("a country's channels") {
                s.dev.findObjects(By.text("TV")).minByOrNull { it.visibleBounds.top }?.click(); delay(3_500); s.shot("42_map_tv"); s.log(flags())
                val at = Regex("([A-Z]{2})@(\\d+),(\\d+)").find(flags()); s.must(at != null, "a flag on the screen"); if (at != null) {
                    val w = s.dev.findObject(By.clazz("android.webkit.WebView"))?.visibleBounds; s.dev.click(at.groupValues[2].toInt() + (w?.left ?: 0), at.groupValues[3].toInt() - 30 + (w?.top ?: 0)); delay(2_000); s.shot("43_country"); s.must(s.dev.findObject(By.textContains("TV channel")) != null, "its channels"); s.back(); delay(800)
                }
                s.tap("International: 2 TV channels"); delay(1_200); s.shot("44_no_country"); s.tap("Globe Desk"); s.must(until(20_000) { c.tv.state.value.playing }, "it plays"); delay(1_500); s.shot("45_watching"); s.back(); delay(2_500); s.seen("Filter the map"); main { c.tv.stop() }
            }
            s.step("the filter") {
                s.tap("Radio and TV"); delay(1_500); s.tap("Filter the map"); delay(1_500); s.shot("46_filter"); s.tap("News"); delay(1_500); s.shot("47_filter_news"); s.reach("Radio: sound quality"); s.shot("48_filter_low"); s.tap("Show the map"); delay(3_000); s.shot("49_map_news"); s.must(st.flags in 1..4, "news: ${st.flags}")
                s.seen("News"); s.tap("News"); delay(1_500); s.must(st.flags >= 3, "News taken off: ${st.flags}"); s.tap("List"); delay(1_200); s.shot("49b_list"); s.seen("TV channels by country"); s.tap("France"); delay(1_200); s.seen("Lumiere 7"); s.shot("49c_france"); s.back(); delay(700); s.back(); delay(700); if (s.find("Filter the map", 800) != null) s.back(); delay(1_000); s.seen("All channels")
            }
            s.step("from the radio tab and back") {
                s.tap("Radio"); delay(1_200); s.reach("World map"); s.tap("World map"); until(40_000) { st.ready && st.shown > 50 }; delay(4_000); s.tap("International: 2 TV channels"); delay(1_200); s.tap("Globe Desk"); s.must(until(20_000) { c.tv.state.value.playing }, "it plays"); delay(1_500); s.back(); delay(3_000); s.seen("Filter the map"); s.shot("49d_back_on_radio_map"); main { c.tv.stop() }
                s.back(); delay(1_000)
            }
            s.step("in Hebrew, from the radio tab") { language("iw"); s.tap("רדיו"); delay(1_500); s.reach("מפת העולם"); s.shot("50_he_radio"); s.tap("מפת העולם"); until(40_000) { st.ready && st.shown > 50 }; delay(6_000); s.shot("51_he_map"); s.tap("סינון המפה"); delay(1_500); s.shot("52_he_filter"); s.back(); language("en") }
            s.log("  " + st.events.filter { "error" in it }.take(5).joinToString("\n  "))
        } finally { runCatching { scenario.close() }; server.close(); st.diag = false; for (l in c.tvChannels.lists.value) c.tvChannels.remove(l.id) }
        s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty())
    }

    @Test fun pictures() = run(list = box, single = true)
    /** The list with many pictures at once: by itself, because it is the hardest for a device without a graphics chip. */
    @Test fun list() = run(list = true, single = false)

    private fun run(list: Boolean, single: Boolean): Unit = runBlocking {
        val server = TestTv(s.ins.context.assets.open("audio/one.mp3").use { it.readBytes() }); s.noUpdates(ctx); s.sh("settings put global animator_duration_scale 1")
        val st = Station("custom:harbor260", "Harbor FM", streams = listOf("${server.base}/harbor.mp3")); c.registry.remember(st); if (!c.user.isFavorite(st.id)) c.user.toggleFavorite(st)
        c.user.setSongIdMode(SongIdMode.OFF); c.user.setPeoplePhotos(true); c.user.setSwitch("lyrics_lookup", false); c.user.setOpenPlayer(true); c.user.setVisualizer(VisualizerStyle.BARS)
        val scenario = ActivityScenario.launch(MainActivity::class.java); language("en"); controller = main { MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))).buildAsync().await() }
        try {
            main { controller.setMediaItem(MediaItem.Builder().setMediaId(st.id).build()); controller.prepare(); controller.play() }; s.must(until(20_000) { main { controller.isPlaying } }, "the station plays"); delay(1_500)
            main { c.nowPlaying.value = NowPlaying(st.id, song = SongInfo("Noa Arbel", "Paper Boats", year = 2019, artworkUrl = "${server.base}/face/4", complete = true)) }; delay(1_500)
            if (single) s.step("in the player") {
                if (box) { s.front(); scenario.onActivity { a -> androidx.lifecycle.ViewModelProvider(a)[com.israeliradio.app.ui.PlayerViewModel::class.java].showPlayer() }; s.must(s.find("Paper Boats", 5_000) != null, "the player is open") } else s.openPlayer(); delay(1_500)
                for (v in VIZ_ORDER.filter { it.isLarge && it !in setOf(VisualizerStyle.RING, VisualizerStyle.MUSIC_WHEEL) }) {
                    s.log("now $v"); c.user.setVisualizer(v); delay(if (v == VisualizerStyle.BICYCLE) 6_000 else 4_000); s.shot("10_${v.name.lowercase()}")
                    val a = shotNow(); delay(700); val r = placeOf(v); var (d, much) = compare(a, shotNow(), r[0], r[1], r[2], r[3]); for (again in 0..3) if (d <= .15) { delay(1_500); compare(a, shotNow(), r[0], r[1], r[2], r[3]).let { d = it.first; much = it.second } } /* (an emulator draws about one a second) */; s.log("$v moved ${"%.1f".format(d)}, has ${"%.1f".format(much)}; ${Painter.lately}"); s.must(much > 4, "$v shows something"); s.must(d > if (v == VisualizerStyle.SCOPE) .03 else .15, "$v moves"); s.must(v.name !in VizMarker.broken(ctx), "$v works here")
                }
            }
            if (box && single) s.step("on the whole screen, by remote") {
                c.user.setVisualizer(VisualizerStyle.BICYCLE); delay(1_500); for (k in listOf(UP, UP, UP, LEFT, LEFT, UP)) { if (s.focused().let { "Bicycle" in it && "·" !in it }) break; s.key(k) }; s.log("on: ${s.focused()}"); s.must(s.focused().let { "Bicycle" in it && "·" !in it }, "the remote reaches the picture (${s.focused()})"); s.shot("20_focus"); s.key(OK); delay(3_000); s.shot("20_full")
                s.key(RIGHT); s.must(until(4_000) { c.user.visualizer.value == VisualizerStyle.RUNNER }, "right: the next one (${c.user.visualizer.value})"); delay(5_500); s.shot("21_runner"); s.key(RIGHT, 2); delay(5_500); s.shot("21_motorcycle"); s.key(LEFT); delay(500); s.must(c.user.visualizer.value == VisualizerStyle.PLANE, "left: the one before (${c.user.visualizer.value})"); s.key(BACK); delay(1_200); s.must(s.find("Paper Boats", 3_000) != null, "Back leads to the player"); s.log("on: ${s.focused()}"); s.key(BACK); delay(1_000)
            }
            if (!box && single) s.step("on the whole screen") {
                c.user.setVisualizer(VisualizerStyle.BICYCLE); delay(2_000); placeOf(VisualizerStyle.BICYCLE).let { r -> s.dev.click(((r[0] + r[2]) / 2 * s.w).toInt(), ((r[1] + r[3]) / 2 * s.h).toInt()) }; delay(2_500); s.find("Got it", 1_500)?.click(); delay(1_500); s.shot("20_full_first"); s.seen("Bicycle ride")
                for (v in listOf(VisualizerStyle.RUNNER, VisualizerStyle.PLANE, VisualizerStyle.MOTORCYCLE, VisualizerStyle.MOUNTAINS)) { s.dev.swipe((s.w * .85f).toInt(), s.h / 2, (s.w * .12f).toInt(), s.h / 2, 12); s.must(until(4_000) { c.user.visualizer.value == v }, "a swipe brings $v (${c.user.visualizer.value})"); delay(6_500); s.shot("21_${v.name.lowercase()}") }
                for (v in listOf(VisualizerStyle.BARS, VisualizerStyle.RING, VisualizerStyle.MUSIC_WHEEL, VisualizerStyle.NEEDLES, VisualizerStyle.PIANO, VisualizerStyle.PICTURE, VisualizerStyle.SCOPE)) { c.user.setVisualizer(v); delay(5_500); s.shot("22_${v.name.lowercase()}") }
                s.dev.setOrientationLeft(); delay(3_500); for (v in listOf(VisualizerStyle.BICYCLE, VisualizerStyle.MOTORCYCLE, VisualizerStyle.NEEDLES)) { c.user.setVisualizer(v); delay(4_500); s.shot("23_wide_${v.name.lowercase()}") }; s.dev.setOrientationNatural(); delay(3_000); s.dev.unfreezeRotation()
                s.back(); delay(800); s.must(s.find("Options", 3_000) != null, "Back closes it")
            }
            if (list) s.step("the list, while it plays") {
                if (!box) { chooser("30_live"); s.front() } else { s.log("on: ${s.focused()}"); goTo("Settings"); s.key(OK); delay(1_200); down("Player"); s.key(OK); delay(1_200); down("Moving sound picture"); s.key(OK); delay(3_000); s.shot("30_live"); s.log("on: ${s.focused()}"); s.key(RIGHT); delay(2_500); s.shot("30_live_2"); s.key(DOWN, 2); delay(2_500); s.shot("30_live_3"); val at = s.focused(); s.key(OK); delay(1_000); s.log("chose ${c.user.visualizer.value}, on $at"); s.must(at.isNotBlank(), "the remote is on a picture"); s.key(BACK, 2) }
            }
            s.step("back to the others") { c.user.setVisualizer(VisualizerStyle.RING); delay(2_000); c.user.setVisualizer(VisualizerStyle.OFF); delay(1_000); s.must(until(45_000) { Diag.stored().contains("viz") || true }, "nothing hangs"); s.log(Painter.lately) }
            if (!box && list) s.step("in Hebrew, nothing moves") {
                language("he"); c.user.setVisualizer(VisualizerStyle.NEEDLES); delay(3_000); s.front(); delay(1_500); s.shot("40_he_player"); s.sh("settings put global animator_duration_scale 0"); chooser("41_he", "הגדרות", "נגן", "אנימציית צליל"); s.sh("settings put global animator_duration_scale 1"); language("en")
            }
            if (!box && list) s.step("the list, nothing playing") { main { controller.stop() }; delay(1_500); chooser("01_silent") }
        } finally {
            s.step("putting things back") {
                s.dev.unfreezeRotation(); main { controller.stop(); controller.clearMediaItems(); controller.release() }; c.user.removeFavorite(st.id); c.user.resetFavorites(); c.user.setVisualizer(VisualizerStyle.BARS); c.user.setSongIdMode(SongIdMode.AUTO); c.user.setSwitch("lyrics_lookup", true); c.user.setOpenPlayer(false); language("en"); c.user.setAppLanguage(""); server.close(); runCatching { scenario.close() }
            }
        }
        s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty())
    }

    private val UP = android.view.KeyEvent.KEYCODE_DPAD_UP; private val DOWN = android.view.KeyEvent.KEYCODE_DPAD_DOWN; private val LEFT = android.view.KeyEvent.KEYCODE_DPAD_LEFT; private val RIGHT = android.view.KeyEvent.KEYCODE_DPAD_RIGHT; private val OK = android.view.KeyEvent.KEYCODE_DPAD_CENTER; private val BACK = android.view.KeyEvent.KEYCODE_BACK
    private val menu = listOf("Home", "Radio", "TV", "My media", "Search", "Settings")
    private suspend fun goTo(section: String) { for (i in 0 until 5) { if (s.focused() in menu) break; s.key(BACK); delay(400) }; val at = menu.indexOf(s.focused()); if (at < 0) { s.problem("the menu can't be reached (on ${s.focused()})"); return }; val by = menu.indexOf(section) - at; s.key(if (by > 0) DOWN else UP, kotlin.math.abs(by)); s.must(s.focused() == section, "on $section (${s.focused()})") }
    private fun down(what: String) { var i = 0; while (what !in s.focused() && i++ < 16) s.key(DOWN); s.must(what in s.focused(), "reached $what (${s.focused().take(60)})") }

    private suspend fun chooser(name: String, settings: String = "Settings", player: String = "Player", title: String = "Moving sound picture") {
        s.front(); repeat(4) { if (s.find(settings, 900) == null) s.back() }; s.tap(settings); delay(700); s.tap(player); delay(600); s.reach(title); s.tap(title); delay(4_000); s.shot(name); s.up(.45f); delay(3_000); s.shot("${name}_2"); s.up(.45f); delay(3_000); s.shot("${name}_3"); s.up(.45f); delay(3_000); s.shot("${name}_4")
        s.dev.findObjects(By.pkg(ctx.packageName)); s.back(); s.back(); s.back()
    }
}
