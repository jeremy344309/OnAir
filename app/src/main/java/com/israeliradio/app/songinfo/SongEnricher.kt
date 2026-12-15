package com.israeliradio.app.songinfo

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Looks up details for a song from free public music databases:
 *  - Apple iTunes: album art, album, year (Deezer as a fallback)
 *  - MusicBrainz: lyricist / composer, year
 *  - Hebrew or English Wikipedia: lyricist / composer for well-known songs
 * Every step is optional; failures are ignored and results are cached on the phone.
 */
class SongEnricher(context: Context, baseClient: OkHttpClient, private val userAgent: String) {
    private val http = baseClient.newBuilder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val cacheFile = File(context.filesDir, "song_cache_v6.json") // bump the version when lookup rules change

    /** Looks up an artist's Hebrew name (set by the app; uses Wikipedia/Wikidata). */
    var hebrewName: (suspend (String) -> String?)? = null
    /** Hebrew names of the credited artists that could be found (some may be missing). */
    var hebrewNames: (suspend (String) -> List<Pair<String, String?>>)? = null
    private val cache = LinkedHashMap<String, SongInfo>(256, 0.75f, true)
    private val cacheLock = Mutex()
    private var loaded = false

    // Polite pacing: MusicBrainz allows ~1 request/second, iTunes ~20/minute.
    private val mbLock = Mutex()
    private var mbLast = 0L
    private val itunesLock = Mutex()
    private var itunesLast = 0L

    private suspend fun get(url: String, ua: String = userAgent, extra: Map<String, String> = emptyMap()): String = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(url).header("User-Agent", ua).header("Accept", "application/json")
        extra.forEach { (k, v) -> b.header(k, v) }
        val req = b.build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw HttpStatus(r.code)
            r.body?.string() ?: ""
        }
    }

    private suspend fun paced(lock: Mutex, minGapMs: Long, lastRef: () -> Long, setLast: (Long) -> Unit, block: suspend () -> String): String =
        lock.withLock {
            val wait = minGapMs - (System.currentTimeMillis() - lastRef())
            if (wait > 0) delay(wait)
            try { block() } finally { setLast(System.currentTimeMillis()) }
        }

    private suspend fun mb(url: String) = paced(mbLock, 1_100, { mbLast }, { mbLast = it }) { get(url) }
    private suspend fun itunes(url: String) = paced(itunesLock, 3_200, { itunesLast }, { itunesLast = it }) { get(url) }

    // ------------------------------------------------------------ cache

    private suspend fun loadCache() = cacheLock.withLock {
        if (loaded) return@withLock
        loaded = true
        // Results saved under older lookup rules are dropped (e.g. songs saved before Hebrew titles were found).
        runCatching {
            cacheFile.parentFile?.listFiles { f -> f.name.startsWith("song_cache_v") && f.name != cacheFile.name }?.forEach { it.delete() }
        }
        runCatching {
            if (cacheFile.exists()) {
                val list = json.decodeFromString(ListSerializer(SongInfo.serializer()), cacheFile.readText())
                list.forEach { cache[it.key] = it }
            }
        }
    }

    private suspend fun saveCache(info: SongInfo) = cacheLock.withLock {
        cache[info.key] = info
        while (cache.size > 600) cache.remove(cache.keys.first())
        val snapshot = cache.values.toList()
        withContext(Dispatchers.IO) {
            runCatching {
                val tmp = File(cacheFile.parentFile, cacheFile.name + ".tmp")
                tmp.writeText(json.encodeToString(ListSerializer(SongInfo.serializer()), snapshot))
                tmp.renameTo(cacheFile)
            }
        }
    }

    suspend fun cached(raw: RawSong): SongInfo? {
        loadCache()
        return cacheLock.withLock { cache[raw.key] }
    }

    // ------------------------------------------------------------ lookup

    /**
     * Enriches [raw], calling [onUpdate] after each step that adds something,
     * so the screen fills in progressively. Returns the final result.
     */
    /** @param israeli the station is Israeli (only then is an English-letters song checked for a Hebrew original) */
    suspend fun enrich(raw: RawSong, base: SongInfo? = null, israeli: Boolean = false, fresh: Boolean = false, onUpdate: (SongInfo) -> Unit): SongInfo {
        // Asked for by the listener (tap on the song): look the missing parts up again, starting
        // from what we already have so nothing disappears (and nothing good is lost if offline).
        var previous: SongInfo? = null
        if (fresh) {
            loadCache()
            previous = cacheLock.withLock { cache[raw.key] }
            artistTitles.clear()
        }
        // An earlier lookup that hit a network problem was saved unfinished: continue from it.
        if (previous == null) previous = cached(raw)?.takeIf { !it.complete }
        cached(raw)?.takeIf { it.complete && !fresh }?.let { c ->
            // Details already known from the recognition (e.g. Shazam's cover) fill any gaps.
            val merged = if (base == null) c else c.copy(
                album = c.album ?: base.album, year = c.year ?: base.year,
                artworkUrl = c.artworkUrl ?: base.artworkUrl, genre = c.genre ?: base.genre,
            )
            onUpdate(merged); return merged
        }

        var info = base ?: previous ?: SongInfo(
            artist = raw.artist,
            title = raw.title,
            artistHe = raw.artist.takeIf { hasHebrew(it) },
            artistEn = raw.artist.takeIf { !hasHebrew(it) },
            titleHe = raw.title.takeIf { hasHebrew(it) },
            titleEn = raw.title.takeIf { !hasHebrew(it) },
        )
        onUpdate(info)

        // 0) A Hebrew song the station sent in English letters (Kan: "Ahuva Ozeri – Mealay Dmama"):
        //    find the Hebrew original and look everything else up with it.
        var query = raw
        (if (israeli) runCatching { hebrewOriginal(raw) }.getOrNull() else null)?.let { (heArtist, heTitle) ->
            info = info.copy(artistHe = heArtist, titleHe = heTitle, artistEn = info.artistEn ?: raw.artist, titleEn = info.titleEn ?: raw.title)
            query = RawSong(heArtist, heTitle)
            com.israeliradio.app.Diag.log("song", "Hebrew original of ${raw.artist} – ${raw.title}: $heArtist – $heTitle")
            onUpdate(info)
        }

        // 1) Album art, album, year from iTunes (Deezer fallback).
        var troubled = false
        val itunes = attempt { itunesLookup(query) }
        val deezer = if (itunes.value == null) attempt { deezerLookup(query) } else Attempt(null, false)
        val catalog = itunes.value ?: deezer.value
        if (catalog == null && (itunes.failed || deezer.failed)) troubled = true
        if (catalog != null) {
            // The catalog's pick is the original release; it replaces an album we already had only
            // when that one is a less original release (e.g. Shazam named a greatest-hits album).
            val takeAlbum = info.album == null || releaseTier(catalog.album) < releaseTier(info.album)
            info = info.copy(
                album = if (takeAlbum) catalog.album else info.album,
                isSingle = if (takeAlbum) catalog.isSingle else info.isSingle,
                albumYear = if (takeAlbum) catalog.albumYear else info.albumYear,
                year = listOfNotNull(info.year, catalog.year).minOrNull(),
                artworkUrl = if (takeAlbum) catalog.artworkUrl ?: info.artworkUrl else info.artworkUrl ?: catalog.artworkUrl,
                genre = info.genre ?: catalog.genre,
                durationMs = info.durationMs ?: catalog.durationMs,
                artistEn = info.artistEn ?: catalog.artist.takeIf { !hasHebrew(it) },
                artistHe = info.artistHe ?: catalog.artist.takeIf { hasHebrew(it) },
                titleHe = info.titleHe ?: catalog.title.takeIf { hasHebrew(it) },
                titleEn = info.titleEn ?: catalog.title.takeIf { !hasHebrew(it) && hasHebrew(raw.title).not() },
            )
            onUpdate(info)
        }

        // 2) Credits: MusicBrainz, then Wikipedia.
        val alt = if (hasHebrew(raw.artist)) info.artistEn else info.artistHe
        val mbTry = attempt { musicBrainzCredits(query, alt) }
        var credits = mbTry.value
        var wikiFailed = false
        if (credits == null || !credits.hasCredits) {
            val wikiTry = attempt { wikipediaCredits(query, alt, info.isHebrewSong) }
            wikiFailed = wikiTry.failed
            val wiki = wikiTry.value
            if (wiki != null) credits = mergeCredits(credits, wiki)
        }
        if ((credits == null || !credits.hasCredits) && (mbTry.failed || wikiFailed)) troubled = true
        if (credits != null) {
            // Keep credits found earlier if this lookup came back with fewer (e.g. a refresh while a site was down).
            val keepOld = !credits.hasCredits
            info = info.copy(
                lyricists = if (keepOld) info.lyricists else credits.lyricists,
                composers = if (keepOld) info.composers else credits.composers,
                writers = if (keepOld) info.writers else credits.writers,
                year = listOfNotNull(info.year, credits.year).minOrNull(),
                album = info.album ?: credits.album,
                artistHe = info.artistHe ?: credits.artistName?.takeIf { hasHebrew(it) },
            )
        }
        // A Hebrew song whose artist came only in English (Kan sends "The High Windows"): find the Hebrew name.
        if (info.inHebrew && info.artistHe == null) {
            val en = info.artistEn ?: info.artist
            hebrewName?.let { f -> runCatching { f(en) }.getOrNull() }?.let { info = info.copy(artistHe = it) }
        }
        info = info.copy(complete = true)
        onUpdate(info)
        // A lookup that failed (offline, site down, rate limit) is not "nothing found": save it
        // unfinished so the next time this song plays the missing parts are looked up again.
        if (troubled) com.israeliradio.app.Diag.log("song", "${raw.artist} – ${raw.title}: a lookup failed; will retry next time")
        saveCache(if (troubled) info.copy(complete = false) else info)
        return info
    }

    private class Attempt<T>(val value: T?, val failed: Boolean)

    /** Runs one lookup: its result, or whether it failed for a network reason (worth retrying). */
    private suspend fun <T> attempt(block: suspend () -> T?): Attempt<T> = try {
        Attempt(block(), false)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: java.io.IOException) {
        Attempt(null, isTemporary(e))
    } catch (e: Exception) {
        Attempt(null, false)
    }

    private fun mergeCredits(a: Credits?, b: Credits): Credits = if (a == null) b else Credits(
        lyricists = a.lyricists.ifEmpty { b.lyricists },
        composers = a.composers.ifEmpty { b.composers },
        writers = a.writers.ifEmpty { b.writers },
        year = listOfNotNull(a.year, b.year).minOrNull(),
        album = a.album ?: b.album,
        artistName = a.artistName ?: b.artistName,
    )

    /** An artist's songs (title, artist line) in Apple's Israeli catalog, kept for the session. */
    private val artistTitles = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, List<Pair<String, String>>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Pair<String, String>>>?) = size > 60
    })

    /**
     * Kan sometimes sends Hebrew songs in English letters ("Ahuva Ozeri, Shay Tzabari – Mealay Dmama").
     * Finds the Hebrew names of the artists we can, lists their songs on iTunes Israel, and takes the
     * one Hebrew title whose letters fit. The Hebrew artist line comes from that iTunes track.
     */
    private suspend fun hebrewOriginal(raw: RawSong): Pair<String, String>? {
        if (hasHebrew(raw.artist) || hasHebrew(raw.title)) return null
        if (consonantSkeleton(raw.title).length < 3) return null
        val parts = hebrewNames?.invoke(raw.artist).orEmpty()
        val names = parts.mapNotNull { it.second }
        if (names.isEmpty()) return null
        for (heArtist in names.take(2)) {
            val tracks = artistTitles[heArtist] ?: run {
                val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
                    .addQueryParameter("term", heArtist).addQueryParameter("entity", "song")
                    .addQueryParameter("limit", "200").addQueryParameter("country", "IL").build().toString()
                val root = json.parseToJsonElement(itunes(url)) as? kotlinx.serialization.json.JsonObject ?: return null
                (root["results"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { e ->
                    val o = e as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
                    val t = (o["trackName"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return@mapNotNull null
                    val a = (o["artistName"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
                    t to a
                }.also { artistTitles[heArtist] = it }
            }
            val title = HebrewMatch.best(raw.title, tracks.map { it.first }) ?: continue
            // Apple often lists Israeli artists in English, so build the line from our own lookups:
            // Hebrew where found, the name as broadcast otherwise. A singer we couldn't find may be
            // spelled differently on Apple ("Shay Tzabari" / "Shai Tsabari"): try that spelling too.
            val appleNames = tracks.filter { normalizeTitle(it.first) == normalizeTitle(title) }
                .flatMap { PeopleLookup.splitArtists(it.second.replace(" & ", ", ")) }
                .filter { !hasHebrew(it) }.distinct()
            val artist = parts.map { (orig, he) ->
                he ?: appleNames.firstOrNull { a -> !a.equals(orig, true) && consonantSkeleton(a) == consonantSkeleton(orig) }
                    ?.let { spelled -> runCatching { hebrewName?.invoke(spelled) }.getOrNull()?.takeIf { hasHebrew(it) } }
                    ?: orig
            }.joinToString(", ")
            return artist to title
        }
        return null
    }

    private suspend fun itunesLookup(raw: RawSong): CatalogMatch? {
        val country = if (hasHebrew(raw.artist + raw.title)) "IL" else "US"
        val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", "${raw.artist} ${normalizeTitle(raw.title)}")
            .addQueryParameter("entity", "song")
            .addQueryParameter("limit", "15")
            .addQueryParameter("country", country)
            .build().toString()
        return ITunesParser.parse(itunes(url), raw)
    }

    private suspend fun deezerLookup(raw: RawSong): CatalogMatch? {
        val url = "https://api.deezer.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", "${raw.artist} ${normalizeTitle(raw.title)}")
            .addQueryParameter("limit", "10")
            .build().toString()
        return DeezerParser.parse(get(url), raw)
    }

    private fun luceneQuote(s: String) = "\"" + s.replace("\"", " ").replace("\\", " ").trim() + "\""

    private suspend fun musicBrainzCredits(raw: RawSong, altArtist: String?): Credits? {
        val title = raw.title.replace(Regex("\\s*[(\\[][^)\\]]*[)\\]]"), "").trim()
        val q = "recording:${luceneQuote(title)} AND artist:${luceneQuote(raw.artist)}"
        val searchUrl = "https://musicbrainz.org/ws/2/recording".toHttpUrl().newBuilder()
            .addQueryParameter("query", q).addQueryParameter("fmt", "json").addQueryParameter("limit", "8")
            .build().toString()
        val ids = MusicBrainzParser.searchIds(mb(searchUrl), raw, altArtist)
        if (ids.isEmpty()) return null
        val searchYear = ids.mapNotNull { it.second }.minOrNull()
        // Try the top few recordings until one is linked to a work with credits.
        for ((id, _) in ids.take(3)) {
            val lookup = "https://musicbrainz.org/ws/2/recording/$id?inc=work-rels+work-level-rels+artist-rels+releases&fmt=json"
            val c = MusicBrainzParser.parseRecording(mb(lookup))
            if (c.hasCredits) return c.copy(year = listOfNotNull(c.year, searchYear).minOrNull())
        }
        return Credits(year = searchYear)
    }

    private suspend fun wikipediaCredits(raw: RawSong, altArtist: String?, hebrew: Boolean): Credits? {
        val lang = if (hebrew) "he" else "en"
        val base = "https://$lang.wikipedia.org/w/api.php"
        val searchTerm = if (hebrew) "${raw.title} ${raw.artist} שיר" else "${raw.title} ${raw.artist} song"
        val searchUrl = base.toHttpUrl().newBuilder()
            .addQueryParameter("action", "query").addQueryParameter("list", "search")
            .addQueryParameter("srsearch", searchTerm).addQueryParameter("srlimit", "5")
            .addQueryParameter("format", "json")
            .build().toString()
        val titles = WikiInfobox.searchTitles(get(searchUrl))
            .filter { titlesMatch(it.substringBefore(" (").substringBefore(" ("), raw.title) }
            .take(2)
        for (page in titles) {
            val pageUrl = base.toHttpUrl().newBuilder()
                .addQueryParameter("action", "parse").addQueryParameter("page", page)
                .addQueryParameter("prop", "wikitext").addQueryParameter("section", "0")
                .addQueryParameter("redirects", "1").addQueryParameter("format", "json")
                .build().toString()
            val text = WikiInfobox.wikitextOf(get(pageUrl)) ?: continue
            val c = if (hebrew) WikiInfobox.hebrewCredits(text, raw, altArtist, page) else WikiInfobox.englishCredits(text, raw, altArtist)
            if (c != null) return c
        }
        return null
    }

    /** Kan's live song recognition for a Kan channel (null if nothing is recognized). */
    suspend fun kanTrack(channelId: String): KanTrackParser.KanTrack? = runCatching {
        KanTrackParser.parse(
            get(
                "https://www.kan.org.il/api/arc-cloud/get-live-track-data?channelId=$channelId",
                BROWSER_UA,
                mapOf("Referer" to "https://www.kan.org.il/", "X-Requested-With" to "XMLHttpRequest"),
            ),
        )
    }.getOrNull()

    companion object {
        const val BROWSER_UA = "Mozilla/5.0 (Linux; Android 15; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"
    }
}
