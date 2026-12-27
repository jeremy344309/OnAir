package com.israeliradio.app

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.israeliradio.app.ShowcaseActivity.Show
import com.israeliradio.app.ui.PlayerLayout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Every arrangement of the player with invented people: pictures, and whether the tabs stay in sight. */
@RunWith(AndroidJUnit4::class)
class LayoutsTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val s = Screen(ctx, "lay")

    @Test fun pictures() {
        val a = ActivityScenario.launch<ShowcaseActivity>(android.content.Intent(ctx, ShowcaseActivity::class.java)); Thread.sleep(2_500)
        fun show(name: String, x: Show, fits: Boolean = true) {
            s.ins.runOnMainSync { ShowcaseActivity.show = x }; s.dev.waitForIdle(1_500); Thread.sleep(350); s.shot(name)
            val b = ShowcaseActivity.below; if (x.page == "player") { if (fits) s.must(b >= 0, "$name: the tabs are in sight ($b dp to spare)") else s.log("$name: $b") }
        }
        for (l in PlayerLayout.entries) {
            for (n in listOf(0, 1, 2, 3, 4)) show("${l}_$n", Show(l, n)); show("${l}_9", Show(l, 9)); show("${l}_he4", Show(l, 4, he = true)); show("${l}_he2", Show(l, 2, he = true))
            show("${l}_searching", Show(l, 0, searching = true)); show("${l}_4_text13", Show(l, 4, text = 1.3f), false); show("${l}_4_text20", Show(l, 4, text = 2f), false); show("${l}_he2_text13", Show(l, 2, he = true, text = 1.3f), false)
            show("${l}_4_small", Show(l, 4, width = 360, height = 640), false); show("${l}_4_360", Show(l, 4, width = 360, height = 740)); show("${l}_4_412", Show(l, 4, width = 412, height = 915))
        }
        for (l in PlayerLayout.entries) for (n in listOf(0, 2, 4)) show("${l}_band_$n", Show(l, n, width = 412, height = 915, moving = com.israeliradio.app.ui.VisualizerStyle.BAND), l == PlayerLayout.ROW || l == PlayerLayout.LARGE)
        for (look in listOf("DAY", "STUDIO", "RETRO", "NEON", "SEA", "BLOCKS")) show("look_$look", Show(PlayerLayout.ROW, 4, look = look))
        for (n in 1..2) { show("host_$n", Show(people = n, page = "host")); show("host_he_$n", Show(people = n, he = true, page = "host")) }
        show("host_small", Show(people = 2, page = "host", width = 360, height = 640)); show("choice", Show(page = "choice")); show("choice_he", Show(PlayerLayout.AROUND, he = true, page = "choice")); show("choice_text20", Show(PlayerLayout.TILES, text = 2f, page = "choice"))
        a.close(); s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty())
    }
}
