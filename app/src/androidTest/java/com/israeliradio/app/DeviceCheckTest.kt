package com.israeliradio.app

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import androidx.media3.common.MediaItem
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.israeliradio.app.playback.PlaybackService
import com.israeliradio.app.songinfo.RawSong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Runs on an emulator in GitHub Actions: exercises logos, song lookups, album
 * art and real playback, takes screenshots, and writes a report. What depends on
 * the internet is only reported; a button or page that can't be found fails the test.
 */
@RunWith(AndroidJUnit4::class)
class DeviceCheckTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val out = File(ctx.getExternalFilesDir(null), "check").apply { deleteRecursively(); mkdirs() }
    private val report = StringBuilder()
    /** Steps that couldn't be done because something wasn't on screen: any of them fails the test at the end. */
    private val missing = ArrayList<String>()
    /** (Android 14 keeps old copies of the screen for tests.) */
    private fun fresh() { if (android.os.Build.VERSION.SDK_INT >= 34) runCatching { InstrumentationRegistry.getInstrumentation().uiAutomation.clearCache() } }

    private fun log(s: String) { report.append(s).append('\n'); File(out, "report.txt").writeText(report.toString()) }

    // (Separate functions: the main test method is close to Java's size limit for one method.)
    private fun logoChecks() {
        log("== logos")
        // Built-in stations use the logo tiles inside the app; check each one opens as the car would ask for it.
        for (st in ctx.container.catalog.stations) {
            val uri = com.israeliradio.app.playback.ArtworkProvider.artworkUri(ctx, st)
            val size = runCatching { ctx.contentResolver.openInputStream(uri!!)!!.use { it.readBytes().size } }
            log("logo ${st.id}: " + (size.getOrNull()?.let { "OK $it bytes" } ?: "FAIL ${size.exceptionOrNull()}"))
        }
    }

    private suspend fun singerArtCheck(photos: List<android.net.Uri>) {
        // No album cover: the singer's photo fills the picture, a writer's photo in the corner, the station logo badge on top.
        val singer = runCatching {
            com.israeliradio.app.playback.CarArt.compose(
                ctx, "singer-test", base = photos[1], photos = listOf(photos[0]),
                badge = com.israeliradio.app.playback.ArtworkProvider.artworkUri(ctx, ctx.container.catalog.byId("kan_gimel")!!),
            )?.first
        }.getOrNull()
        singer?.let { u -> ctx.contentResolver.openInputStream(u)?.use { i -> File(out, "27_car_art_singer.png").outputStream().use { it.write(i.readBytes()) } } }
        log("car art singer: $singer")
        // A made-up image link (not signed by the app) must be refused without fetching.
        val forged = android.net.Uri.parse("content://${ctx.packageName}.artwork/img/" + com.israeliradio.app.playback.ArtworkProvider.sha1("https://example.com/x.png") + "?u=https://example.com/x.png")
        log("forged image link refused: " + (runCatching { ctx.contentResolver.openInputStream(forged)?.close() }.isFailure))
    }

    private fun screenshot(name: String) {
        runCatching {
            val bmp: Bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
                ?: run { log("screenshot $name unavailable"); return }
            File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
            log("screenshot $name saved")
        }.onFailure { log("screenshot $name FAILED: $it") }
    }

    @Test
    fun deviceCheck() = runBlocking {
        val c = ctx.container
        // Wait for the emulator's internet connection.
        val t0 = System.currentTimeMillis()
        var online = false
        while (System.currentTimeMillis() - t0 < 120_000) {
            online = runCatching { java.net.InetAddress.getByName("glz.co.il") }.isSuccess
            if (online) break
            delay(2_000)
        }
        log(if (online) "network ready after ${(System.currentTimeMillis() - t0) / 1000}s" else "network NOT ready after 120s (online checks below will fail)")
        logoChecks()

        log("== song lookups")
        for (raw in listOf(RawSong("Gotye", "Somebody That I Used to Know"), RawSong("עומר אדם", "תל אביב"), RawSong("שלמה ארצי", "תרצה"))) {
            val info = runCatching { withTimeoutOrNull(60_000) { c.songs.enrich(raw) {} } }
            val i = info.getOrNull()
            log("song $raw -> " + (i?.let {
                "album=${it.album} year=${it.year} art=${it.artworkUrl != null} lyr=${it.lyricists} com=${it.composers} wr=${it.writers} artistEn=${it.artistEn} artistHe=${it.artistHe}"
            } ?: "FAIL ${info.exceptionOrNull()}"))
            i?.artworkUrl?.let { url ->
                val r = SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(url).build())
                log("  album art load: ${if (r is SuccessResult) "OK" else "FAIL ${(r as? coil3.request.ErrorResult)?.throwable}"}")
            }
        }
        log("kan gimel track now: ${runCatching { c.songs.kanTrack("9") }.getOrNull()}")
        log("kan 88 track now: ${runCatching { c.songs.kanTrack("4") }.getOrNull()}")
        log("glz live: ${runCatching { c.schedules.live(c.catalog.byId("galgalatz")!!)?.segments?.takeLast(2) }.getOrNull()}")

        log("== app screens")
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        delay(8_000)
        screenshot("01_favorites")

        log("== playback")
        val controller = withContext(Dispatchers.Main) {
            MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))).buildAsync().await()
        }
        for (id in listOf("galgalatz", "kan_bet", "kan_gimel", "galatz", "fm103", "fm102", "eco99", "fm100")) {
            withContext(Dispatchers.Main) {
                controller.setMediaItem(MediaItem.Builder().setMediaId(id).build())
                controller.prepare(); controller.play()
            }
            var ok = false
            val t0 = System.currentTimeMillis()
            while (System.currentTimeMillis() - t0 < 30_000) {
                delay(100)
                if (withContext(Dispatchers.Main) { controller.isPlaying }) { ok = true; break }
            }
            val secs = String.format(java.util.Locale.US, "%.1f", (System.currentTimeMillis() - t0) / 1000.0)
            delay(if (id == "galgalatz") 25_000 else 6_000)
            val (title, artist, err) = withContext(Dispatchers.Main) {
                Triple(controller.mediaMetadata.title, controller.mediaMetadata.artist, controller.playerError?.errorCodeName)
            }
            log("play $id: ${if (ok) "PLAYING after ${secs}s" else "NOT PLAYING ($err)"} | title=$title | artist=$artist | uri=${withContext(Dispatchers.Main) { controller.currentMediaItem?.localConfiguration?.uri }}")
            if (id == "galgalatz") {
                screenshot("02_playing_galgalatz")
                // Open the full player by tapping the mini player (just above the bottom navigation).
                // Home shows a large card instead of the small bar: go to Stations first.
                val dm = ctx.resources.displayMetrics
                val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
                runCatching { androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).wait(Until.findObject(By.text("Stations")), 3_000)?.click() }
                delay(2_000)
                ua.executeShellCommand("input tap ${dm.widthPixels / 3} ${(dm.heightPixels * 0.875).toInt()}").close()
                delay(4_000)
                screenshot("04_full_player")
                ua.executeShellCommand("input swipe ${dm.widthPixels / 2} ${(dm.heightPixels * 0.62).toInt()} ${dm.widthPixels / 2} ${(dm.heightPixels * 0.2).toInt()} 400").close()
                delay(2_000)
                screenshot("05_full_player_scrolled")
                ua.executeShellCommand("input keyevent KEYCODE_BACK").close()
                delay(1_500)
            }
        }
        log("== switching again (warm)")
        for (id in listOf("galgalatz", "kan_bet", "kan_gimel", "galatz", "fm103", "fm102", "eco99", "fm100")) {
            withContext(Dispatchers.Main) {
                controller.setMediaItem(MediaItem.Builder().setMediaId(id).build())
                controller.prepare(); controller.play()
            }
            val t0 = System.currentTimeMillis()
            var ok = false
            while (System.currentTimeMillis() - t0 < 30_000) {
                delay(100)
                if (withContext(Dispatchers.Main) { controller.isPlaying }) { ok = true; break }
            }
            log("switch $id: ${if (ok) "PLAYING after %.1fs".format((System.currentTimeMillis() - t0) / 1000.0) else "NOT PLAYING"}")
            delay(4_500)
            log("  info $id: ${c.streamInfo.value}")
        }
        delay(2_000)
        screenshot("05_after_switch_to_fm100")
        log("== schedules")
        for (id in listOf("fm102", "fm103")) {
            val st = c.registry[id]!!
            log("schedule $id: now=${runCatching { c.schedules.currentProgram(st) }.getOrElse { it.toString() }} next=${runCatching { c.schedules.nextProgram(st)?.title }.getOrNull()}")
        }
        log("kan gimel song: ${runCatching { c.songs.kanTrack("9") }.getOrElse { it.toString() }}")
        log("kan 88 song: ${runCatching { c.songs.kanTrack("4") }.getOrElse { it.toString() }}")
        log("== song identification (Shazam)")
        for (id in listOf("fm102", "fm100", "eco99")) {
            withContext(Dispatchers.Main) {
                controller.setMediaItem(MediaItem.Builder().setMediaId(id).build())
                controller.prepare(); controller.play()
            }
            var lastSeen: String? = null
            val t0 = System.currentTimeMillis()
            while (System.currentTimeMillis() - t0 < 75_000) {
                delay(1_000)
                val attempt = c.songIdentifier?.lastAttempt
                if (attempt != lastSeen) {
                    lastSeen = attempt
                    log("  $id +${(System.currentTimeMillis() - t0) / 1000}s: $attempt")
                }
                val np = c.nowPlaying.value
                if (np?.stationId == id && np.song?.identifiedBy == "shazam" && np.song?.complete == true) break
            }
            val np = c.nowPlaying.value
            val (title, artist) = withContext(Dispatchers.Main) { controller.mediaMetadata.title to controller.mediaMetadata.artist }
            log("identify $id: song=${np?.song?.let { "${it.artist} - ${it.title} | album=${it.album} year=${it.year} art=${it.artworkUrl != null} by=${it.identifiedBy} dur=${it.durationMs}" }} | car/notification title=$title artist=$artist")
            if (id == "fm102") {
                // Open the full player to show the identified song.
                val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
                val dm = ctx.resources.displayMetrics
                ua.executeShellCommand("input tap ${dm.widthPixels / 3} ${(dm.heightPixels * 0.875).toInt()}").close()
                delay(4_000)
                screenshot("07_shazam_fm102_full_player")
                // Let the stream run a bit so measured data rate is available, then open the info sheet.
                delay(25_000)
                log("  info fm102 (after 25 s): ${c.streamInfo.value}")
                ua.executeShellCommand("input tap ${dm.widthPixels / 2} ${(dm.heightPixels * 0.43).toInt()}").close()
                delay(3_000)
                screenshot("08_station_info")
                ua.executeShellCommand("input swipe ${dm.widthPixels / 2} ${(dm.heightPixels * 0.8).toInt()} ${dm.widthPixels / 2} ${(dm.heightPixels * 0.25).toInt()} 400").close()
                delay(2_000)
                screenshot("09_station_info_scrolled")
                ua.executeShellCommand("input keyevent KEYCODE_BACK").close()
                delay(1_500)
                ua.executeShellCommand("input keyevent KEYCODE_BACK").close()
                delay(1_500)
            }
        }
        log("== people lookups")
        for ((n, alt) in listOf("Bryan Adams" to null, "נעמי שמר" to null, "Uzi Fox" to "עוזי פוקס", "Hi Five" to "היי פייב", "Talma Alyagon" to "תלמה אליגון", "Richard Been Stannard" to null, "Five" to null, "Jim Vallance" to null, "אבנר טואג" to "Avner Tueg", "Avner Tueg" to null)) {
            log("  person $n: ${runCatching { c.people.lookup(n, alt, performer = true) }.getOrElse { it.toString() }}")
        }
        log("== visualizer styles")
        withContext(Dispatchers.Main) {
            controller.setMediaItem(MediaItem.Builder().setMediaId("galgalatz").build())
            controller.prepare(); controller.play()
        }
        delay(25_000)
        c.nowPlaying.value?.song?.let { s ->
            log("  galgalatz song: ${s.artist} - ${s.title} | people=${runCatching { c.people.forSong(s, false) }.getOrElse { it.toString() }}")
        }
        log("  stereo width galgalatz: ${c.audioTap.stereoSideDb} dB | info=${c.streamInfo.value?.channels}")
        // Earlier steps may have left the app; bring it back to the front.
        ctx.startActivity(android.content.Intent(ctx, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        delay(3_000)
        run {
            val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
            val dm = ctx.resources.displayMetrics
            // Starting a station from the app should open the full player by itself.
            delay(2_000)
            // Tap a favorite (Home's top now holds the "now playing" card).
            val tile = runCatching { androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).wait(Until.findObject(By.textContains("Kan Bet")), 3_000) }.getOrNull()
            if (tile != null) runCatching { tile.click() } else ua.executeShellCommand("input tap ${(dm.widthPixels * 0.50).toInt()} ${(dm.heightPixels * 0.5).toInt()}").close()
            delay(6_000)
            screenshot("12_auto_open_full_player")
            ua.executeShellCommand("input swipe ${dm.widthPixels / 2} ${(dm.heightPixels * 0.8).toInt()} ${dm.widthPixels / 2} ${(dm.heightPixels * 0.3).toInt()} 400").close()
            delay(2_000)
            screenshot("13_action_row")
            ua.executeShellCommand("input keyevent KEYCODE_BACK").close()
            delay(1_500)
            ctx.startActivity(android.content.Intent(ctx, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            delay(2_000)
            for (style in listOf(com.israeliradio.app.ui.VisualizerStyle.BARS, com.israeliradio.app.ui.VisualizerStyle.MIRROR,
                com.israeliradio.app.ui.VisualizerStyle.WAVE, com.israeliradio.app.ui.VisualizerStyle.RING)) {
                c.user.setVisualizer(style)
                delay(500)
                ua.executeShellCommand("input tap ${dm.widthPixels / 3} ${(dm.heightPixels * 0.875).toInt()}").close()
                delay(4_000)
                screenshot("10_viz_${style.name.lowercase()}")
                if (style == com.israeliradio.app.ui.VisualizerStyle.BARS) {
                    ua.executeShellCommand("input swipe ${dm.widthPixels / 2} ${(dm.heightPixels * 0.7).toInt()} ${dm.widthPixels / 2} ${(dm.heightPixels * 0.35).toInt()} 400").close()
                    delay(2_500)
                    screenshot("11_people_cards")
                }
                ua.executeShellCommand("input keyevent KEYCODE_BACK").close()
                delay(1_500)
            }
            c.user.setVisualizer(com.israeliradio.app.ui.VisualizerStyle.BARS)
        }
        log("== tunein")
        val found = runCatching { c.directory.search("magic 98.3") }.getOrElse { log("search failed $it"); emptyList() }
        log("search magic 98.3: ${found.take(5).map { it.id + " " + it.name }}")
        found.firstOrNull { it.id.startsWith("ti:") }?.let { st ->
            withContext(Dispatchers.Main) {
                controller.setMediaItem(MediaItem.Builder().setMediaId(st.id).build())
                controller.prepare(); controller.play()
            }
            val t0 = System.currentTimeMillis()
            var ok = false
            while (System.currentTimeMillis() - t0 < 30_000) {
                delay(100)
                if (withContext(Dispatchers.Main) { controller.isPlaying }) { ok = true; break }
            }
            delay(15_000)
            val (title, artist) = withContext(Dispatchers.Main) { controller.mediaMetadata.title to controller.mediaMetadata.artist }
            log("play ${st.name}: ${if (ok) "PLAYING after %.1fs".format((System.currentTimeMillis() - t0 - 15_000) / 1000.0) else "NOT PLAYING"} | title=$title | artist=$artist | uri=${withContext(Dispatchers.Main) { controller.currentMediaItem?.localConfiguration?.uri }}")
            screenshot("06_tunein_magic")
        }
        log("== build 1: discover")
        val favs = c.user.current().favorites
        suspend fun names(label: String, block: suspend () -> List<com.israeliradio.app.data.Station>) {
            val r = runCatching { block() }
            log("$label: " + (r.getOrNull()?.let { l -> "${l.size} | " + l.take(8).joinToString(" ; ") { "${it.name} [${it.countryCode}/${it.language}/${it.bitrate}]" } } ?: "FAIL ${r.exceptionOrNull()}"))
        }
        names("trending") { c.discover.trending() }
        names("forYou") { c.discover.forYou(favs, c.user.current().recents) }
        for (h in listOf(8, 13, 18, 23)) names("timeOfDay $h") { c.discover.timeOfDay(h).stations }
        for (col in com.israeliradio.app.data.COLLECTIONS) names("collection ${col.id}") { c.discover.collection(col) }
        log("genre counts: ${runCatching { c.discover.genreCounts() }.getOrElse { it.toString() }}")
        for (g in com.israeliradio.app.data.GENRES.filter { it.id in setOf("israeli", "mizrahi", "jewish", "hits", "chill") }) names("genre ${g.id}") { c.discover.genre(g) }
        log("languages: ${runCatching { c.discover.languages().take(15).map { it.name + ":" + it.stationCount } }.getOrElse { it.toString() }}")
        names("language hebrew") { c.discover.language("hebrew") }

        log("== build 1: my streams import")
        val m3u = "#EXTM3U\n#EXTINF:-1,Test Stream One\nhttps://stream.example.com/one.mp3\n#EXTINF:-1,Test Two\nhttp://stream.example.com:8000/two\n"
        val parsed = com.israeliradio.app.data.PlaylistImport.parse(m3u)
        val added = c.user.addMyStreams(parsed.map { com.israeliradio.app.data.PlaylistImport.station(it.name, it.url) })
        log("parsed=${parsed.size} added=$added myStreams=${c.user.current().myStreams.map { it.name }}")

        log("== build 1: car song info")
        withContext(Dispatchers.Main) {
            controller.setMediaItem(MediaItem.Builder().setMediaId("galgalatz").build()); controller.prepare(); controller.play()
        }
        delay(25_000)
        val browser = withContext(Dispatchers.Main) {
            androidx.media3.session.MediaBrowser.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))).buildAsync().await()
        }
        val root = withContext(Dispatchers.Main) { browser.getChildren("root", 0, 20, null).await() }
        log("car root: ${root.value?.map { it.mediaId + "=" + it.mediaMetadata.title }}")
        val info = withContext(Dispatchers.Main) { browser.getChildren("nowinfo", 0, 20, null).await() }
        info.value?.forEach { log("  info ${it.mediaId}: ${it.mediaMetadata.title} | ${it.mediaMetadata.subtitle} | art=${it.mediaMetadata.artworkUri}") }
        // Tapping a "Song info" row must keep Galgalatz playing without restarting the stream.
        val before = withContext(Dispatchers.Main) { controller.currentMediaItem?.mediaId to controller.playbackState }
        withContext(Dispatchers.Main) { browser.setMediaItem(MediaItem.Builder().setMediaId("nowinfo/song").build()); browser.prepare(); browser.play() }
        delay(1_500)
        val after = withContext(Dispatchers.Main) { controller.currentMediaItem?.mediaId to controller.playbackState }
        log("info tap: before=$before after=$after (3=ready, 2=buffering)")
        // The car's album art with people photos.
        c.nowPlaying.value?.song?.let { s ->
            val people = runCatching { c.people.forSong(s, false) }.getOrElse { emptyList() }
            val photos = people.mapNotNull { p -> p.info?.imageUrl?.let { com.israeliradio.app.playback.ArtworkProvider.remoteUri(ctx, it) } }
            val base = s.artworkUrl?.let { com.israeliradio.app.playback.ArtworkProvider.remoteUri(ctx, it) }
            val uri = runCatching { com.israeliradio.app.playback.CarArt.compose(ctx, s.key + "test", base, photos)?.first }.getOrElse { log("compose failed $it"); null }
            log("car art: song=${s.artist} - ${s.title} photos=${photos.size} uri=$uri")
            uri?.let { u -> ctx.contentResolver.openInputStream(u)?.use { i -> File(out, "25_car_art.png").outputStream().use { i.copyTo(it) } } }
        }
        // Same check with a song that surely has photos.
        run {
            val photos = listOf("https://upload.wikimedia.org/wikipedia/commons/thumb/4/45/Uzifux1.jpg/250px-Uzifux1.jpg", "https://upload.wikimedia.org/wikipedia/he/thumb/8/8e/Naomishemer.jpg/250px-Naomishemer.jpg")
                .map { com.israeliradio.app.playback.ArtworkProvider.remoteUri(ctx, it) }
            val uri = runCatching { com.israeliradio.app.playback.CarArt.compose(ctx, "fixed-test", com.israeliradio.app.playback.ArtworkProvider.artworkUri(ctx, c.catalog.byId("galgalatz")!!), photos)?.first }.getOrNull()
            uri?.let { u -> ctx.contentResolver.openInputStream(u)?.use { i -> File(out, "26_car_art_fixed.png").outputStream().use { it.write(i.readBytes()) } } }
            log("car art fixed: $uri")
            singerArtCheck(photos)
        }
        withContext(Dispatchers.Main) { browser.release() }

        log("== build 1: screens")
        com.israeliradio.app.playback.EqPresets.byId("bass")?.let { p -> runCatching { c.user.setEq("speaker", com.israeliradio.app.data.EqSettings(true, "bass", p.gains)) } }
            ?: log("bass preset missing")
        ctx.startActivity(android.content.Intent(ctx, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        delay(3_000)
        screens(c, controller)
        c.user.forgetEq("speaker")
        parsed.forEach { e -> c.user.removeMyStream(com.israeliradio.app.data.PlaylistImport.station(e.name, e.url).id) }

        log("== build 2: podcasts")
        val topIl = runCatching { c.podcasts.top("il") }
        log("top il: " + (topIl.getOrNull()?.let { l -> "${l.size} | " + l.take(5).joinToString(" ; ") { it.title + " [" + (it.feedUrl != null) + "]" } } ?: "FAIL ${topIl.exceptionOrNull()}"))
        val topUs = runCatching { c.podcasts.top("us") }
        log("top us: " + (topUs.getOrNull()?.let { l -> "${l.size} | " + l.take(5).joinToString(" ; ") { it.title } } ?: "FAIL ${topUs.exceptionOrNull()}"))
        val podFound = runCatching { c.podcasts.search("כאן") }
        log("search כאן: " + (podFound.getOrNull()?.let { l -> "${l.size} | " + l.take(4).joinToString(" ; ") { it.title } } ?: "FAIL ${podFound.exceptionOrNull()}"))
        val show = topIl.getOrNull()?.firstOrNull() ?: topUs.getOrNull()?.firstOrNull()
        if (show != null) {
            val feed = runCatching { c.podcasts.feed(show) }
            log("feed ${show.title}: " + (feed.getOrNull()?.let { f -> "${f.episodes.size} episodes | first=${f.episodes.firstOrNull()?.let { it.title + " / " + it.durationSec + "s / " + it.audioUrl.take(60) }}" } ?: "FAIL ${feed.exceptionOrNull()}"))
            c.podcasts.toggleSubscription(show)
            feed.getOrNull()?.episodes?.firstOrNull()?.let { ep ->
                c.podcasts.started(ep)
                c.registry.remember(ep.toStation())
                withContext(Dispatchers.Main) { controller.setMediaItem(MediaItem.Builder().setMediaId(ep.toStation().id).build()); controller.prepare(); controller.play() }
                delay(15_000)
                val p1 = withContext(Dispatchers.Main) { Triple(controller.isPlaying, controller.currentPosition, controller.duration) }
                withContext(Dispatchers.Main) { controller.seekForward() }
                delay(3_000)
                val p2 = withContext(Dispatchers.Main) { controller.currentPosition }
                log("episode play: playing=${p1.first} pos=${p1.second} dur=${p1.third} afterForward=$p2 speed=${withContext(Dispatchers.Main) { controller.playbackParameters.speed }}")
                withContext(Dispatchers.Main) { controller.pause() }
                delay(1_500)
                log("saved progress: ${c.podcasts.progress(ep.toStation().id)}")
                ctx.startActivity(android.content.Intent(ctx, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                delay(2_000)
                val dev = androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
                val dm = ctx.resources.displayMetrics
                dev.click(dm.widthPixels / 3, (dm.heightPixels * 0.875).toInt()); delay(3_000)
                screenshot("30_episode_player")
                dev.pressBack(); delay(1_200)
            }
        }

        log("== build 2: recorder")
        for (id in listOf("galgalatz", "kan_bet")) {
            val st = c.catalog.byId(id)!!
            val url = runCatching { c.resolver.resolve(st.streams.first()) }.getOrDefault(st.streams.first())
            c.recorder.start(st, url, st.name)
            delay(20_000)
            val s = c.recorder.state.value
            log("record $id: bytes=${s?.bytes} file=${s?.fileName} error=${s?.error}")
            c.recorder.stop()
            delay(1_500)
        }
        val recs = runCatching { c.recorder.list() }.getOrElse { log("list failed $it"); emptyList() }
        log("recordings: " + recs.take(4).joinToString(" ; ") { "${it.name} ${it.sizeBytes}B ${it.durationMs}ms" })
        recs.firstOrNull()?.let { r ->
            val st = com.israeliradio.app.playback.StreamRecorder.toStation(r)
            c.registry.remember(st)
            withContext(Dispatchers.Main) { controller.setMediaItem(MediaItem.Builder().setMediaId(st.id).build()); controller.prepare(); controller.play() }
            delay(6_000)
            log("play recording: playing=${withContext(Dispatchers.Main) { controller.isPlaying }} pos=${withContext(Dispatchers.Main) { controller.currentPosition }} dur=${withContext(Dispatchers.Main) { controller.duration }}")
            withContext(Dispatchers.Main) { controller.pause() }
        }

        log("== build 2: map + screens")
        log("geo stations: ${runCatching { c.discover.geoStations().let { l -> "${l.size} | IL=${l.count { it.countryCode == "IL" || it.builtIn }}" } }.getOrElse { it.toString() }}")
        run {
            val dev = androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            fun tap(text: String): Boolean {
                fresh()
                val o = dev.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text(text)), 3_000)
                    ?: dev.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.textContains(text)), 2_000)
                    ?: dev.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.desc(text)), 1_000)
                o?.click(); if (o == null) { log("  (couldn't find \"$text\")"); missing += text }; return o != null
            }
            c.user.setOpenPlayer(false)
            ctx.startActivity(android.content.Intent(ctx, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            delay(2_000)
            fun front() {
                ctx.startActivity(android.content.Intent(ctx, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            }
            fun scrollTo(text: String) = runCatching {
                androidx.test.uiautomator.UiScrollable(androidx.test.uiautomator.UiSelector().scrollable(true)).scrollTextIntoView(text)
            }.getOrDefault(false)
            if (tap("Library")) { delay(2_000); tap("Podcasts"); delay(8_000); screenshot("31_podcasts") }
            if (tap("N12")) { delay(6_000); screenshot("32_show_page"); tap("Back") }
            delay(1_000); front(); delay(1_500)
            if (tap("Stations")) {
                delay(2_000)
                if (tap("Radio map")) {
                    delay(20_000); screenshot("33_radio_map")
                    log("  light map ready=${com.israeliradio.app.ui.MapStatus.ready} shown=${com.israeliradio.app.ui.MapStatus.shown} last=${com.israeliradio.app.ui.MapStatus.lastError}")
                    // Tap the middle of the map: a bubble zooms in, a dot opens its station card.
                    val w = ctx.resources.displayMetrics.widthPixels; val h = ctx.resources.displayMetrics.heightPixels
                    InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("input tap ${w / 2} ${h / 2}").close()
                    delay(4_000); screenshot("33b_radio_map_tapped")
                    tap("Back"); delay(1_500)
                }
            }
            front(); delay(1_000)
            if (tap("Library")) {
                delay(1_500)
                if (tap("Recordings")) { delay(3_000); screenshot("34_recordings") }
                if (tap("My files")) { delay(3_000); screenshot("34b_my_files") }
                tap("Podcasts"); delay(1_000)
            }
            front(); delay(1_000)
            if (tap("Home")) { delay(4_000); screenshot("35_home_with_podcasts") }
            if (tap("Settings")) {
                delay(1_500)
                scrollTo("Restore default Home layout")
                delay(1_000); screenshot("36_settings_home_order")
            }
            c.user.setOpenPlayer(true)
        }
        // Clean up test recordings.
        runCatching { c.recorder.list().forEach { c.recorder.delete(it) } }

        log("now playing store: ${c.nowPlaying.value}")

        build4(c)
        build5(c, controller)
        log("== build 3: names, photos, report")
        log("hebrewName The High Windows: ${runCatching { c.people.hebrewName("The High Windows") }.getOrElse { it.toString() }}")
        log("hebrewName Hi Five: ${runCatching { c.people.hebrewName("Hi Five") }.getOrElse { it.toString() }}")
        log("The The: ${runCatching { c.people.lookup("The The", performer = true) }.getOrElse { it.toString() }}")
        log("sombr: ${runCatching { c.people.lookup("sombr", performer = true)?.let { it.nameEn + " photo=" + (it.imageUrl != null) } }.getOrElse { it.toString() }}")
        runCatching {
            val f = com.israeliradio.app.Diag.buildReport(ctx, "device check")
            f.copyTo(File(out, "diag_report.txt"), overwrite = true)
            log("report: ${f.name} ${f.length()} bytes")
        }.onFailure { log("report failed: $it") }

        log("== build 3: map in dark mode (last: a crash here would end the test)")
        run {
            val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
            ua.executeShellCommand("cmd uimode night yes").close()
            delay(2_000)
            val dev = androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            fun tap(text: String): Boolean {
                fresh()
                val o = dev.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text(text)), 4_000)
                    ?: dev.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.desc(text)), 2_000)
                o?.click(); if (o == null) { log("  (couldn't find \"$text\")"); missing += text }; return o != null
            }
            c.user.setOpenPlayer(false)
            ctx.startActivity(android.content.Intent(ctx, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            delay(3_000)
            if (tap("Stations") && tap("Radio map")) {
                for (s in listOf(10, 20, 30)) {
                    delay(10_000); screenshot("40_map_dark_${s}s")
                    log("  map alive at ${s}s ready=${com.israeliradio.app.ui.MapStatus.ready} shown=${com.israeliradio.app.ui.MapStatus.shown} crashes=${com.israeliradio.app.ui.MapStatus.renderCrashes} last=${com.israeliradio.app.ui.MapStatus.lastError}")
                }
                val w = ctx.resources.displayMetrics.widthPixels; val h = ctx.resources.displayMetrics.heightPixels
                // Pinch-free zoom: double-tap over Europe, then tap a dot area.
                ua.executeShellCommand("input tap ${w / 2} ${h / 2}").close(); delay(300)
                ua.executeShellCommand("input tap ${w / 2} ${h / 2}").close(); delay(5_000)
                screenshot("41_map_zoomed"); log("  map alive after zoom")
                tap("Back"); delay(2_000)
                log("  map closed fine")
            }
            ua.executeShellCommand("cmd uimode night no").close()
            c.user.setOpenPlayer(true)
        }
        com.israeliradio.app.Diag.flush()
        log("history galgalatz: ${c.history.list("galgalatz").size}/${c.history.list("galgalatz").map { it.song.artist + " - " + it.song.title }.take(5)}")
        screenshot("03_after_playback")
        withContext(Dispatchers.Main) { controller.stop(); controller.release() }
        val closing = System.currentTimeMillis()
        runCatching { scenario.close() }.onFailure { log("closing the screen: $it") }
        log("closed in ${System.currentTimeMillis() - closing} ms")
        log("== done, missing: $missing")
        org.junit.Assert.assertTrue("not on screen: $missing", missing.isEmpty())
    }

    // Kept in their own functions: one test method can't exceed the JVM's 64 KB limit.
    /** The app's screens, Settings pages, music insights, Hebrew with large text (own function: keeps deviceCheck under the JVM method size limit). */
    private suspend fun screens(c: AppContainer, controller: MediaController) {
        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
        val dm = ctx.resources.displayMetrics
        val w = dm.widthPixels; val h = dm.heightPixels
        fun sh(cmd: String) = ua.executeShellCommand(cmd).close()
        val dev = androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        fun tapText(text: String): Boolean {
            fresh()
            val o = dev.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text(text)), 3_000)
                ?: dev.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.textContains(text)), 2_000)
                ?: dev.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.descContains(text)), 1_000)
            o?.click()
            if (o == null) { log("  (couldn't find \"$text\" on screen)"); missing += text }
            return o != null
        }
        /** The card is in the song's language, not always the app's. */
        fun insightsTitle(): String { fresh(); return if (dev.hasObject(By.textContains("תובנות מוזיקה"))) "תובנות מוזיקה" else "Music insights" }
        /** Scrolls down to it first. */
        suspend fun reach(text: String): Boolean {
            repeat(9) {
                fresh()
                val o = dev.wait(Until.findObject(By.textContains(text)), 700)
                if (o != null && runCatching { o.visibleBounds.centerY() < h * .72 && o.visibleBounds.height() > 0 }.getOrDefault(false)) return tapText(text)
                sh("input swipe ${w / 2} ${(h * 0.6).toInt()} ${w / 2} ${(h * 0.35).toInt()} 400"); delay(900)
            }
            return tapText(text)
        }
        fun swipeUp() = sh("input swipe ${w / 2} ${(h * 0.75).toInt()} ${w / 2} ${(h * 0.25).toInt()} 500")
        // Close the full player if it opened.
        if (dev.hasObject(androidx.test.uiautomator.By.text("Recently played")).not()) { sh("input keyevent KEYCODE_BACK"); delay(1_200) }
        ctx.startActivity(android.content.Intent(ctx, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        delay(2_000)
        tapText("Home"); delay(8_000)
        screenshot("20_home_top")
        suspend fun playingId() = withContext(Dispatchers.Main) { controller.currentMediaItem?.mediaId }
        // Swiping to scroll must never start a station.
        for ((i, name) in listOf("21_home_rows", "22_home_more", "22b_home_end", "22d_home_end2").withIndex()) {
            val before = playingId()
            swipeUp(); delay(if (i < 2) 6_000 else 4_000)
            val after = playingId()
            log("  swipe ${i + 1}: playing $before -> $after${if (before != after) "  <-- SWIPE STARTED A STATION" else ""}")
            screenshot(name)
            if (before != after) { sh("input keyevent KEYCODE_BACK"); delay(1_500) }
        }
        if (reach("Israeli Hits")) { delay(6_000); screenshot("22c_collection"); sh("input keyevent KEYCODE_BACK"); delay(1_500) }
        c.user.setOpenPlayer(false)
        tapText("Stations"); delay(6_000)
        screenshot("23_browse")
        swipeUp(); delay(3_000); screenshot("24_browse_genres")
        if (reach("Oldies")) { delay(8_000); screenshot("24c_genre_oldies"); sh("input keyevent KEYCODE_BACK"); delay(1_500) }
        swipeUp(); delay(3_000); screenshot("24b_browse_more")
        tapText("Settings"); delay(2_500)
        screenshot("27_settings_top")
        if (tapText("Equalizer")) { delay(2_500); screenshot("28_equalizer"); sh("input keyevent KEYCODE_BACK"); delay(1_500) }
        swipeUp(); delay(1_500); screenshot("27b_settings_middle")
        swipeUp(); delay(1_500); screenshot("27c_settings_end")
        if (reach("Customize Home")) { delay(1_500); screenshot("29b_settings_home"); sh("input keyevent KEYCODE_BACK"); delay(1_200) }
        if (reach("Android Auto")) { delay(1_500); screenshot("29_settings_car"); sh("input keyevent KEYCODE_BACK"); delay(1_200) }
        if (reach("Back up")) { delay(1_500); screenshot("29c_settings_data"); sh("input keyevent KEYCODE_BACK"); delay(1_200) }
        repeat(6) { sh("input swipe ${w / 2} ${(h * 0.3).toInt()} ${w / 2} ${(h * 0.8).toInt()} 250"); delay(400) }
        if (reach("Stop after pause")) { delay(1_200); screenshot("29d_settings_dialog"); sh("input keyevent KEYCODE_BACK"); delay(1_200) }
        repeat(4) { sh("input swipe ${w / 2} ${(h * 0.3).toInt()} ${w / 2} ${(h * 0.8).toInt()} 250"); delay(400) }
        repeat(5) { if (!dev.hasObject(By.text("Theme"))) { sh("input swipe ${w / 2} ${(h * 0.7).toInt()} ${w / 2} ${(h * 0.45).toInt()} 400"); delay(700) } }
        if (tapText("Theme")) { delay(2_000); screenshot("29e_theme_page"); swipeUp(); delay(1_200); screenshot("29f_theme_page_more"); sh("input keyevent KEYCODE_BACK"); delay(1_200) }
        c.user.setOpenPlayer(true)

        // Music insights in the full player (a music station, about a minute of listening).
        /** Opens the full player by tapping the mini player (left of its play/pause button). */
        fun openPlayer(): Boolean {
            // On Home the large "now playing" card takes the place of the small bar: use another tab.
            dev.wait(Until.findObject(By.text("Stations")), 2_000)?.let { o -> runCatching { o.click() }; Thread.sleep(1_500) }
            val btn = dev.wait(Until.findObject(By.descContains("Pause")), 3_000)
                ?: dev.wait(Until.findObject(By.descContains("השהיה")), 1_000)
                ?: dev.wait(Until.findObject(By.descContains("Play")), 1_000)
            val r = runCatching { btn?.visibleBounds }.getOrNull() ?: return false.also { log("  (mini player not found)") }
            sh("input tap ${(r.left * 0.4).toInt()} ${r.centerY()}")
            return true
        }
        fun front() = ctx.startActivity(android.content.Intent(ctx, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        /** Scrolls the full player down until the Music insights card is on screen. */
        suspend fun toInsights() {
            repeat(6) {
                if (dev.hasObject(By.textContains("Music insights")) || dev.hasObject(By.textContains("תובנות מוזיקה"))) {
                    sh("input swipe ${w / 2} ${(h * 0.6).toInt()} ${w / 2} ${(h * 0.35).toInt()} 400"); delay(1_000); return
                }
                sh("input swipe ${w / 2} ${(h * 0.75).toInt()} ${w / 2} ${(h * 0.3).toInt()} 400"); delay(900)
            }
        }
        tapText("Home"); delay(2_000)
        c.user.setVisualizer(com.israeliradio.app.ui.VisualizerStyle.MUSIC_WHEEL)
        // A music-only station (Galgalatz sometimes airs talk shows).
        withContext(Dispatchers.Main) { controller.setMediaItem(MediaItem.Builder().setMediaId("fm100").build()); controller.prepare(); controller.play() }
        delay(3_000)
        front(); delay(2_000)
        openPlayer(); delay(20_000)
        screenshot("32_music_wheel")
        c.user.setVisualizer(com.israeliradio.app.ui.VisualizerStyle.BARS)
        toInsights(); delay(1_000); screenshot("30a_insights_early")
        delay(35_000); screenshot("30b_player_insights")
        log("  music state: ${c.music.state.value.let { m -> "available=${m.available} kind=${m.kind} listening=${m.listening} ready=${m.summary?.ready} secs=${m.summary?.seconds} styles=${m.summary?.styles?.take(3)?.map { it.label }} inst=${m.summary?.instruments?.take(4)?.map { it.label }} bpm=${m.summary?.bpm} key=${m.summary?.key?.name()} live=${m.levels.filterValues { it > 0.12f }.keys}" }}")
        // Each label and instrument opens its own page (needs music: if this station is in a talk show, Galgalatz).
        if (c.music.state.value.summary?.ready != true) {
            withContext(Dispatchers.Main) { controller.setMediaItem(MediaItem.Builder().setMediaId("galgalatz").build()); controller.prepare(); controller.play() }
            val until = System.currentTimeMillis() + 90_000
            while (System.currentTimeMillis() < until && c.music.state.value.summary?.ready != true) delay(2_000)
            toInsights(); delay(1_500); screenshot("30c_insights_galgalatz")
        }
        // (Every label's own page is opened by Build209DeviceTest, with a file whose results are known.)
        log("  topics: chords=${c.music.state.value.summary?.chords} loop=${c.music.state.value.summary?.progression} share=${c.music.state.value.summary?.share} kinds=${c.music.state.value.summary?.kinds?.mapValues { e -> e.value.take(3).map { it.label } }}")
        if (tapText(insightsTitle())) {
            delay(2_500); screenshot("31_music_details")
            swipeUp(); delay(1_500); screenshot("31b_music_details_more")
            swipeUp(); delay(1_500); screenshot("31c_music_details_end")
            sh("input keyevent KEYCODE_BACK"); delay(1_500)
        }
        // Every look: the player (with its living background), then Home.
        // (Re)open the player at its top; a downward swipe would close it.
        if (!dev.hasObject(By.textContains("Music insights"))) { openPlayer(); delay(3_000) }
        for (look in com.israeliradio.app.ui.theme.Look.entries) {
            c.user.setLook(look.name); delay(3_000); screenshot("50_player_${look.name.lowercase()}")
        }
        sh("input keyevent KEYCODE_BACK"); delay(1_500)
        tapText("Home"); delay(1_000)
        repeat(4) { sh("input swipe ${w / 2} ${(h * 0.3).toInt()} ${w / 2} ${(h * 0.85).toInt()} 250"); delay(300) }
        for (look in com.israeliradio.app.ui.theme.Look.entries) {
            c.user.setLook(look.name); delay(3_000); screenshot("51_home_${look.name.lowercase()}")
        }
        swipeUp(); delay(1_500)
        for (look in listOf("RETRO", "BLOCKS", "NEON", "STUDIO")) { c.user.setLook(look); delay(2_500); screenshot("52_home_rows_${look.lowercase()}") }
        c.user.setLook("WALLPAPER"); delay(1_000)
        openPlayer(); delay(2_000)
        // A talk station: the card should say it's talk, not invent music.
        withContext(Dispatchers.Main) { controller.setMediaItem(MediaItem.Builder().setMediaId("kan_bet").build()); controller.prepare(); controller.play() }
        delay(25_000)
        toInsights(); delay(1_000); screenshot("33_insights_talk")
        log("  talk station: kind=${c.music.state.value.kind} listening=${c.music.state.value.listening} summary=${c.music.state.value.summary?.styles?.take(2)?.map { it.label }}")
        withContext(Dispatchers.Main) { controller.setMediaItem(MediaItem.Builder().setMediaId("galgalatz").build()); controller.prepare(); controller.play() }
        sh("input keyevent KEYCODE_BACK"); delay(1_500)

        // Hebrew (chosen the way a user does), large text, narrow screen: nothing cut off or reversed.
        front(); delay(2_000)
        tapText("Settings"); delay(1_500)
        // Settings keeps its scroll position: go back to the top first.
        repeat(4) { sh("input swipe ${w / 2} ${(h * 0.3).toInt()} ${w / 2} ${(h * 0.8).toInt()} 250"); delay(400) }
        repeat(3) { if (!dev.hasObject(By.text("Language"))) { sh("input swipe ${w / 2} ${(h * 0.7).toInt()} ${w / 2} ${(h * 0.4).toInt()} 400"); delay(700) } }
        if (tapText("Language")) { delay(1_200); tapText("עברית"); delay(5_000) }
        sh("settings put system font_scale 1.5"); sh("wm size 720x1560"); sh("wm density 320")
        delay(4_000); front(); delay(2_000)
        screenshot("40_he_large_settings")
        swipeUp(); delay(1_200); screenshot("40b_he_large_settings_more")
        tapText("בית"); delay(3_000)
        screenshot("41_he_large_home")
        openPlayer(); delay(4_000)
        screenshot("42_he_large_player")
        toInsights(); delay(1_000); screenshot("42b_he_large_insights")
        if (tapText(insightsTitle())) { delay(2_500); screenshot("42c_he_large_details"); sh("input keyevent KEYCODE_BACK"); delay(1_200) }
        sh("input keyevent KEYCODE_BACK"); delay(1_000)
        sh("settings put system font_scale 1.0"); sh("wm size reset"); sh("wm density 420")
        delay(2_000); front(); delay(2_000)
        tapText("הגדרות"); delay(1_500)
        repeat(3) { if (!dev.hasObject(By.text("שפה"))) { sh("input swipe ${w / 2} ${(h * 0.7).toInt()} ${w / 2} ${(h * 0.4).toInt()} 400"); delay(700) } }
        if (tapText("שפה")) { delay(1_200); tapText("English"); delay(5_000) }
        c.user.setAppLanguage("")
        InstrumentationRegistry.getInstrumentation().runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.getEmptyLocaleList()) }
        delay(3_000)
    }

    private suspend fun build4(c: AppContainer) {
        log("== build 4: transliterated Hebrew, merged people")
        runCatching {
            val r = c.songs.enrich(com.israeliradio.app.songinfo.RawSong("Ahuva Ozeri, Shay Tzabari", "Mealay Dmama"), israeli = true) {}
            log("transliterated: he=${r.artistHe} – ${r.titleHe} | inHebrew=${r.inHebrew} album=${r.album} ${r.year}")
            val r2 = c.songs.enrich(com.israeliradio.app.songinfo.RawSong("sombr", "Back to Friends")) {}
            log("sombr people: " + c.people.forSong(r2, false).joinToString { "${it.name} perf=${it.performer} writer=${it.writer} words=${it.words} music=${it.music}" })
            val r3 = c.songs.enrich(com.israeliradio.app.songinfo.RawSong("Bryan Adams", "Heaven"), israeli = true) {}
            log("english stays english: inHebrew=${r3.inHebrew} he=${r3.artistHe} – ${r3.titleHe}")
        }.onFailure { log("build 4 checks failed: $it") }
    }

    private suspend fun build5(c: AppContainer, controller: MediaController) {
        log("== build 5: garbled titles, hosts, Hebrew titles, tap to refresh")
        runCatching {
            log("garbled: ${com.israeliradio.app.songinfo.parseStreamTitle("????? ?? - ???? ??? ???")} | ok: ${com.israeliradio.app.songinfo.parseStreamTitle("Dikla - Yi'eh Lanu Tov")}")
            for (h in listOf("אפי טריגר", "עם אסף ליברמן וקובי מידן", "Efi Triger")) {
                log("hosts '$h': " + c.people.forHosts(h).joinToString { "${it.name} found=${it.info != null} photo=${it.info?.imageUrl != null} years=${it.info?.let { i -> com.israeliradio.app.songinfo.yearsLine(i, false) }}" })
            }
            for (n in listOf("Dikla", "Shai Tsabari", "Shay Tzabari", "Red Hot Chili Peppers", "Bryan Adams")) {
                val p = c.people.lookup(n, performer = true)
                log("person $n: he=${p?.nameHe} en=${p?.nameEn} qid=${p?.qid} photo=${p?.imageUrl != null}")
            }
            val d = c.songs.enrich(com.israeliradio.app.songinfo.RawSong("Dikla", "Yi'eh Lanu Tov"), israeli = true) {}
            log("dikla: he=${d.artistHe} – ${d.titleHe} | inHebrew=${d.inHebrew}")
            val o = c.songs.enrich(com.israeliradio.app.songinfo.RawSong("Ahuva Ozeri, Shay Tzabari", "Mealay Dmama"), israeli = true, fresh = true) {}
            log("ozeri+tzabari: he=${o.artistHe} – ${o.titleHe}")
            val rhcp = c.people.lookup("Red Hot Chili Peppers", performer = true)
            log("band years: ${rhcp?.let { com.israeliradio.app.songinfo.yearsLine(it, false) }} / ${rhcp?.let { com.israeliradio.app.songinfo.yearsLine(it, true) }}")
            withContext(Dispatchers.Main) {
                controller.setMediaItem(MediaItem.Builder().setMediaId("galgalatz").build()); controller.prepare(); controller.play()
            }
            delay(20_000)
            val r1 = withContext(Dispatchers.Main) { c.refreshNowPlaying?.invoke() }
            val r2 = withContext(Dispatchers.Main) { c.refreshNowPlaying?.invoke() }
            log("refresh: first=$r1 second=$r2 (expect STARTED, TOO_SOON)")
            delay(25_000)
            log("after refresh: ${c.nowPlaying.value?.let { "${it.song?.artist} – ${it.song?.title} src=${it.songSource} host=${it.host} program=${it.program}" }}")
            screenshot("50_player_after_refresh")
        }.onFailure { log("build 5 checks failed: $it") }
    }
}
