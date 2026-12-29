package com.israeliradio.app.songid

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Passes audio through unchanged while copying it into an [AudioTap]. */
class AudioTapProcessor(private val tap: AudioTap, /** gives the sound as it was sent, where karaoke has changed it */ private val karaoke: com.israeliradio.app.playback.KaraokeCore? = null) : BaseAudioProcessor() {
    private var at = 0L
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
        val start = inputBuffer.position()
        if (karaoke?.original(at, scratch, count) != true) inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(scratch, 0, count); at += count
        tap.write(scratch, count, channels)
        val out = replaceOutputBuffer(bytes)
        inputBuffer.position(start)
        out.put(inputBuffer)
        out.flip()
    }

    override fun onFlush() { at = 0; if (inputAudioFormat != AudioProcessor.AudioFormat.NOT_SET) { channels = inputAudioFormat.channelCount.coerceAtLeast(1); tap.configure(inputAudioFormat.sampleRate) } else tap.reset() }
}
