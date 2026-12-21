package com.israeliradio.app.analysis

import kotlin.math.sqrt

/**
 * Rough chord recognition from the whole mix (no instrument separation): each ≈0.5 s of audio is
 * matched against the 24 major and minor triads. Good enough to show a song's main chords and its
 * most common progression; it will miss sevenths, suspended chords and fast changes, so the app
 * always calls it approximate.
 */
object ChordFinder {
    /** A chord code: root 0..11 (C..B), +12 for minor. -1 = no clear chord. */
    fun name(code: Int, flats: Boolean = false): String {
        if (code < 0) return "–"
        val root = code % 12
        val names = if (flats) MusicKey.MAJOR_NAMES else listOf("C", "C♯", "D", "E♭", "E", "F", "F♯", "G", "G♯", "A", "B♭", "B")
        return names[root] + if (code >= 12) "m" else ""
    }

    /** The chord's name spelled for [key] (D♯m in B major, G♭ in D♭ major), or the plain name without a key. */
    fun name(code: Int, key: MusicKey?): String {
        if (code < 0) return "–"
        if (key == null) return name(code)
        return key.spell(code % 12) + if (code >= 12) "m" else ""
    }

    private val templates: Array<FloatArray> = Array(24) { code ->
        val root = code % 12
        val third = if (code >= 12) 3 else 4
        FloatArray(12).also { t -> t[root] = 1f; t[(root + third) % 12] = 0.85f; t[(root + 7) % 12] = 0.85f }
    }
    private val templateNorm = templates.map { t -> sqrt(t.sumOf { (it * it).toDouble() }).toFloat() }

    /** The chord for one chroma vector (12 values), or -1 when nothing matches well. */
    fun match(chroma0: FloatArray): Int {
        // Real mixes sound most notes a little (overtones, drums): only what stands above the typical
        // note level counts, so the chord's three notes stand out.
        val sorted = chroma0.sortedArray()
        val median = (sorted[5] + sorted[6]) / 2f
        val chroma = FloatArray(12) { (chroma0[it] - median).coerceAtLeast(0f) }
        var n = 0.0; for (v in chroma) n += v * v
        if (n <= 1e-9) return -1
        val norm = sqrt(n).toFloat()
        var best = -1; var bestScore = 0f; var second = 0f
        for (c in 0 until 24) {
            val t = templates[c]
            var dot = 0f; for (i in 0 until 12) dot += chroma[i] * t[i]
            val s = dot / (norm * templateNorm[c])
            if (s > bestScore) { second = bestScore; bestScore = s; best = c } else if (s > second) second = s
        }
        // Too flat a match (noise, drums, a lone note) gives no chord.
        return if (bestScore >= 0.62f && bestScore - second >= 0.015f) best else -1
    }

    /** Chords per block of frames (blockFrames chroma frames each), smoothed so single-block flickers go. */
    fun blocks(frames: List<FloatArray>, blockFrames: Int = 4): IntArray {
        if (frames.size < blockFrames) return IntArray(0)
        val n = frames.size / blockFrames
        val raw = IntArray(n) { b ->
            val acc = FloatArray(12)
            for (f in b * blockFrames until (b + 1) * blockFrames) for (i in 0 until 12) acc[i] += frames[f][i]
            match(acc)
        }
        return smooth(raw)
    }

    /** A block that differs from both neighbours, which agree, takes their chord. */
    fun smooth(raw: IntArray): IntArray {
        val out = raw.copyOf()
        for (i in 1 until raw.size - 1) if (raw[i - 1] == raw[i + 1] && raw[i] != raw[i - 1]) out[i] = raw[i - 1]
        return out
    }

    /** Main chords by time held (at least [minShare] of the chord time), in the order they first appear. */
    fun main(blocks: IntArray, max: Int = 6, minShare: Float = 0.06f): List<Pair<Int, Float>> {
        val counted = blocks.filter { it >= 0 }
        if (counted.size < 8) return emptyList()
        val byChord = counted.groupingBy { it }.eachCount()
        val top = byChord.entries.sortedByDescending { it.value }.take(max)
            .filter { it.value.toFloat() / counted.size >= minShare }.map { it.key }.toSet()
        val order = blocks.filter { it in top }.distinct()
        return order.map { it to byChord.getValue(it).toFloat() / counted.size }
    }

    /**
     * The most repeated loop of 3 or 4 different chords (changes only, so "Am Am F F C" counts as
     * Am → F → C), when it comes back at least twice without overlapping. Rotations count as the
     * same loop; it's shown starting where it most often starts.
     */
    fun progression(blocks: IntArray): List<Int> {
        val changes = ArrayList<Int>()
        // Short-lived chords (one block) are passing; they don't count as a change.
        var i = 0
        while (i < blocks.size) {
            var j = i; while (j < blocks.size && blocks[j] == blocks[i]) j++
            if (blocks[i] >= 0 && j - i >= 2 && changes.lastOrNull() != blocks[i]) changes += blocks[i]
            i = j
        }
        if (changes.size < 6) return emptyList()
        fun canon(run: List<Int>) = run.indices.map { r -> run.drop(r) + run.take(r) }.minByOrNull { it.joinToString(",") }!!
        var best: List<Int>? = null; var bestCover = 0; var bestCount = 0
        for (n in listOf(4, 3)) {
            val loops = (0..changes.size - n).map { changes.subList(it, it + n) }.filter { it.distinct().size == n }.map { canon(it) }.toSet()
            for (loop in loops) {
                // Non-overlapping occurrences (any rotation).
                var k = 0; var count = 0
                while (k <= changes.size - n) {
                    if (changes.subList(k, k + n).let { it.distinct().size == n && canon(it) == loop }) { count++; k += n } else k++
                }
                if (count >= 2 && count * n > bestCover) { best = loop; bestCover = count * n; bestCount = count }
            }
        }
        val loop = best ?: return emptyList()
        val n = loop.size
        val starts = (0 until n).map { r -> loop.drop(r) + loop.take(r) }
        return starts.maxByOrNull { s -> (0..changes.size - n).count { changes.subList(it, it + n) == s } } ?: loop
    }
}
