package com.israeliradio.app.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Slow automatic gain control that brings quiet and loud stations to a similar
 * listening level. It reacts over several seconds (so music dynamics are kept),
 * ignores silence, limits gain to ±[maxGainDb], and soft-limits peaks so boosting
 * never clips. Pure Kotlin so it can be unit-tested.
 */
class Leveler(
    private val targetDb: Double = -20.0,
    private val maxGainDb: Double = 9.0,
    private val gateDb: Double = -50.0,
) {
    @Volatile var enabled: Boolean = true
    private var levelDb = targetDb      // smoothed loudness estimate
    private var gainDb = 0.0            // smoothed applied gain
    private var sampleRate = 44100

    fun configure(rate: Int) { sampleRate = rate.coerceAtLeast(8000) }

    /** Forget the previous station's level (call when the stream changes). */
    fun reset() { levelDb = targetDb; gainDb = 0.0 }

    val currentGainDb: Double get() = gainDb

    /**
     * Processes interleaved 16-bit samples in place, in blocks of ~50 ms.
     * [frames] = samples / channels.
     */
    fun process(samples: ShortArray, channels: Int, count: Int = samples.size, /** what to judge the loudness by, when it isn't [samples] */ heard: ShortArray = samples) {
        val total = count.coerceAtMost(samples.size)
        val block = (sampleRate / 20) * channels
        var i = 0
        while (i < total) {
            val end = minOf(total, i + block)
            var sum = 0.0
            for (k in i until end) { val s = heard[k] / 32768.0; sum += s * s }
            val rms = sqrt(sum / (end - i).coerceAtLeast(1))
            val db = if (rms > 1e-9) 20 * log10(rms) else -120.0
            val dt = (end - i).toDouble() / channels / sampleRate
            if (db > gateDb) {
                // Faster to react to loudness increases (2 s) than decreases (6 s).
                val tau = if (db > levelDb) 2.0 else 6.0
                levelDb += (db - levelDb) * (1 - exp(-dt / tau))
            }
            val wanted = if (enabled) (targetDb - levelDb).coerceIn(-maxGainDb, maxGainDb) else 0.0
            gainDb += (wanted - gainDb) * (1 - exp(-dt / 1.5))
            val g = 10.0.pow(gainDb / 20)
            if (g < 0.999 || g > 1.001) {
                for (k in i until end) {
                    val x = samples[k] / 32768.0 * g
                    // Soft limiter above 0.8 of full scale.
                    val y = if (x > 0.8) 0.8 + 0.2 * tanh((x - 0.8) / 0.2) else if (x < -0.8) -0.8 - 0.2 * tanh((-x - 0.8) / 0.2) else x
                    samples[k] = (y * 32767).toInt().coerceIn(-32768, 32767).toShort()
                }
            }
            i = end
        }
    }
}

/** Plugs the [Leveler] into ExoPlayer's audio pipeline (16-bit PCM only; anything else passes through). */
@OptIn(UnstableApi::class)
class LevelerAudioProcessor(val leveler: Leveler, private val karaoke: KaraokeCore? = null) : BaseAudioProcessor() {
    private var at = 0L; private var sent = ShortArray(0)
    private var channels = 2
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
        // (With the singer out it is quieter: that must not turn the rest up.)
        if (sent.size < count) sent = ShortArray(count); val changed = karaoke?.original(at, sent, count) == true; at += count
        leveler.process(scratch, channels, count, if (changed) sent else scratch)
        val out = replaceOutputBuffer(count * 2)
        out.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(scratch, 0, count)
        out.position(count * 2)
        out.flip()
        // Skip any odd trailing byte.
        if (inputBuffer.hasRemaining()) inputBuffer.position(inputBuffer.limit())
    }

    override fun onFlush() { at = 0; if (inputAudioFormat != AudioProcessor.AudioFormat.NOT_SET) { channels = inputAudioFormat.channelCount.coerceAtLeast(1); leveler.configure(inputAudioFormat.sampleRate) } /* keep the level across seeks; reset happens on station change */ }
}
