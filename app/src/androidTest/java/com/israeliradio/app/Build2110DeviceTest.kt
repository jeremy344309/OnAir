package com.israeliradio.app

import android.content.Context
import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.israeliradio.app.data.Updates
import com.israeliradio.app.tv.TvFilter
import com.israeliradio.app.tv.TvPrefs
import com.israeliradio.app.web.WebPlayer
import com.israeliradio.app.web.WebShow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 2.11: five places for settings, one search, one channel menu, web channels among the others, what's new. Every name and every page is made up. */
@RunWith(AndroidJUnit4::class)
class Build2110DeviceTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>(); private val c get() = ctx.container; private val s = Screen(ctx, "b211"); private lateinit var server: TestTv
    private suspend fun <T> main(f: () -> T): T = withContext(Dispatchers.Main) { f() }
    private suspend fun until(ms: Long, ok: suspend () -> Boolean): Boolean { val t = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < t) { if (ok()) return true; delay(250) }; return false }
    private fun channel(n: String) = c.tvChannels.channels.value.first { it.name.startsWith(n) }
    private val st get() = c.tv.state.value
    private suspend fun language(tag: String) { c.user.setAppLanguage(tag); s.ins.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags(tag)) }; delay(3_500) }

    /** A page with a drawn film of its own: nothing is fetched, and the picture really moves. */
    private fun film(title: String, more: String = "", start: Boolean = true) = """<!doctype html><meta name=viewport content='width=device-width,initial-scale=1'><style>body{margin:0;background:#8a2040;color:#fff;font:16px sans-serif}</style>
        <h1>$title</h1><p>Text of the page</p><canvas id=c width=640 height=360 style='display:none'></canvas>$more<video id=v playsinline muted controls style='width:80vw'></video><p>More text</p>
        <script>const x=c.getContext('2d');let n=0;setInterval(()=>{n++;x.fillStyle='hsl('+(n*3%360)+',70%,45%)';x.fillRect(0,0,640,360);x.fillStyle='#fff';x.font='60px sans-serif';x.fillText('${title.uppercase()} '+n,40,200)},50);
        function go(){v.srcObject=c.captureStream(20);v.play()}${if (start) "setTimeout(go,900)" else ""}</script>"""
    private fun pages(u: String): WebPlayer.Companion.Answer? = when (u.substringBefore('?')) {
        "https://watch.example.org/pier" -> WebPlayer.Companion.Answer(film("Pier").toByteArray())
        "https://watch.example.org/framed" -> WebPlayer.Companion.Answer("<!doctype html><body style='background:#204080;color:#fff'><h1>Around it</h1><iframe allow='autoplay;fullscreen' allowfullscreen style='width:90vw;height:52vw;border:0' src='https://player.example.net/room'></iframe>".toByteArray())
        "https://player.example.net/room" -> WebPlayer.Companion.Answer(film("Inside").toByteArray())
        // Nothing to recognise: the page is shown as it is, until its own button is pressed.
        "https://watch.example.org/press" -> WebPlayer.Companion.Answer(film("Press", "<button id=b autofocus style='font-size:40px;padding:30px' onclick='go()'>START HERE</button><br>", start = false).toByteArray())
        "https://watch.example.org/gone" -> WebPlayer.Companion.Answer("no".toByteArray(), "text/html", 404)
        else -> null
    }
    private fun list() = """
        #EXTM3U
        #EXTINF:-1 group-title="Israel - News" onair="web",Pier Cam
        https://watch.example.org/pier
        #EXTINF:-1 group-title="Israel - General" onair="web",Framed Hall
        https://watch.example.org/framed
        #EXTINF:-1 group-title="Israel - General" onair="web",Press Room
        https://watch.example.org/press
        #EXTINF:-1 group-title="Israel - News" onair="web",Lost Page
        https://watch.example.org/gone
        #EXTINF:-1 group-title="Israel - News" onair="web",Lost Page
        https://watch.example.org/pier?2
        #EXTINF:-1 group-title="Israel - Kids",Moss Kids
        ${server.base}/main.m3u8?a
        #EXTINF:-1 group-title="Israel - Kids",MOSS KIDS FHD
        ${server.base}/main.m3u8?b
        #EXTINF:-1 group-title="Israel - Kids",Moss Kids (backup)
        ${server.base}/spare.m3u8?c
        #EXTINF:-1,Without an address
    """.trimIndent()

    private suspend fun ready() {
        server = TestTv(); s.noUpdates(ctx); WebPlayer.testPages = { u -> pages(u) }; val tv = c.tvChannels; tv.awaitLoaded(); for (l in tv.lists.value) tv.remove(l.id)
        tv.edit { TvPrefs(guideOnMobile = true, keepLists = true) }; c.user.setSwitch("tab_tv", true); c.user.setAppLanguage("en")
        val p = tv.preview(list(), "Harbor lists", null); s.must(p.repeated == 2 && p.badLines == listOf(18), "the preview says what repeats and which line is empty (${p.repeated}, ${p.badLines})")
        tv.add(server.list(), "Test", null); tv.add(list(), "Harbor lists", null); s.must(until(10_000) { tv.channels.value.any { it.name.startsWith("Moss") } }, "lists are there")
        s.must(channel("Moss Kids").sources.size == 3 && tv.channels.value.count { it.name.startsWith("Moss") } == 1, "one channel with three links: ${tv.channels.value.filter { it.name.startsWith("Moss") }.map { it.name to it.sources.size }}")
        s.must(tv.opens(channel("Moss Kids")) == 1, "the Full HD one opens first (${tv.opens(channel("Moss Kids"))})")
    }
    private suspend fun done() { WebPlayer.testPages = null; main { c.tv.stop() }; for (l in c.tvChannels.lists.value) c.tvChannels.remove(l.id); c.tvChannels.edit { TvPrefs() }; c.user.setSwitch("tab_tv", true); server.close(); s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty()) }
    private suspend fun shown(n: String, ms: Long = 45_000): Boolean { val t = System.currentTimeMillis(); return s.must(until(ms) { st.channel?.name?.startsWith(n) == true && st.playing && st.web?.width?.let { it > 0 } == true }, "$n shows its picture after ${(System.currentTimeMillis() - t) / 100 / 10.0} s: ${st.web}") }

    /** From wherever the step before it ended: the app's first page. */
    private suspend fun home(word: String = "Home") { s.front(); c.user.setSwitch("tab_tv", true); for (i in 0 until 6) { val o = s.find(word, 900); if (o != null) { runCatching { o.click() }; break }; s.back(); s.front() }; delay(900) }
    private suspend fun step(name: String, f: suspend () -> Unit) = s.step(name) { home(); f() }

    @Test fun phone() = runBlocking {
        ready(); val scenario = ActivityScenario.launch(MainActivity::class.java); delay(4_000)
        try {
            language("en"); s.front()
            s.step("home") { s.shot("01_home"); if (s.find("Settings are now in five places", 800) != null) { s.log("the card is there"); s.tap("Got it") } }
            s.step("settings") {
                s.tap("Settings"); delay(900); s.shot("02_settings"); for (t in listOf("Player and sound", "TV", "Look and Home", "Car", "Backup and help")) s.seen(t, 1_500)
                s.reach("What changed in each version"); s.shot("03_whats_new"); s.seen("What's new in"); s.tap("What changed in each version"); delay(900); s.shot("04_versions"); s.back()
                for (p in listOf("Player and sound", "Look and Home", "Backup and help")) { for (i in 0 until 4) if (s.find(p, 500) == null) s.dev.swipe(s.w / 2, s.h / 3, s.w / 2, s.h * 3 / 4, 20); s.tap(p); delay(900); s.shot("05_" + p.replace(' ', '_')); s.up(); s.shot("05_" + p.replace(' ', '_') + "_2"); s.back() }
                s.tap("Look and Home"); s.reach("Moving background"); s.tap("Moving background"); delay(600); s.shot("06_background"); s.seen("Follows the mood"); s.back(); s.back()
            }
            step("TV inside the settings") {
                s.tap("Settings"); delay(700)
                s.tap("Channel lists, guide"); delay(900); s.shot("07_tv_settings"); s.tap("Channel lists"); delay(700); s.shot("08_lists"); s.reach("Show these channels"); s.tap("Show these channels"); delay(800); s.shot("09_several"); s.seen("Moss Kids"); s.back(); s.back(); s.back(); s.seen("Player and sound")
                s.tap("Search settings"); s.type("thumb"); delay(600); s.shot("10_search_settings"); s.tap("Small live pictures in the lists"); delay(800); s.shot("11_found"); s.back(); s.must(s.find("Search settings", 2_000) != null, "back leads to the search"); s.back()
                c.user.setSwitch("tab_tv", false); delay(1_200); s.seen("Channel lists, guide"); s.tap("Channel lists, guide"); delay(700); s.shot("12_tv_off"); s.seen("TV is hidden from the tabs"); s.tap("Show the TV tab"); s.must(until(3_000) { c.user.tvTab.value }, "and it is back"); s.back(); s.back()
            }
            step("TV") {
                s.tap("TV"); delay(1_500); s.shot("13_tv"); s.must(until(5_000) { s.fresh(); s.dev.findObject(androidx.test.uiautomator.By.desc("TV settings")) != null }, "the gear"); s.reach("Israel"); s.tap("Israel"); delay(1_200); s.shot("14_israel"); s.must(s.dev.findObject(androidx.test.uiautomator.By.desc("TV settings")) == null, "no gear inside a country")
                s.reach("Moss Kids"); s.hold("Moss Kids"); delay(700); s.shot("15_menu"); s.seen("Add to favorites"); s.must(s.gone("Close"), "no Close"); s.tap("Edit channel"); delay(700); s.shot("16_edit"); s.seen("Fix country or category"); s.seen("Hide"); s.back(); delay(400); s.back(); delay(400); s.back()
                c.tvChannels.edit { it.copy(filter = TvFilter(web = true)) }; delay(1_000); s.shot("17_only_web"); s.dev.findObject(androidx.test.uiautomator.By.textContains("Web page"))?.click(); delay(900); s.up(); s.up(); s.shot("18_filter_end"); s.back(); c.tvChannels.edit { it.copy(filter = TvFilter()) }; delay(600)
            }
            step("a web channel") {
                main { c.tv.play(channel("Pier")) }; shown("Pier"); s.front(); s.dev.findObject(androidx.test.uiautomator.By.desc("Stop watching"))?.let { s.dev.click(s.w / 3, it.visibleBounds.centerY()) }; delay(1_800); s.shot("20_web"); s.must(s.gone("Sound only"), "no sound only for a page")
                s.tap("More"); delay(800); s.shot("21_web_menu"); delay(2_500); s.shot("21b_web_menu"); delay(4_000); s.shot("21c_web_menu"); s.tap("Stream details"); delay(3_500); s.shot("22_web_details"); s.seen("Kind of link"); s.back(); delay(500)
                s.tap("Page as it is"); delay(2_000); s.shot("23_as_it_is"); s.must(st.web?.original == true, "the page itself"); s.tap("Only the picture"); s.must(until(4_000) { st.web?.original == false && st.playing }, "and the picture again"); delay(1_200); s.shot("24_picture_again")
                s.dev.setOrientationLeft(); delay(3_500); s.shot("25_full"); s.must(st.playing, "on its side it goes on: ${st.web}"); s.dev.setOrientationNatural(); delay(2_500); s.dev.unfreezeRotation()
                s.back(); delay(1_200); s.shot("26_small_bar"); s.must(st.playing, "in the small bar it goes on")
            }
            step("a player in a frame") { main { c.tv.play(channel("Framed")) }
                for (i in 0 until 8) { delay(2_500); if (st.web?.width?.let { it > 0 } == true) break; var r: String? = null; main { c.tv.web.player.pane.value?.ask("JSON.stringify([window.__oaWeb&&window.__oaWeb(),innerWidth,innerHeight,document.readyState].concat(Array.from(document.querySelectorAll('iframe')).map(f=>{const b=f.getBoundingClientRect(),c=getComputedStyle(f);return [b.left,b.top,b.width,b.height,c.position,c.visibility,f.clientWidth,f.clientHeight]})))") { r = it } }; until(3_000) { r != null }; s.log("${st.web?.step} $r") }
                shown("Framed"); s.dev.findObject(androidx.test.uiautomator.By.desc("Stop watching"))?.let { s.dev.click(s.w / 3, it.visibleBounds.centerY()) }; delay(1_800); s.shot("27_framed") }
            step("a page that waits for its button") {
                main { c.tv.play(channel("Press")) }; s.must(until(90_000) { st.web?.original == true }, "shown as it is, by itself: ${st.web}"); s.front(); if (s.find("More", 800) == null) s.dev.findObject(androidx.test.uiautomator.By.desc("Stop watching"))?.let { s.dev.click(s.w / 3, it.visibleBounds.centerY()) }; delay(1_800); s.shot("28_press")
                s.dev.click(s.w / 5, (s.w * 9 / 16 * .62f).toInt() + 90); s.log("pressed: ${st.web}"); if (!until(8_000) { st.web?.original == false && st.web?.width?.let { it > 0 } == true }) s.log("not started by that press: ${st.web}"); delay(800); s.shot("29_pressed")
            }
            s.step("the first page is gone: the next link") { main { c.tv.play(channel("Lost")) }; s.must(until(60_000) { st.playing && st.source == 1 }, "its other link: ${st.source}, ${st.web}"); s.shot("30_backup"); main { c.tv.stop() } }
            step("one search") {
                delay(800); s.front(); s.tap("Radio"); delay(1_200); s.shot("31_radio"); s.tap("Search stations by name"); delay(900); s.type("moss"); delay(3_000); s.shot("32_everything"); s.reach("Moss Kids"); s.seen("Moss Kids"); s.tap("On TV now"); delay(1_500); s.shot("33_on_tv"); s.tap("Song on air"); delay(1_500); s.shot("34_song"); s.tap("Everything"); delay(600); s.type("israel"); delay(2_500); s.shot("35_countries"); s.back(); if (s.find("Countries", 800) == null) s.back(); s.seen("Countries")
                s.tap("TV"); delay(900); s.tap("Search"); delay(800); s.type("pier"); delay(1_500); s.shot("36_from_tv"); s.tap("Pier Cam"); shown("Pier"); s.back(); delay(1_500); s.shot("37_back_in_search"); s.must(s.find("Everything", 2_000) != null, "back from watching: the search again"); main { c.tv.stop() }; s.back(); s.back()
            }
            step("a newer version") {
                val notes = "# 9.1.0 2027-02-02\n- The first new thing, said in a sentence of ordinary length.\n- Another one.\n# 9.0.0 2027-01-15\n- Something from the version before it."
                main { c.updates.pretend(Updates.State.Available(Updates.Release("9.1.0", 990, "https://example.org/x.apk", 1, notes))) }; delay(1_500); s.shot("40_update"); s.seen("The first new thing"); s.seen("Update now"); s.tap("Later"); delay(700); s.must(s.find("Update now", 600) == null, "later: quiet"); s.tap("Home"); delay(900); s.shot("41_home_card"); main { c.updates.pretend(Updates.State.Idle) }
            }
            s.step("Hebrew") {
                language("he"); s.front(); delay(1_000); s.tap("הגדרות"); delay(900); s.shot("50_he_settings"); s.up(); s.shot("51_he_whats_new"); s.dev.swipe(s.w / 2, s.h / 3, s.w / 2, s.h * 3 / 4, 20); s.tap("נגן וצליל"); delay(700); s.shot("52_he_player"); s.back(); s.back(); s.tap("טלוויזיה"); delay(1_200); s.shot("53_he_tv")
                main { c.tv.play(channel("Pier")) }; shown("Pier"); s.dev.findObject(androidx.test.uiautomator.By.desc("הפסקת הצפייה"))?.let { s.dev.click(s.w * 2 / 3, it.visibleBounds.centerY()) }; delay(1_800); s.shot("54_he_web"); s.tap("עוד"); delay(800); s.shot("55_he_menu"); s.tap("עריכת הערוץ"); delay(700); s.shot("56_he_edit"); s.back(); s.back(); s.back(); main { c.tv.stop() }; delay(500)
                s.tap("חיפוש"); delay(900); s.shot("57_he_search"); s.back(); delay(600); s.shot("58_after_search"); s.log("in front after one Back: ${s.dev.currentPackageName}"); language("en")
            }
        } finally { runCatching { language("en") }; main { c.tv.stop() }; delay(1_000); runCatching { scenario.close() }; done() }
    }

    @Test fun box() = runBlocking {
        ready(); val scenario = ActivityScenario.launch(MainActivity::class.java); delay(5_000)
        val up = KeyEvent.KEYCODE_DPAD_UP; val down = KeyEvent.KEYCODE_DPAD_DOWN; val left = KeyEvent.KEYCODE_DPAD_LEFT; val right = KeyEvent.KEYCODE_DPAD_RIGHT; val ok = KeyEvent.KEYCODE_DPAD_CENTER; val menu = listOf("Home", "Radio", "TV", "My media", "Search", "Settings")
        suspend fun section(n: String) { for (i in 0 until 7) { if (s.focused() in menu) break; s.key(left); delay(250) }; for (i in 0 until 12) { val f = s.focused(); if (f == n) break; val a = menu.indexOf(f); if (a < 0) { s.key(left); continue }; s.key(if (a > menu.indexOf(n)) up else down); delay(150) }; s.must(s.focused() == n, "menu: $n (${s.focused()})"); s.key(ok); delay(1_600) }
        try {
            language("en"); delay(1_000)
            s.step("settings") {
                section("Settings"); s.shot("60_settings"); val names = LinkedHashSet<String>(); repeat(9) { names += s.focused(); s.key(down) }; s.log("places: $names"); s.must(names.any { "Player and sound" in it } && names.any { "Channel lists, guide" in it } && names.any { "Backup and help" in it }, "the places can be reached"); s.shot("61_settings_down")
                for (i in 0 until 12) { if ("Channel lists, guide" in s.focused()) break; s.key(up) }; s.key(ok); delay(1_200); s.shot("62_tv"); s.log("on: ${s.focused()}"); s.must(s.inPage(), "the remote is in the page"); s.key(KeyEvent.KEYCODE_BACK); delay(900); s.log("back on: ${s.focused()}"); s.key(up, 8); s.log("top: ${s.focused()}"); s.shot("63_top")
            }
            s.step("search") { section("Search"); s.shot("64_search"); s.key(right); s.key(ok); delay(1_200); s.shot("65_song"); s.log("on: ${s.focused()}") }
            s.step("a web channel") {
                main { c.tv.play(channel("Pier")) }; shown("Pier"); section("Home"); s.key(ok); delay(2_500); s.shot("66_web"); s.must(s.find("Search", 500) == null, "the picture fills the screen"); s.key(ok); delay(700); s.shot("67_bar"); for (i in 0 until 9) { if ("More" in s.focused()) break; s.key(right) }; s.key(ok); delay(900); s.shot("68_more"); s.log("more: ${s.focused()}"); s.must(s.focused().isNotBlank(), "the remote is in the menu")
                val names = LinkedHashSet<String>(); repeat(7) { names += s.focused().take(40); s.key(down) }; s.log("rows: $names"); for (i in 0 until 9) { if ("Edit channel" in s.focused()) break; s.key(if (i < 5) up else down) }; s.key(ok); delay(800); s.shot("69_edit"); s.log("edit: ${s.focused()}"); s.key(KeyEvent.KEYCODE_BACK); delay(500); s.key(KeyEvent.KEYCODE_BACK); delay(500); s.key(KeyEvent.KEYCODE_BACK); delay(500); s.must(st.playing, "it goes on: ${st.web}")
            }
            s.step("a page that waits for its button") {
                main { c.tv.play(channel("Press")) }; s.must(until(90_000) { st.web?.original == true }, "shown as it is: ${st.web}"); delay(1_000); s.shot("70_press"); for (i in 0 until 4) { s.key(ok); if (until(4_000) { st.web?.original == false && st.web?.width?.let { it > 0 } == true }) break; s.key(down) }; s.must(st.web?.original == false && st.playing, "the remote pressed the page's button: ${st.web}"); delay(700); s.shot("71_pressed")
            }
            s.step("a newer version") { main { c.tv.stop() }; delay(1_500); section("Home"); main { c.updates.pretend(Updates.State.Available(Updates.Release("9.1.0", 990, "https://example.org/x.apk", 1, "# 9.1.0 2027-02-02\n- The first new thing.\n- Another one."))) }; delay(1_500); s.shot("72_update"); s.must("Update now" in s.focused(), "the remote is on its button (${s.focused()})"); s.key(KeyEvent.KEYCODE_BACK); delay(600); main { c.updates.pretend(Updates.State.Idle) } }
        } finally { runCatching { scenario.close() }; done() }
    }
}
