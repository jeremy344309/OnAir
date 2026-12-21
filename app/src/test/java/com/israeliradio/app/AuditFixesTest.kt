package com.israeliradio.app

import com.israeliradio.app.analysis.HeadsLoader
import com.israeliradio.app.analysis.MelFrontend
import com.israeliradio.app.analysis.ProfileAccumulator
import com.israeliradio.app.analysis.Resampler
import com.israeliradio.app.analysis.SoundKind
import com.israeliradio.app.analysis.SoundScene
import com.israeliradio.app.analysis.ToneAnalyzer
import com.israeliradio.app.analysis.YamnetLabels
import com.israeliradio.app.analysis.halfToFloat
import com.israeliradio.app.songinfo.WikiInfobox
import com.israeliradio.app.songinfo.artistsMatch
import com.israeliradio.app.songinfo.cleanText
import com.israeliradio.app.songinfo.isOtherVersion
import com.israeliradio.app.songinfo.parseStreamTitle
import com.israeliradio.app.songinfo.repairMojibake
import com.israeliradio.app.songinfo.respace
import com.israeliradio.app.songinfo.songKey
import com.israeliradio.app.songinfo.spacelessHebrew
import com.israeliradio.app.songinfo.splitBilingualTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class AuditFixesTest {
    @Test fun bilingualDecorations() {
        assertEquals(null to "Tel Aviv (feat. נועה קירל)", splitBilingualTitle("Tel Aviv (feat. נועה קירל)"))
        assertEquals("יהלומים" to null, splitBilingualTitle("יהלומים (Sped Up)").let { it.first?.substringBefore(" (") to it.second })
        assertEquals("לולה" to "Lola", splitBilingualTitle("Lola (לולה)"))
        assertEquals(null to "Song (2024)", splitBilingualTitle("Song (2024)"))
    }

    @Test fun streamTitles() {
        assertNotNull(parseStreamTitle("Taylor Swift - 22"))
        assertNotNull(parseStreamTitle("Idina Menzel - Into the Unknown"))
        assertNull(parseStreamTitle("Static & Ben El - ???? ????"))
        assertNull(parseStreamTitle("להזמנות - 03-1234567"))
        assertNull(parseStreamTitle("Unknown - Unknown"))
        assertEquals("Simon & Garfunkel", parseStreamTitle("Simon &amp; Garfunkel - The Boxer")?.artist)
        assertEquals("עומר אדם", parseStreamTitle("òåîø àãí - úì àáéá")?.artist)
        assertNull(parseStreamTitle("\u200F - \u200F"))
    }

    @Test fun mojibakeAndClean() {
        assertEquals("שלום", repairMojibake("ùìåí"))
        assertEquals("Café", repairMojibake("Café"))
        assertEquals("a b", cleanText(" a\u200B  b\u200F "))
    }

    @Test fun matchingIgnoresAccentsAndJoiners() {
        assertTrue(artistsMatch("Beyonce", "Beyoncé"))
        assertEquals(songKey("א", "בית־ספר"), songKey("א", "בית ספר"))
        assertEquals(songKey("צ'ילבה", "x"), songKey("צ´ילבה", "x"))
    }

    @Test fun spacelessNames() {
        assertTrue(spacelessHebrew("לאזכרתיכמהיופיישבי"))
        assertFalse(spacelessHebrew("לא זכרתי כמה יופי יש בי"))
        assertEquals("לא זכרתי כמה יופי יש בי", respace("לאזכרתיכמהיופיישבי", listOf(null, "משהו אחר", "לא זכרתי כמה יופי יש בי")))
        assertNull(respace("לאזכרתיכמהיופיישבי", listOf("שיר אחר")))
    }

    @Test fun radioEditIsSameRecording() {
        assertFalse(isOtherVersion("Levels (Radio Edit) Levels - Single", "Levels"))
        assertTrue(isOtherVersion("Levels (Live)", "Levels"))
    }

    @Test fun wikiRefsAreNotPeople() {
        val names = WikiInfobox.names("[[ג'וני שועלי]]{{הערה|{{אקו\"ם|1044716}}, באתר [[אקו\"ם]]}}")
        assertEquals(listOf("ג'וני שועלי"), names)
        assertEquals(listOf("נעמי שמר", "יוסי בנאי"), WikiInfobox.names("נעמי שמר{{ש}}יוסי בנאי"))
    }

    // ---------------------------------------------------------------- music analysis

    private fun sine(freqs: List<Double>, seconds: Double, rate: Int = 16000, amp: Double = 0.2) =
        FloatArray((seconds * rate).toInt()) { i -> freqs.sumOf { f -> amp * sin(2 * PI * f * i / rate) }.toFloat() }

    @Test fun halfFloats() {
        assertEquals(1f, halfToFloat(0x3C00), 0f)
        assertEquals(-2f, halfToFloat(0xC000), 0f)
        assertEquals(0.5f, halfToFloat(0x3800), 0f)
        assertTrue(halfToFloat(0x7C00).isInfinite())
    }

    @Test fun melFrontendShape() {
        val x = sine(listOf(440.0), 2.2)
        val out = FloatArray(MelFrontend.PATCH * MelFrontend.BANDS)
        assertEquals(MelFrontend.PATCH, MelFrontend.compute(x, out, MelFrontend.PATCH))
        // A 440 Hz tone: the loudest band is the one around 440 Hz, and values are finite.
        val row = out.copyOfRange(10 * 96, 11 * 96)
        assertTrue(row.all { it.isFinite() && it >= 0f })
        val peak = row.indices.maxByOrNull { row[it] }!!
        assertTrue("peak band $peak", peak in 10..18)
    }

    @Test fun resamplerRemovesHighFrequencies() {
        // 12 kHz at 44.1 kHz can't exist at 16 kHz: it must be filtered out, not folded down to 4 kHz.
        val hi = Resampler.to16k(sine(listOf(12000.0), 1.0, 44100), 44100)
        val lo = Resampler.to16k(sine(listOf(1000.0), 1.0, 44100), 44100)
        fun rms(a: FloatArray) = sqrt(a.drop(200).dropLast(200).sumOf { (it * it).toDouble() } / (a.size - 400))
        assertTrue("12 kHz leaked: ${rms(hi)}", rms(hi) < 0.01)
        assertTrue("1 kHz lost: ${rms(lo)}", abs(rms(lo) - 0.2 / sqrt(2.0)) < 0.02)
        assertTrue("size ${lo.size}", abs(lo.size - 16000) <= 2)
    }

    @Test fun keyOfAChord() {
        // C major triad over several octaves → C major (or its relative A minor at worst).
        val x = sine(listOf(130.81, 164.81, 196.0, 261.63, 329.63, 392.0, 523.25), 6.0, amp = 0.05)
        val k = ToneAnalyzer.keyFromChroma(ToneAnalyzer.chroma(x)!!)
        assertNotNull(k)
        assertTrue("got ${k!!.name()}", (k.tonic == 0 && !k.minor) || (k.tonic == 9 && k.minor))
    }

    @Test fun tempoOfAClickTrack() {
        for (bpm in listOf(90.0, 120.0, 140.0)) {
            val rate = 16000
            val x = FloatArray(rate * 12)
            val period = (60.0 / bpm * rate).toInt()
            var p = 0
            while (p < x.size) { for (i in 0 until 400) if (p + i < x.size) x[p + i] = (sin(i * 0.9) * (1 - i / 400.0)).toFloat() * 0.8f; p += period }
            val t = ToneAnalyzer.tempo(ToneAnalyzer.onsetEnvelope(x))
            assertNotNull(t)
            assertEquals("for $bpm", bpm, t!!.first.toDouble(), bpm * 0.04)
        }
    }

    @Test fun soundKinds() {
        val labels = YamnetLabels(listOf("Speech", "Music", "Singing", "Conversation"))
        val scene = SoundScene(labels)
        assertEquals(SoundKind.QUIET, scene.classify(0.9f, 0f, 0.0001f))
        assertEquals(SoundKind.MUSIC, scene.classify(0.8f, 0.1f, 0.1f))
        assertEquals(SoundKind.TALK, scene.classify(0.05f, 0.8f, 0.1f))
        // Rap: speech-like vocals over music count as music.
        assertEquals(SoundKind.MUSIC, scene.classify(0.4f, 0.5f, 0.1f, singing = 0.3f))
    }

    @Test fun profileEdgeCases() {
        val acc = ProfileAccumulator(List(400) { if (it == 399) "Non-Music---Speech" else "Rock---Style$it" }, emptyMap(), null)
        val s0 = acc.summary()
        assertFalse(s0.ready)
        assertTrue(s0.styles.isEmpty())
        // A patch that sounds like speech is ignored.
        val talk = FloatArray(400).also { it[399] = 0.9f }
        assertFalse(acc.addPatch(talk, FloatArray(1280)))
        val rock = FloatArray(400).also { it[5] = 0.8f }
        repeat(4) { assertTrue(acc.addPatch(rock, FloatArray(1280))) }
        val s = acc.summary()
        assertTrue(s.ready)
        assertEquals("Rock---Style5", s.styles.first().label)
    }

    @Test fun headsFileReads() {
        // A tiny heads file: one 2→2 softmax layer.
        val bin = java.nio.ByteBuffer.allocate(12 + 8 + 8).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        bin.putInt(2); bin.putInt(2); bin.putInt(3)
        listOf(0x3C00, 0, 0, 0x3C00).forEach { bin.putShort(it.toShort()) }
        bin.putFloat(0f); bin.putFloat(0f)
        val heads = HeadsLoader.load("""{"embedding":2,"heads":[{"name":"t","offset":0,"layers":1,"classes":["a","b"]}]}""", bin.array())
        val p = heads["t"]!!.predict(floatArrayOf(2f, 0f))
        assertTrue(p[0] > p[1])
        assertEquals(1f, p.sum(), 1e-5f)
        // A broken head is skipped, not fatal.
        assertTrue(HeadsLoader.load("""{"embedding":2,"heads":[{"name":"t","offset":99,"layers":1}]}""", bin.array()).isEmpty())
    }

    @Test
    fun liveLevelsUseTheRealScoreRange() {
        val sc = com.israeliradio.app.analysis.SoundScene.Companion
        assertEquals(0f, sc.scale(0.001f, 0.0015f, 0.04f), 0f)
        assertEquals(1f, sc.scale(0.2f, 0.0015f, 0.04f), 0f)
        // A typical guitar score in a guitar song (≈0.006–0.02) gives a visible, not full, level.
        val mid = sc.scale(0.008f, 0.0015f, 0.04f)
        assertTrue("got $mid", mid in 0.35f..0.7f)
        assertEquals(0f, sc.scale(Float.NaN, 0.0015f, 0.04f), 0f)
    }

    @Test
    fun keyIsShownWithItsRelative() {
        val c = com.israeliradio.app.analysis.MusicKey(0, false, 0.8f)
        assertEquals("C major / A minor", c.pairName())
        assertEquals("A minor / C major", com.israeliradio.app.analysis.MusicKey(9, true, 0.8f).pairName())
        assertEquals("F♯ minor / A major", com.israeliradio.app.analysis.MusicKey(6, true, 0.8f).pairName())
        assertEquals("B major / G♯ minor", com.israeliradio.app.analysis.MusicKey(11, false, 0.8f).pairName())
        assertEquals("B♭ minor / D♭ major", com.israeliradio.app.analysis.MusicKey(10, true, 0.8f).pairName())
    }

    @Test
    fun realSongsNamedLikePlaceholders() {
        val t = com.israeliradio.app.songinfo.parseStreamTitle("Meghan Trainor - Title")
        assertEquals("Title", t?.title)
        assertEquals(null, com.israeliradio.app.songinfo.parseStreamTitle("Artist - Title"))
        assertEquals(null, com.israeliradio.app.songinfo.parseStreamTitle("Unknown - Unknown"))
    }

    @Test
    fun rollingProfileForgetsOldTone() {
        val acc = com.israeliradio.app.analysis.ProfileAccumulator(emptyList(), emptyMap(), null)
        acc.rolling = true
        val cMajor = FloatArray(12).also { it[0] = 1f; it[4] = 0.8f; it[7] = 0.9f }
        val fsMajor = FloatArray(12).also { it[6] = 1f; it[10] = 0.8f; it[1] = 0.9f }
        val dummy = com.israeliradio.app.analysis.ToneAnalyzer.analyze(FloatArray(16000 * 4) { (kotlin.math.sin(it * 0.1)).toFloat() * 0.2f }, null)
        repeat(10) { acc.addTone(dummy, cMajor) }
        repeat(6) { acc.addTone(dummy, fsMajor) }
        val ch = acc.chromaSoFar()
        // Only the last 6 (F♯) remain.
        assertTrue(ch[0] < 0.01f && ch[6] > 5f)
    }

    @Test
    fun hostsFromShowTitles() {
        val h = { s: String? -> com.israeliradio.app.songinfo.PeopleLookup.hostFromTitle(s) }
        assertEquals("אחינעם בר", h("אחינעם בר"))
        assertEquals("מאיה אלקולומברה", h("מאיה אלקולומברה"))
        assertEquals("ערן אליקים", h("עשורים עם ערן אליקים"))
        assertEquals("ליהיא אם", h("הג'אם של קוטנר | עם ליהיא אם"))
        assertEquals("נוי בן חיים", h("אגן הים התיכון - המהדורה היומית בהגשת נוי בן חיים"))
        assertEquals(null, h("מוזיקה ישראלית ברצף"))
        assertEquals(null, h("בוקר טוב ישראל"))
        assertEquals(null, h("NON STOP MUSIC"))
        assertEquals(null, h("הקשב!"))
        assertEquals(null, h("רצועת הסכתים"))
    }

    @Test
    fun galgalatzImagesAskForJpeg() {
        val u = com.israeliradio.app.schedule.GlzLiveParser.glzImage("https://glz.co.il/media/mtym33s5/a.png?anchor=center&mode=crop&width=300&height=200")
        assertTrue(u.endsWith("&format=jpg&quality=85"))
        assertEquals("https://example.com/a.png", com.israeliradio.app.schedule.GlzLiveParser.glzImage("https://example.com/a.png"))
    }

    @Test
    fun fileNamesGiveArtistAndTitle() {
        assertEquals("Idan Raichel" to "Mima'amakim", com.israeliradio.app.data.FileTags.fromName("Idan Raichel - Mima'amakim"))
        assertEquals("עומר אדם" to "תל אביב", com.israeliradio.app.data.FileTags.fromName("עומר אדם – תל אביב"))
        assertEquals(null, com.israeliradio.app.data.FileTags.fromName("Track 01"))
    }

    @Test
    fun backgroundFollowsTheMood() {
        val c = com.israeliradio.app.ui.ArtColors(androidx.compose.ui.graphics.Color.Red, androidx.compose.ui.graphics.Color.Blue, androidx.compose.ui.graphics.Color.Green, false)
        val party = com.israeliradio.app.analysis.MusicSummary(happy = .9f, sad = .05f, relaxed = .1f, aggressive = .6f, party = .9f, danceable = .9f)
        val sad = com.israeliradio.app.analysis.MusicSummary(happy = .05f, sad = .9f, relaxed = .8f, aggressive = .05f, party = .05f, danceable = .1f)
        val a = com.israeliradio.app.ui.ambienceFor(c, null, party, talk = false, followMood = true)!!
        val b = com.israeliradio.app.ui.ambienceFor(c, null, sad, talk = false, followMood = true)!!
        val t = com.israeliradio.app.ui.ambienceFor(c, c, party, talk = true, followMood = true)!!
        assertTrue(a.speed > b.speed && a.brightness > b.brightness && a.pulse && !b.pulse)
        assertTrue(t.speed < b.speed && !t.pulse)
        assertEquals(null, com.israeliradio.app.ui.ambienceFor(null, null, party, talk = false, followMood = true))
    }

    @Test
    fun filesNeverReachReports() {
        val m = Diag.scrub("play local:content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2FMy%20Song.mp3 now")
        assertTrue(m.startsWith("play a file of yours (#") && m.endsWith(" now") && !m.contains("Song"))
        assertEquals("fm100: [station] A – B", Diag.scrub("fm100: [station] A – B"))
    }

    @Test
    fun showTitlesWithPrefixesAreNotHosts() {
        assertEquals(null, com.israeliradio.app.songinfo.PeopleLookup.hostFromTitle("הבוקר של כולם"))
        assertEquals(null, com.israeliradio.app.songinfo.PeopleLookup.hostFromTitle("והלהיטים הגדולים"))
        assertEquals("אחינעם בר", com.israeliradio.app.songinfo.PeopleLookup.hostFromTitle("אחינעם בר"))
    }

    @Test
    fun chordsFromChroma() {
        fun chord(vararg pcs: Int) = FloatArray(12).also { c -> pcs.forEach { c[it] = 1f } }
        val f = com.israeliradio.app.analysis.ChordFinder
        assertEquals(9 + 12, f.match(chord(9, 0, 4)))      // A minor
        assertEquals(5, f.match(chord(5, 9, 0)))           // F major
        assertEquals(-1, f.match(FloatArray(12) { 1f }))   // noise: no chord
        // A real mix: every note a little, the chord's notes more.
        val mix = FloatArray(12) { 0.7f }.also { it[7] = 1f; it[11] = 0.95f; it[2] = 0.9f }
        assertEquals(7, f.match(mix))                      // G major
        // A 3-chord loop G C D, not shown as four chords.
        val three = intArrayOf(7, 7, 0, 0, 2, 2)
        assertEquals(listOf(7, 0, 2), f.progression(IntArray(30) { three[it % 6] }))
        // Am F C G four times, two blocks each.
        val loop = intArrayOf(21, 21, 5, 5, 0, 0, 7, 7)
        val blocks = IntArray(32) { loop[it % 8] }
        assertEquals(listOf(21, 5, 0, 7), f.main(blocks).map { it.first })
        assertEquals(listOf(21, 5, 0, 7), f.progression(blocks))
        assertEquals("Am", f.name(21)); assertEquals("B♭", f.name(10, flats = true))
    }

    @Test
    fun databaseGenreOnlyWhenItDiffers() {
        val s = com.israeliradio.app.analysis.MusicSummary(styles = listOf(com.israeliradio.app.analysis.Scored("Rock---Pop Rock", 0.4f)))
        val g = com.israeliradio.app.analysis.MusicGlossary
        assertEquals(null, g.differentGenre("Pop", s))
        assertEquals(null, g.differentGenre("Israeli Pop", s))
        assertEquals("Mizrahi", g.differentGenre("Mizrahi", s))
        val hh = com.israeliradio.app.analysis.MusicSummary(styles = listOf(com.israeliradio.app.analysis.Scored("Hip Hop---Trap", 0.4f)))
        assertEquals(null, g.differentGenre("Hip-Hop/Rap", hh))
        assertEquals(null, g.differentGenre(null, s))
    }

    @Test
    fun fileQualityLabels() {
        val f = com.israeliradio.app.data.FileTags
        assertEquals("FLAC · 44.1 kHz · 16-bit · 1,020 kbps · stereo", f.qualityLabel("audio/flac", 1020, 44100, 16, 2))
        assertEquals("MP3 · 48 kHz · 320 kbps · stereo", f.qualityLabel("audio/mpeg", 320, 48000, 16, 2))
        assertEquals(null, f.qualityLabel(null, null, null, null, null))
    }

    @Test
    fun instrumentTimelineAndShare() {
        val acc = com.israeliradio.app.analysis.ProfileAccumulator(emptyList(), emptyMap(), null)
        val g = com.israeliradio.app.analysis.InstrumentGroup.GUITAR
        repeat(10) { acc.addLevels(mapOf(g to 0.9f), 1f) }   // first 10 s: guitar
        repeat(10) { acc.addLevels(mapOf(g to 0.0f), 1f) }   // next 10 s: none
        val s = acc.summary()
        assertEquals(0.5f, s.share[g.name]!!, 0.01f)
        assertEquals("9900", s.timeline[g.name])
    }

    @Test
    fun keysAreSpelledByLetter() {
        assertEquals("F♯ G♯ A♯ B C♯ D♯ E♯", com.israeliradio.app.analysis.MusicKey(6, false, 1f).scaleNotes().joinToString(" ") { it.second })
        assertEquals("D♯m", com.israeliradio.app.analysis.ChordFinder.name(3 + 12, com.israeliradio.app.analysis.MusicKey(11, false, 1f)))
        assertEquals("G♭", com.israeliradio.app.analysis.ChordFinder.name(6, com.israeliradio.app.analysis.MusicKey(1, false, 1f)))
    }
}
