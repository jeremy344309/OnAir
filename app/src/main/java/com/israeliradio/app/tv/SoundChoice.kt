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
    /** What the pieces really weigh, when they were measured (bits a second). */
    val measured: Int? = null,
)

/**
 * Which version of the sound to play when a channel offers the same one several times. The player by
 * itself takes the first one when the playlist gives no bitrates, and that can be the poorest.
 */
object SoundChoice {
    enum class Why { ONLY_ONE, CHANNELS, BITRATE, MEASURED, BEST_PICTURE, CODEC, SAME }

    /** The versions that carry the same sound as [playing]: same language and kind, and not a different track of the same group. */
    fun sameSound(all: List<SoundVersion>, playing: SoundVersion): List<SoundVersion> {
        fun lang(v: SoundVersion) = v.language?.lowercase()?.substringBefore('-')?.takeIf { it != "und" }
        val alike = all.filter { lang(it) == lang(playing) && it.roles == playing.roles }
        val perGroup = alike.groupBy { it.group }
        return alike.filter { v -> v.id == playing.id || v.name.equals(playing.name, true) || v.group != playing.group && perGroup.getValue(v.group).size == 1 }
    }

    /**
     * The best of [same]: more channels, as far as the output can play them; then the higher bitrate;
     * then the group that belongs to the best picture; then the fuller kind of AAC.
     * @param outputChannels how many channels the speakers or the TV take
     */
    fun best(same: List<SoundVersion>, bestPictureGroup: String?, outputChannels: Int): Pair<SoundVersion, Why>? {
        if (same.isEmpty()) return null
        if (same.size == 1) return same[0] to Why.ONLY_ONE
        // More channels than the output has are mixed down: the plain stereo version sounds better there.
        fun fit(v: SoundVersion) = (v.channels ?: 2).let { if (it <= maxOf(2, outputChannels)) it else -it }
        val stated = same.all { it.bitrate != null }; val weighed = same.all { it.measured != null }
        val steps: List<Pair<Why, (SoundVersion) -> Int>> = listOfNotNull(
            Why.CHANNELS to { v: SoundVersion -> fit(v) },
            if (weighed) Why.MEASURED to { v: SoundVersion -> v.measured!! / 8_000 } else null,
            if (stated) Why.BITRATE to { v: SoundVersion -> v.bitrate!! } else null,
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

    /** Nothing in the playlist tells these versions' quality apart: worth weighing a piece of each. */
    fun unsure(same: List<SoundVersion>): Boolean = same.size > 1 && same.any { it.bitrate == null } && same.any { it.measured == null } && same.map { it.channels ?: 2 }.distinct().size == 1

    /** HE-AAC is made for low bitrates; plain AAC next to it is the fuller one. */
    private fun codecRank(c: String?): Int = when { c == null -> 1; c.startsWith("mp4a.40.29") -> 0; c.startsWith("mp4a.40.5") -> 1; else -> 2 }
}
