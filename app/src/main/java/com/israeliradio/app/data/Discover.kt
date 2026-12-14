package com.israeliradio.app.data

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.log10

/** A genre tile: one name for several directory tags that mean the same thing. */
data class Genre(
    val id: String,
    val en: String,
    val he: String,
    val tags: List<String>,
    val emoji: String,
    val from: Long,
    val to: Long,
) {
    fun label(hebrew: Boolean) = if (hebrew) he else en
}

/**
 * Curated genres. The directory's raw tags mix countries ("usa"), regions and genres;
 * these are real genres only, each merging its common spellings.
 */
val GENRES = listOf(
    Genre("israeli", "Israeli", "ישראלי", emptyList(), "🇮🇱", 0xFF1565C0, 0xFF42A5F5),
    Genre("pop", "Pop", "פופ", listOf("pop"), "🎤", 0xFFD500F9, 0xFF7C4DFF),
    Genre("hits", "Hits & Top 40", "להיטים", listOf("hits", "top 40", "top40"), "🔥", 0xFFFF6D00, 0xFFFF3D00),
    Genre("news", "News", "חדשות", listOf("news"), "📰", 0xFF00897B, 0xFF004D40),
    Genre("talk", "Talk", "שיחות", listOf("talk"), "🎙️", 0xFF5C6BC0, 0xFF283593),
    Genre("rock", "Rock", "רוק", listOf("rock", "classic rock"), "🎸", 0xFFC62828, 0xFF6A1B9A),
    Genre("oldies", "Oldies", "נוסטלגיה", listOf("oldies", "60s", "70s"), "📻", 0xFF8D6E63, 0xFF4E342E),
    Genre("80s", "80s", "שנות ה־80", listOf("80s"), "📼", 0xFFEC407A, 0xFF7B1FA2),
    Genre("90s", "90s", "שנות ה־90", listOf("90s"), "💿", 0xFF26C6DA, 0xFF1565C0),
    Genre("dance", "Dance & Electronic", "דאנס ואלקטרונית", listOf("dance", "electronic", "house", "edm"), "🪩", 0xFF7C4DFF, 0xFF304FFE),
    Genre("jazz", "Jazz", "ג׳אז", listOf("jazz", "smooth jazz"), "🎷", 0xFFFFA000, 0xFFE65100),
    Genre("classical", "Classical", "קלאסית", listOf("classical"), "🎻", 0xFF6D4C41, 0xFF3E2723),
    Genre("chill", "Chill & Lounge", "רגוע", listOf("chillout", "lounge", "chill", "ambient"), "🌙", 0xFF26A69A, 0xFF00695C),
    Genre("mizrahi", "Mizrahi", "מזרחית", listOf("mizrahi", "oriental", "מזרחית", "מזרחי"), "🪘", 0xFFFFB300, 0xFFD84315),
    Genre("jewish", "Jewish", "יהודית", listOf("jewish", "judaism", "torah", "chassidic"), "✡️", 0xFF1E88E5, 0xFF0D47A1),
    Genre("country", "Country", "קאנטרי", listOf("country"), "🤠", 0xFFA1887F, 0xFF795548),
    Genre("hiphop", "Hip hop & R&B", "היפ הופ ו־R&B", listOf("hip hop", "hiphop", "rap", "rnb", "r&b"), "🎧", 0xFF455A64, 0xFF212121),
    Genre("soul", "Soul & Funk", "סול ופאנק", listOf("soul", "funk", "motown"), "🕺", 0xFFAB47BC, 0xFF4A148C),
    Genre("sports", "Sports", "ספורט", listOf("sports", "sport"), "⚽", 0xFF43A047, 0xFF1B5E20),
    Genre("kids", "Kids", "ילדים", listOf("kids", "children"), "🧸", 0xFFFFCA28, 0xFFFF8F00),
    Genre("reggae", "Reggae", "רגאיי", listOf("reggae"), "🌴", 0xFF66BB6A, 0xFFF9A825),
    Genre("latin", "Latin", "לטינית", listOf("latin"), "💃", 0xFFEF5350, 0xFFFF7043),
    Genre("metal", "Metal", "מטאל", listOf("metal", "heavy metal"), "🤘", 0xFF424242, 0xFF000000),
    Genre("blues", "Blues", "בלוז", listOf("blues"), "🎺", 0xFF1976D2, 0xFF283593),
    Genre("folk", "Folk", "פולק", listOf("folk"), "🪕", 0xFF9CCC65, 0xFF558B2F),
    Genre("world", "World", "מוזיקת עולם", listOf("world music", "world"), "🌍", 0xFF29B6F6, 0xFF00838F),
    Genre("comedy", "Comedy", "קומדיה", listOf("comedy"), "😄", 0xFFFFEE58, 0xFFFFA726),
)

/** A hand-picked set of strong stations (shown as cards on Home). */
data class StationCollection(
    val id: String,
    val en: String,
    val he: String,
    val emoji: String,
    val tags: List<String> = emptyList(),
    /** Prefer stations in these languages (empty = any). */
    val languages: List<String> = emptyList(),
    val from: Long = 0xFFFF8F00,
    val to: Long = 0xFF6D4C41,
) {
    fun label(hebrew: Boolean) = if (hebrew) he else en
}

val COLLECTIONS = listOf(
    StationCollection("israeli_hits", "Israeli Hits", "להיטים ישראליים", "🇮🇱", from = 0xFF1E88E5, to = 0xFF3949AB),
    StationCollection("top40", "Top 40 Hits", "טופ 40", "🎵", listOf("top 40", "hits"), listOf("english"), 0xFFFF8F00, 0xFFD84315),
    StationCollection("classic_rock", "Classic Rock", "רוק קלאסי", "🎸", listOf("classic rock"), from = 0xFFE53935, to = 0xFF6D4C41),
    StationCollection("jazz", "Jazz Essentials", "ג׳אז", "🎷", listOf("smooth jazz", "jazz"), from = 0xFFFFB300, to = 0xFF8D6E63),
    StationCollection("mizrahi", "Mizrahi", "מזרחית", "🪘", from = 0xFFFFA000, to = 0xFFC62828),
    StationCollection("eighties", "80s Hits", "להיטי האייטיז", "📼", listOf("80s"), listOf("english"), 0xFFEC407A, 0xFF6A1B9A),
    StationCollection("chill", "Chill & Lounge", "צ׳יל ולאונג׳", "🌙", listOf("chillout", "lounge"), from = 0xFF26A69A, to = 0xFF37474F),
    StationCollection("news_en", "News in English", "חדשות באנגלית", "🗞️", listOf("news"), listOf("english"), 0xFF00897B, 0xFF263238),
    StationCollection("jewish", "Jewish & Torah", "יהדות ותורה", "✡️", listOf("jewish", "judaism", "torah"), from = 0xFF1E88E5, to = 0xFF283593),
    StationCollection("classical", "Classical", "קלאסית", "🎻", listOf("classical"), from = 0xFF8D6E63, to = 0xFF3E2723),
    StationCollection("dance", "Dance Party", "מסיבת דאנס", "🪩", listOf("dance", "edm"), from = 0xFF7C4DFF, to = 0xFF1A237E),
)

/** Stations picked for the time of day. */
data class TimePick(val en: String, val he: String, val emoji: String, val stations: List<Station>) {
    fun label(hebrew: Boolean) = if (hebrew) he else en
}

/**
 * Home screen and Browse suggestions: trending, "for you", collections, time of day, genres
 * and languages. Everything is filtered for quality (no holiday-only stations, no very
 * low bitrates) because the raw directory rankings are noisy.
 */
class Discover(
    private val catalog: StationCatalog,
    private val browser: RadioBrowserClient,
    private val directory: StationDirectory,
    private val registry: StationRegistry,
    /** Country outlines for checking map positions (null if they couldn't be read). */
    private val countryShapes: () -> CountryShapes? = { null },
) {
    private data class Cached(val at: Long, val value: Any)
    private val cache = ConcurrentHashMap<String, Cached>()

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> cached(key: String, ttlMs: Long = 30 * 60_000L, keep: (T) -> Boolean = { true }, load: suspend () -> T): T {
        cache[key]?.let { if (System.currentTimeMillis() - it.at < ttlMs) return it.value as T }
        val v = load()
        // An empty result is usually a network hiccup: don't keep it, so the next visit (or Retry) asks again.
        val empty = (v is Collection<*> && v.isEmpty()) || (v is Map<*, *> && v.isEmpty()) || (v is TimePick && v.stations.isEmpty())
        if (!empty && keep(v)) cache[key] = Cached(System.currentTimeMillis(), v)
        return v
    }

    private fun keep(list: List<Station>) = list.also { registry.rememberAll(it) }

    private suspend fun byTag(tag: String, order: String = "clickcount", limit: Int = 80, language: String? = null): List<Station> =
        cached("tag:$tag:$order:$limit:${language ?: ""}") {
            runCatching {
                browser.stations(
                    mapOf("tag" to tag, "tagExact" to "true", "order" to order, "reverse" to "true", "language" to language, "languageExact" to language?.let { "true" }),
                    limit,
                )
            }.getOrElse { emptyList() }
        }

    // ---------------------------------------------------------------- genres

    /** Station count per genre (the largest of its tags; summing would count stations twice). */
    suspend fun genreCounts(): Map<String, Int> = cached("genreCounts", 6 * 3600_000L) {
        // A failure here shows no counts (and is retried next time) rather than zeros for hours.
        val tags = browser.tags(500).associate { it.name.lowercase() to it.stationCount }
        val il = runCatching { directory.countries() }.getOrElse { emptyList() }.firstOrNull { it.code == "IL" }?.stationCount
        GENRES.associate { g ->
            g.id to if (g.id == "israeli") (il ?: 0) + catalog.stations.size else g.tags.maxOfOrNull { tags[it] ?: 0 } ?: 0
        }
    }

    suspend fun genre(g: Genre): List<Station> = coroutineScope {
        if (g.id == "israeli") return@coroutineScope directory.israel()
        val lists = g.tags.take(4).map { t -> async { byTag(t, limit = 100) } }.awaitAll()
        val remote = lists.flatten().distinctBy { it.id }.sortedByDescending { it.clicks }
        val local = catalog.stations.filter { st -> st.tags.any { it in g.tags } || (g.id == "jewish" && "religious" in st.tags) }
        val israeli = if (g.id == "mizrahi") israeliMatching(Regex("(?i)mizra|מזרח|oriental|mediterr|ים תיכונ")) else emptyList()
        keep(directory.mergeLists(directory.mergeLists(local, israeli), remote).filter { good(it) })
    }

    private suspend fun israeliMatching(re: Regex): List<Station> =
        runCatching { directory.israel() }.getOrElse { emptyList() }
            .filter { st -> re.containsMatchIn(st.name) || st.nameHe?.let { re.containsMatchIn(it) } == true || st.tags.any { re.containsMatchIn(it) } }

    // ------------------------------------------------------------- languages

    suspend fun languages(): List<Language> = cached("languages", 6 * 3600_000L) {
        val all = runCatching { browser.languages(400) }.getOrElse { emptyList() }
        // Hebrew first, then the big ones; drop near-duplicates like "american english".
        val (he, rest) = all.partition { it.name.equals("hebrew", true) }
        (he.ifEmpty { listOf(Language("hebrew", "he", 0)) } + rest.filter { it.iso != null && it.stationCount >= 10 })
            .distinctBy { it.iso ?: it.name }
    }

    suspend fun language(name: String): List<Station> = cached("lang:$name", keep = { l -> l.any { !it.builtIn } }) {
        val remote = runCatching { browser.byLanguage(name, 150) }.getOrElse { emptyList() }
        val local = if (name.equals("hebrew", true)) catalog.stations.filter { it.id != "kan_reka" } else emptyList()
        keep(directory.mergeLists(local, remote).filter { good(it) })
    }

    // ------------------------------------------------------------- home rows

    /** What many people are playing right now, in languages you're likely to understand first. */
    suspend fun trending(langs: Set<String> = setOf("english", "hebrew")): List<Station> = cached("trending:${langs.sorted()}", 20 * 60_000L) {
        val top = runCatching { browser.topClick(200) }.getOrElse { emptyList() }.filter { good(it) && it.votes >= 100 }
        val (mine, other) = top.partition { speaks(it, langs) }
        val ranked = mine.sortedByDescending { it.clicks } + other.sortedByDescending { it.clicks }.take(6)
        keep(dedupeNames(directory.mergeLists(emptyList(), ranked)).filterNot { builtInIndex.matches(it) }.take(20))
    }

    /** Stations similar to your favorites (shared genres and languages), excluding ones you already have. */
    suspend fun forYou(favorites: List<Station>, recents: List<Station>): List<Station> = coroutineScope {
        val have = (favorites + recents)
        val haveIds = have.map { it.id }.toSet()
        val generic = setOf("music", "talk", "variety", "radio", "fm", "public radio", "traffic", "multilingual", "immigrants", "culture")
        val tagWeight = HashMap<String, Int>()
        favorites.forEach { st -> st.tags.map { it.lowercase() }.filter { it !in generic }.forEach { tagWeight[it] = (tagWeight[it] ?: 0) + 1 } }
        val topTags = tagWeight.entries.sortedByDescending { it.value }.take(3).map { it.key }
        val langs = favoriteLanguages(favorites)
        val hebrewFan = "hebrew" in langs
        val jobs = buildList {
            if (hebrewFan) add(async { runCatching { language("hebrew") }.getOrElse { emptyList() } })
            topTags.forEach { t -> add(async { byTag(t, order = "votes", limit = 50) }) }
            if (topTags.isEmpty()) add(async { byTag("hits", order = "votes", limit = 50) })
        }
        val favCountries = favorites.mapNotNull { it.countryCode ?: if (it.builtIn) "IL" else null }.toSet()
        // Only stations you'd understand: in your languages, or from your favorites' countries.
        val haveIndex = StationIndex(have)
        val pool = jobs.awaitAll().flatten().distinctBy { it.id }
            .filter { it.id !in haveIds && good(it) && !haveIndex.matches(it) && (speaks(it, langs) || it.countryCode in favCountries) }
        fun score(st: Station): Double {
            val overlap = st.tags.count { it.lowercase() in tagWeight }
            val place = when (st.countryCode) { in favCountries -> 2.0; "US", "GB", "CA", "AU", "IE" -> 1.0; else -> 0.0 }
            return overlap * 1.5 + (if (speaks(st, langs)) 3.0 else 0.0) + place +
                (if (st.logo != null) 0.5 else 0.0) + log10(st.votes + 1.0) * 0.6 + log10(st.clicks + 1.0) * 0.4
        }
        val ranked = dedupeNames(directory.mergeLists(emptyList(), pool.sortedByDescending { score(it) }))
        // Variety: at most 8 from any one country.
        val perCountry = HashMap<String, Int>()
        keep(ranked.filter { st -> val k = st.countryCode ?: "?"; (perCountry.merge(k, 1, Int::plus) ?: 0) <= 8 }.take(20))
    }

    /** Morning news, afternoon hits, evening classics, late-night chill. */
    suspend fun timeOfDay(hour: Int, langs: Set<String> = setOf("english", "hebrew")): TimePick {
        val (en, he, emoji, tags) = when (hour) {
            in 5..10 -> Quad("Good morning: news & talk", "בוקר טוב: חדשות ושיחות", "☀️", listOf("news", "talk"))
            in 11..15 -> Quad("Afternoon hits", "להיטים של צהריים", "🌤️", listOf("top 40", "hits"))
            in 16..20 -> Quad("Evening classics", "קלאסיקות לערב", "🌆", listOf("classic rock", "oldies", "80s"))
            else -> Quad("Late-night chill", "צ׳יל של לילה", "🌙", listOf("chillout", "smooth jazz", "lounge"))
        }
        val list = cached("tod:$en:${langs.sorted()}", keep = { l -> l.any { !it.builtIn } }) {
            coroutineScope {
                val remote = tags.map { t -> async { byTag(t, order = "votes", limit = 40) } }.awaitAll().flatten()
                    .distinctBy { it.id }.filter { good(it) }
                val local = if (tags.first() == "news") catalog.stations.filter { "news" in it.tags } else emptyList()
                val (mine, other) = remote.partition { speaks(it, langs) }
                keep(dedupeNames(directory.mergeLists(local, mine.sortedByDescending { it.votes } + other.sortedByDescending { it.votes }.take(4))).take(20))
            }
        }
        return TimePick(en, he, emoji, list)
    }

    suspend fun collection(c: StationCollection): List<Station> = cached("col:${c.id}", keep = { l -> l.any { !it.builtIn } }) {
        coroutineScope {
            val list = when (c.id) {
                "israeli_hits" -> {
                    val il = runCatching { directory.israel() }.getOrElse { emptyList() }
                    il.filter { st -> st.builtIn && st.tags.any { it in setOf("pop", "hits") } || st.tags.any { it.lowercase() in setOf("pop", "hits", "top 40", "israeli pop") } }
                }
                "mizrahi" -> directory.mergeLists(israeliMatching(Regex("(?i)mizra|מזרח|oriental|mediterr|ים תיכונ")), byTag("mizrahi"))
                "jewish" -> directory.mergeLists(catalog.stations.filter { "jewish" in it.tags }, c.tags.map { t -> async { byTag(t, order = "votes", limit = 40) } }.awaitAll().flatten().distinctBy { it.id })
                else -> {
                    val lang = c.languages.firstOrNull()
                    c.tags.map { t -> async { byTag(t, order = "votes", limit = 50, language = lang) } }.awaitAll().flatten()
                        .distinctBy { it.id }.sortedByDescending { it.votes }
                }
            }
            val langs = setOf("english", "hebrew")
            val builtIns = builtInIndex
            val (mine, other) = list.filter { good(it) && (it.builtIn || !builtIns.matches(it)) }
                .partition { speaks(it, langs) || it.builtIn || it.countryCode == "IL" }
            keep(dedupeNames(directory.mergeLists(emptyList(), mine + other)).take(40))
        }
    }

    // ------------------------------------------------------------------ map

    /** Stations that list their location (the most played 3,000), plus the built-in Israeli ones. */
    suspend fun geoStations(): List<Station> = cached("geo", 6 * 3600_000L) {
        // A failure here shows the map's Retry button rather than a map with only the built-in stations.
        val remote = browser.stations(mapOf("has_geo_info" to "true", "order" to "clickcount", "reverse" to "true"), 3000)
        // Thousands of stations: sorted out in the background, never on the screen's thread.
        withContext(Dispatchers.Default) {
            val t0 = System.currentTimeMillis()
            val builtIns = builtInIndex
            val shapes = countryShapes()
            val fixes = HashMap<CountryShapes.Fix, Int>()
            val kept = remote.filter { good(it) && it.lat != null && it.lon != null && !(it.lat == 0.0 && it.lon == 0.0) && !builtIns.matches(it) }
                .map { st ->
                    // Positions are typed in by whoever listed the station; put the wrong ones right.
                    val (la, lo, fix) = shapes?.place(st.countryCode, st.lat!!, st.lon!!, st.id) ?: return@map st
                    fixes[fix] = (fixes[fix] ?: 0) + 1
                    if (fix == CountryShapes.Fix.OK || fix == CountryShapes.Fix.UNKNOWN_COUNTRY) st else st.copy(lat = la, lon = lo)
                }
            if (fixes.isNotEmpty()) com.israeliradio.app.Diag.log("map", "station positions: $fixes")
            val local = catalog.stations.mapNotNull { st -> PLACES[st.id]?.let { (la, lo) -> st.copy(lat = la, lon = lo) } }
            keep(directory.mergeLists(local, kept)).also {
                com.israeliradio.app.Diag.log("map", "stations prepared: ${it.size} of ${remote.size} in ${System.currentTimeMillis() - t0} ms")
            }
        }
    }

    /** The built-in stations' names and links, prepared once for fast "is this a copy?" checks. */
    private class StationIndex(list: List<Station>) {
        private val ids = list.map { it.id }.toSet()
        private val keys = list.flatMap { o -> o.searchKeys().map { it.replace(" ", "") } }.toHashSet()
        private val urls = list.flatMap { o -> o.streams.map { it.substringBefore('?').lowercase() } }.toHashSet()
        fun matches(st: Station): Boolean {
            if (st.id in ids) return false
            if (st.searchKeys().any { it.replace(" ", "") in keys }) return true
            val url = st.streams.firstOrNull()?.substringBefore('?')?.lowercase() ?: return false
            return url in urls
        }
    }

    private val builtInIndex by lazy { StationIndex(catalog.stations) }

    // ---------------------------------------------------------------- helpers

    private data class Quad(val a: String, val b: String, val c: String, val d: List<String>)

    private fun favoriteLanguages(favorites: List<Station>): Set<String> = buildSet {
        add("english")
        favorites.forEach { st ->
            if (st.builtIn || st.countryCode == "IL") add("hebrew")
            st.language?.split(',')?.forEach { add(it.trim().lowercase()) }
        }
    }

    /** True if the station's main language (the first one it lists) is one of [langs]. */
    private fun speaks(st: Station, langs: Set<String>): Boolean {
        val main = st.language?.split(',')?.firstOrNull()?.trim()?.lowercase()
            ?: return st.countryCode in setOf("US", "GB", "IL", "CA", "AU", "IE")
        return langs.any { main.contains(it) }
    }

    /** Drops near-copies such as "Classic Vinyl HD" and "Classic Vinyl HD Opus". */
    private fun dedupeNames(list: List<Station>): List<Station> = list.distinctBy { st ->
        Station.normalize(st.name).split(' ')
            .filterNot { it in NOISE || BITRATE_WORD.matches(it) }
            .joinToString(" ").ifBlank { st.id }
    }

    companion object {
        /** Where the built-in stations broadcast from (roughly), for the map. */
        private val PLACES = mapOf(
            "galgalatz" to (32.0540 to 34.7520), "galatz" to (32.0560 to 34.7550),
            "kan_bet" to (31.7800 to 35.2000), "kan_gimel" to (31.7830 to 35.2050), "kan_88" to (31.7760 to 35.2080),
            "kan_tarbut" to (31.7740 to 35.1990), "kan_moreshet" to (31.7860 to 35.2120), "kan_reka" to (31.7710 to 35.2030),
            "fm103" to (32.0800 to 34.7800), "fm102" to (32.0700 to 34.7900), "eco99" to (32.0900 to 34.8000), "fm100" to (32.1000 to 34.8200),
        )
        private val BITRATE_WORD = Regex("^\\d+k?$")
        private val NOISE = setOf("hd", "opus", "aac", "mp3", "ogg", "flac", "hq", "lq", "low", "high", "stream", "mobile", "kbps")
        private val SEASONAL = Regex("(?i)christmas|xmas|x-mas|navidad|natal|weihnacht|noël|noel|advent|carol|holiday|halloween|valentine")

        /** Drops holiday-only stations, very low bitrates and placeholder names. */
        fun good(st: Station): Boolean {
            if (SEASONAL.containsMatchIn(st.name) || st.tags.any { SEASONAL.containsMatchIn(it) }) return false
            if (st.bitrate in 1..47) return false
            val n = st.name.trim()
            return n.length >= 2 && !n.startsWith("#") && !n.equals("test", true)
        }
    }
}
