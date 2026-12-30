package com.israeliradio.app.tv

/** A country or a category with how many channels it has, and what's inside it. */
data class Place(val key: String, val count: Int, val inside: List<Place> = emptyList())

/**
 * The channels put in order for the TV pages of the phone and the TV box: filtered once, sorted once
 * into countries and categories, then only looked up.
 * @param channels the channels to show, in your order
 * @param scheduled ids of the channels a guide covers
 * @param silent ids of the channels that didn't answer in the last check
 * @param picture channel id → the height of its picture, as far as anyone knows
 */
class TvBrowse(val channels: List<TvChannel>, val filter: TvFilter = TvFilter(), scheduled: Set<String> = emptySet(), silent: Set<String> = emptySet(), picture: Map<String, Int> = emptyMap(), order: TvOrder = TvOrder()) {
    private val fitting = if (!filter.active) channels else channels.filter { c -> passes(c, filter, scheduled, silent) }
    val shown: List<TvChannel> = if (filter.picture == 0) fitting else fitting.filter { c -> picture[c.id]?.let { TvQuality.step(it) >= filter.picture } == true }
    /** Channels that fit everything else, but nobody knows how sharp their picture is: they are left out, and the pages say so. */
    val unknownPicture: Int = if (filter.picture == 0) 0 else fitting.count { it.id !in picture }
    private val placeOrder = Comparator<Place> { a, b -> order.countries.compare(a.key, b.key) }

    private val byCountry: Map<String, List<TvChannel>> = shown.groupBy { countryOf(it) }
    private val byCategory: Map<String, List<TvChannel>> = shown.groupBy { categoryOf(it) }

    /** Israel first, then your own country, then from A to Z ([TvOrder]). */
    val countries: List<Place> = byCountry.map { (k, v) -> Place(k, v.size, categoriesIn(v)) }.sortedWith(placeOrder)

    /** Known categories in one fixed order, then the list's own ones by name, then the rest. */
    val categories: List<Place> = categoriesIn(shown).map { p -> Place(p.key, p.count, countriesIn(byCategory.getValue(p.key))) }

    /** One country only (or none said): the first page goes straight to the categories. */
    val oneCountry: Boolean get() = countries.size <= 1
    val oneCategory: Boolean get() = categories.size <= 1

    /** Channels of a country and a category; null means all of them. */
    fun list(country: String?, category: String?, sub: String? = null, sports: SportShows = SportShows.NONE): List<TvChannel> = if (category == SPORTS && sub in Sports.KINDS) sports.list(list(country, null), sub!!) else when {
        country == null && category == null -> shown
        country == null -> byCategory[category].orEmpty()
        category == null -> byCountry[country].orEmpty()
        else -> byCountry[country].orEmpty().filter { categoryOf(it) == category }
    }.let { l -> if (sub == null) l else l.filter { it.sub.equals(sub, true) } }

    /** Parts of a category that are worth a choice of their own ("Soccer" in Sports). */
    fun subs(country: String?, category: String?, sports: SportShows = SportShows.NONE): List<Place> = if (category == null) emptyList() else list(country, category).let { l ->
        // Sports: each sport, also when it is on a channel that isn't about sports; then the list's own words for anything else.
        val kinds = if (category != SPORTS) emptyList() else { val n = list(country, null).flatMap { sports.kindsOf(it) }.groupingBy { it }.eachCount(); Sports.KINDS.mapNotNull { k -> n[k]?.let { Place(k, it) } } }
        kinds + l.filter { it.sub != null && (category != SPORTS || Sports.ofWord(it.sub, it.country) == null && it.sub !in Sports.KINDS) }.groupBy { it.sub!! }.map { (k, v) -> Place(k, v.size) }.filter { it.count < l.size }
    }

    private fun countriesIn(l: List<TvChannel>) = l.groupBy { countryOf(it) }.map { (k, v) -> Place(k, v.size) }.sortedWith(placeOrder)
    private fun categoriesIn(l: List<TvChannel>) = l.groupBy { categoryOf(it) }.map { (k, v) -> Place(k, v.size) }.sortedWith(CATEGORY_ORDER)

    companion object {
        const val SPORTS = "sports"
        /** "" stands for "no country said". */
        fun countryOf(c: TvChannel) = c.country.orEmpty()
        fun categoryOf(c: TvChannel) = c.category ?: TvPlaces.OTHER
        private val CATEGORY_ORDER = compareBy<Place>({ p -> TvPlaces.CATEGORIES.indexOf(p.key).let { if (it >= 0) it else if (p.key.isEmpty()) Int.MAX_VALUE else 1_000 } }, { it.key.lowercase() })

        fun passes(c: TvChannel, f: TvFilter, scheduled: Set<String>, silent: Set<String>): Boolean =
            (f.languages.isEmpty() || c.languages.any { it in f.languages }) && (!f.scheduled || c.id in scheduled) && (!f.answering || c.id !in silent) && (f.web == null || c.isWeb == f.web)

        /** The languages there are to choose from, the most common first; [first] (the app's own) before all. */
        fun languages(channels: List<TvChannel>, first: String? = null): List<String> {
            val n = channels.flatMap { it.languages.distinct() }.groupingBy { it }.eachCount()
            return n.keys.sortedWith(compareBy({ it != first }, { -n.getValue(it) }, { it }))
        }

        /** Channels whose number or name (in either language) fits what was typed. */
        fun search(channels: List<TvChannel>, q: String): List<TvChannel> {
            val t = q.trim(); if (t.isEmpty()) return emptyList()
            // "24": channel 24 and those from 240 on, then every channel with 24 in its name.
            val numbers = t.toIntOrNull()?.let { n -> channels.filter { it.number?.toString()?.startsWith(n.toString()) == true }.sortedBy { it.number != n } }.orEmpty()
            return (numbers + channels.filter { it.name.contains(t, true) }.sortedBy { c -> c.names.minOf { n -> n.indexOf(t, ignoreCase = true).let { if (it < 0) 99 else it } } }).distinctBy { it.id }
        }
    }
}

/** One guide's programmes for a channel. */
class GuideRows(val guide: String, val rank: Int, val programs: List<TvProgram>)

/**
 * Which guide speaks for a channel: first those that have a programme at [at], then the surest
 * match. Every page asks here, so all of them agree about what is on.
 */
fun chooseGuide(rows: List<GuideRows>, at: Long): GuideRows? =
    rows.filter { it.programs.isNotEmpty() }.minWithOrNull(compareBy({ g -> g.programs.none { it.on(at) } }, { it.rank }, { it.guide }))
