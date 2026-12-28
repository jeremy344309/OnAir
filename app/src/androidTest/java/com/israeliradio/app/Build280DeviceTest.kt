package com.israeliradio.app

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import com.israeliradio.app.data.Station
import com.israeliradio.app.lyrics.LyricLine
import com.israeliradio.app.lyrics.Lyrics
import com.israeliradio.app.playback.Karaoke
import com.israeliradio.app.playback.NowPlaying
import com.israeliradio.app.playback.PlaybackService
import com.israeliradio.app.playback.VoiceNet
import com.israeliradio.app.songid.SongIdMode
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.ui.VisualizerStyle
import com.israeliradio.app.ui.testSongAt
import com.israeliradio.app.ui.testWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 2.8: karaoke, with the real network, the real player and words that move. */
@RunWith(AndroidJUnit4::class)
class Build280DeviceTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val box = ctx.packageManager.hasSystemFeature("android.software.leanback")
    private val s = Screen(ctx, if (box) "280box" else "280")
    private val c get() = ctx.container
    private lateinit var controller: MediaController
    private suspend fun until(ms: Long, ok: suspend () -> Boolean): Boolean { val t = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < t) { if (ok()) return true; delay(100) }; return false }
    private suspend fun <T> main(f: suspend () -> T): T = withContext(Dispatchers.Main) { f() }
    private suspend fun language(tag: String) { c.user.setAppLanguage(tag); s.ins.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags(tag)) }; delay(3_000) }

    private suspend fun player(a: ActivityScenario<MainActivity>) { if (box) { s.front(); a.onActivity { x -> androidx.lifecycle.ViewModelProvider(x)[com.israeliradio.app.ui.PlayerViewModel::class.java].showPlayer() }; s.must(s.find("Options", 5_000) != null, "the player is open") } else if (s.find("Options", 1_500) == null) s.openPlayer() }
    /** The network says the same here as where it was converted. */
    @Test fun network() {
        val fd = ctx.assets.openFd("models/voice.tflite"); val m = java.io.FileInputStream(fd.fileDescriptor).channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength); val net = Interpreter(m, Interpreter.Options().setNumThreads(2)); val n = VoiceNet.FRAMES * VoiceNet.BINS * 2
        val x = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer(); val y = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer(); for (f in 0 until 128) for (b in 0 until 1024) for (k in 0..1) x.put((f * 1024 + b) * 2 + k, (if (b % 23 < 3) 30f else .3f) / (1 + b / 60f) * (if (f / 16 % 2 == 0) 1f else .2f))
        net.run(x, y); val t = System.nanoTime(); repeat(5) { x.rewind(); y.rewind(); net.run(x, y) }; s.log("one run ${(System.nanoTime() - t) / 5_000_000} ms"); var all = 0.0; for (i in 0 until n) all += y.get(i); assertEquals(.0622, all / n, .012); assertEquals(.141f, y.get((100 * 1024 + 700) * 2), .05f); net.close()
    }

    private fun page(u: String) = runCatching { c.http.newCall(okhttp3.Request.Builder().url(u).build()).execute().use { it.code.toString() to (it.body?.string() ?: "") } }.getOrElse { it.toString() to "" }
    private fun raw(n: String, qid: String?, mb: String?) {
        val q = java.net.URLEncoder.encode(n, "UTF-8"); if (qid == null) { val (code, t) = page("https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=$q&srlimit=4&format=json"); s.log("  search $code " + Regex("\"title\":\"([^\"]*)").findAll(t).joinToString { it.groupValues[1] }) }
        val (_, f) = page("https://www.wikidata.org/w/api.php?action=wbsearchentities&search=$q&language=en&limit=5&format=json"); val ids = qid?.let { listOf(it) } ?: Regex("\"id\":\"(Q\\d+)").findAll(f).map { it.groupValues[1] }.toList()
        for (id in ids.take(3)) { val (code, t) = page("https://www.wikidata.org/w/api.php?action=wbgetentities&ids=$id&props=claims|labels&languages=en&format=json"); val cl = runCatching { org.json.JSONObject(t).getJSONObject("entities").getJSONObject(id) }.getOrNull()
            s.log("  $id $code ${t.length} ${cl?.optJSONObject("labels")}"); for (pid in listOf("P31", "P571", "P2031", "P576", "P2032", "P434")) cl?.optJSONObject("claims")?.optJSONArray(pid)?.let { a -> s.log("    $pid " + (0 until a.length()).joinToString { i -> val o = a.getJSONObject(i); val v = o.getJSONObject("mainsnak").optJSONObject("datavalue")?.get("value"); (if (v is org.json.JSONObject) v.optString("id") + v.optString("time") + "/" + v.optString("precision") else v.toString()) + " " + o.optString("rank") }) } }
        if (mb != null) { Thread.sleep(1_500); val (code, t) = page("https://musicbrainz.org/ws/2/artist/$mb?fmt=json"); s.log("  mb $mb $code " + runCatching { org.json.JSONObject(t).let { it.optString("name") + " " + it.optJSONObject("life-span") } }.getOrElse { t.take(200) }) }
    }

    /** With the real encyclopedias: bands that are no more, and some that go on. (They may be busy: only what comes is judged.) */
    @Test fun bandYears() = runBlocking {
        for (n in listOf("The Beatles", "Queen", "The Beach Boys", "ABBA", "Coldplay", "U2", "Radiohead", "The Rolling Stones", "Genesis", "כוורת", "אתניקס", "משינה", "Elton John")) {
            val p = runCatching { c.people.lookup(n, performer = true) }.getOrNull(); val w = p?.let { runCatching { c.people.wholeLife(it) }.getOrNull() }
            s.log("years $n: ${p?.qid} mb=${p?.mb != null} group=${p?.isGroup} said ${p?.born}..${p?.died} | whole ${w?.born}..${w?.died} active=${w?.active} | ${com.israeliradio.app.songinfo.shortYears(w ?: p, false)} | ${com.israeliradio.app.songinfo.shortYears(w ?: p, true)}")
            if (System.getProperty("raw") == null) raw(n, p?.qid, p?.mb)
            if (n == "The Beatles" && w?.isGroup == true) assertEquals("1970", w.died?.take(4))
            if (n == "Coldplay" && w != null) assertEquals(null, w.died)
        }
    }

    private val words = Lyrics(lines = listOf(LyricLine(1.0, "Paper boats along the shore"), LyricLine(4.0, "Every light a little door"), LyricLine(7.0, "Fold the morning, let it go"), LyricLine(10.0, ""), LyricLine(16.0, "Down the river, soft and slow"), LyricLine(20.0, "All the names we used to know"), LyricLine(24.0, "Paper boats along the shore"), LyricLine(28.0, "Sail for me a little more"), LyricLine(34.0, "Sail for me")))

    @Test fun page() = runBlocking {
        val server = TestTv(s.ins.context.assets.open("audio/one.mp3").use { it.readBytes() }); s.noUpdates(ctx); s.sh("settings put secure immersive_mode_confirmations confirmed")
        val st = Station("custom:harbor280", "Harbor FM", streams = listOf("${server.base}/harbor.mp3")); c.registry.remember(st); if (!c.user.isFavorite(st.id)) c.user.toggleFavorite(st)
        c.user.setSongIdMode(SongIdMode.OFF); c.user.setVisualizer(VisualizerStyle.BARS); c.user.setOpenPlayer(true); val song = SongInfo("Noa Arbel", "Paper Boats", year = 2019, artworkUrl = "${server.base}/face/4", durationMs = 40_000, complete = true)
        val scenario = ActivityScenario.launch(MainActivity::class.java); language("en"); controller = main { MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))).buildAsync().await() }; val stops = java.util.concurrent.atomic.AtomicInteger(); val listen = object : Player.Listener { override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_BUFFERING) stops.incrementAndGet() } }
        val k = c.karaoke
        try {
            main { controller.setMediaItem(MediaItem.Builder().setMediaId(st.id).build()); controller.prepare(); controller.play() }; s.must(until(20_000) { main { controller.isPlaying } }, "the station plays"); main { c.nowPlaying.value = NowPlaying(st.id, song = song); controller.addListener(listen) }; k.patient = true; testWords = words; val born = System.currentTimeMillis(); testSongAt = { (System.currentTimeMillis() - born) / 1000.0 % 38 }; delay(6_000); player(scenario); delay(1_500)
            val epoch = c.audioTap.epoch
            s.step("from the words") {
                s.tap("Lyrics"); delay(1_200); s.shot("01_lyrics"); s.tap("Karaoke"); s.must(until(25_000) { k.phase.value == Karaoke.Phase.ON || k.phase.value == Karaoke.Phase.SLOW }, "it starts (${k.phase.value})"); s.log("phase ${k.phase.value}, ${k.lately} ms a piece"); delay(5_000); s.shot("02_karaoke"); s.must(main { controller.isPlaying }, "the music goes on"); s.seen("Almost no singer"); s.seen("Pause")
                s.must(stops.get() == 0, "no stop for it (${stops.get()})"); s.must(c.audioTap.epoch == epoch, "the place in the song is kept"); val a = c.audioTap.framesWritten; delay(3_000); val went = (c.audioTap.framesWritten - a) / c.audioTap.sampleRate.toDouble(); s.must(went in 2.2..3.9, "in time: $went s in 3")
            }
            s.step("how much of the singer") { for ((t, v) in listOf("Quiet singer" to Karaoke.Singer.SOFT, "As usual" to Karaoke.Singer.FULL, "Almost no singer" to Karaoke.Singer.OUT)) { s.tap(t); s.must(until(2_000) { k.singer.value == v }, "$t: ${k.singer.value}"); delay(700) }; s.shot("03_out"); s.tap("Pause"); delay(1_500); s.must(!main { controller.isPlaying }, "pause"); s.shot("04_paused"); s.tap("Play"); s.must(until(10_000) { main { controller.isPlaying } }, "and on") }
            if (!box) s.step("large text, sideways, Hebrew") { s.sh("settings put system font_scale 1.3"); delay(5_000); s.shot("05_text13"); s.seen("Almost no singer"); s.sh("settings put system font_scale 1.0"); delay(3_000); s.dev.setOrientationLeft(); delay(4_000); s.shot("06_side"); s.must(k.phase.value != Karaoke.Phase.OFF, "turning the phone keeps it (${k.phase.value})"); s.seen("Almost no singer"); s.dev.setOrientationNatural(); delay(2_500); s.dev.unfreezeRotation(); language("iw"); delay(2_000); s.shot("07_he"); language("en"); delay(2_000); s.seen("Almost no singer")
                s.dev.pressHome(); s.must(until(4_000) { k.phase.value == Karaoke.Phase.OFF }, "left for another app: off (${k.phase.value})"); delay(1_500); ctx.startActivity(ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)!!.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); s.must(until(20_000) { k.phase.value == Karaoke.Phase.ON }, "back: on again (${k.phase.value})"); s.shot("07_back") }
            s.step("closing it") { s.shot("08_where"); s.back(); s.must(until(4_000) { k.phase.value == Karaoke.Phase.OFF }, "closed: off (${k.phase.value})"); s.must(until(8_000) { !k.core.busy }, "nothing is held"); delay(1_000); s.must(main { controller.isPlaying }, "the station plays on") }
            s.step("on and off many times") { stops.set(0); repeat(8) { k.open(); until(20_000) { k.phase.value == Karaoke.Phase.ON || k.phase.value == Karaoke.Phase.SLOW }; delay(900L + it * 150); k.close(); delay(400) }; s.must(until(8_000) { !k.core.busy }, "all given back"); s.must(main { controller.isPlaying } && stops.get() <= 1, "it never stopped (${stops.get()})"); s.must(c.audioTap.epoch == epoch || stops.get() > 0 || !box, "the place kept") }
            s.step("no words") { testWords = Lyrics(); main { c.nowPlaying.value = NowPlaying(st.id, song = song.copy(title = "Blue Lamps")) }; delay(1_500); player(scenario); delay(1_000); s.tap("Options"); delay(900); s.reach("Karaoke"); s.shot("09_options"); s.tap("Karaoke"); delay(4_000); s.shot("10_no_words"); s.seen("No words were found for this song."); s.back() }
        } finally { k.patient = false; testWords = null; testSongAt = null; k.close(); s.sh("settings put system font_scale 1.0"); main { controller.removeListener(listen); controller.stop(); controller.clearMediaItems(); controller.release() }; c.user.removeFavorite(st.id); c.user.setSongIdMode(SongIdMode.AUTO); c.user.setOpenPlayer(false); language("en"); c.user.setAppLanguage(""); server.close(); runCatching { scenario.close() } }
        s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty())
    }

    /** The stream stops for a while: the player must notice, also with karaoke on, and go on when it comes back. */
    @Test fun dropout() = runBlocking {
        val server = TestTv(s.ins.context.assets.open("audio/one.mp3").use { it.readBytes() }); s.noUpdates(ctx); val st = Station("custom:pier280", "Pier FM", streams = listOf("${server.base}/pier.mp3")); c.registry.remember(st); c.user.setSongIdMode(SongIdMode.OFF); val k = c.karaoke; k.patient = true
        val scenario = ActivityScenario.launch(MainActivity::class.java); delay(2_000); controller = main { MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))).buildAsync().await() }
        try {
            main { controller.setMediaItem(MediaItem.Builder().setMediaId(st.id).build()); controller.prepare(); controller.play() }; s.must(until(20_000) { main { controller.isPlaying } }, "it plays"); server.pace = 1_000; k.open(); s.must(until(40_000) { k.phase.value == Karaoke.Phase.ON }, "karaoke is on (${k.phase.value})"); delay(5_000); s.must(main { controller.isPlaying }, "and plays"); s.log("in hand: ${main { controller.totalBufferedDuration }} ms")
            server.silent = true; val t = System.currentTimeMillis(); s.must(until(45_000) { main { controller.playbackState == Player.STATE_BUFFERING } }, "it notices that nothing comes (${main { controller.playbackState }})"); s.log("after ${System.currentTimeMillis() - t} ms"); server.pace = 200; server.silent = false; s.must(until(20_000) { main { controller.isPlaying } }, "it goes on"); delay(3_000); s.must(main { controller.isPlaying } && k.phase.value == Karaoke.Phase.ON, "with karaoke (${k.phase.value})")
        } finally { server.silent = false; k.patient = false; k.close(); main { controller.stop(); controller.clearMediaItems(); controller.release() }; c.user.setSongIdMode(SongIdMode.AUTO); server.close(); runCatching { scenario.close() } }
        s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty())
    }

    /** A file is played to its very last sample, also through karaoke. */
    @Test fun wholeFile() = runBlocking {
        assumeTrue(!box); val f = java.io.File(ctx.cacheDir, "one280.mp3"); s.ins.context.assets.open("audio/one.mp3").use { i -> f.outputStream().use { i.copyTo(it) } }; val k = c.karaoke
        fun length(on: Boolean): Long { val core = k.core; var frames = 0L
            s.ins.runOnMainSync { }; val p = java.util.concurrent.atomic.AtomicReference<androidx.media3.exoplayer.ExoPlayer>(); val tap = com.israeliradio.app.songid.AudioTap(); val sent = java.util.concurrent.atomic.AtomicLong()
            if (on) { k.open(); val t = System.currentTimeMillis(); while (k.phase.value != Karaoke.Phase.WAITING && k.phase.value != Karaoke.Phase.SLOW && System.currentTimeMillis() - t < 20_000) Thread.sleep(50); k.go() }
            s.ins.runOnMainSync { val r = object : androidx.media3.exoplayer.DefaultRenderersFactory(ctx) { override fun buildAudioSink(context: Context, a: Boolean, b: Boolean) = com.israeliradio.app.playback.KaraokeSink(androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf<androidx.media3.common.audio.AudioProcessor>(com.israeliradio.app.playback.KaraokeProcessor(core), com.israeliradio.app.songid.AudioTapProcessor(tap, core))).build(), k) }; p.set(androidx.media3.exoplayer.ExoPlayer.Builder(ctx, r).build().apply { setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(f))); prepare(); play() }) }
            val t = System.currentTimeMillis(); var over = false; while (!over && System.currentTimeMillis() - t < 90_000) { Thread.sleep(200); s.ins.runOnMainSync { over = p.get().playbackState == Player.STATE_ENDED || p.get().playerError != null } }; frames = tap.framesWritten; sent.set(frames); s.ins.runOnMainSync { s.log("ended $over, at ${p.get().currentPosition} of ${p.get().duration}, error ${p.get().playerError}"); p.get().release() }; if (on) k.close(); assertTrue("it ends", over); return frames }
        val plain = length(false); val sung = length(true); s.log("frames $plain, with karaoke $sung"); assertEquals(plain, sung); f.delete(); Unit
    }
}
