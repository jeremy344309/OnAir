package com.israeliradio.app.data

import com.israeliradio.app.tv.TvBrowse
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.TvPlaces
import com.israeliradio.app.tv.TvQuality
import kotlinx.serialization.Serializable

/** What the map shows. Empty: everything. */
@Serializable
data class MapFilter(
    val show: Show = Show.BOTH, /** a [MapKind]'s id */ val kind: String? = null, val languages: Set<String> = emptySet(),
    /** the least kbps of a radio station, 0: any */ val sound: Int = 0, /** the least lines of a TV picture, 0: any */ val picture: Int = 0,
) {
    enum class Show { BOTH, RADIO, TV }
    val radio get() = show != Show.TV
    val tv get() = show != Show.RADIO
    /** How many choices narrow the map (radio or TV isn't one of them: it has a switch of its own). */
    val choices: Int get() = listOf(kind != null, languages.isNotEmpty(), sound > 0 && radio, picture > 0 && tv).count { it }
    /** Without what only the other one has. */
    fun showing(s: Show): MapFilter = copy(show = s, kind = kind?.takeIf { k -> MapKind.of(s).any { it.id == k } })
}

/** A category as radio and TV call it: the directory's tags on one side, the TV's own category on the other. */
class MapKind(val id: String, /** [Genre] ids */ val genres: List<String> = emptyList(), val tv: String? = null, more: List<String> = emptyList()) {
    val tags: Set<String> = genres.flatMapTo(HashSet()) { g -> GENRES.firstOrNull { it.id == g }?.tags.orEmpty() } + more
    val radio get() = tags.isNotEmpty()

    companion object {
        private val MUSIC = listOf("pop", "hits", "rock", "oldies", "80s", "90s", "dance", "jazz", "classical", "chill", "mizrahi", "country", "hiphop", "soul", "reggae", "latin", "metal", "blues", "folk", "world")
        /** What both have. */
        val SHARED = listOf(
            MapKind("news", listOf("news", "talk"), "news"), MapKind("music", MUSIC, "music", listOf("music")), MapKind("sports", listOf("sports"), "sports"), MapKind("kids", listOf("kids"), "kids"),
            MapKind("religion", listOf("jewish"), "religion", listOf("religion", "religious", "christian", "catholic", "gospel", "islam", "islamic", "quran")),
        )
        val RADIO = listOf("pop", "hits", "rock", "oldies", "dance", "jazz", "classical", "chill", "hiphop", "latin", "mizrahi", "comedy").map { MapKind("r:$it", listOf(it)) }
        val TV = TvPlaces.CATEGORIES.filter { c -> SHARED.none { it.tv == c } }.map { MapKind("t:$it", tv = it) }
        fun of(s: MapFilter.Show): List<MapKind> = SHARED + (if (s != MapFilter.Show.TV) RADIO else emptyList()) + if (s != MapFilter.Show.RADIO) TV else emptyList()
        fun byId(id: String?): MapKind? = id?.let { i -> (SHARED + RADIO + TV).firstOrNull { it.id == i } }
    }
}

/** What fits the filter, and how many were left out only because nobody says how good they are, or which language they speak. */
class MapPicks<T>(val fit: T, val unknown: Int, val silent: Int = 0)

/** Sorts stations and channels for the map. Pure; for thousands of them, so never on the screen's thread. */
object MapSort {
    private val spoken = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    /** A station's languages as short codes. (The built-in ones are Israeli.) */
    fun languages(s: Station): List<String> = s.language?.takeIf { it.isNotBlank() }?.let { l -> spoken.getOrPut(l) { read(l) } } ?: if (s.builtIn && "multilingual" !in s.tags) listOf("he") else emptyList()
    /** "american english, spanish": the last word of each is enough. */
    private fun read(l: String) = l.split(',', ';', '/', '|').mapNotNull { p -> p.trim().ifEmpty { null }?.let { TvPlaces.language(it) ?: it.split(' ').reversed().firstNotNullOfOrNull(TvPlaces::language) } }.distinct()

    fun radio(all: List<Station>, f: MapFilter): MapPicks<List<Station>> {
        val kind = MapKind.byId(f.kind)
        if (!f.radio || kind != null && !kind.radio) return MapPicks(emptyList(), 0)
        val k = if (kind == null) all else all.filter { s -> s.tags.any { it.trim().lowercase() in kind.tags } }
        val l = if (f.languages.isEmpty()) k else k.filter { s -> languages(s).any { it in f.languages } }; val silent = if (f.languages.isEmpty()) 0 else k.count { languages(it).isEmpty() }
        return if (f.sound == 0) MapPicks(l, 0, silent) else MapPicks(l.filter { it.bitrate >= f.sound }, l.count { it.bitrate <= 0 }, silent)
    }

    /** The channels by country, in the order they came in. [picture]: channel id → lines, as far as anyone knows. */
    fun tv(all: List<TvChannel>, picture: Map<String, Int>, f: MapFilter): MapPicks<Map<String, List<TvChannel>>> {
        val kind = MapKind.byId(f.kind)
        if (!f.tv || kind != null && kind.tv == null) return MapPicks(emptyMap(), 0)
        val k = if (kind == null) all else all.filter { TvBrowse.categoryOf(it) == kind.tv }
        val l = if (f.languages.isEmpty()) k else k.filter { c -> c.languages.any { it in f.languages } }; val silent = if (f.languages.isEmpty()) 0 else k.count { it.languages.isEmpty() }
        val sharp = if (f.picture == 0) l else l.filter { c -> picture[c.id]?.let { TvQuality.step(it) >= f.picture } == true }
        return MapPicks(sharp.groupBy { TvBrowse.countryOf(it) }, if (f.picture == 0) 0 else l.count { it.id !in picture }, silent)
    }

    /** The languages to choose from, the most common first; [first] before all. */
    fun languages(radio: List<Station>, tv: List<TvChannel>, first: String?): List<String> {
        val n = HashMap<String, Int>(); radio.forEach { s -> languages(s).distinct().forEach { n.merge(it, 1, Int::plus) } }; tv.forEach { c -> c.languages.distinct().forEach { n.merge(it, 1, Int::plus) } }
        return n.keys.sortedWith(compareBy({ it != first }, { -n.getValue(it) }, { it }))
    }

    /** Where each country's flag stands: inside its borders. "IL" → longitude, latitude. */
    fun points(json: String): Map<String, Pair<Double, Double>> = kotlinx.serialization.json.Json.decodeFromString<Map<String, List<Double>>>(json).mapValues { (_, v) -> v[0] to v[1] }
}
