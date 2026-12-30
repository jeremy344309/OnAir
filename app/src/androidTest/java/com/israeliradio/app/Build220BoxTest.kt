package com.israeliradio.app

import android.content.Context
import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.israeliradio.app.tv.TvPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 2.2 on a TV box: a screen of 1920 × 1080 and nothing but the remote's keys. Every page must be reached and left. */
@RunWith(AndroidJUnit4::class)
class Build220BoxTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val s = Screen(ctx, "box")
    private val c get() = ctx.container
    private lateinit var server: TestTv
    private val UP = KeyEvent.KEYCODE_DPAD_UP; private val DOWN = KeyEvent.KEYCODE_DPAD_DOWN; private val LEFT = KeyEvent.KEYCODE_DPAD_LEFT; private val RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT; private val OK = KeyEvent.KEYCODE_DPAD_CENTER; private val BACK = KeyEvent.KEYCODE_BACK

    private suspend fun until(ms: Long, ok: suspend () -> Boolean): Boolean { val t = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < t) { if (ok()) return true; delay(300) }; return false }
    private fun on(what: String, about: String) = s.focused().let { f -> s.must(what in f, "$about: the remote is on \"$what\" (is: \"${f.take(90)}\")") }
    private fun somewhere(about: String) = s.focused().let { f -> s.must(f.isNotBlank(), "$about: the remote is on something (${f.take(90)})") }
    private suspend fun holdOk() { s.sh("input keyevent --longpress 23"); delay(900) }
    private suspend fun playing(name: String, ms: Long = 45_000) = s.must(until(ms) { c.tv.state.value.let { it.picture && it.playing && it.channel?.name?.startsWith(name) == true } }, "$name plays (${c.tv.state.value.let { "${it.channel?.name} ${it.videoWidth}x${it.videoHeight} step=${it.step}" }})")
    /** Presses [key] until the remote is on [what]. */
    private suspend fun to(what: String, key: Int, most: Int = 14): Boolean { var i = 0; while (what !in s.focused() && i++ < most) s.key(key); return s.focused().let { f -> s.must(what in f, "reached \"$what\" (is: \"${f.take(90)}\")") } }
    /** To a section by the menu. */
    private suspend fun section(name: String) {
        for (i in 0 until 5) { if (s.focused() in MENU) break; s.key(BACK); delay(300) }
        val at = MENU.indexOf(s.focused()); if (at < 0) { s.problem("the menu can't be reached (on \"${s.focused()}\")"); return }
        val to = MENU.indexOf(name); if (to != at) s.key(if (to > at) DOWN else UP, kotlin.math.abs(to - at)); on(name, "menu"); s.key(OK); delay(1_800)
    }

    @Test fun remote() = runBlocking {
        ctx.getSharedPreferences("ui", Context.MODE_PRIVATE).edit().putBoolean("force_tv", true).commit()
        server = TestTv(s.ins.context.assets.open("audio/one.mp3").use { it.readBytes() })
        until(60_000) { runCatching { java.net.InetAddress.getByName("devstreaming-cdn.apple.com") }.isSuccess }
        s.sh("input keyevent 224"); s.sh("wm dismiss-keyguard")
        c.user.setAppLanguage("en"); s.ins.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("en")) }
        s.ins.setInTouchMode(false) // (A TV has no touch; the emulator starts out with it.)
        s.noUpdates(ctx); c.tvChannels.awaitLoaded(); for (l in c.tvChannels.lists.value) c.tvChannels.remove(l.id); c.tvChannels.edit { TvPrefs(guideOnMobile = true, keepLists = false) }; c.user.setOpenPlayer(false); c.tvThumbs.anyNetwork = true; c.user.setPeoplePhotos(true); c.user.setSwitch("lyrics_lookup", false); c.user.setSongIdMode(com.israeliradio.app.songid.SongIdMode.OFF)
        // The radio: an invented station and invented people (their faces are drawn); nobody is looked for on the internet.
        val harbor = com.israeliradio.app.data.Station("custom:harbor", "Harbor FM", streams = listOf("${server.base}/harbor.mp3"))
        listOf("Noa Arbel", "Lior Katz", "Dan Peretz", "Yael Stern").forEachIndexed { i, n -> for (k in listOf(com.israeliradio.app.songinfo.normalizeName(n), "host:" + com.israeliradio.app.songinfo.normalizeName(n))) c.people.cachePut(k, com.israeliradio.app.songinfo.PersonInfo(query = k, found = true, qid = "Q$i", nameEn = n, imageUrl = "${server.base}/face/$i", born = "19${60 + i}-05-01", checkedAt = System.currentTimeMillis(), deezerTried = true)) }
        for (id in c.user.state.value.favorites.map { it.id }) c.user.removeFavorite(id); c.registry.remember(harbor); c.user.toggleFavorite(harbor)
        val scenario = ActivityScenario.launch(MainActivity::class.java); delay(6_000)
        s.log("screen ${s.w}×${s.h}, box=${c.isTvBox}, Android ${android.os.Build.VERSION.RELEASE}")
        try {
            s.step("first start") {
                s.shot("01_first"); somewhere("home"); section("TV"); s.shot("02_no_channels"); s.seen("Enter a link"); s.must(s.gone("Guide"), "no guide in the menu any more")
                // The list goes in with the remote and the on-screen keyboard's text.
                to("Enter a link", RIGHT, 3); s.key(OK); delay(1_200); s.sh("input text ${server.base}/list.m3u"); delay(500); s.shot("03_typing"); s.key(KeyEvent.KEYCODE_ENTER); delay(1_000)
                if (s.find("What this list holds", 6_000) == null) { s.log("typing by remote: on \"${s.focused()}\""); for (k in listOf(BACK, DOWN, RIGHT, RIGHT)) { if (s.focused() == "Read this list") break; s.key(k) }; if (s.focused() == "Read this list") s.key(OK) }
                if (s.seen("What this list holds", 10_000)) { s.shot("04_preview"); for (i in 0 until 6) { if (s.focused() == "Add this list") break; s.key(if (i % 2 == 0) DOWN else RIGHT) }; on("Add this list", "preview"); s.key(OK) }
                if (!until(10_000) { c.tvChannels.channels.value.size == 13 }) { s.problem("the list didn't go in with the remote (${c.tvChannels.channels.value.size})"); s.key(BACK, 2); c.tvChannels.add(server.list(), "Test", null) }
                until(40_000) { c.tvGuide.nowNext(System.currentTimeMillis()).size >= 6 }; delay(1_500)
            }
            s.step("countries, categories, channels") {
                section("TV"); delay(1_200); on("All countries", "first column"); s.shot("05a_all"); s.key(DOWN); delay(600); on("Israel", "a country"); s.shot("05_columns"); s.key(DOWN); delay(600); on("United States", "the next one"); s.shot("06_us"); s.key(RIGHT); delay(500); on("All", "the middle column"); s.key(DOWN); delay(500); s.shot("07_us_category"); somewhere("a category")
                s.key(RIGHT); delay(500); somewhere("a channel"); s.log("channel: ${s.focused()}"); s.key(LEFT, 2); s.key(UP); delay(400); on("Israel", "back in the first column"); s.key(OK); delay(500); on("North One", "OK goes to its channels")
                until(90_000) { c.tvThumbs.pictures.value.size >= 2 }; delay(800); s.shot("08_pictures"); s.key(DOWN); on("Harbor", "list, down"); s.key(OK); playing("Harbor TV"); delay(5_500); s.shot("09_watching")
                s.must(c.tv.zapList.size == 6, "CH+ stays in this list (${c.tv.zapList.size})")
            }
            s.step("watching") {
                s.key(OK); delay(600); on("Channels", "bar"); s.shot("10_bar"); s.must(s.dev.hasObject(androidx.test.uiautomator.By.textContains("min left")), "the bar says how much is left"); val names = ArrayList<String>(); repeat(12) { names += s.focused(); s.key(RIGHT) }; s.log("bar: $names"); s.must(names.any { "More" in it } && names.any { "Guide" in it } && names.any { "Last watched" in it }, "every button of the bar can be reached"); s.key(LEFT, 12); to("More", RIGHT, 9); s.key(OK); delay(900); s.shot("10b_more"); somewhere("More"); s.key(DOWN, 4); somewhere("More, down"); s.key(BACK); delay(500)
                s.key(BACK); delay(500); s.must(s.gone("Channels"), "Back hides the bar"); val id = c.tv.state.value.channel?.id
                s.key(UP); delay(1_500); s.must(c.tv.state.value.channel?.id != id, "up changes the channel"); s.shot("11_zap"); s.key(DOWN); delay(1_000); s.must(c.tv.state.value.channel?.id == id, "down changes back")
                s.key(KeyEvent.KEYCODE_2); s.key(KeyEvent.KEYCODE_1); s.shot("12_number"); delay(2_600); s.must(c.tv.state.value.channel?.number == 21, "typing 2 1 opens channel 21 (${c.tv.state.value.channel?.number})")
                s.key(KeyEvent.KEYCODE_7); s.key(KeyEvent.KEYCODE_7); delay(2_300); s.shot("13_no_such"); s.must(c.tv.state.value.channel?.number == 21, "a number that isn't there changes nothing")
                s.key(LEFT); delay(1_300); on("Kite Kids", "list over the picture"); s.shot("14_list_over"); s.key(LEFT); delay(500); somewhere("categories over the picture"); s.key(LEFT); delay(500); on("Israel", "countries over the picture"); s.shot("15_countries_over"); s.key(BACK); delay(600); s.must(s.gone("Country"), "Back closes the list")
                until(20_000) { c.tv.state.value.playing }
                s.sh("input keyevent 165"); delay(1_500); s.shot("16_info"); s.key(DOWN, 3); somewhere("stream details"); s.shot("17_info_down"); s.key(BACK); delay(400)
                s.key(OK); delay(500); s.key(RIGHT, 2); on("Guide", "bar"); s.key(OK); delay(2_500); s.shot("18_guide_over"); s.key(RIGHT, 2); s.key(UP); delay(500); s.shot("19_guide_moved"); s.must(c.tv.state.value.channel?.number == 21, "the arrows move in the guide, not between channels"); s.key(BACK); delay(500)
                s.key(OK); delay(500); s.key(LEFT, 9); to("More", RIGHT, 9); s.key(OK); delay(900); s.key(OK); delay(900); s.shot("20_dialog"); somewhere("a choice"); s.key(BACK); delay(500); s.key(BACK); delay(500); s.key(BACK); delay(400)
                s.key(BACK); delay(1_800); s.shot("21_left"); s.must(c.tv.state.value.channel != null, "Back leaves the full screen, the picture goes on in the menu"); on("Kite Kids", "Back leads to the channel you watched")
            }
            s.step("hold OK") {
                holdOk(); s.shot("22_hold"); on("Add to favorites", "menu of the channel"); s.key(OK); delay(900); s.must(c.tvChannels.prefs.value.favorites.size == 1, "favorite by holding OK"); on("Kite Kids", "back in the list")
                holdOk(); to("Edit channel", DOWN, 5); s.key(OK); delay(700); s.shot("23_edit"); to("Fix country or category", DOWN, 5); s.key(OK); delay(900); s.shot("23_place"); somewhere("its country and category"); s.key(BACK); delay(500); s.key(BACK); delay(500); s.key(BACK); delay(700)
                on("Kite Kids", "after closing it"); holdOk(); to("Edit channel", DOWN, 5); s.key(OK); delay(700); to("Hide", DOWN, 9); s.key(OK); delay(1_200); s.must(c.tvChannels.prefs.value.hidden.size == 1, "hidden by holding OK"); s.shot("24_hidden"); somewhere("list after hiding"); c.tvChannels.showAllHidden(); delay(500)
            }
            s.step("chips") {
                s.key(UP, 8); delay(300); s.log("top: ${s.focused()}"); for (i in 0 until 6) { if (s.focused() == "By category") break; s.key(if (i < 3) RIGHT else LEFT) }; if (s.focused() != "By category") s.log("chips not above the list: ${s.focused()}")
                to("By category", RIGHT, 5); s.key(OK); delay(1_200); s.shot("25_by_category"); somewhere("by category"); s.key(UP, 9); to("Favorites", LEFT, 5); s.key(OK); delay(1_200); s.shot("26_favorites"); on("Kite Kids", "favorites")
                s.key(UP, 2); to("Filter channels", RIGHT, 6); s.key(OK); delay(1_000); s.shot("27_filter"); somewhere("the filter"); s.key(DOWN, 2); s.key(BACK); delay(700); somewhere("after the filter")
            }
            s.step("guide") {
                section("TV"); s.key(UP, 9); to("Guide", RIGHT, 5); s.key(OK); delay(3_000); s.shot("28_guide"); s.key(DOWN); s.key(RIGHT, 3); delay(600); s.shot("29_guide_right"); s.key(LEFT, 5); delay(400); s.must(s.focused() in MENU, "left from now is the menu (${s.focused()})"); s.key(RIGHT); s.key(UP, 14); delay(300); somewhere("above the grid"); s.shot("30_guide_chips")
            }
            s.step("radio") {
                section("Radio"); s.shot("31_radio"); somewhere("radio"); s.key(DOWN, 4); somewhere("radio, down"); s.shot("32_radio_down")
                section("Home"); delay(1_000); s.shot("33_home_watching"); withContext(Dispatchers.Main) { c.tv.stop() }; delay(800); for (i in 0 until 6) { if ("Harbor FM" in s.focused()) break; s.key(DOWN) }; delay(400); s.log("on: ${s.focused()}"); s.shot("34_home_down"); on("Harbor FM", "radio on Home"); s.key(OK); delay(4_000)
                fun p(n: String) = com.israeliradio.app.songinfo.Person(n)
                val song = com.israeliradio.app.songinfo.SongInfo("Noa Arbel", "Paper Boats", year = 2019, album = "Small Harbor", artworkUrl = "${server.base}/face/4", lyricists = listOf(p("Lior Katz")), composers = listOf(p("Dan Peretz")), complete = true)
                withContext(Dispatchers.Main) { c.nowPlaying.value = com.israeliradio.app.playback.NowPlaying("custom:harbor", program = "Morning on the Pier", host = "Yael Stern", song = song) }; delay(6_000); s.shot("35_radio_player"); somewhere("radio player")
                val names = LinkedHashSet<String>(); names += s.focused(); s.key(RIGHT); repeat(5) { names += s.focused(); s.key(RIGHT) }; repeat(3) { s.key(DOWN); names += s.focused() }; s.log("player: $names")
                s.key(BACK); delay(1_000); somewhere("after the player"); s.shot("36_after_player")
            }
            s.step("my media") { section("My media"); s.shot("37_media"); somewhere("my media"); s.key(OK); delay(1_200); s.shot("38_first"); s.key(BACK); delay(600); s.key(DOWN, 3); somewhere("my media, down"); s.must(s.gone("Podcasts"), "no podcasts") }
            s.step("search") {
                section("Search"); s.key(DOWN); on("Channels, shows and stations", "search"); s.key(OK); delay(1_200); s.sh("input text harbor"); s.key(KeyEvent.KEYCODE_ENTER); delay(4_000); s.shot("39_found"); s.key(DOWN); on("Harbor", "search")
            }
            s.step("settings") {
                section("Settings"); s.shot("40_settings"); somewhere("settings"); s.must(s.gone("Cars"), "no car settings on a TV box")
                s.key(OK); delay(900); s.shot("40b_player"); somewhere("player settings"); s.key(BACK); delay(600); var i = 0; while (i++ < 9 && "Channel lists, guide" !in s.focused()) s.key(DOWN); on("Channel lists, guide", "settings"); s.key(OK); delay(1_200); s.shot("41_tv_settings"); somewhere("TV settings")
                for (p in listOf("Channel lists", "Arrange channels", "TV guide", "Watching", "Check channels")) { s.key(UP, 5); to(p, DOWN, 6); s.key(OK); delay(1_200); s.shot("42_" + p.replace(' ', '_')); somewhere(p); s.key(DOWN, 4); somewhere("$p, down"); if (p != "Arrange channels") { s.key(DOWN, 6); val at = s.focused(); s.key(DOWN); s.must(at.isNotBlank() && s.focused() == at && s.inPage(), "$p: down stays at the end of the page ($at)") }; s.key(BACK); delay(700); on(p, "back from $p") }
                s.key(BACK); delay(600); somewhere("back in settings")
            }
            s.step("hebrew") {
                s.ins.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("he")) }; delay(4_000); s.shot("43_he"); somewhere("hebrew")
                c.tvChannels.edit { it }; for (i in 0 until 5) { if (s.focused() in HE_MENU) break; s.key(BACK); delay(300) }; HE_MENU.indexOf(s.focused()).let { at -> if (at >= 0) s.key(if (at > 2) UP else DOWN, kotlin.math.abs(at - 2)) }; s.key(OK); delay(1_800); s.key(UP, 9); for (k in 0 until 6) { if (s.focused() == "לוח") break; s.key(LEFT) }; s.key(OK); delay(3_000); s.shot("44_he_guide"); s.key(LEFT, 2); delay(500); s.shot("45_he_guide_left"); s.key(UP, 14); for (k in 0 until 6) { if ("מדינה" in s.focused()) break; s.key(RIGHT) }; s.log("he chips: ${s.focused()}"); s.key(OK); delay(1_500); s.shot("46_he_columns")
                withContext(Dispatchers.Main) { c.tv.play(c.tvChannels.channels.value.first()) }; delay(1_000)
                s.ins.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("en")) }; delay(4_000)
            }
            s.step("leaving") {
                withContext(Dispatchers.Main) { c.tv.stop() }; section("Home"); repeat(6) { if (s.find("Leave OnAir?", 500) == null) s.key(BACK) }
                s.seen("Leave OnAir?"); on("Stay", "leaving asks first"); s.shot("47_leave"); s.key(OK); delay(500); somewhere("after staying")
                withContext(Dispatchers.Main) { c.tv.play(c.tvChannels.channels.value.first()) }; delay(3_000); s.dev.pressHome(); delay(2_500); s.must(c.tv.state.value.channel == null, "the remote's Home button stops TV")
            }
        } finally {
            s.step("putting things back") {
                c.user.resetFavorites(); c.user.setSwitch("lyrics_lookup", true); c.user.setSongIdMode(com.israeliradio.app.songid.SongIdMode.AUTO)
                withContext(Dispatchers.Main) { c.tv.stop() }; for (l in c.tvChannels.lists.value) c.tvChannels.remove(l.id); s.must(c.tvChannels.lists.value.isEmpty(), "lists removed")
                ctx.getSharedPreferences("ui", Context.MODE_PRIVATE).edit().putBoolean("force_tv", false).commit(); server.close(); scenario.close()
            }
        }
        s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty())
    }
    private companion object { val HE_MENU = listOf("בית", "רדיו", "טלוויזיה", "המדיה שלי", "חיפוש", "הגדרות"); val MENU = listOf("Home", "Radio", "TV", "My media", "Search", "Settings") }
}
