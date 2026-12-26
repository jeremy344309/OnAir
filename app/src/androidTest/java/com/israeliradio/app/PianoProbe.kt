package com.israeliradio.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.israeliradio.app.viz.Hearing
import com.israeliradio.app.viz.LoopSource
import com.israeliradio.app.viz.PianoScene
import com.israeliradio.app.viz.SampleSound
import com.israeliradio.app.viz.VizWords
import org.junit.Test
import org.junit.runner.RunWith

/** Draws the piano's parts one after the other, to find the one an emulator can't take. */
@RunWith(AndroidJUnit4::class)
class PianoProbe {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val s = Screen(ctx, "piano")

    @Test fun parts() {
        s.noUpdates(ctx); val sc = ActivityScenario.launch(MainActivity::class.java); Thread.sleep(3_000)
        val p = Paint(); fun ink(sh: Shader?, color: Int = Color.WHITE) = p.apply { reset(); isAntiAlias = true; this.color = color; shader = sh }
        fun lin(y0: Float, y1: Float, vararg c: Int) = LinearGradient(0f, y0, 0f, y1, c, null, Shader.TileMode.CLAMP)
        var t = 0
        val words = VizWords("a", "b", "c", "d", "e", "f", "g", "h", "i", "j", android.graphics.Typeface.DEFAULT_BOLD); val piano = PianoScene(words); val ear = Hearing(SampleSound.both.let { LoopSource(it.first, it.second, SampleSound.RATE) }, piano.wants)
        val white = lin(500f, 760f, 0xFFD9D3C6.toInt(), 0xFFF3EEE2.toInt()); val white4 = LinearGradient(0f, 500f, 0f, 760f, intArrayOf(0xFFD9D3C6.toInt(), 0xFFFBF8F0.toInt(), 0xFFF3EEE2.toInt(), 0xFFC9C2B2.toInt()), floatArrayOf(0f, .12f, .93f, 1f), Shader.TileMode.CLAMP)
        val stages: List<Pair<String, (Canvas) -> Unit>> = listOf(
            "plain round keys" to { c -> for (i in 0 until 29) c.drawRoundRect(i * 34f + .8f, 495f, i * 34f + 33.2f, 760f, 4.8f, 4.8f, ink(null, 0xFFDDDDDD.toInt())) },
            "two colors" to { c -> for (i in 0 until 29) c.drawRoundRect(i * 34f + .8f, 495f, i * 34f + 33.2f, 760f, 4.8f, 4.8f, ink(white)) },
            "four colors" to { c -> for (i in 0 until 29) c.drawRoundRect(i * 34f + .8f, 495f, i * 34f + 33.2f, 760f, 4.8f, 4.8f, ink(white4)) },
            "new colors every time" to { c -> for (i in 0 until 6) c.drawRoundRect(i * 134f, 495f, i * 134f + 33f, 760f, 4.8f, 4.8f, ink(lin(495f, 760f, Color.HSVToColor(floatArrayOf((t * 3 + i * 40) % 360f, .7f, 1f)), Color.HSVToColor(floatArrayOf((t * 3 + i * 40) % 360f, .9f, .8f)))).apply { alpha = 120 + t % 100 }) },
            "falling notes" to { c -> for (i in 0 until 12) { val y = (t * 4 + i * 50) % 480f; c.drawRoundRect(i * 80f, y, i * 80f + 27f, y + maxOf(6f, i * 20f), 12f, 12f, ink(lin(y, y + 100, 0xAAFF8800.toInt(), 0xEEFF2200.toInt()))) } },
            "glow" to { c -> for (i in 0 until 6) { val x = i * 150f + 60; c.save(); c.clipRect(x - 88, 412f, x + 88, 500f); c.drawRect(x - 88, 412f, x + 88, 500f, ink(RadialGradient(x, 500f, 88f, intArrayOf(Color.argb(80 + t % 60, 255, 120, 0), Color.argb(0, 255, 120, 0)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP))); c.restore() } },
            "fading background" to { c -> c.drawRect(0f, 0f, 990f, 500f, ink(lin(0f, 500f, 0xFF0C0A1C.toInt(), 0xFF1D1840.toInt()))); c.drawRect(0f, 0f, 990f, 250f, ink(lin(250f, 0f, 0x000C0A1C, 0xFF0C0A1C.toInt()))) },
            "the whole piano, small" to { c -> ear.next(1f / 60); piano.draw(c, 480f, 320f, ear) },
            "the whole piano" to { c -> ear.next(1f / 60); piano.draw(c, 990f, 760f, ear) },
        )
        var now: (Canvas) -> Unit = {}
        sc.onActivity { a -> a.addContentView(object : View(a) { override fun onDraw(c: Canvas) { c.drawColor(Color.BLACK); c.translate(40f, 200f); now(c); t++; invalidate() } }, ViewGroup.LayoutParams(-1, -1)) }
        for ((name, f) in stages) { s.log("now: $name"); sc.onActivity { now = f; t = 0 }; Thread.sleep(8_000); s.log("drawn: $t"); s.shot(name.replace(' ', '_').replace(",", "")) }
        s.log("== done, 0 problems"); runCatching { sc.close() }
    }
}
