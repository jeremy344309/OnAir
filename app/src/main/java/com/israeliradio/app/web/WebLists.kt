package com.israeliradio.app.web

import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.Locale
import kotlinx.serialization.Serializable

/** A web page that shows a channel. [frame]: the path of the player's frame on it; [alt]: another address the page may go to by itself. */
@Serializable
data class WebChannel(val id: String, val title: String, val url: String, val frame: String = "", val alt: String = "") {
    // (Never by its address: this text could end up in a report.)
    override fun toString() = "WebChannel"
}

/**
 * One list of pages. [sites]: further websites its file names, where a page may lead as well.
 * [players]: websites you allowed while watching: only for the player inside a page, never for the page itself.
 */
@Serializable
data class WebList(val id: String, val name: String, val sites: List<String> = emptyList(), val channels: List<WebChannel> = emptyList(), val players: List<String> = emptyList()) {
    override fun toString() = "WebList(${channels.size})"
    /** Every website of this list: those of its pages and those you allowed. */
    fun allSites(): List<String> = (channels.map { WebRules.siteOf(it.url) } + sites + players).filter { it.isNotEmpty() }.distinct()
    /** Where the page of [c] may be. */
    fun sitesFor(c: WebChannel): List<String> = (listOf(WebRules.siteOf(c.url)) + sites).filter { it.isNotEmpty() }.distinct()
}

/** Why a file can't be used, and in which line. */
class WebProblem(val kind: Kind, val line: Int = 0) : Exception(kind.name) {
    enum class Kind { NOT_READ, NOT_WEB, TOO_BIG, BAD_LINE, BAD_ADDRESS, DOUBLE, NO_ADDRESS, EMPTY, TOO_MANY }
}

/** A file that was read: nothing is saved yet, and nothing was opened. */
class WebFile(val sites: List<String>, val channels: List<WebChannel>)

/** What addresses are taken, and where a page may lead. Text work only: nothing here goes online. */
object WebRules {
    const val MAX_BYTES = 256 * 1024
    const val MAX_CHANNELS = 500
    const val MAX_TITLE = 100
    const val MAX_URL = 2048
    /** Further websites a file may name. */
    const val MAX_FILE_SITES = 6
    /** Players you allow while watching. */
    const val MAX_PLAYERS = 12
    private const val WEB = "#ONAIR-WEB:1"
    private val HOST = Regex("([a-z0-9-]+\\.)+[a-z][a-z0-9-]{0,61}[a-z0-9]")
    private val LOCAL = listOf(".local", ".localhost", ".internal", ".home.arpa", ".lan", ".onion")

    /** Whether [text] says that it is a list of web pages (then it isn't an ordinary playlist). */
    fun isWebList(text: String): Boolean = text.removePrefix("\uFEFF").lineSequence().any { it.trim().startsWith("#ONAIR-WEB", true) }

    /** The address when it is one that can be opened: a public website over https, and nothing hidden in it. */
    fun page(s: String): URI? {
        if (!s.startsWith("https://") || s.length > MAX_URL || s.any { it !in '!'..'~' }) return null
        val u = runCatching { URI(s) }.getOrNull() ?: return null
        val h = u.host?.lowercase(Locale.ROOT) ?: return null
        if (u.rawUserInfo != null || u.port != -1 || !u.host.equals(u.rawAuthority, true) || u.rawFragment != null) return null
        if (h.length > 253 || !HOST.matches(h) || LOCAL.any { h.endsWith(it) }) return null
        val p = u.rawPath.orEmpty().lowercase(Locale.ROOT)
        if (p.split('/').any { it == "." || it == ".." } || "%2e" in p || "%2f" in p || "%5c" in p || u.normalize() != u) return null
        return u
    }

    /** "https://example.org" of an address; "" when it isn't one. */
    fun siteOf(url: String): String = page(url)?.let { "https://" + it.host.lowercase(Locale.ROOT) }.orEmpty()

    /** A website as a page's script reported it, or as a file names it: only the bare "https://name". */
    fun site(s: String?): String? = s?.takeIf { it.length <= 270 && page(it) != null && siteOf(it) == it }

    /** Path and question of an address, without a last "/". */
    fun route(u: URI): String { var p = u.rawPath.orEmpty().ifEmpty { "/" }; if (p.length > 1) p = p.removeSuffix("/"); return p + (u.rawQuery?.let { "?$it" } ?: "") }

    /** Whether the page of [c] may go to [url]: the same page (or its other address) on one of its websites. */
    fun allows(c: WebChannel, sites: Collection<String>, url: String): Boolean {
        val u = page(url) ?: return false; val own = page(c.url) ?: return false
        return "https://" + u.host.lowercase(Locale.ROOT) in sites && (route(u) == route(own) || c.alt.isNotEmpty() && route(u) == c.alt)
    }

    fun titleOk(t: String) = t.isNotBlank() && t.length <= MAX_TITLE && t.none { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() && it != '\u200E' && it != '\u200F' }

    private fun path(v: String): String? = if (!v.startsWith("/") || v.startsWith("//") || '?' in v) null else page("https://example.invalid$v")?.let { route(it) }

    /** The file's text; throws when it is too big or no text. */
    fun text(bytes: ByteArray): String {
        if (bytes.size > MAX_BYTES) throw WebProblem(WebProblem.Kind.TOO_BIG)
        return runCatching { Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString() }.getOrNull() ?: throw WebProblem(WebProblem.Kind.NOT_WEB)
    }

    /** Reads a list of web pages. Everything in it must be understood: a line that isn't stops the import and is named by its number. */
    fun read(text: String, newId: () -> String): WebFile {
        val out = ArrayList<WebChannel>(); val sites = LinkedHashSet<String>(); val seen = HashSet<String>()
        var stage = 0; var title: String? = null; var titleAt = 0; var frame = ""; var alt = ""
        fun bad(kind: WebProblem.Kind, line: Int): Nothing = throw WebProblem(kind, line)
        text.removePrefix("\uFEFF").lineSequence().forEachIndexed { i, raw ->
            val l = raw.trim(); val n = i + 1
            fun value() = l.substringAfter(':').trim()
            when {
                l.isEmpty() -> Unit
                stage == 0 -> { if (l != "#EXTM3U") bad(WebProblem.Kind.NOT_WEB, n); stage = 1 }
                stage == 1 -> { if (l != WEB) bad(WebProblem.Kind.NOT_WEB, n); stage = 2 }
                l.startsWith("#ONAIR-ORIGIN:") -> {
                    if (title != null || out.isNotEmpty() || sites.size >= MAX_FILE_SITES) bad(WebProblem.Kind.BAD_LINE, n)
                    sites += site(value()) ?: bad(WebProblem.Kind.BAD_ADDRESS, n)
                }
                l.startsWith("#EXTINF:") -> {
                    if (title != null) bad(WebProblem.Kind.NO_ADDRESS, titleAt)
                    val comma = l.indexOf(','); val t = if (comma > 7) l.substring(comma + 1).trim() else ""
                    if (!titleOk(t)) bad(WebProblem.Kind.BAD_LINE, n)
                    title = t; titleAt = n
                }
                l.startsWith("#ONAIR-FRAME:") -> { if (title == null || frame.isNotEmpty()) bad(WebProblem.Kind.BAD_LINE, n); frame = path(value()) ?: bad(WebProblem.Kind.BAD_ADDRESS, n) }
                l.startsWith("#ONAIR-ALT:") -> { if (title == null || alt.isNotEmpty()) bad(WebProblem.Kind.BAD_LINE, n); alt = path(value()) ?: bad(WebProblem.Kind.BAD_ADDRESS, n) }
                l.startsWith("# ") || l == "#" -> Unit
                l.startsWith("#") -> bad(WebProblem.Kind.BAD_LINE, n)
                else -> {
                    val t = title ?: bad(WebProblem.Kind.BAD_LINE, n)
                    if (page(l) == null) bad(WebProblem.Kind.BAD_ADDRESS, n)
                    if (!seen.add(l)) bad(WebProblem.Kind.DOUBLE, n)
                    if (out.size >= MAX_CHANNELS) bad(WebProblem.Kind.TOO_MANY, n)
                    out += WebChannel(newId(), t, l, frame, alt); title = null; frame = ""; alt = ""
                }
            }
        }
        if (stage < 2) bad(WebProblem.Kind.NOT_WEB, 0)
        if (title != null) bad(WebProblem.Kind.NO_ADDRESS, titleAt)
        if (out.isEmpty()) bad(WebProblem.Kind.EMPTY, 0)
        return WebFile(sites.toList(), out)
    }
}
