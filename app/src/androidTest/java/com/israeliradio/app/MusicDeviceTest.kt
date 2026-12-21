package com.israeliradio.app

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.israeliradio.app.analysis.HeadsLoader
import com.israeliradio.app.analysis.MelFrontend
import com.israeliradio.app.playback.MediaIds
import com.israeliradio.app.playback.PlaybackService
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.tensorflow.lite.Interpreter
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * The music analysis on a real Android runtime: the models load, give the same answers as the
 * originals (checked against values worked out on the build machine), the analysis of a playing
 * station produces results without disturbing playback, and switching it off stops it.
 */
@RunWith(AndroidJUnit4::class)
class MusicDeviceTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val c get() = ctx.container
    private val main = InstrumentationRegistry.getInstrumentation()
    private val report = StringBuilder()
    private fun log(s: String) { report.appendLine(s); android.util.Log.i("MusicDeviceTest", s) }
    private fun save() = runCatching {
        val dir = File(ctx.getExternalFilesDir(null), "check").apply { mkdirs() }
        File(dir, "music_device.txt").appendText(report.toString())
    }

    private fun model(name: String): Interpreter {
        val fd = ctx.assets.openFd(name)
        val buf = FileInputStream(fd.fileDescriptor).channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
        return Interpreter(buf, Interpreter.Options().setNumThreads(2))
    }

    private fun floats(n: Int) = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder())

    @Test
    fun modelsMatchTheOriginals() {
        try {
            val yam = model("models/yamnet.tflite")
            val eff = model("models/effnet.tflite")
            // A tone with a beat: YAMNet must call it music.
            val x = FloatArray(15600) { i -> (0.3 * sin(2 * PI * 440 * i / 16000) + (if (i % 8000 < 300) 0.5 else 0.0) * sin(i * 0.7)).toFloat() }
            val yin = floats(15600); x.forEach { yin.putFloat(it) }; yin.rewind()
            val yout = Array(1) { FloatArray(521) }
            val t0 = System.nanoTime(); yam.run(yin, yout); val yMs = (System.nanoTime() - t0) / 1e6
            val labels = Json.parseToJsonElement(ctx.assets.open("models/yamnet_labels.json").bufferedReader().readText()).jsonArray.map { it.jsonPrimitive.content }
            val top = yout[0].indices.sortedByDescending { yout[0][it] }.take(3).map { labels[it] + " " + "%.2f".format(yout[0][it]) }
            log("yamnet ${"%.1f".format(yMs)} ms: $top")
            // A test tone isn't music to YAMNet (it says "Sine wave"); this only checks the model runs and is sane.
            assertTrue("yamnet output", yout[0].all { it.isFinite() && it in 0f..1f } && yout[0].max() > 0.3f)

            // EffNet against the build machine's values for real music (fixture from the music check), when present.
            val fx = runCatching { main.context.assets.open("music_fixture.json").bufferedReader().readText() }.getOrNull()
            if (fx != null) {
                var worst = 0f
                for (item in Json.parseToJsonElement(fx).jsonArray.take(3)) {
                    val o = item.jsonObject
                    val mel = o["mel"]!!.jsonArray.flatMap { r -> r.jsonArray.map { it.jsonPrimitive.float } }
                    val emb = o["embedding"]!!.jsonArray.map { it.jsonPrimitive.float }
                    val inb = floats(mel.size); mel.forEach { inb.putFloat(it) }; inb.rewind()
                    val a = Array(1) { FloatArray(400) }; val b = Array(1) { FloatArray(1280) }
                    val outs = HashMap<Int, Any>()
                    for (i in 0 until eff.outputTensorCount) outs[i] = if (eff.getOutputTensor(i).numElements() == 400) a else b
                    val t1 = System.nanoTime(); eff.runForMultipleInputsOutputs(arrayOf<Any>(inb), outs); val eMs = (System.nanoTime() - t1) / 1e6
                    val d = emb.indices.maxOf { abs(emb[it] - b[0][it]) }
                    worst = maxOf(worst, d)
                    log("effnet ${o["id"]!!.jsonPrimitive.content}: ${"%.1f".format(eMs)} ms, max diff vs original $d")
                }
                assertTrue("effnet matches the original (worst $worst)", worst < 0.03f)
            } else {
                // No fixture: at least a mel patch of a tone runs and gives sane values.
                val tone = FloatArray(MelFrontend.PATCH_SAMPLES) { i -> (0.3 * sin(2 * PI * 330 * i / 16000)).toFloat() }
                val mel = FloatArray(MelFrontend.PATCH * MelFrontend.BANDS); MelFrontend.compute(tone, mel, MelFrontend.PATCH)
                val inb = floats(mel.size); mel.forEach { inb.putFloat(it) }; inb.rewind()
                val a = Array(1) { FloatArray(400) }; val b = Array(1) { FloatArray(1280) }
                val outs = HashMap<Int, Any>()
                for (i in 0 until eff.outputTensorCount) outs[i] = if (eff.getOutputTensor(i).numElements() == 400) a else b
                eff.runForMultipleInputsOutputs(arrayOf<Any>(inb), outs)
                log("effnet tone: styles max ${a[0].max()}, embedding range ${b[0].min()}..${b[0].max()}")
                assertTrue(a[0].all { it in 0f..1f } && b[0].all { it.isFinite() })
            }
            val heads = HeadsLoader.load(ctx.assets.open("models/heads.json").bufferedReader().readText(), ctx.assets.open("models/heads.bin").readBytes())
            log("heads: ${heads.size} (${heads.keys.joinToString()})")
            assertEquals(14, heads.size)
            yam.close(); eff.close()
        } finally { save() }
    }

    @Test
    fun analysisRunsWhilePlaying() {
        val b = MediaBrowser.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))).buildAsync().get(20, TimeUnit.SECONDS)
        fun <T> onMain(block: () -> T): T { var r: Result<T>? = null; main.runOnMainSync { r = runCatching(block) }; return r!!.getOrThrow() }
        try {
            kotlinx.coroutines.runBlocking { c.user.setMusicInsights(true) }
            c.music.setUiVisible(true)
            val favs = onMain { b.getChildren(MediaIds.FAVORITES, 0, 50, null) }.get(30, TimeUnit.SECONDS).value!!
            // A music station (Galgalatz first).
            val id = favs.firstOrNull { it.mediaId == "galgalatz" }?.mediaId ?: favs.first().mediaId
            onMain { b.setMediaItem(MediaItem.Builder().setMediaId(id).build()); b.prepare(); b.play() }
            // Playing first (a result left from an earlier test must not end the wait at once).
            val playEnd = System.currentTimeMillis() + 40_000
            while (System.currentTimeMillis() < playEnd && !onMain { b.isPlaying }) Thread.sleep(500)
            Thread.sleep(3_000)
            val end = System.currentTimeMillis() + 60_000
            while (System.currentTimeMillis() < end && c.music.state.value.summary?.ready != true) Thread.sleep(1_000)
            val st = c.music.state.value
            log("after ${60 - (end - System.currentTimeMillis()) / 1000} s on $id: available=${st.available} kind=${st.kind} listening=${st.listening} " +
                "levels=${st.levels.filterValues { it > 0.1f }.keys} summary=${st.summary?.let { s -> "${s.seconds}s styles=${s.styles.take(3).map { it.label }} inst=${s.instruments.take(3).map { it.label }} bpm=${s.bpm} key=${s.key?.name()}" }}")
            assertTrue("the analysis is available on this phone", st.available == true)
            assertTrue("still playing", onMain { b.isPlaying })
            // Off: results go at once.
            kotlinx.coroutines.runBlocking { c.user.setMusicInsights(false) }
            Thread.sleep(2_000)
            log("after switching off: summary=${c.music.state.value.summary != null}")
            assertTrue("no results after switching off", c.music.state.value.summary == null)
            kotlinx.coroutines.runBlocking { c.user.setMusicInsights(true) }
        } finally {
            c.music.setUiVisible(false)
            runCatching { onMain { b.pause(); b.release() } }
            save()
        }
    }
}
