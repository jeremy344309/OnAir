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

        /** "Artist - Title" from a file name, when it is written that way. */
        fun fromName(name: String): Pair<String, String>? {
            val parts = name.split(" - ", " – ", limit = 2).map { it.trim() }
            return if (parts.size == 2 && parts.all { it.length in 1..80 }) parts[0] to parts[1] else null
        }

        private fun sha1(b: ByteArray) = MessageDigest.getInstance("SHA-1").digest(b).joinToString("") { "%02x".format(it) }
    }
}
