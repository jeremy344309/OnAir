package com.israeliradio.app.tv

/** A sound or subtitle track the channel offers. */
data class TvTrack(
    val id: String, val language: String?, val label: String?, val selected: Boolean,
    /** Sound only: more than two channels (true), stereo (false); null: subtitles. */
    val surround: Boolean? = null,
    /** What it is remembered by ([SoundVersion.key]). */
    val key: String? = null,
)

/** What the TV screens show about the channel being watched. */
data class TvState(
    val channel: TvChannel? = null,
    /** Which of the channel's links plays. */
    val source: Int = 0,
    val wantsToPlay: Boolean = false,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    /** A picture has been shown since the channel was opened. */
    val picture: Boolean = false,
    val soundOnly: Boolean = false,
    /** What is being tried to get the picture back; null while all is well. */
    val step: Step? = null,
    /** Picture heights to choose from, best first. */
    val heights: List<Int> = emptyList(),
    /** The height chosen by hand; null = automatic. */
    val chosenHeight: Int? = null,
    val audio: List<TvTrack> = emptyList(),
    val subtitles: List<TvTrack> = emptyList(),
    val size: PictureSize = PictureSize.FIT,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    /** The links that had their turn since you opened the channel. */
    val tried: Set<Int> = emptySet(),
    /** The channel is a web page: what its player says. Null: an ordinary broadcast. */
    val web: com.israeliradio.app.web.WebShow? = null,
) {
    /** Nothing more is tried by itself: nothing helped, or the channel refused. */
    val gaveUp: Boolean get() = step == Step.GIVE_UP || refused
    val refused: Boolean get() = step == Step.REFUSED
    /** The link to offer when this one refused or failed: the next one after it, if there is another. */
    val otherLink: Int? get() = channel?.sources?.size?.let { n -> if (n < 2) null else fallbackOrder(channel.sources, source).drop(1).let { l -> l.firstOrNull { it !in tried } ?: ((source + 1) % n) } }
}

/** Live technical details of the channel; null means the channel doesn't report it. */
data class TvStreamInfo(
    val width: Int? = null, val height: Int? = null,
    val fps: Float? = null,
    val videoFormat: String? = null,
    /** true = a special chip, false = the main processor. */
    val hardware: Boolean? = null,
    /** "SDR", "HDR10", "HLG", "Dolby Vision". */
    val colors: String? = null,
    val versions: Int = 0, val chosenHeight: Int? = null,
    val audioFormat: String? = null, val audioChannels: Int? = null, val sampleRate: Int? = null, val audioLanguage: String? = null,
    val bitrate: Long? = null,
    val connection: Long? = null,
    val bufferSec: Int? = null, val behindSec: Int? = null,
    val skipped: Int? = null, val pauses: Int = 0,
    val source: Int = 1, val sources: Int = 1, val host: String? = null,
    val health: Health = Health.STEADY, val reason: Reason? = null,
    /** The picture comes from a web page: most of the rest isn't known then. */
    val web: Boolean = false,
) {
    /** STOPPED: nothing is loading, so nothing else here is live. */
    enum class Health { STEADY, CATCHING_UP, WEAK, STOPPED }
    enum class Reason { GAVE_UP, REFUSED, PAUSED, LOADING, REJOINING, OTHER_LINK, SMALLER, NO_INTERNET, LOW_BUFFER, SLOW_CONNECTION, OFTEN_PAUSED }
}
