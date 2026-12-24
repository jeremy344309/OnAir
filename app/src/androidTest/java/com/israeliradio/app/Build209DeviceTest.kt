package com.israeliradio.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.israeliradio.app.data.ListeningPeriod
import com.israeliradio.app.playback.PlaybackService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The screens and features of 2.0.9 on a real Android. Unlike DeviceCheckTest this one fails: every
 * button that can't be found and every page in the wrong language is a problem, and one problem is
 * enough. What depends on the internet (a station that is down) is only written to the report.
 */
@RunWith(AndroidJUnit4::class)
class Build209DeviceTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val dev = UiDevice.getInstance(ins)
    private val out = File(ctx.getExternalFilesDir(null), "check").apply { mkdirs() }
    private val report = StringBuilder()
    private val problems = ArrayList<String>()
    private val w get() = dev.displayWidth
    private val h get() = dev.displayHeight

    private fun log(s: String) { report.append(s).append('\n'); File(out, "report_209.txt").writeText(report.toString()) }
    private fun problem(s: String) { problems += s; log("PROBLEM: $s"); shot("P${problems.size}") }
    private fun must(ok: Boolean, s: String): Boolean { if (ok) log("ok: $s") else problem(s); return ok }
    private fun shot(name: String) { runCatching { ins.uiAutomation.takeScreenshot()?.let { b -> File(out, "209_$name.png").outputStream().use { o -> b.compress(Bitmap.CompressFormat.PNG, 90, o) } } } }
    private fun sh(cmd: String): String = dev.executeShellCommand(cmd)
    private fun one(s: BySelector, ms: Long = 4_000): UiObject2? = dev.wait(Until.findObject(s), ms)

    /** (Android 14 keeps old copies of a screen for tests; ask for the current one.) */
    private fun fresh() { if (android.os.Build.VERSION.SDK_INT >= 34) runCatching { ins.uiAutomation.clearCache() } }
    private fun find(text: String, ms: Long = 4_000): UiObject2? = fresh().let {
        one(By.text(text), ms) ?: one(By.desc(text), 500) ?: one(By.textContains(text), 500) ?: one(By.descContains(text), 500) }
    /** Taps something that has to be there. */
    private fun tap(text: String, ms: Long = 4_000): Boolean {
        repeat(2) { val o = find(text, ms); if (o != null && runCatching { o.click() }.isSuccess) { dev.waitForIdle(1_500); return true } }
        problem("\"$text\" not on screen"); return false
    }
    private fun seen(text: String, ms: Long = 5_000) = must(find(text, ms) != null, "shows \"$text\"")
    private fun up(px: Float = .45f) { dev.swipe(w / 2, (h * .75f).toInt(), w / 2, (h * (.75f - px)).toInt(), 25); Thread.sleep(700) }
    private fun down(px: Float = .45f) { dev.swipe(w / 2, (h * .3f).toInt(), w / 2, (h * (.3f + px)).toInt(), 25); Thread.sleep(700) }
    /** Scrolls until it is on screen (above the bottom bar). */
    private fun reach(text: String, tries: Int = 9): Boolean {
        repeat(tries) { val o = find(text, 700); if (o != null && runCatching { o.visibleBounds }.getOrDefault(Rect()).let { it.height() > 0 && it.centerY() < h * .82f }) return true; up(.3f) }
        return false
    }
    /** Out of the full player, to the tabs. */
    private fun tabs() { front(); repeat(3) { if (find("Close the player", 700) == null && find("סגירת הנגן", 300) == null) return; back() } }
    private fun back() { dev.pressBack(); Thread.sleep(1_200) }
    private fun front() { ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)); Thread.sleep(1_500) }

    /** Everything readable on screen now (this app only). */
    private fun texts(): List<String> = runCatching { dev.findObjects(By.pkg(ctx.packageName)).flatMap { o -> runCatching { listOfNotNull(o.text, o.contentDescription) }.getOrDefault(emptyList()) } }.getOrDefault(emptyList()).filter { it.isNotBlank() }.distinct()

    private lateinit var controller: MediaController
    private suspend fun play(id: String) = withContext(Dispatchers.Main) { controller.setMediaItem(MediaItem.Builder().setMediaId(id).build()); controller.prepare(); controller.play() }
    private suspend fun <T> player(f: Player.() -> T): T = withContext(Dispatchers.Main) { controller.f() }
    private suspend fun until(ms: Long, ok: suspend () -> Boolean): Boolean { val t = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < t) { if (ok()) return true; delay(500) }; return ok() }

    private fun openPlayer(he: Boolean = false) {
        front()
        if (find(if (he) "סגירת הנגן" else "Close the player", 500) != null) return
        tap(if (he) "רדיו" else "Radio")
        val o = find(if (he) "פתיחת הנגן" else "Open the player", 3_000)
        if (o != null) o.click() else {
            val b = (one(By.desc(if (he) "השהיה" else "Pause"), 2_000) ?: one(By.desc(if (he) "ניגון" else "Play"), 1_000))?.visibleBounds
            if (b == null) { problem("mini player not found"); return }
            // Left of the play button in English, right of it in Hebrew.
            dev.click(if (he) (b.right + w) / 2 else b.left / 2, b.centerY())
        }
        Thread.sleep(2_000)
    }

    private suspend fun language(tag: String) {
        ctx.container.user.setAppLanguage(tag)
        ins.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags(tag)) }
        delay(3_500)
    }

    @Test
    fun newFeatures() = runBlocking {
        val c = ctx.container
        until(120_000) { runCatching { java.net.InetAddress.getByName("lrclib.net") }.isSuccess }
        // A folder like one on a phone: two tagged songs, one with words beside it, and one without any tags.
        for (n in listOf("one.mp3", "one.lrc", "two.mp3", "three.ogg")) {
            val f = File(ctx.getExternalFilesDir(null), n); ins.context.assets.open("audio/$n").use { i -> f.outputStream().use { i.copyTo(it) } }
            sh("mkdir -p /sdcard/Music/OnAirTest"); sh("cp ${f.path} /sdcard/Music/OnAirTest/$n"); f.delete()
        }
        log("files: " + sh("ls -la /sdcard/Music/OnAirTest").replace("\n", " | "))
        language("en")
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        controller = withContext(Dispatchers.Main) { MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))).buildAsync().await() }
        try {
            step("home") { home() }
            step("country") { country() }
            step("files") { files() }
            step("insights") { insights(false) }
            step("lyrics") { lyrics() }
            step("sound") { sound() }
            step("artists") { artists() }
            step("listening") { listening() }
            step("bars") { looks() }
            step("shortcuts") { shortcuts() }
            step("radio lyrics") { radioLyrics() }
            step("hebrew") { hebrew() }
        } finally {
            sh("settings put system font_scale 1.0")
            language("en"); ins.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.getEmptyLocaleList()) }
            c.user.setAppLanguage("")
            withContext(Dispatchers.Main) { controller.stop(); controller.release() }
            sh("rm -rf /sdcard/Music/OnAirTest")
            val t = System.currentTimeMillis(); runCatching { scenario.close() }.onFailure { log("closing: $it") }; log("closed in ${System.currentTimeMillis() - t} ms")
        }
        log("== done, ${problems.size} problems")
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    private suspend fun step(name: String, f: suspend () -> Unit) {
        val t = System.currentTimeMillis(); log("== $name")
        runCatching { f() }.onFailure { problem("$name stopped: ${it.stackTraceToString().take(500)}") }
        log("   (${(System.currentTimeMillis() - t) / 1000} s)")
    }

    private suspend fun home() {
        shot("01_home_first")
        val d = ctx.container.discover
        for (col in com.israeliradio.app.data.COLLECTIONS) {
            val id = col.id; val t = System.nanoTime(); val l = runCatching { d.collection(col) }.getOrNull().orEmpty(); val ms = (System.nanoTime() - t) / 1_000_000
            must(l.size >= 8 && ms < 1_500, "collection $id: ${l.size} stations in $ms ms: ${l.take(4).joinToString { it.name }}")
        }
        val tr = runCatching { d.trending() }.getOrNull().orEmpty(); must(tr.size >= 6, "trending: ${tr.size}: ${tr.take(8).joinToString { it.name }}")
        tap("Home"); delay(2_500)
        repeat(4) { i -> shot("02_home_$i"); up() }
        repeat(6) { down() }
    }

    private suspend fun country() {
        val t = System.nanoTime()
        val p = runCatching { ctx.container.discover.countryPage("UG") }.getOrNull()
        must(p != null && p.top.size >= 8 && p.sections.size >= 3, "Uganda in ${(System.nanoTime() - t) / 1_000_000} ms: top=${p?.top?.take(8)?.joinToString { it.name }} | ${p?.sections?.joinToString { "${it.kind} ${it.stations.size}: " + it.stations.take(4).joinToString { s -> s.name } }}")
        // How many of the top ones really play.
        var ok = 0; val bad = ArrayList<String>()
        for (s in p?.top.orEmpty().take(8)) {
            ctx.container.registry.remember(s); play(s.id)
            if (until(12_000) { player { isPlaying } }) ok++ else bad += s.name
        }
        log("  plays: $ok of 8, not: $bad"); must(ok >= 5, "at least 5 of Uganda's top 8 play ($ok)")
        player { stop() }
        tabs(); tap("Radio"); delay(1_000)
        if (reach("Countries")) {
            val y = find("Countries")!!.visibleBounds.centerY()
            dev.findObjects(By.text("See all")).minByOrNull { kotlin.math.abs(it.visibleBounds.centerY() - y) }?.click() ?: problem("no See all at Countries"); delay(2_500)
            one(By.clazz("android.widget.EditText"), 3_000)?.let { it.click(); it.text = "Ugan" } ?: problem("no search on Countries")
            delay(1_500); dev.pressBack(); delay(800); fresh()
            one(By.textContains("Uganda").clazz("android.widget.TextView"), 4_000)?.click() ?: problem("Uganda not in the list")
            delay(5_000); shot("03_uganda"); seen("Most popular"); up(); shot("03b_uganda"); up(); shot("03c_uganda")
            repeat(5) { down() }
            tap("See all"); delay(1_500); shot("03d_uganda_all"); back(); back(); back()
            // The same from the search box, in one step.
            tabs(); tap("Radio"); one(By.clazz("android.widget.EditText"), 3_000)?.let { it.click(); it.text = "Uganda" }; delay(3_000); shot("03e_search"); seen("Open the country's page"); one(By.clazz("android.widget.EditText"), 1_000)?.text = ""; dev.pressBack()
        } else problem("Countries not found on Stations")
    }

    private suspend fun files() {
        tabs(); tap("My media"); delay(1_000); tap("My files"); delay(1_500); shot("04_files_empty")
        tap("Add a folder"); delay(3_500); shot("04b_picker")
        // Android's own folder screen: opens at the top or in the last place.
        fun pick(t: String, ms: Long = 2_500) = one(By.text(t).pkg(java.util.regex.Pattern.compile(".*documentsui.*")), ms)?.let { it.click(); Thread.sleep(1_800); true } ?: false
        if (!pick("Music")) { one(By.desc("Show roots"), 2_000)?.click(); Thread.sleep(1_500); one(By.textContains("Android SDK"), 2_000)?.click(); Thread.sleep(1_500); pick("Music") }
        pick("OnAirTest"); shot("04c_picker")
        (one(By.text("USE THIS FOLDER"), 3_000) ?: one(By.textContains("se this folder"), 1_000))?.click() ?: problem("Android's folder screen has no \"Use this folder\"")
        (one(By.text("ALLOW"), 4_000) ?: one(By.text("Allow"), 1_000))?.click() ?: problem("no \"Allow\" for the folder")
        until(20_000) { ctx.container.localFiles.files.value.size == 3 }; delay(1_500)
        val l = ctx.container.localFiles.files.value
        must(l.size == 3, "3 files found (${l.size})"); shot("05_files")
        seen("First Test Song"); must(find("three", 1_000) != null, "the untagged file has its file name")
        tap("First Test Song"); must(until(10_000) { player { isPlaying } }, "a tagged file plays"); delay(3_000)
        shot("05b_file_player")
        must(player { mediaMetadata.title?.toString() } == "First Test Song", "title from the tags: ${player { mediaMetadata.title }}")
        // The whole file is read ahead: complete long before the song has ended.
        val t = System.currentTimeMillis()
        must(until(70_000) { ctx.container.music.state.value.summary?.ready == true }, "insights of a file ready in ${(System.currentTimeMillis() - t) / 1000} s")
        log("  music: " + ctx.container.music.state.value.summary?.let { s -> "secs=${s.seconds} bpm=${s.bpm} key=${s.key?.name()} chords=${s.chords} styles=${s.styles.take(3).map { it.label }} inst=${s.instruments.take(4).map { it.label }}" })
        val s = ctx.container.music.state.value.summary
        must(s?.bpm != null && kotlin.math.abs(s.bpm!!.toFloat() - 120f) < 4 || s?.bpm != null && kotlin.math.abs(s.bpm!!.toFloat() - 60f) < 3, "tempo of the test song is 120 (${s?.bpm})")
    }

    private val heb = Regex("[\\u05D0-\\u05EA]{2,}")
    private val latinWords = Regex("[A-Za-z]{3,}(?: [A-Za-z]{2,}){3,}")

    /** Opens every label and instrument, and checks that each page is in one language. */
    private suspend fun insights(he: Boolean) {
        val until0 = until(60_000) { ctx.container.music.state.value.summary?.ready == true }
        must(until0, "insights ready")
        player { repeatMode = Player.REPEAT_MODE_ONE; play() }
        openPlayer(he)
        val title = if (he) "תובנות מוזיקה" else "Music insights"; val tab = if (he) "תובנות" else "Insights"
        one(By.text(tab), 3_000)?.click() ?: problem("no $tab tab"); delay(1_200)
        if (!must(find(title) != null, "insights in the player")) return
        shot("06_card_$he")
        // (The one inside the page, not "More" at the top of the player.)
        dev.findObjects(By.textStartsWith(if (he) "עוד" else "More")).maxByOrNull { it.visibleBounds.top }?.takeIf { it.visibleBounds.top > h * .25f }?.let { runCatching { it.click() }; delay(900) }
        shot("06b_card_all_$he")
        val wanted = if (he) listOf("סגנון: ", "מצב רוח: ", "קצב: ", "סולם: ", "אקורדים: ", "צליל: ") else listOf("Style: ", "Mood: ", "Tempo: ", "Key: ", "Chords: ", "Sound: ")
        val s = ctx.container.music.state.value.summary
        val names = com.israeliradio.app.analysis.InstrumentGroup.entries.filter { (s?.groupLevels?.get(it) ?: 0f) > .2f }.map { com.israeliradio.app.analysis.MusicText.group(it, he) }
        log("  instruments: $names")
        must(names.isNotEmpty(), "instruments found")
        for ((i, k) in (wanted + names.take(3)).withIndex()) {
            fresh(); val o = one(By.descStartsWith(k), 2_500)
            if (o == null) { if (k.startsWith("Sound") || k.startsWith("צליל") || k.startsWith("Mood") || k.startsWith("מצב")) log("  no \"$k\" for this song") else problem("no \"$k\" label (he=$he)"); continue }
            runCatching { o.click() }; delay(2_500); shot("07_${if (he) "he" else "en"}_$i")
            val t = texts()
            pageLanguage(t, he, k)
            up(.35f); shot("07_${if (he) "he" else "en"}_${i}b"); pageLanguage(texts(), he, "$k (lower half)")
            back()
            if (!must(find(title, 2_500) != null, "back from \"$k\" to the player")) openPlayer(he).also { one(By.text(tab), 2_000)?.click() }
        }
        // The details page, from the card's title.
        find(title, 2_000)?.click(); delay(2_500); shot("08_details_$he"); pageLanguage(texts(), he, "details"); up(); shot("08b_details_$he"); pageLanguage(texts(), he, "details, lower half"); back()
    }

    private fun pageLanguage(t: List<String>, he: Boolean, page: String) {
        if (t.size < 3) { problem("page \"$page\" is empty"); return }
        // A Hebrew page may hold names of styles, chords and Wikipedia's words in English; whole English sentences are wrong.
        val bad = if (he) t.filter { latinWords.containsMatchIn(it) && !heb.containsMatchIn(it) } else t.filter { heb.containsMatchIn(it) }
        must(bad.isEmpty(), "\"$page\" is in one language" + if (bad.isEmpty()) "" else ": ${bad.take(3).map { it.take(80) }}")
    }

    private suspend fun lyrics() {
        val f = ctx.container.localFiles.files.value.first { it.name.startsWith("one") }
        front(); play(f.id); until(8_000) { player { isPlaying } }; player { repeatMode = Player.REPEAT_MODE_OFF; seekTo(5_000) }
        openPlayer(); tap("Lyrics"); delay(2_000); shot("09_lyrics")
        seen("Moving with the song"); log("  words from: " + ctx.container.localFiles.files.value.size)
        // The line in the middle is the one being sung.
        for (sec in listOf(12, 30)) {
            player { seekTo(sec * 1000L) }; delay(1_600)
            val pos = player { currentPosition } / 1000.0; val want = (pos / 3).toInt()
            val now = dev.findObjects(By.descContains("test line number")).mapNotNull { it.contentDescription } + dev.findObjects(By.textContains("test line number")).filter { runCatching { it.isSelected }.getOrDefault(false) }.mapNotNull { it.text }
            log("  at $pos s: marked=$now"); shot("09_lyrics_$sec")
            must(find("test line number $want", 1_500) != null, "line $want is on screen at $pos s")
        }
        // Tapping a line plays from it.
        one(By.textContains("test line number 12"), 2_000)?.let { it.click(); delay(700); val p = player { currentPosition }; must(p in 35_000..39_500, "tapping line 12 plays from it ($p)") } ?: problem("line 12 not on screen")
        back()
    }

    private suspend fun sound() {
        val l = ctx.container.localFiles.files.value.sortedBy { it.name }
        // Gapless: from one song to the next without a stop (repeat off, two songs in a row).
        val changes = java.util.Collections.synchronizedList(ArrayList<String>())
        val lis = object : Player.Listener {
            override fun onPlaybackStateChanged(s: Int) { changes += "state$s" }
            override fun onMediaItemTransition(m: MediaItem?, r: Int) { changes += "next:${m?.mediaId?.takeLast(7)}/$r" }
        }
        withContext(Dispatchers.Main) { controller.addListener(lis) }
        tabs(); tap("My media"); tap("My files"); delay(1_200); tap("First Test Song"); until(8_000) { player { isPlaying } }
        log("  queue: ${player { mediaItemCount }}")
        must(player { mediaItemCount } >= 2, "the other files follow in the queue")
        player { seekTo((duration - 4_000).coerceAtLeast(0)) }; delay(1_500); changes.clear()
        delay(7_000); log("  end of a song: $changes")
        must(changes.any { it.startsWith("next") } && changes.none { it == "state2" || it == "state4" }, "the next song starts without a stop")
        withContext(Dispatchers.Main) { controller.removeListener(lis) }
        tabs(); tap("Home"); tap("Settings"); delay(1_000); if (must(reach("Equalizer"), "Equalizer in Settings")) { tap("Equalizer"); delay(1_500); shot("10_equalizer"); back() }
        // Sounds like this.
        player { pause() }; runCatching { kotlinx.coroutines.withTimeout(120_000) { ctx.container.fileScanner.run() } }.onFailure { problem("scan: $it") }
        must(ctx.container.soundPrints.count.value == l.size, "all files described (${ctx.container.soundPrints.count.value})")
        front(); play(l.first().id); delay(2_500); openPlayer(); tap("Insights"); if (must(reach("Files that sound like this"), "similar files button")) { tap("Files that sound like this"); delay(2_500); shot("11_similar"); seen("Sounds like this"); back() }
        back(); tabs(); tap("My media"); tap("My files"); delay(1_000); tap("By mood, tempo and key"); delay(2_000); shot("11b_by_sound"); tap("Fast"); delay(800); shot("11c_fast"); back()
    }

    private suspend fun artists() {
        play(ctx.container.localFiles.files.value.first { it.name.startsWith("one") }.id); player { repeatMode = Player.REPEAT_MODE_ONE }; delay(2_500)
        openPlayer(); tap("Song"); reach("Follow artist", 3); val f = find("Follow artist", 1_000)
        if (f == null) problem("no Follow button at the artist") else { f.click(); delay(1_200); must(ctx.container.user.state.value.artists.size == 1, "artist followed"); shot("12_followed") }
        back(); tabs(); tap("My media"); tap("My media"); delay(800); tap("Artists you follow"); delay(1_000); shot("12b_artists"); seen("OnAir Test Band"); back()
    }

    private suspend fun listening() {
        player { repeatMode = Player.REPEAT_MODE_OFF }
        until(20_000) { ctx.container.listening.summary(ListeningPeriod.ALL).songs.isNotEmpty() }
        val s = ctx.container.listening.summary(ListeningPeriod.ALL)
        must(s.songs.any { it.item.title == "First Test Song" }, "My listening counted: ${s.songs.map { it.item.title + "×" + it.times }} ${s.seconds} s, styles=${s.styles.map { it.item }}, moods=${s.moods.map { it.item }}")
        tabs(); tap("My media"); tap("My media"); delay(800); tap("My listening"); delay(1_500); shot("13_listening"); seen("Top songs"); up(); shot("13b_listening"); down(); find("This month")?.click(); delay(800); dev.swipe(w - 60, find("This month")!!.visibleBounds.centerY(), 80, find("This month")!!.visibleBounds.centerY(), 20); delay(700); tap("All"); delay(600); back()
    }

    private suspend fun looks() {
        val u = ctx.container.user
        for (look in com.israeliradio.app.ui.theme.Look.entries) {
            u.setLook(look.name); delay(1_500); tabs(); tap("Radio"); delay(900); shot("14_${look.name.lowercase()}_stations"); tap("Home"); tap("Settings"); delay(900); shot("14_${look.name.lowercase()}_settings")
        }
        openPlayer(); shot("14_player"); u.setLook("WALLPAPER"); delay(1_200)
        // The player closes by pulling it down and the small bar takes over.
        dev.swipe(w / 2, (h * .2f).toInt(), w / 2, (h * .85f).toInt(), 12); delay(1_800); shot("14_closed"); must(find("Close the player", 700) == null, "the player closes by pulling it down")
    }

    private suspend fun shortcuts() {
        player { stop() }; val fav = ctx.container.catalog.byId("galgalatz")!!
        val list = androidx.core.content.pm.ShortcutManagerCompat.getDynamicShortcuts(ctx)
        must(list.isNotEmpty(), "shortcuts: ${list.map { it.shortLabel }}")
        list.firstOrNull()?.let { s -> ctx.startActivity(s.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); must(until(20_000) { player { currentMediaItem?.mediaId == s.id.removePrefix("play:") && isPlaying } }, "a shortcut starts playing (${player { currentMediaItem?.mediaId }})") }
        sh("cmd statusbar add-tile ${ctx.packageName}/com.israeliradio.app.playback.PlayTile"); delay(1_500)
        sh("cmd statusbar expand-settings"); delay(2_500); shot("15_tile"); sh("cmd statusbar collapse"); delay(1_000)
        val before = player { playWhenReady }; sh("cmd statusbar click-tile ${ctx.packageName}/com.israeliradio.app.playback.PlayTile")
        must(until(8_000) { player { playWhenReady } != before }, "the tile turns ${if (before) "off" else "on"} (${fav.id})")
        player { stop() }
    }

    /** A real song on a real station: needs the internet and luck, so nothing here is a problem unless it breaks. */
    private suspend fun radioLyrics() {
        front(); play("fm100"); until(20_000) { player { isPlaying } }; delay(25_000)
        val n = ctx.container.nowPlaying.value; log("  fm100: ${n?.song?.let { it.artist + " – " + it.title }} from ${n?.songSource}")
        if (n?.song == null) return
        openPlayer(); if (find("Lyrics") != null) { tap("Lyrics"); delay(3_000); shot("16_radio_lyrics"); delay(17_000); shot("16b_radio_lyrics"); log("  " + texts().filter { it.length > 8 }.take(8)); back() }
    }

    private suspend fun hebrew() {
        val f = ctx.container.localFiles.files.value.first { it.name.startsWith("one") }
        language("he"); play(f.id); delay(2_000); tabs()
        must(find("בית", 5_000) != null, "the app is in Hebrew")
        tabs(); for (t in listOf("בית", "רדיו", "טלוויזיה", "לוח", "ספרייה")) { tap(t); delay(1_500); shot("17_he_$t".map { if (it in 'א'..'ת') ('a' + (it - 'א') % 26) else it }.joinToString("")) }
        // The file without tags has no language of its own, so its insights follow the app: Hebrew.
        play(ctx.container.localFiles.files.value.first { it.name.startsWith("three") }.id); delay(2_500)
        insights(true)
        sh("settings put system font_scale 1.5"); delay(3_000); tabs()
        for ((i, t) in listOf("בית", "רדיו", "טלוויזיה", "לוח", "ספרייה").withIndex()) { tap(t); delay(1_500); shot("18_large_$i") }
        openPlayer(true); shot("18_large_player"); one(By.text("תובנות"), 2_000)?.click(); delay(1_500); shot("18_large_insights")
        // Tab names are whole words also in large text.
        back(); front(); for (t in listOf("בית", "רדיו", "טלוויזיה", "לוח", "ספרייה")) must(one(By.text(t), 1_500) != null, "tab \"$t\" in large text")
    }
}
