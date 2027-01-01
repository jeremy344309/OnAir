package com.israeliradio.app.web

import java.net.URI
import java.util.Locale

/**
 * A link to a video, a Short, a live broadcast or a playlist on YouTube. Text work only: nothing here goes online,
 * and the app itself has no such links. They come from you (pasted, shared, or in your channel list).
 */
data class YouTubeLink(val video: String?, val list: String? = null, /** where to begin, in seconds */ val start: Int = 0, /** a video higher than wide */ val tall: Boolean = false) {
    /** What is remembered about it hangs on this. */
    val key: String get() = video ?: "list:$list"
    /** The address of YouTube's own page for it. */
    val address: String get() = if (video == null) "$SITE/playlist?list=$list" else "$SITE/watch?v=$video" + (if (list != null) "&list=$list" else "") + if (start > 0) "&t=${start}s" else ""
    override fun toString() = "YouTubeLink"

    companion object {
        private const val SITE = "https://www.youtube.com"
        private val HOSTS = setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com", "www.youtube-nocookie.com", "youtube-nocookie.com")
        private val VIDEO = Regex("[A-Za-z0-9_-]{11}"); private val LIST = Regex("[A-Za-z0-9_-]{2,80}")
        private val TIME = Regex("(?:(\\d{1,3})h)?(?:(\\d{1,4})m)?(?:(\\d{1,6})s?)?")
        private val ADDRESS = Regex("(?:https?://)?(?:[A-Za-z0-9-]+\\.)*(?:youtube\\.com|youtube-nocookie\\.com|youtu\\.be)/[^\\s\"'<>]+", RegexOption.IGNORE_CASE)

        /** The first such link in a text, as another app shares it ("Look at this: https://…"). */
        fun inText(s: String): YouTubeLink? = ADDRESS.findAll(s.take(4_000)).firstNotNullOfOrNull { m -> if (m.range.first > 0 && s[m.range.first - 1].let { it.isLetterOrDigit() || it in "/.-@_=" }) null else of(m.value.trimEnd('.', ',', ')', ';', '!')) }

        /** [address] as such a link; null: it is something else (also when it only looks like one). */
        fun of(address: String): YouTubeLink? {
            val t = address.trim(); if (t.length > 2_000) return null
            val u = runCatching { URI(if ("://" in t) t else "https://$t") }.getOrNull() ?: return null
            if (u.scheme?.lowercase(Locale.ROOT) !in listOf("https", "http") || u.rawUserInfo != null || u.port != -1) return null
            val host = u.host?.lowercase(Locale.ROOT) ?: return null; val path = u.rawPath.orEmpty().trim('/').split('/')
            val asked = HashMap<String, String>()
            for (p in u.rawQuery.orEmpty().split('&')) { val k = p.substringBefore('='); val v = p.substringAfter('=', ""); if (k.isEmpty()) continue; val was = asked.put(k, v); if (was != null && was != v && k in listOf("v", "list")) return null }
            val first = path.firstOrNull().orEmpty().lowercase(Locale.ROOT)
            val id = when {
                host == "youtu.be" -> if (path.size == 1) path[0] else return null
                host !in HOSTS -> return null
                first == "watch" -> asked["v"] ?: return null
                first in listOf("shorts", "live", "embed", "v") && path.size >= 2 -> path[1]
                first == "playlist" -> null
                else -> return null
            }
            // (A player of a whole list is "embed/videoseries".)
            val whole = id == null || first == "embed" && id == "videoseries"
            if (!whole && !VIDEO.matches(id!!)) return null
            val list = asked["list"]?.takeIf(LIST::matches); if (whole && list == null) return null
            return YouTubeLink(if (whole) null else id, list, seconds(asked["t"] ?: asked["start"]), first == "shorts")
        }

        /** "90", "90s" and "1m30s" are the same moment. */
        fun seconds(t: String?): Int {
            val m = TIME.matchEntire(t?.trim()?.lowercase(Locale.ROOT).orEmpty()) ?: return 0; fun n(i: Int) = m.groupValues[i].toIntOrNull() ?: 0
            return (n(1) * 3600 + n(2) * 60 + n(3)).coerceIn(0, 360_000)
        }

        /** The video's name in the line YouTube's app shares with it: what stands between the quotation marks, in any language. */
        fun nameIn(subject: String?): String = subject?.let { Regex("[\"“”„«](.{1,200})[\"“”»]").find(it)?.groupValues?.get(1) }?.trim().orEmpty()

        /** YouTube's page with what it finds for some words. */
        fun search(words: String): String = "$SITE/results?search_query=" + java.net.URLEncoder.encode(words.trim().take(200), "UTF-8")
        const val TERMS = "$SITE/t/terms"
        const val PRIVACY = "https://policies.google.com/privacy"
        /** Where a link inside the player may lead to. */
        fun isOurs(address: String): Boolean { val u = runCatching { URI(address) }.getOrNull() ?: return false; val h = u.host?.lowercase(Locale.ROOT) ?: return false; return u.scheme == "https" && u.rawUserInfo == null && (h in HOSTS || h == "youtu.be" || h == "google.com" || h.endsWith(".google.com") || h.endsWith(".youtube.com")) }
    }
}
