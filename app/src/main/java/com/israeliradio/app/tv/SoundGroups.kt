package com.israeliradio.app.tv

import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistParserFactory
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.upstream.ParsingLoadable

/**
 * Keeps a channel's sound versions apart. A playlist often lists the same sound several times, in
 * groups of different quality, without saying how they differ. The player takes such twins for one
 * sound at several addresses and always plays the first, however poor. Here each one is marked with
 * its group, so all of them can be seen and the best one chosen ([SoundChoice]).
 */
object SoundGroups : HlsPlaylistParserFactory {
    private val usual = DefaultHlsPlaylistParserFactory()
    override fun createPlaylistParser() = marking(usual.createPlaylistParser())
    override fun createPlaylistParser(multivariantPlaylist: HlsMultivariantPlaylist, previousMediaPlaylist: HlsMediaPlaylist?) = usual.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist)

    private fun marking(p: ParsingLoadable.Parser<HlsPlaylist>) = ParsingLoadable.Parser<HlsPlaylist> { uri, input -> p.parse(uri, input).let { if (it is HlsMultivariantPlaylist) marked(it) else it } }

    internal fun marked(p: HlsMultivariantPlaylist): HlsMultivariantPlaylist {
        // (With "content steering" the twins really are one sound at several addresses.)
        if (p.contentSteeringInfo != null || p.audios.map { it.groupId }.distinct().size < 2) return p
        // Groups that go with exactly the same pictures are spares of each other (the whole channel listed
        // again on a second server): those keep one mark, so the player can move from one to the other.
        val pictures = p.variants.groupBy({ it.audioGroupId }, { v -> v.format.run { listOf(width, height, bitrate, codecs) } }).mapValues { it.value.toSet() }
        val mark = HashMap<String, String>()
        for (g in p.audios.map { it.groupId }.distinct()) mark[g] = pictures[g]?.let { own -> mark.keys.firstOrNull { pictures[it] == own }?.let { mark[it] } } ?: g
        if (mark.values.distinct().size < 2) return p
        val audios = p.audios.map { r -> HlsMultivariantPlaylist.Rendition(r.url, r.format.buildUpon().setCustomData(mark[r.groupId]).build(), r.groupId, r.name, r.stableRenditionId) }
        return HlsMultivariantPlaylist(p.baseUri, p.tags, p.variants, p.videos, audios, p.subtitles, p.closedCaptions, p.muxedAudioFormat, p.muxedCaptionFormats, p.hasIndependentSegments, p.variableDefinitions, p.sessionKeyDrmInitData, p.contentSteeringInfo)
    }
}
