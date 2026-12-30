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
import com.israeliradio.app.data.Station
import com.israeliradio.app.playback.PlaybackService
import com.israeliradio.app.songid.SongIdMode
import com.israeliradio.app.tv.ChannelTest
import com.israeliradio.app.tv.TvFilter
import com.israeliradio.app.tv.TvPrefs
import com.israeliradio.app.tv.TvSort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 2.5 on a phone: TV goes on with the screen off, the check goes on in the background, Previous and Next, undo, and every choice with its advice. */
@RunWith(AndroidJUnit4::class)
class Build250DeviceTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val s = Screen(ctx, "250")
    private val c get() = ctx.container
    private lateinit var server: TestTv
    private lateinit var controller: MediaController
    private fun radio(n: String) = Station("custom:$n", n.replaceFirstChar { it.uppercase() } + " FM", streams = listOf("${server.base}/$n.mp3"))
    private suspend fun until(ms: Long, ok: suspend () -> Boolean): Boolean { val t = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < t) { if (ok()) return true; delay(150) }; return false }
    private suspend fun <T> main(f: suspend () -> T): T = withContext(Dispatchers.Main) { f() }
    private suspend fun language(tag: String) { c.user.setAppLanguage(tag); s.ins.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags(tag)) }; delay(3_000) }
    private fun channel(n: String) = c.tvChannels.all.value.first { it.name.startsWith(n) }
    private suspend fun home() { s.front(); repeat(4) { if (s.find("Home", 800) == null) s.back() }; s.tap("Home"); delay(700) }

    @Test fun phone() = runBlocking {
        server = TestTv(s.ins.context.assets.open("audio/one.mp3").use { it.readBytes() }); s.noUpdates(ctx); val early = Screen.made == 1
        c.tvChannels.awaitLoaded(); for (l in c.tvChannels.lists.value) c.tvChannels.remove(l.id); c.tvChannels.edit { TvPrefs() }
        c.user.setSongIdMode(SongIdMode.OFF); c.user.setPeoplePhotos(false); c.user.setSwitch("lyrics_lookup", false); c.user.setOpenPlayer(false)
        val fav = listOf("harbor", "north", "pier").map(::radio); for (id in c.user.state.value.favorites.map { it.id }) c.user.removeFavorite(id); for (x in fav) { c.registry.remember(x); c.user.toggleFavorite(x) }
        val began = server.asked
        controller = main { MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))).buildAsync().await() }
        if (early) s.step("only looked at") { delay(8_000); s.must(server.asked == began, "nothing is loaded when something only connects (${server.asked - began})") }
        val scenario = ActivityScenario.launch(MainActivity::class.java); language("en"); delay(1_500)
        try {
            s.step("previous and next") { queue(fav) }
            s.step("TV with the screen off") { screenOff() }
            s.step("the order of channels and the picture filter") { order() }
            s.step("the check goes on in the background") { check() }
            s.step("undo") { undo() }
            s.step("every choice, with its advice") { choices("en"); choices("he"); language("en") }
        } finally {
            s.step("putting things back") {
                s.dev.wakeUp(); main { c.tv.stop(); controller.stop(); controller.clearMediaItems(); controller.release() }; for (l in c.tvChannels.lists.value) c.tvChannels.remove(l.id); c.tvChannels.edit { TvPrefs() }; c.user.resetFavorites()
                c.user.setSongIdMode(SongIdMode.AUTO); c.user.setPeoplePhotos(true); c.user.setSwitch("lyrics_lookup", true); c.user.setAppLanguage(""); server.close(); runCatching { scenario.close() }
            }
        }
        s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty())
    }

    private suspend fun queue(fav: List<Station>) {
        fun now() = controller.currentMediaItem?.mediaId
        main { controller.setMediaItem(MediaItem.Builder().setMediaId(fav[1].id).build()); controller.prepare(); controller.play() }
        s.must(until(20_000) { main { controller.isPlaying && now() == fav[1].id } }, "the second favorite plays"); s.must(until(4_000) { main { controller.mediaItemCount == 3 } }, "all favorites are in the queue: ${main { controller.mediaItemCount }}")
        main { controller.seekToNext() }; s.must(until(15_000) { main { now() == fav[2].id && controller.isPlaying } }, "Next: the third"); main { controller.seekToNext() }; s.must(until(15_000) { main { now() == fav[0].id && controller.isPlaying } }, "after the last comes the first: ${main { now() }}")
        main { controller.seekToPrevious() }; s.must(until(15_000) { main { now() == fav[2].id && controller.isPlaying } }, "Previous goes back over the end: ${main { now() }}")
        // A favorite less, while it plays: the queue follows and the sound goes on.
        c.user.removeFavorite(fav[0].id); s.must(until(5_000) { main { controller.mediaItemCount == 2 } }, "the queue follows the favorites"); delay(1_000); s.must(main { controller.isPlaying && now() == fav[2].id }, "and the sound goes on"); c.user.putFavorite(fav[0], 0)
        s.openPlayer(); delay(1_200); s.shot("01_player"); for (i in 0 until 4) { s.fresh(); if (s.dev.findObject(By.descContains(": North FM")) != null) break; /* they hide after a few seconds: a tap brings them back */ s.dev.click(s.w / 2, s.w * 4 / 9); delay(700) }
        s.must(s.dev.findObject(By.descContains(": North FM")) != null && s.dev.findObject(By.descContains(": Harbor FM")) != null, "the buttons say which station comes: ${s.dev.findObjects(By.descContains("station")).map { it.contentDescription }}"); s.tap("Options"); delay(800); s.shot("02_options"); s.tap("Stations for Previous and Next"); delay(900); s.shot("03_queue"); s.back(); if (s.find("Home", 700) == null) s.back()
        main { controller.stop(); controller.clearMediaItems() }
    }

    private suspend fun screenOff() {
        c.tvChannels.add(server.list(), "Test", null); until(20_000) { c.tvChannels.channels.value.size == 13 }; home(); s.tap("TV"); delay(1_500); s.shot("10_tv")
        main { c.tv.play(channel("Harbor TV")) }; s.must(until(40_000) { c.tv.state.value.let { it.picture && it.playing } }, "the channel plays"); delay(3_000)
        s.dev.sleep(); s.must(until(8_000) { c.tv.state.value.let { it.soundOnly && it.wantsToPlay } }, "the screen is off: only the sound goes on"); delay(20_000); s.must(c.tv.state.value.playing, "still playing after a while")
        s.dev.wakeUp(); s.sh("wm dismiss-keyguard"); delay(1_500); s.front(); s.must(until(30_000) { c.tv.state.value.let { !it.soundOnly && it.picture && it.playing } }, "the picture is back"); s.shot("11_back")
        // Switched off: the screen stops it.
        c.tvChannels.edit { it.copy(screenOffSound = false) }; delay(500); s.dev.sleep(); s.must(until(8_000) { !c.tv.state.value.playing }, "with the switch off it pauses"); s.dev.wakeUp(); s.sh("wm dismiss-keyguard"); delay(1_500); s.front(); c.tvChannels.edit { it.copy(screenOffSound = true) }; main { c.tv.stop() }
    }

    private suspend fun order() {
        fun israel() = c.tvChannels.channels.value.filter { it.country == "IL" }.mapNotNull { it.number }
        s.must(israel() == israel().sorted(), "by channel number: ${israel()}"); c.tvChannels.add("#EXTM3U\n#EXTINF:-1 tvg-country=\"IL\" tvg-chno=\"13\" group-title=\"Israel - General\",Tower TV 4K\n${server.base}/spare.m3u8?t=1\n#EXTINF:-1 tvg-country=\"FR\" group-title=\"France - Movies\",Rive Droite UHD\n${server.base}/spare.m3u8?t=2\n#EXTINF:-1 tvg-country=\"FR\" group-title=\"France - Movies\",Petit Canal 720p\n${server.base}/spare.m3u8?t=3\n", "Sharp", null)
        s.must(until(8_000) { 13 in israel() } && israel() == israel().sorted(), "13 stands between 12 and 21: ${israel()}")
        c.tvChannels.edit { it.copy(filter = TvFilter(picture = 2160)) }; home(); s.tap("TV"); delay(1_500); s.shot("12_4k"); s.tap("Israel"); delay(1_200); s.shot("12_4k_israel"); s.seen("Tower TV"); s.must(s.gone("Kite Kids"), "and nothing that isn't 4K"); s.back(); c.tvChannels.edit { it.copy(filter = TvFilter()) }
        s.must(c.tvChannels.prefs.value.sorting == TvSort.NUMBER, "by number until you choose otherwise"); delay(800); s.shot("13_tv")
        s.tap("TV settings"); s.tap("Arrange channels"); delay(1_200); s.shot("14_arrange"); s.back(); s.back()
    }

    private suspend fun check() {
        val all = c.tvChannels.all.value; c.tvTest.start(all); s.must(until(5_000) { c.tvTest.state.value.running }, "the check runs"); s.dev.pressHome()
        s.must(until(120_000) { c.tvTest.state.value.let { !it.running && it.finishedAt > 0 } }, "it ends with the app in the background: ${c.tvTest.state.value}"); s.front(); delay(800)
        val r = c.tvTest.state.value; s.must(r.done == r.total && r.stopped == null, "every link was asked: ${r.done} of ${r.total}"); s.must(c.tvChannels.links[channel("Harbor TV").sources[0]]?.ok == true, "the good one answered"); s.must(c.tvChannels.links[channel("Silent Hill").sources[0]]?.ok == false, "the dead one didn't")
        home(); s.tap("TV"); s.tap("TV settings"); s.tap("Check channels"); delay(1_000); s.shot("20_checked"); s.back(); s.back(); val (n, _) = c.tvTest.size(all, ChannelTest.Only.FAILED); s.log("failed: $n")
    }

    private suspend fun undo() {
        home(); delay(600); c.user.setHomeSection(com.israeliradio.app.data.HomeSection.TRENDING, true); until(3_000) { com.israeliradio.app.data.HomeSection.TRENDING !in c.user.homeHidden.value }; val order = c.user.homeOrder.value; val hidden = c.user.homeHidden.value
        s.tap("Settings"); s.tap("Look and Home"); s.tap("Home and tabs"); s.reach("Use the short Home"); s.tap("Use the short Home"); delay(700); s.shot("30_undo"); s.must(c.user.homeHidden.value != hidden, "Home is short"); s.tap("Undo"); s.must(until(3_000) { c.user.homeHidden.value == hidden && c.user.homeOrder.value == order }, "and back as it was"); s.back(); s.back(); s.back()
    }

    /** Pictures of every window with a choice: advice, reason, what changes. */
    private suspend fun choices(lang: String) {
        language(lang); s.front(); delay(800)
        fun r(id: Int) = ctx.createConfigurationContext(android.content.res.Configuration(ctx.resources.configuration).apply { setLocale(java.util.Locale.forLanguageTag(lang)) }).getString(id)
        fun page(vararg ids: Int, name: String) { for (id in ids) { s.reach(r(id)); s.tap(r(id)); Thread.sleep(500) }; Thread.sleep(400); s.shot("40_${lang}_$name") }
        fun ask(id: Int, name: String, best: Boolean = true) { s.reach(r(id)); s.tap(r(id)); Thread.sleep(700); s.shot("41_${lang}_$name"); if (best) s.seen(r(R.string.recommended), 1_500); s.back(); Thread.sleep(300) }
        s.tap(r(R.string.tab_home)); s.tap(r(R.string.tab_settings)); delay(600)
        page(R.string.set_player, name = "player"); ask(R.string.song_id_title, "song_id"); ask(R.string.song_lang_short, "song_language"); page(R.string.player_look, name = "player_look"); s.back(); s.up(); s.shot("40_${lang}_player2"); s.back()
        page(R.string.set_player, name = "sound"); ask(R.string.quality_title, "quality"); ask(R.string.stop_after_pause, "pause"); s.back()
        page(R.string.set_look, name = "look"); s.up(); s.shot("40_${lang}_look2"); s.back()
        page(R.string.set_look, name = "look3"); page(R.string.set_home, name = "home"); s.up(); s.shot("40_${lang}_home2"); s.back(); s.back(); page(R.string.set_car, name = "car"); s.up(); s.shot("40_${lang}_car2"); s.back(); page(R.string.set_backup, name = "backup"); s.reach(r(R.string.reset_favorites_short)); ask(R.string.reset_favorites_short, "reset", best = false); s.back()
        page(R.string.set_backup, name = "help"); s.reach(r(R.string.help_wrong)); page(R.string.help_wrong, name = "report"); s.reach(r(R.string.ck_title)); page(R.string.ck_title, name = "test"); s.back(); s.back(); s.back(); s.back()
        s.tap(r(R.string.tab_tv)); s.tap(r(R.string.tv_settings)); delay(500)
        page(R.string.watching, name = "watching"); s.back(); page(R.string.channel_lists, name = "lists"); s.up(); s.shot("40_${lang}_lists2"); s.back(); s.back()
        s.dev.findObjects(By.pkg(ctx.packageName)); main { c.tv.play(channel("Harbor TV")) }; delay(6_000); s.shot("42_${lang}_tv"); main { c.tv.stop() }; delay(500)
    }
}
