package com.israeliradio.app.playback

fun flagEmoji(countryCode: String): String {
    if (countryCode.length != 2) return ""
    val cc = countryCode.uppercase()
    val first = Character.codePointAt(cc, 0) - 'A'.code + 0x1F1E6
    val second = Character.codePointAt(cc, 1) - 'A'.code + 0x1F1E6
    return String(Character.toChars(first)) + String(Character.toChars(second))
}

/** Removes direction-control characters a station or website may have put in its text. */
fun stripBidi(s: String): String = s.filterNot { it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' || it == '\u200E' || it == '\u200F' }.trim()

/**
 * Joins line parts with " · ", wrapping each in direction isolates (U+2068 … U+2069) so a Hebrew
 * artist next to an English station name keeps the order "artist · station · quality".
 */
fun bidiJoin(parts: List<String>): String =
    parts.map { stripBidi(it) }.filter { it.isNotEmpty() }.joinToString(" · ") { "\u2068" + it + "\u2069" }
