package com.israeliradio.app.web

import java.net.URI
import java.util.Locale
import kotlinx.serialization.Serializable

/**
 * What makes a channel's link a web page: the channel is shown by its website's own player, inside the app.
 * [frame]: the path of the player's frame on the page; [alt]: another address the page may go to by itself;
 * [sites]: further websites the page may lead to. All three are only hints from your list, and mostly empty.
 */
@Serializable
data class WebPage(val frame: String = "", val alt: String = "", val sites: List<String> = emptyList(), /** the list doesn't say that it is a page: its answer looked like one */ val guessed: Boolean = false) {
    override fun toString() = "WebPage"
}

/** What addresses are taken, and where a page may lead. Text work only: nothing here goes online. */
object WebRules {
    const val MAX_URL = 4096
    /** Further websites a file may name. */
    const val MAX_SITES = 12
    private val HOST = Regex("([a-z0-9-]+\\.)+[a-z][a-z0-9-]{0,61}[a-z0-9]")
    private val LOCAL = listOf(".local", ".localhost", ".internal", ".home.arpa", ".lan", ".onion")

    /** The address when it is one that can be opened as a page: a public website over https, and nothing hidden in it. */
    fun page(s: String): URI? {
        if (!s.startsWith("https://", true) || s.length > MAX_URL || s.any { it !in '!'..'~' }) return null
        val u = runCatching { URI(s) }.getOrNull() ?: return null
        val h = u.host?.lowercase(Locale.ROOT) ?: return null
        if (u.rawUserInfo != null || u.port !in -1..65535) return null
        if (h.length > 253 || !HOST.matches(h) || LOCAL.any { h.endsWith(it) }) return null
        return u
    }

    /** An address as a list has it, in the form that is opened: "http://" becomes "https://" (a page over a plain connection could be changed on its way). */
    fun tidy(s: String): String? {
        val t = s.trim().let { if (it.startsWith("http://", true)) "https://" + it.substring(7) else it }
            .let { x -> buildString { for (c in x) if (c in '!'..'~' && c !in "\"<>\\^`{|}") append(c) else for (b in c.toString().toByteArray()) append("%%%02X".format(b)) } }
        return t.takeIf { page(it) != null }
    }

    /** "https://example.org" of an address; "" when it isn't one. */
    fun siteOf(url: String): String = page(url)?.let { "https://" + it.host.lowercase(Locale.ROOT) + if (it.port > 0 && it.port != 443) ":${it.port}" else "" }.orEmpty()

    /** A website as a file names it: only the bare "https://name". */
    fun site(s: String?): String? = s?.trim()?.removeSuffix("/")?.takeIf { it.length <= 270 && page(it) != null && siteOf(it).equals(it, true) }?.let(::siteOf)

    /** A path as a file names it ("/live/player"), without a last "/". */
    fun path(v: String): String? = v.trim().let { if (!it.startsWith("/") || it.startsWith("//") || '?' in it || '#' in it) null else page("https://example.org$it")?.let(::route) }

    /** Path and question of an address, without a last "/". */
    fun route(u: URI): String { var p = u.rawPath.orEmpty().ifEmpty { "/" }; if (p.length > 1) p = p.removeSuffix("/"); return p + (u.rawQuery?.let { "?$it" } ?: "") }

    /** The websites the channel's page belongs to. */
    fun sites(url: String, p: WebPage): List<String> = (listOf(siteOf(url)) + p.sites).filter { it.isNotEmpty() }.distinct()

    /** "www.example.co.uk" and "live.example.co.uk" are one website: the last parts of the name are the same. */
    private fun home(host: String): String { val p = host.lowercase(Locale.ROOT).split('.'); val short = p.size >= 3 && p[p.size - 2].length <= 3 && p.last().length == 2; return p.takeLast(if (short) 3 else 2).joinToString(".") }
    fun sameHome(a: String, b: String): Boolean { val x = page(a)?.host ?: return false; val y = page(b)?.host ?: return false; return home(x) == home(y) }

    /**
     * Whether the page itself may go to [to]. While it is [opening], its website may lead on: it knows where the
     * channel lives today. Once it is there it stays there; only its own website may load itself anew.
     */
    fun mayGo(own: String, p: WebPage, to: String, opening: Boolean): Boolean {
        val u = page(to) ?: return false
        if (opening || sameHome(own, to)) return true
        return siteOf(to) in p.sites && (p.alt.isEmpty() || route(u) == p.alt || route(u) == page(own)?.let(::route))
    }
}
