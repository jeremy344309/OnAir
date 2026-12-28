package com.israeliradio.app.songinfo

import android.content.Context
import com.israeliradio.app.data.saveText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Looks up details for a song from free public music databases:
 *  - who sings it: the performer's Wikipedia/Wikidata entry (Hebrew and English names, ID)
 *  - Apple iTunes (Israeli store for Hebrew songs): album art, album, year (Deezer as a fallback)
 *  - writers: the song's Hebrew Wikipedia page and Wikidata item, the album's track list on
 *    Hebrew Wikipedia, MusicBrainz, English Wikipedia, and Zemereshet for older Hebrew songs
 * Every step is optional; failures are ignored and results are cached on the phone. A song
 * still without writers is looked up again after a week, keeping everything found before.
 */
class SongEnricher(dir: File, baseClient: OkHttpClient, private val userAgent: String) {
    constructor(context: Context, baseClient: OkHttpClient, userAgent: String) : this(context.filesDir, baseClient, userAgent)

    private val http = baseClient.newBuilder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    // The same file as before: older entries carry a lower [SongInfo.rules] and are looked up again.
    private val cacheFile = File(dir, "song_cache_v6.json")

    /** Looks up an artist's Hebrew name (set by the app; uses Wikipedia/Wikidata). */
    var hebrewName: (suspend (String) -> String?)? = null
    /** Hebrew names of the credited artists that could be found (some may be missing). */
    var hebrewNames: (suspend (String) -> List<Pair<String, String?>>)? = null
    /** A performer's Wikipedia/Wikidata entry (set by the app). */
    var performerInfo: (suspend (String, SongHint) -> PersonInfo?)? = null

    private val cache = LinkedHashMap<String, SongInfo>(256, 0.75f, true)
    private val cacheLock = Mutex()
    private var loaded = false

    // ------------------------------------------------------------ network

    private val toldBusy = java.util.Collections.synchronizedSet(HashSet<String>())

    private suspend fun fetch(req: Request): String = withContext(Dispatchers.IO) {
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) {
                // Apple answers 403 when asked too often: that's "slow down", not "not found".
                val code = if (r.code == 403 && req.url.host == "itunes.apple.com") 429 else r.code
                // What the site says about being busy is noted once (its own words, no question of ours).
                val note = if (code == 503 && req.url.host == "musicbrainz.org") "Retry-After ${r.header("Retry-After") ?: "-"}, server ${r.header("Server") ?: "-"}, limit ${r.header("X-RateLimit-Limit") ?: "-"}, left ${r.header("X-RateLimit-Remaining") ?: "-"}: " +
                    runCatching { r.peekBody(400).string() }.getOrDefault("").replace(Regex("<[^>]*>|\\s+"), " ").trim().take(200) else null
                throw HttpStatus(code, PoliteGate.parseRetryAfter(r.header("Retry-After")), note)
            }
            val text = r.body?.string() ?: ""
            // Wikipedia/Wikidata can answer "slow down" inside a normal reply.
            if (text.startsWith("{\"error\"") && req.url.host.let { it.endsWith("wikipedia.org") || it.endsWith("wikidata.org") }) {
                val code = Regex("\"code\"\\s*:\\s*\"([^\"]+)\"").find(text)?.groupValues?.get(1).orEmpty()
                if (code == "ratelimited" || code == "maxlag" || code == "readonly" || code.startsWith("internal_api_error")) {
                    throw HttpStatus(503, PoliteGate.parseRetryAfter(r.header("Retry-After")))
                }
            }
            text
        }
    }

    /** GET through the site's shared gate (one at a time, spaced, pausing when the site asks). */
    private suspend fun get(url: String, ua: String = userAgent, extra: Map<String, String> = emptyMap()): String {
        val b = Request.Builder().url(url).header("User-Agent", ua).header("Accept", "application/json")
        extra.forEach { (k, v) -> b.header(k, v) }
        val req = b.build()
        val gate = Gates.forHost(req.url.host)
        // MusicBrainz often answers "busy" (503) for a moment and then works: ask again after a short wait.
        val retries = if (req.url.host == "musicbrainz.org") 2 else 0
        var attempt = 0
        while (true) {
            try {
                return if (gate != null) gate.run { fetch(req) } else fetch(req)
            } catch (e: HttpStatus) {
                if (e.code == 503 && e.note != null && toldBusy.add(req.url.host)) com.israeliradio.app.Diag.log("song", "${req.url.host} answers 503: ${e.note}")
                if (e.code != 503 || e.retryAfterMs != null || attempt >= retries) throw e
                attempt++ // the gate waits out the site's pause before the next try
            }
        }
    }

    private fun api(base: String, vararg params: Pair<String, String>): String =
        base.toHttpUrl().newBuilder().apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }.build().toString()

    private suspend fun heWiki(vararg params: Pair<String, String>) = get(api("https://he.wikipedia.org/w/api.php", *params, "format" to "json"))
    private suspend fun wikidata(vararg params: Pair<String, String>) = get(api("https://www.wikidata.org/w/api.php", *params, "format" to "json"))

    // ------------------------------------------------------------ cache

    private suspend fun loadCache() = cacheLock.withLock {
        if (loaded) return@withLock
        withContext(Dispatchers.IO) {
            runCatching {
                cacheFile.parentFile?.listFiles { f -> f.name.startsWith("song_cache_v") && f.name != cacheFile.name && !f.name.endsWith(".tmp") && !f.name.endsWith(".bad") }?.forEach { it.delete() }
            }
            if (cacheFile.exists()) {
                val text = runCatching { cacheFile.readText() }.getOrNull()
                val arr = text?.let { t -> runCatching { json.parseToJsonElement(t) as? JsonArray }.getOrNull() }
                if (arr == null) {
                    // Unreadable: keep it aside instead of overwriting it with an empty list.
                    runCatching { cacheFile.renameTo(File(cacheFile.path + ".bad")) }
                    com.israeliradio.app.Diag.log("song", "song cache unreadable; set aside")
                } else {
                    // One entry at a time: a bad entry doesn't lose the rest.
                    for (e in arr) runCatching { json.decodeFromJsonElement(SongInfo.serializer(), e) }.getOrNull()?.let { cache[it.key] = cleaned(it) }
                }
            }
        }
        loaded = true
    }

    /** Names a store sent without spaces are dropped (and looked up again) instead of shown. */
    private fun cleaned(s0: SongInfo): SongInfo {
        // (Kept from earlier versions: a hanging "and" after a name, and the origin of a tune in place of its composer.)
        fun real(l: List<Person>) = joinSuffixes(l).map { p -> p.copy(he = p.he?.replace(WikiInfobox.HANGING_AND, "")) }.filter { p -> listOfNotNull(p.he, p.en).all { WikiInfobox.realName(it) } }
        val s = s0.copy(lyricists = real(s0.lyricists), composers = real(s0.composers), writers = real(s0.writers))
        val badAlbum = spacelessHebrew(s.album)
        val badTitle = spacelessHebrew(s.titleHe) && !spacelessHebrew(s.title)
        val badArtist = spacelessHebrew(s.artistHe) && !spacelessHebrew(s.artist)
        if (!badAlbum && !badTitle && !badArtist) return s
        return s.copy(
            album = s.album.takeUnless { badAlbum }, titleHe = s.titleHe.takeUnless { badTitle }, artistHe = s.artistHe.takeUnless { badArtist },
            complete = false,
        )
    }

    private suspend fun saveCache(info: SongInfo, preferNew: Boolean = false) = cacheLock.withLock {
        if (info.guessed) return@withLock
        // Details saved meanwhile (e.g. Shazam's IDs while this lookup ran) are kept.
        cache[info.key] = info.copy(ownFile = false).fillFrom(cache[info.key], preferOwn = preferNew)
        while (cache.size > 600) cache.remove(cache.keys.first())
        val snapshot = cache.values.toList()
        withContext(Dispatchers.IO) {
            runCatching {
                cacheFile.saveText(json.encodeToString(ListSerializer(SongInfo.serializer()), snapshot))
            }
        }
    }

    suspend fun cached(raw: RawSong): SongInfo? {
        loadCache()
        return cacheLock.withLock { cache[raw.key] }
    }

    /** Adds details found elsewhere (e.g. Shazam heard the same song) to the saved result. */
    suspend fun remember(info: SongInfo) {
        loadCache()
        val old = cacheLock.withLock { cache[info.key] }
        saveCache(if (old == null) info else old.fillFrom(info))
    }

    private fun needsLookup(c: SongInfo, now: Long): Boolean = when {
        !c.complete -> true
        // A site failed last time: what's missing is looked up again, at most once a day.
        c.partial && now - c.checkedAt > 24 * 3600_000L -> true
        // Found by an older version's rules (first years were often wrong): checked once more.
        c.rules < RULES -> true
        c.hasCredits -> false
        else -> now - c.checkedAt > RECHECK_MS
    }

    // ------------------------------------------------------------ lookup

    /** Who sings the song: each credited artist with their Wikipedia/Wikidata entry, if found. */
    private class Performers(val parts: List<Pair<String, PersonInfo?>>) {
        val qids: Set<String> get() = parts.mapNotNull { it.second?.qid }.toSet()
        /** The artist line in Hebrew, when every artist's Hebrew name is known. */
        val he: String? get() = parts.map { it.second?.nameHe?.takeIf(::hasHebrew) ?: return null }.joinToString(", ")
        val en: String? get() = parts.map { (n, p) -> p?.nameEn?.takeIf { !hasHebrew(it) } ?: n.takeIf { !hasHebrew(it) } ?: return null }.joinToString(", ")
        val names: List<String> get() = parts.flatMap { (n, p) -> listOfNotNull(n, p?.nameHe, p?.nameEn) }.distinct()
    }

    /** What one lookup step found, with where the writers came from. */
    private class Found(val credits: Credits, val source: String)

    /** Facts about the song found on the way (used by later steps). */
    private class Facts {
        var qid: String? = null
        var albumPage: String? = null
        var albumItems: List<String> = emptyList()
        var year: Int? = null
        var release: MbRelease? = null
        var recording: String? = null
        var albumCredits: Credits? = null
    }

    /**
     * Enriches [raw], calling [onUpdate] after each step that adds something,
     * so the screen fills in progressively. Returns the final result.
     * @param israeli the station is Israeli (only then is an English-letters song checked for a Hebrew original)
     * @param fresh the listener asked to look again (tap on the song): missing parts are looked up again,
     *   starting from what we already have, so nothing disappears
     */
    suspend fun enrich(raw: RawSong, base: SongInfo? = null, israeli: Boolean = false, fresh: Boolean = false, onUpdate: (SongInfo) -> Unit): SongInfo {
        // Words read off a file's name are yours: shown as they are, never sent anywhere, never kept.
        if (raw.guessed) return start(raw).copy(complete = true, ownFile = true, guessed = true).also(onUpdate)
        if (raw.ownFile) return forOwnFile(true) { find(raw, base, israeli, fresh) { onUpdate(it.copy(ownFile = true)) }.copy(ownFile = true) }
        return find(raw, base, israeli, fresh, onUpdate)
    }

    private suspend fun find(raw: RawSong, base: SongInfo?, israeli: Boolean, fresh: Boolean, onUpdate: (SongInfo) -> Unit): SongInfo {
        loadCache()
        if (fresh) artistTitles.clear()
        val now = System.currentTimeMillis()
        // A year found by older rules isn't mixed into the new answer (it returns only if nothing else is found).
        val stored = cacheLock.withLock { cache[raw.key] }
        val known = if (stored != null && stored.rules in 1 until RULES) stored.copy(year = null, albumYear = null).let { s -> // (Writers from there could be those of another song in the same recording.)
            if (s.creditSource == "musicbrainz" && s.rules < 9) s.copy(lyricists = emptyList(), composers = emptyList(), writers = emptyList(), creditSource = null) else s } else stored
        if (known != null && !fresh && !needsLookup(known, now)) {
            // Details from the recognition (e.g. Shazam's cover or IDs) fill any gaps, and are kept.
            val merged = if (base == null) known else known.fillFrom(base)
            if (merged != known) saveCache(merged)
            onUpdate(merged)
            return merged
        }

        // A refresh (tap on the song) starts from the station's names and the recognition's IDs only,
        // so a wrong cover, album or year found before can be corrected; what's still missing at the end
        // is filled from before.
        var info = if (fresh) start(raw).copy(isrc = base?.isrc ?: known?.isrc, appleId = base?.appleId ?: known?.appleId, identifiedBy = base?.identifiedBy ?: known?.identifiedBy)
        else (base ?: start(raw)).fillFrom(known).copy(complete = false)
        onUpdate(info)
        var troubled = false
        val tried = mutableListOf<String>()
        suspend fun <T> step(name: String, block: suspend () -> T?): T? {
            tried += name
            return try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: java.io.IOException) {
                if (isTemporary(e)) { troubled = true; tried[tried.lastIndex] = "$name(${e.message?.take(40)})" }
                null
            } catch (e: Exception) {
                tried[tried.lastIndex] = "$name(error)"
                null
            }
        }

        // 1) Who sings it (Hebrew/English names, Wikidata ID) — first, so every search can use both names.
        val perf = step("performer") { performers(raw.artist, SongHint(info.inHebrew, base?.year)) } ?: Performers(listOf(raw.artist to null))
        info = info.copy(israeliArtist = info.israeliArtist || perf.parts.any { it.second?.israeli == true })
        info = info.copy(
            artistHe = info.artistHe ?: perf.he?.takeIf { inHebrewWorld(raw, info, israeli) },
            artistEn = info.artistEn ?: perf.en?.takeIf { hasHebrew(raw.artist) },
        )

        // 2) A Hebrew song the station sent in English letters (Kan: "Ahuva Ozeri – Mealay Dmama").
        //    Only for Israeli artists (or ones not found at all): a foreign song keeps its own title.
        val maybeIsraeli = info.israeliArtist || perf.parts.all { it.second == null }
        if (israeli && maybeIsraeli && !hasHebrew(raw.artist + raw.title) && info.titleHe == null) {
            step("hebrew-original") { hebrewOriginal(raw, perf) }?.takeUnless { spacelessHebrew(it.second) || spacelessHebrew(it.first) }?.let { (heArtist, heTitle) ->
                info = info.copy(artistHe = heArtist, titleHe = heTitle, artistEn = info.artistEn ?: raw.artist, titleEn = info.titleEn ?: raw.title)
                logNamed("song") { "Hebrew original of ${raw.artist} – ${raw.title}: $heArtist – $heTitle" }
            }
        }
        if (info.artistHe != null && info.titleHe != null) onUpdate(info)
        val heTitle = info.titleHe ?: raw.title.takeIf(::hasHebrew)
        val names = (listOf(raw.artist) + listOfNotNull(info.artistHe, info.artistEn) + perf.names).distinct()
        val heArtist = info.artistHe ?: names.firstOrNull(::hasHebrew)
        val hebrewSide = heTitle != null || hasHebrew(raw.artist)

        val years = Years(start = perf.parts.firstOrNull()?.second?.let(::firstPossibleYear))
        years.store(base?.year)
        if (yearChecked[raw.key] != false) years.database(known?.year) else years.store(known?.year)

        // 3) Album art, album, year: Apple (Israeli store for Hebrew songs), then Deezer.
        val catalog = step("catalog") { catalogLookup(raw, info, heTitle, heArtist, names, hebrewSide, israeli) }
            ?: step("deezer") { deezerLookup(RawSong(heArtist?.takeIf { heTitle != null } ?: raw.artist, heTitle ?: raw.title), names) }
        if (catalog != null) {
            info = withCatalog(info, catalog, raw)
            years.store(catalog.year)
            info = info.copy(year = years.best())
            onUpdate(info)
        }
        // A store album name without spaces ("לאזכרתיכמהיופיישבי"): the spaced name from another source.
        var spacelessAlbum: String? = null
        if (spacelessHebrew(info.album)) {
            val damaged = info.album!!
            val other = step("album-name") { deezerAlbumName(heArtist ?: raw.artist, heTitle ?: raw.title, names) }
            info = info.copy(album = respace(damaged, listOf(other)))
            if (info.album == null) spacelessAlbum = damaged
            val shown = info.album
            logNamed("song") { "album name without spaces from the store; " + (shown?.let { "spaced: $it" } ?: "not shown") }
        }

        // 4) Writers, from the most specific source to the least.
        val found = mutableListOf<Found>()
        val facts = Facts()
        fun done() = pickCredits(found).let { (it.lyricists.isNotEmpty() && it.composers.isNotEmpty()) || it.writers.isNotEmpty() }
        if (heTitle != null) {
            step("wikipedia") { heWikiSong(heTitle, names, perf.qids, facts) }?.let { found += it }
            if (!done() && facts.qid == null && perf.qids.isNotEmpty()) step("wikidata") { wikidataByPerformer(heTitle, perf.qids, facts) }?.let { found += it }
            if (!done()) step("album") { albumRow(heTitle, names, heArtist, info.album, perf.qids, facts) }?.let { found += it }
        }
        if (!done()) step("musicbrainz") { musicBrainz(RawSong(raw.artist, heTitle ?: raw.title), names, info.isrc, facts) }?.let { found += it }
        if (!done() && !hebrewSide && !info.inHebrew) step("wikipedia-en") { englishWikipedia(raw, names) }?.let { found += it }
        found.forEach { years.database(it.credits.year) }
        years.database(facts.year)
        val year = years.best()
        if (!done() && heTitle != null && (year == null || year <= 1980)) step("zemereshet") { zemereshet(heTitle, names) }?.let { found += it }

        val credits = pickCredits(found)
        // Writers already known are replaced only by a complete answer that has every role they had
        // (a re-check that half-failed must not lose a lyricist).
        val covers = (info.lyricists.isEmpty() || credits.lyricists.isNotEmpty()) &&
            (info.composers.isEmpty() || credits.composers.isNotEmpty()) && (info.writers.isEmpty() || credits.hasCredits)
        if (credits.hasCredits && (!info.hasCredits || (covers && !troubled))) {
            info = info.copy(
                lyricists = credits.lyricists, composers = credits.composers, writers = credits.writers,
                creditSource = credits.source,
            )
        }
        val release = facts.release
        spacelessAlbum?.let { d -> if (info.album == null) info = info.copy(album = respace(d, listOf(release?.title))) }
        val noAlbum = info.album == null
        info = info.copy(
            year = years.best(),
            album = info.album ?: release?.title ?: found.firstNotNullOfOrNull { it.credits.album },
            // The album can't be older than the song: a store date that was thrown out goes here too.
            albumYear = info.albumYear?.takeIf { a -> years.best().let { it == null || a >= it } } ?: release?.year?.takeIf { noAlbum },
            isSingle = if (noAlbum && release != null) release.kind == "Single" else info.isSingle,
            artistHe = info.artistHe ?: found.firstNotNullOfOrNull { it.credits.artistName?.takeIf(::hasHebrew) }?.takeIf { inHebrewWorld(raw, info, israeli) },
            wikidataId = info.wikidataId ?: facts.qid,
            mbRecording = info.mbRecording ?: facts.recording,
            mbRelease = info.mbRelease ?: release?.id,
            albumLyricists = info.albumLyricists.ifEmpty { facts.albumCredits?.lyricists.orEmpty() },
            albumComposers = info.albumComposers.ifEmpty { facts.albumCredits?.composers.orEmpty() },
        )
        // 5) No cover anywhere: the album's front cover from the Cover Art Archive (MusicBrainz).
        if (info.artworkUrl == null && release != null) step("cover-art") { coverArt(release.id) }?.let { info = info.copy(artworkUrl = it) }
        // A Hebrew song whose artist came only in English (Kan sends "The High Windows"): its Hebrew name.
        if (info.inHebrew && info.artistHe == null) {
            val en = info.artistEn ?: info.artist
            val he = hebrewName?.let { f ->
                try { f(en) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
            }
            he?.let { info = info.copy(artistHe = it) }
        }

        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if (known != null) info = info.fillFrom(known, preferOwn = true)
        if (info.year == null) info = info.copy(year = stored?.year?.takeIf { years.possible(it) })
        info = info.copy(complete = true, rules = RULES, checkedAt = System.currentTimeMillis(), partial = troubled)
        onUpdate(info)
        val how = (if (info.hasCredits) "writers from ${info.creditSource}" else "no writers") +
            " (tried ${tried.joinToString(", ")})" + if (troubled) "; a site failed, will retry next time" else ""
        com.israeliradio.app.Diag.log("song", (if (isOwnFileWork()) "a file of yours: " else "${raw.artist} – ${raw.title}: ") + how)
        // A lookup that failed (offline, site busy) is not "nothing found": save it unfinished so
        // the next time this song plays the missing parts are looked up again.
        yearChecked[raw.key] = years.fromDatabase
        if (failedSteps.size > 400) { failedSteps.clear(); yearChecked.clear() }
        failedSteps[raw.key] = tried.filter { it.contains("(") && !it.endsWith("(error)") }.map { it.substringBefore('(') }.toSet()
        saveCache(if (troubled && !info.hasCredits) info.copy(complete = false) else info, preferNew = true)
        return info
    }

    // ------------------------------------------------------------ first year

    /**
     * The song's first year out of what several sources say. Stores often carry a made-up or an
     * early compilation's date, so a store's year that no other source is near, more than three
     * years before the rest, is dropped; so is a year in which the performer couldn't have recorded.
     */
    class Years(private val start: Int? = null) {
        private val stores = mutableListOf<Int>()
        private val databases = mutableListOf<Int>()
        fun store(y: Int?) { if (y != null && sane(y)) stores += y }
        fun database(y: Int?) { if (y != null && sane(y)) databases += y }
        val fromDatabase: Boolean get() = databases.isNotEmpty()
        private fun sane(y: Int) = y in 1880..java.time.LocalDate.now().year + 1
        fun possible(y: Int) = start == null || y >= start

        fun best(): Int? {
            val all = (stores.distinct().map { it to false } + databases.map { it to true }).sortedBy { it.first }
            // Clearly before the performer's time: never. A little early: only when nothing else is known.
            var left = all.filter { start == null || it.first >= start - 5 }
            left = left.filter { possible(it.first) }.ifEmpty { left }
            while (left.size > 1) {
                val (y, database) = left.first()
                val next = left[1].first
                if (database || next - y <= 3) break
                left = left.drop(1)
            }
            return left.firstOrNull()?.first
        }
    }

    private fun firstPossibleYear(p: PersonInfo): Int? {
        val from = p.born?.take(4)?.toIntOrNull() ?: return null
        return if (p.isGroup) from else from + 14
    }

    // ------------------------------------------------------------ looked up again later

    /** Which steps failed in a song's last lookup (a busy or unreachable site). */
    private val failedSteps = java.util.concurrent.ConcurrentHashMap<String, Set<String>>()
    /** Whether a song's year came from a music database (true) or only from a store (false). */
    private val yearChecked = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private class Later(val raw: RawSong, val stationId: String, val israeli: Boolean, var tries: Int, var at: Long)
    private val later = LinkedHashMap<String, Later>()

    /** A site was busy while [raw] was looked up: it is asked again in a minute or two (see [lookAgain]). */
    fun lookAgainLater(raw: RawSong, stationId: String, israeli: Boolean) {
        if (raw.guessed) return
        synchronized(later) {
            if (later.containsKey(raw.key)) return
            later[raw.key] = Later(raw, stationId, israeli, 0, System.currentTimeMillis() + 45_000L)
            while (later.size > 20) later.remove(later.keys.first())
        }
    }

    /**
     * Looks up one waiting song again: only MusicBrainz when nothing else had failed. At most
     * [LATER_TRIES] times per song. Returns its station and new details when something was found.
     */
    suspend fun lookAgain(): Pair<String, SongInfo>? {
        val own = synchronized(later) { later.values.firstOrNull { it.at <= System.currentTimeMillis() } }?.raw?.ownFile == true
        return forOwnFile(own) { askAgain() }?.let { (id, s) -> id to if (own) s.copy(ownFile = true) else s }
    }

    private suspend fun askAgain(): Pair<String, SongInfo>? {
        val now = System.currentTimeMillis()
        val l = synchronized(later) { later.values.firstOrNull { it.at <= now } } ?: return null
        if (Gates.musicBrainz.pauseUntil > now) return null
        fun drop() = synchronized(later) { later.remove(l.raw.key) }
        l.tries++
        l.at = now + 120_000L * l.tries
        val known = cached(l.raw)
        if (known == null || !known.partial) { drop(); return null }
        if (failedSteps[l.raw.key].orEmpty() != setOf("musicbrainz")) {
            val info = enrich(l.raw, null, l.israeli) {}
            if (!info.partial || l.tries >= LATER_TRIES) drop()
            return if (info != known) l.stationId to info else null
        }
        val facts = Facts()
        val names = listOfNotNull(l.raw.artist, known.artistHe, known.artistEn).distinct()
        val found = try {
            musicBrainz(RawSong(l.raw.artist, known.titleHe ?: l.raw.title), names, known.isrc, facts)
        } catch (e: java.io.IOException) {
            if (l.tries >= LATER_TRIES) drop()
            return null
        }
        drop()
        val years = Years().apply { if (yearChecked[l.raw.key] == true) database(known.year) else store(known.year); found?.forEach { database(it.credits.year) }; database(facts.year) }
        val credits = found?.firstOrNull()?.credits
        val release = facts.release
        val info = known.copy(
            year = years.best(),
            albumYear = known.albumYear?.takeIf { a -> years.best().let { it == null || a >= it } },
            lyricists = if (known.hasCredits || credits == null) known.lyricists else credits.lyricists,
            composers = if (known.hasCredits || credits == null) known.composers else credits.composers,
            writers = if (known.hasCredits || credits == null) known.writers else credits.writers,
            creditSource = if (known.hasCredits || credits == null) known.creditSource else "musicbrainz",
            album = known.album ?: release?.title, mbRecording = known.mbRecording ?: facts.recording, mbRelease = known.mbRelease ?: release?.id,
            complete = true, partial = false, rules = RULES, checkedAt = System.currentTimeMillis(),
        )
        saveCache(info, preferNew = true)
        com.israeliradio.app.Diag.log("song", "asked MusicBrainz again (try ${l.tries}): ${if (l.raw.ownFile) "a file of yours" else "${l.raw.artist} – ${l.raw.title}"}: ${if (info.hasCredits) "writers known" else "no writers"}, year ${info.year ?: "-"}")
        return if (info.copy(checkedAt = known.checkedAt, partial = known.partial, complete = known.complete) != known) l.stationId to info else null
    }

    /** The stream title is found the other way round ("Title - Artist") in the store's catalog. */
    suspend fun fitsSwapped(raw: RawSong): Boolean {
        val f = raw.flipped()
        return try {
            val url = api("https://itunes.apple.com/search", "term" to "${f.artist} ${normalizeTitle(f.title)}", "entity" to "song", "limit" to "15", "country" to "US")
            ITunesParser.parse(get(url), f)?.let { swapFits(raw, it.artist, it.title) } == true
        } catch (e: java.io.IOException) { false }
    }

    private fun start(raw: RawSong) = SongInfo(
        artist = raw.artist,
        title = raw.title,
        artistHe = raw.artist.takeIf { hasHebrew(it) },
        artistEn = raw.artist.takeIf { !hasHebrew(it) },
        titleHe = raw.title.takeIf { hasHebrew(it) },
        titleEn = raw.title.takeIf { !hasHebrew(it) },
    )

    /** A Hebrew artist name is kept only for Hebrew songs or Israeli artists (not "הביטלס" for the Beatles). */
    private fun inHebrewWorld(raw: RawSong, info: SongInfo, israeli: Boolean) =
        info.inHebrew || hasHebrew(raw.artist) || (israeli && info.israeliArtist)

    private suspend fun performers(artist: String, hint: SongHint): Performers {
        val f = performerInfo ?: return Performers(listOf(artist to null))
        val parts = PeopleLookup.splitArtists(artist).ifEmpty { listOf(artist) }.take(3)
        return Performers(parts.map { it to f(it, hint) })
    }

    private fun withCatalog(info: SongInfo, catalog: CatalogMatch, raw: RawSong): SongInfo {
        // The catalog's pick is the original release; it replaces an album we already had only
        // when that one is a less original release (e.g. Shazam named a greatest-hits album).
        val takeAlbum = info.album == null || releaseTier(catalog.album) < releaseTier(info.album)
        // Store names whose spaces were lost are not taken as titles or artist names.
        val catTitle = catalog.title.takeUnless { spacelessHebrew(it) }
        val catArtist = catalog.artist.takeUnless { spacelessHebrew(it) }
        return info.copy(
            collectionId = if (takeAlbum) catalog.collectionId ?: info.collectionId else info.collectionId ?: catalog.collectionId,
            collectionCountry = if (takeAlbum && catalog.collectionId != null) catalog.country else info.collectionCountry ?: catalog.country,
            album = if (takeAlbum) catalog.album else info.album,
            isSingle = if (takeAlbum) catalog.isSingle else info.isSingle,
            albumYear = if (takeAlbum) catalog.albumYear else info.albumYear,
            year = listOfNotNull(info.year, catalog.year).minOrNull(),
            artworkUrl = if (takeAlbum) catalog.artworkUrl ?: info.artworkUrl else info.artworkUrl ?: catalog.artworkUrl,
            genre = info.genre ?: catalog.genre,
            genreFrom = if (info.genre != null) info.genreFrom else catalog.genre?.let { "iTunes" },
            durationMs = info.durationMs ?: catalog.durationMs,
            artistEn = (info.artistEn ?: catArtist?.takeIf { !hasHebrew(it) })?.let { betterSpelling(it, catArtist) },
            artistHe = info.artistHe ?: catArtist?.takeIf { hasHebrew(it) },
            titleHe = info.titleHe ?: catTitle?.takeIf { hasHebrew(it) },
            titleEn = (info.titleEn ?: catTitle?.takeIf { !hasHebrew(it) && !hasHebrew(raw.title) })?.let { betterSpelling(it, catTitle) },
            appleId = info.appleId ?: catalog.appleId,
        )
    }

    /**
     * The catalog's spelling instead of the station's when the station's is all capitals, all lower
     * case, or differs only in case and punctuation ("OMER ADAM" → "Omer Adam").
     */
    private fun betterSpelling(station: String, catalog: String?): String {
        if (catalog == null || hasHebrew(station) || hasHebrew(catalog)) return station
        val shouting = station == station.uppercase() && station.any { it.isLetter() }
        val flat = station == station.lowercase() && station.any { it.isLetter() }
        val sameish = normalizeName(station) == normalizeName(catalog)
        return if (sameish && (shouting || flat || station != catalog)) catalog else station
    }

    /** The album's name as Deezer lists it (to repair a store name without spaces). */
    private suspend fun deezerAlbumName(artist: String, title: String, names: List<String>): String? {
        val url = api("https://api.deezer.com/search", "q" to "$artist ${normalizeTitle(title)}", "limit" to "10")
        return DeezerParser.parse(get(url), RawSong(artist, title), names)?.album
    }

    /**
     * Per role, the most specific source that has it: the song's own Wikipedia infobox, the
     * album's track list, Wikidata, MusicBrainz, English Wikipedia, Zemereshet. A later source
     * replaces an earlier one only when it names everyone the earlier one did and more
     * (e.g. two lyricists where Wikidata lists one).
     */
    private fun pickCredits(found: List<Found>): Credits {
        fun role(get: (Credits) -> List<Person>): Pair<List<Person>, String?> {
            var best: List<Person> = emptyList(); var src: String? = null
            for (f in found) {
                val l = get(f.credits)
                if (l.isEmpty()) continue
                if (best.isEmpty()) { best = l; src = f.source; continue }
                val covers = best.all { b -> l.any { samePerson(it, b) } } && l.size > best.size
                if (covers) { best = l; src = f.source }
            }
            return best to src
        }
        val (lyr, s1) = role { it.lyricists }
        val (com, s2) = role { it.composers }
        val (wri, s3) = if (lyr.isEmpty() && com.isEmpty()) role { it.writers } else emptyList<Person>() to null
        return Credits(lyricists = lyr, composers = com, writers = wri, source = listOfNotNull(s1, s2, s3).distinct().joinToString("+").ifEmpty { null })
    }

    private fun samePerson(a: Person, b: Person): Boolean {
        val x = listOfNotNull(a.he, a.en); val y = listOfNotNull(b.he, b.en)
        return x.any { p -> y.any { q -> normalizeName(p) == normalizeName(q) || crossScriptArtistMatch(p, q) } }
    }

    /** An artist's songs (title, artist line) in Apple's Israeli catalog, kept for the session. */
    private val artistTitles = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, List<Pair<String, String>>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Pair<String, String>>>?) = size > 60
    })

    /**
     * Kan sometimes sends Hebrew songs in English letters ("Ahuva Ozeri, Shay Tzabari – Mealay Dmama").
     * Lists the performer's songs (Apple's Israeli store, then the performer's songs on Wikidata)
     * and takes the one Hebrew title whose letters fit.
     */
    private suspend fun hebrewOriginal(rawIn: RawSong, perf: Performers): Pair<String, String>? {
        // Kan's "English translation / transliteration": the transliterated side is the one to match.
        val raw = if (rawIn.title.contains(" / ")) rawIn.copy(title = rawIn.title.split(" / ").maxByOrNull { consonantSkeleton(it).length } ?: rawIn.title) else rawIn
        if (consonantSkeleton(raw.title).length < 3) return null
        val parts = perf.parts.map { (n, p) -> n to p?.nameHe?.takeIf(::hasHebrew) }
            .takeIf { list -> list.any { it.second != null } }
            ?: hebrewNames?.invoke(raw.artist).orEmpty()
        val names = parts.mapNotNull { it.second }
        if (names.isEmpty()) return null
        for (heArtist in names.take(2)) {
            val tracks = artistTitles[heArtist] ?: run {
                val url = api("https://itunes.apple.com/search", "term" to heArtist, "entity" to "song", "limit" to "200", "country" to "IL")
                val root = json.parseToJsonElement(get(url)) as? JsonObject ?: return null
                (root["results"] as? JsonArray).orEmpty().mapNotNull { e ->
                    val o = e as? JsonObject ?: return@mapNotNull null
                    val t = (o["trackName"] as? JsonPrimitive)?.content ?: return@mapNotNull null
                    val a = (o["artistName"] as? JsonPrimitive)?.content.orEmpty()
                    // Only this artist's own songs (the search also returns other artists).
                    if (!(artistsMatch(a, heArtist) || crossScriptArtistMatch(a, heArtist) || parts.any { (orig, _) -> artistsMatch(a, orig) })) return@mapNotNull null
                    t to a
                }.also { artistTitles[heArtist] = it }
            }
            val title = HebrewMatch.best(raw.title, tracks.map { it.first }) ?: continue
            return artistLine(parts, tracks, title) to title
        }
        // Not in Apple's store: the performer's songs listed on Wikidata (Israeli performers only).
        val qid = perf.parts.firstOrNull { it.second?.israeli == true }?.second?.qid ?: return null
        val ids = WikidataParser.searchIds(wikidata("action" to "query", "list" to "search", "srnamespace" to "0", "srlimit" to "50", "srsearch" to "haswbstatement:P175=$qid"))
        if (ids.isEmpty()) return null
        val items = WikidataParser.items(wikidata("action" to "wbgetentities", "ids" to ids.take(50).joinToString("|"), "props" to "labels", "languages" to "he"))
        val title = HebrewMatch.best(raw.title, items.values.mapNotNull { it.labelHe }.map { it.substringBefore(" (") }) ?: return null
        return artistLine(parts, emptyList(), title) to title
    }

    /** The artist line in Hebrew where known, the name as broadcast otherwise. */
    private suspend fun artistLine(parts: List<Pair<String, String?>>, tracks: List<Pair<String, String>>, title: String): String {
        // A singer we couldn't find may be spelled differently on Apple ("Shay Tzabari" / "Shai Tsabari").
        val appleNames = tracks.filter { normalizeTitle(it.first) == normalizeTitle(title) }
            .flatMap { PeopleLookup.splitArtists(it.second.replace(" & ", ", ")) }
            .filter { !hasHebrew(it) }.distinct()
        return parts.map { (orig, he) ->
            he ?: appleNames.firstOrNull { a -> !a.equals(orig, true) && consonantSkeleton(a) == consonantSkeleton(orig) }
                ?.let { spelled -> runCatching { hebrewName?.invoke(spelled) }.getOrNull()?.takeIf { hasHebrew(it) } }
                ?: orig
        }.joinToString(", ")
    }

    /**
     * Apple: the song ID Shazam gave, else a search in the Israeli store for Hebrew songs (with
     * the Hebrew artist name) or the US store, and on an Israeli station one more try in the
     * other store. At most two searches.
     */
    private suspend fun catalogLookup(
        raw: RawSong, info: SongInfo, heTitle: String?, heArtist: String?, names: List<String>, hebrewSide: Boolean, israeli: Boolean,
    ): CatalogMatch? {
        val title = heTitle ?: raw.title
        info.appleId?.let { id ->
            for (country in if (hebrewSide || israeli) listOf("IL", "US") else listOf("US")) {
                val text = get(api("https://itunes.apple.com/lookup", "id" to id, "country" to country, "entity" to "song"))
                ITunesParser.parse(text, RawSong(raw.artist, title), names, trustTitle = true)?.let { return it }
            }
        }
        val tries = buildList {
            if (hebrewSide) {
                add("IL" to (heArtist ?: raw.artist))
                if (heArtist != null && heArtist != raw.artist) add("IL" to raw.artist)
            } else {
                add("US" to raw.artist)
                if (israeli) add("IL" to raw.artist)
            }
        }.distinct().take(2)
        for ((country, artist) in tries) {
            val url = api("https://itunes.apple.com/search", "term" to "$artist ${normalizeTitle(title)}", "entity" to "song", "limit" to "15", "country" to country)
            ITunesParser.parse(get(url), RawSong(artist, title), names)?.let { return it }
        }
        return null
    }

    private suspend fun deezerLookup(raw: RawSong, names: List<String>): CatalogMatch? {
        val url = api("https://api.deezer.com/search", "q" to "${raw.artist} ${normalizeTitle(raw.title)}", "limit" to "10")
        return DeezerParser.parse(get(url), raw, names)
    }

    // ------------------------------------------------------------ Hebrew Wikipedia + Wikidata

    /**
     * The song's own page on Hebrew Wikipedia. A page counts when its Wikidata item names this
     * performer, or its infobox does. Credits come from the infobox (all of the page's boxes are
     * read, and the one for this performer is used) and, for a verified item, from Wikidata.
     */
    private suspend fun heWikiSong(title: String, artists: List<String>, qids: Set<String>, facts: Facts): List<Found>? {
        val heArtist = artists.firstOrNull(::hasHebrew)
        val pages = LinkedHashMap<String, String?>()
        // Exact titles first ("עינב (שיר)" is the page; "עינב" may be a name page).
        val direct = listOfNotNull(title, "$title (שיר)", heArtist?.let { "$title (שיר של $it)" }).joinToString("|")
        runCatching { WikidataParser.pagesWithItems(heWiki("action" to "query", "titles" to direct, "redirects" to "1", "prop" to "pageprops", "ppprop" to "wikibase_item")) }
            .getOrNull()?.forEach { (t, q) -> pages[t] = q }
        val term = "$title ${heArtist ?: artists.first()}"
        WikidataParser.pagesWithItems(heWiki("action" to "query", "generator" to "search", "gsrsearch" to term, "gsrnamespace" to "0", "gsrlimit" to "8", "prop" to "pageprops", "ppprop" to "wikibase_item"))
            .forEach { (t, q) -> pages.putIfAbsent(t, q) }
        val cands = pages.entries.filter { (t, _) -> titlesMatch(t.substringBefore(" ("), title) }.take(4)
        if (cands.isEmpty()) return null
        val items = cands.mapNotNull { it.value }.takeIf { it.isNotEmpty() }?.let {
            WikidataParser.items(wikidata("action" to "wbgetentities", "ids" to it.joinToString("|"), "props" to "labels|claims|sitelinks", "languages" to "he|en|mul", "sitefilter" to "hewiki"))
        }.orEmpty()
        // Pages whose item names this performer first.
        for ((page, qid) in cands.sortedByDescending { c -> items[c.value]?.performers?.any { it in qids } == true }.take(2)) {
            val item = qid?.let { items[it] }
            val verified = item != null && item.performers.any { it in qids }
            val wikitext = WikiInfobox.wikitextOf(heWiki("action" to "parse", "page" to page, "prop" to "wikitext", "redirects" to "1")) ?: continue
            val box = WikiInfobox.hebrewCredits(wikitext, title, artists, page, verified)
            if (box == null && !verified) continue
            val out = mutableListOf<Found>()
            box?.takeIf { it.hasCredits }?.let { out += Found(it, "wikipedia") }
            if (verified && item != null) wikidataCredits(item)?.let { out += Found(it, "wikidata") }
            if (verified) facts.qid = item?.qid
            facts.albumPage = box?.albumPage ?: facts.albumPage
            facts.albumItems = item?.albums.orEmpty()
            facts.year = listOfNotNull(box?.year, item?.year).minOrNull()
            return out
        }
        return null
    }

    /** Writers listed on a song's Wikidata item (P676 lyrics, P86 music), with their names. */
    private suspend fun wikidataCredits(item: WikidataItem): Credits? {
        val ids = (item.lyricists + item.composers).distinct()
        if (ids.isEmpty()) return null
        val people = WikidataParser.items(wikidata("action" to "wbgetentities", "ids" to ids.take(20).joinToString("|"), "props" to "labels", "languages" to "he|en|mul"))
        fun person(id: String) = people[id]?.let { p -> Person(he = p.labelHe?.substringBefore(" ("), en = p.labelEn?.substringBefore(" (")) }
            ?.takeIf { it.he != null || it.en != null }
        return Credits(lyricists = item.lyricists.mapNotNull(::person), composers = item.composers.mapNotNull(::person), year = item.year)
            .takeIf { it.hasCredits }
    }

    /** A song with a Wikidata item but no Hebrew Wikipedia page: searched among the performer's songs. */
    private suspend fun wikidataByPerformer(title: String, qids: Set<String>, facts: Facts): List<Found>? {
        for (qid in qids.take(2)) {
            val ids = WikidataParser.searchIds(wikidata("action" to "query", "list" to "search", "srnamespace" to "0", "srlimit" to "5", "srsearch" to "$title haswbstatement:P175=$qid"))
            if (ids.isEmpty()) continue
            val items = WikidataParser.items(wikidata("action" to "wbgetentities", "ids" to ids.joinToString("|"), "props" to "labels|aliases|claims", "languages" to "he|en|mul"))
            val hits = items.values.filter { it.performers.contains(qid) && it.names.any { n -> titlesMatch(n.substringBefore(" ("), title) } }
            val item = hits.singleOrNull() ?: continue
            facts.qid = item.qid
            facts.albumItems = item.albums
            facts.year = item.year
            return listOfNotNull(wikidataCredits(item)?.let { Found(it, "wikidata") })
        }
        return null
    }

    /**
     * The song's row in its album's track list on Hebrew Wikipedia (columns for words and music).
     * The album page comes from the song's page or item, or the catalog's Hebrew album name; it
     * must be this performer's album.
     */
    private suspend fun albumRow(title: String, artists: List<String>, heArtist: String?, catalogAlbum: String?, qids: Set<String>, facts: Facts): List<Found>? {
        val pages = mutableListOf<String>()
        facts.albumPage?.let { pages += it }
        if (facts.albumItems.isNotEmpty()) {
            val albums = WikidataParser.items(wikidata("action" to "wbgetentities", "ids" to facts.albumItems.take(5).joinToString("|"), "props" to "claims|sitelinks", "sitefilter" to "hewiki"))
            albums.values.filter { a -> a.performers.isEmpty() || a.performers.any { it in qids } }.mapNotNull { it.hewiki }.forEach { pages += it }
        }
        val guessed = catalogAlbum?.takeIf { hasHebrew(it) && heArtist != null && !spacelessHebrew(it) }?.removeSuffix(" - Single")?.removeSuffix(" - EP")
        // Album pages are often named "<album> (אלבום)" or "<album> (אלבום של <artist>)" (the plain name may be another subject).
        if (guessed != null) { pages += "$guessed (אלבום)"; heArtist?.let { pages += "$guessed (אלבום של $it)" }; pages += guessed }
        val byName = setOfNotNull(guessed, guessed?.let { "$it (אלבום)" }, guessed?.let { g -> heArtist?.let { "$g (אלבום של $it)" } })
        var tries = 0
        for (page in pages.distinct()) {
            if (tries >= 3) break
            val html = try {
                WikidataParser.parsedHtml(heWiki("action" to "parse", "page" to page, "prop" to "text", "redirects" to "1"))
            } catch (e: HttpStatus) { if (e.code == 404) null else throw e } ?: continue
            tries++
            // A page found only by name must be about this artist's album.
            if (page in byName && page != facts.albumPage && heArtist != null && !html.contains(heArtist)) continue
            val all = TrackTables.rows(html)
            val rows = all.filter { titlesMatch(it.title, title) }
            val row = rows.distinctBy { normalizeTitle(it.title) }.singleOrNull()
            if (row == null) {
                // No per-song row: the album page may credit the whole album (shown as "Album credits").
                if (facts.albumCredits == null && heArtist != null && html.contains(heArtist) && html.contains(title.take(12)))
                    facts.albumCredits = runCatching { albumWideCredits(page, heArtist) }.getOrNull()
                continue
            }
            val c = Credits(
                lyricists = row.lyricists.map { Person(he = it) },
                composers = row.composers.map { Person(he = it) },
                writers = row.writers.map { Person(he = it) },
            )
            if (c.hasCredits) return listOf(Found(c, "album"))
        }
        return null
    }

    /** Words/music credited to a whole album (its infobox), when no track lists them per song. */
    private suspend fun albumWideCredits(page: String, heArtist: String?): Credits? {
        val text = WikiInfobox.wikitextOf(heWiki("action" to "parse", "page" to page, "prop" to "wikitext", "redirects" to "1")) ?: return null
        if (heArtist != null && !text.contains(heArtist)) return null
        val box = WikiInfobox.allParams(text).firstOrNull() ?: return null
        fun field(vararg keys: String) = box.entries.firstOrNull { (k, _) -> keys.any { k.trim() == it } }?.value
        val lyr = WikiInfobox.names(field("מילים", "כותבים", "כתיבה")).map { Person(he = it) }
        val com = WikiInfobox.names(field("לחן", "לחנים", "מלחינים")).map { Person(he = it) }
        return Credits(lyricists = lyr, composers = com).takeIf { it.hasCredits }
    }

    // ------------------------------------------------------------ MusicBrainz

    private fun luceneQuote(s: String) = "\"" + s.replace("\"", " ").replace("\\", " ").trim() + "\""

    /**
     * MusicBrainz: the recording (by ISRC when Shazam gave one, else by search with every known
     * name of the artist), its work's writers, and its best release (album, year, cover).
     */
    private suspend fun musicBrainz(raw: RawSong, names: List<String>, isrc: String?, facts: Facts): List<Found>? {
        var ids: List<Pair<String, Int?>> = emptyList()
        val code = isrc?.uppercase()?.replace("-", "")?.takeIf { ISRC.matches(it) }
        if (code != null) {
            // An ISRC MusicBrainz doesn't know (404) just means "search by name instead".
            ids = try {
                MusicBrainzReleases.isrcRecordings(get("https://musicbrainz.org/ws/2/isrc/$code?fmt=json&inc=artist-credits"), names).map { it to null }
            } catch (e: HttpStatus) { if (e.code == 404) emptyList() else throw e }
        }
        if (ids.isEmpty()) {
            val title = raw.title.replace(Regex("\\s*[(\\[][^)\\]]*[)\\]]"), "").trim()
            val artists = names.take(3).joinToString(" OR ") { "artist:${luceneQuote(it)}" }
            val q = "recording:${luceneQuote(title)} AND ($artists)"
            ids = MusicBrainzParser.searchIds(get(api("https://musicbrainz.org/ws/2/recording", "query" to q, "fmt" to "json", "limit" to "8")), raw, names)
        }
        if (ids.isEmpty()) return null
        val searchYear = ids.mapNotNull { it.second }.minOrNull()
        // Try the top few recordings until one is linked to a work with writers.
        for ((id, _) in ids.take(3)) {
            val text = get("https://musicbrainz.org/ws/2/recording/$id?inc=work-rels+work-level-rels+artist-rels+releases+release-groups&fmt=json")
            if (facts.release == null) facts.release = MusicBrainzReleases.best(text)
            if (facts.recording == null) facts.recording = id
            val c = MusicBrainzParser.parseRecording(text, listOf(raw.title))
            if (c.hasCredits) return listOf(Found(c.copy(year = listOfNotNull(c.year, searchYear).minOrNull()), "musicbrainz"))
        }
        facts.year = listOfNotNull(facts.year, searchYear).minOrNull()
        return null
    }

    /** The release's front cover on the Cover Art Archive, if it has one. */
    private suspend fun coverArt(releaseId: String): String? {
        val url = "https://coverartarchive.org/release/$releaseId/front-500"
        val req = Request.Builder().url(url).head().header("User-Agent", userAgent).build()
        val ok = withContext(Dispatchers.IO) {
            http.newBuilder().followRedirects(false).build().newCall(req).execute().use { it.code in 200..399 }
        }
        return url.takeIf { ok }
    }

    // ------------------------------------------------------------ English Wikipedia, Zemereshet

    private suspend fun englishWikipedia(raw: RawSong, names: List<String>): List<Found>? {
        val base = "https://en.wikipedia.org/w/api.php"
        val titles = WikiInfobox.searchTitles(get(api(base, "action" to "query", "list" to "search", "srsearch" to "${raw.title} ${raw.artist} song", "srlimit" to "5", "format" to "json")))
            .filter { titlesMatch(it.substringBefore(" ("), raw.title) }
            .take(2)
        for (page in titles) {
            val text = WikiInfobox.wikitextOf(get(api(base, "action" to "parse", "page" to page, "prop" to "wikitext", "section" to "0", "redirects" to "1", "format" to "json"))) ?: continue
            val c = names.firstNotNullOfOrNull { n -> WikiInfobox.englishCredits(text, raw, n) }
            if (c != null && c.hasCredits) return listOf(Found(c, "wikipedia-en"))
        }
        return null
    }

    /** Zemereshet's page for an older Hebrew song sung by this performer (exact title only). */
    private suspend fun zemereshet(title: String, artists: List<String>): List<Found>? {
        val form = FormBody.Builder().add("searchtxt", title).build()
        val req = Request.Builder().url("https://www.zemereshet.co.il/search.asp").post(form).header("User-Agent", userAgent).build()
        val html = try {
            Gates.zemereshet.run { fetch(req) }
        } catch (e: HttpStatus) {
            // Refused: leave the site alone for a while.
            if (e.code == 403) Gates.zemereshet.slowDown(3_600_000)
            throw e
        }
        if (!html.contains("zemereshet", ignoreCase = true)) { Gates.zemereshet.slowDown(3_600_000); return null } // a challenge page, not results
        val hits = Zemereshet.results(html).filter { normalizeTitle(Zemereshet.baseTitle(it.first)) == normalizeTitle(title) }.take(3)
        if (hits.isEmpty()) return null
        val songs = hits.mapNotNull { (_, href) ->
            val path = href.removePrefix("/")
            if (!path.startsWith("song.asp?")) return@mapNotNull null
            Zemereshet.song(get("https://www.zemereshet.co.il/$path"))
        }.filter { s -> s.performers.any { p -> artists.any { a -> artistsMatch(p, a) } } && (s.lyricists.isNotEmpty() || s.composers.isNotEmpty()) }
        val s = songs.distinctBy { it.lyricists to it.composers }.singleOrNull() ?: return null
        return listOf(Found(Credits(lyricists = s.lyricists.map { Person(he = it) }, composers = s.composers.map { Person(he = it) }), "zemereshet"))
    }

    // ------------------------------------------------------------ on demand: album tracks, music facts

    private val albumCache = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, AlbumTracks>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AlbumTracks>?) = size > 30
    })

    /**
     * The songs on [song]'s album, in order: Apple's album listing (its album ID, or found from the
     * song's Apple ID), else MusicBrainz's release. Null when no listing can be found.
     */
    suspend fun albumTracks(song: SongInfo): AlbumTracks? {
        if (song.guessed) return null
        val key = song.collectionId ?: song.appleId ?: song.mbRelease ?: return null
        albumCache[key]?.let { return it }
        val country = song.collectionCountry ?: if (song.isHebrewSong) "IL" else "US"
        var collection = song.collectionId
        if (collection == null && song.appleId != null) {
            val text = runCatching { get(api("https://itunes.apple.com/lookup", "id" to song.appleId, "country" to country)) }.getOrNull()
            collection = text?.let { t -> runCatching { (json.parseToJsonElement(t) as JsonObject)["results"] as? JsonArray }.getOrNull() }
                ?.firstNotNullOfOrNull { ((it as? JsonObject)?.get("collectionId") as? JsonPrimitive)?.content }
        }
        var result: AlbumTracks? = null
        if (collection != null) {
            for (c in listOf(country, if (country == "IL") "US" else "IL").distinct()) {
                val text = runCatching { get(api("https://itunes.apple.com/lookup", "id" to collection, "entity" to "song", "country" to c, "limit" to "200")) }.getOrNull() ?: continue
                result = AlbumTracksParser.apple(text) ?: continue
                break
            }
        }
        // Too many names without spaces (a store listing problem): MusicBrainz's listing instead, when known.
        val first = result
        if ((first == null || first.tracks.count { spacelessHebrew(it.title) } * 3 > first.tracks.size) && song.mbRelease != null) {
            val mb = try {
                AlbumTracksParser.musicBrainz(get("https://musicbrainz.org/ws/2/release/${song.mbRelease}?inc=recordings+artist-credits&fmt=json"))
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
            if (mb != null) result = mb
        }
        // The current song's own (correctly spaced) title for its row.
        val r = result?.let { a ->
            a.copy(
                title = a.title.let { t -> if (spacelessHebrew(t)) respace(t, listOf(song.album)) ?: song.album?.takeUnless(::spacelessHebrew) ?: t else t },
                tracks = a.tracks.map { t -> if (spacelessHebrew(t.title)) t.copy(title = respace(t.title, listOf(song.titleHe, song.title, song.titleEn)) ?: t.title) else t },
            )
        }
        r?.let { albumCache[key] = it }
        return r
    }

    private val factsCache = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, MusicFacts>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MusicFacts>?) = size > 60
    })

    /** Facts about the music from the databases (asked for when the music details are opened). */
    suspend fun musicFacts(song: SongInfo): MusicFacts {
        if (song.guessed) return MusicFacts(null, listOfNotNull(song.genre), emptyList())
        factsCache[song.key]?.let { return it }
        var bpm: Float? = null
        // A part that fails for a passing reason (offline, the sheet closed) is not cached as "nothing known".
        var failed = false
        fun <T> Result<T>.noted(): Result<T> = onFailure { e ->
            if (e is kotlinx.coroutines.CancellationException) throw e
            failed = true
        }
        runCatching {
            val q = "${song.artistEn ?: song.artist} ${normalizeTitle(song.titleEn ?: song.title)}"
            val text = get(api("https://api.deezer.com/search", "q" to q, "limit" to "10"))
            val root = json.parseToJsonElement(text) as? JsonObject
            val hit = (root?.get("data") as? JsonArray)?.mapNotNull { it as? JsonObject }?.firstOrNull { o ->
                val t = (o["title"] as? JsonPrimitive)?.content ?: return@firstOrNull false
                val a = ((o["artist"] as? JsonObject)?.get("name") as? JsonPrimitive)?.content ?: ""
                titlesMatch(t, song.titleEn ?: song.title) && (artistsMatch(a, song.artistEn ?: song.artist) || artistsMatch(a, song.artist))
            }
            val id = (hit?.get("id") as? JsonPrimitive)?.content
            if (id != null) {
                val t = json.parseToJsonElement(get("https://api.deezer.com/track/$id")) as? JsonObject
                bpm = (t?.get("bpm") as? JsonPrimitive)?.content?.toFloatOrNull()?.takeIf { it in 40f..250f }
            }
        }.noted()
        val players = runCatching {
            val rec = song.mbRecording ?: song.isrc?.uppercase()?.takeIf { ISRC.matches(it) }?.let { code ->
                try {
                    MusicBrainzReleases.isrcRecordings(get("https://musicbrainz.org/ws/2/isrc/$code?fmt=json&inc=artist-credits"), listOf(song.artist)).firstOrNull()
                } catch (e: HttpStatus) { null }
            }
            rec?.let { MusicBrainzParser.players(get("https://musicbrainz.org/ws/2/recording/$it?inc=artist-rels&fmt=json")) }.orEmpty()
        }.noted().getOrElse { emptyList() }
        val wikiGenres = runCatching {
            val q = song.wikidataId ?: return@runCatching emptyList<String>()
            val claims = ((json.parseToJsonElement(wikidata("action" to "wbgetentities", "ids" to q, "props" to "claims")) as JsonObject)["entities"] as? JsonObject)
                ?.get(q)?.let { (it as JsonObject)["claims"] as? JsonObject }?.get("P136") as? JsonArray
            val ids = claims.orEmpty().mapNotNull { c ->
                (((((c as? JsonObject)?.get("mainsnak") as? JsonObject)?.get("datavalue") as? JsonObject)?.get("value") as? JsonObject)?.get("id") as? JsonPrimitive)?.content
            }.take(4)
            if (ids.isEmpty()) emptyList() else WikidataParser.items(wikidata("action" to "wbgetentities", "ids" to ids.joinToString("|"), "props" to "labels", "languages" to "he|en|mul"))
                .values.mapNotNull { if (song.isHebrewSong) it.labelHe ?: it.labelEn else it.labelEn ?: it.labelHe }
        }.noted().getOrElse { emptyList() }
        val facts = MusicFacts(bpm = bpm, genres = (listOfNotNull(song.genre) + wikiGenres).distinctBy { normalizeName(it) }, players = players)
        if (!failed) factsCache[song.key] = facts
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        return facts
    }

    /**
     * The song now playing on a Radius group station, from its own feed
     * (rds.streamgates.net/RadioMuxMeta/xml/<name>.xml). Returns null if the feed can't be read,
     * and an empty song (no artist) during talk ("LIVE" or ".").
     */
    suspend fun radiusTrack(name: String): RawSong? = runCatching {
        val text = get("https://rds.streamgates.net/RadioMuxMeta/xml/$name.xml", BROWSER_UA, mapOf("Accept" to "application/xml,text/xml"))
        fun tag(t: String) = Regex("<$t>\\s*(?:<!\\[CDATA\\[)?(.*?)(?:]]>)?\\s*</$t>", RegexOption.DOT_MATCHES_ALL).find(text)?.groupValues?.get(1)?.let { cleanText(it) }.orEmpty()
        val artist = tag("Artist"); val title = tag("Title")
        if (!text.contains("<MultixData", ignoreCase = true)) return@runCatching null
        val talk = setOf("", "live", ".", "-", "100fm", "radios", "nostalgia")
        if (artist.lowercase() in talk || title.lowercase() in talk) RawSong("", "")
        else parseStreamTitle("$artist - $title") ?: RawSong("", "")
    }.getOrNull()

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
        /** Bump when the lookup rules change: songs saved without writers are looked up again. */
        const val RULES = 9
        /** How often a song is asked about again while the radio plays. */
        const val LATER_TRIES = 4

        /** [artist] and [title] (from a catalog) are exactly [raw] turned around, and not also [raw] as it is. */
        fun swapFits(raw: RawSong, artist: String, title: String): Boolean =
            artistsMatch(raw.title, artist) && sameTitle(raw.artist, title) && !(artistsMatch(raw.artist, artist) && sameTitle(raw.title, title))

        private val ISRC = Regex("^[A-Z]{2}[A-Z0-9]{3}\\d{7}$")
        /** A song without writers is looked up again after a week. */
        const val RECHECK_MS = 7L * 24 * 3600_000
    }
}

val SongInfo.hasCredits: Boolean get() = lyricists.isNotEmpty() || composers.isNotEmpty() || writers.isNotEmpty()

/**
 * This record with gaps filled from [other] (the same song). Nothing known is ever replaced, so a
 * refresh that finds less, or a site that is down, can't erase details. Writers come as a set
 * from one source.
 */
fun SongInfo.fillFrom(other: SongInfo?, preferOwn: Boolean = false): SongInfo {
    if (other == null) return this
    val keepCredits = hasCredits || !other.hasCredits
    return copy(
        artistHe = artistHe ?: other.artistHe, artistEn = artistEn ?: other.artistEn,
        titleHe = titleHe ?: other.titleHe, titleEn = titleEn ?: other.titleEn,
        album = album ?: other.album, isSingle = if (album == null) other.isSingle else isSingle,
        albumYear = albumYear ?: other.albumYear,
        // A refreshed lookup's year replaces the old one (which may have come from a wrong match).
        year = if (preferOwn) year ?: other.year else listOfNotNull(year, other.year).minOrNull(),
        artworkUrl = artworkUrl ?: other.artworkUrl, genre = genre ?: other.genre,
        genreFrom = if (genre != null) genreFrom else other.genreFrom,
        durationMs = durationMs ?: other.durationMs,
        lyricists = if (keepCredits) lyricists else other.lyricists,
        composers = if (keepCredits) composers else other.composers,
        writers = if (keepCredits) writers else other.writers,
        creditSource = if (keepCredits) creditSource else other.creditSource,
        isrc = isrc ?: other.isrc, appleId = appleId ?: other.appleId, wikidataId = wikidataId ?: other.wikidataId,
        identifiedBy = identifiedBy ?: other.identifiedBy,
        israeliArtist = israeliArtist || other.israeliArtist,
        rules = maxOf(rules, other.rules), checkedAt = maxOf(checkedAt, other.checkedAt),
        collectionId = collectionId ?: other.collectionId, collectionCountry = collectionCountry ?: other.collectionCountry,
        mbRecording = mbRecording ?: other.mbRecording, mbRelease = mbRelease ?: other.mbRelease,
        albumLyricists = albumLyricists.ifEmpty { other.albumLyricists }, albumComposers = albumComposers.ifEmpty { other.albumComposers },
    )
}
