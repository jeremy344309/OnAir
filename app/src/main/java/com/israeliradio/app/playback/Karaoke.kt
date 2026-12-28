package com.israeliradio.app.playback

import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import com.israeliradio.app.Diag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.tensorflow.lite.Interpreter
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import java.nio.channels.FileChannel

/** Karaoke: a network on the phone finds the singer in the mix a station sends, and [core] takes that part down. Runs only while it is open. */
class Karaoke(private val context: Context, scope: CoroutineScope, talk: Flow<Boolean>) {
    enum class Phase { OFF, /** the network is being read */ LOADING, /** it waits for enough sound in hand */ WAITING, ON, /** this device is too slow for it */ SLOW, /** it doesn't work here */ BROKEN }
    /** How much of the singer is left. */
    enum class Singer(val out: Float) { OUT(1f), SOFT(.68f), FULL(0f) }

    val core = KaraokeCore()
    private val _phase = MutableStateFlow(Phase.OFF); val phase: StateFlow<Phase> = _phase.asStateFlow()
    private val _singer = MutableStateFlow(Singer.OUT); val singer: StateFlow<Singer> = _singer.asStateFlow()
    private val _talking = MutableStateFlow(false); val talking: StateFlow<Boolean> = _talking.asStateFlow()
    /** How long one piece (0.7 s of sound) took lately, for the report. */
    @Volatile var lately = 0L; private set
    @Volatile private var open = false; private var thread: Thread? = null; private val lock = Any()
    /** (An emulator is slower than any phone: the tests let it be late.) */
    internal var patient = false
    private val tried = File(context.noBackupFilesDir, "karaoke_try_${com.israeliradio.app.BuildConfig.VERSION_CODE}")

    init { scope.launch(Dispatchers.Default) { talk.distinctUntilChanged().collectLatest { t -> delay(if (t) 2_500 else 700); _talking.value = t; strength() } } }
    private fun strength() { core.strength = if (_talking.value) 0f else _singer.value.out }
    fun choose(s: Singer) { _singer.value = s; strength() }

    fun open() = synchronized(lock) {
        if (open) return@synchronized; open = true; _singer.value = Singer.OUT; strength(); _phase.value = Phase.LOADING
        if (thread == null) thread = Thread({ run() }, "karaoke").apply { priority = Thread.MAX_PRIORITY - 2; start() }
    }
    fun close() = synchronized(lock) { if (!open) return@synchronized; open = false; core.turn(false); _phase.value = Phase.OFF }
    /** Enough sound is there: from now on. */
    fun go() = synchronized(lock) { if (open && _phase.value == Phase.WAITING) { core.turn(true); _phase.value = Phase.ON; Diag.log("karaoke", "on, $lately ms a piece") } }
    /** It couldn't keep up. */
    fun tooSlow() = synchronized(lock) { if (_phase.value != Phase.ON || patient) return@synchronized; core.turn(false); _phase.value = Phase.SLOW; Diag.log("karaoke", "off: this device is too slow for it ($lately ms a piece)") }

    private fun run() {
        while (true) {
            try { session() } catch (e: Throwable) { Diag.log("karaoke", "doesn't work here: $e"); synchronized(lock) { core.giveBack(); if (open) _phase.value = Phase.BROKEN; open = false; thread = null }; return }
            synchronized(lock) { if (!open) { thread = null; return } }
        }
    }

    /** From the reading of the network until nothing is held any more. All on one thread. */
    private fun session() {
        // (A crash in there takes the whole app along, and nobody can catch that: so it is written down first.)
        val crashes = if (tried.exists()) runCatching { tried.readText().trim().toInt() }.getOrDefault(1) else 0; check(crashes < 2) { "the app closed twice while it began" }
        tried.writeText("${crashes + 1}")
        // (Whatever ends in an ordinary way takes its mark back; only a crash leaves it.)
        try { useNet() } finally { if (crashes == 0) tried.delete() else if (tried.exists()) tried.writeText("$crashes") }
    }

    private fun useNet() {
        val model = context.assets.openFd("models/voice.tflite").use { fd -> FileInputStream(fd.fileDescriptor).use { it.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength) } }
        val net = Interpreter(model, Interpreter.Options().setNumThreads(2))
        try {
            val n = VoiceNet.FRAMES * VoiceNet.BINS * 2; check(net.getInputTensor(0).numElements() == n && net.getOutputTensor(0).numElements() == n) { "unexpected network" }
            val x = ByteBuffer.allocateDirect(n * 4).order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer(); val y = ByteBuffer.allocateDirect(n * 4).order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer()
            val times = LongArray(4) { val t = SystemClock.elapsedRealtime(); net.run(x.clear(), y.clear()); SystemClock.elapsedRealtime() - t }; lately = times.drop(1).sorted()[1]; tried.delete()
            Diag.log("karaoke", "ready, ${times.joinToString()} ms")
            val quick = lately <= SLOWEST || patient
            val timed = VoiceNet { loud: FloatBuffer, share: FloatBuffer -> val t = SystemClock.elapsedRealtime(); net.run(loud, share); lately = (lately * 3 + SystemClock.elapsedRealtime() - t) / 4 }
            while (open || core.busy) {
                // (Opened again before the last sound had left: the network is still there.)
                if (_phase.value == Phase.LOADING) synchronized(lock) { if (open) _phase.value = if (quick) Phase.WAITING else Phase.SLOW }
                core.work(timed)
            }
        } finally { net.close() }
    }

    private companion object { /** Of 740 ms there have to be enough left for everything else. */ const val SLOWEST = 420L }
}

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
