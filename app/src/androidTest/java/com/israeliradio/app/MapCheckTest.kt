package com.israeliradio.app

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.israeliradio.app.ui.MapStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Quick map-only check: opens the radio map and reports what the page drew. */
@RunWith(AndroidJUnit4::class)
class MapCheckTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val out = File(ctx.getExternalFilesDir(null), "check").apply { mkdirs() }
    private val report = StringBuilder()
    private fun log(s: String) { report.append(s).append('\n'); File(out, "report.txt").writeText(report.toString()) }
    private fun screenshot(name: String) {
        val bmp: Bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            ?: run { log("$name: screenshot unavailable"); return }
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
        // Sample a few pixels of the map area.
        val w = bmp.width; val h = bmp.height
        log("$name pixels: " + listOf(w / 2 to h / 2, w / 4 to h / 3, 3 * w / 4 to 2 * h / 3, 40 to 300, 115 to 300)
            .joinToString { (x, y) -> "(%d,%d)=#%06x".format(x, y, bmp.getPixel(x, y) and 0xFFFFFF) })
    }

    @Test
    fun mapCheck() = runBlocking {
        MapStatus.diag = true
        log("WebView: ${android.webkit.WebView.getCurrentWebViewPackage()?.let { it.packageName + " " + it.versionName }}")
        for (cc in listOf("il", "us")) {
            val t = System.currentTimeMillis()
            val r = runCatching { (ctx as RadioApp).container.podcasts.top(cc) }
            log("podcasts top $cc: ${r.getOrNull()?.size} in ${System.currentTimeMillis() - t} ms ${r.getOrNull()?.take(3)?.joinToString { it.title }} ${r.exceptionOrNull() ?: ""}")
        }
        // The station list for the map (this is what crashed the app on the phone): time it.
        val app = ctx as RadioApp
        val t0 = System.currentTimeMillis()
        val geo = runCatching { app.container.discover.geoStations() }
        log("geoStations: ${geo.getOrNull()?.size} stations in ${System.currentTimeMillis() - t0} ms ${geo.exceptionOrNull() ?: ""}")
        val t1 = System.currentTimeMillis()
        repeat(20_000) { com.israeliradio.app.data.Station.normalize("Radio Station 101.5 FM – Tel Aviv") }
        log("20,000 name checks: ${System.currentTimeMillis() - t1} ms")
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        delay(6_000)
        val dev = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        fun tap(text: String): Boolean {
            val o = dev.wait(Until.findObject(By.text(text)), 5_000) ?: dev.wait(Until.findObject(By.desc(text)), 2_000)
            o?.click(); if (o == null) log("(couldn't find \"$text\")"); return o != null
        }
        for (look in listOf("DAY", "NIGHT")) {
            app.container.user.setLook(look); MapStatus.events.clear(); delay(2_000)
            if (tap("Stations") && tap("Radio map")) {
                for (s in listOf(15, 25)) { delay(if (s == 15) 15_000 else 10_000); screenshot("map_${look}_$s") }
                // Closer: double taps over Europe.
                repeat(5) { i ->
                    val x = dev.displayWidth / 2; val y = (dev.displayHeight * .42).toInt()
                    dev.executeShellCommand("input motionevent DOWN $x $y"); dev.executeShellCommand("input motionevent UP $x $y")
                    dev.executeShellCommand("input motionevent DOWN $x $y"); dev.executeShellCommand("input motionevent UP $x $y")
                    delay(6_000); if (i % 2 == 0) screenshot("map_${look}_zoom$i")
                }
                val blank = MapStatus.events.any { "stayed blank" in it }; val again = MapStatus.events.count { "loading the map again" in it }
                org.junit.Assert.assertTrue("the $look map wasn't drawn", MapStatus.ready && !blank)
                log("again=$again $look: ready=${MapStatus.ready} shown=${MapStatus.shown} crashes=${MapStatus.renderCrashes}\n  " + MapStatus.events.joinToString("\n  "))
                dev.pressBack(); delay(1_500)
            }
        }
        com.israeliradio.app.Diag.flush()
        scenario.close()
        log("== done")
    }
}
