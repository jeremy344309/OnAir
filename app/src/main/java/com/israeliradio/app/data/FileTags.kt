package com.israeliradio.app.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.io.File
import java.security.MessageDigest

/** What a music file says about itself (its tags), and its cover picture if it has one. */
data class FileTags(val artist: String?, val title: String?, val album: String?, val year: Int?, val genre: String?, val cover: File?) {
    /** Artist and title are both there (enough to look the song up). */
    val named: Boolean get() = !artist.isNullOrBlank() && !title.isNullOrBlank()

    companion object {
        /** Reads the tags of [uri] (a file of yours). Null if the file can't be read. Call off the main thread. */
        fun read(ctx: Context, uri: String): FileTags? = runCatching {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(ctx, Uri.parse(uri))
                fun get(k: Int) = r.extractMetadata(k)?.trim()?.takeIf { it.isNotEmpty() && !it.equals("unknown", true) && it != "<unknown>" }
                val artist = get(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: get(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                val cover = r.embeddedPicture?.takeIf { it.size in 1..4_000_000 }?.let { bytes ->
                    // Their own folder: the web-picture cache trims itself, these are rewritten whenever missing.
                    val dir = File(ctx.cacheDir, "filecovers").apply { mkdirs() }
                    File(dir, "tag_" + sha1(bytes) + ".img").also { f ->
                        if (!f.exists() || f.length() != bytes.size.toLong()) {
                            val tmp = File(dir, f.name + "." + Thread.currentThread().id + ".tmp")
                            tmp.writeBytes(bytes)
                            if (!tmp.renameTo(f)) tmp.delete()
                        }
                    }.takeIf { it.exists() }
                }
                FileTags(
                    artist = artist,
                    title = get(MediaMetadataRetriever.METADATA_KEY_TITLE),
                    album = get(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                    year = get(MediaMetadataRetriever.METADATA_KEY_YEAR)?.take(4)?.toIntOrNull()
                        ?: get(MediaMetadataRetriever.METADATA_KEY_DATE)?.take(4)?.toIntOrNull(),
                    genre = get(MediaMetadataRetriever.METADATA_KEY_GENRE)?.takeIf { !it.matches(Regex("\\(?\\d+\\)?")) },
                    cover = cover,
                )
            } finally { runCatching { r.release() } }
        }.getOrNull()

        /**
         * The file's sound quality for the player: "FLAC · 44.1 kHz · 16-bit · 1,020 kbps" or "MP3 · 320 kbps · stereo".
         * Null if nothing could be read. Call off the main thread.
         */
        fun quality(ctx: Context, uri: String): String? = runCatching {
            var mime: String? = null; var kbps: Int? = null; var rate: Int? = null; var bits: Int? = null; var channels: Int? = null
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(ctx, Uri.parse(uri))
                mime = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
                kbps = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()?.let { (it + 500) / 1000 }
                if (android.os.Build.VERSION.SDK_INT >= 31) {
                    rate = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull()
                    bits = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.toIntOrNull()
                }
            } finally { runCatching { r.release() } }
            // The audio track itself: sample rate and channels (and the codec when the container hid it).
            runCatching {
                val ex = android.media.MediaExtractor()
                try {
                    ex.setDataSource(ctx, Uri.parse(uri), null)
                    val f = (0 until ex.trackCount).map { ex.getTrackFormat(it) }.firstOrNull { it.getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                    if (f != null) {
                        if (rate == null && f.containsKey(android.media.MediaFormat.KEY_SAMPLE_RATE)) rate = f.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)
                        if (f.containsKey(android.media.MediaFormat.KEY_CHANNEL_COUNT)) channels = f.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT)
                        // The codec beats the container ("audio/mp4" can hold AAC or ALAC).
                        f.getString(android.media.MediaFormat.KEY_MIME)?.let { m -> mime = m }
                    }
                } finally { ex.release() }
            }
            qualityLabel(mime, kbps, rate, bits, channels)
        }.getOrNull()

        fun qualityLabel(mime: String?, kbps: Int?, rate: Int?, bits: Int?, channels: Int?): String? {
            val format = when (mime?.lowercase()) {
                null -> null
                "audio/flac", "audio/x-flac" -> "FLAC"
                "audio/mpeg", "audio/mp3" -> "MP3"
                "audio/mp4", "audio/mp4a-latm", "audio/aac", "audio/x-m4a", "audio/m4a" -> "AAC"
                "audio/ogg", "audio/vorbis", "application/ogg" -> "Ogg Vorbis"
                "audio/opus" -> "Opus"
                "audio/wav", "audio/x-wav", "audio/raw" -> "WAV"
                "audio/alac" -> "ALAC"
                "audio/amr", "audio/3gpp" -> "AMR"
                else -> mime.substringAfter('/').uppercase().takeIf { it.length <= 8 }
            }
            val lossless = format in setOf("FLAC", "WAV", "ALAC")
            val parts = listOfNotNull(
                format,
                rate?.takeIf { it > 0 }?.let { r -> if (r % 1000 == 0) "${r / 1000} kHz" else String.format(java.util.Locale.US, "%.1f kHz", r / 1000f) },
                bits?.takeIf { lossless && it > 0 }?.let { "$it-bit" },
                kbps?.takeIf { it in 8..20_000 }?.let { String.format(java.util.Locale.US, "%,d kbps", it) },
                when (channels) { 1 -> "mono"; 2 -> "stereo"; null, 0 -> null; else -> "$channels ch" },
            )
            return parts.takeIf { it.size >= 2 }?.joinToString(" · ")
        }

        /** "Artist - Title" from a file name, when it is written that way. */
        fun fromName(name: String): Pair<String, String>? {
            val parts = name.split(" - ", " – ", limit = 2).map { it.trim() }
            return if (parts.size == 2 && parts.all { it.length in 1..80 }) parts[0] to parts[1] else null
        }

        private fun sha1(b: ByteArray) = MessageDigest.getInstance("SHA-1").digest(b).joinToString("") { "%02x".format(it) }
    }
}
