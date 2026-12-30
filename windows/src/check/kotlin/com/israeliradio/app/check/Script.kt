package com.israeliradio.app.check

import com.israeliradio.app.RadioApp
import com.israeliradio.app.TestTv
import com.israeliradio.app.container
import com.israeliradio.app.win.Place
import kotlinx.coroutines.runBlocking
import java.io.File

class Script(private val t: Tester, private val app: RadioApp, private val site: TestTv, private val speaker: ListeningSpeaker, private val only: Set<String>) {
    private val c = app.container
    private fun part(name: String, f: () -> Unit) { if (only.isNotEmpty() && name !in only) return; t.say("== $name"); runCatching(f).onFailure { t.bad++; t.say("PROBLEM  $name stopped: ${it.stackTraceToString().take(1_500)}") } }
    fun run() {
        c.updates.alone = true; t.ui { c.updates.pretend(com.israeliradio.app.data.Updates.State.Idle) }
        Thread.sleep(3_000); t.shot("home"); part("radio", ::radio); part("pages", ::pages); part("files", ::files); part("viz", ::viz); part("map", ::map); part("tv", ::tv); part("web", ::web); part("more", ::more); part("update", ::update); part("hebrew", ::hebrew); part("looks", ::looks)
        t.ui { if (t.vm.ui.value.wantsToPlay) t.vm.togglePlay() }; t.go(Place.HOME); Thread.sleep(4_000); val os = java.lang.management.ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean; val c0 = os.processCpuTime; Thread.sleep(10_000); t.say("at rest: ${"%.1f".format((os.processCpuTime - c0) / 1e8)} % of one processor")
        val m = Runtime.getRuntime().let { r -> System.gc(); Thread.sleep(500); (r.totalMemory() - r.freeMemory()) shr 20 }; t.say("memory in use by the program: $m MB")
    }
    private fun update() {
        t.go(Place.TV); t.ui { c.updates.pretend(com.israeliradio.app.data.Updates.State.Available(com.israeliradio.app.data.Updates.Release("9.1.0", 990, "https://example.org/x.exe", 1, "# 9.1.0 2027-02-02\n- The first new thing, said in a sentence of ordinary length.\n- Another one.\n# 9.0.0 2027-01-15\n- Something before it."))) }
        t.check("a newer version is said at once", t.until(5.0) { t.sees("The first new thing") }); Thread.sleep(500); t.shot("update"); t.press("Later"); Thread.sleep(700); t.check("later: quiet", !t.ui { t.sees("Update now") }); t.ui { c.updates.pretend(com.israeliradio.app.data.Updates.State.Idle) }
    }
    private fun radio() {
        t.ui { t.vm.addStream("Pier Radio", "${site.base}/pier.mp3") }; t.check("a station plays", t.until(20.0) { t.vm.ui.value.playing }, t.ui { t.vm.ui.value.let { "${it.title} ${it.error ?: ""}" } })
        val s0 = speaker.samples; Thread.sleep(6_000); val s1 = speaker.samples; t.check("sound comes out as fast as it is heard", (s1 - s0) / 44_100.0 in 5.2..6.9, "${(s1 - s0) / 44_100.0} s in 6 s"); t.check("it can be heard", speaker.loud > 300, "loudness ${speaker.loud.toInt()}"); t.check("without gaps", speaker.gaps == 0, "${speaker.gaps} gaps, ${speaker.jumps} clicks")
        t.go(Place.HOME); t.shot("home-playing"); t.say("stream: ${t.ui { t.vm.streamInfo.value }}")
        t.ui { t.vm.togglePlay() }; Thread.sleep(600); t.check("pause is silence", speaker.held); t.ui { t.vm.togglePlay() }; Thread.sleep(800); t.check("and it goes on", !speaker.held && t.ui { t.vm.ui.value.playing })
        t.check("the music is looked at", t.until(40.0) { t.vm.music.value.kind == com.israeliradio.app.analysis.SoundKind.MUSIC }, t.ui { t.vm.music.value.toString().take(300) })
        t.ui { c.karaoke.open() }; t.check("karaoke begins", t.until(30.0) { c.karaoke.phase.value == com.israeliradio.app.playback.Karaoke.Phase.ON }, "${c.karaoke.phase.value}, ${c.karaoke.lately} ms a piece"); val g = speaker.gaps; Thread.sleep(5_000); t.check("karaoke without gaps", speaker.gaps - g <= 1, "${speaker.gaps - g}"); t.ui { c.karaoke.close() }
    }
    private fun pages() {
        for (p in listOf(Place.RADIO, Place.MEDIA, Place.SEARCH, Place.SETTINGS, Place.GUIDE, Place.TV)) { t.go(p); Thread.sleep(900); t.shot("page-${p.name.lowercase()}") }
    }
    private fun viz() {
        t.ui { t.vm.addStream("Pier Radio", "${site.base}/pier.mp3") }; t.until(20.0) { t.vm.ui.value.playing }; t.go(Place.HOME)
        for (v in com.israeliradio.app.ui.VisualizerStyle.entries) { t.ui { t.vm.setVisualizer(v) }; Thread.sleep(3_500); t.shot("viz-${v.name.lowercase()}") }; t.ui { t.vm.setVisualizer(com.israeliradio.app.ui.VisualizerStyle.BARS) }
        t.press("Large player"); Thread.sleep(2_500); t.shot("large-player"); Thread.sleep(500)
    }
    /** Pages one level further down, to look at. */
    private fun more() {
        fun see(place: Place, name: String, vararg presses: String) { t.go(place); Thread.sleep(500); for (p in presses) { if (!t.press(p)) return; Thread.sleep(700) }; Thread.sleep(900); t.shot("more-$name"); repeat(3) { t.esc() } }
        t.ui { t.vm.addStream("Pier Radio", "${site.base}/pier.mp3") }; t.until(20.0) { t.vm.ui.value.playing }; Thread.sleep(1_000)
        t.focus(); see(Place.SETTINGS, "computer", "This computer"); see(Place.SETTINGS, "player", "Player and sound"); see(Place.SETTINGS, "eq", "Player and sound", "Equalizer"); see(Place.SETTINGS, "viz", "Player and sound", "Moving sound picture"); see(Place.SETTINGS, "look", "Look and Home"); see(Place.SETTINGS, "home", "Look and Home", "Home page"); see(Place.SETTINGS, "help", "Backup and help"); see(Place.SETTINGS, "about", "Backup and help", "About OnAir")
        see(Place.SETTINGS, "news", "What changed in each version"); see(Place.SETTINGS, "tv", "Channel lists, guide, order, small pictures"); see(Place.SETTINGS, "tv-watching", "Channel lists, guide, order, small pictures", "Watching"); see(Place.SETTINGS, "tv-lists", "Channel lists, guide, order, small pictures", "Channel lists")
        see(Place.RADIO, "country", "Israel"); see(Place.RADIO, "genre", "Pop"); see(Place.RADIO, "guide", "Guide"); see(Place.MEDIA, "files", "My files"); see(Place.MEDIA, "listening", "My listening"); see(Place.HOME, "options", "Options"); see(Place.HOME, "lyrics", "Lyrics"); see(Place.HOME, "insights", "Insights"); see(Place.HOME, "song", "Song")
        t.press("Options"); Thread.sleep(700); t.esc(); Thread.sleep(400); t.check("Esc closes an open window", !t.ui { t.sees("Stations for Previous and Next") }); t.go(Place.SEARCH); Thread.sleep(600); t.type("galgalatz"); Thread.sleep(3_500); t.shot("more-search"); t.press("Song on air"); Thread.sleep(1_500); t.shot("more-search-song"); t.press("On TV now"); Thread.sleep(1_200); t.shot("more-search-tv"); t.go(Place.HOME)
        t.ui { com.israeliradio.app.ui.karaokeOpen = true }; Thread.sleep(4_000); t.other()?.let { t.shot("more-karaoke", it) } ?: t.check("karaoke has a window", false); t.ui { com.israeliradio.app.ui.karaokeOpen = false }; Thread.sleep(800)
    }
    private fun map() {
        t.go(Place.RADIO); t.press("Radio map"); Thread.sleep(12_000); t.shot("map"); t.say("map: ${t.ui { com.israeliradio.app.ui.MapEyes.now }}")
        for ((n, l) in listOf("israel" to Triple(34.9, 31.8, 7.2), "town" to Triple(34.78, 32.08, 12.6), "europe" to Triple(9.0, 48.0, 4.6))) { t.ui { com.israeliradio.app.ui.MapEyes.look?.invoke(l.first, l.second, l.third) }; Thread.sleep(6_000); t.shot("map-$n"); t.say("map $n: ${t.ui { com.israeliradio.app.ui.MapEyes.now }}") }
    }
    private fun files() {
        val dir = File(System.getProperty("java.io.tmpdir"), "onair-songs/שירי נמל").apply { mkdirs() }; Media.song(File(dir, "01 - Low Tide.mp3"), "Low Tide", "The Made Ups"); Media.song(File(dir, "02 - High Tide.flac"), "High Tide", "The Made Ups"); File(dir, "01 - Low Tide.lrc").writeText("[00:01.00]First words of a test\n[00:06.00]Second words of a test\n[00:12.00]Third words of a test\n")
        runBlocking { c.localFiles.addFolder(android.provider.DocumentsContract.treeOf(dir.parentFile)) }; val l = c.localFiles.files.value; t.check("songs in a folder are found", l.size == 2, l.joinToString { it.name })
        t.go(Place.MEDIA); t.shot("media"); t.ui { t.vm.playFiles(l) }; t.check("a song of yours plays", t.until(15.0) { t.vm.ui.value.playing }, t.ui { t.vm.ui.value.toString().take(200) }); t.check("its name is read", t.until(10.0) { t.vm.ui.value.title == "Low Tide" }, t.ui { t.vm.ui.value.title.orEmpty() }); Thread.sleep(1_500); t.shot("song")
        t.ui { t.vm.seekTo(17_000) }; t.check("a place in it can be chosen", t.until(5.0) { t.vm.position().first in 16_500..19_500 }, "${(0 until 8).map { Thread.sleep(150); t.ui { t.vm.position().first } }}"); val g = speaker.gaps; t.check("the next one follows", t.until(15.0) { t.vm.ui.value.title == "High Tide" && t.vm.ui.value.playing }, t.ui { t.vm.ui.value.title.orEmpty() }); t.say("gaps between two songs: ${speaker.gaps - g}"); t.ui { t.vm.togglePlay() }
    }
    private fun tv() {
        runBlocking { c.tvChannels.add(site.list(), "Test list", null) }; t.go(Place.TV); t.check("channels are there", t.until(10.0) { c.tvChannels.channels.value.size > 5 }, "${c.tvChannels.channels.value.size}"); Thread.sleep(2_500); t.shot("tv"); t.press("Israel"); Thread.sleep(2_500); t.shot("tv-israel"); t.go(Place.GUIDE); Thread.sleep(2_500); t.shot("guide"); t.go(Place.TV)
        val ch = c.tvChannels.channels.value.first { "Harbor" in it.names.first() }; t.ui { c.tv.zapList = c.tvChannels.channels.value.map { it.id }; t.vm.openTv(); c.tv.play(ch) }; val ok = t.until(30.0) { c.tv.state.value.picture && c.tv.state.value.playing }; t.check("a channel has a picture", ok, t.ui { c.tv.state.value.let { "step ${it.step}, ${it.videoWidth}×${it.videoHeight}" } }); Thread.sleep(6_000); t.shot("watching"); t.say("channel: ${t.ui { c.tv.info.value }}")
        val os = java.lang.management.ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean; val c0 = os.processCpuTime
        val f0 = c.tv.frame.value?.number ?: 0; Thread.sleep(5_000); val f1 = c.tv.frame.value?.number ?: 0; t.check("the picture moves", f1 - f0 > 60, "${(f1 - f0) / 5.0} pictures a second"); t.say("watching takes ${"%.0f".format((os.processCpuTime - c0) / 5e7)} % of one processor (no graphics card here)"); t.full(true); Thread.sleep(1_500); t.other()?.let { t.shot("full", it) } ?: t.check("the full screen opens", false); t.full(false); t.mini(); t.other()?.let { t.shot("mini", it) } ?: t.check("the small window opens", false); t.other()?.let { w -> t.ui { w.dispatchEvent(java.awt.event.WindowEvent(w, java.awt.event.WindowEvent.WINDOW_CLOSING)) } }; Thread.sleep(1_000)
        t.go(Place.HOME); Thread.sleep(1_000); t.shot("home-with-tv"); val no = c.tvChannels.channels.value.first { "Members" in it.names.first() }; val asked = site.asked; t.ui { c.tv.play(no) }; t.check("a refusal is taken for one", t.until(15.0) { c.tv.state.value.refused }, t.ui { "${c.tv.state.value.step}" }); Thread.sleep(3_000); t.check("and not asked again", site.paths.count { it == "/refused.m3u8" } == 1, "${site.paths.count { it == "/refused.m3u8" }} times"); t.ui { c.tv.stop() }
    }
    /** Channels that are web pages: made-up pages, answered here, in the computer's own browser inside the window. */
    private fun web() {
        val film = Media.film(); t.say("browser: ${com.israeliradio.app.web.version2()}"); t.check("this computer has the browser", com.israeliradio.app.web.version2() != null)
        val asked = java.util.Collections.synchronizedList(ArrayList<String>()); com.israeliradio.app.web.WebPlayer.testPages = { u -> asked += u; WebPages.answer(u, film) }
        runBlocking { c.tvChannels.add(WebPages.LIST, "Web test list", null) }; t.check("both kinds are in one list", t.until(10.0) { c.tvChannels.channels.value.count { it.isWeb } == 6 && c.tvChannels.channels.value.any { !it.isWeb } }, "${c.tvChannels.channels.value.count { it.isWeb }}")
        fun ch(n: String) = c.tvChannels.channels.value.first { n in it.names.first() }
        fun st() = t.ui { c.tv.state.value }
        fun dark(w: java.awt.Window, fx: Double, fy: Double): java.awt.Color { val b = w.bounds; return java.awt.Robot().getPixelColor(b.x + (b.width * fx).toInt(), b.y + (b.height * fy).toInt()) }
        fun inPage(js: String): String { var r: String? = null; val done = java.util.concurrent.CountDownLatch(1); t.ui { c.tv.web.player.pane.value?.ask(js) { r = it; done.countDown() } ?: done.countDown() }; done.await(5, java.util.concurrent.TimeUnit.SECONDS); return r.orEmpty() }
        /** Strong colors in the upper middle of a window: the test picture has many, the app's own pages hardly any. */
        fun vivid(w: java.awt.Window): Int { val b = w.bounds; val i = java.awt.Robot().createScreenCapture(java.awt.Rectangle(b.x + b.width * 3 / 10, b.y + b.height * 2 / 10, b.width * 3 / 10, b.height * 3 / 10)); var n = 0; var all = 0; for (x in 0 until i.width step 4) for (y in 0 until i.height step 4) { all++; val c = java.awt.Color(i.getRGB(x, y)); if (maxOf(c.red, c.green, c.blue) - minOf(c.red, c.green, c.blue) > 140) n++ }; return n * 100 / all.coerceAtLeast(1) }
        fun hit(k: Int) { val r = java.awt.Robot(); r.keyPress(k); r.keyRelease(k) }
        t.focus(); t.go(Place.TV); Thread.sleep(25_000)
        for ((name, what) in listOf("Plain Page" to "a page with its own video", "Framed Page" to "a player in a frame of another website, two deep", "Moving Page" to "a live player (MSE, H.264), behind a redirect")) {
            val t0 = System.nanoTime(); t.ui { c.tv.zapList = c.tvChannels.channels.value.filter { it.isWeb }.map { it.id }; t.vm.openTv(); c.tv.play(ch(name)) }
            t.check(what, t.until(40.0) { c.tv.state.value.let { it.picture && it.playing && it.videoWidth > 0 && it.web?.original == false } }, "${st().web} after ${"%.1f".format((System.nanoTime() - t0) / 1e9)} s, step ${st().step}"); if (st().videoWidth == 0) t.say("  page: ${inPage("location.href+' '+document.querySelectorAll('iframe').length+' '+document.querySelectorAll('video').length+' '+JSON.stringify(window.__oaWeb&&window.__oaWeb())")}, asked: ${asked.takeLast(12)}"); Thread.sleep(2_500); t.shot("web-" + name.substringBefore(' ').lowercase())
            t.check("… with sound", t.until(6.0) { c.tv.state.value.web?.heard == true }, "${st().web?.heard}")
        }
        t.ui { c.tv.play(ch("Plain Page")) }; t.until(20.0) { c.tv.state.value.playing }; Thread.sleep(5_000)
        // The app's own things on it: buttons, a menu, the statistics. The mouse belongs to the app.
        val rb = java.awt.Robot(); val b = t.window.bounds; rb.mouseMove(b.x + b.width * 45 / 100, b.y + b.height * 30 / 100); Thread.sleep(300); rb.mouseMove(b.x + b.width * 45 / 100 + 9, b.y + b.height * 30 / 100 + 9); Thread.sleep(700); t.shot("web-mouse-over"); t.check("the mouse brings the buttons back", t.ui { t.sees("Full screen") || t.sees("Pause") })
        rb.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK); rb.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK); t.check("a click on the picture pauses it", t.until(8.0) { !c.tv.state.value.wantsToPlay && c.tv.state.value.web?.step == com.israeliradio.app.web.WebShow.Step.PAUSED }, "${st().web?.step} ${st().wantsToPlay}")
        rb.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK); rb.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK); t.check("and another one goes on", t.until(8.0) { c.tv.state.value.playing }, "${st().web?.step}")
        t.press("More"); Thread.sleep(900); t.shot("web-menu"); t.esc(); Thread.sleep(500)
        t.ui { c.tv.volume = .4f }; Thread.sleep(600); t.ui { c.tv.muted = true }; t.check("silence", t.until(5.0) { c.tv.state.value.web?.muted == true }); t.ui { c.tv.muted = false; c.tv.volume = 1f }
        t.full(true); Thread.sleep(1_500); val f = t.other(); if (f == null) t.check("the full screen opens", false) else { t.shot("web-full", f); t.check("the same page plays on in the full screen", st().let { it.playing && it.web?.step == com.israeliradio.app.web.WebShow.Step.SHOWN }, "${st().web}"); Thread.sleep(5_500); t.shot("web-full-quiet", f); val x = dark(f, .5, .5); t.say("the middle of the full screen: $x"); t.check("there is a picture in it", x.red + x.green + x.blue > 40, "$x") }
        t.ui { c.tv.zap(1) }; Thread.sleep(6_000); t.other()?.let { t.shot("web-full-next", it) }; t.say("next channel: ${st().web}")
        t.full(false); Thread.sleep(1_000); t.check("back in the window it is still there", t.until(15.0) { c.tv.state.value.web != null }, "${st().web}"); t.ui { c.tv.play(ch("Framed Page")) }; t.until(30.0) { c.tv.state.value.playing }; Thread.sleep(1_500)
        t.go(Place.HOME); Thread.sleep(1_500); t.shot("web-small"); t.check("it plays on in the corner", st().playing); t.ui { c.tv.play(ch("Plain Page")) }; Thread.sleep(400); t.ui { c.tv.play(ch("Framed Page")) }; t.check("another one begins in the corner", t.until(25.0) { c.tv.state.value.let { it.playing && it.web?.original == false && it.videoWidth > 0 } }, "${st().web} ${inPage("innerWidth+' '+innerHeight")}"); t.shot("web-small-next"); t.mini(); Thread.sleep(1_000); t.other()?.let { t.shot("web-mini", it) } ?: t.check("the small window opens", false); t.check("and in the small window", st().playing); t.other()?.let { w -> t.ui { w.dispatchEvent(java.awt.event.WindowEvent(w, java.awt.event.WindowEvent.WINDOW_CLOSING)) } }; Thread.sleep(1_000)
        t.go(Place.TV); Thread.sleep(2_500); t.shot("web-after-mini"); t.check("the picture is in the window again after the small one", vivid(t.window) > 15, "${vivid(t.window)} %")
        t.say("  " + t.ui { com.israeliradio.app.web.WebStage.tell() })
        for (i in 1..24) { t.go(Place.HOME); if (i % 3 == 0) t.ui { c.tv.play(ch(if (i % 2 == 0) "Framed Page" else "Moving Page")) }; if (i % 3 == 0) t.until(20.0) { c.tv.state.value.playing }; Thread.sleep(700); t.mini(); Thread.sleep(900); t.other()?.let { w -> t.ui { w.dispatchEvent(java.awt.event.WindowEvent(w, java.awt.event.WindowEvent.WINDOW_CLOSING)) } }; Thread.sleep(if (i % 2 == 0) 900 else 100); t.go(Place.TV); Thread.sleep(1_800); val v = vivid(t.window); t.check("round $i: the picture is back", v > 15, "$v % " + if (v > 15) "" else t.ui { com.israeliradio.app.web.WebStage.tell() }); if (v <= 15) { t.shot("web-black-$i"); Thread.sleep(3_000); t.say("  3 s later ${vivid(t.window)} %") } }
        // Pause while the page still opens holds; so does the picture that comes after a broadcast.
        t.ui { c.tv.play(ch("Moving Page")) }; Thread.sleep(250); t.ui { c.tv.pause() }; Thread.sleep(7_000); t.check("Pause while it opens holds", st().let { !it.wantsToPlay && !it.playing }, "${st().web}"); t.ui { c.tv.togglePlay() }; t.check("and Play goes on", t.until(20.0) { c.tv.state.value.playing }, "${st().web}")
        // Trouble: a page that isn't there, one without a video, one whose first link fails.
        t.ui { t.vm.openTv(); c.tv.play(ch("Gone Page")) }; t.check("a page that isn't there is said so", t.until(15.0) { c.tv.state.value.gaveUp && c.tv.state.value.web?.code == 404 }, "${st().web}"); Thread.sleep(500); t.shot("web-gone")
        t.ui { c.tv.play(ch("Quiet Page")) }; t.check("a page without a player is shown as it is", t.until(45.0) { c.tv.state.value.web?.original == true }, "${st().web}"); Thread.sleep(1_000); t.shot("web-original"); t.check("it can't lead the app elsewhere", "watch.example.org/quiet" in inPage("location.href"), inPage("location.href"))
        run { val w = t.window.bounds; rb.mouseMove(w.x + w.width * 45 / 100, w.y + w.height * 30 / 100); rb.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK); rb.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK); Thread.sleep(700); hit(java.awt.event.KeyEvent.VK_F11); t.check("F11 works while the page has the keys", t.until(5.0) { t.other() != null }); Thread.sleep(1_500); t.other()?.let { t.shot("web-original-full", it) }; hit(java.awt.event.KeyEvent.VK_ESCAPE); val out = t.until(5.0) { t.other() == null }; t.check("and so does Esc", out); if (!out) t.full(false); Thread.sleep(700) }
        t.ui { c.tv.play(ch("Mended")) }; t.check("the web page takes over when the broadcast fails", t.until(60.0) { c.tv.state.value.let { it.web != null && it.playing } }, "source ${st().source}, ${st().web}")
        val os = java.lang.management.ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean; val c0 = os.processCpuTime; Thread.sleep(5_000); t.say("a web channel takes ${"%.0f".format((os.processCpuTime - c0) / 5e7)} % of one processor in the app itself")
        t.ui { c.tv.stop() }; com.israeliradio.app.web.warmBrowser(false); Thread.sleep(3_500); val left = ProcessHandle.current().descendants().filter { it.info().command().orElse("").contains("msedgewebview2", true) }.count(); t.check("after closing, nothing of the browser stays", left == 0L, "$left processes"); com.israeliradio.app.web.WebPlayer.testPages = null
    }
    private fun hebrew() { t.ui { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("iw")) }; Thread.sleep(1_200); for (p in listOf(Place.HOME, Place.RADIO, Place.TV, Place.SETTINGS)) { t.go(p); Thread.sleep(700); t.shot("he-${p.name.lowercase()}") }; t.ui { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("en")) } }
    private fun looks() { t.go(Place.HOME); for (l in listOf("DAY", "WALLPAPER", "SEA")) { t.ui { t.vm.setLook(l) }; Thread.sleep(1_200); t.shot("look-${l.lowercase()}") }; t.ui { t.vm.setLook("NIGHT") } }
}
