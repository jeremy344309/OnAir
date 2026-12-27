package com.israeliradio.app

import androidx.compose.ui.unit.dp
import com.israeliradio.app.analysis.InstrumentGroup
import com.israeliradio.app.analysis.MusicState
import com.israeliradio.app.analysis.MusicSummary
import com.israeliradio.app.analysis.Scored
import com.israeliradio.app.analysis.SoundKind
import com.israeliradio.app.songinfo.PeopleLookup
import com.israeliradio.app.songinfo.WikiInfobox
import com.israeliradio.app.ui.PlayerRoom
import com.israeliradio.app.ui.VIZ_ORDER
import com.israeliradio.app.ui.VisualizerStyle
import com.israeliradio.app.ui.aloneSizes
import com.israeliradio.app.ui.hostSizes
import com.israeliradio.app.ui.isLarge
import com.israeliradio.app.ui.rowSizes
import com.israeliradio.app.ui.sideSizes
import com.israeliradio.app.ui.sideWidth
import com.israeliradio.app.ui.vizFoot
import com.israeliradio.app.ui.vizStep
import com.israeliradio.app.viz.Hearing
import com.israeliradio.app.viz.Landmarks
import com.israeliradio.app.viz.Look
import com.israeliradio.app.viz.LoopSource
import com.israeliradio.app.viz.Parts
import com.israeliradio.app.viz.SongFacts
import com.israeliradio.app.viz.SongReader
import com.israeliradio.app.viz.SongTraits
import com.israeliradio.app.viz.Styles
import com.israeliradio.app.viz.Tongue
import com.israeliradio.app.viz.Tool
import com.israeliradio.app.viz.Voice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

class Build270Test {
    private fun levels(vararg p: Pair<InstrumentGroup, Float>) = InstrumentGroup.entries.associateWith { g -> p.firstOrNull { it.first == g }?.second ?: 0f }
    private fun jazz(key: String, sec: Int = 24) = MusicSummary(seconds = sec, styles = listOf(Scored("Jazz---Smooth Jazz", .5f), Scored("Funk / Soul---Soul", .2f)), instruments = listOf(Scored("saxophone", .6f), Scored("doublebass", .3f), Scored("piano", .4f)), voice = .9f, female = .9f, happy = .3f, sad = .4f, relaxed = .8f, aggressive = .1f, party = .1f, danceable = .3f, feel = mapOf("melancholic" to .2f, "calm" to .02f), keyTonic = 9, keyMinor = true, keyConfidence = .7f, bpm = 184f, bpmConfidence = .4f)

    @Test fun stylesFromTheirNames() {
        for ((name, look) in listOf("Jazz---Bop" to Look.JAZZ, "R&B/Soul" to Look.SOUL, "Hip-Hop/Rap" to Look.SOUL, "Rock---Black Metal" to Look.METAL, "Rock---Indie Rock" to Look.ROCK, "Alternative" to Look.ROCK, "Pop" to Look.POP, "Rock---Pop Rock" to Look.POP, "Children's Music" to Look.KIDS, "Classical" to Look.CLASSICAL, "Latin---Salsa" to Look.LATIN, "Reggae---Ska" to Look.REGGAE, "Dance" to Look.ELECTRONIC, "Electronic---Dubstep" to Look.ELECTRONIC,
            "Folk, World, & Country---Country" to Look.FOLK, "Singer/Songwriter" to Look.FOLK, "Mizrahi" to Look.EASTERN, "Funk / Soul---Rhythm & Blues" to Look.SOUL, "Blues---Electric Blues" to Look.JAZZ, "Stage & Screen---Score" to Look.CLASSICAL)) assertEquals(name, look, Styles.lookOf(name))
        assertNull(Styles.lookOf("Non-Music---Interview"))
    }

    @Test fun languages() {
        assertEquals("he", Tongue.of("כל הלילות האלה")); assertEquals("ru", Tongue.of("Песня о друге")); assertEquals("ar", Tongue.of("أغنية جميلة")); assertEquals("ja", Tongue.of("春の歌を歌う")); assertEquals("el", Tongue.of("Ένα τραγούδι"))
        assertEquals("en", Tongue.of("I walk along the river and I think of you, all the boats are gone and we know it is time to go home with me")); assertEquals("es", Tongue.of("Yo no sé que tengo en el corazón, me voy por la calle y no te veo porque te fuiste con el sol")); assertEquals("fr", Tongue.of("Je ne sais pas où tu vas, mais dans la nuit je suis avec toi et les étoiles sont pour nous"))
        assertNull(Tongue.of("Paper Boats")); assertNull(Tongue.of("")); assertEquals(8, Tongue.letters("he").codePoints().toArray().size); assertTrue(Tongue.letters(null).contains("♪"))
    }

    /** The first look comes from the shop; the ear corrects it once, and an instrument heard for a moment doesn't get on the stage. */
    @Test fun theSongIsReadSteadily() {
        val r = SongReader(); val f = SongFacts("a - b", "B", "A", genre = "Pop"); var t = SongTraits(); var now = 1_000L
        fun go(sec: Int, m: MusicState, facts: SongFacts = f) { repeat(sec * 2) { now += 500; t = r.read(m, facts, true, now) } }
        go(3, MusicState(available = true, kind = SoundKind.MUSIC, songKey = "a - b", levels = levels())); assertEquals(Look.POP, t.look); assertTrue(t.cast.isEmpty())
        go(2, MusicState(available = true, kind = SoundKind.MUSIC, songKey = "a - b", levels = levels(InstrumentGroup.BRASS to .6f))); assertTrue("two seconds are not enough", t.cast.isEmpty())
        val m = MusicState(available = true, kind = SoundKind.MUSIC, songKey = "a - b", summary = jazz("a - b"), levels = levels(InstrumentGroup.WOODWINDS to .5f, InstrumentGroup.BASS to .4f, InstrumentGroup.VOCALS to .7f))
        go(8, m); assertEquals(Look.JAZZ, t.look); assertEquals(setOf(Tool.SAX, Tool.DOUBLE_BASS), t.cast.map { it.tool }.toSet()); assertEquals(Voice.WOMAN, t.voice); assertTrue(t.singing > .3f); assertTrue(t.sad > .4f); assertEquals(92f, t.bpm!!, .1f); assertEquals(9, t.tonic); assertTrue(t.minor)
        // Another opinion in mid-song changes nothing any more.
        go(20, m.copy(summary = jazz("a - b").copy(styles = listOf(Scored("Rock---Punk", .9f))))); assertEquals(Look.JAZZ, t.look)
        // Somebody talks: the players rest, but stay.
        go(5, m.copy(kind = SoundKind.TALK, levels = levels())); assertTrue(t.talk); assertEquals(2, t.cast.size); assertEquals(0f, t.singing, 0f)
        // The next song doesn't inherit what was found out about this one.
        go(1, m, f.copy(key = "c - d", genre = "Rock")); assertEquals(Look.ROCK, t.look); assertEquals(Voice.SOMEONE, t.voice); assertNull(t.tonic)
        go(1, MusicState(), SongFacts("e - f", artist = "Noa Arbel feat. Dan Peretz")); assertEquals(2, t.singers); go(1, MusicState(), SongFacts("g - h", artist = "Simon & Sons", band = true)); assertEquals(1, t.singers)
        t = SongReader().read(m, f, false, 5_000); assertTrue(t.soundOnly); assertTrue(t.cast.isEmpty())
    }

    @Test fun theScale() { val c = SongTraits(tonic = 0).scale(); assertEquals(listOf(0, 2, 4, 5, 7, 9, 11), c.indices.filter { c[it] }); val a = SongTraits(tonic = 9, minor = true).scale(); assertEquals(c.toList(), a.toList()); assertTrue(SongTraits().scale().none { it }) }

    private fun hz(note: Int) = 440 * 2.0.pow((note - 69) / 12.0)
    /** A voice over a bass and a chord: the line of the voice is found. */
    @Test fun theMelodyIsFollowed() {
        val rate = 22_050; val tune = intArrayOf(72, 76, 79, 76, 74, 77, 81, 77); val n = rate * 4; val x = FloatArray(n)
        for (i in 0 until n) { val t = i / rate.toDouble(); val k = tune[(t * 2).toInt() % 8]; var s = 0.0; for (h in 1..5) s += sin(2 * PI * hz(k) * h * t) / h; s *= .30; for (c in intArrayOf(48, 60, 64, 67)) s += .07 * sin(2 * PI * hz(c) * t); s += .20 * sin(2 * PI * hz(36) * t); x[i] = (s * .5).toFloat() }
        val ear = Hearing(LoopSource(x, x, rate), setOf(Hearing.Want.TUNE)); ear.song = SongTraits(voice = Voice.WOMAN); var good = 0; var all = 0; var at = 0.0
        for (i in 0 until 480) { ear.next(1 / 60f); at += 1 / 60.0; val inside = (at * 2) % 1; if (at > 1 && inside > .35 && inside < .9) { all++; if (ear.tune.heard && ear.tune.tone == tune[(at * 2).toInt() % 8] % 12) good++ } }
        assertTrue("$good of $all", good > all * .7); assertTrue("notes ${ear.tune.notes}", ear.tune.notes in 6..40); assertTrue(ear.tune.past.maxOrNull()!! - ear.tune.past.filter { it >= 0 }.min() > .3f)
        val still = Hearing(LoopSource(FloatArray(n), FloatArray(n), rate), setOf(Hearing.Want.TUNE)); repeat(60) { still.next(1 / 60f) }; assertFalse("silence has no melody", still.tune.heard)
    }

    @Test fun partsOfTheSong() {
        val p = Parts(); val calm = FloatArray(20) { if (it < 4) .4f else .1f }; val big = FloatArray(20) { if (it > 10) .8f else .3f }; var turned = 0; val seen = HashSet<Parts.Part>()
        for (round in 0 until 3) { repeat(60 * 25) { p.next(1 / 60f, .3f + .01f * (it % 7), .2f, .5f, .2f, calm, it % 30 == 0); if (p.turned) turned++; seen += p.part }; repeat(60 * 25) { p.next(1 / 60f, .7f + .01f * (it % 7), .5f, 3f, .6f, big, it % 30 == 0); if (p.turned) turned++; seen += p.part } }
        assertTrue("$seen", Parts.Part.BIG in seen); assertTrue("turned $turned", turned in 3..12)
    }

    @Test fun namesFromTheLogs() {
        assertFalse(PeopleLookup.wholeAlias("Eric Burton", "Eric Burton Frederic")); assertTrue(PeopleLookup.wholeAlias("John Kennedy", "John Fitzgerald Kennedy")); assertTrue(PeopleLookup.wholeAlias("Dan Peretz", "Dan Peretz")); assertFalse(PeopleLookup.wholeAlias("Static", "Static X"))
        assertEquals(listOf("קיי בן סלמון"), WikiInfobox.names("קיי בן סלמון ו").filter { it.isNotBlank() }.distinct()); assertFalse(WikiInfobox.realName("ספרדי")); assertFalse(WikiInfobox.realName("Traditional")); assertTrue(WikiInfobox.realName("נעמי ספרדי"))
    }

    /** The cover is always there, the picture under it is never tiny, and on his kind of phone everything down to the tabs is in sight. */
    @Test fun roomForCoverAndPicture() {
        for (v in listOf(VisualizerStyle.BAND, VisualizerStyle.BARS, VisualizerStyle.OFF)) for (w in listOf(360, 390, 412)) for (h in listOf(330, 420, 500, 560, 600, 680, 760)) for (t in listOf(1f, 1.3f, 2f)) for (file in listOf(false, true)) for (n in 0..4) {
            val room = PlayerRoom(w.dp, h.dp, t, v, file); val z = if (n == 0) aloneSizes(room) else rowSizes(room, n, t >= 1.3f); val at = "$v $w×$h text $t file $file, $n people: cover ${z.cover}, picture ${z.moving}"
            assertTrue(at, z.cover >= 116.dp && z.cover <= (w - 40).dp); assertTrue(at, if (v == VisualizerStyle.OFF) z.moving == 0.dp else if (v.isLarge) z.moving >= 136.dp else z.moving >= 50.dp)
        }
        val z = rowSizes(PlayerRoom(412.dp, 610.dp, 1f, VisualizerStyle.BAND, false), 2, false); val used = z.cover + 10.dp + z.moving + vizFoot(VisualizerStyle.BAND, 1f) + 8.dp + 56.dp + 10.dp + z.people + 12.dp + 56.dp + 6.dp; assertTrue("used $used, picture ${z.moving}", used <= 612.dp && z.moving >= 160.dp && z.moving > z.cover)
        assertTrue("alone it is larger", aloneSizes(PlayerRoom(412.dp, 610.dp, 1f, VisualizerStyle.BAND, false)).moving > z.moving + 40.dp)
        for ((w, h, box) in listOf(Triple(915, 270, false), Triple(1280, 640, false), Triple(1000, 600, false), Triple(860, 440, true), Triple(860, 370, true))) { val low = h < 420; val width = sideWidth(w.dp, low); val q = sideSizes(h.dp, width, 1f, VisualizerStyle.BAND, box, low); assertTrue("$w×$h ${q.cover} ${q.moving}", q.cover >= 72.dp && q.moving >= 100.dp && q.cover + q.moving + vizFoot(VisualizerStyle.BAND, 1f) + (if (box) 76.dp else 0.dp) <= maxOf(h, 270).dp) }
        for (n in 1..2) { val q = hostSizes(PlayerRoom(412.dp, 610.dp, 1f, VisualizerStyle.PLANET, false), n); assertTrue("${q.cover} ${q.moving}", q.cover >= 110.dp && q.moving >= 136.dp) }
    }

    @Test fun arrowsGoThroughAllThatWork() {
        var v = VisualizerStyle.BARS; val seen = LinkedHashSet<VisualizerStyle>(); repeat(30) { v = vizStep(v, 1, setOf("SCOPE")); seen += v }; assertEquals(VIZ_ORDER.size - 2, seen.size); assertFalse(VisualizerStyle.OFF in seen); assertFalse(VisualizerStyle.SCOPE in seen)
        for (x in VIZ_ORDER) if (x != VisualizerStyle.OFF) assertEquals(x, vizStep(vizStep(x, 1, emptySet()), -1, emptySet())); assertEquals(VisualizerStyle.entries.size, VIZ_ORDER.toSet().size); assertEquals(VisualizerStyle.BAND, vizStep(VisualizerStyle.OFF, 1, emptySet()))
    }

    @Test fun sightsOfCitiesAndCountries() {
        assertEquals("iron tower", Landmarks.of(SongTraits(country = "FR", city = "Paris"))); assertEquals("strings bridge", Landmarks.of(SongTraits(country = "IL", city = "Jerusalem"))); assertEquals("azrieli", Landmarks.of(SongTraits(country = "IL", city = "Netanya"))); assertNull(Landmarks.of(SongTraits())); assertNull(Landmarks.of(SongTraits(country = "ZZ")))
    }
}
