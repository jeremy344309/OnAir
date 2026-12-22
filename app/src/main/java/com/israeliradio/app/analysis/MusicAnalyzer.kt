package com.israeliradio.app.analysis

import android.content.Context
import android.os.SystemClock
import com.israeliradio.app.Diag
import com.israeliradio.app.songid.AudioTap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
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
    /** null = not checked yet, false = the analysis can't run on this phone (feature hidden). */
    val available: Boolean? = null,
    /** Why it can't run (for Settings), when [available] is false. */
    val unavailableReason: String? = null,
    val kind: SoundKind = SoundKind.UNKNOWN,
    /** Live instrument family levels 0..1 (only while the player screen is open). */
    val levels: Map<InstrumentGroup, Float> = emptyMap(),
    /** Estimates for the current song (or stretch of music), or null while listening. */
    val summary: MusicSummary? = null,
    /** Still collecting audio for [summary]. */
    val listening: Boolean = false,
    /** Played for a while without enough music to describe (talk, ads, a quiz…). */
    val notEnoughMusic: Boolean = false,
    /** The song the summary belongs to: its song key, or "@station" for music without a song name. */
    val songKey: String? = null,
)

/**
 * Runs the on-device music analysis on the audio the app plays (never the microphone):
 * YAMNet for what is sounding right now, the Discogs-EffNet music model (≈30 s per song, once)
 * for style, instruments and mood, and plain signal processing for key and tempo.
 *
 * Everything is optional: if a model can't load, keeps failing, or the app ever closed in the
 * middle of an analysis step, the feature switches itself off and the rest of the app carries on.
 */
class MusicAnalyzer(private val context: Context, private val tap: AudioTap, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(MusicState())
    val state: StateFlow<MusicState> = _state.asStateFlow()

    private data class Conditions(
        /** null until the saved setting has been read. */
        val enabled: Boolean? = null,
        val playing: Boolean = false,
        val uiVisible: Boolean = false,
        val carInfo: Boolean = false,
        val songKey: String? = null,
        val stationId: String? = null,
        /** The link of a file of yours: listened to as a whole, faster than it plays. */
        val file: String? = null,
    )
    private val cond = MutableStateFlow(Conditions())

    fun setEnabled(on: Boolean) {
        cond.update { it.copy(enabled = on) }
        // Off: results go at once; the song key stays, so switching back on shows results for this song.
        if (!on) _state.update { MusicState(available = it.available, unavailableReason = it.unavailableReason, songKey = it.songKey) }
        else _state.update { if (it.summary == null && cond.value.playing) it.copy(listening = true) else it }
    }
    fun setPlaying(on: Boolean) {
        cond.update { it.copy(playing = on) }
        // Nothing is analysed while paused, or for podcasts and recordings: no endless "Listening…".
        if (!on) _state.update { it.copy(listening = false, levels = emptyMap(), kind = SoundKind.UNKNOWN) }
    }
    fun setUiVisible(on: Boolean) { cond.value = cond.value.copy(uiVisible = on) }
    fun setCarInfo(on: Boolean) { cond.value = cond.value.copy(carInfo = on) }
    fun setSong(stationId: String?, song: String?, file: String? = null) {
        // A file without tags has no song name, but it is one song all the same.
        val songKey = song ?: if (file != null) "@$stationId" else null
        val c = cond.value
        if (c.songKey == songKey && c.stationId == stationId) return
        cond.update { it.copy(songKey = songKey, stationId = stationId, file = file) }
        // The previous song's results go at once (not when the next step runs).
        val cached = songKey?.let { k -> synchronized(cache) { cache[k] } }
        _state.update {
            it.copy(
                summary = cached, listening = cached == null && c.playing && c.enabled == true, notEnoughMusic = false,
                songKey = songKey ?: "@$stationId", levels = emptyMap(),
            )
        }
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
    @Volatile private var disabled = false
    private var effnetOk = true

    private val prefs by lazy { context.getSharedPreferences("music", Context.MODE_PRIVATE) }
    private val marker by lazy { File(context.noBackupFilesDir, "music_running") }
    private val cacheFile by lazy { File(context.filesDir, "music_cache.json") }
    private val cache = object : LinkedHashMap<String, MusicSummary>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MusicSummary>?) = size > CACHE_SIZE
    }
    private var cacheLoaded = false
    private var cacheDirty = false
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    companion object {
        const val PATCHES_PER_SONG = 15
        /** Patches kept for music without a song name (a rolling ~30 s window). */
        private const val ROLLING_PATCHES = 12
        private const val CACHE_SIZE = 400
        /** Ignore audio right after a song change (song names often arrive a little early or late). */
        private const val SETTLE_MS = 8_000L
        /** A "song" name that doesn't change for this long is a program name, not a song: not cached. */
        private const val STUCK_NAME_MS = 10 * 60_000L
        private const val MAX_CRASHES = 2
    }

    /** Forget an automatic switch-off (Settings: try again). */
    fun resetSafety() {
        prefs.edit().putInt("crashes", 0).apply()
        disabled = false; failures = 0; effnetOk = true
        _state.update { MusicState(songKey = it.songKey) }
        // The loop ended when the feature switched itself off: start it again.
        if (job?.isActive != true) { job = null; start(checkFirst = false) }
    }

    fun start(checkFirst: Boolean = true) {
        if (job?.isActive == true) return
        job = scope.launch(worker + SupervisorJob()) {
            // Disk checks on the worker, not while the player service starts.
            if (checkFirst) crashCheckOnce()
            try { if (!disabled) loop() } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                disable("analysis stopped: $e")
            }
        }
    }

    /** Frees the models (the player service is closing). */
    fun stop() {
        job?.cancel(); job = null
        fileJob?.cancel(); fileJob = null
        scope.launch(worker) { saveCache(); closeModels() }
    }

    /**
     * The app closing in the middle of an analysis step (a crash inside the model runtime, which
     * can't be caught) leaves a marker behind; after two of those the feature stays off.
     */
    private var crashChecked = false
    private fun crashCheckOnce() { if (!crashChecked) { crashChecked = true; checkCrashLoop() } }
    private fun checkCrashLoop() {
        runCatching {
            val version = com.israeliradio.app.BuildConfig.VERSION_CODE
            if (prefs.getInt("version", 0) != version) prefs.edit().putInt("version", version).putInt("crashes", 0).apply()
            if (marker.exists()) {
                marker.delete()
                val n = prefs.getInt("crashes", 0) + 1
                prefs.edit().putInt("crashes", n).apply()
                Diag.log("music", "the app closed during a music analysis step ($n)")
            }
            if (prefs.getInt("crashes", 0) >= MAX_CRASHES) disable("switched off after the app closed twice during analysis", "crashed")
            val am = context.getSystemService(android.app.ActivityManager::class.java)
            if (am?.isLowRamDevice == true) disable("not run on a low-memory phone", "low_memory")
        }
    }

    private var guardedRuns = 0
    private var goodSteps = 0
    /** After enough clean steps in a run, an earlier unexplained close (a reboot, a kill) is forgiven. */
    private fun stepWentWell() {
        if (++goodSteps == 10) runCatching { if (prefs.getInt("crashes", 0) > 0) prefs.edit().putInt("crashes", 0).apply() }
    }
    /**
     * Marks the start and end of a model step on disk, so a crash inside the model runtime is noticed
     * at the next start. Only the first steps of each run of the app are marked (that's where a
     * runtime that doesn't work on a phone fails), to spare the phone's storage.
     */
    private inline fun <T> guarded(block: () -> T): T {
        if (guardedRuns >= 30) return block()
        guardedRuns++
        runCatching { marker.writeText("1") }
        try { return block() } finally { runCatching { marker.delete() } }
    }

    private fun disable(why: String, reason: String = "error") {
        Diag.log("music", why)
        disabled = true
        closeModels()
        _state.update { MusicState(available = false, unavailableReason = reason, songKey = it.songKey) }
    }

    /** Files being listened to now (on the worker only): the models stay until they are done. */
    private var listens = 0

    /** Frees the models after listening to files, unless something is playing that needs them. */
    suspend fun releaseIfIdle() = kotlinx.coroutines.withContext(worker) {
        val c = cond.value
        if (!(job?.isActive == true && c.enabled == true && c.playing)) closeModels()
    }

    private fun closeModels() {
        if (listens > 0) return
        runCatching { effnet?.close() }; runCatching { yamnet?.close() }
        effnet = null; yamnet = null
    }

    private fun loadAsset(name: String): MappedByteBuffer =
        context.assets.openFd(name).use { fd ->
            FileInputStream(fd.fileDescriptor).use { stream ->
                stream.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
            }
        }

    private fun ensureModels(): Boolean {
        // Files are also listened to while charging, without the player: the same rules hold there.
        crashCheckOnce()
        if (disabled) return false
        if (yamnet != null) return true
        return try {
            val t0 = SystemClock.elapsedRealtime()
            if (yamLabels == null) {
                yamLabels = YamnetLabels(json.decodeFromString<List<String>>(context.assets.open("models/yamnet_labels.json").bufferedReader().use { it.readText() }))
                check(yamLabels?.valid == true) { "sound labels unreadable" }
                loadCache()
            }
            val opts = { Interpreter.Options().setNumThreads(2) }
            guarded {
                yamnet = Interpreter(loadAsset("models/yamnet.tflite"), opts()).also { m ->
                    check(m.getInputTensor(0).numElements() == 15600) { "unexpected sound model input" }
                    check(m.getOutputTensor(0).numElements() == 521) { "unexpected sound model output" }
                }
            }
            // The music model and its classifiers are optional: without them the live view still works.
            if (effnetOk) try {
                if (heads.isEmpty()) {
                    heads = HeadsLoader.load(
                        context.assets.open("models/heads.json").bufferedReader().use { it.readText() },
                        context.assets.open("models/heads.bin").use { it.readBytes() },
                    ) { name, e -> Diag.log("music", "classifier $name skipped: $e") }
                    styleLabels = json.decodeFromString<List<String>>(context.assets.open("models/effnet_labels.json").bufferedReader().use { it.readText() })
                }
                guarded {
                    effnet = Interpreter(loadAsset("models/effnet.tflite"), opts()).also { m ->
                        check(m.getInputTensor(0).numElements() == MelFrontend.PATCH * MelFrontend.BANDS) { "unexpected music model input" }
                        val sizes = (0 until m.outputTensorCount).map { m.getOutputTensor(it).numElements() }.toSet()
                        check(sizes == setOf(400, 1280) && styleLabels.size == 400) { "unexpected music model outputs $sizes" }
                    }
                }
            } catch (e: Throwable) {
                effnetOk = false
                runCatching { effnet?.close() }; effnet = null
                Diag.log("music", "music model unavailable (live sounds still work): $e")
            }
            Diag.log("music", "models ready in ${SystemClock.elapsedRealtime() - t0} ms (${heads.size} classifiers, music model ${if (effnet != null) "on" else "off"})")
            _state.update { it.copy(available = true) }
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
        var currentStation: String? = null
        var segmentStart = 0L
        var keySince = 0L
        var lastPatch = 0L
        var lastTone = 0L
        var lastLevels = 0L
        var talkSince = 0L
        var lastSave = SystemClock.elapsedRealtime()
        var complete = false
        var lastFrames = -1L
        var newStretch = false
        var whole = false
        while (kotlin.coroutines.coroutineContext.isActive) {
            // Off or paused for a while: free the models (they load again in a second when needed).
            val c = withTimeoutOrNull(if (yamnet != null) 5 * 60_000L else Long.MAX_VALUE) { cond.first { it.enabled == true && it.playing } }
            if (c == null) { closeModels(); Diag.log("music", "models freed (off or paused)"); continue }
            if (!ensureModels()) return
            val labels = yamLabels!!
            if (acc == null) acc = ProfileAccumulator(styleLabels, heads, labels)
            if (scene == null) scene = SoundScene(labels)
            val now = SystemClock.elapsedRealtime()
            val key = c.songKey
            // A new song, a new station, or (music without a song name) a new stretch after a talk break.
            val afterTalk = key == null && newStretch
            if (key != currentKey || c.stationId != currentStation || afterTalk) {
                if (currentKey != null && acc.patchCount > 0 && now - keySince < STUCK_NAME_MS) remember(currentKey, acc.summary())
                acc.reset(); acc.rolling = key == null
                if (!afterTalk) scene.reset()
                if (key != currentKey) keySince = now
                currentKey = key; currentStation = c.stationId
                segmentStart = now; lastPatch = 0; lastTone = 0; lastLevels = 0; talkSince = 0; newStretch = false
                val cached = key?.let { synchronized(cache) { cache[it] } }
                // Results saved before 2.0.8 lack the instrument timeline and chords: shown at once, and listened to again.
                complete = cached != null && cached.seconds >= (PATCHES_PER_SONG - 3) * 2 && cached.timelineStep > 0
                fileJob?.cancel(); fileJob = null
                if (c.file != null && key != null && cached?.whole != true) listenToWhole(c.file, key)
                val sk = key ?: "@${c.stationId}"
                _state.update { s ->
                    if (cond.value.songKey != key || cond.value.stationId != c.stationId) s
                    else s.copy(available = true, summary = cached, listening = !complete, notEnoughMusic = false, songKey = sk, levels = emptyMap())
                }
            }
            // Nothing left to work out and nobody looking: a file rests completely (all of it is known).
            // Radio keeps the light measurements (which instruments play now, talk or music) so the
            // timeline covers the whole song whether or not the screen was on.
            val watching = c.uiVisible || c.carInfo
            whole = whole(key)
            if (whole) complete = true
            if (whole && !watching) {
                _state.update { if (cond.value.songKey == key) it.copy(listening = false, levels = emptyMap()) else it }
                val woke = withTimeoutOrNull(60_000) { cond.first { it.songKey != key || it.stationId != c.stationId || it.uiVisible || it.carInfo || it.enabled != true || !it.playing } }
                if (woke == null && yamnet != null) {
                    closeModels(); Diag.log("music", "resting until needed")
                    cond.first { it.songKey != key || it.stationId != c.stationId || it.uiVisible || it.carInfo || it.enabled != true || !it.playing }
                }
                continue
            }
            val step = if (c.uiVisible) 1000L else if (complete && !watching) 4000L else 2000L
            // Only new audio is analysed (a paused stream or a reconnect gives none).
            val frames = tap.framesWritten
            if (frames == lastFrames) { delay(step); continue }
            lastFrames = frames
            val x = tap.snapshotFloat16k(2.1)
            if (x == null || x.size < MelFrontend.PATCH_SAMPLES) { delay(step); continue }
            var sum = 0.0; for (v in x) sum += v * v
            val rms = kotlin.math.sqrt(sum / x.size).toFloat()
            try {
                val scores = guarded { runYamnet(x) }
                scene.update(scores, now, rms)
                if (scene.kind == SoundKind.MUSIC) acc.addYamnet(scores)
                // Where each family plays (for the instrument pages): music only, time since the last step.
                val sinceLevels = if (lastLevels == 0L) 0f else ((now - lastLevels) / 1000f).coerceAtMost(6f)
                lastLevels = now
                if (scene.kind == SoundKind.MUSIC || scene.kind == SoundKind.TALK_OVER_MUSIC) acc.addLevels(scene.levels(), sinceLevels)
                if (scene.kind == SoundKind.TALK) { if (talkSince == 0L) talkSince = now }
                else if (scene.kind == SoundKind.MUSIC) {
                    // Music again after more than 20 s of talk: with no song names, that's a new stretch.
                    if (talkSince > 0 && now - talkSince > 20_000) newStretch = true
                    talkSince = 0L
                }
                val settled = now - segmentStart > SETTLE_MS
                val byFile = fileJob?.isActive == true // The whole file is being listened to right now.
                if (effnet != null && !complete && !byFile && settled && scene.kind == SoundKind.MUSIC && now - lastPatch >= (if (key == null && !watching && acc.patchCount >= ROLLING_PATCHES) 8000 else 2000)) {
                    val (styles, emb) = guarded { runEffnet(x) }
                    acc.addPatch(styles, emb, if (key == null) ROLLING_PATCHES else Int.MAX_VALUE)
                    lastPatch = now
                    // Music without a song name keeps a rolling estimate (never "complete").
                    if (key != null && acc.patchCount >= PATCHES_PER_SONG) complete = true
                }
                if (settled && !whole && !byFile && scene.kind == SoundKind.MUSIC && now - lastTone >= (if (complete) (if (watching) 8000 else 11_000) else 4000)) {
                    tap.snapshotFloat16k(12.0)?.let { y ->
                        // One pass of chroma frames serves the key (their sum) and the chords.
                        val frames = ToneAnalyzer.chromaFrames(y)
                        val raw = if (frames.isEmpty()) null else FloatArray(12).also { a -> for (f in frames) for (i in 0 until 12) a[i] += f[i] }
                        acc.addTone(ToneAnalyzer.analyze(y, raw), raw)
                        // Chords only of audio not looked at yet (the snapshots overlap), and not from before this song.
                        val fresh = minOf(if (lastTone == 0L) 12.0 else (now - lastTone) / 1000.0, (now - segmentStart) / 1000.0).coerceIn(2.0, 12.0)
                        val n = (fresh / ToneAnalyzer.FRAME_HOP_S).toInt().coerceAtMost(frames.size)
                        acc.addChords(ChordFinder.blocks(frames.takeLast(n)))
                    }
                    lastTone = now
                }
                failures = 0
                stepWentWell()
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Diag.log("music", "analysis step failed: $e")
                if (++failures >= 3) { disable("analysis failed 3 times in a row"); return }
            }
            // A newer song or setting may have arrived while this step ran: don't show stale results.
            val live = cond.value
            if (live.songKey != key || live.stationId != c.stationId || live.enabled != true) continue
            val fresh = if (acc.patchCount > 0) acc.summary() else null
            val sk = key ?: "@${c.stationId}"
            // Played long enough with almost no music (talk, ads, music under speech): say so instead of "Listening…".
            val long = now - segmentStart > 90_000
            val thin = effnet != null && !complete && acc.patchCount < 3 && long
            _state.update { st ->
                val now2 = cond.value
                if (now2.songKey != key || now2.stationId != c.stationId || now2.enabled != true) st
                else {
                    val summary = fresh?.let { s -> val cached = st.summary; if (cached != null && key != null && st.songKey == sk && (cached.whole || cached.seconds > s.seconds || cached.heard > s.heard)) cached else s }
                        ?: st.summary.takeIf { st.songKey == sk }
                    st.copy(
                        kind = scene.kind,
                        levels = if (now2.uiVisible) scene.levels() else emptyMap(),
                        summary = summary,
                        songKey = sk,
                        listening = !complete && !thin && (summary?.ready != true) && (effnet != null || !long),
                        notEnoughMusic = thin && summary?.ready != true,
                    )
                }
            }
            if (now - lastSave > 120_000) { saveCache(); lastSave = now }
            delay(step)
        }
    }

    // ------------------------------------------------------------ files of yours, from start to end

    private var fileJob: Job? = null
    private fun whole(key: String?) = key != null && synchronized(cache) { cache[key]?.whole == true }

    private fun listenToWhole(file: String, key: String) {
        fileJob = scope.launch(worker) {
            // Skipping through files doesn't start this; the tags (the song's name) are read by then too.
            delay(4_000)
            val t0 = SystemClock.elapsedRealtime()
            val r = runCatching { listen(file, everything = true) }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                Diag.log("music", "a file couldn't be analysed as a whole: ${it.javaClass.simpleName}")
            }.getOrNull() ?: return@launch
            val s = r.first
            if (!s.ready) return@launch
            Diag.log("music", "a file of ${s.heard} s analysed in ${(SystemClock.elapsedRealtime() - t0) / 1000} s")
            synchronized(cache) { cache[key] = s; cacheDirty = true }
            _state.update { if (it.songKey == key && cond.value.songKey == key) it.copy(summary = s, listening = false, notEnoughMusic = false) else it }
            onPrint?.invoke(file, s, r.second)
        }
    }

    /** Told about every file listened to (its results and the model's description), to keep for "Sounds like this". */
    @Volatile var onPrint: (suspend (file: String, summary: MusicSummary, vector: FloatArray) -> Unit)? = null

    /** A quick listen to three short parts of a file (2–4 seconds of work), for "Sounds like this". Null if it can't be read. */
    suspend fun sample(file: String): Pair<MusicSummary, FloatArray>? = kotlinx.coroutines.withContext(worker) { listen(file, everything = false) }

    /** True while the models can't be used (then nothing can be sampled). */
    val unavailable: Boolean get() = disabled || !effnetOk

    private suspend fun listen(file: String, everything: Boolean): Pair<MusicSummary, FloatArray>? {
        listens++
        try { return listenNow(file, everything) } finally { listens-- }
    }

    private suspend fun listenNow(file: String, everything: Boolean): Pair<MusicSummary, FloatArray>? {
        if (!ensureModels() || effnet == null) return null
        val labels = yamLabels!!
        val acc = ProfileAccumulator(styleLabels, heads, labels)
        val scene = SoundScene(labels)
        val vector = FloatArray(1280); var vectors = 0
        FileDecoder(context, file).use { dec ->
            val dur = dec.durationSec
            // Hour-long mixes and audiobooks: a sample is enough (and "the song" means little there).
            val full = everything && dur in 1.0..1500.0
            if (everything && !full) return null
            val chunk = 12.0
            val starts = if (full) null else listOf(.2, .45, .7).map { it * dur }.filter { dur - it > 6 }.ifEmpty { listOf(0.0) }
            val patchAt = if (full) List(PATCHES_PER_SONG) { (it + .5) * dur / PATCHES_PER_SONG } else emptyList()
            var at = 0.0
            var part = 0
            while (true) {
                if (starts != null) { if (part >= starts.size) break; dec.seek(starts[part]); at = starts[part] }
                val x = dec.next(chunk) ?: if (starts != null) { part++; continue } else break
                val len = x.size / 16000.0
                // Which instruments play when: every 2 seconds.
                if (full) {
                    var w = 0
                    while (w + 32000 <= x.size) {
                        val y = x.copyOfRange(w, w + 32000)
                        var e = 0.0; for (v in y) e += v * v
                        val scores = guarded { runYamnet(y) }
                        scene.update(scores, ((at + w / 16000.0) * 1000).toLong() + 1, kotlin.math.sqrt(e / y.size).toFloat())
                        if (scene.kind == SoundKind.MUSIC) acc.addYamnet(scores)
                        acc.addLevels(scene.levels(), 2f)
                        w += 32000
                        kotlinx.coroutines.yield()
                    }
                    if (w < x.size) acc.addLevels(scene.levels(), (x.size - w) / 16000f)
                }
                val spots = if (full) patchAt.filter { it >= at && it < at + len }.map { it - at } else listOf(0.5, 5.0, 9.5)
                for (p in spots) {
                    if (x.size < MelFrontend.PATCH_SAMPLES) break
                    val from = (p * 16000).toInt().coerceIn(0, x.size - MelFrontend.PATCH_SAMPLES)
                    val (styles, emb) = guarded { runEffnet(x.copyOfRange(from, from + MelFrontend.PATCH_SAMPLES)) }
                    if (acc.addPatch(styles, emb)) { for (i in vector.indices) vector[i] += emb[i]; vectors++ }
                    kotlinx.coroutines.yield()
                }
                if (len >= 4) {
                    val frames = ToneAnalyzer.chromaFrames(x)
                    val raw = if (frames.isEmpty()) null else FloatArray(12).also { a -> for (f in frames) for (i in 0 until 12) a[i] += f[i] }
                    acc.addTone(ToneAnalyzer.analyze(x, raw), raw)
                    if (full) acc.addChords(ChordFinder.blocks(frames))
                    kotlinx.coroutines.yield()
                }
                at += len; part++
            }
        }
        if (vectors == 0) return null
        stepWentWell()
        return acc.summary().copy(whole = everything) to vector
    }

    private val yamIn: ByteBuffer by lazy { ByteBuffer.allocateDirect(15600 * 4).order(ByteOrder.nativeOrder()) }
    private val yamOut = Array(1) { FloatArray(521) }

    private fun runYamnet(x: FloatArray): FloatArray {
        val m = yamnet ?: error("no model")
        val n = 15600
        yamIn.rewind()
        val off = x.size - n
        for (i in 0 until n) yamIn.putFloat(x[off + i])
        yamIn.rewind()
        m.run(yamIn, yamOut)
        return yamOut[0].copyOf()
    }

    private val melBuf = FloatArray(MelFrontend.PATCH * MelFrontend.BANDS)
    private val effIn: ByteBuffer by lazy { ByteBuffer.allocateDirect(melBuf.size * 4).order(ByteOrder.nativeOrder()) }
    private val effStyles = Array(1) { FloatArray(400) }
    private val effEmb = Array(1) { FloatArray(1280) }

    private fun runEffnet(x: FloatArray): Pair<FloatArray, FloatArray> {
        val m = effnet ?: error("no model")
        val seg = x.copyOfRange(x.size - MelFrontend.PATCH_SAMPLES, x.size)
        check(MelFrontend.compute(seg, melBuf, MelFrontend.PATCH) == MelFrontend.PATCH) { "short audio" }
        effIn.rewind(); effIn.asFloatBuffer().put(melBuf); effIn.rewind()
        val outs = HashMap<Int, Any>()
        for (i in 0 until m.outputTensorCount) {
            outs[i] = when (m.getOutputTensor(i).numElements()) { 400 -> effStyles; 1280 -> effEmb; else -> error("unexpected output") }
        }
        m.runForMultipleInputsOutputs(arrayOf<Any>(effIn), outs)
        return effStyles[0].copyOf() to effEmb[0].copyOf()
    }

    private fun remember(key: String, s: MusicSummary) {
        // Only a full, consistent analysis is kept for next time.
        if (!s.ready || s.seconds < 20) return
        synchronized(cache) {
            val old = cache[key]
            if (old == null || !old.whole && s.seconds >= old.seconds && s.heard >= old.heard) { cache[key] = s; cacheDirty = true }
        }
    }

    private fun loadCache() {
        if (cacheLoaded) return
        cacheLoaded = true
        runCatching {
            if (!cacheFile.exists()) return
            if (cacheFile.length() > 4_000_000) { cacheFile.delete(); return }
            val m = json.decodeFromString(MapSerializer(String.serializer(), MusicSummary.serializer()), cacheFile.readText())
            synchronized(cache) { m.filterValues { it.version == MusicSummary.VERSION }.forEach { (k, v) -> cache[k] = v } }
        }.onFailure { Diag.log("music", "saved results unreadable, starting fresh: $it"); cacheFile.delete() }
    }

    private fun saveCache() {
        if (!cacheDirty) return
        runCatching {
            val snapshot = synchronized(cache) { LinkedHashMap(cache) }
            val tmp = File(cacheFile.path + ".tmp")
            tmp.writeText(json.encodeToString(MapSerializer(String.serializer(), MusicSummary.serializer()), snapshot))
            if (!tmp.renameTo(cacheFile)) { cacheFile.delete(); tmp.renameTo(cacheFile) }
            cacheDirty = false
        }.onFailure { Diag.log("music", "results not saved: $it") }
    }
}
