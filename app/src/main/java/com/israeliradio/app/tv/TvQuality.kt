package com.israeliradio.app.tv

/** How sharp a channel's picture is, by its height in lines. Pure. */
object TvQuality {
    const val HD = 720
    const val FULL_HD = 1080
    const val UHD = 2160

    // ("4 K", "4K+", "(1080p)", "FHD": whole words only, so "Channel 720 AM" or "HDtown" say nothing.)
    private val WORDS = listOf(
        Regex("(?i)(?<![\\p{L}\\p{N}])(4K|UHD|2160p?|ULTRA ?HD)(?![\\p{L}\\p{N}])") to UHD,
        Regex("(?i)(?<![\\p{L}\\p{N}])(FHD|1080[pi]|FULL ?HD)(?![\\p{L}\\p{N}])") to FULL_HD,
        Regex("(?i)(?<![\\p{L}\\p{N}])(HD|720p)(?![\\p{L}\\p{N}])") to HD,
        Regex("(?i)(?<![\\p{L}\\p{N}])(SD|576[pi]|480[pi]|360p)(?![\\p{L}\\p{N}])") to 480,
    )
    private val SIZE = Regex("(\\d{3,4})\\s*[xX×]\\s*(\\d{3,4})")
    private val HEIGHT = Regex("^(\\d{3,4})\\s*[pPiI]?$")

    /** What a channel's name says about its picture; null: nothing. */
    fun inName(name: String): Int? = WORDS.firstOrNull { (r, _) -> r.containsMatchIn(name) }?.second

    /** What a list's own field says ("1080", "1080p", "1920x1080", "FHD"). */
    fun read(s: String?): Int? {
        val t = s?.trim()?.ifEmpty { null } ?: return null
        val n = SIZE.find(t)?.groupValues?.get(2)?.toIntOrNull() ?: HEIGHT.find(t)?.groupValues?.get(1)?.toIntOrNull()
        return if (n != null) n.takeIf { it in 100..4400 } else inName(t)
    }

    /** The step a height belongs to: 2160, 1080, 720 or 0. (Wide films are a little lower than their format: 1920×804 is Full HD.) */
    fun step(height: Int): Int = when { height >= 1400 -> UHD; height >= 800 -> FULL_HD; height >= 620 -> HD; else -> 0 }

    /** The letters on a channel's badge; null for an ordinary picture. */
    fun badge(height: Int?): String? = when (height?.let(::step)) { UHD -> "4K"; FULL_HD -> "FHD"; HD -> "HD"; else -> null }

    /**
     * The best picture known of a link: what the check found or what was really seen (the better one,
     * since a slow connection shows less than there is), else what the list or the name says.
     */
    fun of(s: TvSource, name: String, checked: Int?, seen: Int?): Int? = listOfNotNull(checked, seen).maxOrNull() ?: s.quality ?: inName(name)
}

/** How channels are put in order. */
enum class TvSort { /** by country, then by channel number */ NUMBER, /** as you arranged them, else as the list has them */ OWN, /** by country, then by name */ NAME }

/** The one order of countries: every page and CH+ go by it. */
class TvOrder(/** the phone's own country */ private val home: String? = null, private val hebrew: Boolean = false) {
    private val words = java.text.Collator.getInstance(java.util.Locale.forLanguageTag(if (hebrew) "he" else "en")).apply { strength = java.text.Collator.SECONDARY }
    private val locale = java.util.Locale.forLanguageTag(if (hebrew) "he" else "en")
    private val names = HashMap<String, java.text.CollationKey>()
    private fun rank(c: String) = when (c) { "IL" -> 0; TvPlaces.INTERNATIONAL -> 3; "" -> 4; home -> 1; else -> 2 }
    @Synchronized private fun nameOf(c: String) = names.getOrPut(c) { words.getCollationKey(java.util.Locale("", c).getDisplayCountry(locale)) }

    /** Israel, the phone's own country, the others from A to Z; the whole world and "nobody says" last. */
    val countries: Comparator<String> = Comparator { a, b -> val d = rank(a) - rank(b); if (d != 0 || a == b) d else nameOf(a).compareTo(nameOf(b)) }

    /** The channels in the order asked for. Ties keep the order they came in. */
    fun sorted(l: List<TvChannel>, by: TvSort): List<TvChannel> {
        if (by == TvSort.OWN || l.size < 2) return l
        val place = l.mapTo(HashSet()) { it.country.orEmpty() }.sortedWith(countries).withIndex().associate { it.value to it.index }
        return if (by == TvSort.NUMBER) l.sortedWith(compareBy({ place.getValue(it.country.orEmpty()) }, { it.number ?: Int.MAX_VALUE }))
        else l.map { c -> Triple(place.getValue(c.country.orEmpty()), words.getCollationKey(c.displayName(hebrew)), c) }.sortedWith(compareBy<Triple<Int, java.text.CollationKey, TvChannel>> { it.first }.thenBy { it.second }).map { it.third }
    }
}
