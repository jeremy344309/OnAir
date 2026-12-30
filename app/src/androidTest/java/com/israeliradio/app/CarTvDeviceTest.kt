package com.israeliradio.app

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.israeliradio.app.playback.PlaybackService
import com.israeliradio.app.tv.ListLock
import com.israeliradio.app.tv.TvPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/** TV in the car's menu, asked for the way a car asks; the check beside watching; the sound moved. All names are made up. */
@RunWith(AndroidJUnit4::class)
class CarTvDeviceTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>(); private val c get() = ctx.container; private val s = Screen(ctx, "car"); private lateinit var server: TestTv; private lateinit var b: MediaBrowser
    private suspend fun <T> main(f: () -> T): T = withContext(Dispatchers.Main) { f() }
    private suspend fun until(ms: Long, ok: suspend () -> Boolean): Boolean { val t = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < t) { if (ok()) return true; delay(250) }; return false }
    private val st get() = c.tv.state.value
    private suspend fun rows(id: String): List<MediaItem> { val f = main { b.getChildren(id, 0, 500, null) }; return withContext(Dispatchers.IO) { f.get(20, TimeUnit.SECONDS).value }.orEmpty() }
    private fun List<MediaItem>.names() = map { it.mediaMetadata.title.toString() }
    private suspend fun ask(id: String) = main { b.setMediaItem(MediaItem.Builder().setMediaId(id).build()); b.prepare(); b.play() }
    private suspend fun title() = main { b.mediaMetadata.title?.toString() to b.mediaMetadata.artist?.toString() }

    @Test fun car() = runBlocking {
        server = TestTv(); s.noUpdates(ctx); val tv = c.tvChannels; tv.awaitLoaded(); for (l in tv.lists.value) tv.remove(l.id); tv.edit { TvPrefs(guideOnMobile = true, keepLists = true) }; c.user.setSwitch("tab_tv", true); c.user.setAppLanguage("en")
        tv.add(server.list() + "\n#EXTINF:-1 group-title=\"Israel - News\" onair=\"web\",Pier Cam\nhttps://watch.example.org/pier\n", "Test", null); s.must(until(10_000) { tv.channels.value.size > 5 }, "channels are there"); val north = tv.channels.value.first { it.name.startsWith("North") }; val harbor = tv.channels.value.first { it.name.startsWith("Harbor") }
        tv.toggleFavorite(north.id); tv.toggleFavorite(harbor.id); delay(1_000); b = withContext(Dispatchers.IO) { val f = main { MediaBrowser.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))).buildAsync() }; f.get(20, TimeUnit.SECONDS) }

        val root = rows("root"); s.must(root.size <= 4 && "TV" in root.names(), "TV is one of the tabs: ${root.names()}"); s.must("Recent" in rows("browse").names().joinToString() || rows("browse").first().mediaId == "recent", "the stations played lately are under Browse: ${rows("browse").names()}")
        val first = rows("tv"); s.must(first.names().take(2).all { it.startsWith("North") || it.startsWith("Harbor") } && first.any { it.mediaMetadata.isBrowsable == true }, "favorites first, then the rest: ${first.names()}")
        val lands = rows("tv/countries"); s.must(lands.size >= 4, "countries: ${lands.names()}"); val israel = rows(lands.first { it.mediaId.endsWith("IL") }.mediaId); s.must(israel.any { it.mediaMetadata.title.toString().startsWith("Kite") } && israel.none { it.mediaMetadata.title.toString().startsWith("Pier") }, "Israel, without the web channel: ${israel.names()}")
        s.must(rows("tv/categories").size >= 4, "categories: ${rows("tv/categories").names()}")

        rows("tv"); ask("tvch/" + north.id); s.must(until(30_000) { st.channel?.id == north.id && st.playing }, "a channel plays: ${st.channel?.name} ${st.step}"); s.must(st.soundOnly && main { b.isPlaying }, "its sound only, and the car sees it playing"); s.must(until(40_000) { title().second?.startsWith("North") == true || title().first?.startsWith("North") == true }, "the car reads ${title()}")
        s.log("titles: ${title()}"); s.must(c.tv.session == null, "one player for the car, not two")
        val info = rows("nowinfo"); s.must(info.isNotEmpty(), "what is on: ${info.names()}")
        main { b.seekToNext() }; s.must(until(30_000) { st.channel?.id == harbor.id && st.playing && st.soundOnly }, "Next leads to the other favorite: ${st.channel?.name}"); s.must(until(5_000) { title().toString().contains("Harbor") }, "${title()}")
        main { b.pause() }; s.must(until(5_000) { !st.wantsToPlay }, "Pause"); main { b.play() }; s.must(until(20_000) { st.playing }, "and on again")

        // The phone's own screens beside it: the channel is there, and can be opened with its picture.
        val scene = ActivityScenario.launch(MainActivity::class.java); delay(4_000); s.shot("phone_beside"); s.must(st.playing, "it plays on when the app opens"); s.front(); s.find("Harbor", 3_000)?.let { runCatching { it.click() } }; delay(2_500); s.shot("phone_watching")
        // The radio again: TV gives the player back.
        val radio = c.catalog.stations.first { it.streams.isNotEmpty() }; ask(radio.id); s.must(until(20_000) { st.channel == null }, "the radio takes over: TV is closed"); s.must(until(20_000) { main { b.currentMediaItem?.mediaId } == radio.id }, "the car sees the station: ${main { b.currentMediaItem?.mediaId }}"); s.log("station plays: ${until(25_000) { c.isRadioPlayingNow() }}")
        ask("tvch/" + harbor.id); s.must(until(30_000) { st.playing && st.channel?.id == harbor.id }, "and TV again"); s.must(until(5_000) { !c.isRadioPlayingNow() }, "the radio is silent meanwhile")

        // The check goes on beside it, and leaves the service alone that plays.
        main { c.tvTest.start(tv.all.value) }; delay(1_500); s.log("check: ${c.tvTest.state.value}"); s.must(until(60_000) { c.tvTest.state.value.resting && c.tvTest.state.value.done >= 1 }, "the others are looked at, the service that plays waits: ${c.tvTest.state.value}"); s.must(st.playing, "and the channel plays on"); main { c.tv.stop() }; s.must(until(90_000) { !c.tvTest.state.value.running }, "then the rest: ${c.tvTest.state.value}"); s.must(c.tvTest.state.value.done == c.tvTest.state.value.total, "all of them")
        // The sound moved, with the picture on.
        main { c.tv.play(harbor, null, false) }; s.must(until(30_000) { st.picture && st.playing }, "with the picture"); for (ms in listOf(400, -400, 2_500, 0)) { main { c.tv.sync.setChannel(harbor.id, ms) }; delay(400); main { c.tv.applySync() }; delay(6_000); s.must(until(12_000) { st.playing && !st.buffering }, "sound moved by $ms ms: it plays (${st.step})") }
        // A key made on another machine opens here too.
        s.must(ListLock.keyOf("made up words 12") == "RspDINCyB6HbezoUKrdYxblUCr12CDQVkCzRTVcnxqU=" && ListLock.keyOf("מילים שהמצאנו 12") == "JpCptLGzR/d5K8h0Qpm2mH6xqsrAVp670TsiBNK1PWw=", "a password gives the same key on every device")
        ask(radio.id); delay(2_000); main { c.tv.stop(); b.stop(); b.release() }; runCatching { scene.close() }; for (l in tv.lists.value) tv.remove(l.id); tv.edit { TvPrefs() }; server.close(); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty())
    }
    private suspend fun AppContainer.isRadioPlayingNow() = main { isRadioPlaying() }
}
