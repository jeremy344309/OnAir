package com.israeliradio.app.playback

import com.israeliradio.app.songinfo.SongInfo

/** What a simple car radio's one line shows. */
enum class CarLineMode { ROTATE, ARTIST_TITLE, TITLE }

/** One line for the car radio, and how long it stays. */
data class CarStep(val text: String, val ms: Long)

/** Plans the lines sent to a car radio that shows only a few plain letters. Pure logic. */
object CarLine {
    const val FIRST_MS = 8_000L
    const val STEP_MS = 5_000L
    private const val MAX_PARTS = 4

    /**
     * [text] in parts of at most [width] letters, cut between words (a longer word is cut with a
     * hyphen). Nothing is left out: text too long for [MAX_PARTS] parts gets wider ones.
     */
    fun split(text: String, width: Int): List<String> {
        val t = text.trim().replace(Regex("\\s+"), " ")
        if (t.isEmpty()) return emptyList()
        var w = width.coerceAtLeast(4)
        while (true) {
            val parts = cut(t, w)
            if (parts.size <= MAX_PARTS) return parts
            w++
        }
    }

    private fun cut(t: String, w: Int): List<String> {
        val out = ArrayList<String>(); var line = ""
        for (word in t.split(' ')) {
            var rest = word
            if (line.isNotEmpty() && line.length + 1 + rest.length <= w) { line += " $rest"; continue }
            if (line.isNotEmpty()) { out += line; line = "" }
            while (rest.length > w) { out += rest.take(w - 1) + "-"; rest = rest.drop(w - 1) }
            line = rest
        }
        if (line.isNotEmpty()) out += line
        return out
    }

    /** The round of lines for what is playing; all texts are already in plain letters. */
    fun round(mode: CarLineMode, width: Int, title: String?, artist: String?, album: String?, year: Int?, station: String?, program: String? = null, host: String? = null): List<CarStep> {
        val items: List<String> = when {
            title.isNullOrBlank() -> if (mode == CarLineMode.TITLE) listOfNotNull(program ?: station) else listOfNotNull(program, host, station)
            mode == CarLineMode.TITLE -> listOf(title)
            mode == CarLineMode.ARTIST_TITLE -> listOf(listOfNotNull(artist?.takeIf { it.isNotBlank() }, title).joinToString(" - "))
            else -> listOfNotNull(title, artist, listOfNotNull(album?.takeIf { it.isNotBlank() && !it.equals(title, true) }, year?.let { if (album.isNullOrBlank() || album.equals(title, true)) "$it" else "($it)" }).joinToString(" ").ifEmpty { null }, station)
        }
        val seen = HashSet<String>()
        return items.map { it.trim() }.filter { it.isNotEmpty() && seen.add(it.lowercase()) }
            .flatMapIndexed { i, s -> split(s, width).mapIndexed { j, p -> CarStep(p, if (i == 0 && j == 0) FIRST_MS else STEP_MS) } }
    }

    /** A song's title and artist in plain letters: a known English form first, else spelled by sound. */
    fun latinTitle(s: SongInfo) = plain(s.titleEn, s.title, s.titleHe)
    fun latinArtist(s: SongInfo) = plain(s.artistEn, s.artist, s.artistHe)
    private fun plain(vararg names: String?): String {
        val known = names.filterNotNull().filter { it.isNotBlank() }
        known.firstOrNull { !com.israeliradio.app.songinfo.hasHebrew(it) }?.let { Latin.fold(it) }?.takeIf { f -> f.any { it.isLetterOrDigit() } }?.let { return it }
        return known.map(Latin::of).firstOrNull { it.isNotEmpty() }.orEmpty()
    }

    /** Lines that show how many letters fit: each number ends at the place it names. */
    fun ruler(): String = (5..40 step 5).joinToString("") { n -> n.toString().padStart(5, '-') }
    fun testRound(): List<CarStep> = listOf(CarStep(ruler(), 14_000), CarStep("2 Shalom OnAir", 5_000), CarStep("3 ABC abc 123", 5_000))
}
