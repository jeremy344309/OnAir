package com.israeliradio.app.analysis

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Runs the app's own analysis code (mel spectrogram, key, tempo, heads) on the clips prepared by
 * tools/music/music_check.py, for the music-check workflow. Skipped unless MUSIC_CHECK=1.
 */
class MusicAnalysisCheck {
    private val dir = File(System.getenv("MC_DIR") ?: "/tmp/mc")
    private val assets = File(System.getenv("MC_ASSETS") ?: "src/main/assets").let { if (it.exists()) it else File("app/src/main/assets") }

    private fun readF32(f: File): FloatArray {
        val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        return FloatArray(b.remaining()).also { b.get(it) }
    }

    @Test
    fun run() {
        assumeTrue(System.getenv("MUSIC_CHECK") == "1")
        val out = File(dir, "kotlin").apply { mkdirs() }
        val heads = HeadsLoader.load(File(assets, "models/heads.json").readText(), File(assets, "models/heads.bin").readBytes())
        val yam = YamnetLabels(Json.parseToJsonElement(File(assets, "models/yamnet_labels.json").readText()).jsonArray.map { it.jsonPrimitive.content })
        val scene = SoundScene(yam)
        val ref = File(dir, "reference.json").takeIf { it.exists() }?.let { Json.parseToJsonElement(it.readText()).jsonObject }
        val results = StringBuilder("{")
        var first = true
        for (line in File(dir, "clips.tsv").readLines().drop(1)) {
            val id = line.substringBefore('\t')
            val f = File(dir, "clips/$id.f32")
            if (!f.exists()) continue
            val x = readF32(f)
            val frames = MelFrontend.frameCount(x.size).let { it - it % MelFrontend.PATCH }
            if (frames <= 0) continue
            val mel = FloatArray(frames * MelFrontend.BANDS)
            MelFrontend.compute(x, mel, frames)
            val bb = ByteBuffer.allocate(mel.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            bb.asFloatBuffer().put(mel)
            File(out, "$id.mel.f32").writeBytes(bb.array())
            val t = ToneAnalyzer.analyze(x)
            val kind = ref?.get(id)?.jsonObject?.get("yamnet_mean")?.jsonArray?.let { arr ->
                val scores = FloatArray(arr.size) { arr[it].jsonPrimitive.float }
                scene.classify(yam.max(scores, yam.music), yam.max(scores, yam.speech), 0.05f).name
            } ?: "-"
            if (!first) results.append(','); first = false
            results.append("\"$id\":{")
            results.append("\"key\":").append(t.key?.let { "[${it.tonic},${it.minor},${it.confidence}]" } ?: "null")
            results.append(",\"bpm\":").append(t.bpm ?: "null")
            results.append(",\"bpm_conf\":").append(t.bpmConfidence)
            results.append(",\"loudness\":").append(t.loudnessDb)
            results.append(",\"brightness\":").append(t.brightness)
            results.append(",\"kind\":\"").append(kind).append("\"}")
        }
        results.append('}')
        File(dir, "kotlin.json").writeText(results.toString())
        // Heads on the reference embeddings (exactly the same input), and the mel of the fixtures.
        val fx = File(dir, "fixtures.json")
        if (fx.exists()) {
            val report = StringBuilder()
            for (item in Json.parseToJsonElement(fx.readText()).jsonArray) {
                val o = item.jsonObject
                val emb = o["embedding"]!!.jsonArray.map { it.jsonPrimitive.float }.toFloatArray()
                var worst = 0f
                for ((name, expected) in o["heads"]!!.jsonObject) {
                    val h = heads[name] ?: continue
                    val got = h.predict(emb)
                    val exp = (expected as JsonArray).map { it.jsonPrimitive.float }
                    for (i in got.indices) worst = maxOf(worst, kotlin.math.abs(got[i] - exp[i]))
                }
                report.append("${o["id"]!!.jsonPrimitive.content}: heads worst diff $worst\n")
            }
            File(dir, "kotlin_heads.txt").writeText(report.toString())
        }
    }
}
