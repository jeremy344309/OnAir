package com.israeliradio.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.AppContainer
import com.israeliradio.app.R
import com.israeliradio.app.analysis.InstrumentGroup
import com.israeliradio.app.data.LocalFiles
import com.israeliradio.app.songinfo.hasHebrew
import com.israeliradio.app.viz.Look
import com.israeliradio.app.viz.Played
import com.israeliradio.app.viz.SongFacts
import com.israeliradio.app.viz.SongReader
import com.israeliradio.app.viz.SongTraits
import com.israeliradio.app.viz.Tongue
import com.israeliradio.app.viz.Tool
import com.israeliradio.app.viz.Voice
import com.israeliradio.app.viz.Writing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What is known about the song from outside the sound: its language, and where its artist is from. Looked up once a song. */
internal fun songFacts(c: AppContainer, vm: PlayerViewModel): Flow<SongFacts> = channelFlow {
    combine(vm.nowPlaying, vm.ui) { np, ui -> val st = ui.station; (st?.let { s -> np?.takeIf { it.stationId == s.id }?.song }) to st }.distinctUntilChanged().collectLatest { (song, st) ->
        if (st == null) { send(SongFacts("")); return@collectLatest }
        val he = com.israeliradio.app.playback.isHebrewUi(vm.getApplication()); val here = st.countryCode?.uppercase()?.takeIf { song == null && it.length == 2 && st.kind != LocalFiles.KIND }
        // Without a song there is still the station: it stands somewhere too.
        var f = if (song == null) SongFacts("@${st.id}", title = st.displayName(he), country = here, place = here?.let { countryName(it, if (he) java.util.Locale.forLanguageTag("he") else java.util.Locale.ENGLISH) })
        else { val heSong = vm.songHebrew(song); SongFacts(song.key, song.displayTitle(heSong), song.displayArtist(heSong), song.genre, language = Tongue.of(song.title).takeIf { it != "en" } ?: if (hasHebrew(song.titleHe ?: "") && song.israeliArtist) "he" else null, two = com.israeliradio.app.songinfo.WikiInfobox.splitHebrewAnd(song.displayArtist(heSong)).size > 1) }
        send(f); if (song == null) return@collectLatest
        if (!song.complete) delay(6_000)
        val heSong = vm.songHebrew(song)
        launch { if (vm.lyricsLookup.value) { val l = try { vm.lyrics(song, st) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }; Tongue.of(l?.plain ?: l?.lines?.joinToString("\n") { it.text })?.let { f = f.copy(language = it); send(f) } } }
        launch {
            val home = try { c.people.home(song) } catch (e: CancellationException) { throw e } catch (_: Exception) { null } ?: return@launch
            val place = (if (heSong) home.cityHe ?: home.cityEn else home.cityEn ?: home.cityHe) ?: home.country?.let { countryName(it, if (heSong) java.util.Locale.forLanguageTag("he") else java.util.Locale.ENGLISH) }
            f = f.copy(country = home.country, city = home.cityEn, place = place, band = home.group); send(f)
        }
    }
}

/** The tests put a made-up song here, to see every picture with it. */
internal var traitsForTest: SongTraits? = null

/** The song's character twice a second, as long as a picture is there that follows it. */
internal fun songTraits(c: AppContainer, vm: PlayerViewModel): Flow<SongTraits> = channelFlow {
    val facts = MutableStateFlow(SongFacts("")); launch { songFacts(c, vm).collect { facts.value = it } }; val reader = SongReader(); var last: SongTraits? = null
    while (true) { val t = traitsForTest ?: reader.read(vm.music.value, facts.value, vm.musicInsights.value, android.os.SystemClock.elapsedRealtime()); if (t != last) { last = t; send(t) }; delay(500) }
}

/** The song in the pictures below: what it is like, and what is written in them. */
class VizSong(val traits: StateFlow<SongTraits>, val writing: Writing?)
val LocalVizSong = staticCompositionLocalOf<VizSong?> { null }

/** Everything drawn in [content] follows the song that plays; or, when nothing does, a made-up one. */
@Composable
fun FollowsSong(vm: PlayerViewModel, sample: Boolean = false, content: @Composable () -> Unit) {
    val made = remember { MutableStateFlow(SAMPLE) }; val traits = if (sample) made else vm.songTraits
    if (sample) LaunchedEffect(Unit) { var i = 0; while (true) { delay(9_000); i++; made.value = SAMPLE.copy(look = SAMPLES[i % SAMPLES.size], key = "sample ${i / 3}", voice = if (i % 2 == 0) Voice.WOMAN else Voice.MAN) } }
    val t by traits.collectAsStateWithLifecycle(); val ctx = LocalContext.current; val flag = t.country?.let { flagOf(it) }.orEmpty()
    val writing by produceState<Writing?>(null, t.place, t.title, t.artist, t.language, flag, t.voice == Voice.NONE) { value = withContext(Dispatchers.Default) { runCatching { write(ctx, t.place, t.title, t.artist, if (t.voice == Voice.NONE) null else t.language, flag) }.getOrNull() } }
    CompositionLocalProvider(LocalVizSong provides remember(traits, writing) { VizSong(traits, writing) }, content = content)
}
private val SAMPLES = listOf(Look.POP, Look.JAZZ, Look.LATIN, Look.ROCK, Look.CLASSICAL, Look.EASTERN, Look.SOUL, Look.ELECTRONIC, Look.FOLK)
private val SAMPLE = SongTraits(key = "sample", lookKnown = true, valence = .4f, energy = .6f, bpm = 120f, tonic = 9, minor = true, cast = listOf(Tool.GUITAR, Tool.DRUMS, Tool.PIANO, Tool.BASS, Tool.TRUMPET).mapIndexed { i, t -> Played(t, .9f - i * .1f) }, voice = Voice.WOMAN, singing = .8f)

/** [Writing] for the pictures: white letters with a dark edge, so they can be read on any sky. */
internal fun write(ctx: android.content.Context, place: String?, title: String, artist: String, language: String?, flag: String): Writing {
    val n = Writing.SIZE; val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val c = Canvas(b); val face = runCatching { androidx.core.content.res.ResourcesCompat.getFont(ctx, R.font.plex_hebrew_medium) }.getOrNull()?.let { Typeface.create(it, Typeface.BOLD) } ?: Typeface.DEFAULT_BOLD
    val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { typeface = face; textAlign = Paint.Align.CENTER; strokeJoin = Paint.Join.ROUND }
    fun put(s: String, x: Float, middle: Float, size: Float, edge: Boolean) { p.textSize = size; val y = middle - (p.ascent() + p.descent()) / 2; if (edge) { p.style = Paint.Style.STROKE; p.strokeWidth = size * .13f; p.color = 0xE0141226.toInt(); c.drawText(s, x, y, p) }; p.style = Paint.Style.FILL; p.color = -1; c.drawText(s, x, y, p) }
    fun line(s: String, top: Float, edge: Boolean) { if (s.isBlank()) return; var size = 92f; p.textSize = size; var t = s; while (size > 44f && p.measureText(t) > n - 28) { size -= 4; p.textSize = size }; if (p.measureText(t) > n - 28) t = android.text.TextUtils.ellipsize(t, android.text.TextPaint(p), n - 28f, android.text.TextUtils.TruncateAt.END).toString(); put(t, n / 2f, top + 64, size, edge) }
    line(listOfNotNull(place, flag.ifEmpty { null }).joinToString("  "), 0f, false); line(title, 128f, true); line(artist, 256f, true)
    val letters = Tongue.letters(language); val points = letters.codePoints().toArray(); for (i in 0..7) put(String(Character.toChars(points[i % points.size])), i * 64f + 32, 416f, 46f, true)
    if (flag.isNotEmpty()) { p.textSize = 54f; p.style = Paint.Style.FILL; c.drawText(flag, 32f, 480f - (p.ascent() + p.descent()) / 2, p) }
    // (The flag alone: only what of it is drawn, stretched over its whole field.)
    if (flag.isNotEmpty()) { val f = Bitmap.createBitmap(b, 0, 448, 64, 64); var x0 = 64; var x1 = 0; var y0 = 64; var y1 = 0; for (y in 0 until 64) for (x in 0 until 64) if (f.getPixel(x, y) ushr 24 > 60) { x0 = minOf(x0, x); x1 = maxOf(x1, x); y0 = minOf(y0, y); y1 = maxOf(y1, y) }; if (x1 > x0 && y1 > y0) c.drawBitmap(f, android.graphics.Rect(x0, y0, x1 + 1, y1 + 1), android.graphics.Rect(0, 448, 64, 512), Paint(Paint.FILTER_BITMAP_FLAG)); f.recycle() }
    val all = IntArray(n * n); b.getPixels(all, 0, n, 0, 0, n, n); b.recycle(); return Writing(all, !place.isNullOrBlank(), title.isNotBlank(), flag.isNotEmpty(), hasHebrew(title))
}

/** What a style looks like in the pictures. */
internal val Look.words: Int get() = when (this) { Look.POP -> R.string.look_pop; Look.ROCK -> R.string.look_rock; Look.METAL -> R.string.look_metal; Look.JAZZ -> R.string.look_jazz; Look.CLASSICAL -> R.string.look_classical; Look.SOUL -> R.string.look_soul; Look.ELECTRONIC -> R.string.look_electronic; Look.FOLK -> R.string.look_folk; Look.LATIN -> R.string.look_latin; Look.REGGAE -> R.string.look_reggae; Look.EASTERN -> R.string.look_eastern; Look.KIDS -> R.string.look_kids }
internal val Look.land: Int get() = when (this) { Look.POP -> R.string.land_pop; Look.ROCK -> R.string.land_rock; Look.METAL -> R.string.land_metal; Look.JAZZ -> R.string.land_jazz; Look.CLASSICAL -> R.string.land_classical; Look.SOUL -> R.string.land_soul; Look.ELECTRONIC -> R.string.land_electronic; Look.FOLK -> R.string.land_folk; Look.LATIN -> R.string.land_latin; Look.REGGAE -> R.string.land_reggae; Look.EASTERN -> R.string.land_eastern; Look.KIDS -> R.string.land_kids }
internal val Tool.words: Int get() = when (this) { Tool.E_GUITAR -> R.string.tool_e_guitar; Tool.GUITAR -> R.string.tool_guitar; Tool.BASS -> R.string.tool_bass; Tool.DOUBLE_BASS -> R.string.tool_double_bass; Tool.DRUMS -> R.string.tool_drums; Tool.CONGAS -> R.string.tool_congas; Tool.PIANO -> R.string.tool_piano; Tool.KEYBOARD -> R.string.tool_keyboard; Tool.ORGAN -> R.string.tool_organ; Tool.SYNTH -> R.string.tool_synth; Tool.VIOLIN -> R.string.tool_violin; Tool.CELLO -> R.string.tool_cello; Tool.HARP -> R.string.tool_harp
    Tool.TRUMPET -> R.string.tool_trumpet; Tool.TROMBONE -> R.string.tool_trombone; Tool.HORN -> R.string.tool_horn; Tool.SAX -> R.string.tool_sax; Tool.FLUTE -> R.string.tool_flute; Tool.CLARINET -> R.string.tool_clarinet; Tool.ACCORDION -> R.string.tool_accordion; Tool.HARMONICA -> R.string.tool_harmonica; Tool.LUTE -> R.string.tool_lute; Tool.BANJO -> R.string.tool_banjo }
internal fun moodOf(t: SongTraits): Int? = when { t.kids > .5f -> null; t.sad > .55f -> R.string.feel_sad; t.romantic > .5f -> R.string.feel_romantic; t.calm > .55f -> R.string.feel_calm; t.energy > .72f -> R.string.feel_wild; t.valence > .45f -> R.string.feel_happy; t.dark > .6f -> R.string.feel_dark; else -> null }
internal fun voiceOf(t: SongTraits): Int? = when { t.voice == Voice.NONE -> R.string.voice_none.takeIf { t.lookKnown }; t.singers > 2 -> R.string.voice_many; t.singers == 2 -> R.string.voice_two; t.rap -> R.string.voice_rap; t.voice == Voice.WOMAN -> R.string.voice_woman; t.voice == Voice.MAN -> R.string.voice_man; else -> null }
/** "Hebrew", in the app's language. */
internal fun languageName(code: String, hebrew: Boolean): String { val l = java.util.Locale.forLanguageTag(if (hebrew) "he" else "en"); return java.util.Locale.forLanguageTag(code).getDisplayLanguage(l).replaceFirstChar { it.uppercase(l) } }
