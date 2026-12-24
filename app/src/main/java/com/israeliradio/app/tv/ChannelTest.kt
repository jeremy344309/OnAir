package com.israeliradio.app.tv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit

/** One link that was tried. [ok] means a piece of the broadcast really arrived. */
data class LinkResult(val channel: TvChannel, val source: Int, val ok: Boolean)

/** "Test all channels": opens every link just far enough to see that the broadcast comes, on your own connection. */
class ChannelTest(http: OkHttpClient) {
    private val http = http.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()

    suspend fun run(channels: List<TvChannel>, onDone: (LinkResult) -> Unit) = coroutineScope {
        val gate = Semaphore(4)
        channels.flatMap { c -> c.sources.indices.map { c to it } }.map { (c, i) -> async { gate.withPermit { onDone(LinkResult(c, i, works(c.sources[i]))) } } }.awaitAll()
        Unit
    }

    private suspend fun works(s: TvSource): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            var url = s.url
            // The link, one of its versions, then one piece of it.
            repeat(4) {
                val (text, bytes) = fetch(url, s) ?: return@runCatching false
                if (text == null) return@runCatching bytes > 0
                url = nextLink(text, url) ?: return@runCatching false
            }
            false
        }.getOrDefault(false)
    }

    /** A playlist's text, or (null, bytes) for anything else; null when it isn't there. */
    private fun fetch(url: String, s: TvSource): Pair<String?, Int>? {
        val req = Request.Builder().url(url).apply { s.userAgent?.let { header("User-Agent", it) }; s.referrer?.let { header("Referer", it) } }.build()
        return http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            val src = r.body?.source() ?: return null
            src.request(64 * 1024)
            val head = src.buffer.clone().readByteArray(minOf(src.buffer.size, 512 * 1024))
            if (String(head, 0, minOf(head.size, 64), Charsets.UTF_8).trimStart('\uFEFF', ' ', '\r', '\n').startsWith("#EXTM3U")) {
                src.request(1024 * 1024); String(src.buffer.clone().readByteArray(minOf(src.buffer.size, 1024 * 1024)), Charsets.UTF_8) to head.size
            } else null to head.size
        }
    }

    companion object {
        /** From an HLS playlist: its first version, or else its newest piece. */
        fun nextLink(playlist: String, base: String): String? {
            val lines = playlist.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            val master = lines.any { it.startsWith("#EXT-X-STREAM-INF") }
            val link = (if (master) lines.firstOrNull { !it.startsWith("#") } else lines.lastOrNull { !it.startsWith("#") }) ?: return null
            return runCatching { URI(base).resolve(link.replace(" ", "%20")).toString() }.getOrNull()
        }
    }
}
