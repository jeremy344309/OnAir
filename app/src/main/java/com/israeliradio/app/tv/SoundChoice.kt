package com.israeliradio.app.tv

/** One version of a channel's sound, as the playlist describes it. Unknown numbers are null. */
data class SoundVersion(
    /** "group:track", as the player numbers them. */
    val id: String,
    val language: String?, val name: String?, val roles: Int = 0,
    val codec: String? = null, val bitrate: Int? = null, val channels: Int? = null, val rate: Int? = null,
    val default: Boolean = false,
    /** The playlist's group of sounds; each picture version names the one it belongs with. */
    val group: String? = null,
    /** The player's own mark of this version, to know it again when one of its pieces fails. */
    val mark: String? = null,
) {
    /** Dolby sound without a stated count is surround: that is what it is made for. */
    val surround: Boolean get() = (channels ?: if (isDolby(codec)) 6 else 2) > 2
    /** How a version picked by hand is found again after the channel is opened anew. */
    val key: String get() = listOf(SoundChoice.lang(this).orEmpty(), name.orEmpty().lowercase(), if (surround) "surround" else "stereo").joinToString("|")
    private fun isDolby(c: String?) = c != null && (c.startsWith("ac-3") || c.startsWith("ec-3") || c.startsWith("ac3") || c.startsWith("eac3"))
}

/**
 * Which version of the sound to play when a channel offers the same one several times. The player by
 * itself takes the first one when the playlist gives no bitrates, and that can be the poorest.
 * Decided from what the playlist says alone: nothing is loaded for it.
 */
object SoundChoice {
    enum class Why { ONLY_ONE, CHANNELS, BITRATE, BEST_PICTURE, CODEC, SAME }

    internal fun lang(v: SoundVersion) = v.language?.lowercase()?.substringBefore('-')?.takeIf { it != "und" }
    private val SPOKEN_OVER = Regex("comment|descri|פרשנות|תיאור", RegexOption.IGNORE_CASE)
    private fun spokenOver(v: SoundVersion) = v.name?.let { SPOKEN_OVER.containsMatchIn(it) } == true

    /** The versions that carry the same sound as [playing]: same language and kind, and not a different track of the same group. */
    fun sameSound(all: List<SoundVersion>, playing: SoundVersion): List<SoundVersion> {
        // (A commentary alone in a group of its own isn't another copy of the main sound.)
        val alike = all.filter { lang(it) == lang(playing) && it.roles == playing.roles && spokenOver(it) == spokenOver(playing) }
        val perGroup = alike.groupBy { it.group }
        return alike.filter { v -> v.id == playing.id || v.name.equals(playing.name, true) || v.group != playing.group && perGroup.getValue(v.group).size == 1 }
    }

    /**
     * The best of [same]: stereo, or as many channels as the output itself says it takes; then the
     * higher bitrate, where the channel states one; then the group that belongs to the best picture;
     * then the fuller kind of AAC.
     * @param outputChannels how many channels the speakers or the TV take
     */
    fun best(same: List<SoundVersion>, bestPictureGroup: String?, outputChannels: Int): Pair<SoundVersion, Why>? {
        if (same.isEmpty()) return null
        if (same.size == 1) return same[0] to Why.ONLY_ONE
        // More channels than the output has are mixed down: the plain stereo version sounds better there.
        fun fit(v: SoundVersion) = (v.channels ?: if (v.surround) 6 else 2).let { if (it <= maxOf(2, outputChannels)) it else -it }
        val steps: List<Pair<Why, (SoundVersion) -> Int>> = listOfNotNull(
            Why.CHANNELS to { v: SoundVersion -> fit(v) },
            if (same.all { it.bitrate != null }) Why.BITRATE to { v: SoundVersion -> v.bitrate!! } else null,
            Why.BEST_PICTURE to { v: SoundVersion -> if (bestPictureGroup != null && v.group == bestPictureGroup) 1 else 0 },
            Why.CODEC to { v: SoundVersion -> codecRank(v.codec) },
        )
        var left = same
        for ((why, f) in steps) {
            val top = left.maxOf(f); val next = left.filter { f(it) == top }
            if (next.size == 1) return next[0] to why
            left = next
        }
        return left[0] to Why.SAME
    }

    /** The version picked by hand some other time ([key]), or the nearest to it: same language, stereo or surround as then. */
    fun byHand(all: List<SoundVersion>, key: String): List<SoundVersion> {
        all.filter { it.key == key }.ifEmpty { null }?.let { return it }
        val (lang, _, kind) = key.split('|').let { Triple(it.first(), it.getOrNull(1), it.last()) }
        return all.filter { SoundChoice.lang(it).orEmpty() == lang && it.key.endsWith("|$kind") && !spokenOver(it) }
    }

    /** HE-AAC is made for low bitrates; plain AAC next to it is the fuller one. */
    private fun codecRank(c: String?): Int = when { c == null -> 1; c.startsWith("mp4a.40.29") -> 0; c.startsWith("mp4a.40.5") -> 1; else -> 2 }
}
