package com.israeliradio.app.playback

import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaConstants
import com.israeliradio.app.AppContainer
import com.israeliradio.app.R
import com.israeliradio.app.tv.TvBrowse
import com.israeliradio.app.tv.TvChannel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** TV in the car's menu, for listening: your favorites first, then what you watched lately, countries and categories. Web channels aren't there: they play only while they are seen. */
class CarTv(private val context: Context, private val c: AppContainer) {
    companion object {
        const val ROOT = "tv"; private const val RECENT = "tv/recent"; private const val COUNTRIES = "tv/countries"; private const val CATEGORIES = "tv/categories"; private const val COUNTRY = "tv/c/"; private const val CATEGORY = "tv/k/"
        const val ITEM = "tvch/"
        /** More rows than this nobody scrolls through at the wheel: the country is divided by category. */
        private const val MANY = 60; private const val MOST = 200
        fun isPlace(id: String) = id == ROOT || id.startsWith("tv/")
    }
    private val res get() = AppLanguage.wrap(context).resources
    private fun he() = isHebrewUi(context)

    suspend fun channels(): List<TvChannel> {
        if (!c.user.tvTab.value) return emptyList()
        withTimeoutOrNull(6_000) { c.tvChannels.loaded.first { it }; if (c.tvChannels.lists.value.isNotEmpty()) c.tvChannels.channels.first { it.isNotEmpty() } }
        return c.tvChannels.channels.value.filter { x -> x.sources.any { it.web == null } }
    }
    suspend fun find(id: String): TvChannel? = channels().let { l -> l.firstOrNull { it.id == id } ?: c.tvChannels.find(id)?.takeIf { x -> x.sources.any { it.web == null } } }
    /** By voice: the channel of exactly that name, or ([loose]) the first one that has it in its name. */
    suspend fun named(q: String, loose: Boolean): TvChannel? { val l = channels(); val n = com.israeliradio.app.songinfo.normalizeName(q); return if (loose) TvBrowse.search(l, q).firstOrNull() else l.firstOrNull { x -> x.names.any { com.israeliradio.app.songinfo.normalizeName(it) == n } || com.israeliradio.app.songinfo.normalizeName(x.name) == n } }
    suspend fun search(q: String): List<TvChannel> = TvBrowse.search(channels(), q).take(10)

    fun logo(x: TvChannel): Uri? = x.logo?.takeIf { it.startsWith("http") }?.let { ArtworkProvider.channelUri(context, it) }
    fun item(x: TvChannel, on: String?, group: Int? = null): MediaItem = MediaItem.Builder().setMediaId(ITEM + x.id).setMediaMetadata(
        MediaMetadata.Builder().setTitle(x.displayName(he())).setSubtitle(on).setArtworkUri(logo(x)).setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_TV_CHANNEL)
            .setExtras(Bundle().apply { group?.let { putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, res.getString(it)) } }).build()).build()
    /** The channels with what is on now. */
    suspend fun items(l: List<TvChannel>, group: Int? = null): List<MediaItem> { val now = System.currentTimeMillis(); val on = runCatching { c.tvGuide.programs(now, now + 1, l.map { it.id }, texts = false) }.getOrDefault(emptyMap()); return l.map { item(it, on[it.id]?.firstOrNull()?.title, group) } }

    suspend fun children(id: String): List<MediaItem> {
        val all = channels(); val prefs = c.tvChannels.prefs.value; val b = TvBrowse(all); val by = all.associateBy { it.id }; val more = res.getString(R.string.all_channels)
        fun folder(id: String, title: String, n: Int? = null) = browsableItem(id, title, n?.let { res.getQuantityString(R.plurals.channels_n, it, it) })
        fun grouped(i: MediaItem) = i.buildUpon().setMediaMetadata(i.mediaMetadata.buildUpon().setExtras((i.mediaMetadata.extras ?: Bundle()).apply { putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, more) }).build()).build()
        return when {
            id == ROOT -> items(prefs.favorites.mapNotNull { by[it] }.take(40), R.string.tab_favorites) + listOfNotNull(
                if (prefs.recent.any { it in by }) folder(RECENT, res.getString(R.string.tv_watched_lately)) else null,
                if (b.oneCountry) null else folder(COUNTRIES, res.getString(R.string.by_country)), if (b.oneCategory) null else folder(CATEGORIES, res.getString(R.string.by_category)),
                if (b.oneCountry && b.oneCategory) folder(COUNTRY + Uri.encode(b.countries.firstOrNull()?.key.orEmpty()), more, all.size) else null,
            ).map(::grouped)
            id == RECENT -> items(prefs.recent.mapNotNull { by[it] }.take(20))
            id == COUNTRIES -> b.countries.map { folder(COUNTRY + Uri.encode(it.key), country(it.key), it.count) }
            id == CATEGORIES -> b.categories.map { folder(CATEGORY + Uri.encode(it.key), category(it.key), it.count) }
            id.startsWith(COUNTRY) -> { val p = id.removePrefix(COUNTRY).split('/').map(Uri::decode); val here = b.countries.firstOrNull { it.key == p[0] }
                if (p.size == 1 && here != null && here.count > MANY && here.inside.size > 1) here.inside.map { folder(COUNTRY + Uri.encode(p[0]) + "/" + Uri.encode(it.key), category(it.key), it.count) } else items(b.list(p[0], p.getOrNull(1)).take(MOST)) }
            id.startsWith(CATEGORY) -> { val p = id.removePrefix(CATEGORY).split('/').map(Uri::decode); val here = b.categories.firstOrNull { it.key == p[0] }
                if (p.size == 1 && here != null && here.count > MANY && here.inside.size > 1) here.inside.map { folder(CATEGORY + Uri.encode(p[0]) + "/" + Uri.encode(it.key), country(it.key), it.count) } else items(b.list(p.getOrNull(1), p[0]).take(MOST)) }
            else -> emptyList()
        }
    }
    private fun country(key: String): String { val r = res; return (if (key.length == 2) flagEmoji(key) + " " else "") + com.israeliradio.app.ui.placeName(key, r.configuration.locales[0], r.getString(R.string.place_international), r.getString(R.string.place_other)) }
    private fun category(key: String): String = c.tvChannels.prefs.value.groupNames[key] ?: com.israeliradio.app.ui.categoryWord(key)?.let { res.getString(it) } ?: key
}
