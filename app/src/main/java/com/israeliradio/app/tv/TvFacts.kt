package com.israeliradio.app.tv

import java.io.BufferedReader
import java.io.InputStream
import java.util.zip.GZIPInputStream

/** What the public table of TV channels says about one of them. */
data class ChannelFact(val id: String, val country: String?, val category: String?, val languages: List<String>, val logo: String?)

/**
 * The table in the app's assets (made from the public-domain iptv-org database by
 * tools/make_channel_facts.py). It is read once, from beginning to end, when a list is added; only the
 * lines that are asked for are kept.
 */
object TvFacts {
    const val ASSET = "tv/channel_facts.bin"

    /** A channel to look up. */
    class Want(val names: List<String>, val guideId: String?, val country: String?)

    private class Row(val c: List<String>) {
        val id get() = c[0]; val names get() = c[1].split(';'); val country get() = TvPlaces.code(c[2])
        fun fact(feed: String?): ChannelFact {
            // A feed of its own language comes before the main feed's.
            val own = feed?.let { f -> c[5].split(',').firstOrNull { it.substringBefore('=').equals(f, true) }?.substringAfter('=', "") }?.takeIf { it.isNotEmpty() }
            val category = c[3].split(';').mapNotNull { TvPlaces.category(it) }.let { l -> l.firstOrNull { it != "general" && it in TvPlaces.CATEGORIES } ?: l.firstOrNull { it in TvPlaces.CATEGORIES } }
            return ChannelFact(id, country, category, TvPlaces.languages(own ?: c[4]), c[6].ifBlank { null })
        }
    }

    private val QUALITY = Regex("(?i)\\s*\\b(hd|fhd|uhd|4k|sd|hevc)\\b\\s*$")
    /** Ways to write a name, the exact one first. */
    private fun keysOf(name: String): List<String> = listOf(name, name.replace(QUALITY, "")).map { TvPlaces.key(it) }.filter { it.length >= 2 }.distinct()

    fun open(input: InputStream): BufferedReader = GZIPInputStream(input, 64 * 1024).bufferedReader()

    /** The facts about each of [wanted], in the same order; null where the table has none or can't tell which. */
    fun find(table: Sequence<String>, wanted: List<Want>): List<ChannelFact?> {
        val ids = HashSet<String>(); val names = HashSet<String>()
        for (w in wanted) { w.guideId?.let { ids += it.substringBefore('@').lowercase() }; w.names.forEach { names += keysOf(it) } }
        val byId = HashMap<String, Row>(); val byName = HashMap<String, MutableList<Row>>()
        for (line in table) {
            val c = line.split('\t'); if (c.size < 7) continue
            val r = Row(c); val id = r.id.lowercase()
            if (id in ids) byId[id] = r
            for (n in r.names) { val k = TvPlaces.key(n); if (k in names) byName.getOrPut(k) { ArrayList(2) } += r }
        }
        return wanted.map { w ->
            val feed = w.guideId?.substringAfter('@', "")?.ifEmpty { null }
            (w.guideId?.let { byId[it.substringBefore('@').lowercase()] } ?: byName(w, byName))?.fact(feed)
        }
    }

    private fun byName(w: Want, table: Map<String, List<Row>>): Row? {
        for (n in w.names) for (k in keysOf(n)) {
            val hits = table[k].orEmpty().filter { w.country == null || w.country == TvPlaces.INTERNATIONAL || it.country == w.country }.distinctBy { it.id }
            if (hits.isEmpty()) continue
            val same = hits.filter { r -> r.names.any { it.equals(n.trim(), true) } }
            val one = same.singleOrNull() ?: if (same.isEmpty()) hits.singleOrNull() else null
            // Without a country only a telling name counts: "Channel 5" is many countries' channel.
            if (one != null && (w.country != null || k.length >= 6 && k.none { it.isDigit() })) return one
            return null
        }
        return null
    }

    /** Fills in country, category, languages and a spare logo, the list's own word first. */
    fun placed(channels: List<TvChannel>, raw: (TvChannel) -> RawPlace, table: Sequence<String>): List<TvChannel> {
        val said = channels.map { c ->
            val r = raw(c); val listed = TvPlaces.code(r.country)
            val g = TvPlaces.group(c.group, listed)
            Triple(r, g, listed ?: g.country ?: CountryPrefix.of(c.name).first)
        }
        val facts = find(table, channels.mapIndexed { i, c -> Want(c.names, c.guideId, said[i].third) })
        return channels.mapIndexed { i, c ->
            val (r, g, country) = said[i]; val f = facts[i]
            val home = country ?: f?.country ?: TvPlaces.countryOfId(c.guideId)
            c.copy(
                country = home, category = g.category ?: f?.category, sub = g.sub,
                languages = TvPlaces.languages(r.language).ifEmpty { f?.languages.orEmpty() }.ifEmpty { listOfNotNull(TvPlaces.languageInName(c.name)) }.ifEmpty { listOfNotNull(TvPlaces.mainLanguage(home)) },
                logo2 = f?.logo?.takeIf { it != c.logo },
            )
        }
    }

    /** What a list's own attributes say about a channel. */
    class RawPlace(val country: String?, val language: String?)
}
