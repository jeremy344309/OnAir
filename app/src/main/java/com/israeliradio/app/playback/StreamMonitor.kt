package com.israeliradio.app.playback

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.util.concurrent.atomic.AtomicLong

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

/**
 * Watches the network transfers of the player: response headers (bitrate, format and name the
 * server announces), which server is used, and how much data arrives.
 */
class StreamMonitor : TransferListener {
    @Volatile var headers: Map<String, String> = emptyMap()
        private set
    @Volatile var host: String? = null
        private set
    @Volatile var hls = false
        private set
    @Volatile var audioFormat: Format? = null
    private val total = AtomicLong()
    private val lock = Any()
    /** Bytes per second, newest last: (second, bytes). */
    private val perSecond = ArrayDeque<Pair<Long, Long>>()
    @Volatile private var sessionStart = System.currentTimeMillis()

    val bytes: Long get() = total.get()

    fun reset() {
        headers = emptyMap(); host = null; hls = false; audioFormat = null
        total.set(0)
        synchronized(lock) { perSecond.clear() }
        sessionStart = System.currentTimeMillis()
    }

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}

    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        if (!isNetwork) return
        host = dataSpec.uri.host
        val path = dataSpec.uri.path.orEmpty().lowercase()
        if (path.endsWith(".m3u8") || path.endsWith(".ts") || path.endsWith(".aac") && hls || path.endsWith(".m4s")) hls = true
        val h = runCatching { source.responseHeaders }.getOrNull().orEmpty()
            .mapNotNull { (k, v) -> k?.lowercase()?.let { it to v.joinToString(", ") } }.toMap()
        // Keep the headers of the audio connection, not of a playlist file.
        if (h.isNotEmpty() && !path.endsWith(".m3u8") && !path.endsWith(".pls") && !path.endsWith(".m3u")) headers = h
    }

    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
        if (!isNetwork) return
        total.addAndGet(bytesTransferred.toLong())
        val sec = System.currentTimeMillis() / 1000
        synchronized(lock) {
            val last = perSecond.lastOrNull()
            if (last != null && last.first == sec) perSecond[perSecond.lastIndex] = sec to last.second + bytesTransferred
            else perSecond.addLast(sec to bytesTransferred.toLong())
            while (perSecond.isNotEmpty() && sec - perSecond.first().first > 90) perSecond.removeFirst()
        }
    }

    /** Playing again after a pause: the quiet time in between is no measure of the stream. */
    fun resumed() { synchronized(lock) { perSecond.clear() }; sessionStart = System.currentTimeMillis() }

    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}

    /**
     * Data rate over the last minute. Skips the first 15 s of a connection, when servers send a
     * burst to fill the buffer. Null until there are at least 20 s to measure.
     */
    fun measuredKbps(): Int? {
        val now = System.currentTimeMillis() / 1000
        val from = maxOf(now - 60, sessionStart / 1000 + 15)
        val span = now - from
        if (span < 20) return null
        val sum = synchronized(lock) { perSecond.filter { it.first in from until now }.sumOf { it.second } }
        if (sum <= 0) return null
        return (sum * 8 / span / 1000).toInt()
    }

    companion object {
        /** "MP3", "AAC", "HE-AAC" … from the decoder format and the server's content type. */
        fun formatName(format: Format?, contentType: String?): String? {
            val ct = contentType?.lowercase().orEmpty()
            val codecs = format?.codecs.orEmpty()
            return when {
                ct.contains("aacp") || codecs.startsWith("mp4a.40.5") -> "HE-AAC"
                codecs.startsWith("mp4a.40.29") -> "HE-AAC v2"
                format?.sampleMimeType == MimeTypes.AUDIO_MPEG || ct.contains("mpeg") || ct.contains("mp3") -> "MP3"
                format?.sampleMimeType == MimeTypes.AUDIO_AAC || ct.contains("aac") -> "AAC"
                format?.sampleMimeType == MimeTypes.AUDIO_OPUS || ct.contains("opus") -> "Opus"
                format?.sampleMimeType == MimeTypes.AUDIO_VORBIS || ct.contains("ogg") -> "Ogg Vorbis"
                format?.sampleMimeType == MimeTypes.AUDIO_FLAC || ct.contains("flac") -> "FLAC"
                else -> format?.sampleMimeType?.substringAfter('/')?.uppercase()
            }
        }

        /** Bitrate the server announces: "icy-br: 128", "128Kbps", "ice-audio-info: ice-bitrate=64;…". */
        fun announcedKbps(h: Map<String, String>): Int? {
            h["icy-br"]?.let { Regex("\\d+").find(it)?.value?.toIntOrNull() }?.takeIf { it in 8..1500 }?.let { return it }
            val info = h["ice-audio-info"] ?: h["icy-audio-info"] ?: return null
            return Regex("(?:ice-)?bitrate=(\\d+)").find(info)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 8..1500 }
        }

        fun announcedInt(h: Map<String, String>, key: String): Int? {
            val info = h["ice-audio-info"] ?: h["icy-audio-info"] ?: return null
            return Regex("(?:ice-)?$key=(\\d+)").find(info)?.groupValues?.get(1)?.toIntOrNull()
        }

        /** Friendly name of the streaming software. */
        fun serverName(h: Map<String, String>): String? {
            val s = h["server"]?.lowercase() ?: return if (h.keys.any { it.startsWith("icy-") }) "Icecast/SHOUTcast" else null
            return when {
                "icecast" in s -> "Icecast"
                "shoutcast" in s -> "SHOUTcast"
                "nimble" in s -> "Nimble Streamer"
                "mediagateway" in s -> "Triton Digital"
                "wowza" in s -> "Wowza"
                "nginx" in s -> "nginx"
                "apache" in s -> "Apache"
                "cloudflare" in s -> "Cloudflare"
                else -> h["server"]?.substringBefore('/')?.take(24)
            }
        }
    }
}
