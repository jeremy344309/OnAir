package com.israeliradio.app.playback

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer

/** First in the player's chain. Off, the sound goes straight through. */
@OptIn(UnstableApi::class)
class KaraokeProcessor(private val core: KaraokeCore) : BaseAudioProcessor() {
    private var scratch = ShortArray(0)

    // (Set up when the new sound begins, not now: what is held still belongs to the old one.)
    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat = if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) AudioProcessor.AudioFormat.NOT_SET else inputAudioFormat
    override fun onFlush() { if (inputAudioFormat != AudioProcessor.AudioFormat.NOT_SET) core.configure(inputAudioFormat.sampleRate, inputAudioFormat.channelCount) else core.flush() }
    override fun onReset() = core.flush()
    override fun onQueueEndOfStream() = core.end()
    override fun isEnded(): Boolean = super.isEnded() && !core.holds

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining(); if (bytes == 0) return; val n = bytes / 2
        if (core.passes()) { val out = replaceOutputBuffer(bytes); out.put(inputBuffer); out.flip(); core.passed(n); return }
        if (scratch.size < n) scratch = ShortArray(n)
        inputBuffer.order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(scratch, 0, n); inputBuffer.position(inputBuffer.limit()); core.put(scratch, n)
    }
    override fun getOutput(): ByteBuffer {
        if (!hasPendingOutput()) {
            val most = PIECE * inputAudioFormat.channelCount.coerceAtLeast(1); if (scratch.size < most) scratch = ShortArray(most); val n = core.take(scratch, most)
            if (n > 0) { val out = replaceOutputBuffer(n * 2); out.order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(scratch, 0, n); out.position(n * 2); out.flip() }
        }
        return super.getOutput()
    }
    /** Small pieces, so that who listens along (the moving pictures, the words) isn't jerked forward. */
    private companion object { const val PIECE = 1024 }
}

/** Holds the player back while the next piece is being worked out, and lets it go on with the sound as sent when that takes too long. */
@OptIn(UnstableApi::class)
class KaraokeSink(sink: AudioSink, private val karaoke: Karaoke) : ForwardingAudioSink(sink) {
    private val core = karaoke.core; private var since = 0L

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean = if (waits()) false else super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
    override fun playToEndOfStream() { waits(); super.playToEndOfStream() }
    // (Only while the player waits for the worker. What is held back because nothing more comes in must not hide that the stream has stopped.)
    override fun hasPendingData(): Boolean = super.hasPendingData() || core.full() || core.filling()
    // (Asked again after ten thousandths of a second instead of half a buffer: the sound held here isn't on its way yet.)
    override fun getAudioTrackBufferSizeUs(): Long = if (core.busy) C.TIME_UNSET else super.getAudioTrackBufferSizeUs()

    private fun waits(): Boolean {
        if (!core.full()) { since = 0; return false }
        val now = SystemClock.elapsedRealtime(); if (since == 0L) since = now
        if (now - since < PATIENCE) return true
        since = 0; if (core.rescue()) karaoke.tooSlow(); return false
    }
    private companion object { const val PATIENCE = 150L }
}
