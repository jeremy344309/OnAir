package com.israeliradio.app.playback

import android.content.Context
import com.israeliradio.app.data.Station
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * Remembers which stream link last worked for each station, so the next start skips links
 * that failed before.
 */
class StreamMemory(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("stream_memory", Context.MODE_PRIVATE)

    fun lastGood(stationId: String): String? = prefs.getString(stationId, null)

    fun remember(stationId: String, link: String) {
        if (!com.israeliradio.app.data.Quiet.on && prefs.getString(stationId, null) != link) prefs.edit().putString(stationId, link).apply()
    }

    /** [candidates] reordered so the link that worked last time comes first. */
    fun order(stationId: String, candidates: List<String>): List<String> {
        val good = lastGood(stationId) ?: return candidates
        return if (good in candidates) listOf(good) + (candidates - good) else candidates
    }
}

/**
 * Makes switching between favorites faster by doing the slow parts ahead of time:
 *  - turns playlist / TuneIn links into real stream links (cached by [StreamResolver]),
 *  - looks up each stream server's address (DNS),
 *  - for stations that stream in small chunks (HLS, e.g. Kan), opens the secure connection
 *    by fetching the tiny playlist file, so the player can reuse that connection.
 * Audio itself is never downloaded here.
 */
class StreamWarmer(
    baseClient: OkHttpClient,
    private val resolver: StreamResolver,
    private val memory: StreamMemory,
) {
    private val http = baseClient.newBuilder().callTimeout(6, TimeUnit.SECONDS).build()
    @Volatile private var lastRun = 0L

    suspend fun warm(stations: List<Station>, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastRun < 3 * 60_000L) return
        lastRun = now
        val gate = Semaphore(3)
        coroutineScope {
            stations.take(12).map { st ->
                async(Dispatchers.IO) { gate.withPermit { runCatching { warmOne(st) } } }
            }.awaitAll()
        }
    }

    private suspend fun warmOne(st: Station) {
        val first = memory.order(st.id, st.streams).firstOrNull() ?: return
        val url = resolver.resolve(first)
        val host = url.toHttpUrlOrNull()?.host ?: return
        withContext(Dispatchers.IO) {
            runCatching { InetAddress.getAllByName(host) }
            if (url.substringBefore('?').endsWith(".m3u8")) {
                runCatching {
                    // A playlist is a few KB; stop early if the link sends something else (e.g. audio).
                    http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                        r.body?.byteStream()?.use { input ->
                            val buf = ByteArray(16 * 1024)
                            var total = 0
                            while (total < 256 * 1024) { val n = input.read(buf); if (n < 0) break; total += n }
                        }
                    }
                }
            }
        }
    }

    /**
     * Which of [stations] don't answer. A station counts as failing only if its server clearly says
     * no (an error page, no such server) while others in the same list do answer: with a bad
     * connection everything fails, and then nothing is judged.
     */
    private val checked = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Boolean>>()

    suspend fun failing(stations: List<Station>): Set<String> {
        val gate = Semaphore(6)
        val results = coroutineScope {
            stations.map { st -> async(Dispatchers.IO) { gate.withPermit { 
                val known = checked[st.id]?.takeIf { android.os.SystemClock.elapsedRealtime() - it.first < 6 * 3600_000L }
                st.id to (if (known != null) known.second else {
                    // The first link that answers is enough.
                    var r: Boolean? = false
                    for (l in st.streams.take(2)) { val a = answers(l); if (a == true) { r = true; break }; if (a == null) r = null }
                    if (r != null) checked[st.id] = android.os.SystemClock.elapsedRealtime() to r
                    r
                })
            } } }.awaitAll()
        }
        if (results.count { it.second == true } * 3 < stations.size) return emptySet()
        return results.filter { it.second == false }.map { it.first }.toSet()
    }

    /** true: audio or a playlist; false: refused, gone, or a web page; null: can't tell. */
    private suspend fun answers(link: String): Boolean? = withContext(Dispatchers.IO) {
        try {
            val url = resolver.resolve(link)
            if (com.israeliradio.app.data.TuneInClient.isTuneIn(url)) return@withContext false
            http.newCall(Request.Builder().url(url).header("Icy-MetaData", "0").build()).execute().use { r ->
                val type = r.header("Content-Type").orEmpty()
                when {
                    r.code in setOf(401, 403, 404, 410, 451, 502, 503) -> false
                    !r.isSuccessful -> null
                    type.startsWith("text/html") -> false
                    else -> r.body?.source()?.request(1) == true
                }
            }
        } catch (_: java.net.UnknownHostException) { false } catch (_: java.net.ConnectException) { false } catch (_: Exception) { null }
    }
}
