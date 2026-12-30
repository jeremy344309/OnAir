package com.israeliradio.app.data

import java.text.Normalizer

/** How well a text answers what was typed: spelling, accents and small typing mistakes forgiven. */
object WordMatch {
    const val NONE = 0; /** with a typing mistake, or only the beginning of a word */ const val ALMOST = 1; /** every word is in it */ const val WORDS = 2; /** the words stand together */ const val PHRASE = 3; const val SAME = 4

    private val MARKS = Regex("\\p{Mn}+")
    fun norm(s: String): String = Station.normalize(MARKS.replace(Normalizer.normalize(s.replace("&", " and "), Normalizer.Form.NFD), ""))
    /** The words that count: "the" and "and" don't, unless there is nothing else. */
    fun words(q: String): List<String> = norm(q).split(' ').filter { it.isNotEmpty() }.let { all -> all.filter { it !in SMALL }.ifEmpty { all } }
    private val SMALL = setOf("the", "a", "an", "and", "of", "by", "של", "את")

    fun score(query: String, text: String, typos: Boolean = true): Int {
        val q = norm(query); val t = norm(text); if (q.isEmpty() || t.isEmpty()) return NONE
        if (q == t) return SAME
        if (" $q " in " $t ") return PHRASE
        val want = words(query); val have = t.split(' ')
        if (want.all { it in have }) return WORDS
        // ("volcano" also finds "volcanoes".)
        if (want.all { w -> have.any { it == w || w.length >= 4 && it.startsWith(w) } }) return ALMOST
        return if (typos && want.all { w -> have.any { it == w || close(w, it) } }) ALMOST else NONE
    }

    /** One slip in a word of five letters or more, two in a long one; the first letter must fit. */
    private fun close(a: String, b: String): Boolean {
        if (a.length < 5 || b.length < 4 || a[0] != b[0]) return false
        val most = if (a.length >= 8) 2 else 1
        return kotlin.math.abs(a.length - b.length) <= most && distance(a, b) <= most
    }

    /** Letters added, left out, changed or swapped with their neighbour. */
    fun distance(a: String, b: String): Int {
        val d = Array(a.length + 1) { i -> IntArray(b.length + 1) { j -> if (i == 0) j else if (j == 0) i else 0 } }
        for (i in 1..a.length) for (j in 1..b.length) {
            val c = if (a[i - 1] == b[j - 1]) 0 else 1
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + c)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
        }
        return d[a.length][b.length]
    }
}
