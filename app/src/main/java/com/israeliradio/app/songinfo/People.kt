package com.israeliradio.app.songinfo

import android.content.Context
import com.israeliradio.app.data.saveText
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.async
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

// Compiled once (used for every name looked up).
private val FIRST_ARTIST_SPLIT = Regex("\\s+(?:feat\\.?|ft\\.?|featuring|&|x|vs\\.?)\\s+|,\\s*", RegexOption.IGNORE_CASE)
private val ARTIST_SPLIT = Regex("\\s*,\\s*|\\s*[,،]\\s*|\\s+(?:feat\\.?|ft\\.?|featuring|x|Feat\\.?)\\s+", RegexOption.IGNORE_CASE)
/** "George Pajon, Jr." is one person: the comma belongs to the name. */
internal val NAME_SUFFIX = Regex(",\\s*(?=(?:Jr|Sr|II|III|IV)\\b\\.?)", RegexOption.IGNORE_CASE)
private val ONLY_SUFFIX = Regex("^\\W*(?:Jr|Sr|II|III|IV)\\W*$", RegexOption.IGNORE_CASE)
/** "Jr." by itself: the end of someone's name, never a person. */
internal fun isNameSuffix(s: String) = ONLY_SUFFIX.matches(s)

/** Writers saved by an older version with "Jr." as a person of its own: put back onto the name before it. */
internal fun joinSuffixes(list: List<Person>): List<Person> {
    if (list.none { p -> isNameSuffix(p.en ?: p.he ?: "") }) return list
    val out = ArrayList<Person>()
    for (p in list) {
        val s = p.en ?: p.he ?: ""
        if (!isNameSuffix(s)) out += p
        else if (out.isNotEmpty()) out[out.lastIndex] = out.last().let { b -> b.copy(en = b.en?.let { "$it, ${s.trim()}" }) }
    }
    return out
}
/** A nickname in quotes inside a name: Adrian "IZES" Marshall. */
private val NICKNAME = Regex("(?<=\\s)[\"“”״‘’'`][^\"“”״‘’'`]{1,30}[\"“”״‘’'`](?=\\s)")
/** Folk songs' credits name a tradition, not a person ("עממי צפון אפריקאי"). */
private val FOLK = Regex("^(?:עממי(?:ת)?|לחן עממי|מסורתי(?:ת)?|traditional|trad\\.?|folk\\s+(?:song|tune|melody)|folk(?=$|[,(]))(?=$|[\\s,.(])", RegexOption.IGNORE_CASE)
private val QUALIFIER = Regex("\\s*\\([^)]*\\)\\s*$")

/** What Wikipedia/Wikidata know about a performer or songwriter. Dates are "yyyy-MM-dd" or "yyyy". */
@Serializable
data class PersonInfo(
    val query: String,
    val found: Boolean = false,
    val qid: String? = null,
    val nameHe: String? = null,
    val nameEn: String? = null,
    val imageUrl: String? = null,
    val isGroup: Boolean = false,
    val born: String? = null,
    val died: String? = null,
    val checkedAt: Long = 0,
    /** Deezer was already asked for a photo. */
    val deezerTried: Boolean = false,
    /** Israeli (citizenship, or a band from Israel) according to Wikidata. */
    val israeli: Boolean = false,
    /** Where a performer is from: Wikidata's numbers of the country and the city. */
    val countryId: String? = null,
    val cityId: String? = null,
    /** A band's number at MusicBrainz, where its last year is asked for when Wikidata has none. */
    val mb: String? = null,
    /** A band that is known to go on. (Without an end that is only "nobody wrote an end down".) */
    val active: Boolean = false,
)

/** Where a performer is from: the country's two letters, and the city's name. */
data class Home(val country: String?, val cityHe: String?, val cityEn: String?, val group: Boolean)

/** What is known about the song a name is credited on: enough to tell a namesake band apart. */
data class SongHint(val hebrew: Boolean, val year: Int? = null) {
    /**
     * A band of a one- or two-word name ("The Mothers") has many namesakes: on a Hebrew song it must
     * be Israeli, and it must have existed when the song came out.
     */
    fun fits(p: PersonInfo): Boolean {
        if (!p.isGroup || normalizeName(p.query).split(' ').count { it != "the" && it.isNotEmpty() } > 2) return true
        if (hebrew && !p.israeli) return false
        val from = p.born?.take(4)?.toIntOrNull(); val to = p.died?.take(4)?.toIntOrNull()
        if (year != null && from != null && year < from - 1) return false
        // (Songs keep coming out after a band ends: reissues, unreleased takes.)
        return !(year != null && to != null && year > to + 25)
    }
}

/** One card in the full player: a person (or band) and what they did on this song. */
data class SongPerson(
    val name: String,
    val performer: Boolean = false,
    val words: Boolean = false,
    val music: Boolean = false,
    val writer: Boolean = false,
    val info: PersonInfo? = null,
    /** Speaks on the show on air. */
    val host: Boolean = false,
    /** MusicBrainz's number, for the dates of someone Wikipedia doesn't know. */
    val mbid: String? = null,
)

/** What was found out later about people's years, so that every place says the same. */
object Lives {
    private val known = java.util.concurrent.ConcurrentHashMap<String, PersonInfo>()
    private fun key(p: PersonInfo) = p.qid ?: p.query
    /** Something is missing that MusicBrainz may know: a band's end, or everything. */
    fun open(p: PersonInfo): Boolean = p.died == null && if (p.isGroup) !p.active else p.born == null
    fun of(p: PersonInfo): PersonInfo = if (open(p)) known[key(p)]?.let { p.copy(born = p.born ?: it.born, died = it.died, active = it.active) } ?: p else p
    fun put(p: PersonInfo, whole: PersonInfo) { known[key(p)] = whole }
}

/** "1987–2010" for a band that is no more, "1996–" for one that still plays, "formed 1996" when only that is known. */
fun bandYears(from: Int, to: Int?, active: Boolean, hebrew: Boolean): String {
    if (to == null && !active) return if (hebrew) "הוקמה ב־$from" else "formed $from"
    val t = if (to != null) "$from–$to" else "$from–"; return if (hebrew) "\u2066$t\u2069" else t
}

/** For under a photo, short enough for its width: "age 66", "1946–2021", "1998–2008", "1995–". */
fun shortYears(info: PersonInfo?, hebrew: Boolean, today: LocalDate = LocalDate.now()): String? {
    val p = info?.let(Lives::of); val by = p?.born?.take(4)?.toIntOrNull() ?: return null; val dy = p.died?.take(4)?.toIntOrNull()
    if (p.isGroup) return bandYears(by, dy, p.active, hebrew)
    if (dy != null) return if (hebrew) "\u2066$by–$dy\u2069" else "$by–$dy"
    val d = runCatching { LocalDate.parse(p.born.take(10)) }.getOrNull(); val years = if (d != null) java.time.Period.between(d, today).years else today.year - by
    if (years !in 0..120) return null; val age = if (d != null) "$years" else "~$years"
    return if (hebrew) "גיל $age" else "age $age"
}

/** Short "years" line: "1930–2004", "b. 1947 · age 79", "1996–" (a band that still plays), "1987–2010". */
fun yearsLine(info: PersonInfo, hebrew: Boolean, today: LocalDate = LocalDate.now()): String? {
    val p = Lives.of(info); val by = p.born?.take(4)?.toIntOrNull() ?: return null
    val dy = p.died?.take(4)?.toIntOrNull()
    if (p.isGroup) {
        return bandYears(by, dy, p.active, hebrew)
    }
    if (dy != null) return "$by–$dy"
    // Only the birth year known: the age may be one less, so mark it as approximate.
    val d = runCatching { LocalDate.parse(p.born.take(10)) }.getOrNull()
    val years = if (d != null) java.time.Period.between(d, today).years else today.year - by
    if (years !in 0..120) return if (hebrew) "נ. $by" else "b. $by"
    val age = if (d != null) "$years" else "~$years"
    return if (hebrew) "נ. $by · גיל $age" else "b. $by · age $age"
}

/**
 * Finds photos and life dates of artists and songwriters on Wikipedia + Wikidata, carefully:
 * a result is used only if the Wikidata entry is a person or a music group AND its name matches
 * (in Hebrew or English). Results (including "not found") are cached on the phone.
 */
class PeopleLookup(dir: File, baseClient: OkHttpClient) {
    constructor(context: Context, baseClient: OkHttpClient) : this(context.filesDir, baseClient)
    private val http = baseClient.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }
    private val file = File(dir, "people_cache_v8.json") // new version: re-checks everyone (bands: until when; other names of a person must be whole ones; where performers are from)
    private val cache = LinkedHashMap<String, PersonInfo>(256, 0.75f, true)
    private val lock = Mutex()
    private val keyLocks = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
    private var loaded = false
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // Changes arriving while a save waits or runs are folded into one more save.
    private val saveSignal = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)

    init {
        io.launch { for (u in saveSignal) { delay(3_000); writeCache() } }
    }

    /** Set when a request in this lookup failed (network, rate limit, server error): don't remember "not found". */
    private class Trouble : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<Trouble>
        @Volatile var failed = false
    }

    /** Runs [block] holding the lock for [key]; the lock is dropped afterwards so the map doesn't grow forever. */
    private suspend fun <T> withKey(key: String, block: suspend () -> T): T {
        val m = keyLocks.getOrPut(key) { Mutex() }
        try {
            return m.withLock { block() }
        } finally {
            if (!m.isLocked) keyLocks.remove(key, m)
        }
    }

    /** Occupations that fit someone credited on a song (music, or writing for lyricists). */
    private val musicJobs = setOf(
        "Q177220", "Q639669", "Q753110", "Q36834", "Q822146", "Q488205", "Q183945", "Q49757", "Q855091", "Q486748",
        "Q2252262", "Q130857", "Q1259917", "Q158852", "Q36180", "Q482980", "Q28389", "Q1028181", "Q2643890", "Q386854",
        "Q806349", "Q1075651", "Q1198887", "Q10800557", "Q2865819", "Q584301", "Q4351403", "Q6168364", "Q1350157",
        "Q12800682", "Q15981151", "Q2405480", "Q1327329", "Q19723482", "Q20669622", "Q55960555",
    )

    /** Writing or painting alone isn't enough for a one-word name: "Grant" would be President Grant, a writer too. */
    private val weakJobs = setOf("Q36180", "Q482980", "Q49757", "Q28389", "Q1028181")

    /** Could this person have been on a recording of [year]? (Lyricists may be poets of any earlier time.) */
    private suspend fun fits(p: PersonInfo?, year: Int?, performer: Boolean): PersonInfo? {
        if (p == null || p.isGroup && !performer) return p
        val born = p.born?.take(4)?.toIntOrNull(); val died = p.died?.take(4)?.toIntOrNull()
        val tooYoung = year != null && born != null && born > year - (if (p.isGroup) -1 else 5)
        // Nobody recorded songs before the 1880s; a one-word name of someone that old is a namesake.
        val tooOld = died != null && died < 1885 && (performer || normalizeName(p.query).split(' ').size == 1)
        if (tooYoung || tooOld) { logNamed("people") { "${p.query}: ${p.qid} doesn't fit a song of $year, left out" }; return null }
        return p
    }

    /** Extra occupations accepted only for radio hosts (never for people credited on songs). */
    private val hostJobs = musicJobs + setOf(
        "Q1930187", // journalist
        "Q2722764", // radio personality
        "Q947873", // television presenter
        "Q13590141", // presenter
        "Q1371925", // announcer
        "Q33999", // actor
        "Q245068", // comedian
        "Q6625963", // novelist
        "Q1607826", // editor
        "Q578109", // television producer
        "Q2986228", // sports commentator
    )

    private val groupTypes = setOf(
        "Q215380", "Q5741069", "Q2088357", "Q216337", "Q9212979", "Q281643", "Q641066", "Q56816954", "Q105543609",
    )

    /** People on a song (performer first), merged when one person has several roles. */
    suspend fun forSong(song: SongInfo, hebrew: Boolean, lookUp: Boolean = true, /** told each time one more is found, with everyone so far */ onFound: suspend (List<SongPerson>) -> Unit = {}): List<SongPerson> =
        forOwnFile(song.ownFile) { people(song, hebrew, lookUp && !song.guessed, onFound) }

    private suspend fun people(song: SongInfo, hebrew: Boolean, lookUp: Boolean, onFound: suspend (List<SongPerson>) -> Unit): List<SongPerson> {
        val list = mutableListOf<SongPerson>()
        val credited = song.lyricists + song.composers + song.writers
        fun add(name: String?, alt: String?, mark: (SongPerson) -> SongPerson) {
            val n = name?.trim()?.let(::closed)?.takeIf { it.isNotEmpty() } ?: return
            var i = list.indexOfFirst { same(it.name, n) || (alt != null && same(it.name, alt)) }
            // Only a last name, and the performer is the one person here who has it: that is who is meant.
            if (i < 0) wholeName(n, list.filter { it.performer }.map { it.name }, credited.mapNotNull { it.name(hebrew) })?.let { w -> i = list.indexOfFirst { it.name == w } }
            if (i >= 0) list[i] = mark(list[i]) else list += mark(SongPerson(n))
        }
        fun Person.marked(f: (SongPerson) -> SongPerson): (SongPerson) -> SongPerson = { s -> f(s).let { if (it.mbid == null && mbid != null) it.copy(mbid = mbid) else it } }
        val artist = if (hebrew) song.artistHe ?: song.artist else song.artistEn ?: song.artist
        val artistAlt = if (hebrew) song.artistEn else song.artistHe
        // "אבנר טואג,שי המבר" or "A feat. B": one card per artist. But a band whose name has a comma
        // ("Earth, Wind & Fire") is one act: the whole name is looked up first.
        var parts = splitArtists(artist)
        if (parts.size > 1 && artist.contains(',') && lookUp) {
            val whole = runCatching { lookup(artist, artistAlt, performer = true, hint = SongHint(song.inHebrew, song.year)) }.getOrNull()
            if (whole?.found == true && whole.isGroup) parts = listOf(artist)
        }
        val altParts = splitArtists(artistAlt).takeIf { it.size == parts.size }
        parts.forEachIndexed { i, a -> add(a, altParts?.get(i)) { it.copy(performer = true) } }
        song.lyricists.forEach { p -> add(p.name(hebrew), p.name(!hebrew), p.marked { it.copy(words = true) }) }
        song.composers.forEach { p -> add(p.name(hebrew), p.name(!hebrew), p.marked { it.copy(music = true) }) }
        song.writers.forEach { p -> add(p.name(hebrew), p.name(!hebrew), p.marked { it.copy(writer = true) }) }
        val alts = HashMap<String, String?>()
        parts.forEachIndexed { i, a -> alts[a] = altParts?.get(i) }
        credited.forEach { p -> p.name(hebrew)?.let { alts[it] = p.name(!hebrew) } }
        // Everyone credited is kept (a whole Lyrics or Music row mustn't disappear); only the first
        // few are looked up, the rest show their names.
        if (!lookUp) return mergeSamePeople(list)
        val hint = SongHint(song.inHebrew, song.year)
        val known = list.toTypedArray(); val turn = Mutex()
        // Two at a time, the performers first: one who takes long doesn't hold up the others.
        kotlinx.coroutines.coroutineScope { val two = kotlinx.coroutines.sync.Semaphore(2)
            for (i in list.indices.take(8)) launch { two.acquire(); try {
                val sp = list[i]
                val info = try { fits(lookup(sp.name, alts[sp.name], sp.performer, hint), song.year, sp.performer) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
                if (info != null) turn.withLock { known[i] = sp.copy(info = info); onFound(mergeSamePeople(known.toList())) }
            } finally { two.release() } }
        }
        return mergeSamePeople(known.toList())
    }

    private fun same(a: String, b: String) = normalizeName(a) == normalizeName(b)

    /**
     * The hosts of a show ("אפי טריגר", "עם אסף ליברמן וקובי מידן"), each with a photo and
     * years when Wikipedia knows them. Hosts may be journalists or presenters, but the name
     * must still match the Wikipedia entry exactly.
     */
    suspend fun forHosts(text: String): List<SongPerson> = hostNames(text).map { n ->
        SongPerson(n, host = true, info = runCatching { lookupHost(n) }.getOrNull())
    }

    private suspend fun lookupHost(name: String): PersonInfo? {
        if (isGarbled(name) || name.isBlank()) return null
        val key = "host:" + normalizeName(name)
        return withKey(key) hostLookup@{
            cacheGet(key)?.let { c ->
                if (c.found || System.currentTimeMillis() - c.checkedAt < 7 * 24 * 3600_000L) return@hostLookup c.takeIf { it.found }
            }
            val trouble = Trouble()
            val found = kotlinx.coroutines.withContext(trouble) {
                runCatching { find(name, name, hostJobs, hostOnly = true) }.getOrNull()
                    ?: runCatching { wikidataSearch(name, name, hostJobs, hostOnly = true) }.getOrNull()
            }
            if (found == null && trouble.failed) {
                logNamed("people") { "host $name → lookup failed (will retry)" }
                return@hostLookup null
            }
            val info = (found ?: PersonInfo(query = key)).copy(query = key, checkedAt = System.currentTimeMillis())
            logNamed("people") { "host $name → found=${info.found} photo=${info.imageUrl != null} ${info.qid ?: ""}" }
            cachePut(key, info)
            info.takeIf { it.found }
        }
    }

    /** Forgets earlier "not found" results for these names, so they're looked up again. */
    suspend fun forgetMisses(names: Collection<String>) {
        val keys = names.flatMap { n -> (splitArtists(n) + n).map { normalizeName(it) } + hostNames(n).map { "host:" + normalizeName(it) } }.toSet()
        lock.withLock {
            load()
            // The listener asked to look again: everything about these names is looked up afresh.
            keys.forEach { k -> cache.remove(k) }
        }
    }

    /**
     * The Hebrew name of an artist or band known by an English name (e.g. "The High Windows" →
     * "החלונות הגבוהים"), from Wikipedia/Wikidata. Several artists ("A, B") need all of them found.
     */
    suspend fun hebrewName(artist: String): String? {
        val parts = splitArtists(artist).ifEmpty { listOf(artist) }
        val he = parts.map { p -> lookup(p, performer = true)?.nameHe?.takeIf { hasHebrew(it) } ?: return null }
        return he.joinToString(", ")
    }

    /** Each credited artist with their Hebrew name, or null where none was found. */
    suspend fun hebrewNames(artist: String): List<Pair<String, String?>> =
        splitArtists(artist).ifEmpty { listOf(artist) }.take(4)
            .map { p -> p to runCatching { lookup(p, performer = true) }.getOrNull()?.nameHe?.takeIf { hasHebrew(it) } }

    /**
     * Finds one person/band. Different names are looked up at the same time; the same name
     * asked for twice at once is looked up only once. The cache is locked only briefly.
     */
    suspend fun lookup(name: String, alt: String? = null, performer: Boolean = false, hint: SongHint? = null): PersonInfo? {
        if (isGarbled(name) || name.isBlank() || isFolk(name) || !tellsSomeone(name)) return null
        val key = normalizeName(name)
        val found = together("$key|$performer") { withKey(key) { lookupOne(name, alt, performer, key) } } ?: return null
        if (hint?.fits(found) == false) {
            logNamed("people") { "$name: ${found.qid} is another band of that name, left out" }
            return null
        }
        return found
    }

    private val flying = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Deferred<PersonInfo?>>()
    /**
     * One search for everyone who asks for the same person, and it goes on when they leave (another tab,
     * the player closed): the next one to ask finds it done.
     */
    private suspend fun together(key: String, work: suspend () -> PersonInfo?): PersonInfo? {
        // (Work on a file of yours stays marked as that: its names never reach the log.)
        val own = currentCoroutineContext()[OwnFile]; val k = key + (own != null)
        val job: kotlinx.coroutines.Deferred<PersonInfo?> = flying.computeIfAbsent(k) { io.async(own ?: kotlin.coroutines.EmptyCoroutineContext) { try { work() } finally { flying.remove(k) } } }
        return job.await()
    }

    private suspend fun cacheGet(key: String): PersonInfo? = lock.withLock { load(); cache[key] }

    internal suspend fun cachePut(key: String, info: PersonInfo) = lock.withLock {
        cache[key] = info
        while (cache.size > 800) cache.remove(cache.keys.first())
        scheduleSave()
    }

    private suspend fun lookupOne(name: String, alt: String?, performer: Boolean, key: String): PersonInfo? {
        cacheGet(key)?.let { c ->
            // A performer still without a photo: try Deezer once.
            if (performer && c.imageUrl == null && !c.deezerTried) {
                val withPhoto = deezerPhoto(c, name, alt)
                cachePut(key, withPhoto)
                return withPhoto.takeIf { it.found }
            }
            // Retry "not found" after a week, and check found people again after 45 days (a new photo, a death).
            val age = System.currentTimeMillis() - c.checkedAt
            if ((c.found && age < 45 * 24 * 3600_000L) || (!c.found && age < 7 * 24 * 3600_000L)) return c.takeIf { it.found }
        }
        val tries = buildList {
            // Hebrew first when we have it: "Hi Five" alone finds an American band of the same
            // name, while "היי פייב" finds the Israeli one.
            alt?.takeIf { hasHebrew(it) && !hasHebrew(name) }?.let { add(it) }
            add(name)
            // "Simon & Garfunkel" is one act, but "A feat. B" or "A & B" may be found only by the first name.
            FIRST_ARTIST_SPLIT.split(name).first().trim()
                .takeIf { it != name && it.length > 1 }?.let { add(it) }
            alt?.takeIf { it.isNotBlank() && it != name && !hasHebrew(it) }?.let { add(it) }
            // Short or common names ("Five") need a hint to find the act rather than the word.
            if (!hasHebrew(name)) { add("$name band"); add("$name singer") }
        }
        val trouble = Trouble()
        var result: PersonInfo? = null
        kotlinx.coroutines.withContext(trouble) {
            for (q in tries) {
                result = runCatching { find(q, name) }.getOrNull()
                if (result != null) break
            }
            // Last: Wikidata itself (Israeli artists with only a Hebrew Wikipedia page).
            if (result == null) {
                result = listOfNotNull(name, alt?.takeIf { !hasHebrew(it) }).distinct().firstNotNullOfOrNull { n ->
                    runCatching { wikidataSearch(n, name, musicJobs, hostOnly = false) }.getOrNull()
                }
            }
        }
        // A failed request is not "not found": don't remember it, try again next time.
        if (result == null && trouble.failed) {
            logNamed("people") { "$name → lookup failed (will retry)" }
            return null
        }
        var info = (result ?: PersonInfo(query = name)).copy(query = name, checkedAt = System.currentTimeMillis())
        // Singers and bands missing a Wikipedia photo usually have one on Deezer.
        if (info.imageUrl == null && (performer || info.found)) info = deezerPhoto(info, name, alt, performer)
        logNamed("people") { "$name${alt?.let { " / $it" } ?: ""} → found=${info.found} he=${info.nameHe ?: "-"} en=${info.nameEn ?: "-"} photo=${info.imageUrl != null} ${info.qid ?: ""}" }
        cachePut(key, info)
        return info.takeIf { it.found }
    }

    /**
     * Artist photo from Deezer's public catalog, used only when Deezer's artist name matches.
     * Deezer's grey placeholder (no real photo) is ignored.
     */
    private suspend fun deezerPhoto(info: PersonInfo, name: String, alt: String?, performer: Boolean = true): PersonInfo {
        val trouble = Trouble()
        val out = kotlinx.coroutines.withContext(trouble) { deezerPhotoInner(info, name, alt, performer) }
        // Deezer couldn't be reached: leave "tried" unset so it's asked again later.
        return if (out.imageUrl == null && trouble.failed) out.copy(deezerTried = info.deezerTried) else out
    }

    private suspend fun deezerPhotoInner(info: PersonInfo, name: String, alt: String?, performerHint: Boolean = true): PersonInfo {
        val names = listOfNotNull(name, alt, info.nameEn, info.nameHe).distinct()
        for (n in names) {
            // Exact-name search first ("The The" otherwise finds The Weeknd, The Who…), then a plain search.
            val hits = listOf("artist:\"$n\"", n).flatMap { q ->
                runCatching { get("https://api.deezer.com/search/artist", mapOf("q" to q, "limit" to "25")) }.getOrNull()
                    ?.let { r -> (r["data"] as? JsonArray)?.mapNotNull { it as? JsonObject } }.orEmpty()
            }
            if (hits.isEmpty()) continue
            val exact = hits.filter { a -> a.s("name")?.let { an -> names.any { normalizeName(it) == normalizeName(an) } } == true }
                .maxByOrNull { (it["nb_fan"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() ?: 0L }
            val hit = exact ?: hits.firstOrNull { a -> a.s("name")?.let { an -> names.any { nameMatches(it, an) && nameMatches(an, it) } } == true }
            val pic = hit?.let { it.s("picture_big") ?: it.s("picture_medium") }
                ?.takeIf { !it.contains("/artist//") && !it.contains("/images/artist/d41d8cd98f00b204e9800998ecf8427e") }
            // A photo may be added to someone already identified on Wikipedia/Wikidata. Deezer alone
            // may only identify someone by an exact name of two words or more ("Eden" or "Five"
            // could be any of several artists): better no photo than the wrong person.
            // Deezer's name must be exactly the person's. A one-word name ("Eden", "Rita") is trusted only for
            // a performer already identified on Wikipedia, and only the best-known act of that name.
            val words = normalizeName(hit?.s("name").orEmpty()).split(' ').count { it.isNotBlank() }
            val trusted = exact != null && hit === exact && (words >= 2 || (info.found && performerHint))
            if (pic != null && trusted) return info.copy(found = true, imageUrl = pic, deezerTried = true)
        }
        return info.copy(deezerTried = true)
    }

    private suspend fun find(q: String, original: String, jobs: Set<String> = musicJobs, hostOnly: Boolean = false): PersonInfo? {
        val lang = if (hasHebrew(q)) "he" else "en"
        val search = get("https://$lang.wikipedia.org/w/api.php", mapOf(
            "action" to "query", "list" to "search", "srsearch" to q, "srlimit" to "4", "format" to "json",
        ))
        val titles = ((search["query"] as? JsonObject)?.get("search") as? JsonArray)
            ?.mapNotNull { (it as? JsonObject)?.s("title") }.orEmpty()
        if (titles.isEmpty()) return null
        val pages = get("https://$lang.wikipedia.org/w/api.php", mapOf(
            "action" to "query", "prop" to "pageprops|pageimages", "titles" to titles.joinToString("|"),
            "piprop" to "thumbnail", "pithumbsize" to "240", "format" to "json", "redirects" to "1",
        ))
        val byTitle = ((pages["query"] as? JsonObject)?.get("pages") as? JsonObject)?.values
            ?.mapNotNull { it as? JsonObject }
            ?.associateBy { it.s("title") ?: "" }.orEmpty()
        // Keep Wikipedia's ranking.
        val ordered = titles.mapNotNull { t -> byTitle[t] ?: byTitle.values.firstOrNull { it.s("title")?.equals(t, true) == true } }
            .ifEmpty { byTitle.values.toList() }
        val qids = ordered.mapNotNull { (it["pageprops"] as? JsonObject)?.s("wikibase_item") }.distinct()
        val thumbs = ordered.mapNotNull { p ->
            val id = (p["pageprops"] as? JsonObject)?.s("wikibase_item") ?: return@mapNotNull null
            id to (p["thumbnail"] as? JsonObject)?.s("source")
        }.toMap()
        return pick(qids, thumbs, q, original, jobs, hostOnly)
    }

    /**
     * Wikidata's own search, tried last: finds Israeli artists known by an English name who have
     * only a Hebrew Wikipedia page ("Dikla"). Only entries with a Hebrew Wikipedia page count,
     * so a foreign namesake isn't picked.
     */
    private suspend fun wikidataSearch(q: String, original: String, jobs: Set<String>, hostOnly: Boolean): PersonInfo? {
        if (hasHebrew(q)) return null
        val r = get("https://www.wikidata.org/w/api.php", mapOf(
            "action" to "wbsearchentities", "search" to q, "language" to "en", "uselang" to "en",
            "type" to "item", "limit" to "7", "format" to "json",
        ))
        val qids = (r["search"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.s("id") }.orEmpty()
        return pick(qids, emptyMap(), q, original, jobs, hostOnly, needHebrewPage = true)
    }

    /** The first of [qids] that is a person (with a fitting occupation) or a band, and whose name matches. */
    private suspend fun pick(
        qids: List<String>, thumbs: Map<String, String?>, q: String, original: String, jobs: Set<String>, hostOnly: Boolean,
        needHebrewPage: Boolean = false,
    ): PersonInfo? {
        if (qids.isEmpty()) return null
        val ents = (get("https://www.wikidata.org/w/api.php", mapOf(
            "action" to "wbgetentities", "ids" to qids.joinToString("|"), "props" to "claims|labels|aliases|sitelinks",
            "sitefilter" to "hewiki", "languages" to "he|en|mul", "format" to "json",
        ))["entities"] as? JsonObject) ?: return null
        for (qid in qids) {
            val e = ents[qid] as? JsonObject ?: continue
            if (needHebrewPage && ((e["sitelinks"] as? JsonObject)?.get("hewiki") == null)) continue
            val claims = e["claims"] as? JsonObject ?: continue
            val types = claims.ids("P31")
            val human = "Q5" in types
            val group = !human && (types.any { it in groupTypes } || ("P527" in claims && "P571" in claims))
            if (!human && !group) continue
            if (hostOnly && !human) continue
            // People must have a music/writing occupation listed (avoids e.g. a 1902-born naval
            // officer who shares a songwriter's name). Better no photo than the wrong person.
            val oneWord = normalizeName(original).split(' ').size == 1
            val fitting = if (oneWord && !hostOnly) jobs - weakJobs else jobs
            if (human && claims.ids("P106").none { it in fitting }) continue
            // (Someone's other names count only when they are the same whole name: a writer born "Ben Harper Lee" isn't the singer Ben Harper.)
            val labels = listOfNotNull(e.label("he"), e.label("en")) + (e.aliases("he") + e.aliases("en") + e.aliases("mul")).filter { group || wholeAlias(q, it) || wholeAlias(original, it) }
            if (labels.none { nameMatches(q, it) || nameMatches(original, it) }) continue
            // A one-word name must be what the person is called, not one of many other names listed for them.
            if (oneWord && human && listOfNotNull(e.label("he"), e.label("en"), (e["sitelinks"] as? JsonObject)?.let { (it["hewiki"] as? JsonObject)?.s("title") })
                    .none { nameMatches(q, it) || nameMatches(original, it) } && claims.strings("P742").none { normalizeName(it) == normalizeName(original) }) continue
            // A short band name must be the band's own name, not one of its nicknames ("The Mothers").
            if (group && normalizeName(original).split(' ').count { it != "the" } <= 2 &&
                listOfNotNull(e.label("he"), e.label("en")).none { nameMatches(q, it) || nameMatches(original, it) }) continue
            // A host's name must be the person's full name (shows' texts can hold other names).
            if (hostOnly && labels.none { normalizeName(it.substringBefore(" (")) == normalizeName(original) }) continue
            val thumb = thumbs[qid]
            val p18 = claims.strings("P18").firstOrNull()
            val image = thumb ?: p18?.let {
                "https://commons.wikimedia.org/wiki/Special:FilePath/" + java.net.URLEncoder.encode(it.replace(' ', '_'), "UTF-8").replace("+", "%20") + "?width=240"
            }
            val band = if (human) null to null else claims.bandSpan()
            return PersonInfo(
                query = original, found = true, qid = qid,
                nameHe = e.label("he")?.let(::stripQualifier), nameEn = e.label("en")?.let(::stripQualifier), imageUrl = image, isGroup = group,
                born = if (human) claims.date("P569") else band.first, died = if (human) claims.date("P570") else band.second, mb = claims.strings("P434").firstOrNull(),
                israeli = "Q801" in claims.ids("P27") || "Q801" in claims.ids("P495"),
                countryId = (claims.lasting(if (human) "P27" else "P495") + claims.lasting("P495")).let { l -> l.firstOrNull { it == "Q801" } ?: l.firstOrNull { it in COUNTRIES } ?: l.firstOrNull() },
                cityId = (claims.lasting("P740") + claims.lasting("P19")).firstOrNull(),
            )
        }
        return null
    }

    private suspend fun get(url: String, params: Map<String, String>): JsonObject {
        val u = url.toHttpUrl().newBuilder().apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        val wiki = u.host.endsWith("wikipedia.org") || u.host.endsWith("wikidata.org") || u.host.endsWith("wikimedia.org")
        val trouble = coroutineContext[Trouble]
        return try {
            // Wikipedia/Wikidata share one gate with the song lookups (one request at a time,
            // spaced, pausing when they ask); Deezer has its own pace.
            val gate = Gates.forHost(u.host)
            if (wiki && gate != null) gate.run { fetch(u) } else fetch(u)
        } catch (e: IOException) {
            if (isTemporary(e)) trouble?.failed = true
            throw e
        }
    }

    /** Where the song's performer is from, for the moving pictures and the insights. Asked for once; null: not known. */
    suspend fun home(song: SongInfo): Home? {
        val p = forSong(song, song.inHebrew).firstOrNull { it.performer }?.info?.takeIf { it.found } ?: return null
        if (p.countryId == null && p.cityId == null) return null
        val key = "home:${p.countryId}:${p.cityId}"; val old = cacheGet(key)?.takeIf { System.currentTimeMillis() - it.checkedAt < 180 * 24 * 3600_000L }
        val at = old ?: run {
            suspend fun claim(q: String, pid: String): List<String> = (get("https://www.wikidata.org/w/api.php", mapOf("action" to "wbgetclaims", "entity" to q, "property" to pid, "format" to "json"))["claims"] as? JsonObject)?.let { it.lasting(pid) + it.strings(pid) }.orEmpty()
            val iso = p.countryId?.let { COUNTRIES[it] ?: claim(it, "P297").firstOrNull { c -> c.length == 2 } }?.takeIf { it in ISO } // (Not a country that is no more.)
            // The city only when it lies in that country: born somewhere else says little about the music.
            val city = p.cityId?.takeIf { val lies = claim(it, "P17"); p.countryId == null || p.countryId in lies || iso == "GB" && "Q145" in lies }
            val names = city?.let { ((get("https://www.wikidata.org/w/api.php", mapOf("action" to "wbgetentities", "ids" to it, "props" to "labels", "languages" to "he|en|mul", "format" to "json"))["entities"] as? JsonObject)?.get(it) as? JsonObject) }
            PersonInfo(query = key, found = true, qid = iso, nameHe = names?.label("he")?.let(::stripQualifier), nameEn = names?.label("en")?.let(::stripQualifier), checkedAt = System.currentTimeMillis()).also { cachePut(key, it) }
        }
        return Home(at.qid, at.nameHe, at.nameEn, p.isGroup)
    }

    /** What came of asking for someone's dates. */
    sealed interface Dates { data class Known(val info: PersonInfo) : Dates; data object NotFound : Dates; data object NotReached : Dates }

    /**
     * When someone was born and died, from their MusicBrainz entry (asked for only when you open them;
     * at most one request a second goes there).
     */
    suspend fun dates(p: SongPerson): Dates {
        val id = p.mbid ?: return Dates.NotFound
        cacheGet("mb:$id")?.takeIf { System.currentTimeMillis() - it.checkedAt < (if (it.found) 120 else 30) * 24 * 3600_000L }?.let { return if (it.found) Dates.Known(it) else Dates.NotFound }
        return try {
            val o = Gates.musicBrainz.run { fetch("https://musicbrainz.org/ws/2/artist/$id?fmt=json".toHttpUrl()) }
            val life = o["life-span"] as? JsonObject; val born = life?.s("begin"); val died = life?.s("end")
            val over = (life?.get("ended") as? JsonPrimitive)?.content == "true"; val info = PersonInfo(query = "mb:$id", found = born != null || died != null, born = born, died = died, active = born != null && died == null && !over, isGroup = o.s("type").let { it == "Group" || it == "Orchestra" || it == "Choir" }, checkedAt = System.currentTimeMillis())
            cachePut("mb:$id", info); if (info.found) Dates.Known(info) else Dates.NotFound
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Dates.NotReached }
    }

    /** [p] with what Wikidata doesn't say: when a band ended or that it goes on, or somebody's years. Null: MusicBrainz couldn't be asked now. */
    suspend fun wholeLife(p: PersonInfo, mbid: String? = null): PersonInfo? {
        val id = p.mb ?: mbid; val now = Lives.of(p); if (id == null || !Lives.open(now)) return now
        return when (val d = dates(SongPerson(p.query, mbid = id))) {
            is Dates.Known -> p.copy(born = p.born ?: d.info.born, died = d.info.died, active = p.isGroup && d.info.active).also { Lives.put(p, it) }
            Dates.NotFound -> p; Dates.NotReached -> null
        }
    }

    private suspend fun fetch(u: okhttp3.HttpUrl): JsonObject = withContext(Dispatchers.IO) {
        if (u.host == "api.deezer.com") deezerPace()
        http.newCall(Request.Builder().url(u).build()).execute().use { r ->
            if (!r.isSuccessful) throw HttpStatus(r.code, PoliteGate.parseRetryAfter(r.header("Retry-After")))
            val text = r.body?.string() ?: "{}"
            // A page that isn't JSON (a busy page) is a temporary problem, not "not found".
            val o = try { json.parseToJsonElement(text) as? JsonObject } catch (e: Exception) { throw HttpStatus(503) } ?: JsonObject(emptyMap())
            (o["error"] as? JsonObject)?.let { err ->
                val code = (err["code"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
                // Deezer "too many requests" (4, 700), Wikimedia "slow down" / internal errors.
                if (code == "4" || code == "700" || code == "ratelimited" || code == "maxlag" || code.startsWith("internal_api_error")) throw HttpStatus(503)
            }
            o
        }
    }

    private val deezerLock = kotlinx.coroutines.sync.Mutex()
    @Volatile private var lastDeezer = 0L
    /** Deezer is asked at most about five times a second. */
    private suspend fun deezerPace() = deezerLock.withLock {
        val wait = lastDeezer + 200 - System.currentTimeMillis()
        if (wait > 0) kotlinx.coroutines.delay(wait)
        lastDeezer = System.currentTimeMillis()
    }

    private suspend fun load() {
        if (loaded) return
        withContext(Dispatchers.IO) {
            runCatching { file.parentFile?.listFiles { f -> f.name.startsWith("people_cache_v") && f.name != file.name }?.forEach { it.delete() } }
            if (file.exists()) {
                val text = runCatching { file.readText() }.getOrElse { return@withContext } // try again next time
                runCatching { json.decodeFromString(ListSerializer(PersonInfo.serializer()), text) }
                    .onSuccess { list -> list.forEach { cache[if (it.query.startsWith("host:") || it.query.startsWith("mb:") || it.query.startsWith("home:")) it.query else normalizeName(it.query)] = it } }
                    // Unreadable: set it aside rather than failing on every lookup.
                    .onFailure { runCatching { file.renameTo(File(file.parentFile, file.name + ".bad")) } }
            }
            loaded = true
        }
    }

    /** Writes the cache a few seconds after a change (not on every lookup). */
    private fun scheduleSave() { saveSignal.trySend(Unit) }

    private suspend fun writeCache() {
        val list = lock.withLock { cache.values.toList() }
        runCatching {
            file.saveText(json.encodeToString(ListSerializer(PersonInfo.serializer()), list))
        }
    }

    companion object {
        private fun JsonObject.s(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content

        /** (A name written the same in every language stands only under "mul" there.) */
        private fun JsonObject.label(lang: String): String? = ((this["labels"] as? JsonObject)?.get(lang) as? JsonObject)?.s("value") ?: if (lang == "en") label("mul")?.takeIf { !hasHebrew(it) } else null

        private fun JsonObject.aliases(lang: String): List<String> =
            ((this["aliases"] as? JsonObject)?.get(lang) as? JsonArray)?.mapNotNull { (it as? JsonObject)?.s("value") }.orEmpty()

        private fun JsonObject.values(pid: String): List<JsonObject> =
            (this[pid] as? JsonArray)?.mapNotNull { it as? JsonObject }
                // Wikidata marks wrong old values "deprecated" and the best one "preferred".
                ?.filter { it.s("rank") != "deprecated" }?.sortedByDescending { it.s("rank") == "preferred" }
                ?.mapNotNull { (it["mainsnak"] as? JsonObject)?.get("datavalue") as? JsonObject }.orEmpty()

        /** Those that still hold (no end date), the best one first. */
        private fun JsonObject.lasting(pid: String): List<String> = (this[pid] as? JsonArray)?.mapNotNull { it as? JsonObject }?.filter { it.s("rank") != "deprecated" && (it["qualifiers"] as? JsonObject)?.containsKey("P582") != true }?.sortedByDescending { it.s("rank") == "preferred" }
            ?.mapNotNull { (((it["mainsnak"] as? JsonObject)?.get("datavalue") as? JsonObject)?.get("value") as? JsonObject)?.s("id") }.orEmpty()

        private fun JsonObject.ids(pid: String): List<String> = values(pid).mapNotNull { (it["value"] as? JsonObject)?.s("id") }

        private fun JsonObject.strings(pid: String): List<String> = values(pid).mapNotNull { (it["value"] as? JsonPrimitive)?.content }

        /** Wikidata time "+1947-02-06T00:00:00Z" with precision 11 (day) / 9 (year) → "1947-02-06" / "1947". */
        private fun JsonObject.date(pid: String): String? = dates(pid).firstOrNull()

        /** From when to when a band was there. One that came together again after its last end has no end. */
        private fun JsonObject.bandSpan(): Pair<String?, String?> {
            val begins = dates("P2031"); val ends = dates("P2032"); val last = ends.maxByOrNull { it.take(4) }
            return (dates("P571") + begins).minByOrNull { it.take(4) } to (date("P576") ?: last?.takeIf { l -> begins.none { it.take(4) > l.take(4) } && ends.size >= begins.size })
        }

        private fun JsonObject.dates(pid: String): List<String> = values(pid).mapNotNull(::day)

        private fun day(value: JsonObject): String? {
            val v = value["value"] as? JsonObject ?: return null
            val time = v.s("time") ?: return null
            val precision = (v["precision"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 9
            // "20th century" or "the 1950s" is not a year.
            if (precision < 9) return null
            val m = Regex("^\\+?(\\d{4})-(\\d{2})-(\\d{2})").find(time) ?: return null
            val (y, mo, d) = m.destructured
            return if (precision >= 11 && mo != "00" && d != "00") "$y-$mo-$d" else y
        }

        /** "A, B", "A feat. B", "A ft. B", "A x B" → separate artists ("A & B" stays: often one act). */
        /**
         * One entry per real person: a singer credited as writer under another name
         * (sombr = Shane Boose) is the same Wikipedia entry, same photo or same name in the other language.
         */
        fun mergeSamePeople(list: List<SongPerson>): List<SongPerson> {
            val out = mutableListOf<SongPerson>()
            for (p in list) {
                val i = out.indexOfFirst { samePerson(it, p) }
                if (i < 0) out += p
                else {
                    val o = out[i]
                    out[i] = o.copy(
                        performer = o.performer || p.performer, words = o.words || p.words,
                        music = o.music || p.music, writer = o.writer || p.writer, info = o.info ?: p.info, host = o.host || p.host,
                    )
                }
            }
            return out
        }

        /**
         * The performer a credit of one word ("Taib") stands for: the one performer with that last
         * name, when nobody else credited on the song has it. Null: not that clear.
         */
        fun wholeName(word: String, performers: List<String>, credited: List<String>): String? {
            val w = normalizeName(word)
            if (w.isEmpty() || ' ' in w) return null
            val who = (performers + credited).distinctBy { normalizeName(it) }.filter { normalizeName(it).endsWith(" $w") }
            return who.singleOrNull()?.takeIf { it in performers }
        }

        /** Enough of a name to look someone up by: two letters or digits besides a "Jr.". */
        fun tellsSomeone(name: String): Boolean = !isNameSuffix(name) && name.count { it.isLetterOrDigit() } >= 2

        /** Which picture a link shows: the same photo has many links on Wikipedia, one for each size. */
        fun pictureKey(url: String): String {
            val path = url.substringBefore('?')
            fun name(s: String) = runCatching { java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s).replace(' ', '_')
            return when {
                "Special:FilePath/" in path -> "w:" + name(path.substringAfter("Special:FilePath/"))
                "wikimedia.org" in path && "/thumb/" in path -> "w:" + name(path.substringBeforeLast('/').substringAfterLast('/'))
                "wikimedia.org" in path -> "w:" + name(path.substringAfterLast('/'))
                "dzcdn.net" in path -> "d:" + path.substringBeforeLast('/').substringAfterLast('/')
                else -> url
            }
        }

        /** One picture never stands for two people: the first who has it keeps it, the others go without. */
        fun onePictureEach(people: List<SongPerson>, taken: List<SongPerson> = emptyList()): List<SongPerson> {
            val seen = taken.mapNotNullTo(HashSet()) { p -> p.info?.imageUrl?.let { pictureKey(it) } }
            return people.map { p -> val u = p.info?.imageUrl; if (u == null || seen.add(pictureKey(u))) p else p.copy(info = p.info.copy(imageUrl = null)) }
        }

        private fun samePerson(a: SongPerson, b: SongPerson): Boolean {
            val qa = a.info?.qid
            if (qa != null && qa == b.info?.qid) return true
            // (The same picture says nothing: a photo of two people stands on both their pages.)
            val na = listOfNotNull(a.name, a.info?.nameHe, a.info?.nameEn).map { normalizeName(it) }.filter { it.isNotEmpty() }.toSet()
            return listOfNotNull(b.name, b.info?.nameHe, b.info?.nameEn).any { normalizeName(it) in na }
        }

        /** Words that make a show title a show, not a person ("מוזיקה ישראלית ברצף", "בוקר טוב ישראל"). */
        private val SHOW_WORDS = setOf(
            "מוזיקה", "מוסיקה", "חדשות", "מהדורה", "בוקר", "ערב", "לילה", "צהריים", "שבת", "שישי", "ברצף", "להיטים",
            "שירים", "ספורט", "יומן", "הסכת", "הסכתים", "רצועת", "תוכנית", "שידורים", "חוזרים", "עשורים", "פלייליסט",
            "ישראלי", "ישראלית", "טוב", "הכי", "בעולם", "מגזין", "דקות", "שעה", "מבזק", "סיכום", "השבוע", "היום",
            "live", "mix", "music", "news", "show", "radio", "non", "stop", "vip", "weekend", "vibe",
        )

        /**
         * The host named in a show's title, when the station gives no host line:
         * "עשורים עם ערן אליקים" → "ערן אליקים"; "אחינעם בר" (Galgalatz names shows after their host) → itself.
         * Null when the title is just a show's name.
         */
        fun hostFromTitle(title: String?): String? {
            val t = title?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotEmpty() && it.length <= 60 } ?: return null
            Regex("(?:^|\\s|\\|)(?:עם|בהגשת)\\s+(.+)$").find(t)?.let { m ->
                return m.groupValues[1].trim().takeIf { hostNames(it).isNotEmpty() }
            }
            val words = t.split(' ')
            if (words.size !in 2..3) return null
            // Also with Hebrew's one-letter prefixes: "הבוקר", "בלילה", "והלהיטים".
            fun showWord(w: String): Boolean {
                val x = w.lowercase().trim('!', '?', '.', ',')
                if (x in SHOW_WORDS) return true
                val p1 = x.drop(1).takeIf { x.length > 3 && x[0] in "והבלמשכ" } ?: return false
                if (p1 in SHOW_WORDS) return true
                return p1.length > 3 && p1[0] in "הבלמ" && p1.drop(1) in SHOW_WORDS
            }
            if (words.any(::showWord)) return null
            // Hebrew letters only (with ' " - for names like ג'ורג', בר-און).
            if (!t.all { it == ' ' || it == '\'' || it == '"' || it == '-' || it == '׳' || it == '״' || it in '\u05D0'..'\u05EA' }) return null
            return t
        }

        /** Names in a show's host line: "עם אסף ליברמן וקובי מידן" → [אסף ליברמן, קובי מידן]. */
        fun hostNames(text: String?): List<String> {
            var t = text?.replace(Regex("\\s+"), " ")?.trim() ?: return emptyList()
            if (t.isEmpty() || t.length > 120) return emptyList()
            t = t.replace(Regex("^(?:עם|בהגשת|הגשה:|מגיש(?:ה|ים|ות)?:?|hosted by|host:|with)\\s+", RegexOption.IGNORE_CASE), "")
            val chunks = t.split(Regex("\\s*[,;/&|]\\s*|\\s+and\\s+", RegexOption.IGNORE_CASE))
            val names = chunks.flatMap { c ->
                // Hebrew "and" is a prefix: "אסף ליברמן וקובי מידן" (split only between two full names).
                val m = Regex("^(\\S+\\s+\\S+(?:\\s+\\S+)?)\\s+ו(\\S+\\s+\\S+.*)$").find(c)
                if (m != null) listOf(m.groupValues[1], m.groupValues[2]) else listOf(c)
            }.map { it.trim().trim('-', '–', '.', ' ') }
            return names.filter { n ->
                val words = n.split(' ').size
                n.length >= 3 && words in 1..4 && n.none { it.isDigit() } && !isGarbled(n)
            }.distinct().take(3)
        }

        fun splitArtists(s: String?): List<String> {
            if (s.isNullOrBlank()) return emptyList()
            // ", The Creator" and ", Jr." belong to the name.
            return s.replace(NAME_SUFFIX, "\u0001").replace(Regex(",\\s*(?=The\\s)", RegexOption.IGNORE_CASE), "\u0001").split(ARTIST_SPLIT)
                .map { it.replace('\u0001', ',').replace(",", ", ").replace(Regex("\\s+"), " ").trim() }.map(::closed).filter { it.isNotEmpty() }.distinct()
        }

        /** A bracket the source forgot to close, closed: "אליאור אנטווי (בוי אצ'י" → "אליאור אנטווי (בוי אצ'י)". */
        fun closed(s: String): String {
            val open = s.count { it == '(' } - s.count { it == ')' }
            return when {
                open > 0 -> s.trimEnd().removeSuffix("(").trimEnd().let { if (it.count { c -> c == '(' } > it.count { c -> c == ')' }) "$it)" else it }
                open < 0 -> s.replace(")", "").trim()
                else -> s
            }
        }

        /** A credit that is a tradition ("Traditional", "עממי תימני"), not someone to look up. */
        fun isFolk(name: String): Boolean = FOLK.containsMatchIn(name.trim())

        /** "ג'יימי מילר (זמר)" → "ג'יימי מילר". */
        fun stripQualifier(s: String): String = s.replace(QUALIFIER, "").trim().ifEmpty { s }

        /** "Talma Alyagon" matches "Talma Alyagon-Rose"; "עוזי פוקס" matches "Uzi Fux". */
        private val DESCRIPTORS = setOf(
            "singer", "band", "musician", "rapper", "group", "israeli", "duo", "artist", "composer", "songwriter",
            "זמר", "זמרת", "להקה", "מוזיקאי", "ראפר", "הרכב", "צמד", "יוצר", "יוצרת", "מלחין",
        )

        /**
         * The words both names share stand at the start of the longer one ("Talma Alyagon" in "Talma
         * Alyagon Rose") or are its first and last word ("John Kennedy", "John Fitzgerald Kennedy").
         * So the band Van Halen isn't Eddie Van Halen, nor Michael Anthony Anthony Michael Hall.
         */
        private fun sameOrder(a: List<String>, b: List<String>): Boolean {
            val (short, long) = if (a.size <= b.size) a to b else b to a
            if (long.take(short.size) == short) return true
            if (long.filter { it in short } != short) return false
            return (long.first() == short.first() && long.last() == short.last()) || (long - short.toSet()).all { it in DESCRIPTORS || it == "the" }
        }

        /** The same name, or one with more words in the middle: never one that goes on after it. */
        fun wholeAlias(query: String, alias: String): Boolean {
            val a = normalizeName(query).split(" ").filter { it.isNotEmpty() }; val b = normalizeName(alias).split(" ").filter { it.isNotEmpty() }
            return a.isNotEmpty() && b.isNotEmpty() && (a == b || a.size > 1 && b.size > 1 && a.first() == b.first() && a.last() == b.last() && nameMatches(query, alias))
        }

        /** Wikidata's countries that artists come from most, so that nothing has to be asked for them. */
        private val ISO by lazy { java.util.Locale.getISOCountries().toSet() }
        private val COUNTRIES = ("Q801 IL Q30 US Q145 GB Q21 GB Q22 GB Q25 GB Q26 GB Q142 FR Q183 DE Q38 IT Q29 ES Q45 PT Q55 NL Q29999 NL Q31 BE Q39 CH Q40 AT Q34 SE Q20 NO Q35 DK Q756617 DK Q33 FI Q189 IS Q27 IE Q16 CA Q408 AU Q664 NZ Q17 JP Q884 KR Q148 CN Q668 IN Q155 BR Q96 MX Q414 AR Q739 CO Q298 CL Q419 PE Q241 CU Q766 JM Q786 DO Q1183 PR " +
            "Q159 RU Q212 UA Q36 PL Q213 CZ Q28 HU Q218 RO Q219 BG Q41 GR Q229 CY Q43 TR Q79 EG Q1028 MA Q948 TN Q262 DZ Q258 ZA Q1033 NG Q117 GH Q1041 SN Q912 ML Q114 KE Q115 ET Q822 LB Q810 JO Q805 YE Q796 IQ Q794 IR Q878 AE Q230 GE Q399 AM").split(' ').chunked(2).associate { it[0] to it[1] }

        fun nameMatches(query: String, label: String): Boolean {
            val a = normalizeName(query.replace(NICKNAME, " ")); val b = normalizeName(label.replace(NICKNAME, " "))
            if (a.isEmpty() || b.isEmpty()) return false
            if (a == b) return true
            // Initials don't count between full names ("John F. Kennedy"), but they do for a one-word
            // name: "Static" is not "Static-X".
            fun words(s: String) = s.split(" ").filter { it.isNotEmpty() }
            val full = minOf(words(a).count { it.length > 1 }, words(b).count { it.length > 1 }) >= 2
            val la = words(a).filter { it.length > 1 || !full }
            val lb = words(b).filter { it.length > 1 || !full }
            val qa = la.toSet()
            val qb = lb.toSet()
            // One-word names ("Eden") only match a label that adds a description ("Eden (singer)"), not another name.
            val extra = qb - qa
            val subset = qa.isNotEmpty() && qb.containsAll(qa) && (qa.size >= 2 || extra.all { it in DESCRIPTORS })
            if ((subset || (qb.size >= 2 && qa.containsAll(qb))) && sameOrder(la, lb)) return true
            if (hasHebrew(query) != hasHebrew(label)) {
                val x = consonantSkeleton(query); val y = consonantSkeleton(label)
                return x.length >= 3 && x == y
            }
            return false
        }
    }
}
