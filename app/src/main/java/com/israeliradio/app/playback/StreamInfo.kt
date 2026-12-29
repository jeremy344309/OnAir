package com.israeliradio.app.playback

/** Live technical details of what is playing, shown in the station info sheet. */
data class StreamInfo(
    val stationId: String,
    /** e.g. "MP3", "AAC", "HE-AAC". */
    val format: String? = null,
    /** What the station says it sends. */
    val kbps: Int? = null,
    /** What actually arrived over the last minute. */
    val measuredKbps: Int? = null,
    val sampleRateHz: Int? = null,
    val channels: Int? = null,
    /** Measured difference between left and right (dB); very low means mono content in a stereo stream. */
    val stereoSideDb: Double? = null,
    /** "HLS" (small files every few seconds) or "Continuous" (one long download, Icecast/SHOUTcast). */
    val streamType: String? = null,
    /** Streaming software, e.g. "Icecast", "Nimble Streamer", "Triton Digital". */
    val server: String? = null,
    val host: String? = null,
    /** 1-based position of the link in use among the station's links. */
    val linkNumber: Int = 1,
    val linkCount: Int = 1,
    val savingData: Boolean = false,
    val bufferSeconds: Int? = null,
    val playingSinceMs: Long? = null,
    val dropouts: Int = 0,
    val reconnects: Int = 0,
    val bytes: Long = 0,
    /** Names/descriptions the stream itself announces. */
    val streamName: String? = null,
    val streamGenre: String? = null,
    val streamDescription: String? = null,
) {
    /** Short label for lists and the player: "AAC · 64 kbps". */
    val summary: String?
        get() = listOfNotNull(format, (kbps ?: measuredKbps)?.let { "$it kbps" }).joinToString(" · ").ifBlank { null }

    /** Expected data use per hour of listening, in MB. */
    val mbPerHour: Int?
        get() = (kbps ?: measuredKbps)?.let { (it * 3600L / 8 / 1000).toInt() }
}
