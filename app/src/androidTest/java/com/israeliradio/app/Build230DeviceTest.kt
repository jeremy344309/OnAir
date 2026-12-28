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
import com.israeliradio.app.playback.NowPlaying
import com.israeliradio.app.playback.PlaybackService
import com.israeliradio.app.songid.SongIdMode
import com.israeliradio.app.songinfo.Person
import com.israeliradio.app.songinfo.PersonInfo
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.songinfo.normalizeName
import com.israeliradio.app.tv.TvPrefs
import com.israeliradio.app.ui.PlayerLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 2.3 on a phone: the real player with invented people (their faces are drawn), Home, search and every page of the settings. */
@RunWith(AndroidJUnit4::class)
class Build230DeviceTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val s = Screen(ctx, "230")
    private val c get() = ctx.container
    private lateinit var server: TestTv
    private lateinit var controller: MediaController
    private val harbor get() = Station("custom:harbor", "Harbor FM", streams = listOf("${server.base}/harbor.mp3"))
    private val second get() = Station("custom:north", "Radio North", streams = listOf("${server.base}/north.mp3"))

    private suspend fun until(ms: Long, ok: suspend () -> Boolean): Boolean { val t = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < t) { if (ok()) return true; delay(150) }; return false }
    private suspend fun <T> main(f: suspend () -> T): T = withContext(Dispatchers.Main) { f() }
    private suspend fun language(tag: String) { c.user.setAppLanguage(tag); s.ins.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags(tag)) }; delay(3_000) }
    private fun song(title: String, artist: String, words: List<String> = emptyList(), music: List<String> = emptyList(), album: String? = "Small Harbor") =
        SongInfo(artist, title, year = 2019, album = album, artworkUrl = "${server.base}/face/4", lyricists = words.map { Person(it) }, composers = music.map { Person(it) }, complete = true)
    private suspend fun plays(x: SongInfo?, host: String? = "Yael Stern", program: String? = "Morning on the Pier") = main { c.nowPlaying.value = NowPlaying("custom:harbor", program = program, host = host, song = x) }
    /** Names of the people whose pictures are on the screen. */
    private fun shown(): List<String> { s.fresh(); return s.dev.findObjects(By.descContains(", picture")).mapNotNull { o -> runCatching { o.contentDescription.substringBefore(",") }.getOrNull() } }

    @Test fun phone() = runBlocking {
        server = TestTv(s.ins.context.assets.open("audio/one.mp3").use { it.readBytes() }); s.noUpdates(ctx); c.tvChannels.awaitLoaded(); for (l in c.tvChannels.lists.value) c.tvChannels.remove(l.id); c.tvChannels.edit { TvPrefs() }
        language("en"); c.user.setOpenPlayer(true); c.user.setSongIdMode(SongIdMode.OFF); c.user.setPeoplePhotos(true); c.user.setPlayerLayout(PlayerLayout.ROW); c.user.setSwitch("lyrics_lookup", false)
        // Invented people, known already: nobody is looked for on the internet.
        listOf("Noa Arbel", "Lior Katz", "Dan Peretz", "Yael Stern").forEachIndexed { i, n -> for (k in listOf(normalizeName(n), "host:" + normalizeName(n))) c.people.cachePut(k, PersonInfo(query = k, found = true, qid = "Q$i", nameEn = n, imageUrl = "${server.base}/face/$i", born = "19${60 + i}-05-01", checkedAt = System.currentTimeMillis(), deezerTried = true)) }
        for (n in listOf("Tom Galil", "Mia Holm", "The Lanterns")) c.people.cachePut(normalizeName(n), PersonInfo(query = normalizeName(n), checkedAt = System.currentTimeMillis(), deezerTried = true))
        for (x in listOf(harbor, second)) { c.registry.remember(x); if (!c.user.isFavorite(x.id)) c.user.toggleFavorite(x) }
        val before = c.user.state.value.favorites.map { it.id }.filter { !it.startsWith("custom:") }.also { l -> for (id in l) c.user.removeFavorite(id) }
        val scenario = ActivityScenario.launch(MainActivity::class.java); controller = main { MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))).buildAsync().await() }; delay(3_000)
        try {
            s.step("home and search") { home() }
            s.step("the player's pictures") { pictures() }
            s.step("no flicker") { noFlicker() }
            s.step("people") { people() }
            s.step("a talk show") { talk() }
            s.step("on its side") { sideways() }
            s.step("settings") { settings() }
            s.step("every other window") { windows("en"); windows("he"); language("en") }
            s.step("Hebrew and large text") { looks() }
        } finally {
            s.step("putting things back") {
                s.sh("settings put system font_scale 1.0"); s.dev.setOrientationNatural(); s.dev.unfreezeRotation(); main { controller.stop(); controller.clearMediaItems(); controller.release() }
                for (x in listOf(harbor, second)) c.user.removeFavorite(x.id); for (l in c.tvChannels.lists.value) c.tvChannels.remove(l.id); s.log("favorites taken out for the pictures: ${before.size}"); c.user.resetFavorites()
                c.user.setPlayerLayout(PlayerLayout.ROW); c.user.setOpenPlayer(false); c.user.setSwitch("lyrics_lookup", true); c.user.setSongIdMode(SongIdMode.AUTO); c.user.setLook("NIGHT"); language("en"); c.user.setAppLanguage(""); server.close(); runCatching { scenario.close() }
            }
        }
        s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty())
    }

    private suspend fun home() {
        c.tvChannels.add(server.list(), "Test", null); until(20_000) { c.tvChannels.channels.value.size == 13 }; c.tvChannels.toggleFavorite(c.tvChannels.channels.value.first { it.name.startsWith("Harbor") }.id); c.tvGuide.refreshNow(); until(40_000) { c.tvGuide.nowNext(System.currentTimeMillis()).size >= 6 }; delay(1_500)
        s.shot("01_home"); s.seen("Favorites"); s.seen("On TV now"); val f = s.find("Favorites")?.visibleBounds?.top ?: 0; val t = s.find("On TV now")?.visibleBounds?.top ?: 0; s.must(f in 1 until t, "favorites come first ($f, $t)")
        s.tap("Search"); s.type("harbor"); delay(5_000); s.shot("02_search"); s.seen("TV channels"); s.seen("Harbor TV"); s.back(); if (s.find("Settings", 800) == null) s.back(); s.seen("Settings")
    }

    private suspend fun open() { s.front(); if (s.find("Options", 800) == null) { s.dev.findObject(By.desc("Pause"))?.let { s.dev.click(s.w / 3, it.visibleBounds.centerY()) }; delay(1_500) } }

    private suspend fun pictures() {
        main { controller.setMediaItem(MediaItem.Builder().setMediaId(harbor.id).build()); controller.prepare(); controller.play() }; s.must(until(20_000) { main { controller.isPlaying } }, "the made-up station plays"); delay(2_000); open()
        plays(song("Paper Boats", "Noa Arbel", listOf("Noa Arbel", "Lior Katz", "Tom Galil"), listOf("Dan Peretz"))); s.must(until(8_000) { shown().size == 4 }, "four people under the title: ${shown()}"); s.must(shown() == listOf("Noa Arbel", "Lior Katz", "Dan Peretz", "Yael Stern"), "in their order, the host last: ${shown()}"); delay(800); s.shot("10_ROW")
        s.seen("Other writers"); s.seen("Tom Galil"); s.reach("Wrong song? Check again"); s.seen("Wrong song? Check again"); s.dev.swipe(s.w / 2, s.h * 45 / 100, s.w / 2, s.h * 62 / 100, 30); delay(700); if (s.find("Options", 800) == null) open()
        for (l in PlayerLayout.entries.drop(1) + PlayerLayout.ROW) {
            s.tap("Options"); delay(700); s.tap("Pictures in the player"); delay(900); if (l == PlayerLayout.AROUND) s.shot("11_choice"); s.reach(ctx.getString(l.labelForTest())); s.tap(ctx.getString(l.labelForTest())); s.must(until(3_000) { c.user.playerLayout.value == l }, "$l chosen in the player"); s.back(); delay(4_500)
            s.must(shown().size == l.places, "$l shows ${l.places}: ${shown()}"); if (l != PlayerLayout.ROW) s.shot("12_$l")
        }
    }
    private fun PlayerLayout.labelForTest() = when (this) { PlayerLayout.ROW -> R.string.pic_row; PlayerLayout.AROUND -> R.string.pic_around; PlayerLayout.TILES -> R.string.pic_tiles; PlayerLayout.LIST -> R.string.pic_list; PlayerLayout.DUO -> R.string.pic_duo; PlayerLayout.LARGE -> R.string.pic_large }

    /** From one song to the next: nobody who is shown disappears again before the song is over. */
    private suspend fun noFlicker() {
        plays(song("Seven Streets", "Dan Peretz", listOf("Lior Katz"))); val seen = ArrayList<List<String>>(); val end = System.currentTimeMillis() + 9_000
        delay(500); while (System.currentTimeMillis() < end) { val now = shown(); if (seen.lastOrNull() != now) seen += now; if (seen.size == 2) plays(song("Seven Streets", "Dan Peretz", listOf("Lior Katz"), listOf("Mia Holm"))) }
        s.log("seen: $seen"); s.must("Noa Arbel" !in seen.flatten(), "whoever sang before left with the song"); s.must(seen.last().containsAll(listOf("Dan Peretz", "Lior Katz", "Yael Stern")), "the new ones are there: ${seen.last()}"); s.must(seen.zipWithNext().all { (a, b) -> b.containsAll(a) }, "nobody left and came back"); s.shot("13_next_song")
        plays(song("Nobody Known", "The Lanterns", album = null), host = null); delay(6_000); s.must(shown().isEmpty(), "nobody with a picture: ${shown()}"); s.shot("14_nobody")
    }

    private suspend fun people() {
        plays(song("Paper Boats", "Noa Arbel", listOf("Lior Katz"), listOf("Dan Peretz"))); until(8_000) { shown().size == 4 }
        s.dev.findObject(By.descContains("Noa Arbel, "))?.click(); delay(1_500); s.shot("15_viewer"); s.seen("Follow artist"); s.tap("Follow artist"); s.must(until(3_000) { c.user.state.value.artists.any { it.name == "Noa Arbel" } }, "followed from the picture"); s.tap("Close"); delay(600)
        s.dev.findObjects(By.text("Noa Arbel")).minByOrNull { it.visibleBounds.top }?.click(); delay(900); s.shot("16_artist"); s.tap("Following"); s.must(until(3_000) { c.user.state.value.artists.none { it.name == "Noa Arbel" } }, "and not any more"); s.back()
        c.user.setPeoplePhotos(false); delay(1_500); s.must(shown().isEmpty(), "no photos when they are off"); s.shot("17_photos_off"); s.tap("Options"); delay(600); s.tap("Pictures in the player"); delay(700); s.shot("18_choice_off"); s.seen("Photos of people"); s.back(); delay(500); c.user.setPeoplePhotos(true)
    }

    private suspend fun talk() {
        plays(null, "Yael Stern", "The City at Eight"); s.must(until(9_000) { shown() == listOf("Yael Stern") }, "the host is the picture: ${shown()}"); delay(700); s.shot("19_talk_one")
        plays(null, "Yael Stern, Lior Katz", "The City at Eight"); s.must(until(9_000) { shown().size == 2 }, "two hosts: ${shown()}"); delay(700); s.shot("20_talk_two")
    }

    private suspend fun sideways() {
        plays(song("Paper Boats", "Noa Arbel", listOf("Lior Katz"), listOf("Dan Peretz"))); s.dev.setOrientationLeft(); delay(6_000); s.shot("21_sideways"); s.must(shown().isNotEmpty(), "people beside the cover: ${shown()}"); s.dev.setOrientationNatural(); delay(2_500); s.dev.unfreezeRotation(); s.back(); delay(1_000); s.shot("22_home_playing"); s.must(s.find("Pause", 1_500) != null, "the small bar is on Home too")
    }

    private suspend fun settings() {
        s.front(); if (s.find("Settings", 1_500) == null) s.back(); s.tap("Settings"); delay(900); s.shot("30_settings"); for (t in listOf("Player", "Sound", "TV", "Look and language", "Home and tabs", "Car", "Backup", "Help and updates")) s.seen(t, 1_500)
        for ((p, what) in listOf("Player" to "Picture layout", "Sound" to "Same loudness everywhere", "Look and language" to "Language / שפה", "Home and tabs" to "Use the short Home", "Car" to "Android Auto", "Backup" to "Start over with the first favorites", "Help and updates" to "Share a problem report")) { s.reach(p); s.tap(p); delay(900); s.shot("31_" + p.replace(' ', '_')); s.reach(what); s.back(); s.seen("Backup", 2_500) }
        s.tap("Search settings"); s.type("dark"); delay(700); s.shot("32_search"); s.tap("Theme"); delay(900); s.seen("Language / שפה"); s.back(); s.must(s.find("Search settings", 2_000) != null, "back leads to the search"); s.back(); s.back()
    }

    /** Opens the player from the small bar. (Its button can be drawn anew while it is being read.) */
    private fun bar(button: String, he: Boolean) { repeat(3) { val y = runCatching { s.dev.findObject(By.desc(button))?.visibleBounds?.centerY() }.getOrNull(); if (y != null) { s.dev.click(if (he) s.w * 2 / 3 else s.w / 3, y); return }; Thread.sleep(400) } }

    /** Pictures of the windows that no other step opens. */
    private suspend fun windows(lang: String) {
        language(lang); s.front(); delay(1_000)
        fun r(id: Int) = ctx.createConfigurationContext(android.content.res.Configuration(ctx.resources.configuration).apply { setLocale(java.util.Locale.forLanguageTag(lang)) }).getString(id)
        fun shot(n: String) = s.shot("50_${lang}_$n")
        fun go(id: Int): Boolean = s.tap(r(id))
        go(R.string.tab_home); delay(700); if (s.find(r(R.string.edit_word), 1_000) != null) { go(R.string.edit_word); delay(800); shot("edit_favorites"); s.back() }
        go(R.string.tab_radio); delay(900); shot("radio"); if (s.reach(r(R.string.countries))) { go(R.string.see_all); delay(1_500); shot("countries"); s.back() }
        go(R.string.tab_media); delay(700); shot("media"); for (p in listOf(R.string.my_files, R.string.recordings, R.string.saved_songs, R.string.my_listening, R.string.followed_artists)) { go(p); delay(1_000); shot("media_" + ctx.resources.getResourceEntryName(p)); s.back() }
        // The player's other pages and sheets.
        bar(r(R.string.pause), lang == "he"); delay(1_500); plays(song("Paper Boats", "Noa Arbel", listOf("Lior Katz"), listOf("Dan Peretz"))); delay(3_500)
        go(R.string.lyrics); delay(1_500); shot("lyrics"); go(R.string.ptab_insights); delay(1_500); shot("insights"); go(R.string.ptab_song); delay(600)
        for (p in listOf(R.string.eq_title, R.string.quality_title, R.string.info_title, R.string.viz_title)) { go(R.string.player_options); delay(700); if (p == R.string.eq_title) shot("more"); go(p); delay(1_000); shot("more_" + ctx.resources.getResourceEntryName(p)); s.back(); delay(400) }
        if (s.find("Small Harbor", 1_000) != null) { s.tap("Small Harbor"); delay(2_000); shot("album"); s.back() }; s.back(); delay(600)
        // The deeper pages of the settings and of TV.
        go(R.string.tab_home); go(R.string.tab_settings); delay(700); s.reach(r(R.string.set_help)); go(R.string.set_help); delay(600); for (p in listOf(R.string.diag_send, R.string.terms_title, R.string.about_onair)) { go(p); delay(800); shot("help_" + ctx.resources.getResourceEntryName(p)); s.back() }; s.back(); s.back()
        go(R.string.tab_tv); delay(800); go(R.string.tv_settings); delay(800); shot("tv_settings"); for (p in listOf(R.string.channel_lists, R.string.arrange_channels, R.string.tv_guide, R.string.watching, R.string.check_channels)) { go(p); delay(800); shot("tv_" + ctx.resources.getResourceEntryName(p)); s.back() }; s.back()
    }

    private suspend fun looks() {
        for ((lang, scale, look) in listOf(Triple("he", "1.0", "NIGHT"), Triple("en", "1.3", "RETRO"), Triple("he", "1.3", "DAY"), Triple("en", "2.0", "STUDIO"), Triple("en", "1.0", "NEON"), Triple("he", "1.0", "BLOCKS"), Triple("en", "1.0", "SEA"))) {
            val n = "40_${lang}_${scale}_$look"; s.sh("settings put system font_scale $scale"); c.user.setLook(look); s.front(); language(lang); s.front(); delay(1_200); fun t(e: String, h: String) = if (lang == "he") h else e
            s.tap(t("Home", "בית")); delay(700); s.shot("${n}_home")
            bar(t("Pause", "השהיה"), lang == "he"); delay(1_500); plays(song("Paper Boats", "Noa Arbel", listOf("Lior Katz"), listOf("Dan Peretz"))); delay(5_500); s.shot("${n}_player"); if (s.find(t("Options", "אפשרויות"), 1_500) != null) s.back()
            s.tap(t("Settings", "הגדרות")); delay(800); s.shot("${n}_settings"); s.tap(t("Player", "נגן")); delay(800); s.shot("${n}_settings_player"); s.back(); s.back()
        }
        s.sh("settings put system font_scale 1.0"); c.user.setLook("NIGHT"); language("en")
    }
}
