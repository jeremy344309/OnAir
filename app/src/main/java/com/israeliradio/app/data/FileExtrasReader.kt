package com.israeliradio.app.data

import androidx.annotation.OptIn
import androidx.media3.common.Metadata
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment

/** Reads them from what the player already found in the file (ID3, FLAC/Ogg comments, MP4 atoms). */
@OptIn(UnstableApi::class)
fun FileExtras.Companion.of(fileId: String, tracks: Tracks): FileExtras {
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
