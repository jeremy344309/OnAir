package com.israeliradio.app.tv

import java.net.URI

/** Reads the few things the app needs from an HLS playlist's text by itself (channel check, thumbnails). Pure. */
object HlsText {
    data class Version(val url: String, val bandwidth: Int, val height: Int?, val codecs: String?) {
        /** A version that holds only sound. */
        val soundOnly: Boolean get() = height == null && codecs != null && codecs.split(',').all { it.trim().startsWith("mp4a") || it.trim().startsWith("ac-3") || it.trim().startsWith("ec-3") }
    }
    /** A part of a file: [length] bytes from [from]; null length: the whole file. */
    data class Part(val url: String, val from: Long = 0, val length: Long? = null)
    /** One piece of the broadcast. */
    data class Piece(val part: Part, val seconds: Double, val init: Part?, val key: Key?, val number: Long)
    data class Key(val url: String, val iv: String?)
    class Media(val pieces: List<Piece>, /** protected in a way only a full player could open */ val locked: Boolean)

    fun isPlaylist(head: String) = head.trimStart('\uFEFF', ' ', '\r', '\n', '\t').startsWith("#EXTM3U")
    /** A web page where a broadcast should be (a sign-in or "not found" page). */
    fun isWebPage(head: String, type: String?): Boolean {
        val t = head.trimStart('\uFEFF', ' ', '\r', '\n', '\t').take(300).lowercase()
        return type?.contains("text/html", true) == true || t.startsWith("<!doctype") || t.startsWith("<html") || t.startsWith("<head") || t.startsWith("<?xml") && "<html" in t || t.startsWith("{") || t.startsWith("[{")
    }
    /** Data, not a page (an account that has run out answers like this). */
    fun isData(head: String) = head.trimStart('\uFEFF', ' ', '\r', '\n', '\t').let { it.startsWith("{") || it.startsWith("[") }
    fun isMaster(text: String) = text.contains("#EXT-X-STREAM-INF")

    private fun lines(text: String) = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }
    fun resolve(base: String, link: String): String? = runCatching { URI(base).resolve(link.replace(" ", "%20")).toString() }.getOrNull()
    private fun attr(line: String, name: String): String? = Regex("(?:^|[:,])$name=(\"[^\"]*\"|[^,]*)").find(line)?.groupValues?.get(1)?.trim('"')?.ifEmpty { null }

    /** The versions a channel offers, in the playlist's order. */
    fun versions(text: String, base: String): List<Version> {
        val out = ArrayList<Version>(); var inf: String? = null
        for (l in lines(text)) when {
            l.startsWith("#EXT-X-STREAM-INF") -> inf = l
            l.startsWith("#") -> Unit
            inf != null -> { val i = inf; inf = null; resolve(base, l)?.let { out += Version(it, attr(i, "BANDWIDTH")?.toIntOrNull() ?: 0, attr(i, "RESOLUTION")?.substringAfter('x', "")?.toIntOrNull(), attr(i, "CODECS")) } }
        }
        return out
    }

    fun media(text: String, base: String): Media {
        val out = ArrayList<Piece>(); var seconds = 0.0; var init: Part? = null; var key: Key? = null; var locked = false
        var number = 0L; var range: Pair<Long, Long?>? = null; var after = 0L
        fun range(s: String): Pair<Long, Long?>? = s.substringBefore('@').toLongOrNull()?.let { it to s.substringAfter('@', "").toLongOrNull() }
        for (l in lines(text)) when {
            l.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> number = l.substringAfter(':').trim().toLongOrNull() ?: 0
            l.startsWith("#EXTINF:") -> seconds = l.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0
            l.startsWith("#EXT-X-BYTERANGE:") -> range = range(l.substringAfter(':').trim())
            l.startsWith("#EXT-X-MAP:") -> init = attr(l, "URI")?.let { resolve(base, it) }?.let { u -> attr(l, "BYTERANGE")?.let(::range).let { r -> Part(u, r?.second ?: 0, r?.first) } }
            l.startsWith("#EXT-X-KEY:") -> when (attr(l, "METHOD")) {
                "NONE" -> { key = null; locked = false }
                "AES-128" -> attr(l, "URI")?.let { resolve(base, it) }?.takeIf { it.startsWith("http", true) && attr(l, "KEYFORMAT").let { f -> f == null || f == "identity" } }.let { u -> key = u?.let { Key(it, attr(l, "IV")) }; locked = u == null }
                else -> { key = null; locked = true }
            }
            l.startsWith("#") -> Unit
            else -> {
                resolve(base, l)?.let { u ->
                    val r = range; val from = r?.second ?: if (r != null) after else 0L
                    if (r != null) after = from + r.first
                    out += Piece(Part(u, from, r?.first), seconds, init, key, number)
                }
                number++; seconds = 0.0; range = null
            }
        }
        return Media(out, locked)
    }

    /** The version to take a small picture from: the leanest one that has a picture. */
    fun leanest(versions: List<Version>): Version? = versions.filter { !it.soundOnly }.let { l -> l.filter { (it.height ?: 0) >= 160 }.ifEmpty { l } }.minByOrNull { if (it.bandwidth > 0) it.bandwidth else Int.MAX_VALUE }
}
