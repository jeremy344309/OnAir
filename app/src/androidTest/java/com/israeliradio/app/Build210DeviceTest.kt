package com.israeliradio.app

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.israeliradio.app.playback.PlaybackService
import com.israeliradio.app.tv.Step
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 2.1 on a phone: the tabs, the player, the guide, and live TV with made-up channels that break on purpose. */
@RunWith(AndroidJUnit4::class)
class Build210DeviceTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val s = Screen(ctx, "210")
    private val c get() = ctx.container
    private lateinit var server: TestTv
    private lateinit var controller: MediaController

    private suspend fun until(ms: Long, ok: suspend () -> Boolean): Boolean { val t = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < t) { if (ok()) return true; delay(300) }; return false }
    private suspend fun radio(id: String) = withContext(Dispatchers.Main) { controller.setMediaItem(MediaItem.Builder().setMediaId(id).build()); controller.prepare(); controller.play() }
    private suspend fun radioOn() = withContext(Dispatchers.Main) { controller.playWhenReady }
    private suspend fun language(tag: String) {
        c.user.setAppLanguage(tag)
        s.ins.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(if (tag.isEmpty()) androidx.core.os.LocaleListCompat.getEmptyLocaleList() else androidx.core.os.LocaleListCompat.forLanguageTags(tag)) }
        delay(3_000)
    }
    /** (Asked from the player: the emulator's decoder doesn't report a change of size.) */
    private suspend fun shownHeight(): Int? = withContext(Dispatchers.Main) { c.tv.player.value?.currentTracks?.groups?.filter { it.type == androidx.media3.common.C.TRACK_TYPE_VIDEO }?.firstNotNullOfOrNull { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it).height } } }
    private fun channel(name: String) = c.tvChannels.channels.value.first { it.name.startsWith(name) }

    @Test fun phone() = runBlocking {
        server = TestTv()
        until(120_000) { runCatching { java.net.InetAddress.getByName("devstreaming-cdn.apple.com") }.isSuccess }
        s.noUpdates(ctx); c.tvChannels.awaitLoaded(); c.tvChannels.edit { com.israeliradio.app.tv.TvPrefs() }; language("en"); c.user.setOpenPlayer(false)
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        controller = withContext(Dispatchers.Main) { MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))).buildAsync().await() }
        delay(3_000)
        try {
            s.step("first visit") { firstVisit() }
            s.step("list and guide") { listAndGuide() }
            s.step("watching") { watching() }
            s.step("full screen") { fullScreen() }
            s.step("trouble") { trouble() }
            s.step("radio and tv") { handover() }
            s.step("sound only") { soundOnly() }
            s.step("mini window") { miniWindow() }
            s.step("home") { home() }
            s.step("guide") { guide() }
            s.step("library") { library() }
            s.step("player") { player() }
            s.step("settings") { settings() }
            s.step("car text") { carText() }
            s.step("hebrew, large, light") { looks() }
        } finally {
            s.sh("settings put system font_scale 1.0"); s.sh("cmd uimode night auto"); s.dev.setOrientationNatural(); s.dev.unfreezeRotation()
            withContext(Dispatchers.Main) { c.tv.stop(); controller.stop(); controller.release() }
            for (l in c.tvChannels.lists.value) c.tvChannels.remove(l.id)
            language(""); c.user.setAppLanguage(""); server.close(); runCatching { scenario.close() }
        }
        s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty())
    }

    private suspend fun firstVisit() {
        s.shot("01_home"); for (t in listOf("Home", "Radio", "TV", "Guide", "Library")) s.seen(t, 2_000)
        s.tap("TV"); s.seen("From a file"); s.seen("From a link"); s.shot("02_tv_empty")
        // A web page instead of a list: said in words, and nothing changes.
        val bad = runCatching { c.tvChannels.add("<html><body>404</body></html>", "x", null) }
        s.must(bad.isFailure && c.tvChannels.lists.value.isEmpty(), "a web page isn't taken for a list")
    }

    private suspend fun listAndGuide() {
        s.tap("From a link"); s.dev.waitForIdle()
        s.dev.findObject(androidx.test.uiautomator.By.clazz("android.widget.EditText"))?.text = "${server.base}/list.m3u"
        s.tap("Add")
        s.must(until(15_000) { c.tvChannels.channels.value.size == 4 }, "4 channels from the link (${c.tvChannels.channels.value.size}), the backup hidden")
        s.must(channel("North One").sources.size == 2, "the backup became the main channel's second source")
        s.must(until(40_000) { c.tvGuide.nowNext(System.currentTimeMillis()).size >= 3 }, "guide: ${c.tvGuide.nowNext(System.currentTimeMillis()).size} of 4 channels, by id and by name")
        s.log("guide status: ${c.tvGuide.status()}")
        delay(1_500); s.shot("03_tv_list"); s.seen("min left")
    }

    private suspend fun opens(name: String, ms: Long = 45_000) = s.must(until(ms) { c.tv.state.value.let { it.channel?.name?.startsWith(name) == true && it.playing && it.picture } }, "$name plays with a picture (${c.tv.state.value.let { "${it.videoWidth}x${it.videoHeight} step=${it.step} source=${it.source}" }})")

    private suspend fun watching() {
        s.tap("Harbor TV"); opens("Harbor TV"); delay(9_000); s.shot("04_watching")
        val i = c.tv.info.value; s.log("info: $i")
        s.must(i?.width != null && i.videoFormat != null && i.audioFormat != null && i.audioChannels != null && i.bitrate != null && i.bufferSec != null, "stream details are known")
        s.must(until(8_000) { c.tv.info.value?.fps != null }, "frame rate known: ${c.tv.info.value?.fps}")
        s.tap("steady"); s.seen("Tap any line"); s.tap("Frame rate"); s.seen("How many pictures are shown"); s.shot("05_info")
        s.reach("Buffer"); s.tap("Buffer"); s.seen("ready to play"); s.shot("06_info_more"); s.back(); s.must(s.gone("Tap any line to see what it means"), "Back closes the details")
        s.tap("Favorite"); s.must(until(3_000) { c.tvChannels.prefs.value.favorites.size == 1 }, "favorite kept"); s.seen("Favorites")
        s.tap("More"); s.tap("Subtitles and sound track"); delay(800); s.shot("07_tracks"); s.log("tracks: ${c.tv.state.value.audio} | ${c.tv.state.value.subtitles}")
        s.tap("English"); s.must(until(5_000) { c.tv.state.value.subtitles.any { it.selected } }, "subtitles on"); delay(5_000); s.shot("08_subtitles")
        s.tap("More"); s.tap("Quality"); delay(500); s.shot("09_quality"); val low = c.tv.state.value.heights.last(); s.tap("${low}p")
        s.must(until(40_000) { shownHeight() == low }, "smallest picture chosen: ${shownHeight()} of ${c.tv.state.value.heights}")
        s.tap("Search channels and programmes"); s.dev.findObject(androidx.test.uiautomator.By.clazz("android.widget.EditText"))?.text = "Lighthouse"; delay(1_500); s.shot("10_search"); s.seen("The Lighthouse Keepers"); s.back(); s.back()
        s.front(); s.tap("TV")
    }

    private suspend fun fullScreen() {
        s.tap("Full screen"); delay(3_000)
        s.must(s.w > s.h, "the picture is on its side"); s.dev.click(s.w / 2, s.h / 3); delay(700); s.shot("11_full")
        s.must(c.tv.state.value.playing || until(10_000) { c.tv.state.value.playing }, "still playing")
        val before = c.tv.state.value.channel?.id
        s.dev.swipe(s.w / 2, (s.h * .7f).toInt(), s.w / 2, (s.h * .25f).toInt(), 12); delay(1_500)
        s.must(c.tv.state.value.channel?.id != before, "swiping up changes the channel"); s.shot("12_full_next")
        val audio = ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager; val v = audio.getStreamVolume(3)
        s.dev.swipe((s.w * .4f).toInt(), s.h / 2, (s.w * .75f).toInt(), s.h / 2, 20); delay(200); s.shot("13_volume"); s.must(audio.getStreamVolume(3) > v, "swiping right is louder ($v → ${audio.getStreamVolume(3)})")
        s.dev.click(s.w / 2, s.h / 3); delay(500); if (s.find("Lock touch", 800) == null) s.dev.click(s.w / 2, s.h / 3)
        s.tap("Channels"); delay(1_000); s.shot("14_channels_panel"); s.tap("Close")
        s.dev.click(s.w / 2, s.h / 3); if (s.find("Lock touch", 1_200) == null) s.dev.click(s.w / 2, s.h / 3)
        val id = c.tv.state.value.channel?.id; s.tap("Lock touch"); delay(3_500)
        s.dev.swipe(s.w / 2, (s.h * .7f).toInt(), s.w / 2, (s.h * .25f).toInt(), 12); delay(1_000); s.must(c.tv.state.value.channel?.id == id, "locked: swiping does nothing")
        s.dev.click(s.w / 2, s.h / 2); delay(400); s.shot("15_locked"); s.tap("Unlock touch"); s.back(); delay(2_000)
        s.must(s.w < s.h, "Back turns upright again"); s.seen("Full screen"); s.shot("16_back_from_full")
        // Turning the phone does the same.
        s.dev.setOrientationLeft(); delay(3_000); s.must(s.find("Full screen", 800) == null, "turning the phone fills the screen"); s.shot("17_turned"); s.dev.setOrientationNatural(); delay(2_500); s.seen("Full screen")
        s.dev.unfreezeRotation()
    }

    private suspend fun trouble() {
        withContext(Dispatchers.Main) { c.tv.play(channel("North One")) }; opens("North One"); delay(6_000)
        s.log("live: ${c.tv.info.value}"); s.must(c.tv.info.value?.behindSec != null, "time behind live known: ${c.tv.info.value?.behindSec}")
        server.mainBroken = true
        s.must(until(120_000) { c.tv.state.value.let { it.source == 1 && it.playing } }, "the main link broke: the backup plays (${c.tv.state.value.source}, ${c.tv.state.value.step})"); s.shot("18_backup")
        delay(4_000); server.spareBroken = true
        val steps = LinkedHashSet<Step?>()
        s.must(until(180_000) { steps += c.tv.state.value.step; c.tv.state.value.gaveUp }, "both broke: it says so (tried $steps)")
        s.seen("isn't sending video right now"); s.shot("19_gave_up")
        val n = server.asked; delay(8_000); s.must(server.asked - n < 3, "and it stops asking (${server.asked - n} in 8 s)")
        server.mainBroken = false; server.spareBroken = false; s.tap("Try again"); opens("North One")
        withContext(Dispatchers.Main) { c.tv.play(channel("Silent Hill")) }
        s.must(until(90_000) { c.tv.state.value.gaveUp }, "a dead channel gives up in under 90 s"); s.tap("Next channel"); delay(1_000)
        s.must(c.tv.state.value.channel?.name?.startsWith("Silent") == false, "Next channel leaves it")
        val leaks = com.israeliradio.app.Diag.buildReport(ctx, "").readLines().filter { "key=secret" in it || "main.m3u8" in it || "bipbop" in it }; s.must(leaks.isEmpty(), "no channel link in the report ${leaks.take(3)}")
    }

    private suspend fun handover() {
        withContext(Dispatchers.Main) { c.tv.play(channel("Harbor")) }; opens("Harbor TV")
        radio("galgalatz"); s.must(until(6_000) { c.tv.state.value.channel == null }, "the radio starts: TV stops")
        s.must(until(25_000) { withContext(Dispatchers.Main) { controller.isPlaying } }, "radio plays")
        withContext(Dispatchers.Main) { c.tv.play(channel("Harbor")) }; s.must(until(6_000) { !radioOn() }, "TV starts: the radio pauses"); opens("Harbor TV")
        s.front(); s.tap("Radio"); delay(2_500); s.shot("20_mini_bar"); s.must(c.tv.state.value.playing, "TV goes on in the small bar"); s.seen("Close the channel")
        s.find("Close the channel")?.let { s.dev.click(s.w / 3, it.visibleBounds.centerY()) }; s.seen("Full screen")
    }

    private suspend fun soundOnly() {
        s.dev.swipe(s.w * 3 / 4, s.find("Full screen")!!.visibleBounds.centerY(), s.w / 6, s.find("Full screen")!!.visibleBounds.centerY(), 20); s.tap("Sound only"); delay(1_500); s.shot("21_sound_only"); s.dev.pressHome(); delay(8_000)
        s.must(c.tv.state.value.soundOnly && c.tv.state.value.playing, "sound goes on with the phone's home screen open"); s.log("service: " + s.sh("dumpsys activity services com.israeliradio.app").lines().filter { "ServiceRecord" in it || "isForeground" in it }.joinToString(" | ") { it.trim() })
        s.front(); if (s.find("Show picture", 2_000) == null) s.tap("TV"); s.tap("Show picture"); s.must(until(20_000) { c.tv.state.value.picture }, "the picture comes back")
    }

    private suspend fun miniWindow() {
        s.tap("Mini window"); delay(4_000); s.shot("22_mini_window")
        s.must("mode=pinned" in s.sh("dumpsys activity activities") || "PINNED" in s.sh("dumpsys activity activities").uppercase(), "mini window open"); s.must(c.tv.state.value.playing, "and playing")
        s.front(); delay(2_000); s.seen("Full screen")
        // Leaving the app opens it by itself; and a picture nobody can see isn't loaded.
        s.dev.pressHome(); delay(4_000); s.shot("23_auto_mini"); s.front(); delay(1_500)
        c.tvChannels.edit { it.copy(autoPip = false) }; delay(1_000); s.dev.pressHome(); delay(3_000); s.must(!c.tv.state.value.playing, "without the mini window, TV rests in the background"); s.front(); s.must(until(20_000) { c.tv.state.value.playing }, "and goes on when you come back"); s.must(c.tv.session != null, "with its media session")
        withContext(Dispatchers.Main) { c.tv.stop() }
    }

    private suspend fun home() { s.front(); s.tap("Home"); delay(2_000); s.seen("On TV now"); s.shot("24_home"); s.tap("Edit"); delay(800); s.shot("25_edit_favorites"); s.seen("Edit favorites"); s.tap("Done") }

    private suspend fun guide() {
        s.front(); s.tap("Guide"); delay(12_000); s.shot("26_guide_radio"); s.seen("Israel time")
        s.tap("Tomorrow"); delay(5_000); s.shot("27_guide_tomorrow"); s.tap("Tonight"); delay(1_500); s.shot("28_guide_tonight"); s.tap("Pick a day"); delay(600); s.shot("29_pick_day"); s.back()
        s.tap("Galgalatz"); delay(3_000); s.shot("30_station_page"); s.seen("Tomorrow"); s.back()
        // The switch at the top: the left "TV" is the tab, the one above the grid the switch.
        s.fresh(); s.dev.findObjects(androidx.test.uiautomator.By.text("TV")).minByOrNull { it.visibleBounds.top }?.click(); delay(2_500); s.tap("Now"); delay(1_500); s.shot("31_guide_tv")
        val p = c.tvGuide.nowNext(System.currentTimeMillis())[channel("North One").id]?.first
        if (p == null) s.problem("no programme now for the guide test") else { s.tap(p.title); delay(800); s.shot("32_programme"); s.seen("A made-up programme"); s.tap("Play"); opens("North One"); withContext(Dispatchers.Main) { c.tv.stop() } }
    }

    private suspend fun library() {
        s.front(); s.tap("Library"); delay(800); s.shot("33_library")
        for (t in listOf("Saved songs", "Artists you follow", "My listening", "Recordings", "My files", "Podcasts")) { s.tap(t); delay(1_200); s.shot("34_" + t.replace(' ', '_')); s.back(); s.seen("Songs you saved from the radio", 2_000) }
        s.tap("Radio"); delay(1_500); s.shot("35_radio"); s.seen("Map")
    }

    private suspend fun player() {
        radio("galgalatz"); until(30_000) { c.nowPlaying.value != null && withContext(Dispatchers.Main) { controller.isPlaying } }; delay(12_000)
        s.front(); s.tap("Radio"); s.openPlayer(); delay(1_000); s.shot("36_player")
        for (t in listOf("Lyrics", "Insights", "Schedule", "Song")) { s.tap(t); delay(2_500); s.shot("37_player_$t") }
        s.log("song: ${c.nowPlaying.value?.song?.title}")
        for (t in listOf("Favorite station", "In favorites")) if (s.find(t, 700) != null) { s.log("ok: \"$t\""); break }
        s.seen("Record"); s.seen("Share"); s.tap("More"); delay(800); s.shot("38_more"); s.tap("Station info"); delay(1_500); s.tap("Bitrate"); s.seen("How much data"); s.shot("39_station_info"); s.back(); s.back()
        s.dev.setOrientationLeft(); delay(3_000); s.shot("40_player_side"); s.dev.setOrientationNatural(); delay(2_000); s.dev.unfreezeRotation()
        s.back(); radio("fm102"); delay(8_000); withContext(Dispatchers.Main) { controller.pause() }
    }

    private suspend fun settings() {
        s.front(); s.tap("Home"); s.tap("Settings"); delay(1_000); s.shot("41_settings"); s.reach("Cars"); s.tap("Cars"); delay(800); s.shot("42_cars"); s.reach("Older car radio (Bluetooth)"); s.shot("43_older_car"); s.back()
        s.reach("What do these mean?"); s.tap("What do these mean?"); delay(500); s.shot("44_terms"); s.back(); s.front(); s.tap("TV"); s.tap("TV settings"); delay(1_200); s.shot("45_tv_settings"); s.up(); s.shot("46_tv_settings_2")
        s.reach("Test all channels"); s.tap("Test all channels"); s.must(s.find("didn't answer", 60_000) != null, "the test names the dead channel"); s.seen("Silent Hill Walks"); s.shot("47_test"); s.back()
        s.reach("Order and hidden channels"); s.tap("Order and hidden channels"); delay(700); s.shot("48_order"); s.back(); s.back()
        val b = c.backup.text(false); s.must("secret" !in b && "main.m3u8" !in b, "a backup holds no TV links unless asked"); s.must("secret" in c.backup.text(true), "and does when asked")
    }

    /** An older car radio: Latin letters for the car, Hebrew in the app. */
    private suspend fun carText() {
        for (x in listOf("כל החלומות שלי" to "רמי קלינשטיין", "שיר לשלום" to "להקת הנח\"ל")) s.log("latin: ${x.first} → ${com.israeliradio.app.playback.Latin.of(x.first)} | ${com.israeliradio.app.playback.Latin.of(x.second)}")
    }

    private suspend fun looks() {
        for ((lang, scale, night) in listOf(Triple("he", "1.0", "no"), Triple("he", "2.0", "yes"), Triple("en", "2.0", "no"))) {
            val n = "50_${lang}_${scale}_${if (night == "yes") "dark" else "light"}"
            s.sh("settings put system font_scale $scale"); c.user.setTheme(if (night == "yes") "DARK" else "LIGHT"); c.user.setLook(if (night == "yes") "NIGHT" else "DAY"); language(lang); s.front(); delay(1_500)
            val he = lang == "he"; fun t(e: String, h: String) = if (he) h else e
            s.tap(t("Home", "בית")); delay(1_500); s.shot("${n}_home"); s.tap(t("TV", "טלוויזיה")); delay(1_500); withContext(Dispatchers.Main) { c.tv.play(channel("Harbor")) }; delay(9_000); s.shot("${n}_tv")
            s.dev.setOrientationLeft(); delay(3_000); s.dev.click(s.w / 2, s.h / 3); delay(700); s.shot("${n}_tv_full"); s.dev.setOrientationNatural(); delay(2_500); s.dev.unfreezeRotation(); withContext(Dispatchers.Main) { c.tv.stop() }
            s.tap(t("Guide", "לוח")); delay(6_000); s.shot("${n}_guide"); s.tap(t("Library", "ספרייה")); delay(900); s.shot("${n}_library")
            radio("galgalatz"); delay(9_000); s.tap(t("Radio", "רדיו")); s.openPlayer(he); delay(1_000); s.shot("${n}_player"); s.tap(t("Lyrics", "מילים")); delay(2_500); s.shot("${n}_lyrics"); s.back(); withContext(Dispatchers.Main) { controller.pause() }
        }
        c.user.setTheme("SYSTEM"); c.user.setLook("NIGHT")
    }
}
