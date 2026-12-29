package com.israeliradio.app.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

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
