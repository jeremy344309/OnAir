package com.israeliradio.app.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.annotation.OptIn
import androidx.media3.common.Metadata
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment

/** Less common tags of the file that is playing: its loudness (ReplayGain, in dB) and its own lyrics. */
data class FileExtras(val fileId: String, val trackGain: Float? = null, val albumGain: Float? = null, val lyrics: String? = null) {
    companion object {
        /** Reads them from what the player already found in the file (ID3, FLAC/Ogg comments, MP4 atoms). */
        @OptIn(UnstableApi::class)
        fun of(fileId: String, tracks: Tracks): FileExtras {
            val tags = HashMap<String, String>()
            var lyrics: String? = null
            for (g in tracks.groups) for (i in 0 until g.length) {
                val m: Metadata = g.getTrackFormat(i).metadata ?: continue
                for (k in 0 until m.length()) when (val e = m.get(k)) {
                    is TextInformationFrame -> if (e.id == "TXXX") e.description?.let { d -> e.values.firstOrNull()?.let { tags.putIfAbsent(d.lowercase(), it) } }
                    is VorbisComment -> tags.putIfAbsent(e.key.lowercase(), e.value)
                    is InternalFrame -> tags.putIfAbsent(e.description.lowercase(), e.text)
                    is BinaryFrame -> if (e.id == "USLT") lyrics = lyrics ?: uslt(e.data)
                    else -> Unit
                }
            }
            return FileExtras(
                fileId, gain(tags["replaygain_track_gain"]), gain(tags["replaygain_album_gain"]),
                lyrics ?: tags["lyrics"] ?: tags["syncedlyrics"] ?: tags["unsyncedlyrics"] ?: tags["unsynced lyrics"],
            )
        }

        /** "-7.25 dB" → -7.25; nonsense values are ignored. */
        fun gain(s: String?): Float? = s?.replace(',', '.')?.let { Regex("[+-]?\\d+(\\.\\d+)?").find(it)?.value?.toFloatOrNull() }?.takeIf { it in -40f..30f }

        /** An ID3 lyrics frame: encoding (1 byte), language (3), a description, then the words. */
        fun uslt(b: ByteArray): String? {
            if (b.size < 6) return null
            val (cs, wide) = when (b[0].toInt()) { 0 -> Charsets.ISO_8859_1 to false; 1 -> Charsets.UTF_16 to true; 2 -> Charsets.UTF_16BE to true; else -> Charsets.UTF_8 to false }
            var i = 4
            if (wide) { while (i + 1 < b.size && !(b[i].toInt() == 0 && b[i + 1].toInt() == 0)) i += 2; i += 2 } else { while (i < b.size && b[i].toInt() != 0) i++; i++ }
            return if (i >= b.size) null else String(b, i, b.size - i, cs).trim('\u0000', ' ').takeIf { it.isNotBlank() }
        }

        /** The text of "Song.lrc" next to "Song.mp3" in one of your folders, if there is one. Call off the main thread. */
        fun lrcBeside(ctx: Context, link: String): String? = runCatching {
            val uri = Uri.parse(link)
            val id = DocumentsContract.getDocumentId(uri)
            if (!id.contains('.')) return null
            val tree = DocumentsContract.buildTreeDocumentUri(uri.authority, DocumentsContract.getTreeDocumentId(uri))
            listOf(".lrc", ".LRC").firstNotNullOfOrNull { ext ->
                runCatching {
                    ctx.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, id.substringBeforeLast('.') + ext))?.use { s ->
                        val b = s.readBytes()
                        if (b.size > 400_000) null else decode(b)
                    }
                }.getOrNull()
            }
        }.getOrNull()

        /** UTF-8, or the old Hebrew Windows encoding many .lrc files use. */
        private fun decode(b: ByteArray): String {
            if (b.size >= 2 && (b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() || b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte())) return String(b, Charsets.UTF_16)
            val u = String(b, Charsets.UTF_8)
            return if ('\uFFFD' in u) String(b, runCatching { java.nio.charset.Charset.forName("windows-1255") }.getOrDefault(Charsets.ISO_8859_1)) else u
        }
    }
}
