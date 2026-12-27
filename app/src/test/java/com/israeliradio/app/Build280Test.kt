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
        val y = play(c, x, 2, net { 1f }, 5) { at -> val want = (at / (rate * 2)) in 3..6 || at / (rate * 2) in 10..11; if (want != on) { on = want; c.turn(want) } }
        fun rms(s: Double): Double { var q = 0.0; for (i in 0 until rate / 4) { val v = y[((s * rate).toInt() + i) * 2].toDouble(); q += v * v }; return kotlin.math.sqrt(q / (rate / 4)) }
        assertTrue(rms(1.0) > 5000); assertTrue("${rms(5.0)}", rms(5.0) < 60); assertTrue(rms(9.4) > 5000); assertTrue("${rms(10.9)}", rms(10.9) < 60); assertTrue(rms(13.6) > 5000)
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

    /** With the singer out it is quieter; that must not turn the music up. */
    @Test fun levelerGoesByWhatWasSent() {
        val sent = ShortArray(44_100 * 2) { (sin(it * .05) * 6000).toInt().toShort() }; val a = Leveler(); val b = Leveler(); repeat(20) { a.process(sent.copyOf(), 2); b.process(ShortArray(sent.size) { (sent[it] / 4).toShort() }, 2, sent.size, sent) }; assertEquals(a.currentGainDb, b.currentGainDb, .01)
    }
}
