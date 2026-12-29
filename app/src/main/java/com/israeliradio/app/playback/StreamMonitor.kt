package com.israeliradio.app.playback

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.util.concurrent.atomic.AtomicLong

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

        fun announcedKbps(h: Map<String, String>): Int? = ServerSays.announcedKbps(h)
        fun announcedInt(h: Map<String, String>, key: String): Int? = ServerSays.announcedInt(h, key)
        fun serverName(h: Map<String, String>): String? = ServerSays.serverName(h)
    }
}
