package com.israeliradio.app.songinfo

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.jsoup.Jsoup

private val json = Json { ignoreUnknownKeys = true }
private fun JsonObject.s(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }
private fun JsonObject.o(k: String): JsonObject? = this[k] as? JsonObject
private fun JsonObject.a(k: String): JsonArray? = this[k] as? JsonArray

/** A Wikidata item (song, album, person) with the few statements the app uses. */
data class WikidataItem(
    val qid: String,
    val labelHe: String? = null,
    val labelEn: String? = null,
    val aliases: List<String> = emptyList(),
    val types: List<String> = emptyList(),
    /** P175 performer. */
    val performers: List<String> = emptyList(),
    /** P676 lyrics by. */
    val lyricists: List<String> = emptyList(),
    /** P86 composer. */
    val composers: List<String> = emptyList(),
    /** P361 part of, P13602 single taken from (albums). */
    val albums: List<String> = emptyList(),
    /** P1476 title. */
    val titles: List<String> = emptyList(),
    val hewiki: String? = null,
    /** P435 MusicBrainz work. */
    val mbWork: String? = null,
    /** P577 publication date (year). */
    val year: Int? = null,
) {
    val names: List<String> get() = (listOfNotNull(labelHe, labelEn) + titles + aliases).distinct()
}

/** Reads Wikidata API answers (wbgetentities, search). Pure, unit-tested. */
object WikidataParser {
    fun items(text: String): Map<String, WikidataItem> {
        val ents = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()?.o("entities") ?: return emptyMap()
        return ents.mapNotNull { (qid, v) ->
            val e = v as? JsonObject ?: return@mapNotNull null
            if (e["missing"] != null) return@mapNotNull null
            val claims = e.o("claims") ?: JsonObject(emptyMap())
            fun values(p: String) = claims.a(p).orEmpty().mapNotNull { it as? JsonObject }
                .filter { it.s("rank") != "deprecated" }
                .mapNotNull { it.o("mainsnak")?.o("datavalue")?.get("value") }
            fun ids(p: String) = values(p).mapNotNull { (it as? JsonObject)?.s("id") }
            fun label(lang: String) = e.o("labels")?.o(lang)?.s("value")
            // (A name written the same in every language stands only under "mul".)
            val aliases = listOf("he", "en", "mul").flatMap { l -> e.o("aliases")?.a(l).orEmpty().mapNotNull { (it as? JsonObject)?.s("value") } }
            qid to WikidataItem(
                qid = qid,
                labelHe = label("he"), labelEn = label("en") ?: label("mul")?.takeIf { !hasHebrew(it) }, aliases = aliases,
                types = ids("P31"), performers = ids("P175"), lyricists = ids("P676"), composers = ids("P86"),
                albums = (ids("P13602") + ids("P361")).distinct(),
                titles = values("P1476").mapNotNull { (it as? JsonObject)?.s("text") },
                hewiki = e.o("sitelinks")?.o("hewiki")?.s("title"),
                mbWork = values("P435").firstNotNullOfOrNull { (it as? JsonPrimitive)?.content },
                year = values("P577").firstNotNullOfOrNull { (it as? JsonObject)?.s("time")?.let(::firstYear) },
            )
        }.toMap()
    }

    /** Item IDs from list=search (namespace 0). */
    fun searchIds(text: String): List<String> = runCatching {
        (json.parseToJsonElement(text) as JsonObject).o("query")?.a("search").orEmpty()
            .mapNotNull { (it as? JsonObject)?.s("title") }.filter { it.matches(Regex("Q\\d+")) }
    }.getOrDefault(emptyList())

    /** Hebrew Wikipedia generator=search results with their Wikidata item, best first: (page title, QID). */
    fun pagesWithItems(text: String): List<Pair<String, String?>> = runCatching {
        val pages = (json.parseToJsonElement(text) as JsonObject).o("query")?.o("pages")?.values.orEmpty()
            .mapNotNull { it as? JsonObject }
            .filter { it["missing"] == null && it["invalid"] == null } // titles asked for that don't exist
        pages.sortedBy { (it["index"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 99 }
            .mapNotNull { p -> p.s("title")?.let { it to p.o("pageprops")?.s("wikibase_item") } }
    }.getOrDefault(emptyList())

    /** Rendered HTML of action=parse&prop=text. */
    fun parsedHtml(text: String): String? = runCatching {
        ((json.parseToJsonElement(text) as JsonObject).o("parse")?.o("text"))?.s("*")
    }.getOrNull()
}

/** One row of an album's track list: the song and who wrote it. */
data class TrackRow(
    val title: String,
    val lyricists: List<String> = emptyList(),
    val composers: List<String> = emptyList(),
    val writers: List<String> = emptyList(),
)

/**
 * Track lists on Hebrew Wikipedia album pages (table.tracklist with columns such as
 * מס' · שם · מילים · לחן · משך). Only tables with their own words/music columns are used:
 * a list of the album's contributors is never spread over its songs.
 */
object TrackTables {
    private val GUEST = Regex("\\s*[(\\[]\\s*(בשיתוף|עם|feat\\.?|ft\\.?|מארח[ת]?)[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE)

    fun rows(html: String): List<TrackRow> {
        val doc = Jsoup.parse(html)
        doc.select("sup.reference, .mw-ref, style").remove()
        val out = mutableListOf<TrackRow>()
        for (table in doc.select("table.tracklist")) {
            val trs = table.select("tr")
            val head = trs.firstOrNull { it.select("th").size >= 2 } ?: continue
            val cols = expand(head).map { it.trim() }
            val iTitle = cols.indexOfFirst { it == "שם" || it == "שם השיר" || it == "שיר" }
            val iBoth = cols.indexOfFirst { it == "מילים ולחן" }
            val iWords = cols.indexOfFirst { it == "מילים" }
            val iMusic = cols.indexOfFirst { it == "לחן" }
            val iWriters = cols.indexOfFirst { it == "כתיבה" || it == "כותבים" }
            if (iTitle < 0 || (iWords < 0 && iMusic < 0 && iBoth < 0 && iWriters < 0)) continue
            for (tr in trs) {
                if (tr === head) continue
                val cells = expand(tr)
                if (cells.size != cols.size) continue // ambiguous layout: skip the row
                val title = cells[iTitle].replace(GUEST, "").trim().trim('"', '״', '„', '“', '”', ' ').trim()
                if (title.isEmpty()) continue
                fun people(i: Int) = if (i < 0) emptyList() else splitNames(cells[i])
                val both = people(iBoth)
                out += TrackRow(
                    title = title,
                    lyricists = (people(iWords) + both).distinct(),
                    composers = (people(iMusic) + both).distinct(),
                    writers = people(iWriters),
                )
            }
        }
        return out
    }

    /** Cell texts with column spans repeated, so every row lines up with the header. */
    private fun expand(tr: org.jsoup.nodes.Element): List<String> = tr.children()
        .filter { it.tagName() == "th" || it.tagName() == "td" }
        .flatMap { c -> List(c.attr("colspan").toIntOrNull()?.coerceIn(1, 6) ?: 1) { c.text() } }

    private fun splitNames(cell: String): List<String> = cell.split(Regex("\\s*[,،/]\\s*|\\s+&\\s+"))
        .flatMap { WikiInfobox.splitHebrewAnd(it.trim()) }
        .map { it.trim().trim('-', '–', '"') }
        .map { it.replace(WikiInfobox.HANGING_AND, "") }
        .filter { it.length in 2..40 && it.any(Char::isLetter) && it != "—" && WikiInfobox.realName(it) }
        .distinctBy { normalizeName(it) }
}

/**
 * Zemereshet (zemereshet.co.il), a non-profit archive of early Hebrew songs. Used only for older
 * songs, after the other sources found nothing, on paths its robots.txt allows (search.asp, song.asp).
 */
object Zemereshet {
    data class Song(val title: String, val lyricists: List<String>, val composers: List<String>, val performers: List<String>)

    /** Search results: (title, song.asp link). */
    fun results(html: String): List<Pair<String, String>> = Jsoup.parse(html)
        .select(".result-item a[href*=song.asp]")
        .map { it.text().trim() to it.attr("href").trim() }
        .filter { it.first.isNotEmpty() && it.second.isNotEmpty() }
        .distinctBy { it.second }

    fun song(html: String): Song? {
        val doc = Jsoup.parse(html)
        val title = doc.selectFirst("h1.song-title")?.text()?.replace("♫", "")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val lyr = mutableListOf<String>(); val com = mutableListOf<String>()
        for (item in doc.select(".song-title-block .credits-grid .credit-item")) {
            val label = item.selectFirst(".credit-label")?.text()?.trim().orEmpty()
            val names = item.select(".credit-value a").map { it.text().trim() }.filter { it.isNotEmpty() }
            when {
                label.startsWith("מילים ולחן") -> { lyr += names; com += names }
                label.startsWith("מילים") -> lyr += names
                label.startsWith("לחן") -> com += names
            }
        }
        val performers = doc.select(".perf-singers").flatMap { p -> p.select("a").map { it.text().trim() }.ifEmpty { listOf(p.text().trim()) } }
            .filter { it.isNotEmpty() }
        return Song(title, lyr.distinct(), com.distinct(), performers.distinct())
    }

    /** The title without a tune qualifier: "זמר (לחן לברי)" → "זמר". */
    fun baseTitle(t: String): String = t.replace(Regex("\\s*\\((לחן|נוסח|מילים)[^)]*\\)"), "").trim()
}

/** The best release of a MusicBrainz recording (an official studio album first) and its year. */
data class MbRelease(val id: String, val title: String, val year: Int?, val kind: String?)

object MusicBrainzReleases {
    /** From a recording lookup with inc=releases+release-groups. */
    fun best(text: String): MbRelease? {
        val r = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val rels = r.a("releases").orEmpty().mapNotNull { it as? JsonObject }
            .filter { it.s("status") == null || it.s("status") == "Official" }
            .filter { (it.o("release-group")?.a("secondary-types").orEmpty()).isEmpty() } // no compilations, live, soundtracks
        if (rels.isEmpty()) return null
        fun rank(o: JsonObject) = when (o.o("release-group")?.s("primary-type")) { "Album" -> 0; "EP" -> 1; "Single" -> 2; else -> 3 }
        val best = rels.sortedWith(compareBy({ rank(it) }, { it.s("date") ?: "9999" })).first()
        return MbRelease(best.s("id") ?: return null, best.s("title") ?: return null, firstYear(best.s("date")), best.o("release-group")?.s("primary-type"))
    }

    /** Recording IDs for an ISRC whose artist matches. */
    fun isrcRecordings(text: String, artists: List<String>): List<String> = runCatching {
        (json.parseToJsonElement(text) as JsonObject).a("recordings").orEmpty().mapNotNull { it as? JsonObject }
            .filter { rec ->
                val credit = rec.a("artist-credit").orEmpty().mapNotNull { (it as? JsonObject)?.s("name") }
                credit.any { c -> artists.any { artistsMatch(c, it) || crossScriptArtistMatch(c, it) } }
            }.mapNotNull { it.s("id") }
    }.getOrDefault(emptyList())
}
