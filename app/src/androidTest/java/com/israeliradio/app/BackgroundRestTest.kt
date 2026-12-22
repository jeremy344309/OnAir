package com.israeliradio.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.lifecycle.Lifecycle
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.UiDevice
import com.israeliradio.app.playback.PlaybackService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Once you leave the app its screen has to stop drawing at once, playing or not: anything else drains the battery. */
@RunWith(AndroidJUnit4::class)
class BackgroundRestTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val dev = UiDevice.getInstance(ins)
    private val out = File(ctx.getExternalFilesDir(null), "check").apply { mkdirs() }
    private val report = StringBuilder()
    private fun log(s: String) { report.append(s).append('\n'); File(out, "report_rest.txt").writeText(report.toString()) }
    private fun frames() = Regex("Total frames rendered: (\\d+)").find(dev.executeShellCommand("dumpsys gfxinfo ${ctx.packageName}"))?.groupValues?.get(1)?.toIntOrNull() ?: -1

    private fun stage(): String { var s = "none"; ins.runOnMainSync { s = Stage.entries.filter { st -> ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(st).any { it is MainActivity } }.joinToString() }; return s }

    @Test
    fun rests() = runBlocking {
        val bad = ArrayList<String>()
        val c = ctx.container
        val controller = withContext(Dispatchers.Main) { MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))).buildAsync().await() }
        for ((name, playing, player) in listOf(Triple("nothing playing", false, false), Triple("playing", true, false), Triple("playing, player open", true, true))) {
            c.user.setOpenPlayer(player)
            withContext(Dispatchers.Main) { if (playing) { controller.setMediaItem(MediaItem.Builder().setMediaId("fm100").build()); controller.prepare(); controller.play() } else controller.stop() }
            val sc = ActivityScenario.launch(MainActivity::class.java); delay(12_000)
            if (player) { ctx.startActivity(Intent(ctx, MainActivity::class.java).setAction(com.israeliradio.app.playback.AppShortcuts.ACTION_PLAY).putExtra(com.israeliradio.app.playback.AppShortcuts.EXTRA_STATION, "galgalatz").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)); delay(9_000) }
            val a = frames(); delay(5_000); val b = frames()
            val t = System.currentTimeMillis()
            dev.pressHome()
            var stopped = -1L
            while (System.currentTimeMillis() - t < 20_000) { if (stage().contains("STOPPED")) { stopped = System.currentTimeMillis() - t; break }; delay(100) }
            delay(2_000); val f1 = frames(); delay(5_000); val f2 = frames()
            log("$name: frames in 5 s on screen=${b - a}; stopped after $stopped ms (${stage()}); frames in 5 s after leaving=${f2 - f1}")
            if (stopped < 0 || f2 - f1 > 5) bad += name
            val t2 = System.currentTimeMillis(); runCatching { sc.close() }.onFailure { log("  close: ${it.message}") }; log("  closed in ${System.currentTimeMillis() - t2} ms")
        }
        withContext(Dispatchers.Main) { controller.stop(); controller.release() }
        assertTrue("still busy after leaving the app: $bad", bad.isEmpty())
    }
}
