package com.israeliradio.app.songinfo

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** A short definition of a music style from Wikipedia. */
data class Definition(val title: String, val text: String, val url: String, val hebrew: Boolean)

/**
 * What a music style is, from Wikipedia's page summary (Hebrew when there is a Hebrew page and the
 * app is in Hebrew, else English). Only pages that are clearly about music count, so "Swing" gives
 * the music style and not a playground swing. Kept in memory for the session.
 */
class MusicDefinitions(baseClient: OkHttpClient) {
    private val http = baseClient.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Definition>()
    private val misses = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    /** The definition, or null when Wikipedia has no fitting page. Throws when it couldn't be reached (try again later). */
    suspend fun style(name: String, parent: String?, hebrew: Boolean): Definition? {
        val key = "$name|$hebrew"
        cache[key]?.let { return it }
        if (key in misses) return null
        // Only a real "no page" is remembered; a network problem or a busy Wikipedia is not.
        val found = lookup(name, parent, hebrew)
        if (found != null) cache[key] = found else misses += key
        return found
    }

    private suspend fun lookup(name: String, parent: String?, hebrew: Boolean): Definition? {
        // English first (that's where every style has a page), then its Hebrew twin if wanted.
        val candidates = listOf("$name (music)", "$name music", "$name (genre)", name)
        val pages = query("en", "action" to "query", "titles" to candidates.joinToString("|"), "prop" to "extracts|langlinks|pageprops",
            "exintro" to "1", "explaintext" to "1", "exsentences" to "4", "lllang" to "he", "redirects" to "1", "format" to "json")
        val list = ((pages["query"] as? JsonObject)?.get("pages") as? JsonObject)?.values?.mapNotNull { it as? JsonObject }.orEmpty()
            .filter { it["missing"] == null && (it["pageprops"] as? JsonObject)?.get("disambiguation") == null }
        // Keep the candidates' order (the most specific title first).
        val redirects = ((pages["query"] as? JsonObject)?.get("redirects") as? JsonArray)?.mapNotNull { r ->
            val o = r as? JsonObject ?: return@mapNotNull null
            s(o, "from")?.let { f -> f to s(o, "to") }
        }?.toMap().orEmpty()
        // "(music)"/"music"/"(genre)" titles only need to be about music; the bare name must read as a
        // genre or style (so "Leftfield" isn't the band), preferring one that mentions the parent genre.
        fun fits(c: String, text: String) = if (c == name) styleLike(text) else musical(text)
        val matches = candidates.mapNotNull { c ->
            val t = redirects[c] ?: c
            list.firstOrNull { s(it, "title").equals(t, true) }?.takeIf { fits(c, s(it, "extract").orEmpty()) }
        }
        val best = matches.firstOrNull { p -> parent != null && s(p, "extract").orEmpty().contains(parent, ignoreCase = true) }
            ?: matches.firstOrNull() ?: return null
        val enTitle = s(best, "title") ?: return null
        val enText = s(best, "extract")?.trim().orEmpty()
        if (hebrew) {
            val heTitle = (best["langlinks"] as? JsonArray)?.firstNotNullOfOrNull { (it as? JsonObject)?.let { o -> s(o, "*") ?: s(o, "title") } }
            if (heTitle != null) {
                val he = query("he", "action" to "query", "titles" to heTitle, "prop" to "extracts", "exintro" to "1", "explaintext" to "1",
                    "exsentences" to "4", "redirects" to "1", "format" to "json")
                val page = ((he["query"] as? JsonObject)?.get("pages") as? JsonObject)?.values?.firstOrNull() as? JsonObject
                val text = page?.let { s(it, "extract") }?.trim()
                if (!text.isNullOrBlank()) return Definition(heTitle, trim(text), wikiUrl("he", heTitle), true)
            }
        }
        if (enText.isBlank()) return null
        return Definition(enTitle, trim(enText), wikiUrl("en", enTitle), false)
    }

    private fun styleLike(text: String): Boolean {
        val t = text.lowercase().take(400)
        return listOf("genre", "style of", "subgenre", "music style", "form of music", "type of music", "ז'אנר", "סגנון מוזיקלי").any { it in t }
    }

    private fun musical(text: String): Boolean {
        val t = text.lowercase()
        return listOf("music", "genre", "song", "dance", "rhythm", "musical", "מוזיק", "ז'אנר", "סגנון").any { it in t }
    }

    private fun trim(text: String): String = text.replace(Regex("\\s*\\([^()]*\\)"), "").replace(Regex("\\s+"), " ").take(700)

    private fun wikiUrl(lang: String, title: String) = "https://$lang.wikipedia.org/wiki/" + java.net.URLEncoder.encode(title.replace(' ', '_'), "UTF-8").replace("+", "_")

    private fun s(o: JsonObject, k: String): String? = (o[k] as? JsonPrimitive)?.content

    private suspend fun query(lang: String, vararg params: Pair<String, String>): JsonObject {
        val u = "https://$lang.wikipedia.org/w/api.php".toHttpUrl().newBuilder().apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        return Gates.wikimedia.run {
            withContext(Dispatchers.IO) {
                http.newCall(Request.Builder().url(u).build()).execute().use { r ->
                    if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
                    json.parseToJsonElement(r.body?.string() ?: "{}") as? JsonObject ?: JsonObject(emptyMap())
                }
            }
        }
    }
}
