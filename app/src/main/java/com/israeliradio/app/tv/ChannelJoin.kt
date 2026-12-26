package com.israeliradio.app.tv

import com.israeliradio.app.songinfo.normalizeName

/**
 * One channel that is in several of your lists is shown once. The lists themselves stay as they are:
 * this says which of their entries belong together, what the one shown looks like, and how your
 * choices, which may be stored under any of the entries, read and are written.
 */
class Joined(
    /** Every list the answer was made from (to know whether it is the newest). */
    val of: List<TvList>,
    /** The channels, each once, in the lists' order. Your own corrections aren't in them yet. */
    val channels: List<TvChannel>,
    /** The ids of every channel that is in more than one list: the shown one first. */
    private val groups: Map<String, List<String>>,
) {
    /** A copy's id → the id it is shown under. (Channels that are only once aren't in it.) */
    private val to: Map<String, String> = HashMap<String, String>().apply { for ((shown, l) in groups) for (id in l) if (id != shown) put(id, shown) }

    /** The id this one is shown under. */
    fun shown(id: String): String = to[id] ?: id
    /** Every id that means the same channel, the shown one first. */
    fun copies(id: String): List<String> = shown(id).let { groups[it] ?: listOf(it) }
    /** Shown ids of the channels that are in more than one list. */
    val doubles: Set<String> get() = groups.keys
    override fun toString() = "Joined(${channels.size}, ${groups.size} in several)"

    private fun List<String>.once() = if (to.isEmpty()) this else map(::shown).distinct()
    /** Marks that only count when every copy has them. */
    private fun onEvery(marked: Set<String>): Set<String> {
        if (groups.isEmpty() || marked.isEmpty()) return marked
        val out = marked.filterTo(LinkedHashSet()) { it !in to && it !in groups }
        for ((shown, l) in groups) if (l.all { it in marked }) out += shown
        return out
    }

    /** Your choices as every page reads them: by the ids that are shown, each channel once. */
    fun view(p: TvPrefs): TvPrefs = if (groups.isEmpty()) p else p.copy(
        favorites = p.favorites.once(), recent = p.recent.once(), order = p.order.once(), hidden = onEvery(p.hidden), silent = onEvery(p.silent),
        last = p.last?.let(::shown), channels = memory(p.channels),
    )

    private fun memory(m: Map<String, ChannelMemory>): Map<String, ChannelMemory> {
        if (m.keys.none { it in to || it in groups }) return m
        val out = LinkedHashMap<String, ChannelMemory>()
        for ((id, x) in m) if (id !in to && id !in groups) out[id] = x
        for (shown in groups.keys) ofAll(m, shown)?.let { out[shown] = it }
        return out
    }
    private fun ofAll(m: Map<String, ChannelMemory>, shown: String): ChannelMemory? = copies(shown).mapNotNull { m[it] }.reduceOrNull { a, b -> ChannelLists.combined(a, b) }

    fun memory(p: TvPrefs, id: String): ChannelMemory = ofAll(p.channels, shown(id)) ?: ChannelMemory()

    // ---- writing: each one leaves no old copy behind that would bring a choice back

    fun toggleFavorite(p: TvPrefs, id: String): TvPrefs {
        val all = copies(id)
        return p.copy(favorites = if (p.favorites.any { it in all }) p.favorites - all.toSet() else p.favorites + shown(id))
    }
    fun hide(p: TvPrefs, id: String, on: Boolean): TvPrefs = p.copy(hidden = if (on) p.hidden + copies(id) else p.hidden - copies(id).toSet())
    fun watched(p: TvPrefs, id: String): TvPrefs = p.copy(last = shown(id), recent = (listOf(shown(id)) + (p.recent - copies(id).toSet()).once()).take(20))
    fun remember(p: TvPrefs, id: String, block: (ChannelMemory) -> ChannelMemory): TvPrefs = p.copy(channels = p.channels - copies(id).toSet() + (shown(id) to block(memory(p, id))))
    /** [about]: the channels that were checked; [silent]: those of them that didn't answer. */
    fun checked(p: TvPrefs, about: Set<String>, silent: Set<String>): Set<String> = p.silent - about.flatMap(::copies).toSet() + silent.flatMap(::copies)

    /**
     * The same choices said once: what several copies hold is put together under the shown one, and a
     * mark is on every copy or on none. (A mark on one copy only, from before lists were joined, hides
     * nothing now; left lying there it would hide the channel as soon as its lists change.)
     */
    fun tidy(p: TvPrefs): TvPrefs = if (groups.isEmpty()) p else view(p).let { v -> v.copy(hidden = everywhere(v.hidden), silent = everywhere(v.silent)) }
    private fun everywhere(shown: Set<String>): Set<String> = shown.flatMapTo(LinkedHashSet()) { groups[it] ?: listOf(it) }

    /**
     * Choices that come from elsewhere: a backup without its lists, or lists that were removed and are
     * added again. An id no list has means the one channel whose id differs only in the part that tells
     * two lists apart. A hidden mark is all there is to go by then: it counts for every copy.
     * @param among only ids of these channels may be meant (null: any)
     */
    fun adopt(p: TvPrefs, among: Set<String>? = null): TvPrefs {
        val there = of.flatMapTo(HashSet()) { l -> l.channels.map { it.id } }
        val lost = (p.favorites + p.recent + p.order + p.hidden + p.silent + p.channels.keys + listOfNotNull(p.last)).filterTo(LinkedHashSet()) { it !in there }
        val by = if (lost.isEmpty()) emptyMap() else there.filter { among == null || it in among }.groupBy(::bare) { shown(it) }.mapValues { it.value.distinct().singleOrNull() }
        val to = HashMap<String, String>(); for (id in lost) by[bare(id)]?.let { to[id] = it }
        fun marks(m: Set<String>): Set<String> = m.filterTo(LinkedHashSet()) { it !in to && (among != null || it !in there) } + everywhere(m.mapNotNullTo(LinkedHashSet()) { to[it] ?: it.takeIf { among == null && it in there }?.let(::shown) })
        return ChannelLists.renamed(p, to).copy(hidden = marks(p.hidden), silent = marks(p.silent))
    }

    companion object {
        val NONE = Joined(emptyList(), emptyList(), emptyMap())
        private val OF_LIST = Regex("@l[a-z0-9]+(-\\d+)?$")
        /** An id without the part that tells the same name in two lists apart. */
        private fun bare(id: String) = id.replace(OF_LIST, "")
        private val QUALITY = setOf("sd", "hd", "fhd", "uhd", "4k", "1080p", "720p", "hevc", "h265")

        /** A name to compare by. "Harbor 5+" is another channel than "Harbor 5". Empty: nothing to go by. */
        internal fun plain(name: String): String = normalizeName(if ('+' in name) name.replace("+", " plus ") else name)
        /** The name without a quality word at its end, each side of "English | עברית" by itself. */
        internal fun withoutQuality(name: String): String = name.split('|').map { s ->
            val w = plain(s).split(' ').filter { it.isNotEmpty() }
            w.dropLastWhile { it in QUALITY }.ifEmpty { w }.joinToString(" ")
        }.filter { it.isNotEmpty() }.joinToString("|")

        private class Entry(val c: TvChannel, val list: Int, /** the country you gave this very entry */ val own: String?) {
            val name = plain(c.name)
            private val kind = if (c.backupOf != null || TvPlaces.isBackupGroup(c.group)) "b|" else "m|"
            private val guide = c.guideId?.trim()?.lowercase()?.ifEmpty { null }
            /** From the surest to the least sure; null: can't be told by this. */
            val keys: Array<String?> = if (name.isEmpty()) arrayOfNulls(5) else arrayOf(
                if (guide != null && c.number != null) "$kind$name|$guide|${c.number}" else null,
                if (guide != null) "$kind$name|$guide" else null,
                if (c.number != null) "$kind$name|#${c.number}" else null,
                kind + name,
                if (guide != null) "$kind${withoutQuality(c.name)}|$guide" else null,
            )
        }
        private class Group(first: Entry) {
            val all = arrayListOf(first)
            var country: String? = first.c.country; var own: String? = first.own
            fun fits(e: Entry) = (country == null || e.c.country == null || country == e.c.country) && (own == null || e.own == null || own == e.own)
            fun add(e: Entry) { all += e; if (country == null) country = e.c.country; if (own == null) own = e.own }
        }

        /**
         * Joins entries of different lists that are surely the same channel: the same name (or the
         * same guide channel with a name that differs only in a quality word) and no two different
         * countries. At most one entry of each list goes into a channel; where two would do, none does.
         * @param choices to keep apart two entries that you gave different countries yourself
         */
        fun of(lists: List<TvList>, choices: Map<String, ChannelMemory> = emptyMap()): Joined {
            if (lists.size < 2) return Joined(lists, lists.flatMap { it.channels }.distinctBy { it.id }, emptyMap())
            val groups = ArrayList<Group>(); val seen = HashSet<String>()
            for ((n, list) in lists.withIndex()) {
                val mine = list.channels.filter { seen.add(it.id) }.map { Entry(it, n, choices[it.id]?.country?.ifEmpty { null }) }
                val home = arrayOfNulls<Group>(mine.size)
                if (n > 0) {
                    val taken = HashSet<Group>()
                    for (level in 0..4) {
                        val open = HashMap<String, ArrayList<Group>>()
                        for (g in groups) if (g !in taken) for (k in g.all.mapNotNullTo(LinkedHashSet()) { it.keys[level] }) open.getOrPut(k) { ArrayList(1) } += g
                        val asks = HashMap<String, ArrayList<Entry>>()
                        for (i in mine.indices) if (home[i] == null) mine[i].keys[level]?.let { asks.getOrPut(it) { ArrayList(1) } += mine[i] }
                        for (i in mine.indices) if (home[i] == null) {
                            val e = mine[i]; val k = e.keys[level] ?: continue
                            val g = open[k]?.filter { it.fits(e) }?.singleOrNull() ?: continue
                            // (Two of this list's own entries could be it: then it isn't clear which.)
                            if (asks.getValue(k).count { g.fits(it) } != 1) continue
                            home[i] = g; taken += g
                        }
                    }
                }
                for (i in mine.indices) { val g = home[i]; if (g == null) groups += Group(mine[i]) else g.add(mine[i]) }
            }
            val several = LinkedHashMap<String, List<String>>()
            for (g in groups) if (g.all.size > 1) several[g.all[0].c.id] = g.all.map { it.c.id }
            if (several.isEmpty()) return Joined(lists, groups.map { it.all[0].c }, emptyMap())
            val to = HashMap<String, String>(); for ((s, l) in several) for (id in l) to[id] = s
            return Joined(lists, groups.map { g ->
                val c = if (g.all.size == 1) g.all[0].c else one(g.all.sortedByDescending { it.list }.sortedByDescending { lists[it.list].updatedAt }.map { it.c }, g.all[0].c.id)
                if (c.backupOf != null && c.backupOf in to) c.copy(backupOf = to[c.backupOf]) else c
            }, several)
        }

        /** One channel out of its copies, the newest list's first: that one speaks, the others fill gaps and add their links. */
        private fun one(l: List<TvChannel>, id: String): TvChannel {
            fun <T> first(f: (TvChannel) -> T?): T? = l.firstNotNullOfOrNull(f)
            val logo = first { it.logo }; val placed = l.firstOrNull { it.category != null }
            return l[0].copy(
                id = id, number = first { it.number }, guideId = first { it.guideId }, logo = logo,
                logo2 = first { it.logo2 } ?: l.mapNotNull { it.logo }.firstOrNull { it != logo },
                country = first { it.country }, category = placed?.category, sub = placed?.sub, languages = l.firstOrNull { it.languages.isNotEmpty() }?.languages.orEmpty(),
                sources = l.flatMap { it.sources }.groupBy { it.url }.values.map { s -> if (s.size == 1 || s[0].quality != null) s[0] else s[0].copy(quality = s.firstNotNullOfOrNull { it.quality }) }.sortedBy { it.special }, backupOf = first { it.backupOf },
            )
        }

        /**
         * What a change of the lists does to the ids your choices are stored under.
         * @param renamed ids that mean another entry now (from [ChannelLists.carry])
         * @return an id that is gone → the id of a copy that is still there
         */
        fun moves(before: Joined, after: Joined, renamed: Map<String, String>): Map<String, String> {
            val there = after.of.flatMapTo(HashSet()) { l -> l.channels.map { it.id } }
            val out = LinkedHashMap<String, String>()
            for ((a, b) in renamed) out[a] = after.shown(b)
            for (l in before.of) for (c in l.channels) {
                if (c.id in there || c.id in out) continue
                (before.copies(c.id).firstOrNull { it in there } ?: before.copies(c.id).firstNotNullOfOrNull { renamed[it] })?.let { out[c.id] = after.shown(it) }
            }
            return out
        }

        /**
         * Your choices when the lists go back to [then]: only what the change did is taken back, and what
         * was chosen since goes over to the ids of then.
         * @param was your choices before the change (null: it didn't touch them); [left] as it left them
         *   (null: version 2.2.0 wrote this down and didn't say), with what it renamed ([to])
         */
        fun undone(then: Joined, current: Joined, now: TvPrefs, was: TvPrefs?, left: TvPrefs?, to: Map<String, String>): TvPrefs {
            val back = moves(current, then, emptyMap())
            if (was == null) return ChannelLists.renamed(current.tidy(now), back)
            if (left != null) return ChannelLists.renamed(ChannelLists.undone(was, left, now, to), back)
            val guess = moves(then, current, emptyMap())
            return ChannelLists.renamed(ChannelLists.undone(was, current.tidy(ChannelLists.renamed(was, guess)), current.tidy(now), guess), back)
        }

        /** Another copy of a channel you had hidden is hidden as well. */
        fun hideNewCopies(p: TvPrefs, before: Joined, after: Joined): TvPrefs {
            if (p.hidden.isEmpty()) return p
            val known = before.of.flatMapTo(HashSet()) { l -> l.channels.map { it.id } }
            val more = after.doubles.flatMap { s ->
                val (old, new) = after.copies(s).partition { it in known }
                if (new.isNotEmpty() && old.isNotEmpty() && old.all { it in p.hidden }) new else emptyList()
            }
            return if (more.isEmpty()) p else p.copy(hidden = p.hidden + more)
        }

        /** The channels that are in more than one list (backups aside), by their shown ids. */
        fun doublesIn(j: Joined): List<String> = j.doubles.let { d -> if (d.isEmpty()) emptyList() else j.channels.filter { it.id in d && it.backupOf == null && !TvPlaces.isBackupGroup(it.group) }.map { it.id } }

        /** Lists that hold nothing the newest one doesn't have: they can go without losing a channel. */
        fun olderLists(j: Joined): List<TvList> {
            val newest = j.of.maxByOrNull { it.updatedAt } ?: return emptyList()
            val has = newest.channels.flatMapTo(HashSet()) { j.copies(it.id) }
            return j.of.filter { l -> l.id != newest.id && l.channels.isNotEmpty() && l.channels.all { it.id in has || it.backupOf != null } }
        }
    }
}
