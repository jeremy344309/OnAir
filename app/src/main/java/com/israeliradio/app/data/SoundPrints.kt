package com.israeliradio.app.data

import com.israeliradio.app.Diag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

/** What one of your files sounds like: the music model's description, and a few plain facts for filters. */
class SoundPrint(
    val id: String,
    /** Changes when the file changes (size and date), so it is listened to again. */
    val stamp: Long,
    /** The model's description of the sound, one byte per value (length 1 before rounding). */
    val vector: ByteArray,
    val valence: Float, val energy: Float,
    /** 0 = unknown. */
    val bpm: Float,
    /** 0..11 (C..B), or -1. */
    val tonic: Int, val minor: Boolean,
    val style: String,
)

enum class SoundMood { HAPPY, ENERGETIC, CALM, SAD }
enum class SoundTempo { SLOW, MEDIUM, FAST }

fun SoundPrint.mood(): SoundMood = when {
    energy >= .6f && valence > -.25f -> SoundMood.ENERGETIC
    valence > .15f -> SoundMood.HAPPY
    valence < -.15f -> SoundMood.SAD
    else -> SoundMood.CALM
}
fun SoundPrint.tempo(): SoundTempo? = when { bpm <= 0f -> null; bpm < 95f -> SoundTempo.SLOW; bpm < 125f -> SoundTempo.MEDIUM; else -> SoundTempo.FAST }

/**
 * The descriptions of your files, kept on the phone in one small file (about 1.3 KB per song).
 * They hold no names; the file's own link is the only thing that ties them to a song.
 */
class SoundPrints(private val file: File) {
    private val lock = Mutex()
    private var map: LinkedHashMap<String, SoundPrint>? = null
    private val _count = MutableStateFlow(0)
    /** How many files are described (changes while the phone listens). */
    val count: StateFlow<Int> = _count.asStateFlow()

    private suspend fun loaded(): LinkedHashMap<String, SoundPrint> = map ?: withContext(Dispatchers.IO) { read() }.also { map = it; _count.value = it.size }

    suspend fun all(): List<SoundPrint> = lock.withLock { loaded().values.toList() }
    suspend fun get(id: String): SoundPrint? = lock.withLock { loaded()[id] }
    suspend fun put(p: SoundPrint) = lock.withLock { loaded()[p.id] = p; _count.value = loaded().size }

    /** Files of [files] still to be listened to (new or changed ones). */
    suspend fun missing(files: List<LocalFile>): List<LocalFile> = lock.withLock { val m = loaded(); files.filter { m[it.id]?.stamp != stampOf(it) } }

    /** Saves, leaving out files that are no longer in your folders. */
    suspend fun save(keep: Set<String>) = lock.withLock {
        val m = loaded()
        if (keep.isNotEmpty()) m.keys.retainAll(keep)
        _count.value = m.size
        withContext(Dispatchers.IO) {
            runCatching {
                val tmp = File(file.path + ".tmp")
                DataOutputStream(tmp.outputStream().buffered()).use { o ->
                    o.writeInt(FORMAT); o.writeInt(m.size)
                    m.values.forEach { p ->
                        o.writeUTF(p.id); o.writeLong(p.stamp); o.writeShort(p.vector.size); o.write(p.vector)
                        o.writeFloat(p.valence); o.writeFloat(p.energy); o.writeFloat(p.bpm); o.writeByte(p.tonic); o.writeBoolean(p.minor); o.writeUTF(p.style)
                    }
                }
                if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
            }.onFailure { Diag.log("music", "descriptions of files not saved: ${it.javaClass.simpleName}") }
        }
        Unit
    }

    private fun read(): LinkedHashMap<String, SoundPrint> {
        val out = LinkedHashMap<String, SoundPrint>()
        if (file.exists()) runCatching {
            DataInputStream(file.inputStream().buffered()).use { i ->
                if (i.readInt() != FORMAT) return@runCatching
                repeat(i.readInt()) {
                    val id = i.readUTF(); val stamp = i.readLong(); val v = ByteArray(i.readUnsignedShort()); i.readFully(v)
                    out[id] = SoundPrint(id, stamp, v, i.readFloat(), i.readFloat(), i.readFloat(), i.readByte().toInt(), i.readBoolean(), i.readUTF())
                }
            }
        }.onFailure { Diag.log("music", "descriptions of files unreadable: ${it.javaClass.simpleName}") }
        return out
    }

    companion object {
        private const val FORMAT = 1
        fun stampOf(f: LocalFile) = f.size * 31 + f.modified

        /** The model's average description, scaled to length 1 and rounded to bytes. */
        fun pack(v: FloatArray): ByteArray {
            var s = 0.0; for (x in v) s += x * x
            val k = if (s > 0) 1.0 / sqrt(s) else 0.0
            // Values of a length-1 vector of 1280 are small: use the byte's range for ±0.25.
            return ByteArray(v.size) { (v[it] * k * 508).toInt().coerceIn(-127, 127).toByte() }
        }

        /**
         * The files that sound most like [seed], best first, with how close they are (0..1).
         * Everything in one library shares a common part (it is all music), so that average is taken
         * out first; what is left is what makes each song different.
         */
        fun similar(seed: SoundPrint, all: List<SoundPrint>, max: Int = 30): List<Pair<SoundPrint, Float>> {
            val n = seed.vector.size
            val pool = all.filter { it.id != seed.id && it.vector.size == n }
            if (pool.isEmpty()) return emptyList()
            val mean = FloatArray(n)
            if (pool.size >= 8) { for (p in pool) for (i in 0 until n) mean[i] += p.vector[i].toFloat(); for (i in 0 until n) mean[i] /= pool.size }
            fun cos(p: SoundPrint): Float {
                var ab = 0.0; var aa = 0.0; var bb = 0.0
                for (i in 0 until n) { val a = seed.vector[i] - mean[i]; val b = p.vector[i] - mean[i]; ab += a * b; aa += a * a; bb += b * b }
                return if (aa > 0 && bb > 0) (ab / sqrt(aa * bb)).toFloat() else 0f
            }
            fun tempoClose(p: SoundPrint): Float {
                if (seed.bpm <= 0 || p.bpm <= 0) return .5f
                // Half and double speed count as the same pulse.
                val off = listOf(1f, 2f, .5f).minOf { abs(p.bpm * it - seed.bpm) / seed.bpm }
                return (1f - off * 4f).coerceIn(0f, 1f)
            }
            return pool.map { p ->
                val mood = 1f - ((abs(p.energy - seed.energy) + abs(p.valence - seed.valence) / 2f) / 2f).coerceIn(0f, 1f)
                p to (.74f * (cos(p) + 1f) / 2f + .13f * mood + .13f * tempoClose(p))
            }.sortedByDescending { it.second }.take(max)
        }
    }
}
