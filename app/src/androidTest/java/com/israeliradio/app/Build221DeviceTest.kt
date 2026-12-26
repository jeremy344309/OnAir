package com.israeliradio.app

import android.content.ComponentName
import android.content.Context
import android.media.browse.MediaBrowser
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.israeliradio.app.data.Station
import com.israeliradio.app.playback.PlaybackService
import com.israeliradio.app.tv.Step
import com.israeliradio.app.tv.TvPrefs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 2.2.1 on a phone: lists that overlap, a channel that refuses, what is remembered, and what other apps can see of your files. */
@RunWith(AndroidJUnit4::class)
class Build221DeviceTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val s = Screen(ctx, "221")
    private val c get() = ctx.container
    private lateinit var server: TestTv
    private lateinit var controller: MediaController

    private suspend fun until(ms: Long, ok: suspend () -> Boolean): Boolean { val t = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < t) { if (ok()) return true; delay(300) }; return false }
    private suspend fun <T> main(f: suspend () -> T): T = withContext(Dispatchers.Main) { f() }
    private fun channel(name: String) = c.tvChannels.all.value.first { it.name.startsWith(name) }
    private suspend fun add(text: String, name: String) = c.tvChannels.apply(c.tvChannels.preview(text, name, null), update = false)
    private suspend fun plays(what: String, ms: Long = 45_000) = s.must(until(ms) { c.tv.state.value.let { it.playing && it.picture } }, "$what (${c.tv.state.value.let { "${it.channel?.name} step=${it.step} source=${it.source}" }})")
    private suspend fun lists() { s.front(); s.tap("TV"); delay(700); s.tap("TV settings"); delay(700); s.tap("Channel lists"); delay(900) }

    @Test fun phone() = runBlocking {
        server = TestTv(s.ins.context.assets.open("audio/one.mp3").use { it.readBytes() })
        until(120_000) { runCatching { java.net.InetAddress.getByName("devstreaming-cdn.apple.com") }.isSuccess }
        s.noUpdates(ctx); c.tvChannels.awaitLoaded(); for (l in c.tvChannels.lists.value) c.tvChannels.remove(l.id); c.tvChannels.edit { TvPrefs(thumbnails = false) }
        s.ins.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("en")) }; c.user.setOpenPlayer(false); c.user.setPeoplePhotos(false)
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        controller = main { MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))).buildAsync().await() }; delay(3_000)
        try {
            s.step("the guide waits on mobile data") {
                s.sh("svc wifi disable"); delay(8_000); add(server.list(), "Oldest"); delay(6_000)
                if (c.tvGuide.waiting.value) {
                    s.must(c.tvGuide.status().none { it.programs > 0 }, "nothing was downloaded"); s.tap("TV"); delay(600); s.tap("Guide"); s.seen("hasn't been downloaded yet"); s.shot("01_guide_waits"); s.tap("Download the guide now")
                    s.must(until(40_000) { c.tvGuide.nowNext(System.currentTimeMillis()).size >= 6 }, "one press downloads it"); s.must(until(5_000) { !c.tvGuide.waiting.value }, "and it waits no more"); delay(1_000); s.shot("02_guide_there"); s.tap("Channels")
                } else { s.log("(this emulator's network doesn't count as mobile data)"); c.tvGuide.refreshNow(); until(40_000) { c.tvGuide.nowNext(System.currentTimeMillis()).size >= 6 } }
                s.sh("svc wifi enable"); delay(6_000)
            }
            s.step("overlapping lists") {
                c.tvChannels.toggleFavorite(channel("Harbor").id); c.tvChannels.setHidden(channel("Quai Neuf").id, true); delay(600); val fav = c.tvChannels.prefs.value.favorites.single()
                add(server.list(true), "Middle"); add(server.list(true) + server.extra().removePrefix("#EXTM3U\n").lines().take(4).joinToString("\n"), "Newest"); s.must(until(8_000) { c.tvChannels.joined.value.of.size == 3 }, "three lists"); delay(800)
                val names = c.tvChannels.all.value.filter { it.backupOf == null }.map { it.name }; s.must(names.size == names.distinct().size && names.size == 17, "every channel once: ${names.size}"); s.must(channel("Harbor").id == fav && channel("Harbor").number == 14, "Harbor keeps its id and has the newest list's number")
                s.must(c.tvChannels.channels.value.none { it.name == "Quai Neuf" }, "the hidden one stays hidden although two more lists have it"); s.must(c.tvGuide.nowNext(System.currentTimeMillis()).keys.let { k -> channel("North One").id in k && channel("Metro").id in k }, "schedules are found under the joined channel")
                lists(); s.shot("03_lists"); s.seen("channels are in more than one list"); s.tap("Show these channels"); delay(800); s.shot("04_doubles"); s.seen("Harbor TV"); s.back(); s.tap("Remove older lists…"); delay(700); s.shot("05_remove_older"); s.seen("Middle"); s.must(s.gone("Oldest"), "a list with a channel of its own isn't offered for removal")
                s.dev.findObjects(androidx.test.uiautomator.By.text("Remove older lists")).lastOrNull()?.click(); s.must(until(8_000) { c.tvChannels.lists.value.size == 2 }, "the older one is gone"); s.must(until(4_000) { c.tvChannels.prefs.value.favorites == listOf(fav) }, "the favorite stays")
                c.tvChannels.remove(c.tvChannels.lists.value.first { it.name == "Oldest" }.id); s.must(until(5_000) { c.tvChannels.prefs.value.favorites.size == 1 && c.tvChannels.find(c.tvChannels.prefs.value.favorites[0])?.name?.startsWith("Harbor") == true }, "also when the list it was chosen in goes")
                s.must(until(3_000) { c.tvChannels.channels.value.none { it.name == "Quai Neuf" } }, "and hidden stays hidden"); s.must(c.tvChannels.undo() && until(5_000) { c.tvChannels.lists.value.size == 2 && c.tvChannels.prefs.value.favorites == listOf(fav) }, "undone"); s.back(); s.back()
            }
            s.step("a refusal ends it") {
                main { c.tv.stop() }; server.paths.clear(); main { c.tv.play(channel("Members Only")) }; s.must(until(25_000) { c.tv.state.value.refused }, "refused is said at once (${c.tv.state.value.step})"); delay(6_000)
                s.must(server.paths.count { it == "/refused.m3u8" } == 1, "asked once: ${server.paths.toList()}"); s.front(); s.tap("TV"); delay(500); if (s.find("Channel settings", 800) == null) s.dev.findObject(androidx.test.uiautomator.By.desc("Stop watching"))?.let { s.dev.click(s.w / 3, it.visibleBounds.centerY()) }; delay(1_000); s.seen("This channel refused to play"); s.seen("Try again"); s.shot("06_refused")
                s.must(c.tv.info.value?.reason == com.israeliradio.app.tv.TvStreamInfo.Reason.REFUSED, "and the details say why")
                // In the middle of watching, with a second link waiting: it still ends there. The other link only by a press.
                val n = channel("North One"); main { c.tv.play(n) }; plays("North One"); val spare = n.sources.indexOfFirst { "spare" in it.url }; server.mainRefused = true; s.must(until(60_000) { c.tv.state.value.refused }, "a refusal while watching (${c.tv.state.value.step})"); server.paths.clear(); delay(8_000)
                s.must(server.paths.none { "main" in it || "spare" in it }, "nothing is asked for by itself: ${server.paths.toList()}"); s.seen("Try another link"); s.shot("07_refused_with_other"); if (spare == 1) s.tap("Try another link") else main { c.tv.useSource(spare) }; plays("the other link plays"); s.must(c.tv.state.value.source == spare, "it is the spare one")
                main { c.tv.stop(); }; server.paths.clear(); delay(500); main { c.tv.play(channel("North One")) }; plays("next time it opens with that link"); s.must(server.paths.none { "main" in it }, "the refusing link isn't asked: ${server.paths.toList().take(4)}"); server.mainRefused = false; main { c.tv.stop() }
            }
            s.step("links and sounds") {
                add(server.extra(), "Extra"); until(5_000) { c.tvChannels.all.value.any { it.name == "Two Voices" } }
                main { c.tv.play(channel("Nameless Link")) }; plays("a playlist that doesn't say so in its address")
                main { c.tv.play(channel("Two Voices")) }; plays("Two Voices"); s.must(until(5_000) { c.tv.state.value.audio.size == 2 }, "two sounds: ${c.tv.state.value.audio}"); val he = c.tv.state.value.audio.firstOrNull { it.language?.startsWith("he") == true || it.language == "iw" }
                if (he == null) s.problem("no Hebrew sound: ${c.tv.state.value.audio}") else {
                    s.must(!he.selected, "English by itself"); main { c.tv.setAudio(he) }; s.must(until(8_000) { c.tv.state.value.audio.any { it.selected && it.key == he.key } }, "Hebrew by hand"); delay(1_000)
                    main { c.tv.retry() }; delay(2_000); plays("opened again"); s.must(until(10_000) { c.tv.state.value.audio.any { it.selected && it.key == he.key } }, "the same sound after opening it again: ${c.tv.state.value.audio}")
                }
                main { c.tv.play(channel("North One")) }; delay(1_200); main { c.tv.pause() }; delay(300); val asked = server.asked; delay(6_000); s.must(server.asked - asked <= 1 && !c.tv.state.value.playing, "paused is paused (${server.asked - asked} requests)"); main { c.tv.stop() }
            }
            s.step("your files stay yours") {
                fun file(n: Int) = Station("local:${server.base}/PRIVATENAME$n.mp3", "PRIVATENAME$n", streams = listOf("${server.base}/PRIVATENAME$n.mp3"), kind = "local")
                val files = listOf(file(1), file(2)); files.forEach { c.registry.remember(it) }
                val exact = MediaItem.RequestMetadata.Builder().setExtras(android.os.Bundle().apply { putBoolean(com.israeliradio.app.playback.MediaIds.EXACT, true) }).build()
                main { controller.setMediaItems(files.map { MediaItem.Builder().setMediaId(it.id).setRequestMetadata(exact).build() }); controller.prepare(); controller.play() }; s.must(until(20_000) { main { controller.isPlaying && controller.mediaItemCount == 2 } }, "two files of yours play, one after the other"); delay(1_500)
                // As an app of the old kind sees the player: the queue Android hands out to everyone.
                val got = CompletableDeferred<android.media.session.MediaSession.Token?>(); lateinit var b: MediaBrowser
                main { b = MediaBrowser(ctx, ComponentName(ctx, PlaybackService::class.java), object : MediaBrowser.ConnectionCallback() { override fun onConnected() { got.complete(b.sessionToken) }; override fun onConnectionFailed() { got.complete(null) } }, null); b.connect() }
                val token = withTimeoutOrNull(15_000) { got.await() }; if (token == null) s.problem("no connection of the old kind") else {
                    val old = android.media.session.MediaController(ctx, token); val seen = java.util.Collections.synchronizedList(ArrayList<String>())
                    main { old.registerCallback(object : android.media.session.MediaController.Callback() { override fun onQueueChanged(q: MutableList<android.media.session.MediaSession.QueueItem>?) { q?.forEach { seen += it.description.title.toString() + " " + it.description.mediaId } } }, android.os.Handler(android.os.Looper.getMainLooper())) }; s.must(old.queue.isNullOrEmpty(), "the queue with your files' names isn't handed out (${old.queue?.size})")
                    s.must(main { controller.hasNextMediaItem() }, "next still works in the app"); main { controller.seekToNextMediaItem() }; delay(1_500); s.must(main { controller.currentMediaItem?.mediaId == files[1].id }, "next goes to the second file"); s.must((old.playbackState?.actions ?: 0L) and android.media.session.PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L, "previous is still offered on the lock screen")
                    s.sh("cmd media_session dispatch previous"); delay(1_500); s.must(main { controller.currentMediaItem?.mediaId == files[0].id }, "a headset's button still works")
                    main { controller.setMediaItem(MediaItem.Builder().setMediaId("galgalatz").build()); controller.prepare(); controller.play() }; delay(4_000); s.log("queue of the radio: ${old.queue?.size}, told about: ${seen.size}")
                    // From the radio to your files: not even for a moment.
                    main { controller.setMediaItems(files.map { MediaItem.Builder().setMediaId(it.id).setRequestMetadata(exact).build() }); controller.prepare(); controller.play() }; delay(4_000); s.must(old.queue.isNullOrEmpty() && seen.none { "PRIVATENAME" in it }, "no name of theirs was handed out in passing: ${seen.size} told")
                }
                main { b.disconnect(); controller.stop(); controller.clearMediaItems() }; val log = Diag.stored(); s.must("PRIVATENAME" !in log, "and no name of theirs is in the log")
            }
        } finally {
            s.step("putting things back") { server.mainRefused = false; main { c.tv.stop(); controller.stop(); controller.release() }; for (l in c.tvChannels.lists.value) c.tvChannels.remove(l.id); c.tvChannels.edit { TvPrefs() }; s.ins.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.getEmptyLocaleList()) }; server.close(); runCatching { scenario.close() } }
        }
        s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty())
    }
}
