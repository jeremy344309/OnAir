package com.israeliradio.app.data

import java.util.Locale

/** Tidies what volunteers typed into the station directory: names, tags, links, logos. */
object StationNames {
    private val SPACES = Regex("\\s+")
    private val LEADING = Regex("^[^\\p{L}\\p{N}]+(?=[\\p{L}\\p{N}])")
    private val TECH_BRACKET = Regex("(?i)\\s*[(\\[][^)\\]]*(kbps|\\bkb\\b|\\d+k|mp3|aac|hls|ogg)[^)\\]]*[)\\]]")
    private val TECH_TAIL = Regex("(?i)\\s+\\d{2,3}\\s?k(bps)?( aac\\+?| mp3)?$")

    /** "🔴 Beat FM - Kampala (MP3)" → "Beat FM - Kampala". A leading "#" (used by fake entries) stays, so they can be dropped. */
    fun clean(raw: String): String {
        val n = raw.replace(SPACES, " ").trim()
        if (n.startsWith("#")) return n
        val c = n.replace(LEADING, "").replace(TECH_BRACKET, "").replace(TECH_TAIL, "").trim(' ', '-', '|')
        // "HITZ | Malaysia's #1 Hit Music Station - All the hitz, all the time!": the slogan goes.
        val short = if (c.length > 36) c.split(" | ", " || ", " – ").first().trim(' ', '-', '|').takeIf { it.length >= 3 } ?: c else c
        return short.ifEmpty { n }
    }

    private val PLACE_TAGS = setOf(
        "africa", "asia", "europe", "middle-east", "western-europe", "northern-europe", "eastern-europe", "central-europe", "southern-europe",
        "south-america", "north-america", "central-america", "oceania", "caribbean", "usa", "united states", "worldwide", "hls", "m3u8", "aac", "mp3",
    )

    /** False for emoji, two-letter country codes, continents and the station's own country name. */
    fun usefulTag(tag: String, countryCode: String?): Boolean {
        if (tag.count { it.isLetterOrDigit() } < 2) return false
        val t = tag.lowercase()
        if (t in PLACE_TAGS || t == "ilstations") return false
        val cc = countryCode ?: return true
        return t != cc.lowercase() && t != Locale("", cc).getDisplayCountry(Locale.ENGLISH).lowercase()
    }

    /** The same stream with another scheme, "www." or trailing slash counts as the same link. */
    fun linkKey(url: String): String = url.substringBefore('?').lowercase().substringAfter("://").removePrefix("www.").trimEnd('/', ';')

    private val NOT_A_LOGO = Regex("(?i)flashscore|livescore|static\\.xx\\.fbcdn|facebook\\.com/|google\\.com/(s2|favicon)|gstatic\\.com/favicon|bing\\.com/th|encrypted-tbn|yandex|pinterest")

    /** Pictures of another site (a sports score page, Facebook, a search engine), not a station's logo. */
    fun foreignLogo(url: String) = NOT_A_LOGO.containsMatchIn(url)

    private val FREQUENCY = Regex("(?<![\\p{L}\\d%])(8[7-9]|9\\d|10[0-8])([.,]\\d{1,2})?(?![\\d%])")
    private val BRACKETS = Regex("[(\\[][^)\\]]*[)\\]]")
    private val GENERIC = setOf("fm", "am", "radio", "radios", "the", "live", "online", "hd", "station", "stream", "רדיו", "mhz", "khz", "dab", "web", "official")

    /**
     * What a station is called without its frequency, "FM", "Radio" or the country, so that the several
     * entries of one station ("91.2 Crooze FM", "crooze fm") count as one. For stations of one country only.
     */
    fun key(name: String, countryCode: String?): String {
        val pieces = name.replace(BRACKETS, " ").split(" - ", " | ", " – ")
        val head = pieces.first()
        val country = countryCode?.let { Station.normalize(Locale("", it).getDisplayCountry(Locale.ENGLISH)).split(' ') + it.lowercase() }.orEmpty()
        fun words(s: String) = Station.normalize(s.replace(FREQUENCY, " ")).split(' ').filter { it.isNotEmpty() && it !in GENERIC && it !in country }
        // "KFM - Kampala - 93.3 FM": the first piece is the name when the rest is a place or frequency.
        val short = if (pieces.size > 1 && FREQUENCY.containsMatchIn(pieces.drop(1).joinToString(" "))) words(head) else words(pieces.joinToString(" "))
        return short.joinToString(" ").ifEmpty { Station.normalize(name) }
    }
}
