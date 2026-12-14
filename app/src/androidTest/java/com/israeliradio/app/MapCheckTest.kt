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
        repeat(300_000) { com.israeliradio.app.data.Station.normalize("Radio Station 101.5 FM – Tel Aviv") }
        log("300,000 name checks: ${System.currentTimeMillis() - t1} ms")
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        delay(6_000)
        val dev = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        fun tap(text: String): Boolean {
            val o = dev.wait(Until.findObject(By.text(text)), 5_000) ?: dev.wait(Until.findObject(By.desc(text)), 2_000)
            o?.click(); if (o == null) log("(couldn't find \"$text\")"); return o != null
        }
        dev.pressBack(); delay(1_000)
        if ((tap("Stations") || (dev.pressBack().let { delay(1_500) }.let { tap("Stations") })) && tap("Radio map")) {
            for (s in listOf(10, 20, 30, 45, 60)) {
                delay(if (s <= 30) 10_000 else 15_000)
                screenshot("map_${s}s")
                log("at ${s}s ready=${MapStatus.ready} shown=${MapStatus.shown} crashes=${MapStatus.renderCrashes}")
            }
            log("page events:\n  " + MapStatus.events.joinToString("\n  "))
        }
        com.israeliradio.app.Diag.flush()
        scenario.close()
        log("== done")
    }
}
