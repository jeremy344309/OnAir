package com.israeliradio.app

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import com.israeliradio.app.data.Quality
import com.israeliradio.app.data.Station
import com.israeliradio.app.playback.PlaybackService
import com.israeliradio.app.tv.Step
import com.israeliradio.app.tv.TvFilter
import com.israeliradio.app.tv.TvPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 2.2 on a phone: made-up channels by country and category, the watching page, lists that change, and links that break on purpose. */
@RunWith(AndroidJUnit4::class)
class Build220DeviceTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val s = Screen(ctx, "220")
    private val c get() = ctx.container
    private lateinit var server: TestTv
    private lateinit var controller: MediaController

    private suspend fun until(ms: Long, ok: suspend () -> Boolean): Boolean { val t = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < t) { if (ok()) return true; delay(300) }; return false }
    private suspend fun <T> main(f: suspend () -> T): T = withContext(Dispatchers.Main) { f() }
    private suspend fun language(tag: String) {
        c.user.setAppLanguage(tag)
        s.ins.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(if (tag.isEmpty()) androidx.core.os.LocaleListCompat.getEmptyLocaleList() else androidx.core.os.LocaleListCompat.forLanguageTags(tag)) }
        delay(3_000)
    }
    private fun channel(name: String) = c.tvChannels.all.value.first { it.name.startsWith(name) }
    private suspend fun opens(name: String, ms: Long = 45_000) = s.must(until(ms) { c.tv.state.value.let { it.channel?.name?.startsWith(name) == true && it.playing && it.picture } }, "$name plays with a picture (${c.tv.state.value.let { "${it.videoWidth}x${it.videoHeight} step=${it.step} source=${it.source}" }})")
    private suspend fun shownHeight(): Int? = main { c.tv.player.value?.currentTracks?.groups?.filter { it.type == C.TRACK_TYPE_VIDEO }?.firstNotNullOfOrNull { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it).height } } }
    private suspend fun toTv() { s.front(); for (i in 0 until 5) {
            if (s.find("By country", 900) != null) return
            // (Back only while there is a page to go back from; else the tab, else the app again.)
            if (s.find("My media", 500) != null && s.find("Back", 300) == null) { s.tap("TV"); s.find("Channels", 500)?.let { if (s.find("By country", 600) == null) s.tap("Channels") } } else s.back()
            if (s.dev.currentPackageName != ctx.packageName) s.front()
        }
        s.seen("By country") }

    @Test fun phone() = runBlocking {
        server = TestTv(s.ins.context.assets.open("audio/one.mp3").use { it.readBytes() })
        until(120_000) { runCatching { java.net.InetAddress.getByName("devstreaming-cdn.apple.com") }.isSuccess }
        s.noUpdates(ctx); c.user.setPeoplePhotos(false); c.tvChannels.awaitLoaded(); for (l in c.tvChannels.lists.value) c.tvChannels.remove(l.id); c.tvChannels.edit { TvPrefs(guideOnMobile = true, keepLists = false) }; language("en"); c.user.setOpenPlayer(false); c.tvThumbs.anyNetwork = true
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        controller = main { MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))).buildAsync().await() }
        delay(3_000)
        try {
            s.step("first visit") { firstVisit() }
            s.step("browsing") { browsing() }
            s.step("filter") { filter() }
            s.step("search") { search() }
            s.step("watching") { watching() }
            s.step("options") { options() }
            s.step("the best sound") { bestSound() }
            s.step("full screen") { fullScreen() }
            s.step("trouble") { trouble() }
            s.step("guide") { guide() }
            s.step("update a list") { updateList() }
            s.step("check channels") { checkChannels() }
            s.step("settings") { settings() }
            s.step("radio and tv") { handover() }
            s.step("mini window") { miniWindow() }
            s.step("home, my media, radio") { otherTabs() }
            s.step("radio quality after a pause") { quality() }
            s.step("backup") { backup() }
            s.step("the report") { report() }
            s.step("thousands of channels") { huge() }
            s.step("hebrew, large, light, small") { looks() }
        } finally {
            // (Something left behind here would spoil the next run: it counts as a problem.)
            s.step("putting things back") {
                s.sh("settings put system font_scale 1.0"); s.dev.setOrientationNatural(); s.dev.unfreezeRotation()
                main { c.tv.stop(); controller.stop(); controller.release() }
                for (l in c.tvChannels.lists.value) c.tvChannels.remove(l.id)
                s.must(c.tvChannels.lists.value.isEmpty(), "lists removed"); language(""); c.user.setAppLanguage(""); server.close(); runCatching { scenario.close() }.onFailure { s.log("(closing the screen took too long: ${it.message?.take(80)})") }
            }
        }
        s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty())
    }

    private suspend fun firstVisit() {
        s.shot("01_home"); for (t in listOf("Home", "Radio", "TV", "My media")) s.seen(t, 2_000); s.must(s.gone("Guide") && s.gone("Library"), "four tabs")
        s.tap("TV"); s.seen("Choose a file"); s.shot("02_tv_empty")
        s.must(runCatching { c.tvChannels.add("<html><body>404</body></html>", "x", null) }.isFailure && c.tvChannels.lists.value.isEmpty(), "a web page isn't taken for a list")
        c.tvChannels.previewLink("${server.base}/main.m3u8?key=secret").let { p -> s.must(p.oneStream && p.name == "127.0.0.1" && p.channels[0].name == "127.0.0.1", "a single broadcast is named after its website, never after its link (${p.name})") }
        s.tap("Enter a link"); s.type("${server.base}/list.m3u"); s.tap("Read this list")
        s.seen("What this list holds", 15_000); s.seen("13 channels"); s.shot("03_preview"); s.must(c.tvChannels.lists.value.isEmpty(), "nothing is saved before you say so"); s.tap("Add this list")
        s.must(until(15_000) { c.tvChannels.channels.value.size == 13 }, "13 channels (${c.tvChannels.channels.value.size})"); s.must(channel("North One").sources.size == 2, "the backup became its second link")
        s.must(until(40_000) { c.tvGuide.nowNext(System.currentTimeMillis()).size >= 6 }, "guide for ${c.tvGuide.nowNext(System.currentTimeMillis()).size} channels")
        s.log(c.tvChannels.channels.value.joinToString("\n") { "${it.name}: ${it.country} ${it.category} ${it.sub ?: ""} ${it.languages}" })
        s.must(channel("Two Tongues").languages == listOf("es"), "a language from the name"); s.must(channel("Goal Line").sub == "Soccer", "a part of a category")
    }

    private suspend fun browsing() {
        toTv(); delay(1_500); s.shot("04_by_country"); s.seen("Israel"); s.seen("United States"); s.seen("International"); s.must(s.gone("Favorites"), "no favorites row yet")
        s.tap("By category"); delay(800); s.shot("05_by_category"); s.seen("News"); s.seen("Sports"); s.must(until(3_000) { c.tvChannels.prefs.value.byCategory }, "the choice is remembered")
        s.tap("Sports"); delay(1_000); s.shot("06_sports"); s.seen("Soccer 1"); s.tap("Soccer 1"); delay(500); s.must(s.gone("Court and Field"), "only soccer"); s.back()
        s.tap("By country"); s.tap("Israel"); delay(1_000); s.seen("All 6"); s.seen("General 2"); s.seen("Hold a channel to hide it"); s.seen("min left")
        s.must(until(90_000) { c.tvThumbs.pictures.value.size >= 3 }, "pictures of what is on: ${c.tvThumbs.pictures.value.size}"); delay(1_500); s.shot("07_israel")
        val (n, bytes) = c.tvThumbs.totals(); s.log("THUMBNAILS: $n made, ${if (n > 0) bytes / n / 1024 else 0} KB each")
        s.tap("Kids 1"); delay(600); s.shot("08_kids"); s.must(s.gone("Harbor TV"), "only kids"); s.tap("All")
        s.hold("Harbor TV"); s.shot("09_channel_menu"); s.seen("Fix country or category"); s.tap("Add to favorites"); s.must(until(3_000) { c.tvChannels.prefs.value.favorites.size == 1 }, "a favorite")
        s.must(s.gone("Hold a channel to hide it, move it or make it a favorite"), "held once: the hint is gone"); s.hold("Kite Kids"); s.tap("Fix country or category"); delay(600); s.shot("10_place"); s.tap("Category"); s.tap("Culture"); delay(500); s.tap("Done")
        s.must(until(3_000) { channel("Kite Kids").category == "culture" }, "your own word on a category"); c.tvChannels.place(channel("Kite Kids").id, null, null, null)
        s.back(); s.seen("Favorites"); delay(800); s.shot("11_with_favorites")
    }

    private suspend fun filter() {
        toTv(); s.tap("Filter channels"); delay(800); s.shot("12_filter"); s.tap("English"); delay(500); s.shot("13_filter_english"); val n = com.israeliradio.app.tv.TvBrowse(c.tvChannels.channels.value, TvFilter(setOf("en"))).shown.size
        s.tap("Show $n channels"); delay(600); s.seen("English"); s.shot("14_filtered"); s.must(s.gone("Israel"), "no Hebrew channels left")
        c.tvChannels.edit { it.copy(filter = TvFilter(setOf("ko"))) }; s.seen("Show all channels"); s.shot("15_nothing_left"); s.tap("Show all channels"); s.seen("Israel")
    }

    private suspend fun search() {
        toTv(); s.tap("Search channels and shows"); delay(500); s.type("Lighthouse"); delay(2_000); s.shot("16_search")
                // Something later on opens its details, not the channel.
        s.dev.findObjects(By.text("The Lighthouse Keepers")).lastOrNull()?.click(); delay(1_000); s.shot("17_search_detail"); s.log("after a tap on a programme: channel ${c.tv.state.value.channel?.name}"); if (c.tv.state.value.channel == null) s.seen("A made-up programme")
        main { c.tv.stop() }; s.back(); s.back()
    }

    private suspend fun watching() {
        toTv(); s.tap("Israel"); delay(800); s.up(.2f); delay(300); s.tap("Harbor TV"); opens("Harbor TV"); delay(5_500); s.shot("18_watching")
        s.fresh(); s.must(s.find("Pause", 400) == null && s.find("Full screen", 400) == null, "the buttons on the picture fade, and the tag with them")
        s.dev.click(s.w / 2, (s.h * .16f).toInt()); delay(500); s.shot("19_controls"); s.seen("Full screen", 1_500); s.seen("In favorites"); s.seen("Next on"); s.reach("More from Israel")
        val i = c.tv.info.value; s.log("info: $i"); s.must(i?.width != null && i.videoFormat != null && i.audioFormat != null && i.bitrate != null, "stream details are known")
        s.dev.click(s.w / 2, (s.h * .16f).toInt()); delay(400); if (s.find("Channels", 600) == null) s.dev.click(s.w / 2, (s.h * .16f).toInt()); s.tap("Channels"); delay(1_200); s.shot("20_back_in_list"); s.seen("All 6"); s.must(c.tv.state.value.playing, "and the picture goes on in the small bar"); s.seen("Stop watching")
        // CH+ goes through the list it was opened from.
        val order = c.tvChannels.channels.value.filter { it.country == "IL" }.map { it.id }; s.must(c.tv.zapList == order, "CH+ stays in this country")
        s.dev.findObject(By.desc("Stop watching"))?.let { s.dev.click(s.w / 3, it.visibleBounds.centerY()) }; delay(1_500); s.must(s.find("Channel settings", 2_000) != null, "the small bar leads back to the picture")
    }

    private suspend fun options() {
        s.tap("Channel settings"); delay(800); s.shot("21_options"); for (t in listOf("Picture quality", "Sound", "Subtitles", "Link", "Picture size", "Schedule", "Fix country or category")) s.seen(t, 1_500)
        s.tap("Subtitles"); delay(700); s.shot("22_subtitles"); s.tap("English"); s.must(until(5_000) { c.tv.state.value.subtitles.any { it.selected } }, "subtitles on"); delay(800)
        s.tap("Picture quality"); delay(500); s.shot("23_quality"); val low = c.tv.state.value.heights.last(); s.tap("${low}p"); s.must(until(40_000) { shownHeight() == low }, "smallest picture chosen: ${shownHeight()}")
        s.reach("Stream details"); s.tap("Stream details"); delay(800); s.shot("24_details"); s.seen("Press any line"); s.back(); delay(400); s.back()
    }

    private suspend fun bestSound() {
        // Sounds for different pictures are told apart; the same channel listed again on a second server stays one.
        fun marks(second: String) = (com.israeliradio.app.tv.SoundGroups.createPlaylistParser().parse(android.net.Uri.parse("https://tv.example.com/a.m3u8"), """#EXTM3U
#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",NAME="Main",URI="a.m3u8"
#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="b",NAME="Main",URI="b.m3u8"
#EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=640x360,CODECS="avc1.64001f,mp4a.40.2",AUDIO="a"
v1.m3u8
#EXT-X-STREAM-INF:$second,CODECS="avc1.64001f,mp4a.40.2",AUDIO="b"
v2.m3u8
""".byteInputStream()) as androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist).audios.map { it.format.customData }
        marks("BANDWIDTH=2000000,RESOLUTION=960x540").let { s.must(it == listOf("a", "b"), "two sounds are two: $it") }; marks("BANDWIDTH=900000,RESOLUTION=640x360").let { s.must(it.distinct().size == 1, "a spare stays a spare: $it") }
        main { c.tv.play(channel("Sound Garden")) }; opens("Sound Garden Hall")
        suspend fun group() = main { c.tv.player.value?.currentTracks?.groups?.filter { it.type == C.TRACK_TYPE_AUDIO }?.firstNotNullOfOrNull { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it).customData?.toString() } } }
        s.must(until(30_000) { group() == "full" }, "the fuller sound is taken although the thin one comes first: ${group()}"); delay(12_000)
        val log = Diag.stored(); for (l in log.lines().filter { "Sound Garden" in it }.takeLast(8)) s.log("LOG $l"); s.must("sound chosen" in log && "offers 2 pictures" in log, "the log says what was offered and chosen"); s.must(" [sum] TV Sound Garden" in log, "and how it plays")
    }

    private suspend fun fullScreen() {
        main { c.tv.play(channel("Harbor")) }; opens("Harbor TV"); s.front(); if (s.find("Channel settings", 1_500) == null) { toTv(); s.dev.findObject(By.desc("Stop watching"))?.let { s.dev.click(s.w / 3, it.visibleBounds.centerY()) }; delay(1_000) }
        s.dev.setOrientationLeft(); delay(3_500); s.must(s.w > s.h, "on its side"); s.dev.click(s.w / 2, s.h / 3); delay(700); s.shot("25_full")
        val before = c.tv.state.value.channel?.id; s.dev.swipe(s.w / 2, (s.h * .7f).toInt(), s.w / 2, (s.h * .25f).toInt(), 12); delay(1_500); s.must(c.tv.state.value.channel?.id != before, "swiping up changes the channel")
        s.dev.click(s.w / 2, s.h / 3); delay(500); if (s.find("Lock the buttons", 800) == null) s.dev.click(s.w / 2, s.h / 3); s.tap("Channels"); delay(1_200); s.shot("26_full_channels"); s.tap("Close")
        s.dev.setOrientationNatural(); delay(3_000); s.dev.unfreezeRotation(); s.must(s.find("Channel settings", 3_000) != null, "upright again: the watching page"); s.shot("27_upright")
    }

    private suspend fun trouble() {
        main { c.tv.play(channel("North One")) }; opens("North One"); delay(6_000); s.must(c.tv.info.value?.behindSec != null, "time behind live known: ${c.tv.info.value?.behindSec}")
        server.mainBroken = true; s.must(until(120_000) { c.tv.state.value.let { it.source == 1 && it.playing } }, "the main link broke: the backup plays (${c.tv.state.value.source}, ${c.tv.state.value.step})")
        delay(4_000); server.spareBroken = true; val steps = LinkedHashSet<Step?>()
        s.must(until(180_000) { steps += c.tv.state.value.step; c.tv.state.value.gaveUp }, "both broke: it says so (tried $steps)"); s.seen("isn't sending video right now"); s.shot("28_gave_up")
        delay(1_500); s.must(c.tv.info.value?.health == com.israeliradio.app.tv.TvStreamInfo.Health.STOPPED, "stopped is called stopped: ${c.tv.info.value?.health}")
        val n = server.asked; delay(8_000); s.must(server.asked - n < 3, "and it stops asking (${server.asked - n} in 8 s)")
        server.mainBroken = false; server.spareBroken = false; s.tap("Try again"); opens("North One")
        // Paused while it waits for the internet: nothing starts by itself afterwards.
        s.sh("svc wifi disable"); s.sh("svc data disable"); until(60_000) { c.tv.state.value.step == Step.WAIT_FOR_INTERNET }; s.log("without internet: ${c.tv.state.value.step}"); main { c.tv.pause() }
        s.sh("svc wifi enable"); s.sh("svc data enable"); delay(12_000); s.must(!c.tv.state.value.playing && !c.tv.state.value.wantsToPlay, "the internet is back, the pause stays a pause"); until(30_000) { runCatching { java.net.InetAddress.getByName("devstreaming-cdn.apple.com") }.isSuccess }
        main { c.tv.stop() }
    }

    private suspend fun guide() {
        toTv(); s.tap("Guide"); delay(3_000); s.shot("29_guide"); s.seen("Now and next"); s.seen("min left"); s.seen("Show as timeline"); s.tap("Tonight"); delay(1_200); s.shot("30_tonight"); s.tap("Tomorrow"); delay(1_500); s.shot("31_tomorrow"); s.tap("Whole day"); delay(1_000); s.shot("31b_whole_day"); s.back()
        s.tap("Pick a day"); delay(700); s.shot("31c_days"); s.back(); s.tap("Now and next"); delay(800)
        val p = c.tvGuide.nowNext(System.currentTimeMillis())[channel("North One").id]?.first; if (p == null) s.problem("no programme now") else { s.tap(p.title); delay(800); s.shot("33_programme"); s.seen("A made-up programme"); s.back() }
        s.tap("Show as timeline"); delay(1_500); s.shot("32_timeline"); s.seen("Show as list"); s.must(until(3_000) { c.tvChannels.prefs.value.guideTimeline }, "the timeline is remembered"); s.tap("Show as list"); delay(800)
        s.tap("All channels"); delay(600); s.shot("34_guide_filter"); if (java.time.ZoneId.systemDefault().rules.getOffset(java.time.Instant.now()) != java.time.ZoneId.of("Asia/Jerusalem").rules.getOffset(java.time.Instant.now())) s.seen("Israel time")
        s.dev.findObjects(By.textContains("US")).firstOrNull { it.text.endsWith("US") }?.click() ?: s.problem("no chip for the US"); delay(600); s.tap("Show 4 channels"); delay(900); s.seen("Metro Desk 24"); s.must(s.gone("North One"), "the guide shows one country"); s.shot("35_guide_us"); c.tvChannels.edit { it.copy(guideCountry = null) }
        s.tap("Channels")
    }

    private suspend fun updateList() {
        val fav = channel("Harbor").id; toTv(); s.tap("TV settings"); delay(900); s.shot("36_tv_settings"); for (t in listOf("Channel lists", "Arrange channels", "TV guide", "Watching", "Check channels")) s.seen(t, 1_500)
        s.tap("Channel lists"); delay(600); s.reach("Enter a link"); s.tap("Enter a link"); s.type("${server.base}/new.m3u"); s.tap("Read this list")
        s.seen("Replace my list with this one", 15_000); s.shot("37_update_preview"); s.tap("Replace my list with this one"); s.seen("12 channels stay as they are."); s.shot("37_update_chosen"); s.tap("Replace my list"); s.must(until(15_000) { c.tvChannels.channels.value.size == 14 }, "14 channels now (${c.tvChannels.channels.value.size}, ${c.tvChannels.lists.value.size} lists)")
        s.must(c.tvChannels.lists.value.size == 1 && c.tvChannels.prefs.value.favorites == listOf(fav) && channel("Harbor").id == fav && channel("Harbor").number == 14, "the favorite is still the same channel"); delay(800); s.shot("38_lists")
        s.reach("Undo the last change"); s.tap("Undo the last change"); s.must(until(8_000) { c.tvChannels.channels.value.size == 13 }, "undone"); s.back(); s.back()
        // Beside each other, then the first one goes: favorites stay with their own channel.
        val r = c.tvChannels.apply(c.tvChannels.preview(server.list(true), "Second", null), update = false); s.must(!r.updated && c.tvChannels.lists.value.size == 2, "added beside it"); val second = c.tvChannels.lists.value[1].channels.first { it.name.startsWith("Harbor") }.id
        s.must(until(5_000) { c.tvChannels.channels.value.size == 15 }, "each channel once: ${c.tvChannels.channels.value.size}"); s.must(c.tvChannels.find(second)?.id == fav && c.tvChannels.prefs.value.favorites == listOf(fav), "the favorite is one channel"); c.tvChannels.remove(c.tvChannels.lists.value[0].id); delay(1_000)
        s.must(c.tvChannels.find(second)?.number == 14 && c.tvChannels.prefs.value.favorites == listOf(second), "the first list went: the favorite goes on in the second"); c.tvChannels.undo(); delay(500); s.must(c.tvChannels.prefs.value.favorites == listOf(fav), "undone: as it was"); c.tvChannels.remove(c.tvChannels.lists.value[1].id); c.tvChannels.edit { it.copy(favorites = listOf(fav)) }; delay(1_500)
    }

    private suspend fun checkChannels() {
        toTv(); s.tap("TV settings"); s.tap("Check channels"); delay(500); s.shot("39_check"); s.reach("Everything"); s.tap("Everything"); delay(400); s.reach("Check "); s.dev.findObjects(By.textStartsWith("Check ")).lastOrNull { it.text.endsWith("links") }?.click() ?: s.problem("no button to check"); s.must(until(90_000) { c.tvTest.state.value.let { !it.running && it.finishedAt > 0 } }, "the check ends: ${c.tvTest.state.value.done} of ${c.tvTest.state.value.total}"); delay(800); s.shot("40_checked")
        val bad = c.tvChannels.all.value.filter { it.id in c.tvChannels.prefs.value.silent }.map { ch -> ch.name to ch.sources.map { c.tvChannels.links[it]?.why } }; s.log("bad: $bad"); s.must(bad.map { it.first }.toSet() == setOf("Silent Hill Walks", "Members Only"), "exactly the two dead channels; a forwarded link with a broken first version passes"); s.reach("Members Only")
        s.must(c.tvChannels.prefs.value.silent.size == 2, "kept for the filter"); s.back(); s.back(); c.tvChannels.edit { it.copy(filter = TvFilter(answering = true)) }; delay(800); s.tap("Israel"); s.seen("All 5"); s.shot("41_answering"); c.tvChannels.edit { it.copy(filter = TvFilter()) }; s.back()
    }

    private suspend fun settings() {
        toTv(); s.tap("TV settings"); s.tap("Arrange channels"); delay(900); s.shot("42_arrange"); s.back(); s.tap("TV guide"); delay(900); s.shot("43_guides"); s.back(); s.tap("Watching"); delay(700); s.shot("44_watching_settings"); s.reach("Show the TV tab"); s.back(); s.back()
        s.tap("Home"); s.tap("Settings"); delay(1_000); s.shot("45_settings"); s.back()
    }

    private suspend fun handover() {
        main { c.tv.play(channel("Harbor")) }; opens("Harbor TV"); main { controller.setMediaItem(MediaItem.Builder().setMediaId("galgalatz").build()); controller.prepare(); controller.play() }
        s.must(until(8_000) { c.tv.state.value.channel == null }, "the radio starts: TV stops"); s.must(until(25_000) { main { controller.isPlaying } }, "radio plays"); delay(17_000)
        main { c.tv.play(channel("Harbor")) }; s.must(until(6_000) { !main { controller.playWhenReady } }, "TV starts: the radio pauses"); opens("Harbor TV")
        // Sound only, with the phone's own home screen open.
        s.front(); if (s.find("Sound only", 1_500) == null) { s.dev.findObject(By.desc("Stop watching"))?.let { s.dev.click(s.w / 3, it.visibleBounds.centerY()) }; delay(1_500) }; s.tap("Sound only"); delay(1_200); s.shot("46_sound_only"); s.dev.pressHome(); delay(7_000); s.must(c.tv.state.value.soundOnly && c.tv.state.value.playing, "sound goes on in the background")
        s.front(); s.tap("Show picture"); s.must(until(20_000) { c.tv.state.value.picture }, "the picture comes back")
    }

    private suspend fun miniWindow() {
        s.tap("Mini window"); delay(4_000); s.shot("47_mini_window"); s.must(s.sh("dumpsys activity activities").let { "mode=pinned" in it || "PINNED" in it.uppercase() }, "mini window open"); s.must(c.tv.state.value.playing, "and playing"); s.front(); delay(2_000)
        c.tvChannels.edit { it.copy(autoPip = false) }; delay(800); s.dev.pressHome(); s.must(until(12_000) { !c.tv.state.value.playing }, "without it, TV rests in the background"); s.front(); s.must(until(20_000) { c.tv.state.value.playing }, "and goes on when you come back"); main { c.tv.stop() }
    }

    private suspend fun otherTabs() {
        s.front(); s.tap("Home"); delay(2_500); s.seen("On TV now"); s.shot("48_home"); s.must(s.gone("Podcasts"), "no podcasts"); s.tap("My media"); delay(900); s.shot("49_my_media"); for (t in listOf("My files", "Recordings", "Saved songs", "My listening", "Artists you follow")) { s.tap(t); delay(1_000); s.back(); s.seen("My files", 2_000) }
        s.tap("Radio"); delay(1_500); s.shot("50_radio"); s.tap("Guide"); delay(12_000); s.shot("51_radio_guide"); s.tap("Schedule of Galgalatz"); delay(3_000); s.shot("52_station_page"); s.back(); s.tap("Stations")
        s.type("gal"); delay(700); s.must(s.find("Galgalatz", 1_500) != null, "built-in stations are found at once"); delay(4_000); s.shot("53_radio_search"); s.back(); s.back()
    }

    private suspend fun quality() {
        fun st(n: String) = Station("custom:test-$n", "Test $n", streams = listOf("${server.base}/$n-high.mp3"), lowStreams = listOf("${server.base}/$n-low.mp3"))
        val a = st("a"); val b = st("b"); c.registry.remember(a); c.registry.remember(b); c.user.setQuality(Quality.AUTO); for (x in listOf(a, b)) if (!c.user.isFavorite(x.id)) c.user.toggleFavorite(x)
        main { controller.setMediaItem(MediaItem.Builder().setMediaId(a.id).build()); controller.prepare(); controller.play() }; s.must(until(20_000) { main { controller.isPlaying } }, "a station of your own plays"); s.must("/a-high.mp3" in server.paths, "its normal link")
        main { controller.pause() }; delay(800); server.paths.clear(); c.user.setQuality(Quality.DATA_SAVER); delay(1_500); main { controller.play() }; s.must(until(15_000) { "/a-low.mp3" in server.paths }, "changed while paused: it goes on with the small link (${server.paths.toList()})")
        main { val i = (0 until controller.mediaItemCount).first { controller.getMediaItemAt(it).mediaId == b.id }; controller.seekTo(i, C.TIME_UNSET) }; s.must(until(15_000) { "/b-low.mp3" in server.paths } && "/b-high.mp3" !in server.paths, "and so does the next one"); delay(1_000)
        c.user.setQuality(Quality.AUTO); main { controller.pause() }; for (x in listOf(a, b)) c.user.toggleFavorite(x)
    }

    private suspend fun backup() {
        val fav = c.tvChannels.prefs.value.favorites; val b = c.backup.text(false); s.must("secret" !in b && "main.m3u8" !in b && "podcast" !in b && "positions" !in b, "a backup holds no TV links unless asked"); val full = c.backup.text(true); s.must("secret" in full, "and does when asked")
        // Something goes wrong half-way: everything is as before, TV too.
        c.tvChannels.edit { it.copy(favorites = emptyList()) }; delay(400); val home = c.user.homeOrder.value; val before = c.tvChannels.lists.value
        c.backup.failAfterSettings = { error("test") }; s.must(runCatching { c.backup.restore(c.backup.contentsOf(full)) }.isFailure, "a restore that breaks says so"); c.backup.failAfterSettings = null; s.must(c.tvChannels.prefs.value.favorites.isEmpty() && c.tvChannels.lists.value == before && c.user.homeOrder.value == home, "and changes nothing")
        c.backup.restore(c.backup.contentsOf(full)); s.must(c.tvChannels.prefs.value.favorites == fav, "the whole one restores"); delay(500)
    }

    private suspend fun report() {
        // Words planted in every place where something private can be.
        val bad = listOf("secret", "main.m3u8", "bipbop", "MYSONGNAME", "sounds.m3u8", "test-a", "a-high")
        val file = Station("local:content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2FMYSONGNAME.mp3", "MYSONGNAME", streams = listOf("content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2FMYSONGNAME.mp3"), kind = "local")
        c.registry.remember(file); main { controller.setMediaItem(MediaItem.Builder().setMediaId(file.id).build()); controller.prepare(); controller.play() }; delay(4_000)
        val vm = main { com.israeliradio.app.ui.PlayerViewModel(ctx.applicationContext as android.app.Application) }; delay(1_500); val lines = vm.buildReport().readLines()
        for (w in bad) lines.filter { w in it && !it.contains("custom:") }.let { l -> s.must(l.isEmpty(), "\"$w\" isn't in the report ${l.take(2).map { it.take(160) }}") }
        val i = lines.indexOfFirst { it.startsWith("== Channels and stations played") }; s.must(i >= 0, "a table of what was played"); lines.drop(i).takeWhile { it.isNotBlank() }.forEach { s.log("TABLE $it") }; s.must(lines.drop(i).takeWhile { it.isNotBlank() }.any { "radio " in it }, "with the radio in it"); main { controller.stop() }
    }

    private suspend fun huge() {
        val t = System.currentTimeMillis(); c.tvChannels.add(server.huge(5_000), "Huge", null); s.must(until(20_000) { c.tvChannels.channels.value.size > 5_000 }, "5,000 channels in ${System.currentTimeMillis() - t} ms")
        toTv(); s.tap("By country"); delay(500); s.tap("Israel"); s.seen("All 1", 8_000); s.sh("dumpsys gfxinfo com.israeliradio.app reset"); repeat(6) { s.dev.swipe(s.w / 2, (s.h * .8f).toInt(), s.w / 2, (s.h * .2f).toInt(), 6); delay(300) }; s.shot("54_huge")
        s.log(s.sh("dumpsys gfxinfo com.israeliradio.app").lines().filter { "Janky" in it || "percentile" in it || "Total frames" in it }.joinToString(" | ") { it.trim() }); s.back(); c.tvChannels.lists.value.firstOrNull { it.name == "Huge" }?.let { c.tvChannels.remove(it.id) }; delay(1_500)
    }

    private suspend fun looks() {
        main { controller.stop(); controller.clearMediaItems() }
        data class L(val lang: String, val scale: String, val night: Boolean, val small: Boolean = false)
        for (x in listOf(L("he", "1.0", false), L("he", "2.0", true), L("en", "2.0", false), L("en", "1.3", true, small = true))) {
            val n = "60_${x.lang}_${x.scale}_${if (x.night) "dark" else "light"}${if (x.small) "_small" else ""}"; if (x.small) { s.sh("wm size 720x1280"); s.sh("wm density 320") }
            s.sh("settings put system font_scale ${x.scale}"); c.user.setTheme(if (x.night) "DARK" else "LIGHT"); c.user.setLook(if (x.night) "NIGHT" else "DAY"); s.front(); language(x.lang); s.front(); delay(1_500)
            val he = x.lang == "he"; fun t(e: String, h: String) = if (he) h else e
            s.tap(t("Home", "בית")); delay(1_500); s.shot("${n}_home"); s.tap(t("Settings", "הגדרות")); delay(900); s.shot("${n}_settings"); s.reach(t("Player", "נגן")); s.tap(t("Player", "נגן")); delay(900); s.shot("${n}_settings_player"); s.back(); s.back(); s.tap(t("TV", "טלוויזיה")); delay(1_500); s.shot("${n}_tv"); s.reach(t("Israel", "ישראל")); s.tap(t("Israel", "ישראל")); delay(1_500); s.shot("${n}_israel")
            main { c.tv.zapList = emptyList(); c.tv.play(channel("Harbor")) }; delay(7_000); s.dev.findObject(By.desc(t("Stop watching", "הפסקת הצפייה")))?.let { s.dev.click(if (he) s.w * 2 / 3 else s.w / 3, it.visibleBounds.centerY()) }; delay(2_000); s.shot("${n}_watch"); s.reach(t("Channel settings", "הגדרות הערוץ")); s.tap(t("Channel settings", "הגדרות הערוץ")); delay(900); s.shot("${n}_options"); s.back(); s.back(); s.back()
            s.tap(t("Guide", "לוח")); delay(2_500); s.shot("${n}_guide"); s.tap(t("All channels", "כל הערוצים")); delay(700); s.shot("${n}_filter"); s.back(); s.back(); main { c.tv.stop() }; s.tap(t("My media", "המדיה שלי")); delay(900); s.shot("${n}_media"); s.tap(t("Radio", "רדיו")); delay(1_200); s.shot("${n}_radio")
            if (x.small) { s.sh("wm size reset"); s.sh("wm density 420"); delay(2_000) }
        }
        c.user.setTheme("SYSTEM"); c.user.setLook("NIGHT")
    }
}
