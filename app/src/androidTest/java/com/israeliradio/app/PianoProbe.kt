package com.israeliradio.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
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
        var t = 0
        val words = VizWords("a", "b", "c", "d", "e", "f", "g", "h", "i", "j", android.graphics.Typeface.DEFAULT_BOLD); val piano = PianoScene(words); val meter = com.israeliradio.app.viz.MeterScene(words); val small = com.israeliradio.app.viz.MeterScene(words); val ear = Hearing(SampleSound.both.let { LoopSource(it.first, it.second, SampleSound.RATE) }, piano.wants + meter.wants)
        val stages: List<Pair<String, (Canvas) -> Unit>> = listOf(
            "needles" to { c -> ear.next(1f / 60); meter.draw(c, 990f, 720f, ear) },
            "needles again" to { c -> ear.next(1f / 60); meter.draw(c, 990f, 720f, ear) },
            "needles, small" to { c -> ear.next(1f / 60); small.draw(c, 480f, 360f, ear) },
            "the whole piano" to { c -> ear.next(1f / 60); piano.draw(c, 990f, 760f, ear) },
        )
        var now: (Canvas) -> Unit = {}
        sc.onActivity { a -> a.addContentView(object : View(a) { override fun onDraw(c: Canvas) { c.drawColor(Color.BLACK); c.translate(40f, 200f); now(c); t++; invalidate() } }, ViewGroup.LayoutParams(-1, -1)) }
        for ((name, f) in stages) { s.log("now: $name"); now = f; t = 0; Thread.sleep(15_000); s.log("drawn: $t"); s.shot(name.replace(' ', '_').replace(",", "")) }
        s.log("== done, 0 problems"); runCatching { sc.close() }
    }
}
