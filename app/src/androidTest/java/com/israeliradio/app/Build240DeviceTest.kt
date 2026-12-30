package com.israeliradio.app

import android.content.ComponentName
import android.content.Context
import android.view.KeyEvent
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.israeliradio.app.check.CheckReport
import com.israeliradio.app.check.Verdict
import com.israeliradio.app.data.Quiet
import com.israeliradio.app.data.Station
import com.israeliradio.app.playback.PlaybackService
import com.israeliradio.app.songid.SongIdMode
import com.israeliradio.app.tv.TvPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** 2.4: "Test this device" itself, on a phone and on a TV box: it runs through, saves nothing, stops at a refusal, and its result holds nothing private. */
@RunWith(AndroidJUnit4::class)
class Build240DeviceTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val box = ctx.packageManager.hasSystemFeature("android.software.leanback")
    private val s = Screen(ctx, if (box) "240box" else "240")
    private val c get() = ctx.container
    private lateinit var server: TestTv
    private val harbor get() = Station("custom:harbor240", "Harbor FM", streams = listOf("${server.base}/harbor.mp3"))
    private suspend fun until(ms: Long, ok: suspend () -> Boolean): Boolean { val t = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < t) { if (ok()) return true; delay(200) }; return false }
    private suspend fun <T> main(f: suspend () -> T): T = withContext(Dispatchers.Main) { f() }
    private fun channel(n: String) = c.tvChannels.channels.value.first { it.name.startsWith(n) }

    @Test fun test() = runBlocking {
        server = TestTv(s.ins.context.assets.open("audio/one.mp3").use { it.readBytes() }); s.noUpdates(ctx)
        // The app "died" in the middle of a test before: the page says in which step.
        File(ctx.filesDir, "device_test").mkdirs(); File(ctx.filesDir, "device_test/run.json").writeText("""{"startedAt":1700000000000,"version":"2.4.0","full":false,"results":[{"title":"Internet","titleEn":"Internet","verdict":"OK"}],"now":"Radio guide","nowEn":"Radio guide"}""")
        val early = Screen.made == 1
        c.tvChannels.awaitLoaded(); for (l in c.tvChannels.lists.value) c.tvChannels.remove(l.id); c.tvChannels.edit { TvPrefs(guideOnMobile = true, keepLists = false) }
        c.user.setSongIdMode(SongIdMode.OFF); c.user.setSwitch("lyrics_lookup", false); c.user.setPeoplePhotos(false)
        c.tvChannels.add(server.list(), "My secret list", null)
        c.tvChannels.add("#EXTM3U\n#EXTINF:-1 tvg-chno=\"70\",Closed Door\n${server.base}/refused.m3u8?door=2\n#EXTINF:-1 tvg-chno=\"71\",After It\n${server.base}/deep/index.m3u8\n", "Second secret", null)
        for (id in c.user.state.value.favorites.map { it.id }) c.user.removeFavorite(id); c.registry.remember(harbor); c.user.toggleFavorite(harbor)
        val scenario = ActivityScenario.launch(MainActivity::class.java); val controller = main { MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))).buildAsync().await() }; delay(4_000); val check = c.deviceCheck
        try {
            // (Only in a process of its own: after other tests the app has long read what was there.)
            if (early) s.step("after a crash") { s.must(until(5_000) { check.run.value?.let { it.finished && it.results.last().verdict == Verdict.PROBLEM && it.results.last().titleEn == "Radio guide" } == true }, "the step it died in is a problem"); main { check.open.value = true }; delay(1_500); s.shot("01_after_crash"); s.seen("Radio guide") }
            s.step("the page") {
                main { check.forget(); check.open.value = false }; delay(800)
                if (!box) { s.front(); s.tap("Settings"); s.reach("Backup and help"); s.tap("Backup and help"); delay(600); s.reach("Test this device"); s.tap("Test this device") } else main { check.open.value = true }
                delay(1_200); s.shot("02_page"); s.seen("Test this device")
                if (!box) { s.reach("Channels to play"); s.tap("Channels to play"); delay(800); for (n in listOf("Harbor TV", "Closed Door", "After It")) { for (i in 0 until 6) { if (s.find(n, 900) != null) break; s.up(.3f) }; s.tap(n) }; s.shot("03_pick"); s.seen("3 of 3 chosen"); s.back(); s.seen("Harbor TV, Closed Door, After It"); s.shot("04_ready") }
            }
            main { controller.setMediaItem(androidx.media3.common.MediaItem.Builder().setMediaId("custom:harbor240").build()); controller.prepare(); controller.play() }; until(15_000) { main { controller.isPlaying } }; delay(35_000)
            // "Start on the last channel" is on: the test opens the TV tab, and still nothing plays that wasn't picked.
            c.tvChannels.watched(channel("Kite Kids").id); c.tvChannels.edit { it.copy(startOnLast = true) }; delay(1_000)
            val opened = java.util.Collections.synchronizedSet(LinkedHashSet<String>()); val watch = c.appScope.launch { c.tv.state.collect { x -> x.channel?.let { opened += it.name } } }
            val user = c.user.state.value; val tv = c.tvChannels.prefs.value; val heard = c.history.list("custom:harbor240").size
            s.step("a quick test") {
                if (!box) { s.reach("Start the test"); s.tap("Start the test") } else { val vm = main { (check.activity as MainActivity).let { a -> androidx.lifecycle.ViewModelProvider(a)[com.israeliradio.app.ui.PlayerViewModel::class.java] } }; main { check.start(vm, false, listOf(channel("Harbor TV"), channel("Closed Door"), channel("After It")), true) } }
                s.must(until(5_000) { check.running }, "it runs"); val seen = server.paths.size; s.must(until(5_000) { Quiet.on }, "nothing is saved meanwhile"); delay(6_000); s.shot("05_running"); if (!box) { until(60_000) { check.progress.value?.step == "Equalizer" }; delay(900); s.dev.click(s.w / 2, (s.h * .7f).toInt()) }; if (!box) { s.dev.click(s.w / 2, s.h / 2); s.dev.click(s.w / 8, (s.h * .95f).toInt()) }
                s.must(until(720_000) { !check.running }, "it ends by itself"); val r = check.run.value!!
                s.log("took ${r.seconds} s; " + Verdict.entries.joinToString { "$it ${r.count(it)}" }); for (x in r.results) s.log("  ${x.verdict} ${x.titleEn} · ${x.textEn} [${x.details}] ${x.picture ?: ""}")
                s.must(r.finished && r.stopped == null, "not ended early (${r.stoppedEn})"); s.must(!Quiet.on, "saving goes on")
                fun v(t: String) = r.results.firstOrNull { it.titleEn == t }
                s.must(v("Radio: Harbor FM")?.verdict == Verdict.OK, "the station: ${v("Radio: Harbor FM")?.textEn}"); s.must(v("TV: Harbor TV")?.let { it.verdict == Verdict.OK || "still" in it.textEn || "load" in it.textEn } == true, "the channel was measured: ${v("TV: Harbor TV")?.textEn}")
                s.must(v("TV: Closed Door")?.let { it.verdict == Verdict.PROBLEM && "refused" in it.textEn } == true, "a refusal is said: ${v("TV: Closed Door")?.textEn}"); s.must(v("TV: After It")?.verdict == Verdict.SKIPPED, "after it nothing is tried"); watch.cancel(); s.must(opened.isNotEmpty() && opened.all { it.startsWith("Harbor TV") || it.startsWith("Closed Door") }, "only what was picked was opened: $opened"); val since = server.paths.toList().drop(seen); s.must(since.none { it.startsWith("/deep") }, "really nothing"); s.log("asked the closed one ${since.count { it == "/refused.m3u8" }}×")
                val lost = r.results.filter { it.verdict == Verdict.PROBLEM && !it.titleEn.startsWith("TV: ") && !it.titleEn.startsWith("This device") }; s.must(lost.isEmpty(), "pages without problems: " + lost.joinToString { it.titleEn + ": " + it.textEn })
            }
            s.step("nothing stayed") {
                delay(3_000); s.must(c.tvChannels.prefs.value == tv, "TV choices as before"); c.tvChannels.edit { it.copy(startOnLast = false) }; s.must(c.user.state.value == user, "favorites, recently played and saved songs as before"); s.must(c.history.list("custom:harbor240").size == heard, "song history as before")
                s.must(until(15_000) { main { controller.currentMediaItem?.mediaId == "custom:harbor240" && controller.playWhenReady } }, "the station goes on")
            }
            s.step("the result") {
                s.shot("06_result"); s.seen("Share the result"); val r = check.run.value!!
                for (p in r.results.mapNotNull { it.picture }) check.picture(p).let { f -> s.must(f.length() > 3_000, "picture $p") }
                keepPictures(r.results.mapNotNull { it.picture })
                val vm = main { androidx.lifecycle.ViewModelProvider(check.activity as MainActivity)[com.israeliradio.app.ui.PlayerViewModel::class.java] }; val zip = check.pack(vm)
                java.util.zip.ZipFile(zip).use { z -> val names = z.entries().toList().map { it.name }; s.log("${zip.name}: ${zip.length() / 1024} KB, ${names.size} files"); s.must("test.txt" in names && "diagnostics.txt" in names && names.count { it.startsWith("pictures/") } >= 10, "everything is in the file")
                    val t = z.getInputStream(z.getEntry("test.txt")).reader().readText(); s.must(listOf("127.0.0.1", "://", "secret").none { it in t }, "nothing private in the text"); s.must("Harbor TV" in t, "channel names are there") }
                // A picture is taken out before sharing.
                val first = r.results.first { it.picture != null && it.verdict == Verdict.OK }; if (!box) { s.reach(first.title); s.tap(first.title); delay(900); s.shot("07_large"); s.tap("Delete this picture"); delay(700) } else main { check.drop(first.picture!!) }
                s.must(until(3_000) { !check.picture(first.picture!!).exists() && check.run.value!!.results.none { it.picture == first.picture } }, "taken out")
            }
            s.step("private words are covered") {
                main { check.open.value = false }; delay(600)
                if (!box) { s.tap("TV"); s.tap("TV settings"); s.tap("Channel lists"); delay(900); s.shot("08_lists") }
                val p = com.israeliradio.app.check.PrivateWords(listOf("127.0.0.1"), listOf("My secret list", "Second secret")); main { check.walker.picture(p) }?.let { b -> save("09_lists_covered", b) } ?: s.problem("no picture")
            }
            s.step("stopping") {
                val vm = main { androidx.lifecycle.ViewModelProvider(check.activity as MainActivity)[com.israeliradio.app.ui.PlayerViewModel::class.java] }
                main { check.start(vm, false, emptyList(), true) }; until(5_000) { check.running }; delay(9_000)
                if (box) s.key(KeyEvent.KEYCODE_BACK) else s.tap("Stop the test"); s.must(until(8_000) { !check.running }, "Stop stops it"); s.must(check.run.value?.stoppedEn == "you stopped it", "and says so (${check.run.value?.stoppedEn})"); delay(1_000); s.shot("10_stopped"); s.must(!Quiet.on, "saving goes on")
                if (!box) {
                    // Your Back, on a page that answers Back itself; and Stop while a sheet is open.
                    main { check.start(vm, false, emptyList(), false) }; until(90_000) { check.progress.value?.step == "Player and sound" }; delay(700); s.dev.pressBack(); s.must(until(8_000) { !check.running } && check.run.value?.stoppedEn == "you stopped it", "Back stops it (${check.run.value?.stoppedEn})")
                    main { check.start(vm, false, emptyList(), false) }; until(60_000) { check.progress.value?.step == "Equalizer" }; until(4_000) { main { check.walker.covered } }; delay(500); s.dev.click((s.w * .92f).toInt(), (check.barBottom * .75f).toInt()); s.must(until(8_000) { !check.running }, "Stop works with a sheet open"); s.must(!main { check.walker.covered }, "and the sheet is gone"); delay(800); s.shot("10b_stopped_sheet"); s.seen("It ended early", 3_000)
                }
                if (!box) { main { check.start(vm, false, emptyList(), true) }; until(5_000) { check.running }; delay(6_000); s.dev.pressHome(); s.must(until(8_000) { !check.running }, "leaving the app stops it"); s.must(check.run.value?.stoppedEn == "you left the app", "and says so"); s.front() }
            }
            s.step("a full test") {
                // (My media was left on one of its pages: the test still finds its way.)
                if (!box) { s.front(); main { check.open.value = false }; delay(500); if (s.find("My media", 1_000) == null) s.back(); s.tap("My media"); s.tap("Saved songs"); delay(500) }
                val vm = main { androidx.lifecycle.ViewModelProvider(check.activity as MainActivity)[com.israeliradio.app.ui.PlayerViewModel::class.java] }; delay(1_500); main { check.start(vm, true, listOf(channel("Harbor TV")), true) }
                s.must(until(5_000) { check.running }, "it runs"); s.must(until(1_500_000) { !check.running }, "it ends by itself"); val r = check.run.value!!; s.log("took ${r.seconds} s; " + Verdict.entries.joinToString { "$it ${r.count(it)}" })
                for (x in r.results) if (x.verdict != Verdict.OK || x.titleEn == "Memory" || x.titleEn.startsWith("TV: ") || x.titleEn.startsWith("Radio: Harbor")) s.log("  ${x.verdict} ${x.titleEn} · ${x.textEn} [${x.details}]")
                s.must(r.finished && r.stopped == null, "not ended early (${r.stoppedEn})"); s.must(r.results.any { it.titleEn.endsWith("second time") } && r.results.any { it.titleEn == "Memory" }, "every page twice, and the memory")
                val lost = r.results.filter { it.verdict == Verdict.PROBLEM && listOf("TV: ", "Radio: ", "This device").none { t -> it.titleEn.startsWith(t) } }; s.must(lost.isEmpty(), "pages without problems: " + lost.joinToString { it.titleEn + ": " + it.textEn })
            }
            if (!box) s.step("in Hebrew") { s.ins.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("he")) }; delay(3_500); main { check.open.value = true }; delay(1_200); s.shot("11_he_result"); s.tap("לבדוק שוב"); delay(900); s.shot("12_he_page") }
        } finally {
            s.step("putting things back") {
                s.ins.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("en")) }; delay(1_500); main { check.stop(); check.open.value = false; check.forget(); controller.stop(); controller.clearMediaItems(); controller.release() }
                Quiet.on = false; c.user.removeFavorite("custom:harbor240"); for (l in c.tvChannels.lists.value) c.tvChannels.remove(l.id); c.user.resetFavorites(); c.user.setPeoplePhotos(true); c.user.setSwitch("lyrics_lookup", true); c.user.setSongIdMode(SongIdMode.AUTO); c.user.setAppLanguage(""); server.close(); runCatching { scenario.close() }
            }
        }
        s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty())
    }

    private fun out() = File((if (android.os.Build.VERSION.SDK_INT <= 30) ctx.filesDir else ctx.getExternalFilesDir(null)), "check").apply { mkdirs() }
    private fun keepPictures(l: List<String>) { for (n in l) c.deviceCheck.picture(n).copyTo(File(out(), "own_$n"), true) }
    private fun save(name: String, b: android.graphics.Bitmap) { File(out(), "240_$name.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it) } }
}
