package com.israeliradio.app

import com.israeliradio.app.playback.KaraokeCore
import com.israeliradio.app.playback.Leveler
import com.israeliradio.app.playback.VoiceNet
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/** 2.8: karaoke. The network itself is tried on the emulators; here one that is made up. */
class Build280Test {
    private fun net(share: (Int) -> Float) = VoiceNet { _, y -> for (f in 0 until VoiceNet.FRAMES) for (b in 0 until VoiceNet.BINS) { y.put((f * VoiceNet.BINS + b) * 2, share(b)); y.put((f * VoiceNet.BINS + b) * 2 + 1, share(b)) } }
    private val nobody = net { 0f }
    /** Two tones: 300 Hz, and one of 1500 Hz that stands for the singer; a little apart on the two sides. */
    private fun sound(rate: Int, ch: Int, seconds: Double) = ShortArray((rate * seconds).toInt() * ch) { val i = it / ch; val t = i.toDouble() / rate; val s = if (ch == 2 && it % 2 == 1) .7 else 1.0; ((sin(2 * PI * 300 * t) * s + sin(2 * PI * 1500 * t)) * 9000).toInt().toShort() }
    private fun loud(x: ShortArray, rate: Int, ch: Int, hz: Double, from: Int, to: Int): Double { var a = 0.0; var b = 0.0; for (i in from until to) { val v = x[i * ch] / 32768.0; a += v * sin(2 * PI * hz * i / rate); b += v * kotlin.math.cos(2 * PI * hz * i / rate) }; return 2 * kotlin.math.sqrt(a * a + b * b) / (to - from) }

    /** The player and the worker by turns; [each] is called with how much has gone in. */
    private fun play(c: KaraokeCore, x: ShortArray, ch: Int, net: VoiceNet, seed: Int = 1, works: (Int) -> Boolean = { true }, each: (Int) -> Unit = {}): ShortArray {
        val r = Random(seed); val out = ShortArray(x.size); var got = 0L; var at = 0; val t = ShortArray(4096); val o = ShortArray(4096); var idle = 0
        while (got < x.size) {
            while (true) { val before = got; val n = c.take(t, 1024 * ch); if (n == 0) break; System.arraycopy(t, 0, out, got.toInt(), n); got += n; if (c.original(before, o, n)) for (i in 0 until n) assertEquals("the original of $before+$i", x[(before + i).toInt()], o[i]) }
            each(at)
            if (at < x.size && !c.full()) { val n = minOf((r.nextInt(100, 1900)) * ch, x.size - at); val p = x.copyOfRange(at, at + n); if (c.passes()) { System.arraycopy(p, 0, out, got.toInt(), n); got += n; c.passed(n) } else c.put(p, n); at += n; if (at == x.size) c.end() }
            else if (works(at)) { c.work(net, 0); idle = 0 } else if (++idle > 3) { c.rescue(); idle = 0 }
        }
        assertEquals(x.size.toLong(), got); assertFalse(c.holds); return out
    }

    @Test fun nothingIsLostAndNothingChangesWithoutASinger() {
        for ((rate, ch) in listOf(44_100 to 2, 48_000 to 2, 22_050 to 1, 32_000 to 2, 16_000 to 1)) { val x = sound(rate, ch, 6.3); val c = KaraokeCore(); c.configure(rate, ch); c.turn(true); val y = play(c, x, ch, nobody); var most = 0; for (i in x.indices) most = maxOf(most, abs(x[i] - y[i])); assertTrue("$rate/$ch differs by $most", most <= 2) }
    }

    @Test fun theSingerGoesTheMusicStays() {
        val rate = 44_100; val x = sound(rate, 2, 8.0); val line = 1500 / 10.77; val c = KaraokeCore(); c.configure(rate, 2); c.turn(true); val y = play(c, x, 2, net { if (abs(it - line) < 25) .97f else .02f })
        val a = rate * 3; val b = rate * 6; assertTrue("singer ${loud(y, rate, 2, 1500.0, a, b)} of ${loud(x, rate, 2, 1500.0, a, b)}", loud(y, rate, 2, 1500.0, a, b) < .03 * loud(x, rate, 2, 1500.0, a, b)); assertTrue(loud(y, rate, 2, 300.0, a, b) > .9 * loud(x, rate, 2, 300.0, a, b))
        c.flush(); c.strength = .68f; val soft = play(c, x, 2, net { if (abs(it - line) < 25) 1f else 0f }); assertEquals(.32, loud(soft, rate, 2, 1500.0, a, b) / loud(x, rate, 2, 1500.0, a, b), .03)
    }

    @Test fun onAndOffInTheMiddle() {
        val rate = 44_100; val x = sound(rate, 2, 14.0); val c = KaraokeCore(); c.configure(rate, 2); var on = false
        val y = play(c, x, 2, net { 1f }, 5) { at -> val want = (at / (rate * 2)) in 3..6 || at / (rate * 2) in 10..12; if (want != on) { on = want; c.turn(want) } }
        fun rms(s: Double): Double { var q = 0.0; for (i in 0 until rate / 4) { val v = y[((s * rate).toInt() + i) * 2].toDouble(); q += v * v }; return kotlin.math.sqrt(q / (rate / 4)) }
        assertTrue(rms(1.0) > 5000); assertTrue("${rms(5.0)}", rms(5.0) < 60); assertTrue(rms(9.4) > 5000); assertTrue("${rms(11.0)}", rms(11.0) < 60); assertTrue(rms(13.7) > 5000)
        // No jump louder than the sound itself has: it changes softly.
        var most = 0; for (i in 1 until y.size / 2) most = maxOf(most, abs(y[i * 2] - y[i * 2 - 2])); var own = 0; for (i in 1 until x.size / 2) own = maxOf(own, abs(x[i * 2] - x[i * 2 - 2])); assertTrue("$most, $own", most <= own * 1.15)
    }

    @Test fun aWorkerThatIsLateOrGone() {
        val rate = 44_100; val x = sound(rate, 2, 9.0); val c = KaraokeCore(); c.configure(rate, 2); c.turn(true); val y = play(c, x, 2, net { 1f }, 7, works = { it < rate * 2 * 3 }); assertArrayEquals("as sent once nobody works", x.copyOfRange(rate * 2 * 5, rate * 2 * 8), y.copyOfRange(rate * 2 * 5, rate * 2 * 8)); assertTrue(c.late >= 3)
        val d = KaraokeCore(); d.configure(rate, 2); d.turn(true); d.put(x, 20_000); d.giveBack(); val t = ShortArray(20_000); assertEquals(20_000, d.take(t, 20_000)); assertArrayEquals(x.copyOf(20_000), t); assertTrue(d.passes())
    }

    @Test fun whatDoesNotFitPassesAndAJumpForgets() {
        val c = KaraokeCore(); c.configure(48_000, 6); c.turn(true); assertTrue(c.passes()); c.configure(44_100, 2); assertFalse(c.passes()); c.put(ShortArray(8_000), 8_000); assertTrue(c.holds); c.flush(); assertFalse(c.holds); assertFalse(c.full()); c.turn(false); assertTrue(c.passes())
    }

    @Test fun yearsUnderThePhotos() {
        val day = java.time.LocalDate.of(2026, 12, 27); fun y(born: String?, died: String? = null, group: Boolean = false, active: Boolean = false, he: Boolean = false) = com.israeliradio.app.songinfo.shortYears(com.israeliradio.app.songinfo.PersonInfo("x", found = true, born = born, died = died, isGroup = group, active = active), he, day)
        assertEquals("age 67", y("1959-06-24")); assertEquals("age ~67", y("1959")); assertEquals("1946–2021", y("1946-01-01", "2021-05-05")); assertEquals("1960–1970", y("1960", "1970", true)); assertEquals("1995–", y("1995", null, true, true)); assertEquals("formed 1995", y("1995", null, true)); assertEquals("גיל 67", y("1959-06-24", he = true)); assertEquals(null, y(null))
        // What was found out later counts in every place; until then nothing is claimed.
        val b = com.israeliradio.app.songinfo.PersonInfo("later", found = true, qid = "Qtest", isGroup = true, born = "1962"); assertEquals("(formed 1962)", com.israeliradio.app.ui.ageTag(b, false))
        com.israeliradio.app.songinfo.Lives.put(b, b.copy(died = "1970")); assertEquals("(1962–1970)", com.israeliradio.app.ui.ageTag(b, false)); assertEquals("1962–1970", com.israeliradio.app.songinfo.shortYears(b, false)); assertEquals(null, com.israeliradio.app.songinfo.shortYears(null, false))
        // One more line under the photos, and everything down to the tabs still has its place.
        for (v in listOf(com.israeliradio.app.ui.VisualizerStyle.BAND, com.israeliradio.app.ui.VisualizerStyle.BARS)) { val a = com.israeliradio.app.ui.rowSizes(room(v, false), 4, false); val b = com.israeliradio.app.ui.rowSizes(room(v, true), 4, false); assertTrue("${a.people} ${b.people}", b.people > a.people); assertTrue(b.cover.value >= 116f && b.cover <= a.cover) }
    }
    private fun room(v: com.israeliradio.app.ui.VisualizerStyle, years: Boolean) = com.israeliradio.app.ui.PlayerRoom(androidx.compose.ui.unit.Dp(412f), androidx.compose.ui.unit.Dp(610f), 1f, v, false, years)

    /** With the singer out it is quieter; that must not turn the music up. */
    @Test fun levelerGoesByWhatWasSent() {
        val sent = ShortArray(44_100 * 2) { (sin(it * .05) * 6000).toInt().toShort() }; val a = Leveler(); val b = Leveler(); repeat(20) { a.process(sent.copyOf(), 2); b.process(ShortArray(sent.size) { (sent[it] / 4).toShort() }, 2, sent.size, sent) }; assertEquals(a.currentGainDb, b.currentGainDb, .01)
    }
}
