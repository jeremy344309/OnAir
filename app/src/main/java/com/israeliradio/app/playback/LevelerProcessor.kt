package com.israeliradio.app.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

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
