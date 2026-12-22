package com.israeliradio.app.data

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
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
    private val picks: Picks = Picks(PicksFile(), catalog),
    private val store: ListStore? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val tuneIn: TuneInClient? = null,
) {
    // ---------------------------------------------------- lists that open at once

    private val saved = ConcurrentHashMap<String, ListStore.Saved>()
    private val loading = ConcurrentHashMap<String, Deferred<List<Station>>>()

    private fun refresh(key: String, load: suspend () -> List<Station>): Deferred<List<Station>> = loading.computeIfAbsent(key) {
        scope.async {
            try {
                val list = load()
                if (list.isNotEmpty()) {
                    saved[key] = ListStore.Saved(System.currentTimeMillis(), list)
                    store?.write(key, list)
                }
                list
            } finally { loading.remove(key) }
        }
    }

    /**
     * A list as fast as possible: a recent copy from the phone straight away (a newer one is then
     * fetched for next time); an old copy only when the directory hasn't answered within 2.5 seconds.
     */
    private suspend fun quick(key: String, freshMs: Long, load: suspend () -> List<Station>): List<Station> {
        val old = saved[key] ?: store?.read(key)?.also { saved[key] = it; registry.rememberAll(it.stations) }
        val age = old?.let { System.currentTimeMillis() - it.at } ?: Long.MAX_VALUE
        if (old != null && age < freshMs) return old.stations
        val job = refresh(key, load)
        if (old == null) return job.await()
        if (age < STALE_MS) return old.stations
        return withTimeoutOrNull(2_500) { runCatching { job.await() }.getOrNull() }?.takeIf { it.isNotEmpty() } ?: old.stations
    }

    /** Once per start: newer links and play counts for the hand-picked stations. */
    private val picksRefreshed = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Loads the Home rows before they are scrolled to. */
    suspend fun preload(hour: Int, favorites: List<Station>, recents: List<Station>): List<List<Station>> = coroutineScope {
        registry.rememberAll(picks.stations)
        if (picksRefreshed.compareAndSet(false, true)) scope.launch {
            runCatching { picks.update(browser.byUuids(picks.stations.map { it.id }.filter { it.startsWith(RadioBrowserClient.PREFIX) }.map { it.removePrefix(RadioBrowserClient.PREFIX) })) }
                .onFailure { picksRefreshed.set(false) }
        }
        listOf(
            async { runCatching { timeOfDay(hour).stations }.getOrElse { emptyList() } },
            async { runCatching { trending() }.getOrElse { emptyList() } },
            async { runCatching { forYou(favorites, recents) }.getOrElse { emptyList() } },
        ).awaitAll()
    }

    // ------------------------------------------------------------ country pages

    private val pages = ConcurrentHashMap<String, Cached>()

    /** A country's stations in rows: most played, news, hits, more music, religion, from abroad. */
    suspend fun countryPage(code: String): CountryPage {
        val cc = code.uppercase()
        pages[cc]?.let { if (System.currentTimeMillis() - it.at < 30 * 60_000L) return it.value as CountryPage }
        val played = coroutineScope {
            val rb = async { quick("country:$cc", 6 * 3600_000L) { browser.byCountry(cc, 300) } }
            val ti = async { tuneInCountry(cc) }
            rb.await() to ti.await()
        }
        return withContext(Dispatchers.Default) {
            val local = if (cc == "IL") catalog.stations else emptyList()
            val list = if (local.isEmpty()) played.first else played.first.filterNot { builtInIndex.matches(it) }
            val page = CountryPages.build(cc, list, played.second, failing.toSet())
            val out = if (local.isEmpty()) page else israelPage(local, page)
            keep(out.all); out.sections.forEach { keep(it.stations) }
            pages[cc] = Cached(System.currentTimeMillis(), out)
            out
        }
    }

    /** Israel: the built-in stations first in every row, and the station's own collections as rows. */
    private fun israelPage(local: List<Station>, page: CountryPage): CountryPage {
        val byKind = local.groupBy { CountryPages.kindOf(it) ?: CountryPage.Kind.MUSIC }
        val hits = picks.list("israeli_hits")
        val sections = page.sections.map { s ->
            val first = if (s.kind == CountryPage.Kind.HITS) hits else byKind[s.kind].orEmpty()
            s.copy(stations = directory.mergeLists(first, s.stations))
        }
        return CountryPage(local, sections, directory.mergeLists(local, page.all))
    }

    private val tuneInLists = ConcurrentHashMap<String, List<TuneInEntry>>()

    private suspend fun tuneInCountry(cc: String): List<TuneInEntry> {
        tuneInLists[cc]?.let { return it }
        // Only adds genres and a few stations, so the page never waits long for it.
        return (withTimeoutOrNull(5_000) { runCatching { tuneIn?.country(cc) }.getOrNull() }.orEmpty()).also { if (it.isNotEmpty()) tuneInLists[cc] = it }
    }

    /** Stations whose stream didn't answer when a country page was opened (until the app restarts). */
    private val failing: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Leaves stations that don't answer out of [page]. */
    fun withoutFailing(code: String, page: CountryPage, failed: Set<String>): CountryPage {
        if (failed.isEmpty()) return page
        failing += failed
        fun ok(l: List<Station>) = l.filter { it.id !in failed }
        val all = ok(page.all)
        return CountryPage(ok(page.top) + all.filter { a -> page.top.none { it.id == a.id } }.take(page.top.count { it.id in failed }), page.sections.map { it.copy(stations = ok(it.stations)) }.filter { it.stations.isNotEmpty() }, all)
            .also { pages[code.uppercase()] = Cached(System.currentTimeMillis(), it) }
    }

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
        val remote = lists.flatten().distinctBy { it.id }.filter { fits(g.id, it) }.sortedByDescending { it.clicks }
        val local = GENRE_PICKS[g.id]?.let { picks.list(it) } ?: catalog.stations.filter { st -> st.tags.any { it in g.tags } || (g.id == "jewish" && "religious" in st.tags) }
        val israeli = if (g.id == "mizrahi") israeliMatching(MIZRAHI) else emptyList()
        keep(directory.mergeLists(directory.mergeLists(local, israeli), dedupeNames(remote)).filter { it.id !in failing && (it.id in pickIds || good(it)) })
    }

    private val pickIds by lazy { picks.stations.map { it.id }.toSet() }

    /** Tags that mean something else elsewhere: "oriental" is also used for Arabic pop, "torah" by missionary stations. */
    private fun fits(genre: String, st: Station): Boolean = when (genre) {
        "mizrahi" -> st.countryCode == "IL" || st.tags.any { it.contains("mizra", true) || it.contains("מזרח") }
        "jewish" -> !MISSIONARY.containsMatchIn(st.name + " " + st.tags.joinToString(" "))
        else -> true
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
    suspend fun trending(langs: Set<String> = setOf("english", "hebrew")): List<Station> = quick("trending:${langs.sorted()}", 30 * 60_000L) {
        val top = browser.topClick(300).filter { good(it) && it.votes >= 100 && !crowded(it) }
        val (mine, other) = top.partition { speaks(it, langs) }
        val ranked = mine.sortedByDescending { it.clicks } + other.sortedByDescending { it.clicks }.take(6)
        // At most two stations of one network, so one busy network doesn't fill the row.
        val perSite = HashMap<String, Int>()
        keep(
            dedupeNames(directory.mergeLists(emptyList(), ranked)).filterNot { builtInIndex.matches(it) || it.id in failing }
                .filter { st -> val h = site(st); h == null || (perSite.merge(h, 1, Int::plus) ?: 0) <= 2 }.take(24),
        )
    }

    private fun site(st: Station): String? = st.homepage?.substringAfter("://")?.substringBefore('/')?.removePrefix("www.")?.lowercase()?.takeIf { it.contains('.') }

    /** Stations that list every genre there is to turn up everywhere. */
    private fun crowded(st: Station) = st.tags.size >= 12

    /** Stations similar to your favorites (shared genres and languages), excluding ones you already have. */
    suspend fun forYou(favorites: List<Station>, recents: List<Station>): List<Station> {
        val have = StationIndex(favorites + recents)
        val ids = (favorites + recents).map { it.id }.toSet()
        return quick("foryou:" + favorites.map { it.id }.sorted().joinToString(","), 6 * 3600_000L) { similarTo(favorites, recents) }
            .filter { it.id !in ids && !have.matches(it) }
    }

    private suspend fun similarTo(favorites: List<Station>, recents: List<Station>): List<Station> = coroutineScope {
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
            .filter { it.id !in haveIds && good(it) && !crowded(it) && !haveIndex.matches(it) && (speaks(it, langs) || it.countryCode in favCountries) }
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

    /**
     * Morning news, afternoon hits, evening classics, late-night chill: hand-picked stations, so the
     * row is there at once. The first three stay; the others take turns from day to day.
     */
    fun timeOfDay(hour: Int, day: Int = java.time.LocalDate.now().dayOfYear): TimePick {
        val (en, he, emoji, list) = when (hour) {
            in 5..10 -> Slot("Good morning: news & talk", "בוקר טוב: חדשות ושיחות", "☀️", "morning")
            in 11..15 -> Slot("Afternoon hits", "להיטים של צהריים", "🌤️", "afternoon")
            in 16..20 -> Slot("Evening classics", "קלאסיקות לערב", "🌆", "evening")
            else -> Slot("Late-night chill", "צ׳יל של לילה", "🌙", "night")
        }
        val all = picks.list(list).filter { it.id !in failing }
        val rest = all.drop(3)
        val turned = if (rest.isEmpty()) rest else rest.drop(day % rest.size) + rest.take(day % rest.size)
        return TimePick(en, he, emoji, keep(all.take(3) + turned))
    }

    /** The hand-picked stations of a collection, then the most played others that fit it. */
    suspend fun collection(c: StationCollection): List<Station> {
        val chosen = picks.list(c.id).filter { it.id !in failing }
        val more = refreshOrSaved(c)
        // The picks are enough to show; the others are added when they arrive quickly (always, from the second time).
        val others = if (chosen.size < 4) more() else withTimeoutOrNull(1_500) { runCatching { more() }.getOrNull() }.orEmpty()
        return keep(dedupeNames(directory.mergeLists(chosen, others.filter { it.id !in failing })).take(50))
    }

    private fun refreshOrSaved(c: StationCollection): suspend () -> List<Station> = {
        quick("more:${c.id}", 12 * 3600_000L) {
            coroutineScope {
                val list = when (c.id) {
                    "israeli_hits" -> {
                        val il = runCatching { directory.israel() }.getOrElse { emptyList() }
                        il.filter { st -> !st.builtIn && !FOREIGN_CHANNEL.containsMatchIn(st.name) && st.tags.any { it.lowercase() in setOf("pop", "hits", "israeli pop", "israeli music") } }
                    }
                    "mizrahi" -> israeliMatching(MIZRAHI)
                    else -> {
                        val lang = c.languages.firstOrNull()
                        c.tags.map { t -> async { byTag(t, limit = 60, language = lang) } }.awaitAll().flatten()
                            .distinctBy { it.id }.filter { fits(c.id, it) && !crowded(it) && it.votes >= 50 }.sortedByDescending { it.clicks }
                    }
                }
                val langs = setOf("english", "hebrew")
                list.filter { good(it) && !builtInIndex.matches(it) }.filter { c.id == "jewish" || speaks(it, langs) || it.countryCode == "IL" }.take(30)
            }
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
        private val urls = list.flatMap { o -> o.streams.map { StationNames.linkKey(it) } }.toHashSet()
        fun matches(st: Station): Boolean {
            if (st.id in ids) return false
            if (st.searchKeys().any { it.replace(" ", "") in keys }) return true
            val url = st.streams.firstOrNull()?.let { StationNames.linkKey(it) } ?: return false
            return url in urls
        }
    }

    private val builtInIndex by lazy { StationIndex(catalog.stations) }

    // ---------------------------------------------------------------- helpers

    private data class Slot(val en: String, val he: String, val emoji: String, val list: String)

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
        /** Older than this, a saved list is shown only if the directory doesn't answer quickly. */
        private const val STALE_MS = 24 * 3600_000L
        /** Genre tiles that start with a hand-picked list. */
        private val GENRE_PICKS = mapOf("jazz" to "jazz", "classical" to "classical", "chill" to "chill", "80s" to "eighties", "dance" to "dance", "jewish" to "jewish", "mizrahi" to "mizrahi", "hits" to "top40")
        private val MIZRAHI = Regex("(?i)mizra|מזרח|oriental|mediterr|ים תיכונ")
        private val MISSIONARY = Regex("(?i)messian|mesian|yeshua|yahweh|christi|gospel|evangel|jesus")
        /** Israeli networks' channels of foreign music ("100FM - 100% K-pop"). */
        private val FOREIGN_CHANNEL = Regex("(?i)100%|joint ?radio|k-?pop|greek")
        private val BITRATE_WORD = Regex("^\\d+k?$")
        private val NOISE = setOf("hd", "opus", "aac", "mp3", "ogg", "flac", "hq", "lq", "low", "high", "stream", "mobile", "kbps")
        private val SEASONAL = Regex("(?i)christmas|xmas|x-mas|navidad|natal|weihnacht|noël|noel|advent|carol|holiday|halloween|valentine")

        /** Drops holiday-only stations, very low bitrates and placeholder names. */
        fun good(st: Station): Boolean {
            if (SEASONAL.containsMatchIn(st.name) || st.tags.any { SEASONAL.containsMatchIn(it) }) return false
            // 32 kbps is fine in the newer AAC+ format (many talk stations use it), poor in MP3.
            if (st.bitrate in 1..23 || st.bitrate in 24..47 && st.codec?.contains("AAC", true) != true) return false
            val n = st.name.trim()
            return n.length >= 2 && !n.startsWith("#") && !n.equals("test", true)
        }
    }
}
