package com.israeliradio.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * What changed in each version, in the app's two languages: a file that comes with the app (assets/news), and the same
 * file of a newer version, read before that one is installed. A version begins with "# 2.11.0 2026-12-31"; each line
 * after it that begins with "- " is one change.
 */
object News {
    data class Version(val name: String, val date: String, val points: List<String>)

    fun parse(text: String): List<Version> {
        val out = ArrayList<Version>(); var points = ArrayList<String>()
        for (raw in text.lineSequence()) {
            val l = raw.trim()
            if (l.startsWith("# ")) { points = ArrayList(); val w = l.drop(2).trim().split(' '); out += Version(w[0], w.getOrElse(1) { "" }, points) }
            else if (l.startsWith("- ") && out.isNotEmpty()) l.drop(2).replace("**", "").replace("`", "").trim().take(400).takeIf { it.isNotEmpty() }?.let { points += it }
        }
        return out
    }

    /** Above 0: [a] is the newer version. */
    fun compare(a: String, b: String): Int {
        fun n(s: String) = s.removePrefix("v").split('.', '-').map { it.toIntOrNull() ?: 0 }
        val x = n(a); val y = n(b)
        for (i in 0 until maxOf(x.size, y.size)) x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 }).let { if (it != 0) return it }
        return 0
    }

    /** What is new for somebody who has [installed]: every version since, the newest first. */
    fun since(all: List<Version>, installed: String): List<Version> = all.filter { compare(it.name, installed) > 0 && it.points.isNotEmpty() }

    /** Both languages in one text, to be kept until the version is installed. */
    private const val BETWEEN = "\n=====\n"
    fun inLanguage(both: String, hebrew: Boolean): List<Version> { val l = both.split(BETWEEN); return parse(if (hebrew) l.getOrNull(1)?.takeIf { it.isNotBlank() } ?: l[0] else l[0]) }

    /**
     * The changes of a version that isn't installed yet. Its own file says them in both languages; without it the text of
     * its page does.
     */
    suspend fun of(http: OkHttpClient, repo: String, name: String, page: String): String {
        // (Not waited for long: that there is a new version is what counts.)
        val quick = http.newBuilder().callTimeout(4, java.util.concurrent.TimeUnit.SECONDS).build()
        fun file(l: String) = runCatching { quick.newCall(Request.Builder().url("https://raw.githubusercontent.com/$repo/v$name/app/src/main/assets/news/$l.txt").build()).execute().use { r -> if (r.isSuccessful) r.body?.string()?.take(60_000) else null } }.getOrNull().orEmpty()
        val files = coroutineScope { listOf("en", "he").map { l -> async(Dispatchers.IO) { file(l) } }.awaitAll() }
        return if (parse(files[0]).isNotEmpty()) files.joinToString(BETWEEN) else fromPage(name, page)
    }
    fun fromPage(name: String, page: String): String = "# $name\n" + page.lineSequence().map { it.trim() }.filter { it.startsWith("- ") }.joinToString("\n")
}
