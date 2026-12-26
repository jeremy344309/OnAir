package com.israeliradio.app.data

import com.israeliradio.app.Diag
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** How far one of your files or recordings was played. */
@Serializable
data class PlayPosition(val positionMs: Long, val durationMs: Long = 0, val updatedAt: Long = System.currentTimeMillis()) {
    // The last 30 s count as finished, but never more than the last 5% (a 45 s clip isn't "done" at 15 s).
    val finished: Boolean get() = durationMs > 0 && positionMs >= durationMs - minOf(30_000L, durationMs / 20)
}

/**
 * Where you stopped in your own files and recordings, and the speed recordings play at. The ids hold
 * file links, so this stays on the phone: it isn't part of a backup file or of diagnostics.
 */
class Positions(dir: File, scope: CoroutineScope) {
    @Serializable
    private data class Saved(val positions: Map<String, PlayPosition> = emptyMap(), val speed: Float = 1f)
    /** What an older version kept for podcasts; only the positions of files and recordings are taken over. */
    @Serializable
    private data class Old(val progress: Map<String, PlayPosition> = emptyMap())

    private val file = File(dir, "positions.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val lock = Mutex()
    private val ready = CompletableDeferred<Unit>()
    private var map: Map<String, PlayPosition> = emptyMap()
    private val _speed = MutableStateFlow(1f)
    /** The speed recordings play at (radio and music always play at normal speed). */
    val speed: StateFlow<Float> = _speed.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            try {
                val saved = runCatching { json.decodeFromString(Saved.serializer(), file.readText()) }.getOrNull()
                if (saved != null) { map = saved.positions; _speed.value = saved.speed }
                takeOver(File(dir, "podcasts.json"), listOf(File(dir, "feeds"), File(dir, "charts")))
            } finally { ready.complete(Unit) }
        }
    }

    /** Once after the update: positions from the old file, then the old files go. */
    private fun takeOver(old: File, dirs: List<File>) {
        if (old.exists()) {
            // (A file that can't be read just now is kept and tried again at the next start.)
            val text = try { old.readText() } catch (e: java.io.IOException) { Diag.log("files", "old positions unreadable for now: ${e.javaClass.simpleName}"); return }
            val was = runCatching { json.decodeFromString(Old.serializer(), text) }.getOrNull()?.progress.orEmpty()
            val next = kept(was.filterKeys(::isOwn) + map)
            if (next != map && !store(Saved(next, _speed.value))) return // tried again at the next start
            map = next
            old.delete()
        }
        dirs.forEach { if (it.exists()) it.deleteRecursively() }
    }

    private fun store(s: Saved): Boolean = runCatching {
        file.saveText(json.encodeToString(Saved.serializer(), s))
    }.onFailure { Diag.log("files", "couldn't save positions: ${it.javaClass.simpleName}") }.isSuccess

    suspend fun awaitLoaded() = ready.await()

    fun of(id: String): PlayPosition? = map[id]

    /** Where to start [id]: where you stopped, or the beginning when you had finished it. */
    fun startOf(id: String): Long = of(id)?.takeIf { !it.finished }?.positionMs ?: 0L

    suspend fun save(id: String, positionMs: Long, durationMs: Long) {
        if (!isOwn(id) || Quiet.on) return
        ready.await()
        lock.withLock { withContext(Dispatchers.IO) { map = kept(map + (id to PlayPosition(positionMs, durationMs))); store(Saved(map, _speed.value)) } }
    }

    suspend fun setSpeed(f: Float) {
        if (Quiet.on) return
        ready.await()
        lock.withLock { withContext(Dispatchers.IO) { _speed.value = f; store(Saved(map, f)) } }
    }

    companion object {
        const val RECORDING = "rec:"
        private const val MAX = 1_000
        fun isOwn(id: String) = id.startsWith(LocalFiles.PREFIX) || id.startsWith(RECORDING)

        /** At most [max]: what you finished goes first, then the oldest. */
        fun kept(m: Map<String, PlayPosition>, max: Int = MAX): Map<String, PlayPosition> =
            if (m.size <= max) m else m.entries.sortedWith(compareBy({ it.value.finished }, { -it.value.updatedAt })).take(max).associate { it.key to it.value }
    }
}
