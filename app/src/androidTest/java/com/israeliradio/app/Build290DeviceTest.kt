package com.israeliradio.app

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.regex.Pattern

/** 2.9: from "Install it now" to Android's own question, on phones that ask in the old and in the new way. */
@RunWith(AndroidJUnit4::class)
class Build290DeviceTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val s = Screen(ctx, "290")

    @Test fun installer() = runBlocking {
        val sdk = android.os.Build.VERSION.SDK_INT
        ActivityScenario.launch(MainActivity::class.java).use {
            delay(6_000)
            val file = File(ctx.cacheDir, "updates/again.apk").apply { parentFile!!.mkdirs(); File(ctx.applicationInfo.sourceDir).copyTo(this, overwrite = true) }
            s.log("Android $sdk, allowed: ${ctx.packageManager.canRequestPackageInstalls()}")
            s.ins.runOnMainSync { ctx.container.updates.openInstaller(file) }
            delay(6_000); s.shot("01_first"); val first = texts(); s.log("first: $first")
            // Up to Android 16 its setting comes first; from 17 on its installer asks.
            if (sdk <= 36) assertTrue(first, "install" in first.lowercase())
            else {
                s.dev.findObject(By.text(Pattern.compile("(?i)settings|only this time|allow once")))?.click()
                delay(5_000); s.shot("02_then"); s.log("then: ${texts()}")
            }
        }
        s.log("== done, 0 problems")
    }

    private val c get() = ctx.container
    private suspend fun until(ms: Long, ok: suspend () -> Boolean): Boolean { val t = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < t) { if (ok()) return true; delay(200) }; return false }
    private suspend fun language(tag: String) { c.user.setAppLanguage(tag); s.ins.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags(tag)) }; delay(3_000) }

    /** One sport at a time, the lists' copy for a new installation, and pictures on Home without a visit to the TV tab. */
    @Test fun sports() = runBlocking {
        val server = TestTv(); server.games = true; s.noUpdates(ctx); val tv = c.tvChannels; tv.awaitLoaded(); for (l in tv.lists.value) tv.remove(l.id)
        tv.edit { com.israeliradio.app.tv.TvPrefs(guideOnMobile = true) }; c.tvThumbs.anyNetwork = true; val box = ctx.packageManager.hasSystemFeature("android.software.leanback")
        tv.add(server.list(), "Test", null); tv.toggleFavorite(tv.stored().first { it.name.startsWith("Harbor TV") }.id)
        val scenario = ActivityScenario.launch(MainActivity::class.java); language("en")
        try {
            s.step("pictures on Home") { s.must(until(40_000) { c.tvThumbs.totals().first > 0 }, "Home fetches its own pictures"); delay(1_500); s.shot("10_home") }
            s.step("what the guide says") {
                s.must(until(40_000) { c.tvGuide.sportShows(System.currentTimeMillis()).let { x -> tv.channels.value.any { "volleyball" in x.kindsOf(it) } } }, "sports in the guide")
                val x = c.tvGuide.sportShows(System.currentTimeMillis()); for (ch in tv.channels.value) x.kindsOf(ch).takeIf { it.isNotEmpty() }?.let { s.log("${ch.name}: $it") }
                val b = com.israeliradio.app.tv.TvBrowse(tv.channels.value); fun names(k: String) = b.list(null, "sports", k, x).map { it.name.substringBefore(" |") }
                // (An American channel's "Football" is the American one.)
                s.must(names("american_football") == listOf("Prairie Weather"), "football there: ${names("american_football")}"); s.must(names("soccer") == listOf("Goal Line"), "soccer: ${names("soccer")}"); s.must(names("tennis") == listOf("Court and Field"), "tennis: ${names("tennis")}")
            }
            if (box) s.step("TV box") { s.front(); s.tap("TV"); delay(1_500); s.tap("By category"); delay(1_500); s.shot("20_box"); val (up, down, left, right) = listOf(19, 20, 21, 22)
                // With the remote: from the row of buttons down into the first column, and down to Tennis.
                s.key(up, 9); s.key(down); for (i in 0 until 4) { if ("All categories" in s.focused()) break; s.key(if (s.inPage()) left else right) }; for (i in 0 until 16) { if ("Tennis" in s.focused()) break; s.key(down) }
                s.must("Tennis" in s.focused(), "on Tennis: ${s.focused().take(80)}"); delay(1_500); s.shot("21_box_tennis"); s.must(s.find("Women's Final", 3_000) != null, "says what comes and when"); s.key(right, 2); delay(500); s.must("Court and Field" in s.focused(), "on its channel: ${s.focused().take(80)}") }
            else {
                s.step("lists after a new installation") {
                    s.front(); s.tap("TV"); delay(1_500); s.shot("11_ask"); s.tap("Yes (recommended)"); val copy = File(ctx.filesDir, "tv_lists_copy.gz"); s.must(until(5_000) { copy.exists() }, "a copy for Android's backup"); s.must(s.gone("Yes (recommended)"), "asked only once")
                    val f = File(ctx.noBackupFilesDir, "tv/lists.json"); val was = f.readText(); f.delete(); val again = com.israeliradio.app.tv.TvRepository(ctx, c.http, c.appScope); again.awaitLoaded(); s.must(again.lists.value.map { it.channels.size } == tv.lists.value.map { it.channels.size }, "the lists are back: ${again.lists.value}"); again.edit { it.copy(keepLists = false) }; delay(1_500)
                    tv.edit { it.copy(keepLists = false) }; s.must(until(5_000) { !copy.exists() }, "no copy when not wanted"); delay(500); f.delete(); val bare = com.israeliradio.app.tv.TvRepository(ctx, c.http, c.appScope); bare.awaitLoaded(); s.must(bare.lost.value, "without the copy it says that the lists are missing"); f.writeText(was)
                }
                s.step("one sport") {
                    s.front(); s.reach("By category"); s.tap("By category"); delay(800); s.reach("Sports"); s.tap("Sports"); delay(2_000); s.shot("12_sports"); s.seen("All sports"); s.seen("Soccer 1"); val row = s.find("Soccer 1", 2_000)?.visibleBounds?.centerY() ?: 0; s.dev.swipe(s.w * 9 / 10, row, s.w / 10, row, 30); delay(800); s.shot("12_more"); s.seen("Volleyball 1"); s.tap("Volleyball 1"); delay(1_200); s.shot("13_volleyball"); s.seen("In the next 24 hours"); s.must(s.find("Volleyball League", 2_000) != null, "what comes and when")
                    s.tap("American football 1"); delay(1_200); s.shot("14_football"); s.seen("On now"); s.back()
                }
                s.step("in the guide") { s.tap("Guide"); delay(1_500); s.tap("All channels"); delay(1_000); s.reach("Sports"); s.tap("Sports"); delay(1_000); s.reach("Tennis 1"); s.shot("15_filter"); s.tap("Tennis 1"); delay(800); s.back(); delay(1_000); s.shot("16_guide"); s.must(s.find("Court and Field", 3_000) != null && s.gone("Goal Line"), "only tennis in the guide") }
                s.step("Hebrew") { language("iw"); s.shot("17_he"); language("en") }
            }
        } finally { tv.edit { it.copy(guideCategory = null, guideSport = null) }; for (l in tv.lists.value) tv.remove(l.id); c.user.setAppLanguage(""); server.close(); runCatching { scenario.close() } }
        s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty())
    }

    private fun texts(): String { s.dev.wait(Until.hasObject(By.textContains("a")), 3_000); return runCatching { s.dev.currentPackageName + ": " + s.dev.findObjects(By.textContains("")).mapNotNull { o -> runCatching { o.text }.getOrNull() }.joinToString(" | ").take(400) }.getOrElse { it.toString() } }
}
