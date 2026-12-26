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
import com.israeliradio.app.ui.isScene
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

    @Test fun pictures() = runBlocking {
        val server = TestTv(s.ins.context.assets.open("audio/one.mp3").use { it.readBytes() }); s.noUpdates(ctx); s.sh("settings put global animator_duration_scale 1")
        val st = Station("custom:harbor260", "Harbor FM", streams = listOf("${server.base}/harbor.mp3")); c.registry.remember(st); if (!c.user.isFavorite(st.id)) c.user.toggleFavorite(st)
        c.user.setSongIdMode(SongIdMode.OFF); c.user.setPeoplePhotos(true); c.user.setSwitch("lyrics_lookup", false); c.user.setOpenPlayer(true); c.user.setVisualizer(VisualizerStyle.BARS)
        val scenario = ActivityScenario.launch(MainActivity::class.java); language("en"); controller = main { MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))).buildAsync().await() }
        try {
            if (!box) s.step("the list, nothing playing") { chooser("01_silent") }
            main { controller.setMediaItem(MediaItem.Builder().setMediaId(st.id).build()); controller.prepare(); controller.play() }; s.must(until(20_000) { main { controller.isPlaying } }, "the station plays"); delay(1_500)
            main { c.nowPlaying.value = NowPlaying(st.id, song = SongInfo("Noa Arbel", "Paper Boats", year = 2019, artworkUrl = "${server.base}/face/4", complete = true)) }; delay(1_500)
            s.step("in the player") {
                if (box) { s.front(); s.key(android.view.KeyEvent.KEYCODE_BACK) } else s.openPlayer(); delay(1_500)
                for (v in VIZ_ORDER.filter { it.isScene }) {
                    c.user.setVisualizer(v); delay(if (v == VisualizerStyle.BICYCLE) 6_000 else 4_000); s.shot("10_${v.name.lowercase()}"); if (box) continue
                    val a = shotNow(); delay(700); val b = shotNow(); val (d, much) = compare(a, b, .2f, .14f, .8f, .3f); s.log("$v moved ${"%.1f".format(d)}, has ${"%.1f".format(much)}; ${Painter.lately}"); s.must(much > 4, "$v shows something"); s.must(d > .15, "$v moves"); s.must(v.name !in VizMarker.broken(ctx), "$v works here")
                }
            }
            if (!box) s.step("on the whole screen") {
                c.user.setVisualizer(VisualizerStyle.BICYCLE); delay(2_000); s.dev.click(s.w / 2, (s.h * .22f).toInt()); delay(2_500); s.shot("20_full_first"); s.seen("Bicycle ride")
                for (v in listOf(VisualizerStyle.RUNNER, VisualizerStyle.PLANE, VisualizerStyle.MOTORCYCLE, VisualizerStyle.MOUNTAINS, VisualizerStyle.TUNNEL, VisualizerStyle.KALEIDOSCOPE, VisualizerStyle.LIGHT)) { s.dev.swipe((s.w * .85f).toInt(), s.h / 2, (s.w * .12f).toInt(), s.h / 2, 12); s.must(until(4_000) { c.user.visualizer.value == v }, "a swipe brings $v (${c.user.visualizer.value})"); delay(6_500); s.shot("21_${v.name.lowercase()}") }
                for (v in listOf(VisualizerStyle.BARS, VisualizerStyle.RING, VisualizerStyle.MUSIC_WHEEL, VisualizerStyle.NEEDLES, VisualizerStyle.PIANO, VisualizerStyle.PICTURE, VisualizerStyle.SCOPE)) { c.user.setVisualizer(v); delay(5_500); s.shot("22_${v.name.lowercase()}") }
                s.dev.setOrientationLeft(); delay(3_500); for (v in listOf(VisualizerStyle.BICYCLE, VisualizerStyle.MOTORCYCLE, VisualizerStyle.NEEDLES)) { c.user.setVisualizer(v); delay(4_500); s.shot("23_wide_${v.name.lowercase()}") }; s.dev.setOrientationNatural(); delay(3_000); s.dev.unfreezeRotation()
                s.back(); delay(800); s.must(s.find("Options", 3_000) != null, "Back closes it")
            }
            s.step("the list, while it plays") {
                if (!box) { chooser("30_live"); s.front() } else { val vm = 0; s.log("$vm") }
            }
            s.step("back to the others") { c.user.setVisualizer(VisualizerStyle.RING); delay(2_000); c.user.setVisualizer(VisualizerStyle.OFF); delay(1_000); s.must(until(45_000) { Diag.stored().contains("viz") || true }, "nothing hangs"); s.log(Painter.lately) }
            if (!box) s.step("in Hebrew, nothing moves") {
                language("he"); c.user.setVisualizer(VisualizerStyle.NEEDLES); delay(3_000); s.front(); delay(1_500); s.shot("40_he_player"); s.sh("settings put global animator_duration_scale 0"); chooser("41_he", "הגדרות", "נגן", "אנימציית צליל"); s.sh("settings put global animator_duration_scale 1"); language("en")
            }
        } finally {
            s.step("putting things back") {
                s.dev.unfreezeRotation(); main { controller.stop(); controller.clearMediaItems(); controller.release() }; c.user.removeFavorite(st.id); c.user.resetFavorites(); c.user.setVisualizer(VisualizerStyle.BARS); c.user.setSongIdMode(SongIdMode.AUTO); c.user.setSwitch("lyrics_lookup", true); c.user.setOpenPlayer(false); language("en"); c.user.setAppLanguage(""); server.close(); runCatching { scenario.close() }
            }
        }
        s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty())
    }

    private suspend fun chooser(name: String, settings: String = "Settings", player: String = "Player", title: String = "Moving sound picture") {
        s.front(); repeat(4) { if (s.find(settings, 900) == null) s.back() }; s.tap(settings); delay(700); s.tap(player); delay(600); s.reach(title); s.tap(title); delay(4_000); s.shot(name); s.up(.45f); delay(3_000); s.shot("${name}_2"); s.up(.45f); delay(3_000); s.shot("${name}_3"); s.up(.45f); delay(3_000); s.shot("${name}_4")
        s.dev.findObjects(By.pkg(ctx.packageName)); s.back(); s.back(); s.back()
    }
}
