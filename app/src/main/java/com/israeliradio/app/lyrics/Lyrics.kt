package com.israeliradio.app.lyrics

import kotlinx.serialization.Serializable

/** One sung line and when it starts, in seconds from the start of the recording. */
@Serializable
data class LyricLine(val at: Double, val text: String)

/** A song's words: [lines] when their times are known, otherwise [plain]. */
@Serializable
data class Lyrics(
    val lines: List<LyricLine> = emptyList(),
    val plain: String? = null,
    val instrumental: Boolean = false,
    /** Length of the recording the times belong to (0 = not known). */
    val duration: Double = 0.0,
    /** "file" (next to or inside your own file) or "lrclib". */
    val from: String = "lrclib",
) {
    val synced: Boolean get() = lines.size >= 2
    val empty: Boolean get() = !synced && plain.isNullOrBlank() && !instrumental

    /** The line being sung at [sec], or -1 before the first one. */
    fun lineAt(sec: Double): Int {
        var lo = 0; var hi = lines.size - 1; var r = -1
        while (lo <= hi) { val mid = (lo + hi) / 2; if (lines[mid].at <= sec) { r = mid; lo = mid + 1 } else hi = mid - 1 }
        return r
    }

    companion object {
        private val TIME = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
        private val WORD_TIME = Regex("<\\d{1,3}:\\d{1,2}(?:[.:]\\d{1,3})?>")
        private val OFFSET = Regex("(?im)^\\[offset:\\s*([+-]?\\d+)\\s*]")
        private val TAG = Regex("(?m)^\\[[a-zA-Z#]+:[^\\]]*]\\s*$")

        /** Reads LRC text ("[01:02.50] words"); several times on one line and word times are understood. */
        fun parseLrc(text: String): List<LyricLine> {
            // A positive offset means the words should come earlier.
            val shift = (OFFSET.find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0) / 1000.0
            val out = ArrayList<LyricLine>()
            for (raw in text.lineSequence()) {
                val times = TIME.findAll(raw).toList()
                if (times.isEmpty() || times.first().range.first > 2) continue
                val words = raw.substring(times.last().range.last + 1).replace(WORD_TIME, "").replace(Regex("\\s+"), " ").trim()
                for (t in times) {
                    val (m, s, f) = t.destructured
                    val frac = if (f.isEmpty()) 0.0 else f.toInt() / Math.pow(10.0, f.length.toDouble())
                    out += LyricLine((m.toInt() * 60 + s.toInt() + frac - shift).coerceAtLeast(0.0), words)
                }
            }
            out.sortBy { it.at }
            // Two empty lines in a row say nothing more than one.
            return out.filterIndexed { i, l -> l.text.isNotEmpty() || i > 0 && out[i - 1].text.isNotEmpty() }
        }

        /** Text of a .lrc file or a file's own lyrics tag, with or without times. */
        fun fromText(text: String?, from: String): Lyrics? {
            val t = text?.replace("\r\n", "\n")?.replace('\r', '\n')?.trim('\u0000', '\uFEFF', ' ', '\n')?.takeIf { it.isNotBlank() } ?: return null
            val lines = parseLrc(t)
            if (lines.count { it.text.isNotEmpty() } >= 2) return Lyrics(lines, lines.joinToString("\n") { it.text }.trim(), from = from)
            val plain = t.replace(TAG, "").replace(TIME, "").trim()
            return if (plain.length < 10) null else Lyrics(plain = plain, from = from)
        }
    }
}
