package com.israeliradio.app.analysis

import kotlinx.serialization.Serializable

@Serializable
data class Scored(val label: String, val score: Float)

/**
 * What the music sounds like, estimated on the phone for one song (or one stretch of music when
 * the song isn't known). Saved per song so it shows instantly next time.
 */
@Serializable
data class MusicSummary(
    val version: Int = VERSION,
    /** Seconds of music analysed by the music model. */
    val seconds: Int = 0,
    /** Discogs styles like "Rock---Indie Rock", best first. */
    val styles: List<Scored> = emptyList(),
    /** Broader genre tags (MTG-Jamendo), best first. */
    val genres: List<Scored> = emptyList(),
    /** Instruments heard in the song (MTG-Jamendo instrument tags), best first. */
    val instruments: List<Scored> = emptyList(),
    /** Instrument families for the icons (InstrumentGroup names), 0..1. Plain strings so a renamed family can't break saved results. */
    val groups: Map<String, Float> = emptyMap(),
    /** Themes/moods like "energetic", "romantic", best first. */
    val themes: List<Scored> = emptyList(),
    /** The moods the moving pictures follow, however weak they are. */
    val feel: Map<String, Float> = emptyMap(),
    val happy: Float? = null,
    val sad: Float? = null,
    val relaxed: Float? = null,
    val aggressive: Float? = null,
    val party: Float? = null,
    val danceable: Float? = null,
    val acoustic: Float? = null,
    val electronic: Float? = null,
    /** Chance there is singing (vs instrumental). */
    val voice: Float? = null,
    /** Chance the main voice is female, only meaningful when [voice] is high. */
    val female: Float? = null,
    val bright: Float? = null,
    val middleEastern: Float? = null,
    val keyTonic: Int? = null,
    val keyMinor: Boolean? = null,
    val keyConfidence: Float? = null,
    val bpm: Float? = null,
    val bpmConfidence: Float? = null,
    val loudnessDb: Float? = null,
    val punch: Float? = null,
    val chroma: List<Float> = emptyList(),
    /** Per family (InstrumentGroup name): which kinds the sound model heard ("Electric guitar", "Strum"…), strongest first. */
    val kinds: Map<String, List<Scored>> = emptyMap(),
    /** Per family: share of the music heard (0..1) in which it was clearly playing. */
    val share: Map<String, Float> = emptyMap(),
    /** Per family: how strongly it played through the music heard, one digit 0–9 per few seconds. */
    val timeline: Map<String, String> = emptyMap(),
    /** Seconds of music each [timeline] digit stands for. */
    val timelineStep: Int = 0,
    /** Main chords (ChordFinder codes) in the order they first appear, with their share of the chord time. */
    val chords: List<Int> = emptyList(),
    val chordShares: List<Float> = emptyList(),
    /** The most repeated 4-chord run, if any. */
    val progression: List<Int> = emptyList(),
    /** Seconds the [timeline] and [share] cover (all the music heard, or the whole file). */
    val heard: Int = 0,
    /** A file of yours, listened to from start to end: the timeline matches the seek bar. */
    val whole: Boolean = false,
) {
    val key: MusicKey? get() = if (keyTonic != null && keyMinor != null) MusicKey(keyTonic, keyMinor, keyConfidence ?: 0f) else null
    /** Enough music analysed to show estimates. */
    val ready: Boolean get() = seconds >= MIN_SECONDS
    /** -1 (sad, tense) .. 1 (happy, bright). */
    val valence: Float? get() = if (happy != null && sad != null) (happy - sad).coerceIn(-1f, 1f) else null
    /** 0 (calm) .. 1 (intense). */
    val energy: Float? get() {
        val parts = listOfNotNull(aggressive, party, relaxed?.let { 1 - it }, danceable?.let { it * 0.8f }, punch)
        return if (parts.isEmpty()) null else (parts.sum() / parts.size).coerceIn(0f, 1f)
    }
    /** Instrument families as enum values (unknown names are skipped). */
    val groupLevels: Map<InstrumentGroup, Float> get() = groups.mapNotNull { (k, v) -> runCatching { InstrumentGroup.valueOf(k) }.getOrNull()?.let { it to v } }.toMap()
    companion object { const val VERSION = 2; const val MIN_SECONDS = 6 }
}

/**
 * Collects the music model's per-patch outputs (each patch ≈ 2 s) and the tone analysis for one
 * song, then summarises them. Not thread-safe: use from one worker.
 */
class ProfileAccumulator(private val styleLabels: List<String>, private val heads: Map<String, Head>, private val yam: YamnetLabels?) {
    private class Patch(val styles: FloatArray, val heads: Map<String, FloatArray>)
    private val list = ArrayList<Patch>()
    private val patches: Int get() = list.size
    /** Indexes of the "Non-Music" styles (speech, comedy, field recordings…). */
    private val nonMusic = styleLabels.indices.filter { styleLabels[it].startsWith("Non-Music") }
    private var yamSum: FloatArray? = null
    private var yamCount = 0
    private val chromaSum = FloatArray(12)
    private var tone: ToneResult? = null
    private val bpms = ArrayList<Pair<Float, Float>>()

    val patchCount: Int get() = patches

    /**
     * Music with no song name: keep only the recent past (≈ the last 30–50 s) for every estimate,
     * so one song's key, tempo or instruments don't linger into the next.
     */
    var rolling = false
    private val recentYam = ArrayDeque<FloatArray>()
    private val recentChroma = ArrayDeque<FloatArray>()

    // Where each family plays: level sums per bucket of BUCKET_S seconds of music.
    private val bucketSums = HashMap<InstrumentGroup, ArrayList<Float>>()
    private val bucketTime = ArrayList<Float>()
    private var musicSeconds = 0f
    // Chord per ≈0.5 s block of music.
    private val chordBlocks = ArrayList<Int>()

    fun reset() {
        list.clear(); yamSum = null; yamCount = 0
        java.util.Arrays.fill(chromaSum, 0f); tone = null; bpms.clear()
        recentYam.clear(); recentChroma.clear()
        bucketSums.clear(); bucketTime.clear(); musicSeconds = 0f; chordBlocks.clear()
    }

    /** The families' live levels over the last [seconds] of music (for "how much of the song" and the timeline). */
    fun addLevels(levels: Map<InstrumentGroup, Float>, seconds: Float) {
        if (seconds <= 0f) return
        val b = (musicSeconds / BUCKET_S).toInt()
        while (bucketTime.size <= b) bucketTime += 0f
        bucketTime[b] = bucketTime[b] + seconds
        for ((g, v) in levels) {
            val list = bucketSums.getOrPut(g) { ArrayList() }
            while (list.size <= b) list += 0f
            list[b] = list[b] + v * seconds
        }
        musicSeconds += seconds
        // Music without a song name: only the recent past (the oldest bucket goes).
        if (rolling && bucketTime.size > ROLL_BUCKETS) {
            bucketTime.removeAt(0)
            bucketSums.values.forEach { if (it.isNotEmpty()) it.removeAt(0) }
            musicSeconds -= BUCKET_S
        }
    }

    /** Chords of new music (ChordFinder.blocks). */
    fun addChords(blocks: IntArray) {
        for (c in blocks) chordBlocks += c
        if (rolling) while (chordBlocks.size > ROLL_CHORDS) chordBlocks.removeAt(0)
        if (chordBlocks.size > MAX_CHORDS) chordBlocks.subList(0, chordBlocks.size - MAX_CHORDS).clear()
    }

    /**
     * One music-model patch: [styles] = 400 Discogs activations, [embedding] = 1280 values.
     * Returns false (and ignores it) when the model hears speech rather than music.
     */
    fun addPatch(styles: FloatArray, embedding: FloatArray, maxPatches: Int = Int.MAX_VALUE): Boolean {
        if (styles.size != styleLabels.size) return false
        val talk = nonMusic.maxOfOrNull { styles[it] } ?: 0f
        if (talk > 0.35f) return false
        val outs = HashMap<String, FloatArray>()
        for ((name, h) in heads) if (h.inputs == embedding.size) runCatching { outs[name] = h.predict(embedding) }
        list += Patch(styles.copyOf(), outs)
        // A rolling window (music with no song name): the oldest patch goes.
        while (list.size > maxPatches) list.removeAt(0)
        return true
    }

    /** Per-class mean without the most extreme 20% at each end (an outro or a jingle can't sway it). */
    private fun trimmed(values: List<FloatArray>): FloatArray? {
        if (values.isEmpty()) return null
        val n = values.first().size
        val cut = if (values.size >= 5) values.size / 5 else 0
        val col = FloatArray(values.size)
        return FloatArray(n) { j ->
            for (k in values.indices) col[k] = values[k].getOrElse(j) { 0f }
            col.sort()
            var sum = 0f; var c = 0
            for (k in cut until values.size - cut) { sum += col[k]; c++ }
            if (c == 0) 0f else sum / c
        }
    }

    fun addYamnet(scores: FloatArray) {
        val s = yamSum ?: FloatArray(scores.size).also { yamSum = it }
        if (s.size != scores.size) return
        for (i in scores.indices) s[i] += scores[i]
        yamCount++
        if (rolling) {
            recentYam.addLast(scores.copyOf())
            while (recentYam.size > ROLL_YAMNET) {
                val old = recentYam.removeFirst()
                for (i in old.indices) s[i] -= old[i]
                yamCount--
            }
        }
    }

    fun addTone(t: ToneResult, rawChroma: FloatArray?) {
        if (rawChroma != null) {
            for (i in 0 until 12) chromaSum[i] += rawChroma[i]
            if (rolling) {
                recentChroma.addLast(rawChroma.copyOf())
                while (recentChroma.size > ROLL_TONES) { val old = recentChroma.removeFirst(); for (i in 0 until 12) chromaSum[i] -= old[i] }
            }
        }
        tone = t
        if (t.bpm != null && t.bpmConfidence > 0.05f) {
            bpms += t.bpm to t.bpmConfidence
            if (rolling) while (bpms.size > ROLL_TONES) bpms.removeAt(0)
        }
    }


    /** Song-level chroma so far (for a steadier key). */
    fun chromaSoFar(): FloatArray = chromaSum.copyOf()

    private val avgCache = HashMap<String, FloatArray?>()
    private var avgFor = -1
    private fun avg(name: String): FloatArray? {
        if (avgFor != list.size) { avgCache.clear(); avgFor = list.size }
        return avgCache.getOrPut(name) { trimmed(list.mapNotNull { it.heads[name] }) }
    }
    private fun prob(name: String, cls: String): Float? {
        val h = heads[name] ?: return null
        val i = h.classes.indexOf(cls).takeIf { it >= 0 } ?: return null
        return avg(name)?.get(i)
    }
    private fun top(name: String, n: Int, min: Float): List<Scored> {
        val h = heads[name] ?: return emptyList()
        val a = avg(name) ?: return emptyList()
        return a.indices.sortedByDescending { a[it] }.take(n).filter { a[it] >= min }.map { Scored(h.classes[it], a[it]) }
    }

    fun summary(): MusicSummary {
        val st = trimmed(list.map { it.styles })?.let { a ->
            a.indices.sortedByDescending { a[it] }.take(5).filter { a[it] >= 0.05f && it < styleLabels.size }.map { Scored(styleLabels[it], a[it]) }
        } ?: emptyList()
        val yamAvg = yamSum?.let { s -> FloatArray(s.size) { s[it] / yamCount.coerceAtLeast(1) } }
        val instruments = top("mtg_jamendo_instrument", 8, 0.08f)
        val groups = InstrumentGroup.entries.associateWith { g ->
            val fromSong = instruments.filter { groupOf(it.label) == g }.maxOfOrNull { (it.score / 0.5f).coerceAtMost(1f) } ?: 0f
            val fromYam = if (yam != null && yamAvg != null) ((yam.max(yamAvg, yam.groups[g] ?: IntArray(0)) - SoundScene.FLOOR.getValue(g)) /
                (SoundScene.CEIL.getValue(g) - SoundScene.FLOOR.getValue(g))).coerceIn(0f, 1f) else 0f
            maxOf(fromSong, fromYam * 0.8f)
        }.filterValues { it > 0.15f }.mapKeys { it.key.name }
        val voice = prob("voice_instrumental", "voice")
        // Steadier tempo: confidence-weighted median of the estimates so far.
        val bpm = bpms.sortedBy { it.first }.let { list ->
            if (list.isEmpty()) null else {
                val total = list.sumOf { it.second.toDouble() }; var acc = 0.0
                list.first { acc += it.second; acc >= total / 2 }.first
            }
        }
        val bpmConf = if (bpms.isEmpty()) null else (bpms.map { it.second }.average().toFloat() *
            (1f - (bpms.count { b -> bpm != null && kotlin.math.abs(b.first - bpm) / bpm > 0.04f }.toFloat() / bpms.size))).coerceIn(0f, 1f)
        val key = ToneAnalyzer.keyFromChroma(chromaSum)
        val t = tone
        // Which kinds of each family the sound model heard (YAMNet's finer classes), strongest first.
        val kinds = if (yam != null && yamAvg != null) InstrumentGroup.entries.mapNotNull { g ->
            val ids = yam.groups[g] ?: return@mapNotNull null
            val floor = SoundScene.FLOOR.getValue(g)
            // Only what clearly stood out: above the family's floor, and near its strongest class
            // (playing techniques need more, since naming one is a stronger claim).
            val top = ids.filter { it < yamAvg.size }.maxOfOrNull { yamAvg[it] } ?: 0f
            val list = ids.filter { it < yamAvg.size }.filter { i ->
                val v = yamAvg[i]
                val tech = MusicGlossary.isTechnique(yam.name(i))
                v >= floor * (if (tech) 2f else 1f) && v >= top * (if (tech) 0.5f else 0.3f)
            }.sortedByDescending { yamAvg[it] }.take(4)
                .map { Scored(yam.name(it), round3(yamAvg[it])) }
            if (list.isEmpty()) null else g.name to list
        }.toMap() else emptyMap()
        val heard = bucketTime.sum()
        // Live levels differ a lot between families and recordings, so each family is measured against
        // its own loudest stretch: "playing" = at least a quarter of that (and not near silence).
        val peaks = bucketSums.mapValues { (_, sums) -> sums.indices.maxOfOrNull { i -> val t0 = bucketTime.getOrElse(i) { 0f }; if (t0 > 0f) sums[i] / t0 else 0f } ?: 0f }
        val share = if (heard >= 6f) bucketSums.mapNotNull { (g, sums) ->
            val peak = peaks[g] ?: 0f
            if (peak < MIN_PEAK) return@mapNotNull null
            var on = 0f
            for (i in sums.indices) { val t0 = bucketTime.getOrElse(i) { 0f }; if (t0 > 0f && sums[i] / t0 >= maxOf(MIN_PEAK * 0.75f, peak * 0.25f)) on += t0 }
            round3((on / heard).coerceIn(0f, 1f)).takeIf { it >= 0.02f }?.let { g.name to it }
        }.toMap() else emptyMap()
        // At most 48 bars: long stretches merge neighbouring buckets (each bar then covers more seconds).
        var merge = 1
        while (bucketTime.size / merge > 48) merge *= 2
        val timeline = bucketSums.mapNotNull { (g, sums) ->
            val peak = peaks[g] ?: 0f
            if (peak < MIN_PEAK) return@mapNotNull null
            val n = (bucketTime.size + merge - 1) / merge
            val digits = (0 until n).joinToString("") { j ->
                var sum = 0f; var t0 = 0f
                for (i in j * merge until minOf((j + 1) * merge, bucketTime.size)) { sum += sums.getOrElse(i) { 0f }; t0 += bucketTime[i] }
                if (t0 <= 0f) "0" else ((sum / t0) / peak * 9f).toInt().coerceIn(0, 9).toString()
            }
            g.name to digits
        }.toMap()
        val blocks = chordBlocks.toIntArray()
        val mainChords = ChordFinder.main(blocks)
        return MusicSummary(
            seconds = (patches * 2.05f).toInt(),
            styles = st,
            genres = top("mtg_jamendo_genre", 5, 0.08f),
            instruments = instruments,
            groups = groups,
            themes = top("mtg_jamendo_moodtheme", 4, 0.06f),
            feel = FEEL.mapNotNull { w -> prob("mtg_jamendo_moodtheme", w)?.let { w to round3(it) } }.toMap(),
            happy = prob("mood_happy", "happy"), sad = prob("mood_sad", "sad"), relaxed = prob("mood_relaxed", "relaxed"),
            aggressive = prob("mood_aggressive", "aggressive"), party = prob("mood_party", "party"),
            danceable = prob("danceability", "danceable"), acoustic = prob("mood_acoustic", "acoustic"),
            electronic = prob("mood_electronic", "electronic"), voice = voice,
            female = prob("gender", "female"), bright = prob("timbre", "bright"),
            middleEastern = if (yam != null && yamAvg != null) yam.max(yamAvg, yam.middleEastern) else null,
            keyTonic = key?.tonic, keyMinor = key?.minor, keyConfidence = key?.confidence,
            bpm = bpm, bpmConfidence = bpmConf,
            loudnessDb = t?.loudnessDb, punch = t?.punch,
            chroma = chromaSum.let { c -> val m = c.max(); if (m > 0) c.map { it / m } else emptyList() },
            kinds = kinds, share = share, timeline = timeline, timelineStep = (BUCKET_S * merge).toInt(),
            chords = mainChords.map { it.first }, chordShares = mainChords.map { it.second },
            progression = ChordFinder.progression(blocks),
            heard = heard.toInt(),
        )
    }

    private fun round3(v: Float) = kotlin.math.round(v * 1000f) / 1000f

    companion object {
        private val FEEL = listOf("romantic", "love", "melancholic", "sad", "calm", "relaxing", "meditative", "soft", "dark", "children")
        private const val ROLL_YAMNET = 24
        private const val ROLL_TONES = 6
        private const val BUCKET_S = 5f
        private const val ROLL_BUCKETS = 12
        private const val ROLL_CHORDS = 120
        private const val MAX_CHORDS = 1200
        /** Below this live level at its loudest, a family isn't really in the song. */
        const val MIN_PEAK = 0.05f
        /** MTG-Jamendo instrument tag → family. */
        fun groupOf(tag: String): InstrumentGroup? = when (tag) {
            "voice" -> InstrumentGroup.VOCALS
            "acousticguitar", "classicalguitar", "electricguitar", "guitar" -> InstrumentGroup.GUITAR
            "bass", "acousticbassguitar", "doublebass" -> InstrumentGroup.BASS
            "drums", "drummachine", "beat" -> InstrumentGroup.DRUMS
            "percussion", "bongo", "bell" -> InstrumentGroup.PERCUSSION
            "piano", "electricpiano", "keyboard", "organ", "pipeorgan", "rhodes" -> InstrumentGroup.KEYS
            "synthesizer", "pad", "sampler", "computer" -> InstrumentGroup.SYNTH
            "strings", "violin", "viola", "cello", "orchestra", "harp" -> InstrumentGroup.STRINGS
            "brass", "trumpet", "trombone", "horn" -> InstrumentGroup.BRASS
            "flute", "saxophone", "clarinet", "oboe" -> InstrumentGroup.WOODWINDS
            "accordion", "harmonica" -> InstrumentGroup.FOLK
            else -> null
        }
    }
}
