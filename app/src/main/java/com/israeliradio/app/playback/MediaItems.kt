package com.israeliradio.app.playback

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.session.MediaConstants
import com.israeliradio.app.data.Station

object MediaIds {
    const val ROOT = "root"
    const val FAVORITES = "fav"
    const val RECENT = "recent"
    const val ISRAEL = "il"
    const val BROWSE = "browse"
    const val USA = "browse/us"
    const val COUNTRIES = "browse/countries"
    const val CATEGORIES = "browse/categories"
    const val NOW_INFO = "nowinfo"
    const val INFO_PREFIX = "nowinfo/"
    const val MY_STREAMS = "browse/mine"
    const val LANGUAGES = "browse/languages"
    const val LANGUAGE_PREFIX = "lang/"
    /** Marks a queue that is to be played as it is, without the rest of a folder. */
    const val EXACT = "com.israeliradio.app.EXACT"
    /** The ids of the list a station was chosen in. */
    const val FROM = "com.israeliradio.app.FROM"
    const val COUNTRY_PREFIX = "country/"
    const val TAG_PREFIX = "tag/"
    const val MY_FILES = "browse/files"
    const val FILE_FOLDER_PREFIX = "files/"
}

/** Curated categories offered in the app and in the car (tag on radio-browser.info). */
data class Category(val tag: String, val en: String, val he: String)

val CATEGORIES = listOf(
    Category("news", "News", "חדשות"),
    Category("talk", "Talk", "שיחות"),
    Category("pop", "Pop", "פופ"),
    Category("hits", "Hits", "להיטים"),
    Category("rock", "Rock", "רוק"),
    Category("oldies", "Oldies", "נוסטלגיה"),
    Category("80s", "80s", "שנות ה־80"),
    Category("jazz", "Jazz", "ג׳אז"),
    Category("classical", "Classical", "קלאסית"),
    Category("jewish", "Jewish", "יהודית"),
    Category("religious", "Religious", "דתית"),
    Category("mizrahi", "Mizrahi", "מזרחית"),
    Category("sports", "Sports", "ספורט"),
    Category("country", "Country", "קאנטרי"),
    Category("hip hop", "Hip hop", "היפ הופ"),
    Category("electronic", "Electronic", "אלקטרונית"),
    Category("chillout", "Chill", "רגוע"),
    Category("kids", "Kids", "ילדים"),
)

fun isHebrewUi(context: Context): Boolean {
    if (android.os.Build.VERSION.SDK_INT < 33) AppLanguage.saved(context).takeIf { it.isNotEmpty() }?.let { return it == "iw" || it == "he" }
    val lang = context.resources.configuration.locales[0].language
    return lang == "iw" || lang == "he"
}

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

/** Kan's own stream servers, whose new pieces sometimes come late. */
fun isKanStream(uri: String?): Boolean = uri != null && uri.contains("/kancdn-live/")

/**
 * How far behind the broadcast to play. 12 s is enough for most; Kan's streams ran dry at that
 * distance within a minute of starting, so they get 28 s (the player keeps within what the stream offers).
 */
fun liveOffsetMs(uri: String): Long = if (isKanStream(uri)) 28_000L else 12_000L

fun isHlsUrl(url: String): Boolean = url.substringBefore('?').endsWith(".m3u8", ignoreCase = true) || StreamResolver.isKnownHls(url)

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

fun flagEmoji(countryCode: String): String {
    if (countryCode.length != 2) return ""
    val cc = countryCode.uppercase()
    val first = Character.codePointAt(cc, 0) - 'A'.code + 0x1F1E6
    val second = Character.codePointAt(cc, 1) - 'A'.code + 0x1F1E6
    return String(Character.toChars(first)) + String(Character.toChars(second))
}

/** Removes direction-control characters a station or website may have put in its text. */
fun stripBidi(s: String): String = s.filterNot { it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' || it == '\u200E' || it == '\u200F' }.trim()

/**
 * Joins line parts with " · ", wrapping each in direction isolates (U+2068 … U+2069) so a Hebrew
 * artist next to an English station name keeps the order "artist · station · quality".
 */
fun bidiJoin(parts: List<String>): String =
    parts.map { stripBidi(it) }.filter { it.isNotEmpty() }.joinToString(" · ") { "\u2068" + it + "\u2069" }
