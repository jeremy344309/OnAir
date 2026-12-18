package com.israeliradio.app.analysis

import android.content.Context
import com.israeliradio.app.Diag
import com.israeliradio.app.songid.AudioTap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.tensorflow.lite.Interpreter
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.Executors

/** What the UI shows about the music right now. */
data class MusicState(
    /** null = not checked yet, false = the models can't run on this phone (feature hidden). */
    val available: Boolean? = null,
    val kind: SoundKind = SoundKind.UNKNOWN,
    /** Live instrument family levels 0..1 (only while the player screen is open). */
    val levels: Map<InstrumentGroup, Float> = emptyMap(),
    /** Estimates for the current song (or stretch of music), or null while listening. */
    val summary: MusicSummary? = null,
    /** Still collecting audio for [summary]. */
    val listening: Boolean = false,
    /** The song the summary belongs to (null for an unnamed stretch of music). */
    val songKey: String? = null,
)

/**
 * Runs the on-device music analysis on the audio the app plays (never the microphone):
 * YAMNet for what is sounding right now, the Discogs-EffNet music model (≈30 s per song, once)
 * for style, instruments and mood, and plain signal processing for key and tempo.
 *
 * Everything is optional: if a model can't load or keeps failing, the feature switches itself off
 * for this run of the app and the rest of the app carries on as before.
 */
class MusicAnalyzer(private val context: Context, private val tap: AudioTap, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(MusicState())
    val state: StateFlow<MusicState> = _state.asStateFlow()

    private data class Conditions(val enabled: Boolean = true, val playing: Boolean = false, val uiVisible: Boolean = false,
                                  val songKey: String? = null, val stationId: String? = null)
    private val cond = MutableStateFlow(Conditions())

    fun setEnabled(on: Boolean) = cond.value.let { if (it.enabled != on) cond.value = it.copy(enabled = on) }
    fun setPlaying(on: Boolean) = cond.value.let { if (it.playing != on) cond.value = it.copy(playing = on) }
    fun setUiVisible(on: Boolean) = cond.value.let { if (it.uiVisible != on) cond.value = it.copy(uiVisible = on) }
    fun setSong(stationId: String?, songKey: String?) = cond.value.let {
        if (it.songKey != songKey || it.stationId != stationId) cond.value = it.copy(songKey = songKey, stationId = stationId)
    }

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "music-analysis").apply { priority = Thread.MIN_PRIORITY + 1; isDaemon = true } }
        .asCoroutineDispatcher()
    private var job: Job? = null
    private var effnet: Interpreter? = null
    private var yamnet: Interpreter? = null
    private var heads: Map<String, Head> = emptyMap()
    private var styleLabels: List<String> = emptyList()
    private var yamLabels: YamnetLabels? = null
    private var failures = 0
    private var disabled = false

    private val cacheFile = File(context.filesDir, "music_cache.json")
    private val cache = object : LinkedHashMap<String, MusicSummary>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MusicSummary>?) = size > CACHE_SIZE
    }
    private var cacheDirty = false
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    companion object {
        const val PATCHES_PER_SONG = 15
        private const val CACHE_SIZE = 400
        private const val SEGMENT_MAX_MS = 8 * 60_000L
    }

    fun start() {
        if (job != null) return
        job = scope.launch(worker + SupervisorJob()) {
            try { loop() } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                disable("analysis stopped: $e")
            }
        }
    }

    /** Frees the models (the player service is closing). */
    fun stop() {
        job?.cancel(); job = null
        scope.launch(worker) { saveCache(); closeModels() }
    }

    private fun disable(why: String) {
        Diag.log("music", why)
        disabled = true
        closeModels()
        _state.value = MusicState(available = false)
    }

    private fun closeModels() {
        runCatching { effnet?.close() }; runCatching { yamnet?.close() }
        effnet = null; yamnet = null
    }

    private fun loadAsset(name: String): MappedByteBuffer {
        val fd = context.assets.openFd(name)
        FileInputStream(fd.fileDescriptor).channel.use { ch -> return ch.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength) }
    }

    private fun ensureModels(): Boolean {
        if (disabled) return false
        if (effnet != null && yamnet != null) return true
        return try {
            val t0 = System.currentTimeMillis()
            val opts = { Interpreter.Options().setNumThreads(2) }
            yamnet = Interpreter(loadAsset("models/yamnet.tflite"), opts())
            effnet = Interpreter(loadAsset("models/effnet.tflite"), opts())
            if (heads.isEmpty()) {
                heads = HeadsLoader.load(
                    context.assets.open("models/heads.json").bufferedReader().use { it.readText() },
                    context.assets.open("models/heads.bin").use { it.readBytes() },
                )
                styleLabels = json.decodeFromString<List<String>>(context.assets.open("models/effnet_labels.json").bufferedReader().use { it.readText() })
                yamLabels = YamnetLabels(json.decodeFromString<List<String>>(context.assets.open("models/yamnet_labels.json").bufferedReader().use { it.readText() }))
                loadCache()
            }
            check(yamLabels?.valid == true && styleLabels.size == 400) { "labels don't match the models" }
            Diag.log("music", "models ready in ${System.currentTimeMillis() - t0} ms (${heads.size} heads)")
            _state.value = _state.value.copy(available = true)
            true
        } catch (e: Throwable) {
            disable("models unavailable: $e")
            false
        }
    }

    private suspend fun loop() {
        var acc: ProfileAccumulator? = null
        var scene: SoundScene? = null
        var currentKey: String? = null
        var segmentStart = 0L
        var lastPatch = 0L
        var lastTone = 0L
        var talkSince = 0L
        var lastSave = System.currentTimeMillis()
        var complete = false
        var currentStation: String? = null
        while (kotlin.coroutines.coroutineContext.isActive) {
            val c = cond.first { it.enabled && it.playing }
            if (!ensureModels()) return
            val labels = yamLabels!!
            if (acc == null) acc = ProfileAccumulator(styleLabels, heads, labels)
            if (scene == null) scene = SoundScene(labels)
            val now = System.currentTimeMillis()
            // A new song (or a new stretch of music when the song isn't known).
            val key = c.songKey
            val newSegment = key == null && currentKey == null && (now - segmentStart > SEGMENT_MAX_MS || (talkSince > 0 && now - talkSince > 20_000 && scene.kind == SoundKind.MUSIC))
            if (key != currentKey || newSegment || c.stationId != currentStation) {
                if (currentKey != null && acc.patchCount > 0) remember(currentKey, acc.summary())
                acc.reset(); scene.reset(); currentKey = key; currentStation = c.stationId; segmentStart = now; lastPatch = 0; lastTone = 0; talkSince = 0
                val cached = key?.let { synchronized(cache) { cache[it] } }
                complete = cached != null && cached.seconds >= PATCHES_PER_SONG * 2 - 2
                _state.value = MusicState(available = true, summary = cached, listening = !complete, songKey = key ?: "@${c.stationId}")
            }
            val step = if (c.uiVisible) 1000L else 2000L
            val clip = tap.snapshot(2.1)
            if (clip == null || clip.size < MelFrontend.PATCH_SAMPLES) { delay(step); continue }
            val x = FloatArray(clip.size) { clip[it] / 32768f }
            var sum = 0.0; for (v in x) sum += v * v
            val rms = kotlin.math.sqrt(sum / x.size).toFloat()
            try {
                val scores = runYamnet(x)
                scene.update(scores, now, rms)
                if (scene.kind == SoundKind.MUSIC) acc.addYamnet(scores)
                if (scene.kind == SoundKind.TALK) { if (talkSince == 0L) talkSince = now } else if (scene.kind == SoundKind.MUSIC) talkSince = 0L
                if (!complete && scene.kind == SoundKind.MUSIC && now - lastPatch >= 2000 && now - segmentStart > 4000) {
                    val (styles, emb) = runEffnet(x)
                    acc.addPatch(styles, emb)
                    lastPatch = now
                    if (acc.patchCount >= PATCHES_PER_SONG) complete = true
                }
                if (scene.kind == SoundKind.MUSIC && now - lastTone >= (if (complete) 8000 else 4000)) {
                    tap.snapshot(12.0)?.let { s ->
                        val y = FloatArray(s.size) { s[it] / 32768f }
                        val raw = ToneAnalyzer.chroma(y)
                        acc.addTone(ToneAnalyzer.analyze(y), raw)
                    }
                    lastTone = now
                }
                failures = 0
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Diag.log("music", "analysis step failed: $e")
                if (++failures >= 3) { disable("analysis failed 3 times in a row"); return }
            }
            val summary = if (acc.patchCount > 0) acc.summary().let { s ->
                // Keep a cached full analysis if this run has less audio so far.
                val cached = _state.value.summary
                if (cached != null && cached.seconds > s.seconds && currentKey != null) cached.copy(bpm = s.bpm ?: cached.bpm) else s
            } else _state.value.summary
            _state.value = _state.value.copy(
                kind = scene.kind,
                levels = if (c.uiVisible) scene.levels() else emptyMap(),
                summary = summary,
                listening = !complete,
            )
            if (now - lastSave > 60_000) { if (currentKey != null && acc.patchCount > 0) remember(currentKey, acc.summary()); saveCache(); lastSave = now }
            delay(step)
        }
    }

    private fun runYamnet(x: FloatArray): FloatArray {
        val m = yamnet ?: error("no model")
        val n = 15600
        val input = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder())
        val off = x.size - n
        for (i in 0 until n) input.putFloat(x[off + i])
        input.rewind()
        val out = Array(1) { FloatArray(521) }
        m.run(input, out)
        return out[0]
    }

    private val melBuf = FloatArray(MelFrontend.PATCH * MelFrontend.BANDS)
    private fun runEffnet(x: FloatArray): Pair<FloatArray, FloatArray> {
        val m = effnet ?: error("no model")
        val start = x.size - MelFrontend.PATCH_SAMPLES
        val seg = x.copyOfRange(start, x.size)
        check(MelFrontend.compute(seg, melBuf, MelFrontend.PATCH) == MelFrontend.PATCH) { "short audio" }
        val input = ByteBuffer.allocateDirect(melBuf.size * 4).order(ByteOrder.nativeOrder())
        input.asFloatBuffer().put(melBuf); input.rewind()
        val outs = HashMap<Int, Any>()
        val a = Array(1) { FloatArray(400) }; val b = Array(1) { FloatArray(1280) }
        for (i in 0 until m.outputTensorCount) {
            val last = m.getOutputTensor(i).shape().last()
            outs[i] = if (last == 400) a else b
        }
        m.runForMultipleInputsOutputs(arrayOf<Any>(input), outs)
        return a[0] to b[0]
    }

    private fun remember(key: String, s: MusicSummary) {
        if (!s.ready) return
        synchronized(cache) {
            val old = cache[key]
            if (old == null || s.seconds >= old.seconds) { cache[key] = s; cacheDirty = true }
        }
    }

    private fun loadCache() {
        runCatching {
            if (!cacheFile.exists()) return
            val m = json.decodeFromString(MapSerializer(String.serializer(), MusicSummary.serializer()), cacheFile.readText())
            synchronized(cache) { m.filterValues { it.version == MusicSummary.VERSION }.forEach { (k, v) -> cache[k] = v } }
        }.onFailure { Diag.log("music", "cache unreadable, starting fresh: $it"); cacheFile.delete() }
    }

    private fun saveCache() {
        if (!cacheDirty) return
        runCatching {
            val snapshot = synchronized(cache) { LinkedHashMap(cache) }
            val tmp = File(cacheFile.path + ".tmp")
            tmp.writeText(json.encodeToString(MapSerializer(String.serializer(), MusicSummary.serializer()), snapshot))
            if (!tmp.renameTo(cacheFile)) { cacheFile.delete(); tmp.renameTo(cacheFile) }
            cacheDirty = false
        }.onFailure { Diag.log("music", "cache not saved: $it") }
    }
}
