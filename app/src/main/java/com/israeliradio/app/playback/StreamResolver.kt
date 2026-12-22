package com.israeliradio.app.playback

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Turns .pls / .m3u playlist links (common in station directories) into direct stream URLs. */
class StreamResolver(baseClient: OkHttpClient, private val tuneIn: com.israeliradio.app.data.TuneInClient? = null) {
    private val http = baseClient.newBuilder().callTimeout(6, TimeUnit.SECONDS).build()

    fun needsResolving(url: String): Boolean {
        val path = url.substringBefore('?').lowercase()
        return path.endsWith(".pls") || path.endsWith(".m3u") || path.endsWith(".asx")
    }

    suspend fun resolve(link: String): String {
        var url = link
        if (com.israeliradio.app.data.TuneInClient.isTuneIn(link)) {
            val (id, n) = com.israeliradio.app.data.TuneInClient.parseLink(link)
            val urls = runCatching { tuneIn?.streams(id) }.getOrNull().orEmpty()
            url = urls.getOrNull(n) ?: urls.lastOrNull() ?: return link
        }
        if (!needsResolving(url)) return url
        cache[url]?.takeIf { System.currentTimeMillis() - it.second < 10 * 60_000L }?.let { return it.first }
        val playlist = url
        return withContext(Dispatchers.IO) {
            runCatching {
                http.newCall(Request.Builder().url(playlist).build()).execute().use { r ->
                    val text = r.body?.string().orEmpty().take(20_000)
                    // A ".m3u" that is really an HLS playlist: play the playlist itself as HLS.
                    if (text.contains("#EXT-X-")) { markHls(playlist); return@use playlist }
                    parsePlaylist(text)?.also { cache[playlist] = it to System.currentTimeMillis() } ?: playlist
                }
            }.getOrDefault(playlist)
        }
    }

    /** Forget a cached link (e.g. after it failed to play). */
    fun forget(link: String) {
        cache.clear()
        if (com.israeliradio.app.data.TuneInClient.isTuneIn(link)) tuneIn?.forget(com.israeliradio.app.data.TuneInClient.parseLink(link).first)
    }

    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()

    companion object {
        private val hlsLinks = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
        /** Links known to be HLS even without ".m3u8" in them (from the playlist or the directory). */
        fun markHls(url: String) { if (hlsLinks.size < 5000) hlsLinks += url }
        fun isKnownHls(url: String): Boolean = url in hlsLinks

        fun parsePlaylist(text: String): String? {
            for (raw in text.lineSequence()) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val v = if (line.contains("=") && line.lowercase().startsWith("file")) line.substringAfter("=").trim() else line
                Regex("https?://[^\\s\"'<>]+").find(v)?.let { return it.value }
            }
            return null
        }
    }
}
