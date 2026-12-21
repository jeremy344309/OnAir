package com.israeliradio.app.analysis

import kotlin.math.exp
import kotlin.math.max

/** Instrument families shown as icons. */
enum class InstrumentGroup { VOCALS, GUITAR, BASS, DRUMS, PERCUSSION, KEYS, SYNTH, STRINGS, BRASS, WOODWINDS, FOLK }

/** What the sound is right now. */
enum class SoundKind { UNKNOWN, MUSIC, TALK, TALK_OVER_MUSIC, QUIET }

/** Maps the YAMNet sound classes (AudioSet names) to the app's instrument families and genres. */
class YamnetLabels(private val labels: List<String>) {
    private fun idx(vararg names: String): IntArray = names.mapNotNull { n -> labels.indexOf(n).takeIf { it >= 0 } }.toIntArray()
    val music = idx("Music")
    val speech = idx("Speech", "Conversation", "Narration, monologue", "Child speech, kid speaking", "Speech synthesizer")
    val silence = idx("Silence")
    val groups: Map<InstrumentGroup, IntArray> = mapOf(
        InstrumentGroup.VOCALS to idx("Singing", "Choir", "Yodeling", "Chant", "Child singing", "Synthetic singing", "Rapping", "Humming", "Vocal music", "A capella"),
        InstrumentGroup.GUITAR to idx("Guitar", "Electric guitar", "Acoustic guitar", "Steel guitar, slide guitar", "Tapping (guitar technique)", "Strum"),
        InstrumentGroup.BASS to idx("Bass guitar", "Double bass"),
        InstrumentGroup.DRUMS to idx("Drum kit", "Drum machine", "Drum", "Snare drum", "Rimshot", "Drum roll", "Bass drum", "Cymbal", "Hi-hat"),
        InstrumentGroup.PERCUSSION to idx("Percussion", "Timpani", "Tabla", "Wood block", "Tambourine", "Rattle (instrument)", "Maraca", "Gong", "Tubular bells", "Mallet percussion", "Marimba, xylophone", "Glockenspiel", "Vibraphone", "Steelpan"),
        InstrumentGroup.KEYS to idx("Keyboard (musical)", "Piano", "Electric piano", "Organ", "Electronic organ", "Hammond organ", "Harpsichord"),
        InstrumentGroup.SYNTH to idx("Synthesizer", "Sampler", "Theremin", "Scratching (performance technique)"),
        InstrumentGroup.STRINGS to idx("Orchestra", "Bowed string instrument", "String section", "Violin, fiddle", "Pizzicato", "Cello", "Harp"),
        InstrumentGroup.BRASS to idx("Brass instrument", "French horn", "Trumpet", "Trombone"),
        InstrumentGroup.WOODWINDS to idx("Wind instrument, woodwind instrument", "Flute", "Saxophone", "Clarinet"),
        InstrumentGroup.FOLK to idx("Plucked string instrument", "Banjo", "Sitar", "Mandolin", "Zither", "Ukulele", "Accordion", "Harmonica", "Bagpipes", "Didgeridoo", "Shofar"),
    )
    val middleEastern = idx("Middle Eastern music")
    /** The AudioSet name of class [i] ("Electric guitar"). */
    fun name(i: Int): String = labels.getOrElse(i) { "" }
    /** YAMNet genre classes that can stand in for a style before the music model has enough audio. */
    val genres: Map<String, IntArray> = listOf(
        "Pop music", "Hip hop music", "Rock music", "Heavy metal", "Punk rock", "Rhythm and blues", "Soul music", "Reggae",
        "Country", "Funk", "Folk music", "Middle Eastern music", "Jazz", "Disco", "Classical music", "Opera", "Electronic music",
        "House music", "Techno", "Electronic dance music", "Ambient music", "Trance music", "Music of Latin America", "Flamenco",
        "Blues", "Music for children", "Gospel music", "Music of Africa", "Music of Asia", "Ska", "Christmas music",
    ).associateWith { idx(it) }.filterValues { it.isNotEmpty() }
    val valid: Boolean = music.isNotEmpty() && speech.isNotEmpty()

    fun max(scores: FloatArray, ids: IntArray): Float { var m = 0f; for (i in ids) if (i < scores.size && scores[i] > m) m = scores[i]; return m }
}

/**
 * Smooths YAMNet's once-a-second scores into steady levels for the instrument icons.
 * YAMNet's scores aren't calibrated probabilities, so each family is scaled between a floor and a
 * ceiling found on test music, then eased so icons don't flicker.
 */
class SoundScene(private val labels: YamnetLabels) {
    private val level = HashMap<InstrumentGroup, Float>()
    var musicScore = 0f; private set
    var speechScore = 0f; private set
    var middleEastern = 0f; private set
    var kind = SoundKind.UNKNOWN; private set
    private var lastMs = 0L
    private var singing = 0f
    private var pending = SoundKind.UNKNOWN
    private var pendingCount = 0

    companion object {
        // Fitted to the music check (186 clips): YAMNet gives instrument labels small scores next to
        // "Music". Each floor sits near the score of songs *without* that instrument (their top 10%),
        // so a family lights up only when it stands out; levels use a log scale up to the ceiling.
        val FLOOR = mapOf(
            InstrumentGroup.VOCALS to 0.010f, InstrumentGroup.GUITAR to 0.004f, InstrumentGroup.BASS to 0.014f,
            InstrumentGroup.DRUMS to 0.006f, InstrumentGroup.KEYS to 0.014f, InstrumentGroup.SYNTH to 0.007f,
            InstrumentGroup.STRINGS to 0.004f, InstrumentGroup.BRASS to 0.0025f, InstrumentGroup.WOODWINDS to 0.0025f,
        ).withDefault { 0.005f }
        val CEIL = mapOf(
            InstrumentGroup.VOCALS to 0.10f, InstrumentGroup.BASS to 0.10f, InstrumentGroup.KEYS to 0.10f,
            InstrumentGroup.BRASS to 0.04f, InstrumentGroup.WOODWINDS to 0.04f,
        ).withDefault { 0.06f }

        /** 0..1 on a log scale between the family's floor and ceiling. */
        fun scale(raw: Float, floor: Float, ceil: Float): Float {
            if (!(raw > floor)) return 0f
            return (kotlin.math.ln(raw / floor) / kotlin.math.ln(ceil / floor)).coerceIn(0f, 1f)
        }
        /** Seconds for the icons to settle. */
        const val EASE_S = 3.0
    }

    fun reset() {
        level.clear(); musicScore = 0f; speechScore = 0f; middleEastern = 0f; kind = SoundKind.UNKNOWN; lastMs = 0L
        singing = 0f; pending = SoundKind.UNKNOWN; pendingCount = 0
    }

    fun update(scores: FloatArray, nowMs: Long, rms: Float) {
        val dt = if (lastMs == 0L) 10.0 else ((nowMs - lastMs) / 1000.0).coerceIn(0.05, 10.0)
        lastMs = nowMs
        val a = (1 - exp(-dt / EASE_S)).toFloat()
        val m = labels.max(scores, labels.music); val s = labels.max(scores, labels.speech)
        musicScore += (m - musicScore) * a; speechScore += (s - speechScore) * a
        middleEastern += (labels.max(scores, labels.middleEastern) - middleEastern) * a
        for ((g, ids) in labels.groups) {
            val raw = labels.max(scores, ids)
            val v = scale(raw, FLOOR.getValue(g), CEIL.getValue(g))
            val cur = level[g] ?: 0f
            // Rise faster than fall.
            level[g] = cur + (v - cur) * (if (v > cur) max(a, 0.5f) else a)
        }
        singing += (labels.max(scores, labels.groups[InstrumentGroup.VOCALS] ?: IntArray(0)) - singing) * a
        // Changes only when the same answer comes twice in a row (no flicker between music and talk).
        val k = classify(musicScore, speechScore, rms, singing)
        if (k == kind) { pending = kind; pendingCount = 0 } else if (kind == SoundKind.UNKNOWN || k == pending && ++pendingCount >= 1) { kind = k; pendingCount = 0 } else { pending = k; pendingCount = 0 }
    }

    fun levels(): Map<InstrumentGroup, Float> = InstrumentGroup.entries.associateWith { if (kind == SoundKind.TALK || kind == SoundKind.QUIET) 0f else (level[it] ?: 0f) }

    fun classify(music: Float, speech: Float, rms: Float, singing: Float = 0f): SoundKind = when {
        rms < 0.003f -> SoundKind.QUIET
        // Sung or rapped words over music are music, not talk.
        music >= 0.2f && singing >= 0.08f && singing * 2.5f >= speech -> SoundKind.MUSIC
        music >= 0.35f && speech < 0.3f -> SoundKind.MUSIC
        speech >= 0.4f && music < 0.2f -> SoundKind.TALK
        speech >= 0.3f && music >= 0.2f -> SoundKind.TALK_OVER_MUSIC
        music >= 0.2f -> SoundKind.MUSIC
        speech >= 0.25f -> SoundKind.TALK
        else -> SoundKind.UNKNOWN
    }
}
