package com.israeliradio.app.data

import kotlinx.serialization.Serializable

/**
 * A radio station. Built-in Israeli stations come from assets/stations.json;
 * others come from the radio-browser.info directory or are added by URL.
 */
@Serializable
data class Station(
    val id: String,
    val name: String,
    val nameHe: String? = null,
    /** Stream URLs in order of preference; later ones are fallbacks. */
    val streams: List<String>,
    /** Lower-bitrate streams used by "Data saver" and by Auto after repeated stutters. */
    val lowStreams: List<String> = emptyList(),
    /** Remote logo URL (directory stations). */
    val logo: String? = null,
    /** Bundled drawable name (built-in stations), used until/unless the official logo loads. */
    val logoRes: String? = null,
    /** Background color behind the official logo, e.g. "#1C2A39" (logos with transparency). */
    val logoBg: String? = null,
    /** How the official logo fills its square: "fill", "fit" (with [logoPad]) or "crop" (center). */
    val logoMode: String? = null,
    val logoPad: Float = 0f,
    val countryCode: String? = null,
    val tags: List<String> = emptyList(),
    val homepage: String? = null,
    val codec: String? = null,
    val bitrate: Int = 0,
    /** Schedule source key, e.g. "kan:4483", "glzweek:גלגלצ", "fm100". */
    val schedule: String? = null,
    /** Live now-playing source key, e.g. "glzlive:1920". */
    val live: String? = null,
    val aliases: List<String> = emptyList(),
    val builtIn: Boolean = false,
    /** Broadcast language(s), as the directory lists them. */
    val language: String? = null,
    /** Region / state within the country. */
    val region: String? = null,
    /** Listener votes in the community directory (radio-browser.info). */
    val votes: Int = 0,
    /** Plays in the directory over the last day (used to rank trending stations). */
    val clicks: Int = 0,
    /** Map position (from the directory). */
    val lat: Double? = null,
    val lon: Double? = null,
    /** null = live radio; "local" = a file of yours; "recording" = a recording on the phone. */
    val kind: String? = null,
    /** The folder a file is in, or the station a recording is of. */
    val show: String? = null,
    /** Its length, when known. */
    val durationSec: Int? = null,
    /** A song-name feed of the station's own ("radius:<name>" = Radius group's XML feed). */
    val songFeed: String? = null,
    /** The directory says this link is HLS (some have no ".m3u8" in the address). */
    val hls: Boolean = false,
) {
    /** The Radius group feed name for this station: its own setting, or Radius Nostalgia 96.3 by name. */
    fun radiusFeed(): String? {
        songFeed?.takeIf { it.startsWith("radius:") }?.let { return it.removePrefix("radius:").takeIf { n -> n.matches(Regex("[A-Za-z0-9_]{2,40}")) } }
        val text = (name + " " + (nameHe ?: "")).lowercase()
        val israeli = countryCode == "IL" || builtIn || nameHe != null
        return if (israeli && (text.contains("nostalgia") || text.contains("נוסטלגי")) && !text.contains("100%")) "Nostalgia" else null
    }

    /** Files and recordings: can be paused, rewound and resumed later. */
    val isOnDemand: Boolean get() = kind != null

    fun displayName(hebrew: Boolean): String = if (hebrew && !nameHe.isNullOrBlank()) nameHe else name

    /** Words used to match voice requests and searches. */
    fun searchKeys(): List<String> = buildList {
        add(name); nameHe?.let { add(it) }; addAll(aliases)
    }.map { normalize(it) }

    companion object {
        fun normalize(s: String): String = s.lowercase()
            .replace("׳", "").replace("״", "").replace("'", "").replace("\"", "")
            .replace("״", "").replace("׳", "")
            .replace(NON_WORD, " ").trim()

        // Compiled once: building a pattern on every call was the map crash (thousands of
        // stations × every built-in station, each compiling the same pattern).
        private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")
    }
}

@Serializable
data class StationCatalogFile(
    val version: Int = 1,
    val defaultFavorites: List<String>,
    val stations: List<Station>,
)
