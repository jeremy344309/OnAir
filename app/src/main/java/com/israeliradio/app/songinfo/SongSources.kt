package com.israeliradio.app.songinfo

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private val json = Json { ignoreUnknownKeys = true }

private fun JsonObject.str(k: String): String? =
    (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

private fun JsonObject.obj(k: String): JsonObject? = this[k] as? JsonObject
private fun JsonObject.arr(k: String): JsonArray? = this[k] as? JsonArray

private val yearRe = Regex("\\b(19[0-9]{2}|20[0-9]{2})\\b")
fun firstYear(s: String?): Int? = s?.let { yearRe.find(it)?.value?.toInt() }

// Whole words only: "cover" must not match "Discovery", nor "live" match "Believe" or "Alive".
private val VERSION_LATIN = Regex("(?<![\\p{L}\\p{N}])(live|remix|karaoke|instrumental|acoustic|cover|edit|mix)(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
// Hebrew words often carry a prefix letter (ה, ב, ו…), so these are matched anywhere.
private val versionWordsHe = listOf("לייב", "רמיקס", "הופעה", "גרסה")
private val compilationWords = listOf(
    "greatest", "best of", "hits", "collection", "anthology", "essential", "definitive", "ultimate",
    "number ones", "retrospective", "the very best", "now that's what",
    "מבחר", "הטובים", "אוסף", "להיטים", "המיטב", "השירים הגדולים", "שירים נבחרים",
)
private val soundtrackWords = listOf("soundtrack", "o.s.t", "ost)", "motion picture", "music from", "music inspired", "פסקול")

/** True when [candidate] looks like a live/remix/karaoke version that the station didn't play. */
fun isOtherVersion(candidate: String, raw: String): Boolean {
    val c = candidate.lowercase(); val r = raw.lowercase()
    val inRaw = VERSION_LATIN.findAll(r).map { it.value }.toSet()
    if (VERSION_LATIN.findAll(c).any { it.value !in inRaw }) return true
    return versionWordsHe.any { c.contains(it) && !r.contains(it) }
}

fun isCompilation(album: String?): Boolean = album != null && compilationWords.any { album.lowercase().contains(it) }

/**
 * How "original" a release is, lower first: the studio album, then a single/EP, then a soundtrack,
 * then a compilation (best-of, hits, various artists). The song's own year is taken separately
 * (earliest release anywhere), so even a song found only on a later compilation shows its first year.
 */
fun releaseTier(album: String?, albumArtist: String? = null): Int {
    val a = album?.lowercase() ?: return 1
    return when {
        isCompilation(a) || albumArtist?.lowercase()?.let { it == "various artists" || it == "אמנים שונים" } == true -> 3
        soundtrackWords.any { a.contains(it) } -> 2
        a.endsWith(" - single") || a.endsWith(" - ep") -> 1
        else -> 0
    }
}

data class CatalogMatch(
    val title: String,
    val artist: String,
    val album: String?,
    val year: Int?,
    val artworkUrl: String?,
    val genre: String?,
    val isSingle: Boolean,
    /** Length of the recording, when the catalog says. */
    val durationMs: Long? = null,
    /** Year of [album] itself (may be later than [year], the song's first release). */
    val albumYear: Int? = null,
    /** Apple's ID for the song. */
    val appleId: String? = null,
)

/**
 * True when [artist] is the station's artist or one of its other known names (Hebrew/English).
 * With [title] exactly the station's title, a spelling variant sharing a word is accepted too
 * ("HaDag Nachash" for "Hadag Nahash").
 */
private fun anyArtist(artist: String, raw: RawSong, alts: List<String>, title: String? = null): Boolean =
    (listOf(raw.artist) + alts).any { artistsMatch(artist, it) || crossScriptArtistMatch(artist, it) } ||
        (title != null && sameTitle(title, raw.title) && (listOf(raw.artist) + alts).any { looseArtistsMatch(artist, it) })

/** Apple iTunes Search API: https://itunes.apple.com/search?entity=song&term=… */
object ITunesParser {
    /**
     * @param alts the artist's other names (Hebrew/English)
     * @param trustTitle an ID lookup (from Shazam): the title may be in the other script, so only the artist is checked
     */
    fun parse(text: String, raw: RawSong, alts: List<String> = emptyList(), trustTitle: Boolean = false): CatalogMatch? {
        val results = json.parseToJsonElement(text).jsonObject.arr("results") ?: return null
        val candidates = results.mapNotNull { it as? JsonObject }.filter { o ->
            val track = o.str("trackName") ?: return@filter false
            val artist = o.str("artistName") ?: ""
            o.str("kind") == "song" && (trustTitle || titlesMatch(track, raw.title)) &&
                anyArtist(artist, raw, alts, track) &&
                (trustTitle || !isOtherVersion(track + " " + (o.str("collectionName") ?: ""), raw.title))
        }
        if (candidates.isEmpty()) return null
        return pick(candidates.filter { anyArtist(it.str("artistName") ?: "", raw, alts) }.ifEmpty { candidates }, raw)
    }

    private fun pick(candidates: List<JsonObject>, raw: RawSong): CatalogMatch {
        // (Artists matched only loosely are used only when no exact artist match exists.)
        // Prefer the original release: studio album, then single/EP, then soundtrack, then compilation;
        // within each, the earliest.
        val best = candidates.sortedWith(
            compareBy<JsonObject>({ releaseTier(it.str("collectionName"), it.str("collectionArtistName")) }, { it.str("releaseDate") ?: "9999" }),
        ).first()
        val earliestYear = candidates.mapNotNull { firstYear(it.str("releaseDate")) }.filter { it > 1900 }.minOrNull()
        val album = best.str("collectionName")
        return CatalogMatch(
            title = best.str("trackName")!!,
            artist = best.str("artistName") ?: raw.artist,
            album = album,
            year = earliestYear,
            artworkUrl = best.str("artworkUrl100")?.replace(Regex("/\\d+x\\d+bb\\."), "/600x600bb."),
            genre = best.str("primaryGenreName"),
            isSingle = album?.endsWith(" - Single") == true,
            durationMs = best.str("trackTimeMillis")?.toLongOrNull(),
            albumYear = firstYear(best.str("releaseDate")),
            appleId = (best["trackId"] as? kotlinx.serialization.json.JsonPrimitive)?.content,
        )
    }
}

/** Deezer search API: https://api.deezer.com/search?q=… (used when iTunes has no match). */
object DeezerParser {
    fun parse(text: String, raw: RawSong, alts: List<String> = emptyList()): CatalogMatch? {
        val data = json.parseToJsonElement(text).jsonObject.arr("data") ?: return null
        val items = data.mapNotNull { it as? JsonObject }
        val exact = items.firstOrNull { o ->
            val title = o.str("title") ?: return@firstOrNull false
            titlesMatch(title, raw.title) && anyArtist(o.obj("artist")?.str("name") ?: "", raw, alts) && !isOtherVersion(title, raw.title)
        }
        val best = exact ?: items.firstOrNull { o ->
            val title = o.str("title") ?: return@firstOrNull false
            val artist = o.obj("artist")?.str("name") ?: ""
            titlesMatch(title, raw.title) && anyArtist(artist, raw, alts, title) &&
                !isOtherVersion(title, raw.title)
        } ?: return null
        val album = best.obj("album")
        return CatalogMatch(
            title = best.str("title")!!,
            artist = best.obj("artist")?.str("name") ?: raw.artist,
            album = album?.str("title"),
            year = null,
            artworkUrl = album?.str("cover_xl") ?: album?.str("cover_big"),
            genre = null,
            isSingle = false,
            durationMs = best.str("duration")?.toLongOrNull()?.times(1000),
        )
    }
}

data class Credits(
    val lyricists: List<Person> = emptyList(),
    val composers: List<Person> = emptyList(),
    val writers: List<Person> = emptyList(),
    val year: Int? = null,
    val album: String? = null,
    val artistName: String? = null,
    /** The album's own Wikipedia page, when the source links to it. */
    val albumPage: String? = null,
    /** Where the credits came from (shown in the diagnostic report). */
    val source: String? = null,
) {
    val hasCredits: Boolean get() = lyricists.isNotEmpty() || composers.isNotEmpty() || writers.isNotEmpty()
}

private fun person(name: String): Person = if (hasHebrew(name)) Person(he = name) else Person(en = name)

/** MusicBrainz (https://musicbrainz.org/ws/2/) recording search and lookup. */
object MusicBrainzParser {
    /** IDs of recordings that match, best first. */
    fun searchIds(text: String, raw: RawSong, altArtist: String? = null): List<Pair<String, Int?>> = searchIds(text, raw, listOfNotNull(altArtist))

    fun searchIds(text: String, raw: RawSong, alts: List<String>): List<Pair<String, Int?>> {
        val recs = json.parseToJsonElement(text).jsonObject.arr("recordings") ?: return emptyList()
        return recs.mapNotNull { it as? JsonObject }.filter { r ->
            val score = r["score"]?.jsonPrimitive?.intOrNull ?: 0
            val title = r.str("title") ?: return@filter false
            val credit = r.arr("artist-credit")?.mapNotNull { (it as? JsonObject)?.str("name") }?.joinToString(" ") ?: ""
            score >= 80 && titlesMatch(title, raw.title) && !isOtherVersion(title, raw.title) &&
                r.arr("artist-credit").orEmpty().mapNotNull { (it as? JsonObject)?.str("name") }.plus(credit).any { anyArtist(it, raw, alts, title) }
        }.sortedBy { isOtherVersion(it.str("disambiguation") ?: "", raw.title) } // studio versions first
            .map { it.str("id")!! to firstYear(it.str("first-release-date")) }
    }

    fun parseRecording(text: String): Credits {
        val r = json.parseToJsonElement(text).jsonObject
        val lyricists = mutableListOf<Person>()
        val composers = mutableListOf<Person>()
        val writers = mutableListOf<Person>()
        r.arr("relations")?.forEach { rel ->
            val work = (rel as? JsonObject)?.obj("work") ?: return@forEach
            work.arr("relations")?.forEach { wr ->
                val o = wr as? JsonObject ?: return@forEach
                val name = o.obj("artist")?.str("name") ?: return@forEach
                when (o.str("type")) {
                    "lyricist", "librettist" -> lyricists += person(name)
                    "composer" -> composers += person(name)
                    "writer" -> writers += person(name)
                }
            }
        }
        val years = r.arr("releases")?.mapNotNull { firstYear((it as? JsonObject)?.str("date")) } ?: emptyList()
        return Credits(
            lyricists = lyricists.distinctBy { it.key() },
            composers = composers.distinctBy { it.key() },
            writers = writers.distinctBy { it.key() },
            year = (years + listOfNotNull(firstYear(r.str("first-release-date")))).minOrNull(),
        )
    }
}

/** Reads song infoboxes from Hebrew and English Wikipedia wikitext. */
object WikiInfobox {
    private val BOX_START = Regex("\\{\\{\\s*(סינגל|שיר|תבנית:סינגל|Infobox song|Infobox single|Infobox Song|Infobox Single)\\s*[|\\n]")

    /** Top-level parameters of the first song/single infobox, or null if none. */
    fun params(wikitext: String): Map<String, String>? = allParams(wikitext).firstOrNull()

    /** Parameters of every song/single infobox on the page (a page can describe several versions). */
    fun allParams(wikitext: String): List<Map<String, String>> =
        BOX_START.findAll(wikitext).mapNotNull { boxAt(wikitext, it) }.toList()

    private fun boxAt(wikitext: String, start: MatchResult): Map<String, String>? {
        var depth = 0
        var i = start.range.first
        var end = -1
        while (end < 0) {
            if (i >= wikitext.length - 1) return null
            if (wikitext.startsWith("{{", i)) { depth++; i += 2; continue }
            if (wikitext.startsWith("}}", i)) { depth--; i += 2; if (depth == 0) end = i; continue }
            i++
        }
        val body = wikitext.substring(start.range.last + 1, end - 2)
        // Split on '|' that is not inside {{ }} or [[ ]].
        val parts = mutableListOf<String>()
        val sb = StringBuilder()
        var t = 0; var l = 0; var k = 0
        while (k < body.length) {
            when {
                body.startsWith("{{", k) -> { t++; sb.append("{{"); k += 2; continue }
                body.startsWith("}}", k) -> { t--; sb.append("}}"); k += 2; continue }
                body.startsWith("[[", k) -> { l++; sb.append("[["); k += 2; continue }
                body.startsWith("]]", k) -> { l--; sb.append("]]"); k += 2; continue }
                body[k] == '|' && t == 0 && l == 0 -> { parts += sb.toString(); sb.clear() }
                else -> sb.append(body[k])
            }
            k++
        }
        parts += sb.toString()
        return parts.mapNotNull { p ->
            val eq = p.indexOf('=')
            if (eq <= 0) null else p.substring(0, eq).trim() to p.substring(eq + 1).trim()
        }.toMap()
    }

    /** Link targets in a field ("[[רעש (להקה)|רעש]]" → "רעש (להקה)"). */
    fun linkTargets(value: String?): List<String> = if (value.isNullOrBlank()) emptyList() else
        Regex("\\[\\[([^\\]|]+)(?:\\|[^\\]]*)?\\]\\]").findAll(value).map { it.groupValues[1].trim() }
            .filterNot { it.contains(':') }.toList()

    private fun stripRefs(v: String): String = v
        .replace(Regex("<ref[^>]*/>"), "")
        .replace(Regex("<ref[^>]*>.*?</ref>", RegexOption.DOT_MATCHES_ALL), "")
        .replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        .replace(Regex("\\{\\{\\s*(הערה|efn|refn|sfn|cite)[^{}]*\\}\\}", RegexOption.IGNORE_CASE), "")

    /** Names from a credits field: link texts if any, otherwise a comma/line separated list. */
    fun names(value: String?): List<String> {
        if (value.isNullOrBlank()) return emptyList()
        val v = stripRefs(value)
        val links = Regex("\\[\\[([^\\]|]+)(?:\\|([^\\]]+))?\\]\\]").findAll(v)
            .filterNot { it.groupValues[1].contains(':') }
            .map { (it.groupValues[2].ifBlank { it.groupValues[1] }).trim() }
            .toList()
        val plain = v.replace(Regex("\\[\\[[^\\]]*\\]\\]"), "\n")
            .replace(Regex("\\{\\{\\s*(hlist|ubl|unbulleted list|flatlist|plainlist)\\s*\\|?", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("\\{\\{[^{}]*\\}\\}"), "")
            .replace("}}", "\n").replace("{{", "\n")
            .split(Regex("<br\\s*/?>|\\n|\\*|,|;|\\|| and | & ", RegexOption.IGNORE_CASE))
            .map { it.trim().trim('\'', '"', '(', ')', '-', '–') }
            .filter { it.length in 2..60 && !it.contains('=') && it.any { c -> c.isLetter() } }
            .filterNot { w -> w in setOf("ו", "בהשתתפות", "featuring", "feat.", "with", "עם") }
            .filterNot { hasHebrew(it) && it.split(" ").size > 4 } // Hebrew prose, not a name
        return (links + plain).flatMap { splitHebrewAnd(it) }
            .map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { it.length in 2..60 }
            .distinctBy { normalizeName(it) }
    }

    /**
     * "דולב רם ופן חזות" → ["דולב רם", "פן חזות"]. Splits at a word starting with
     * "ו" only when at least two words come before it, so names like "אבי ורד" stay whole.
     */
    fun splitHebrewAnd(s: String): List<String> {
        if (!hasHebrew(s)) return listOf(s)
        val words = s.trim().split(Regex("\\s+"))
        val i = (2 until words.size).firstOrNull { words[it].length > 2 && words[it].startsWith("ו") } ?: return listOf(s)
        val first = words.subList(0, i).joinToString(" ")
        val rest = (listOf(words[i].substring(1)) + words.subList(i + 1, words.size)).joinToString(" ")
        return listOf(first) + splitHebrewAnd(rest)
    }

    /** Credits from a Hebrew Wikipedia song page, if its infobox is about [raw]. */
    fun hebrewCredits(wikitext: String, raw: RawSong, artistAlt: String?, pageTitle: String): Credits? =
        hebrewCredits(wikitext, raw.title, listOfNotNull(raw.artist, artistAlt), pageTitle, verified = false)

    private fun field(p: Map<String, String>, vararg keys: String): String? = keys.firstNotNullOfOrNull { k -> p[k]?.takeIf { it.isNotBlank() } }

    /**
     * Credits from a Hebrew Wikipedia song page. A page can hold several infoboxes (a song and
     * its later cover): the one whose performer is one of [artists] is used. When [verified]
     * (the page's Wikidata item names this performer) a box without a performer field is
     * accepted too, but a box naming someone else never is.
     */
    fun hebrewCredits(wikitext: String, title: String, artists: List<String>, pageTitle: String, verified: Boolean): Credits? {
        val boxes = allParams(wikitext)
        if (boxes.isEmpty()) return null
        val qualifier = Regex("\\(שיר של ([^)]+)\\)").find(pageTitle)?.groupValues?.get(1)
        fun performerOk(name: String) = artists.any { a -> artistsMatch(name, a) || crossScriptArtistMatch(name, a) }
        fun boxPerformers(p: Map<String, String>): List<String> {
            val f = field(p, "מאת", "אמן", "ביצוע", "מבצע", "מבצעים") ?: return emptyList()
            return (names(f) + linkTargets(f).map { it.substringBefore(" (").trim() }).distinct()
        }
        val titled = boxes.filter { p -> titlesMatch(field(p, "שם") ?: pageTitle.substringBefore(" ("), title) }
        val box = titled.firstOrNull { p -> boxPerformers(p).any(::performerOk) }
            ?: titled.firstOrNull { p -> boxPerformers(p).isEmpty() && (verified || (qualifier != null && performerOk(qualifier))) }
            ?: return null
        val both = names(field(box, "מילים ולחן", "מילים ולחן ע\"י"))
        val lyr = (names(field(box, "כותב", "מילים", "פזמונאי", "תמלילן")) + both).distinctBy { normalizeName(it) }
        val com = (names(field(box, "מלחין", "לחן")) + both).distinctBy { normalizeName(it) }
        val wri = if (lyr.isEmpty() && com.isEmpty()) names(field(box, "כתיבה", "כותבים")) else emptyList()
        val performers = boxPerformers(box)
        return Credits(
            lyricists = lyr.map { Person(he = it) },
            composers = com.map { Person(he = it) },
            writers = wri.map { Person(he = it) },
            year = firstYear(field(box, "יצא לאור", "שנה")),
            album = names(field(box, "אלבום")).firstOrNull(),
            artistName = performers.firstOrNull { hasHebrew(it) },
            albumPage = linkTargets(field(box, "אלבום")).firstOrNull(),
        )
    }

    /** Credits from an English Wikipedia song page (songwriters are not split into words/music). */
    fun englishCredits(wikitext: String, raw: RawSong, artistAlt: String?): Credits? {
        val p = params(wikitext) ?: return null
        val artistField = p["artist"] ?: ""
        // The field is wikitext ("[[Queen (band)|Queen]]"): compare the names in it.
        val fieldNames = (names(artistField) + linkTargets(artistField).map { it.substringBefore(" (").trim() }).distinct()
        val artistOk = fieldNames.any { f -> artistsMatch(f, raw.artist) || (artistAlt != null && artistsMatch(f, artistAlt)) }
        val titleOk = titlesMatch(p["name"] ?: "", raw.title)
        if (!artistOk || !titleOk) return null
        val lyr = names(p["lyricist"])
        val com = names(p["composer"])
        val writers = if (lyr.isEmpty() && com.isEmpty()) names(p["writer"] ?: p["songwriter"] ?: p["writers"]) else emptyList()
        return Credits(
            lyricists = lyr.map { Person(en = it) },
            composers = com.map { Person(en = it) },
            writers = writers.map { Person(en = it) },
            year = firstYear(p["released"]),
            album = names(p["album"]).firstOrNull(),
        )
    }

    fun searchTitles(text: String): List<String> = runCatching {
        json.parseToJsonElement(text).jsonObject.obj("query")?.arr("search")
            ?.mapNotNull { (it as? JsonObject)?.str("title") } ?: emptyList()
    }.getOrDefault(emptyList())

    fun wikitextOf(text: String): String? = runCatching {
        json.parseToJsonElement(text).jsonObject.obj("parse")?.obj("wikitext")?.str("*")
    }.getOrNull()
}

/** Kan's song recognition endpoint (used on kan.org.il): title + artists, or nothing. */
object KanTrackParser {
    data class KanTrack(
        val title: String,
        val artists: List<String>,
        val program: String?,
        val programImage: String?,
        val endTime: java.time.Instant? = null,
    )

    fun parse(text: String, now: java.time.Instant = java.time.Instant.now()): KanTrack? {
        if (text.isBlank()) return null
        val o = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val title = o.str("title")?.takeIf { it != "Unknown" } ?: return null
        val artists = (o["artists"] as? JsonArray)?.mapNotNull { e ->
            when (e) {
                is JsonObject -> e.str("name")
                else -> runCatching { e.jsonPrimitive.contentOrNull }.getOrNull()
            }
        }?.filter { it.isNotBlank() } ?: emptyList()
        if (artists.isEmpty()) return null
        val pd = o.obj("programData")
        val end = o.str("endTime")?.let { runCatching { java.time.Instant.parse(it) }.getOrNull() }
        // Kan keeps returning the last song for a while after it ends; ignore stale ones.
        if (end != null && end.isBefore(now.minusSeconds(60))) return null
        val img = pd?.str("imageSrc")?.let { if (it.startsWith("/")) "https://www.kan.org.il$it" else it }
        return KanTrack(title, artists, pd?.str("programName"), img, end)
    }
}

@Suppress("unused")
private fun JsonElement.safeObj(): JsonObject? = this as? JsonObject

/** A website answered with an error code (kept apart from network failures). */
class HttpStatus(val code: Int, val retryAfterMs: Long? = null) : java.io.IOException("HTTP $code")

/**
 * True when a failed request is worth trying again later (no connection, timeout, "too many
 * requests", server error) rather than a real "not found" (e.g. 404, 400).
 */
fun isTemporary(e: Throwable): Boolean = e is java.io.IOException && (e !is HttpStatus || e.code == 429 || e.code >= 500)
