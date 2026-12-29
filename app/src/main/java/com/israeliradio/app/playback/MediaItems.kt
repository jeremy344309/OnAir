package com.israeliradio.app.playback

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.session.MediaConstants
import com.israeliradio.app.data.Station

/** A row in the car's "Song info" tab (tapping it keeps the current station playing). */
/**
 * A line in the car's Song info tab. [grid] asks Android Auto for a large tile (used for people's
 * photos); [group] puts items under a heading. Android Auto decides the final sizes.
 */
fun infoItem(id: String, title: String, subtitle: String?, iconUri: Uri?, grid: Boolean = false, group: String? = null): MediaItem =
    MediaItem.Builder()
        .setMediaId(MediaIds.INFO_PREFIX + id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setArtworkUri(iconUri)
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .setExtras(Bundle().apply {
                    putInt(
                        MediaConstants.EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM,
                        if (grid) MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM else MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                    )
                    group?.let { putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, it) }
                })
                .build(),
        )
        .build()

fun browsableItem(id: String, title: String, subtitle: String? = null, iconUri: Uri? = null, grid: Boolean = false): MediaItem {
    val extras = Bundle().apply {
        putInt(
            MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
            if (grid) MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM else MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
        )
    }
    return MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setArtworkUri(iconUri)
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS)
                .setExtras(extras)
                .build(),
        )
        .build()
}

/**
 * A station as a media item. [uri] is null for browse lists (it is resolved
 * when the item is actually played).
 */
fun stationItem(
    context: Context,
    station: Station,
    uri: String? = null,
    title: String? = null,
    artist: String? = null,
    album: String? = null,
): MediaItem {
    val hebrew = isHebrewUi(context)
    val name = station.displayName(hebrew)
    val sub = buildList {
        station.countryCode?.let { add(flagEmoji(it)) }
        if (station.tags.isNotEmpty()) add(station.tags.take(2).joinToString(", "))
    }.joinToString(" ")
    if (station.isOnDemand) {
        // A file or recording: its own name, and the folder or station it is from.
        val m = MediaMetadata.Builder()
            .setTitle(name).setDisplayTitle(name)
            .setArtist(station.show).setSubtitle(station.show ?: album)
            .setAlbumTitle(station.show)
            .setArtworkUri(ArtworkProvider.artworkUri(context, station))
            .setIsBrowsable(false).setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .build()
        val ob = MediaItem.Builder().setMediaId(station.id).setMediaMetadata(m)
        if (uri != null) ob.setUri(uri)
        return ob.build()
    }
    val meta = MediaMetadata.Builder()
        .setTitle(title ?: name)
        .setDisplayTitle(title ?: name)
        .setArtist(artist ?: if (title != null) name else null)
        .setSubtitle(artist ?: sub.ifBlank { null })
        .setAlbumTitle(album)
        .setStation(name)
        .setArtworkUri(ArtworkProvider.artworkUri(context, station))
        .setIsBrowsable(false)
        .setIsPlayable(true)
        .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
        .build()
    val b = MediaItem.Builder().setMediaId(station.id).setMediaMetadata(meta)
    if (uri != null) {
        b.setUri(uri)
        if (isHlsUrl(uri)) b.setMimeType(MimeTypes.APPLICATION_M3U8)
        b.setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(liveOffsetMs(uri)).build())
    }
    return b.build()
}
