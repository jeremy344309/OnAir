package com.israeliradio.app.songinfo

import kotlinx.serialization.Serializable
import java.net.URLEncoder

// Patterns used on every song and every candidate: compiled once.
private val SPACES = Regex("\\s+")
private val HE_MARKS = Regex("[֑-ׇ]")
private val QUOTES = Regex("[׳״'\"`’\u00B4\u2018\u02BC\u02B9\u201C\u201D\u201E]")
private val COMBINING = Regex("\\p{Mn}+")
private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")
private val BRACKETS = Regex("\\s*[(\\[][^)\\]]*[)\\]]")
private val VERSION_SUFFIX = Regex("\\s+-\\s+.*(remaster|version|edit|mix|live|mono|stereo).*$", RegexOption.IGNORE_CASE)
private val FEAT_SUFFIX = Regex("\\s+(feat\\.?|ft\\.?|featuring|בהשתתפות|מארח(?:ת|ים)?)\\s+.*$", RegexOption.IGNORE_CASE)
private val TZ = Regex("t(?:z|s(?!h))")
private val DOUBLED = Regex("(.)\\1+")

/** A person credited on a song, with names in Hebrew and/or English when known. */
@Serializable
data class Person(val he: String? = null, val en: String? = null, /** MusicBrainz's number for this person, when the credit came from there */ val mbid: String? = null) {
    fun name(hebrew: Boolean): String? = if (hebrew) he ?: en else en ?: he
    fun key(): String = normalizeName(en ?: he ?: "")
}

/**
 * Everything known about a song. Only [artist] and [title] are guaranteed
 * (they come from the station); every other field is optional and filled in
 * from free music databases when a confident match is found.
 */
@Serializable
data class SongInfo(
    val artist: String,
    val title: String,
    val artistHe: String? = null,
    val artistEn: String? = null,
    val titleHe: String? = null,
    val titleEn: String? = null,
    val album: String? = null,
    val isSingle: Boolean = false,
    /** The song's first release year (earliest known anywhere). */
    val year: Int? = null,
    /** Year of [album] itself, when known (a later reissue or compilation can differ from [year]). */
    val albumYear: Int? = null,
    val artworkUrl: String? = null,
    val lyricists: List<Person> = emptyList(),
    val composers: List<Person> = emptyList(),
    /** Songwriters when the source doesn't separate words from music. */
    val writers: List<Person> = emptyList(),
    val genre: String? = null,
    /** Where [genre] came from: "iTunes", "Shazam" or "tags" (the file's own). */
    val genreFrom: String? = null,
    /** Length of the recording, when known. */
    val durationMs: Long? = null,
    /** "shazam" when the song was recognised from the audio rather than named by the station. */
    val identifiedBy: String? = null,
    /** True once all lookups have finished (successfully or not). */
    val complete: Boolean = false,
    /** Standard recording code (from Shazam), used to find the exact recording. */
    val isrc: String? = null,
    /** Apple Music song ID (from Shazam or the catalog). */
    val appleId: String? = null,
    /** The song's Wikidata item, once verified. */
    val wikidataId: String? = null,
    /** Where the writers came from (wikipedia, wikidata, album, musicbrainz, zemereshet). */
    val creditSource: String? = null,
    /** Lookup rules version and time of the last full lookup (to look again for missing writers). */
    val rules: Int = 0,
    val checkedAt: Long = 0,
    /** The performer is Israeli (Wikidata): only then is an English-letters title worth a Shazam check. */
    val israeliArtist: Boolean = false,
    /** Apple's album ID and store (for the album's track list). */
    val collectionId: String? = null,
    val collectionCountry: String? = null,
    /** MusicBrainz recording and release (players, track list fallback). */
    val mbRecording: String? = null,
    val mbRelease: String? = null,
    /** Writers listed for the whole album only (shown labelled "Album credits", never as the song's). */
    val albumLyricists: List<Person> = emptyList(),
    val albumComposers: List<Person> = emptyList(),
    /** A site failed during the last lookup: missing parts are looked up again after a day. */
    val partial: Boolean = false,
    /** The song of a file of yours: its names are never written to the log. */
    val ownFile: Boolean = false,
    /** Its names were only read off the file's name: shown, never sent anywhere. */
    val guessed: Boolean = false,
) {
    val key: String get() = songKey(artist, title)

    fun displayTitle(hebrew: Boolean): String = (if (hebrew) titleHe else titleEn)?.takeUnless { spacelessHebrew(it) && !spacelessHebrew(title) } ?: title
    fun displayArtist(hebrew: Boolean): String = (if (hebrew) artistHe else artistEn)?.takeUnless { spacelessHebrew(it) && !spacelessHebrew(artist) } ?: artist

    val isHebrewSong: Boolean get() = hasHebrew(title) || hasHebrew(artist) || hasHebrew(titleHe ?: "")

    /**
     * The song itself is in Hebrew (judged by its title, so an Israeli singer's English song,
     * e.g. Noa Kirel – "Unicorn", counts as English).
     */
    val inHebrew: Boolean get() = hasHebrew(title) || hasHebrew(titleHe ?: "")
}

/**
 * Whether to show [song]'s names in Hebrew. "By song" (the default): Hebrew songs in Hebrew,
 * all others in English / their original names. Otherwise the fixed choice, or the app's language.
 */
fun songInHebrew(mode: com.israeliradio.app.data.SongLanguage, song: SongInfo?, uiHebrew: Boolean): Boolean = when (mode) {
    com.israeliradio.app.data.SongLanguage.BY_SONG -> song?.inHebrew ?: uiHebrew
    com.israeliradio.app.data.SongLanguage.HEBREW -> true
    com.israeliradio.app.data.SongLanguage.ENGLISH -> false
    com.israeliradio.app.data.SongLanguage.AUTO -> uiHebrew
}

data class CreditLabels(
    val wordsAndMusic: String,
    val words: String,
    val music: String,
    val writtenBy: String,
    val single: String,
)

val LABELS_EN = CreditLabels("Lyrics & music", "Lyrics", "Music", "Written by", "Single")
val LABELS_HE = CreditLabels("מילים ולחן", "מילים", "לחן", "כתיבה", "סינגל")

/** "Words & music: A" when the same people did both, otherwise "Words: A · Music: B". */
fun creditsLine(song: SongInfo, hebrew: Boolean, labels: CreditLabels = if (hebrew) LABELS_HE else LABELS_EN): String? {
    fun names(list: List<Person>) = list.mapNotNull { it.name(hebrew) }.distinct().joinToString(", ")
    val lyr = song.lyricists
    val com = song.composers
    return when {
        lyr.isNotEmpty() && com.isNotEmpty() && lyr.map { it.key() }.toSet() == com.map { it.key() }.toSet() ->
            "${labels.wordsAndMusic}: ${names(lyr)}"
        lyr.isNotEmpty() || com.isNotEmpty() -> listOfNotNull(
            names(lyr).takeIf { it.isNotEmpty() }?.let { "${labels.words}: $it" },
            names(com).takeIf { it.isNotEmpty() }?.let { "${labels.music}: $it" },
        ).joinToString(" · ")
        song.writers.isNotEmpty() -> "${labels.writtenBy}: ${names(song.writers)}"
        else -> null
    }?.takeIf { it.isNotBlank() }
}

/** "Album · 2013", "Single · 2013", "2013" or null. */
fun albumLine(song: SongInfo, hebrew: Boolean): String? {
    val labels = if (hebrew) LABELS_HE else LABELS_EN
    val album = when {
        song.isSingle || song.album?.endsWith(" - Single") == true -> labels.single
        song.album.isNullOrBlank() -> null
        // A name whose spaces were lost by the store ("לאזכרתיכמהיופיישבי") is better left out.
        spacelessHebrew(song.album) -> null
        else -> song.album.removeSuffix(" - Single").removeSuffix(" - EP")
    }
    return listOfNotNull(album, song.year?.toString()).joinToString(" · ").ifBlank { null }
}

/** A web page with the song's lyrics: Shironet for Hebrew songs, Genius otherwise. */
fun lyricsUrl(song: SongInfo): String {
    val q = URLEncoder.encode("${song.title} ${song.artist}", "UTF-8")
    return if (song.isHebrewSong) "https://shironet.mako.co.il/search?q=$q" else "https://genius.com/search?q=$q"
}

// ---------------------------------------------------------------- parsing raw titles

/** The artist and title as the station reported them. */
data class RawSong(
    val artist: String, val title: String,
    /** From a file of yours (its tags, its name or its sound): never named in the log. */
    val ownFile: Boolean = false,
    /** Read off the file's name: never looked up anywhere. */
    val guessed: Boolean = false,
) {
    val key: String get() = songKey(artist, title)
    fun flipped() = copy(artist = title, title = artist)
}

/**
 * Work for a song of your own files: whatever is looked up for it, no line of the log names it.
 * (Goes with the coroutine, so every step below knows it without being told.)
 */
class OwnFile : kotlin.coroutines.AbstractCoroutineContextElement(OwnFile) { companion object Key : kotlin.coroutines.CoroutineContext.Key<OwnFile> }

suspend fun isOwnFileWork(): Boolean = kotlin.coroutines.coroutineContext[OwnFile] != null

/** Runs [work] as [OwnFile] work when [own] says so. */
suspend fun <T> forOwnFile(own: Boolean, work: suspend () -> T): T =
    if (own && !isOwnFileWork()) kotlinx.coroutines.withContext(OwnFile()) { work() } else work()

/** A line for the log that names a song or a person: left out when it is about a file of yours. */
suspend fun logNamed(tag: String, line: () -> String) { if (!isOwnFileWork()) com.israeliradio.app.Diag.log(tag, line()) }

private val junkWords = listOf("http", "www.", "powered by", "adswizz", "adw_ad", "station id", "spot block")
/** Whole words that mark ads, jingles and station text (English and Hebrew). */
private val JUNK_WORD = Regex("(?i)(?<![\\p{L}])(advert|advertisement|commercial|jingle|promo|cdn|פרסומת|פרסומות|חסות|מבזק|חדשות|שידור חי|האזינו|להזמנות|לפרטים|חייגו|מוגש בחסות)(?![\\p{L}])")
/** Text that is only a placeholder. */
private val PLACEHOLDER = setOf("unknown", "untitled", "various", "various artists", "n a", "na", "null")
/** Real names too ("Title" is a hit song, "None" a band): only a placeholder when both sides are. */
private val WEAK_PLACEHOLDER = setOf("artist", "title", "none")
private val PHONE = Regex("(?:\\*\\d{3,5}\\b|\\b0\\d{1,2}-?\\d{7}\\b|\\b1-?[78]00-?\\d{3}-?\\d{3,4}\\b)")
private val DOMAIN = Regex("(?i)\\b[a-z0-9-]+\\.(co\\.il|com|net|org|fm|io|tv|radio)\\b")

/**
 * Parses a stream title such as "Artist - Title" (the common convention), including
 * iHeart's 'Artist - text="Title" song_spot="M" …' format. Returns null for
 * station names, ads, jingles and other non-song text.
 */
fun parseStreamTitle(raw: String?, stationKeys: List<String> = emptyList()): RawSong? {
    var t = raw?.let { cleanText(repairMojibake(it)) } ?: return null
    if (t.length < 3 || t.length > 200) return null
    // Some stations' servers turn Hebrew into "????? ??" before sending it: nothing to recover.
    if (isGarbled(t)) return null
    // iHeart / Revma style metadata
    val textAttr = Regex("text=\"([^\"]*)\"").find(t)
    if (textAttr != null) {
        val spot = Regex("song_spot=\"([^\"]*)\"").find(t)?.groupValues?.get(1)
        if (spot != null && spot != "M") return null
        val artist = t.substring(0, textAttr.range.first).trim().removeSuffix("-").trim()
        t = "$artist - ${textAttr.groupValues[1]}"
    }
    val low = t.lowercase()
    if (junkWords.any { low.contains(it) }) return null
    if (JUNK_WORD.containsMatchIn(t) || PHONE.containsMatchIn(t) || DOMAIN.containsMatchIn(t)) return null
    val idx = t.indexOf(" - ")
    if (idx <= 0) return null
    val artist = t.substring(0, idx).trim().trim('-', '|', ' ')
    val title = t.substring(idx + 3).trim().trim('-', '|', ' ')
    if (artist.length < 1 || title.length < 1) return null
    // A side with no letters or digits left once lost characters are removed ("???? ????").
    fun lost(x: String) = x.none { it.isLetterOrDigit() } || isGarbled(x)
    if (lost(artist) || lost(title)) return null
    // Both numbers: a frequency or a code, not a song ("22" by Taylor Swift is fine).
    if (artist.all { it.isDigit() || it == '.' } && title.all { it.isDigit() || it == '.' }) return null
    val na = normalizeName(artist); val nt = normalizeName(title)
    if (na in PLACEHOLDER || nt in PLACEHOLDER) return null
    if ((na in WEAK_PLACEHOLDER || na.isEmpty()) && (nt in WEAK_PLACEHOLDER || nt.isEmpty())) return null
    val norm = normalizeName(t)
    if (stationKeys.any { it.isNotEmpty() && (norm == it || normalizeName(artist) == it) }) return null
    return RawSong(artist, title)
}

// ---------------------------------------------------------------- matching helpers

/**
 * Text whose letters were lost on the way ("????? ?? - ???? ???"): at least two question marks
 * or replacement characters, making up half or more of the visible characters.
 */
fun isGarbled(s: String): Boolean {
    val bad = s.count { it == '?' || it == '\uFFFD' }
    if (bad < 2) return false
    val visible = s.count { !it.isWhitespace() && it !in "-–|.,:;'\"()" }
    return bad * 2 >= visible
}

fun hasHebrew(s: String): Boolean = s.any { it in '֐'..'׿' }

// Quote marks go before decomposing (´ would otherwise become a space plus an accent).
fun normalizeName(s: String): String = java.text.Normalizer.normalize(s.replace(JOINERS, " ").replace(QUOTES, ""), java.text.Normalizer.Form.NFKD)
    .replace(COMBINING, "") // accents (é → e) and Hebrew vowel marks
    .lowercase()
    .replace(HE_MARKS, "")
    .replace(QUOTES, "")
    .replace(NON_WORD, " ")
    .trim()

private val SHOW_WORDS = setOf("with", "the", "show", "by", "a", "and", "עם", "תוכנית", "תכנית", "התוכנית", "התכנית", "של")

/** True for a show that is just its host's name ("Dana Levi", "עם דנה לוי"), so the name isn't shown twice. */
fun sameShowAndHost(program: String, host: String): Boolean {
    fun words(s: String) = normalizeName(s).split(' ').filter { it.isNotEmpty() && it !in SHOW_WORDS }.toSet()
    val h = words(host)
    return h.isNotEmpty() && words(program) == h
}

/** Title without "(feat. …)", "(Live)", "- Remastered 2011" and similar decorations. */
fun normalizeTitle(s: String): String = normalizeName(
    s.replace(BRACKETS, " ")
        .replace(VERSION_SUFFIX, "")
        .replace(FEAT_SUFFIX, ""),
)

fun songKey(artist: String, title: String): String = normalizeName(artist) + "|" + normalizeTitle(title)

/** Word-overlap similarity between 0 and 1. */
fun similarity(a: String, b: String): Double {
    val x = normalizeTitle(a).split(" ").filter { it.isNotEmpty() }.toSet()
    val y = normalizeTitle(b).split(" ").filter { it.isNotEmpty() }.toSet()
    if (x.isEmpty() || y.isEmpty()) return 0.0
    return (x intersect y).size.toDouble() / (x union y).size
}

/** Hebrew maqaf (בית־ספר) and dashes join words: compare them as spaces. */
private val JOINERS by lazy { Regex("[\u05BE\u2010-\u2015]") }
private fun forMatch(s: String) = s.replace(JOINERS, " ")

/** A title and, when the station adds a subtitle ("יהלומים - בלינג בלינג"), the part before it. */
private fun titleForms(s: String): Set<String> =
    (listOf(normalizeTitle(forMatch(s)), normalizeTitle(forMatch(s.substringBefore(" - ")))) +
        // "As Though We Were Orphans / Na'amid P'nei Yetomim": each side of " / " too.
        (if (s.contains(" / ")) s.split(" / ").map { normalizeTitle(forMatch(it)) } else emptyList()))
        .filter { it.isNotEmpty() }.toSet()

/**
 * Same song title. Equal after removing decorations, or nearly the same words; a title that only
 * starts with the other one counts only for longer titles ("אהבה" is not "אהבה גדולה"). Symmetric.
 */
fun titlesMatch(a: String, b: String): Boolean {
    val fa = titleForms(a); val fb = titleForms(b)
    if (fa.isEmpty() || fb.isEmpty()) return false
    if (fa.any { it in fb }) return true
    if (similarity(forMatch(a), forMatch(b)) >= 0.75) return true
    val na = normalizeTitle(forMatch(a)); val nb = normalizeTitle(forMatch(b))
    val (short, long) = if (na.length <= nb.length) na to nb else nb to na
    return short.split(' ').size >= 2 && short.length >= 8 && long.startsWith("$short ")
}

private val ARTIST_PARTS = Regex("\\s*(?:,|;|&|\\+|/| x | vs\\.? | feat\\.? | ft\\.? | featuring | and | with | ו(?=[א-ת]{2,} [א-ת]))\\s*", RegexOption.IGNORE_CASE)
private val LEADING_THE = Regex("^(the|ה)\\s+")

private fun artistParts(s: String): List<String> =
    s.split(ARTIST_PARTS).map { normalizeName(forMatch(it)).replace(LEADING_THE, "") }.filter { it.isNotEmpty() }

/**
 * Same artist (or one of the credited artists). A part must match as a whole name: "עומר אדם" is
 * not "עומר דן" and "The Beatles" is not "The Who". A one-letter-off first name is accepted when
 * the surname is the same ("Yehunatan Gefen" / "Yehonatan Gefen").
 */
fun artistsMatch(a: String, b: String): Boolean {
    val x = artistParts(a) + normalizeName(forMatch(a)).replace(LEADING_THE, "")
    val y = artistParts(b) + normalizeName(forMatch(b)).replace(LEADING_THE, "")
    return x.any { p -> y.any { q -> sameName(p, q) } }
}

/**
 * The older, forgiving test (any shared word of two letters or more): "Hadag Nahash" and
 * "HaDag Nachash" share "hadag". Used only where the title must also be the same, never alone
 * to give a song its writers.
 */
fun looseArtistsMatch(a: String, b: String): Boolean {
    val x = normalizeName(forMatch(a)).split(" ").filter { it.length > 1 && it != "the" }.toSet()
    val y = normalizeName(forMatch(b)).split(" ").filter { it.length > 1 && it != "the" }.toSet()
    if (x.isEmpty() || y.isEmpty()) return false
    return (x intersect y).isNotEmpty()
}

/** Same title after removing decorations (exactly, not just similar). */
fun sameTitle(a: String, b: String): Boolean = titleForms(a).any { it in titleForms(b) }

private fun sameName(p: String, q: String): Boolean {
    if (p.isEmpty() || q.isEmpty()) return false
    if (p == q) return true
    val wp = p.split(' '); val wq = q.split(' ')
    if (wp.size >= 2 && wp.size == wq.size && wp.last() == wq.last() && wp.last().length >= 3) {
        return wp.dropLast(1).zip(wq.dropLast(1)).all { (u, v) -> u == v || (minOf(u.length, v.length) >= 4 && HebrewMatch.distance(u, v) <= 1) }
    }
    return false
}

/**
 * Consonant "skeleton" for comparing a Hebrew name with its Latin spelling
 * ("ילדונת" and "Yaldonet" → "ldnt"; "עוזי פוקס" and "Uzi Fox" → "zpks").
 * Vowels and vowel-like letters are dropped on both sides.
 */
private const val TSADI = '\uE000'

fun consonantSkeleton(s: String): String {
    val words = normalizeTitle(s).split(' ').filter { it.isNotEmpty() }
    val n = words.joinToString("")
    val out = StringBuilder()
    if (hasHebrew(n)) {
        for (ch in n) out.append(
            when (ch) {
                'ב' -> "b"; 'ג' -> "g"; 'ד' -> "d"; 'ז' -> "z"; 'ח' -> "k"; 'ט' -> "t"
                'כ', 'ך', 'ק' -> "k"; 'ל' -> "l"; 'מ', 'ם' -> "m"; 'נ', 'ן' -> "n"; 'ס', 'ש' -> "s"
                'פ', 'ף' -> "p"; 'צ', 'ץ' -> "c"; 'ר' -> "r"; 'ת' -> "t"
                else -> "" // א ה ו י ע, digits, punctuation
            },
        )
    } else {
        // Two-letter sounds are read within each word ("Ahavat Shalom" is ת + ש, not צ).
        // "tz"/"ts" (but not "tsh") is the Hebrew צ, marked with a private character so it
        // isn't confused with a hard "c" (→ k).
        val t = words.joinToString("") { w ->
            var x = w.replace(TZ, TSADI.toString())
            listOf("ch" to "k", "kh" to "k", "sh" to "s", "ph" to "p", "ck" to "k").forEach { (a, b) -> x = x.replace(a, b) }
            x
        }
        for (ch in t) out.append(
            when (ch) {
                'f', 'p' -> "p"; 'v', 'b' -> "b"; 'c', 'k', 'q' -> "k"; 'x' -> "ks"; 'j' -> "g"; TSADI -> "c"
                'a', 'e', 'i', 'o', 'u', 'y', 'h', 'w' -> ""
                else -> if (ch in 'a'..'z') ch.toString() else ""
            },
        )
    }
    // Doubled letters count once (e.g. "Yaldonnet").
    return out.toString().replace(DOUBLED, "$1")
}

/**
 * The same artist written in Hebrew and in English letters ("שלום חנוך" / "Shalom Hanoch"):
 * the consonants must nearly agree, so a different artist (e.g. a cover) isn't accepted.
 */
fun crossScriptArtistMatch(a: String, b: String): Boolean {
    if (hasHebrew(a) == hasHebrew(b)) return false
    val x = consonantSkeleton(a); val y = consonantSkeleton(b)
    if (x.length < 2 || y.length < 2) return false
    return HebrewMatch.distance(x, y) <= maxOf(1, minOf(x.length, y.length) / 4)
}

private fun crossScriptMatch(a: String, b: String): Boolean {
    if (hasHebrew(a) == hasHebrew(b)) return false
    val x = consonantSkeleton(a); val y = consonantSkeleton(b)
    if (x.length < 2 || y.length < 2) return false
    if (x == y) return true
    // Allow one differing letter for longer names (spelling variants).
    if (x.length >= 4 && x.length == y.length) return x.zip(y).count { it.first != it.second } <= 1
    return false
}

/**
 * True when two song records are the same song, even if one is in Hebrew and the other in
 * English (e.g. the station's "ילדונת" and Shazam's "Yaldonet" by Uzi Fox).
 */
fun sameSong(a: SongInfo, b: SongInfo): Boolean {
    if (a.key == b.key) return true
    val artistsA = listOfNotNull(a.artist, a.artistHe, a.artistEn).distinct()
    val artistsB = listOfNotNull(b.artist, b.artistHe, b.artistEn).distinct()
    val titlesA = listOfNotNull(a.title, a.titleHe, a.titleEn).distinct()
    val titlesB = listOfNotNull(b.title, b.titleHe, b.titleEn).distinct()
    val artist = artistsA.any { x -> artistsB.any { y -> artistsMatch(x, y) || crossScriptMatch(x, y) } }
    // A looser artist match is enough when the titles are exactly the same.
    if (!artist) {
        val loose = artistsA.any { x -> artistsB.any { y -> looseArtistsMatch(x, y) } }
        return loose && titlesA.any { x -> titlesB.any { y -> sameTitle(x, y) } }
    }
    return titlesA.any { x -> titlesB.any { y -> titlesMatch(x, y) || crossScriptMatch(x, y) } }
}

/**
 * Shazam writes many Hebrew songs as "Lola (לולה)". Returns (Hebrew, English) names.
 * Decorations such as "(Remastered)" or "(Live)" are dropped, never treated as a translation.
 */
private val BILINGUAL_DECO = Regex(
    "\\s*[(\\[][^)\\]]*(remaster|live|version|edit|mix|acoustic|radio|mono|stereo|demo|bonus|instrumental|unplugged|" +
        "feat|ft\\.|featuring|with |prod|sped up|slowed|extended|explicit|clean|intro|outro|interlude|reprise|cover|from |" +
        "בהשתתפות|עם |מארח|רמיקס|לייב|גרסה|גרסת|הופעה|אקוסטי|מתוך|פסקול|חי |מחודש)[^)\\]]*[)\\]]",
    RegexOption.IGNORE_CASE,
)
private val DIGITS_BRACKET = Regex("\\s*[(\\[]\\s*[\\d\\s'\"]+[)\\]]")

private val VERSION_DECO = Regex("\\s*[(\\[][^)\\]]*(remaster|live|version|edit|mix|acoustic|radio|mono|stereo|demo|bonus|instrumental|unplugged)[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE)

fun splitBilingualTitle(title: String): Pair<String?, String?> {
    // Version notes are dropped from the name; guest and other notes only don't count as a translation.
    val shown = title.replace(VERSION_DECO, "").trim().ifEmpty { title }
    val clean = shown.replace(BILINGUAL_DECO, "").replace(DIGITS_BRACKET, "").trim().ifEmpty { shown }
    val m = Regex("^(.+?)\\s*\\(([^()]+)\\)\\s*$").find(clean)?.groupValues
    if (m != null && hasHebrew(m[1]) != hasHebrew(m[2]) && m[1].count { it.isLetter() } >= 2 && m[2].count { it.isLetter() } >= 2) {
        return if (hasHebrew(m[1])) m[1].trim() to m[2].trim() else m[2].trim() to m[1].trim()
    }
    return if (hasHebrew(clean)) shown to null else null to shown
}

/** Finds the Hebrew title that a transliterated title stands for ("Mealay Dmama" → "מעלי דממה"). Pure, unit-tested. */
object HebrewMatch {
    fun best(latinTitle: String, candidates: List<String>): String? {
        val target = consonantSkeleton(latinTitle)
        if (target.length < 3) return null // too short to tell apart (e.g. "Heaven" vs הבן)
        // A Latin "v" may stand for ו (which the Hebrew side drops): try with and without it.
        // Latin "h" is often ח (which counts as k on the Hebrew side), and "ch" can be צ׳.
        val targets = setOf(
            target, consonantSkeleton(latinTitle.replace(Regex("[vV]"), "")),
            consonantSkeleton(latinTitle.replace(Regex("(?<![csCS])[hH]"), "k")),
            consonantSkeleton(latinTitle.replace(Regex("[cC][hH]"), "tz")),
        ).filter { it.length >= 3 }.toSet()
        val hebrew = candidates.filter { hasHebrew(it) }.map { it.trim() }.distinctBy { normalizeTitle(it) }
        // Exactly one title must fit; two different candidates means we can't tell which it is.
        val exact = hebrew.filter { consonantSkeleton(it) in targets }
        if (exact.size == 1) return exact.first()
        if (exact.size > 1) return null
        if (target.length >= 4) {
            val near = hebrew.filter { c -> val s = consonantSkeleton(c); s.length >= 4 && targets.any { editDistance(s, it) <= 1 } }
            if (near.size == 1) return near.first()
        }
        return null
    }

    fun distance(a: String, b: String): Int = editDistance(a, b)

    private fun editDistance(a: String, b: String): Int {
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
        }
        return d[a.length][b.length]
    }
}


// ---------------------------------------------------------------- text clean-up

private val BIDI_AND_ZW = Regex("[\u200B-\u200F\u202A-\u202E\u2066-\u2069\uFEFF]")
private val NUM_ENTITY = Regex("&#(x[0-9a-fA-F]{1,6}|\\d{1,7});")
private val NAMED_ENTITY = mapOf("&amp;" to "&", "&quot;" to "\"", "&apos;" to "'", "&#39;" to "'", "&lt;" to "<", "&gt;" to ">", "&nbsp;" to " ")

/** Text as it arrives from a station or a website, tidied: entities, direction marks, zero-width characters, spaces. */
fun cleanText(s: String): String {
    var t = s
    if (t.contains('&')) {
        NAMED_ENTITY.forEach { (k, v) -> t = t.replace(k, v, ignoreCase = true) }
        t = NUM_ENTITY.replace(t) { m ->
            val v = m.groupValues[1]
            val cp = if (v.startsWith("x")) v.drop(1).toIntOrNull(16) else v.toIntOrNull()
            if (cp != null && cp in 32..0x10FFFF) String(Character.toChars(cp)) else m.value
        }
    }
    t = t.replace(BIDI_AND_ZW, "")
    t = java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFC)
    return t.replace(SPACES, " ").trim()
}

/**
 * Hebrew that a station's server sent in the old Windows encoding but was read as Latin
 * ("òåîø àãí" → "עומר אדם"), or UTF-8 read twice ("×¢×•×ž×¨" → "עומר"). Returns the text unchanged
 * when it doesn't look like either.
 */
fun repairMojibake(s: String): String {
    if (s.isEmpty() || s.any { it.code > 0xFF && it != '\u2019' && it != '\u2013' }) return s
    val letters = s.count { it.isLetter() }
    if (letters == 0) return s
    val high = s.count { it.code in 0xC0..0xFF }
    // UTF-8 read as Latin/Windows-1252: Hebrew UTF-8 starts with 0xD7.
    if (s.contains('\u00D7') && s.count { it == '\u00D7' } * 3 >= letters) {
        runCatching {
            val bytes = s.toByteArray(charset("windows-1252"))
            val fixed = String(bytes, Charsets.UTF_8)
            if (!fixed.contains('\uFFFD') && hasHebrew(fixed)) return fixed
        }
    }
    if (high * 2 >= letters) {
        runCatching {
            val fixed = String(s.toByteArray(Charsets.ISO_8859_1), charset("windows-1255"))
            val he = fixed.count { it in 'א'..'ת' }
            if (he * 2 >= fixed.count { it.isLetter() }) return fixed
        }
    }
    return s
}

private val HEBREW_RUN = Regex("[\u05D0-\u05EA]{12,}")

/** A Hebrew name whose spaces were lost (a store listing like "לאזכרתיכמהיופיישבי"). */
fun spacelessHebrew(s: String?): Boolean = s != null && HEBREW_RUN.containsMatchIn(s)

/**
 * The spaced form of [damaged], taken from [known] names that have the same letters
 * ("לאזכרתיכמהיופיישבי" + "לא זכרתי כמה יופי יש בי"), or null if none matches.
 */
fun respace(damaged: String, known: List<String?>): String? {
    val letters = { x: String -> x.filter { it.isLetterOrDigit() } }
    val target = letters(damaged)
    return known.filterNotNull().map { it.trim() }.firstOrNull { it.contains(' ') && !spacelessHebrew(it) && letters(it) == target }
}
