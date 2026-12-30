package com.israeliradio.app.tv

import com.israeliradio.app.songinfo.hasHebrew
import com.israeliradio.app.songinfo.normalizeName
import com.israeliradio.app.web.WebPage
import com.israeliradio.app.web.WebRules
import java.security.MessageDigest

/**
 * Reads TV playlists (M3U with the usual tvg-… attributes). Pure text work: no network, nothing logged.
 * A channel that is a web page is marked: by the line "#ONAIR-WEB" above its address, by onair="web" (or type="web") in its
 * #EXTINF line, or for a whole file by "#ONAIR-WEB:1" before the first channel (a single one of it is taken out by onair="tv").
 */
object M3uReader {
    private val ATTR = Regex("([A-Za-z][A-Za-z0-9_-]*)\\s*=\\s*\"([^\"]*)\"")
    private val BARE = Regex("([A-Za-z][A-Za-z0-9_-]*)=([^\\s\",]+)")

    fun parse(text: String): RawList {
        val out = ArrayList<RawChannel>()
        val guides = LinkedHashSet<String>()
        var skipped = 0
        var name: String? = null; var attrs: Map<String, String> = emptyMap()
        var group: String? = null; var agent: String? = null; var referrer: String? = null
        var allWeb = false; var nextWeb: Boolean? = null; var web: Boolean? = null; var frame = ""; var alt = ""; val sites = LinkedHashSet<String>(); val bad = ArrayList<Int>(); var line = 0; var nameAt = 0
        fun clear() { name = null; attrs = emptyMap(); group = null; agent = null; referrer = null; web = null; frame = ""; alt = "" }
        for (raw in text.removePrefix("\uFEFF").lineSequence()) {
            val l = raw.trim().removePrefix("\uFEFF"); line++
            when {
                l.isEmpty() -> Unit
                l.startsWith("#EXTM3U", true) -> attributes(l.drop(7)).let { a ->
                    for (k in listOf("url-tvg", "x-tvg-url", "tvg-url")) a[k]?.split(',')?.map { it.trim() }?.filter(::isWeb)?.let { guides += it }
                }
                l.startsWith("#EXTINF", true) -> {
                    if (name != null) { skipped++; bad += nameAt } // an entry without a link
                    clear(); nameAt = line; web = nextWeb; nextWeb = null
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
                l.startsWith("#ONAIR-WEB", true) -> { val v = l.substring(10).trim(':', ' '); if (v == "1" && name == null && out.isEmpty()) allWeb = true else if (name != null) web = v != "0" else nextWeb = v != "0" }
                l.startsWith("#ONAIR-ORIGIN:", true) -> if (sites.size < WebRules.MAX_SITES) WebRules.site(l.substringAfter(':'))?.let { sites += it }
                l.startsWith("#ONAIR-FRAME:", true) -> frame = WebRules.path(l.substringAfter(':')).orEmpty()
                l.startsWith("#ONAIR-ALT:", true) -> alt = WebRules.path(l.substringAfter(':')).orEmpty()
                l.startsWith("#") -> Unit
                isPage(attrs, web ?: nextWeb, allWeb) -> {
                    val a = attrs; val url = WebRules.tidy(if (l.contains("|User-Agent=", true) || l.contains("|Refer", true)) l.substringBefore('|') else l)
                    if (url == null) { skipped++; bad += line; clear(); nextWeb = null; continue }
                    out += entry(a, name, out.size, url, group).copy(web = WebPage(frame, alt)); clear(); nextWeb = null
                }
                else -> {
                    // "link|User-Agent=…&Referer=…" as some players write it.
                    val url = l.substringBefore('|').trim()
                    if ('|' in l) for (p in l.substringAfter('|').split('&')) {
                        val v = runCatching { java.net.URLDecoder.decode(p.substringAfter('=', ""), "UTF-8") }.getOrDefault("")
                        when (p.substringBefore('=').trim().lowercase()) { "user-agent" -> agent = v.ifEmpty { agent }; "referer", "referrer" -> referrer = v.ifEmpty { referrer } }
                    }
                    if (!isWeb(url)) { skipped++; bad += line; clear(); nextWeb = null; continue }
                    val a = attrs
                    out += entry(a, name, out.size, url, group).copy(userAgent = agent ?: a["user-agent"] ?: a["http-user-agent"], referrer = referrer ?: a["referrer"] ?: a["http-referrer"])
                    clear(); nextWeb = null
                }
            }
        }
        if (name != null) { skipped++; bad += nameAt } // the last entry had no link
        val more = sites.toList()
        return RawList(if (more.isEmpty()) out else out.map { c -> if (c.web == null) c else c.copy(web = c.web.copy(sites = more)) }, guides.toList(), skipped, bad)
    }

    /** What an entry says about itself. */
    private fun entry(a: Map<String, String>, name: String?, n: Int, url: String, group: String?) = RawChannel(
        name = name?.takeIf { it.isNotEmpty() } ?: a["tvg-id"]?.takeIf { it.isNotBlank() } ?: "TV ${n + 1}",
        url = url, guideId = a["tvg-id"]?.trim()?.ifEmpty { null },
        number = (a["tvg-chno"] ?: a["channel-number"] ?: a["ch-number"])?.trim()?.substringBefore('.')?.toIntOrNull()?.takeIf { it in 0..99_999 },
        logo = a["tvg-logo"]?.trim()?.takeIf(::isWeb), group = (a["group-title"]?.trim()?.ifEmpty { null } ?: group)?.substringBefore(';'),
        country = a["tvg-country"]?.trim()?.ifEmpty { null }, language = a["tvg-language"]?.trim()?.ifEmpty { null },
        quality = QUALITY.firstNotNullOfOrNull { TvQuality.read(a[it]) },
    )

    /** Whether the entry is a web page: its own word counts most, then the line above it, then the file's. */
    private fun isPage(a: Map<String, String>, marked: Boolean?, all: Boolean): Boolean = when ((a["onair"] ?: a["type"])?.trim()?.lowercase()) { "web" -> true; "tv", "stream" -> false; else -> marked ?: all }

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
        fun source(e: RawChannel, name: String?, special: Boolean) = TvSource(e.url, name, e.userAgent, e.referrer, special, e.quality ?: TvQuality.inName(e.name), e.web)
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
