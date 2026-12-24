package com.israeliradio.app

import android.content.Context
import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 2.1 on a TV box: a screen of 1920 × 1080 and nothing but the remote's keys. Every page must be reached and left. */
@RunWith(AndroidJUnit4::class)
class Build210BoxTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val s = Screen(ctx, "box")
    private val c get() = ctx.container
    private lateinit var server: TestTv
    private val UP = KeyEvent.KEYCODE_DPAD_UP; private val DOWN = KeyEvent.KEYCODE_DPAD_DOWN; private val LEFT = KeyEvent.KEYCODE_DPAD_LEFT; private val RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT; private val OK = KeyEvent.KEYCODE_DPAD_CENTER; private val BACK = KeyEvent.KEYCODE_BACK

    private suspend fun until(ms: Long, ok: suspend () -> Boolean): Boolean { val t = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < t) { if (ok()) return true; delay(300) }; return false }
    private fun on(what: String, about: String) = s.focused().let { f -> s.must(what in f, "$about: the remote is on \"$what\" (is: \"${f.take(90)}\")") }
    private fun somewhere(about: String) = s.focused().let { f -> s.must(f.isNotBlank(), "$about: the remote is on something (${f.take(90)})") }
    private suspend fun holdOk() { s.sh("input keyevent --longpress 23"); delay(900) }
    /** To a section by the menu. */
    private suspend fun section(name: String) {
        repeat(4) { if (s.focused().let { f -> f in MENU }) return@repeat; s.key(BACK); delay(300) }
        val at = MENU.indexOf(s.focused()); if (at < 0) { s.problem("the menu can't be reached (on \"${s.focused()}\")"); return }
        val to = MENU.indexOf(name); s.key(if (to > at) DOWN else UP, kotlin.math.abs(to - at)); on(name, "menu"); s.key(OK); delay(1_800)
    }

    @Test fun remote() = runBlocking {
        ctx.getSharedPreferences("ui", Context.MODE_PRIVATE).edit().putBoolean("force_tv", true).commit()
        server = TestTv()
        until(60_000) { runCatching { java.net.InetAddress.getByName("devstreaming-cdn.apple.com") }.isSuccess }
        c.user.setAppLanguage("en"); s.ins.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("en")) }
        s.ins.setInTouchMode(false) // (A TV has no touch; the emulator starts out with it.)
        s.noUpdates(ctx); c.tvChannels.awaitLoaded(); c.tvChannels.edit { com.israeliradio.app.tv.TvPrefs() }; c.user.setOpenPlayer(false)
        val scenario = ActivityScenario.launch(MainActivity::class.java); delay(6_000)
        s.log("screen ${s.w}×${s.h}, box=${c.isTvBox}")
        try {
            s.step("first start") { s.shot("01_first"); somewhere("home"); section("TV"); s.shot("02_no_channels"); s.seen("From a link")
                s.must(c.tvChannels.add(server.list(), "Test", null).channels == 4, "channels added"); until(40_000) { c.tvGuide.nowNext(System.currentTimeMillis()).size >= 3 }; delay(1_500) }
            s.step("home") { section("Home"); s.shot("03_home"); somewhere("home"); s.key(DOWN, 2); somewhere("home, down"); s.shot("04_home_down"); s.key(DOWN, 3); s.shot("05_home_end") }
            s.step("channel list") {
                section("TV"); delay(800); on("North One", "list"); s.shot("06_list"); s.key(DOWN); on("Harbor", "list, down"); s.key(OK)
                s.must(until(45_000) { c.tv.state.value.let { it.picture && it.playing } }, "OK plays the channel"); delay(5_500); s.shot("07_watching")
            }
            s.step("watching") {
                s.key(OK); delay(600); on("Channels", "bar"); s.shot("08_bar"); val names = ArrayList<String>(); repeat(12) { names += s.focused(); s.key(RIGHT) }; s.log("bar: $names"); s.must(names.any { "Stream details" in it } && names.any { "Subtitles" in it }, "every button of the bar can be reached")
                s.key(BACK); delay(500); s.must(s.gone("Channels"), "Back hides the bar"); val id = c.tv.state.value.channel?.id
                s.key(UP); delay(1_500); s.must(c.tv.state.value.channel?.id != id, "up changes the channel"); s.shot("09_zap"); s.key(DOWN); delay(1_000); s.must(c.tv.state.value.channel?.id == id, "down changes back")
                s.key(KeyEvent.KEYCODE_2); s.key(KeyEvent.KEYCODE_1); s.shot("10_number"); delay(2_600); s.must(c.tv.state.value.channel?.number == 21, "typing 2 1 opens channel 21 (${c.tv.state.value.channel?.number})")
                s.key(KeyEvent.KEYCODE_7); s.key(KeyEvent.KEYCODE_7); delay(2_300); s.shot("11_no_such"); s.must(c.tv.state.value.channel?.number == 21, "a number that isn't there changes nothing")
                s.key(LEFT); delay(1_200); on("Kite Kids", "list over the picture"); s.shot("12_list_over"); s.key(LEFT); delay(500); s.shot("13_groups"); somewhere("groups"); s.key(BACK); delay(500)
                until(20_000) { c.tv.state.value.playing }
                s.sh("input keyevent 165"); delay(1_500); s.shot("14_info"); s.key(DOWN, 3); somewhere("stream details"); s.shot("15_info_down"); s.key(BACK); delay(400)
                s.sh("input keyevent 172"); delay(2_500); s.shot("16_guide_over"); s.key(RIGHT, 2); s.key(UP); delay(500); s.shot("17_guide_moved"); s.key(BACK); delay(500)
                s.key(OK); delay(500); s.key(RIGHT, 5); s.key(OK); delay(900); s.shot("18_dialog"); somewhere("a choice"); s.key(BACK); delay(500); s.key(BACK); delay(400)
                s.key(BACK); delay(1_500); s.shot("19_left"); s.must(c.tv.state.value.channel != null, "Back leaves the full screen, the picture goes on beside the list"); somewhere("after leaving")
            }
            s.step("hold OK") {
                on("Kite", "list"); holdOk(); s.shot("20_hold"); somewhere("menu of the channel"); s.key(OK); delay(700); s.must(c.tvChannels.prefs.value.favorites.size == 1, "favorite by holding OK"); somewhere("list after its menu")
                holdOk(); s.key(DOWN); s.key(OK); delay(1_200); s.must(c.tvChannels.prefs.value.hidden.size == 1, "hidden by holding OK"); s.shot("21_hidden"); somewhere("list after hiding"); c.tvChannels.showAllHidden()
            }
            s.step("guide") {
                section("Guide"); delay(3_000); s.shot("22_guide"); s.key(DOWN); s.key(RIGHT, 3); delay(600); s.shot("23_guide_right"); s.key(LEFT, 4); delay(400); on("Guide", "left from now is the menu"); s.key(RIGHT); s.key(UP, 4); delay(300); somewhere("above the grid"); s.shot("24_guide_chips")
            }
            s.step("radio") {
                section("Radio"); s.shot("25_radio"); somewhere("radio"); s.key(DOWN, 4); somewhere("radio, down"); s.shot("26_radio_down")
                withContext(Dispatchers.Main) { c.tv.stop() }; section("Home"); delay(800); for (i in 0 until 6) { if ("Galgalatz" in s.focused() || "Kan " in s.focused()) break; s.key(DOWN) }; delay(400); s.log("on: ${s.focused()}"); s.key(OK); delay(9_000); s.shot("27_radio_player"); somewhere("radio player")
                val names = LinkedHashSet<String>(); names += s.focused(); s.key(RIGHT); repeat(5) { names += s.focused(); s.key(RIGHT) }; repeat(3) { s.key(DOWN); names += s.focused() }; s.log("player: $names")
                s.shot("28_radio_player_moved"); s.key(BACK); delay(1_000); somewhere("after the player"); s.shot("29_after_player")
            }
            s.step("library") { section("Library"); s.shot("30_library"); somewhere("library"); s.key(OK); delay(1_000); s.shot("31_saved"); s.key(BACK); delay(600); s.key(DOWN, 5); s.shot("32_library_down"); s.key(OK); delay(5_000); s.shot("33_podcasts"); s.key(DOWN, 2); somewhere("podcasts"); s.key(BACK); delay(500) }
            s.step("search") { section("Search"); s.shot("34_search"); on("Channels, programmes", "search"); s.key(OK); delay(1_200); s.shot("35_typing"); s.sh("input text harbor"); s.key(KeyEvent.KEYCODE_ENTER); delay(4_000); s.shot("36_found"); s.key(DOWN); on("Harbor", "search") }
            s.step("settings") {
                section("Settings"); s.shot("37_settings"); somewhere("settings"); s.key(DOWN, 3); s.shot("38_settings_down"); s.log("on: ${s.focused()}"); s.must(s.gone("Cars"), "no car settings on a TV box")
                var i = 0; while (i++ < 25 && "Channel lists" !in s.focused()) s.key(DOWN); on("Channel lists", "settings"); s.key(OK); delay(1_200); s.shot("39_tv_settings"); s.key(DOWN, 4); somewhere("TV settings"); s.shot("40_tv_settings_down"); s.key(BACK); delay(600); somewhere("back in settings")
            }
            s.step("hebrew") {
                s.ins.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("he")) }; delay(4_000); s.shot("41_he"); somewhere("hebrew")
                withContext(Dispatchers.Main) { c.tv.play(c.tvChannels.channels.value.first()) }; delay(1_000); s.sh("input keyevent 172"); delay(3_000); s.shot("42_he_guide"); s.key(LEFT, 2); delay(500); s.shot("43_he_guide_left")
                s.ins.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("en")) }; delay(4_000)
            }
            s.step("leaving") {
                withContext(Dispatchers.Main) { c.tv.stop() }; section("Home"); repeat(6) { if (s.find("Leave OnAir?", 500) == null) s.key(BACK) }
                s.seen("Leave OnAir?"); on("Stay", "leaving asks first"); s.shot("44_leave"); s.key(OK); delay(500); somewhere("after staying")
                withContext(Dispatchers.Main) { c.tv.play(c.tvChannels.channels.value.first()) }; delay(3_000); s.dev.pressHome(); delay(2_500); s.must(c.tv.state.value.channel == null, "the remote's Home button stops TV")
            }
        } finally {
            withContext(Dispatchers.Main) { c.tv.stop() }; for (l in c.tvChannels.lists.value) c.tvChannels.remove(l.id)
            ctx.getSharedPreferences("ui", Context.MODE_PRIVATE).edit().putBoolean("force_tv", false).commit(); server.close(); runCatching { scenario.close() }
        }
        s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty())
    }
    private companion object { val MENU = listOf("Home", "Radio", "TV", "Guide", "Library", "Search", "Settings") }
}
