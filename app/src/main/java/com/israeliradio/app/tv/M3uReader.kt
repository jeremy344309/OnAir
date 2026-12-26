package com.israeliradio.app.tv

import com.israeliradio.app.songinfo.hasHebrew
import com.israeliradio.app.songinfo.normalizeName
import java.security.MessageDigest

/** Reads TV playlists (M3U with the usual tvg-… attributes). Pure text work: no network, nothing logged. */
object M3uReader {
    private val ATTR = Regex("([A-Za-z][A-Za-z0-9_-]*)\\s*=\\s*\"([^\"]*)\"")
    private val BARE = Regex("([A-Za-z][A-Za-z0-9_-]*)=([^\\s\",]+)")

    fun parse(text: String): RawList {
        val out = ArrayList<RawChannel>()
        val guides = LinkedHashSet<String>()
        var skipped = 0
        var name: String? = null; var attrs: Map<String, String> = emptyMap()
        var group: String? = null; var agent: String? = null; var referrer: String? = null
        fun clear() { name = null; attrs = emptyMap(); group = null; agent = null; referrer = null }
        for (raw in text.removePrefix("\uFEFF").lineSequence()) {
            val l = raw.trim().removePrefix("\uFEFF")
            when {
                l.isEmpty() -> Unit
                l.startsWith("#EXTM3U", true) -> attributes(l.drop(7)).let { a ->
                    for (k in listOf("url-tvg", "x-tvg-url", "tvg-url")) a[k]?.split(',')?.map { it.trim() }?.filter(::isWeb)?.let { guides += it }
                }
                l.startsWith("#EXTINF", true) -> {
                    if (name != null) skipped++ // an entry without a link
                    clear()
                    val body = l.substringAfter(':', "")
                    val cut = nameStart(body)
                    attrs = attributes(if (cut >= 0) body.substring(0, cut) else body)
                    name = (if (cut >= 0) body.substring(cut + 1).trim() else "").ifEmpty { attrs["tvg-name"]?.trim().orEmpty() }
                }
                l.startsWith("#EXTGRP:", true) -> group = l.substring(8).trim().ifEmpty { null }
                l.startsWith("#EXTVLCOPT:", true) || l.startsWith("#KODIPROP:", true) -> {
                    val k = l.substringAfter(':').substringBefore('=').trim().lowercase(); val v = l.substringAfter('=', "").trim().trim('"')
                    if (v.isNotEmpty()) when (k) {
                        "http-user-agent", "user-agent" -> agent = v
                        "http-referrer", "http-referer", "referrer", "referer" -> referrer = v
                    }
                }
                l.startsWith("#") -> Unit
                else -> {
                    // "link|User-Agent=…&Referer=…" as some players write it.
                    val url = l.substringBefore('|').trim()
                    if ('|' in l) for (p in l.substringAfter('|').split('&')) {
                        val v = runCatching { java.net.URLDecoder.decode(p.substringAfter('=', ""), "UTF-8") }.getOrDefault("")
                        when (p.substringBefore('=').trim().lowercase()) { "user-agent" -> agent = v.ifEmpty { agent }; "referer", "referrer" -> referrer = v.ifEmpty { referrer } }
                    }
                    if (!isWeb(url)) { skipped++; clear(); continue }
                    val a = attrs
                    out += RawChannel(
                        name = name?.takeIf { it.isNotEmpty() } ?: a["tvg-id"]?.takeIf { it.isNotBlank() } ?: "TV ${out.size + 1}",
                        url = url, guideId = a["tvg-id"]?.trim()?.ifEmpty { null },
                        number = (a["tvg-chno"] ?: a["channel-number"] ?: a["ch-number"])?.trim()?.substringBefore('.')?.toIntOrNull()?.takeIf { it in 0..99_999 },
                        logo = a["tvg-logo"]?.trim()?.takeIf(::isWeb), group = (a["group-title"]?.trim()?.ifEmpty { null } ?: group)?.substringBefore(';'),
                        userAgent = agent ?: a["user-agent"] ?: a["http-user-agent"], referrer = referrer ?: a["referrer"] ?: a["http-referrer"],
                        country = a["tvg-country"]?.trim()?.ifEmpty { null }, language = a["tvg-language"]?.trim()?.ifEmpty { null },
                        quality = QUALITY.firstNotNullOfOrNull { TvQuality.read(a[it]) },
                    )
                    clear()
                }
            }
        }
        if (name != null) skipped++ // the last entry had no link
        return RawList(out, guides.toList(), skipped)
    }

    private val QUALITY = listOf("x-quality", "tvg-quality", "quality", "resolution", "tvg-resolution")

    /** The playlist of one broadcast (its pieces or its qualities), not a list of channels. */
    fun isOneStream(text: String) = text.contains("#EXT-X-TARGETDURATION", true) || text.contains("#EXT-X-STREAM-INF", true) || text.contains("#EXT-X-MEDIA-SEQUENCE", true)

    private fun isWeb(u: String) = (u.startsWith("http://", true) || u.startsWith("https://", true)) && u.length > 10 && ' ' !in u

    private fun attributes(s: String): Map<String, String> {
        val out = HashMap<String, String>()
        ATTR.findAll(s).forEach { out[it.groupValues[1].lowercase()] = it.groupValues[2] }
        BARE.findAll(s.replace(ATTR, " ")).forEach { out.putIfAbsent(it.groupValues[1].lowercase(), it.groupValues[2]) }
        return out
    }

    /** Where the name begins: the first comma outside quotes; with a missing quote, the last comma. */
    private fun nameStart(s: String): Int {
        var quoted = false
        for (i in s.indices) when (s[i]) { '"' -> quoted = !quoted; ',' -> if (!quoted) return i }
        return s.lastIndexOf(',')
    }

    // ---------------------------------------------------------------- channels out of entries

    private val BACKUP_NAME = Regex("(?i)\\s*[(\\[]?\\b(back-?up|spare|alt(ernative)?)\\b\\s*\\d*[)\\]]?|\\s*[(\\[]?גיבוי\\s*\\d*[)\\]]?")
    private val SUBTITLES = Regex("(?i)\\bwith subtitles\\b|\\bsubtitles\\b|\\bsubbed\\b|עם כתוביות|כתוביות")

    /**
     * Channels from a playlist's entries. Entries of a "backups" group become further sources of the
     * main channel they share a guide id (or name) with; they stay in the list, marked, so they can be shown.
     */
    fun channels(entries: List<RawChannel>, onId: (String, RawChannel) -> Unit = { _, _ -> }): List<TvChannel> {
        val used = HashSet<String>()
        fun idOf(e: RawChannel): String {
            val base = "tv:" + hash(normalizeName(e.name).ifEmpty { e.guideId ?: e.url })
            // Two channels of one name: the number, then the place, tells them apart.
            var id = base; var n = 2
            if (id in used && e.number != null) id = "$base-${e.number}"
            while (!used.add(id)) id = "$base-x${n++}"
            onId(id, e)
            return id
        }
        fun source(e: RawChannel, name: String?, special: Boolean) = TvSource(e.url, name, e.userAgent, e.referrer, special, e.quality ?: if (TvPlaces.isBackupGroup(e.group)) TvQuality.inName(e.name) else null)
        val (spare, main) = entries.partition { TvPlaces.isBackupGroup(it.group) }
        val channels = main.map { e -> TvChannel(idOf(e), e.number, e.name, e.guideId, e.logo, e.group.orEmpty(), listOf(source(e, null, false))) }.toMutableList()
        val byGuide = HashMap<String, Int>(); val byName = HashMap<String, Int>()
        channels.forEachIndexed { i, c -> c.guideId?.let { byGuide.putIfAbsent(it.lowercase(), i) }; plainNames(c.name).forEach { byName.putIfAbsent(it, i) } }
        val extra = ArrayList<TvChannel>()
        for (e in spare) {
            val key = plainNames(e.name)
            val i = e.guideId?.let { byGuide[it.lowercase()] } ?: key.mapNotNull { byName[it] }.minOrNull() ?: -1
            val sub = SUBTITLES.containsMatchIn(e.name)
            val own = TvChannel(idOf(e), e.number, e.name, e.guideId, e.logo, e.group.orEmpty(), listOf(source(e, null, false)), backupOf = channels.getOrNull(i)?.id)
            extra += own
            if (i >= 0) channels[i] = channels[i].let { c -> c.copy(sources = c.sources + source(e, if (sub) SUBTITLED else null, sub)) }
        }
        // Ordinary spares before a special version.
        return channels.map { c -> c.copy(sources = c.sources.sortedBy { it.special }) } + extra
    }

    /** Marks a source whose picture has subtitles on it (shown in the app's language). */
    const val SUBTITLED = "subtitles"

    private fun plainNames(name: String): Set<String> =
        name.split('|').map { normalizeName(it.replace(BACKUP_NAME, " ").replace(SUBTITLES, " ")) }.filter { it.isNotEmpty() }.toSet()

    fun hash(s: String): String = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(12)

    // ---------------------------------------------------------------- the guide's channel for a TV channel

    private val NOISE = setOf("hd", "fhd", "uhd", "4k", "sd", "tv", "channel", "ערוץ", "israel", "il", "us", "live")
    private fun guideKey(s: String): String = normalizeName(s.replace(Regex("[._]"), " ")).split(' ').filter { it.isNotEmpty() && it !in NOISE }.joinToString(" ")

    /**
     * The guide channel that belongs to [ch]: the one picked by hand, else the same id, else a
     * guide channel with exactly the same name (ignoring "HD", "TV", "ערוץ"). A bare number
     * ("13") is never enough by itself. Null: no schedule.
     * @param byId the guide's ids by their small letters ([guideIds])
     */
    fun matchGuide(ch: TvChannel, picked: String?, guide: Map<String, List<String>>, byName: Map<String, String>, byId: Map<String, String> = guideIds(guide)): String? {
        if (picked != null) return picked.ifEmpty { null }
        val id = ch.guideId
        if (id != null) {
            if (id in guide) return id
            byId[id.lowercase()]?.let { return it }
        }
        return ch.names.map(::guideKey).filter(::telling).firstNotNullOfOrNull { byName[it] }
    }

    fun guideIds(guide: Map<String, List<String>>): Map<String, String> = HashMap<String, String>(guide.size * 2).apply { for (k in guide.keys) putIfAbsent(k.lowercase(), k) }

    /** Guide names → guide id, leaving out names that several guide channels share. */
    fun guideNames(guide: Map<String, List<String>>): Map<String, String> {
        val out = HashMap<String, String?>()
        for ((id, names) in guide) for (k in (names + id.substringBeforeLast('.')).map(::guideKey).filter(::telling).toSet())
            out[k] = if (k in out && out[k] != id) null else id
        return out.mapNotNull { (k, v) -> v?.let { k to it } }.toMap()
    }

    private fun telling(k: String) = k.count { it.isLetter() } >= 2 && (k.length >= 4 || hasHebrew(k) && k.length >= 3)
}
