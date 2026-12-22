package com.israeliradio.app.analysis

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder

/**
 * Reads one of your music files as 16 kHz mono sound, faster than playing it (for the music
 * analysis; nothing is heard). Use from one thread and [close] it.
 */
class FileDecoder(context: Context, uri: String) : java.io.Closeable {
    private val extractor = MediaExtractor()
    private var codec: MediaCodec? = null
    val durationSec: Double
    private var rate = 44100
    private var channels = 2
    private var float = false
    private var inputDone = false
    private var outputDone = false
    private var buf = FloatArray(0)
    private var n = 0
    private val info = MediaCodec.BufferInfo()

    init {
        var d = 0.0
        try {
            extractor.setDataSource(context, Uri.parse(uri), null)
            val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: throw java.io.IOException("no sound track")
            extractor.selectTrack(track)
            val f = extractor.getTrackFormat(track)
            d = if (f.containsKey(MediaFormat.KEY_DURATION)) f.getLong(MediaFormat.KEY_DURATION) / 1e6 else 0.0
            rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            codec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!).apply { configure(f, null, null, 0); start() }
        } catch (e: Throwable) { close(); throw e }
        durationSec = d
    }

    /** Continues from [sec] (roughly: files are cut into short packets). */
    fun seek(sec: Double) {
        extractor.seekTo((sec * 1e6).toLong(), MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        codec?.flush(); inputDone = false; outputDone = false; n = 0
    }

    /** The next [seconds] of sound at 16 kHz (shorter at the end of the file); null when nothing is left. */
    fun next(seconds: Double): FloatArray? {
        val lead = 256 // The resampler needs a moment to settle; kept from the previous read.
        while (n < (seconds * rate).toInt() + lead && !outputDone) step()
        val take = minOf(n, (seconds * rate).toInt() + lead)
        if (take < rate / 2) return null
        val y = Resampler.to16k(buf.copyOf(take), rate)
        val used = take - minOf(lead, take)
        System.arraycopy(buf, used, buf, 0, n - used); n -= used
        if (outputDone && n <= lead) n = 0
        val want = (used / rate.toDouble() * 16000).toInt().coerceAtMost(y.size)
        return y.copyOfRange(y.size - want, y.size)
    }

    private fun step() {
        val c = codec ?: return
        if (!inputDone) {
            val i = c.dequeueInputBuffer(5_000)
            if (i >= 0) {
                val b = c.getInputBuffer(i)!!
                val size = extractor.readSampleData(b, 0)
                if (size < 0) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                else { c.queueInputBuffer(i, 0, size, extractor.sampleTime.coerceAtLeast(0), 0); extractor.advance() }
            }
        }
        when (val o = c.dequeueOutputBuffer(info, 5_000)) {
            MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> c.outputFormat.let { f ->
                rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
            }
            else -> if (o >= 0) {
                val b = c.getOutputBuffer(o)
                if (b != null && info.size > 0) {
                    b.limit(info.offset + info.size); b.position(info.offset); b.order(ByteOrder.LITTLE_ENDIAN)
                    append(b)
                }
                c.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
            }
        }
    }

    private fun append(b: java.nio.ByteBuffer) {
        val ch = channels.coerceAtLeast(1)
        val frames = (if (float) b.remaining() / 4 else b.remaining() / 2) / ch
        if (n + frames > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, n + frames + rate))
        if (float) { val fb = b.asFloatBuffer(); repeat(frames) { var s = 0f; repeat(ch) { s += fb.get() }; buf[n++] = s / ch } }
        else { val sb = b.asShortBuffer(); repeat(frames) { var s = 0; repeat(ch) { s += sb.get() }; buf[n++] = s / (32768f * ch) } }
    }

    override fun close() {
        runCatching { codec?.stop() }; runCatching { codec?.release() }; codec = null
        runCatching { extractor.release() }
    }
}
