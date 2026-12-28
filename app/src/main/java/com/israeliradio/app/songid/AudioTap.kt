package com.israeliradio.app.songid

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import io.github.hitenpatel.songprint.Pcm
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Keeps the last ~14 seconds of the audio being played (mono, at the stream's sample rate),
 * so a short clip can be fingerprinted for song identification. Nothing is stored on disk
 * and the audio never leaves the phone — only the fingerprint does.
 */
class AudioTap {
    private val lock = Any()
    private var rate = 0
    private var ring = ShortArray(0)
    /** Left and right apart, for the moving pictures: about a second and a half. */
    private var sides = ShortArray(0)
    private var pos = 0
    private var filled = 0
    private var written = 0L
    /** Changes whenever the sound jumps (another station, a reconnect, a seek): positions worked out before it no longer hold. */
    @Volatile var epoch = 0
        private set
    // Stereo width: energy of (L-R) vs (L+R) over the last ~5 seconds.
    private var sideSum = 0.0
    private var midSum = 0.0
    private var widthFrames = 0
    /** How different left and right are, in dB (side/mid). Below about -40 dB the sound is mono. Null if not stereo or unknown yet. */
    @Volatile var stereoSideDb: Double? = null
        private set
    /** Sample rate of the audio in [ring] (0 until known). */
    val sampleRate: Int get() = rate

    fun configure(sampleRate: Int): Unit = synchronized(lock) {
        if (sampleRate != rate) {
            rate = sampleRate
            ring = ShortArray(sampleRate * 14); sides = ShortArray(sampleRate * 3)
        }
        pos = 0; filled = 0; epoch++
        sideSum = 0.0; midSum = 0.0; widthFrames = 0; stereoSideDb = null
    }

    /** Called when playback jumps (new station, reconnect): old audio no longer belongs. */
    fun reset(): Unit = synchronized(lock) {
        pos = 0; filled = 0; epoch++
        sideSum = 0.0; midSum = 0.0; widthFrames = 0; stereoSideDb = null
    }

    /** Interleaved 16-bit samples in, mono kept. */
    fun write(samples: ShortArray, count: Int, channels: Int): Unit = synchronized(lock) {
        if (ring.isEmpty()) return
        var i = 0
        while (i + channels <= count) {
            var sum = 0
            for (c in 0 until channels) sum += samples[i + c]
            if (channels >= 2) {
                val l = samples[i].toDouble(); val r = samples[i + 1].toDouble()
                sideSum += (l - r) * (l - r); midSum += (l + r) * (l + r)
                if (++widthFrames >= rate * 5) {
                    // Only judge windows with real sound (not silence).
                    if (midSum / widthFrames > 1e4) stereoSideDb = 10 * kotlin.math.log10((sideSum + 1e-9) / (midSum + 1e-9))
                    sideSum = 0.0; midSum = 0.0; widthFrames = 0
                }
            }
            ring[pos] = (sum / channels).toShort()
            val s = ((written % (sides.size / 2)) * 2).toInt(); sides[s] = samples[i]; sides[s + 1] = if (channels >= 2) samples[i + 1] else samples[i]
            written++
            pos = (pos + 1) % ring.size
            if (filled < ring.size) filled++
            i += channels
        }
    }

    /**
     * For the visualizer: copies [out].size samples (scaled to -1..1) ending [delaySeconds] before
     * the newest audio. Audio reaches us a little before it is heard (the phone's own playback
     * buffer), so a small delay keeps the picture in step with the sound. Returns false if there
     * is not enough audio yet.
     */
    fun recent(out: FloatArray, delaySeconds: Double): Boolean = synchronized(lock) {
        if (rate == 0) return false
        val delay = (delaySeconds * rate).toInt()
        val need = out.size + delay
        if (filled < need) return false
        var p = (pos - need + ring.size * 2) % ring.size
        for (i in out.indices) {
            out[i] = ring[p] / 32768f
            p = (p + 1) % ring.size
        }
        true
    }

    /** Whether [n] samples up to number [end] (counted by [framesWritten]) are there. */
    fun has(end: Long, n: Int): Boolean = synchronized(lock) { rate > 0 && end <= written && end - n >= written - filled }

    /** The samples up to number [end], scaled to -1..1; silence where there are none (any more). */
    fun copyAt(out: FloatArray, side: com.israeliradio.app.viz.Side, end: Long): Unit = synchronized(lock) {
        val both = side == com.israeliradio.app.viz.Side.BOTH; val c = if (side == com.israeliradio.app.viz.Side.RIGHT) 1 else 0; val room = if (both) filled else minOf(filled, sides.size / 2)
        var n = end - out.size
        for (i in out.indices) {
            out[i] = if (n < written - room || n >= written || n < 0) 0f else if (both) ring[((pos - (written - n)) % ring.size + ring.size).toInt() % ring.size] / 32768f else sides[((n % (sides.size / 2)) * 2).toInt() + c] / 32768f
            n++
        }
    }

    /**
     * The last [seconds] of audio as 16 kHz mono floats, resampled with a proper low-pass filter
     * (for the music analysis). Null if there isn't that much yet.
     */
    fun snapshotFloat16k(seconds: Double): FloatArray? {
        val (clip, sampleRate) = synchronized(lock) {
            val need = (seconds * rate).toInt() + 64
            if (rate == 0 || need <= 0 || filled < need) return null
            val out = FloatArray(need)
            var p = (pos - need + ring.size) % ring.size
            for (i in 0 until need) {
                out[i] = ring[p] / 32768f
                p = (p + 1) % ring.size
            }
            out to rate
        }
        val y = com.israeliradio.app.analysis.Resampler.to16k(clip, sampleRate)
        // Drop the filter's warm-up at the start.
        val want = (seconds * 16000).toInt()
        return if (y.size >= want) y.copyOfRange(y.size - want, y.size) else null
    }

    /** Total frames ever written (lets the analysis tell new audio from audio it has seen). */
    val framesWritten: Long get() = synchronized(lock) { written }

    /** Seconds of continuous audio available. */
    fun available(): Double = synchronized(lock) { if (rate == 0) 0.0 else filled.toDouble() / rate }

    /** Where a clip came from: the count of its first sample, so it can be told later how much has played since. */
    data class Mark(val firstFrame: Long, val rate: Int, val epoch: Int)

    /** Seconds of sound heard since [m] was taken, or null if the sound has jumped since. */
    fun since(m: Mark): Double? = synchronized(lock) { if (m.epoch != epoch || m.rate != rate) null else (written - m.firstFrame).toDouble() / rate }

    /** The last [seconds] of audio as 16 kHz mono, or null if there isn't that much yet. */
    fun snapshot(seconds: Double): ShortArray? = snapshotMarked(seconds)?.first

    fun snapshotMarked(seconds: Double): Pair<ShortArray, Mark>? {
        val mark: Mark
        val (clip, sampleRate) = synchronized(lock) {
            val need = (seconds * rate).toInt()
            if (rate == 0 || need <= 0 || filled < need) return null
            val out = ShortArray(need)
            var p = (pos - need + ring.size) % ring.size
            for (i in 0 until need) {
                out[i] = ring[p]
                p = (p + 1) % ring.size
            }
            mark = Mark(written - need, rate, epoch)
            out to rate
        }
        return Pcm.resampleToMono16k(clip, sampleRate, 1) to mark
    }
}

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
