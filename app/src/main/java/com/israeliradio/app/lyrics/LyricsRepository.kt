package com.israeliradio.app.lyrics

import com.israeliradio.app.Diag
import com.israeliradio.app.songinfo.Gates
import com.israeliradio.app.songinfo.HttpStatus
import com.israeliradio.app.songinfo.PoliteGate
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.songinfo.artistsMatch
import com.israeliradio.app.songinfo.crossScriptArtistMatch
import com.israeliradio.app.songinfo.titlesMatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Finds a song's words in LRCLIB (lrclib.net), a free, open lyrics library made for players like
 * this one. Only the artist, title and length are sent. Answers are kept on the phone.
 *
 * Times are used only when they belong to a recording of the same length as the one playing:
 * a live version or a video cut has other times, and words that run ahead or behind are worse
 * than words that stand still.
 */
class LyricsRepository(baseClient: OkHttpClient, private val dir: File, private val userAgent: String) {
    private val http = baseClient.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable private data class Kept(val at: Long, val lyrics: Lyrics? = null)

    /** One answer of the library. */
    data class Record(val title: String, val artist: String, val duration: Double, val synced: String?, val plain: String?, val instrumental: Boolean)

    private fun file(song: SongInfo, seconds: Double?) = File(dir, (song.key + "|" + song.titleHe.orEmpty() + "|" + song.titleEn.orEmpty() + "|" + (seconds?.toInt() ?: 0)).hashCode().toUInt().toString(16) + "_" + song.key.length + ".json")

    /**
     * The song's words, or null when the library doesn't have them. [seconds]: the length of the
     * recording playing, when known. Throws when the library can't be reached.
     */
    suspend fun find(song: SongInfo, seconds: Double?, ownFile: Boolean = false): Lyrics? = if (song.guessed) null else withContext(Dispatchers.IO) {
        val f = file(song, seconds)
        val kept = runCatching { json.decodeFromString(Kept.serializer(), f.readText()) }.getOrNull()
        val age = kept?.let { System.currentTimeMillis() - it.at } ?: Long.MAX_VALUE
        if (kept != null && age in 0 until (if (kept.lyrics?.synced == true) 180L else if (kept.lyrics != null) 30L else 5L) * 24 * 3600_000) return@withContext kept.lyrics
        val found = try { choose(records(song, seconds), seconds) } catch (e: java.io.IOException) { if (kept?.lyrics != null) return@withContext kept.lyrics else throw e }
        // (Names of your own files are never written down.)
        Diag.log("lyrics", (if (ownFile || song.ownFile) "a file of yours: " else "${song.artist} – ${song.title}: ") + when { found == null -> "none"; found.synced -> "with times (${found.duration.toInt()} s)"; found.instrumental -> "instrumental"; else -> "without times" })
        runCatching {
            dir.mkdirs()
            f.writeText(json.encodeToString(Kept.serializer(), Kept(System.currentTimeMillis(), found)))
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(400)?.forEach { it.delete() }
        }
        found
    }

    private suspend fun records(song: SongInfo, seconds: Double?): List<Record> {
        val names = listOf(song.artist to song.title, song.artistEn to song.titleEn, song.artistHe to song.titleHe, song.artistEn to song.titleHe)
            .mapNotNull { (a, t) -> if (a.isNullOrBlank() || t.isNullOrBlank()) null else a to clean(t) }.distinct()
        val titles = listOfNotNull(song.title, song.titleEn, song.titleHe)
        val artists = listOfNotNull(song.artist, song.artistEn, song.artistHe)
        fun fits(r: Record) = titles.any { titlesMatch(it, r.title) } && artists.any { artistsMatch(it, r.artist) || crossScriptArtistMatch(it, r.artist) }
        val out = ArrayList<Record>()
        for ((a, t) in names) {
            // The exact recording first (the library compares the length itself, ±2 s).
            if (seconds != null) one("get", mapOf("artist_name" to a, "track_name" to t, "duration" to seconds.toInt().toString()))?.takeIf(::fits)?.let { out += it }
            if (out.any { it.synced != null && near(it, seconds) }) break
            out += many(mapOf("track_name" to t, "artist_name" to firstArtist(a))).filter(::fits)
            if (out.any { it.synced != null && (seconds == null || near(it, seconds)) }) break
        }
        return out
    }

    private fun near(r: Record, seconds: Double?) = seconds != null && abs(r.duration - seconds) <= SAME_LENGTH_S

    private suspend fun one(path: String, params: Map<String, String>): Record? = try { (ask(path, params) as? JsonObject)?.let(::record) } catch (e: HttpStatus) { if (e.code == 404) null else throw e }
    private suspend fun many(params: Map<String, String>): List<Record> = (ask("search", params) as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(::record) }.orEmpty()

    private suspend fun ask(path: String, params: Map<String, String>) = Gates.lrclib.run {
        val url = "https://lrclib.net/api/$path".toHttpUrl().newBuilder().apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        http.newCall(Request.Builder().url(url).header("User-Agent", userAgent).build()).execute().use { r ->
            if (!r.isSuccessful) throw HttpStatus(r.code, PoliteGate.parseRetryAfter(r.header("Retry-After")))
            json.parseToJsonElement(r.body?.string() ?: throw java.io.IOException("empty"))
        }
    }

    companion object {
        /** How far apart two lengths may be and still be the same recording. */
        const val SAME_LENGTH_S = 2.5

        private fun JsonObject.p(k: String) = this[k] as? JsonPrimitive
        fun record(o: JsonObject): Record? { return Record(
            title = o.p("trackName")?.contentOrNull ?: o.p("name")?.contentOrNull ?: return null,
            artist = o.p("artistName")?.contentOrNull ?: return null,
            duration = o.p("duration")?.doubleOrNull ?: 0.0,
            synced = o.p("syncedLyrics")?.contentOrNull?.takeIf { it.isNotBlank() },
            plain = o.p("plainLyrics")?.contentOrNull?.takeIf { it.isNotBlank() },
            instrumental = o.p("instrumental")?.booleanOrNull == true,
        ) }

        private fun clean(t: String) = t.replace(Regex("\\s*[(\\[](feat|ft|with)\\.?\\s[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE), "").trim()
        private fun firstArtist(a: String) = a.split(Regex("\\s*,\\s*|\\s+(feat|ft)\\.?\\s+", RegexOption.IGNORE_CASE)).first()

        /**
         * The best of several answers. With times: only of a recording as long as the one playing.
         * Without a known length: only when at least two answers agree on the length (the album
         * version; a single odd one could be a live or video cut). Otherwise the words alone.
         */
        fun choose(all: List<Record>, seconds: Double?): Lyrics? {
            val timed = all.filter { it.synced != null && it.duration > 0 }
            val best = if (seconds != null) timed.filter { abs(it.duration - seconds) <= SAME_LENGTH_S }.minByOrNull { abs(it.duration - seconds) }
                else timed.map { r -> r to timed.count { abs(it.duration - r.duration) <= 2.0 } }.filter { it.second >= 2 }.maxByOrNull { it.second }?.first
            if (best != null) {
                val lines = Lyrics.parseLrc(best.synced!!)
                if (lines.count { it.text.isNotEmpty() } >= 2) return Lyrics(lines, best.plain, duration = best.duration)
            }
            (all.firstOrNull { it.plain != null && (seconds == null || abs(it.duration - seconds) <= 15) } ?: all.firstOrNull { it.plain != null })?.let { return Lyrics(plain = it.plain, duration = it.duration) }
            return if (all.isNotEmpty() && all.all { it.instrumental }) Lyrics(instrumental = true) else null
        }
    }
}
