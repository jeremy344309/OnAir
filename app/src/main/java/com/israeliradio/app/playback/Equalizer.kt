package com.israeliradio.app.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/** A named equalizer setting: gain in dB for each of [EqPresets.BANDS]. */
data class EqPreset(val id: String, val en: String, val he: String, val gains: List<Float>) {
    fun label(hebrew: Boolean) = if (hebrew) he else en
}

object EqPresets {
    /** Center frequencies (Hz) of the 10 bands. */
    val BANDS = intArrayOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
    const val MAX_DB = 12f

    val ALL = listOf(
        EqPreset("flat", "Flat", "שטוח", List(10) { 0f }),
        EqPreset("bass", "Bass boost", "הגברת בס", listOf(6f, 5f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f)),
        EqPreset("treble", "Treble boost", "הגברת גבוהים", listOf(0f, 0f, 0f, 0f, 0f, 0f, 2f, 4f, 5f, 6f)),
        EqPreset("vocal", "Voice & talk", "דיבור וקול", listOf(-3f, -2f, -1f, 0f, 2f, 3f, 3f, 2f, 0f, -1f)),
        EqPreset("car", "Car", "רכב", listOf(4f, 3f, 2f, 0f, -1f, 0f, 2f, 3f, 2f, 1f)),
        EqPreset("pop", "Pop", "פופ", listOf(-1f, 0f, 2f, 3f, 3f, 2f, 0f, -1f, -1f, -1f)),
        EqPreset("rock", "Rock", "רוק", listOf(4f, 3f, 2f, 0f, -1f, -1f, 1f, 2f, 3f, 4f)),
        EqPreset("jazz", "Jazz", "ג׳אז", listOf(3f, 2f, 1f, 2f, -1f, -1f, 0f, 1f, 2f, 3f)),
        EqPreset("classical", "Classical", "קלאסית", listOf(3f, 2f, 1f, 0f, 0f, 0f, -1f, -1f, 1f, 2f)),
        EqPreset("dance", "Dance", "דאנס", listOf(5f, 4f, 2f, 0f, 0f, -1f, 0f, 2f, 3f, 3f)),
        EqPreset("night", "Late night (soft)", "לילה (רך)", listOf(-4f, -3f, -2f, -1f, 0f, 1f, 1f, 0f, -1f, -2f)),
    )

    fun byId(id: String): EqPreset? = ALL.firstOrNull { it.id == id }
}

/**
 * 10-band graphic equalizer (peaking filters, about one octave wide each).
 * Lowers the overall level by half of the largest boost, then soft-limits peaks,
 * so boosting never clips; the leveler after it brings the loudness back up.
 * Pure Kotlin so it can be unit-tested.
 */
class EqualizerEngine {
    private class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double)

    @Volatile private var gains: FloatArray = FloatArray(10)
    @Volatile var enabled: Boolean = false
    private var sampleRate = 44100
    private var channels = 2
    private var filters: Array<Biquad> = emptyArray()
    private var preGain = 1.0
    // Per channel, per band: two delay values.
    private var z1 = Array(2) { DoubleArray(10) }
    private var z2 = Array(2) { DoubleArray(10) }
    @Volatile private var dirty = true

    fun set(enabled: Boolean, gainsDb: List<Float>) {
        this.enabled = enabled
        gains = FloatArray(10) { i -> gainsDb.getOrElse(i) { 0f }.coerceIn(-EqPresets.MAX_DB, EqPresets.MAX_DB) }
        dirty = true
    }

    fun configure(rate: Int, ch: Int) {
        sampleRate = rate.coerceAtLeast(8000)
        channels = ch.coerceIn(1, 8)
        z1 = Array(channels) { DoubleArray(10) }
        z2 = Array(channels) { DoubleArray(10) }
        dirty = true
    }

    /** True when the settings change nothing (then audio passes through untouched). */
    val isFlat: Boolean get() = !enabled || gains.all { kotlin.math.abs(it) < 0.05f }

    private fun rebuild() {
        val g = gains
        val list = ArrayList<Biquad>()
        val q = 1.41
        for (i in EqPresets.BANDS.indices) {
            val f = EqPresets.BANDS[i].toDouble()
            if (f >= sampleRate * 0.45) break
            val a = 10.0.pow(g[i] / 40.0)
            val w0 = 2 * PI * f / sampleRate
            val alpha = sin(w0) / (2 * q)
            val cw = cos(w0)
            val a0 = 1 + alpha / a
            list += Biquad(
                b0 = (1 + alpha * a) / a0, b1 = (-2 * cw) / a0, b2 = (1 - alpha * a) / a0,
                a1 = (-2 * cw) / a0, a2 = (1 - alpha / a) / a0,
            )
        }
        filters = list.toTypedArray()
        val maxBoost = g.maxOrNull()?.coerceAtLeast(0f) ?: 0f
        preGain = 10.0.pow(-(maxBoost * 0.5) / 20.0)
        dirty = false
    }

    /** Processes interleaved 16-bit samples in place. */
    fun process(samples: ShortArray, count: Int = samples.size) {
        if (isFlat) return
        if (dirty) rebuild()
        val fs = filters
        val ch = channels
        val n = count.coerceAtMost(samples.size)
        var k = 0
        while (k < n) {
            val c = k % ch
            val d1 = z1[c]; val d2 = z2[c]
            var x = samples[k] / 32768.0 * preGain
            for (b in fs.indices) {
                val f = fs[b]
                val y = f.b0 * x + d1[b]
                d1[b] = f.b1 * x - f.a1 * y + d2[b]
                d2[b] = f.b2 * x - f.a2 * y
                x = y
            }
            val out = if (x > 0.9) 0.9 + 0.1 * tanh((x - 0.9) / 0.1) else if (x < -0.9) -0.9 - 0.1 * tanh((-x - 0.9) / 0.1) else x
            samples[k] = (out * 32767).toInt().coerceIn(-32768, 32767).toShort()
            k++
        }
    }

    fun reset() {
        z1.forEach { it.fill(0.0) }; z2.forEach { it.fill(0.0) }
    }
}

/** Plugs the [EqualizerEngine] into ExoPlayer's audio pipeline (16-bit PCM). */
@OptIn(UnstableApi::class)
class EqualizerAudioProcessor(private val engine: EqualizerEngine) : BaseAudioProcessor() {
    private var scratch = ShortArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioProcessor.AudioFormat.NOT_SET
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        val count = bytes / 2
        if (scratch.size < count) scratch = ShortArray(count)
        inputBuffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(scratch, 0, count)
        inputBuffer.position(inputBuffer.position() + count * 2)
        engine.process(scratch, count)
        val out = replaceOutputBuffer(count * 2)
        out.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(scratch, 0, count)
        out.position(count * 2)
        out.flip()
        if (inputBuffer.hasRemaining()) inputBuffer.position(inputBuffer.limit())
    }

    // (Now, not when the next sound is announced: what is still on its way is the old one.)
    override fun onFlush() { if (inputAudioFormat != AudioProcessor.AudioFormat.NOT_SET) engine.configure(inputAudioFormat.sampleRate, inputAudioFormat.channelCount) else engine.reset() }
}
