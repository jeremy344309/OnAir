package com.israeliradio.app.tv

import com.israeliradio.app.songinfo.normalizeName

/** Pure work on whole channel lists: lasting ids, and what a new copy of a list changes. */
object ChannelLists {
    /** Names and ids of the channels of the new list that were known before, and the old ids that now mean another one's. */
    class Carried(val channels: List<TvChannel>, /** an old id → the id that stands for the same channel now */ val renamed: Map<String, String>)

    /** One list's ids made different from [taken] (another list has the same names). Its backups follow. */
    fun unique(channels: List<TvChannel>, taken: Set<String>, listId: String): List<TvChannel> {
        val used = HashSet(taken); val to = HashMap<String, String>()
        for (c in channels) {
            var id = c.id; var n = 2
            if (id in used) id = c.id + "@" + listId
            while (!used.add(id)) id = c.id + "@" + listId + "-" + n++
            to[c.id] = id
        }
        return channels.map { c -> c.copy(id = to.getValue(c.id), backupOf = c.backupOf?.let { to[it] ?: it }) }
    }

    /**
     * Lists from before 2.2: the ids that were worked out at each start are written into the channels,
     * so favorites and everything else keep meaning the same channels.
     */
    fun withLastingIds(lists: List<TvList>): List<TvList> {
        val seen = HashSet<String>()
        return lists.map { l ->
            val to = HashMap<String, String>()
            // (Exactly the rule 2.1 used, also for a channel that has the id a third time.)
            for (c in l.channels) to[c.id] = if (seen.add(c.id)) c.id else (c.id + "@" + l.id).also { seen.add(it) }
            l.copy(channels = l.channels.map { c -> c.copy(id = to.getValue(c.id), backupOf = c.backupOf?.let { to[it] ?: it }) })
        }
    }

    /**
     * Gives the channels of a new copy the ids they had in [old] (the lists it replaces, the most
     * important first): by name, guide id and number together, then by fewer of them. A new channel
     * never gets the id of one that is gone.
     * @param taken ids of the lists that stay
     */
    fun carry(old: List<TvChannel>, new: List<TvChannel>, taken: Set<String>, listId: String): Carried {
        val name = { c: TvChannel -> normalizeName(c.name) }
        val spare = { c: TvChannel -> if (c.backupOf != null || TvPlaces.isBackupGroup(c.group)) "b" else "m" }
        val keys: List<(TvChannel) -> String?> = listOf(
            { c -> spare(c) + "|" + name(c) + "|" + c.guideId.orEmpty().lowercase() + "|" + (c.number ?: "") },
            { c -> c.guideId?.let { spare(c) + "|" + name(c) + "|" + it.lowercase() } },
            { c -> c.number?.let { spare(c) + "|" + name(c) + "|" + it } },
            { c -> spare(c) + "|" + name(c) },
            // Another name for the same guide channel, or half of the name ("News 5 | חדשות 5" → "News 5").
            { c -> c.guideId?.let { spare(c) + "|g|" + it.lowercase() } },
            { c -> spare(c) + "|h|" + normalizeName(c.names.first()) },
        )
        val from = arrayOfNulls<TvChannel>(new.size); val gone = LinkedHashSet(old.indices.toList())
        for ((level, k) in keys.withIndex()) {
            val open = HashMap<String, ArrayDeque<Int>>()
            for (i in gone) k(old[i])?.let { open.getOrPut(it) { ArrayDeque() }.addLast(i) }
            val asks = if (level >= 4) new.indices.filter { from[it] == null }.groupingBy { k(new[it]) }.eachCount() else emptyMap()
            for (i in new.indices) if (from[i] == null) {
                val key = k(new[i]) ?: continue; val l = open[key] ?: continue
                // (These two say less: only when there is no doubt on either side.)
                if (level >= 4 && (l.size != 1 || asks[key] != 1)) continue
                val at = l.removeFirstOrNull() ?: continue
                from[i] = old[at]; gone -= at
            }
        }
        val used = HashSet(taken); old.forEach { used += it.id }
        val to = HashMap<String, String>()
        val out = new.mapIndexed { i, c ->
            val id = from[i]?.id ?: run { var id = c.id; var n = 2; if (id in used) id = c.id + "@" + listId; while (id in used) id = c.id + "@" + listId + "-" + n++; id }
            used += id; to[c.id] = id
            c.copy(id = id)
        }.map { c -> c.copy(backupOf = c.backupOf?.let { to[it] ?: it }) }
        // The same channel in two of the lists that are replaced: what was chosen for the second copy goes over to the first.
        val kept = HashMap<String, String>(); out.forEachIndexed { i, c -> if (from[i] != null) kept.putIfAbsent(spare(new[i]) + name(new[i]), c.id) }
        val renamed = gone.mapNotNull { i -> kept[spare(old[i]) + name(old[i])]?.let { old[i].id to it } }.toMap()
        return Carried(out, renamed)
    }

    /** Your choices, with channels that go by another id now. */
    fun renamed(p: TvPrefs, to: Map<String, String>): TvPrefs {
        if (to.isEmpty()) return p
        fun List<String>.now() = map { to[it] ?: it }.distinct()
        val memory = LinkedHashMap(p.channels)
        for ((a, b) in to) memory.remove(a)?.let { memory.putIfAbsent(b, it) }
        return p.copy(
            favorites = p.favorites.now(), recent = p.recent.now(), hidden = p.hidden.map { to[it] ?: it }.toSet(), order = p.order.now(),
            channels = memory, last = p.last?.let { to[it] ?: it }, silent = p.silent.map { to[it] ?: it }.toSet(),
        )
    }

    /** What a new copy of a list would change. */
    class Difference(val kept: Int, val added: List<TvChannel>, val gone: List<TvChannel>)

    fun difference(old: List<TvChannel>, new: List<TvChannel>): Difference {
        val was = old.filter { it.backupOf == null }.associateBy { it.id }; val now = new.filter { it.backupOf == null }
        val ids = now.map { it.id }.toSet()
        return Difference(now.count { it.id in was }, now.filter { it.id !in was }, was.values.filter { it.id !in ids })
    }

    /** How many of [old]'s channels are (by name) in [new], 0..1. */
    fun overlap(old: List<TvChannel>, new: List<TvChannel>): Float {
        val main = old.filter { it.backupOf == null }; if (main.isEmpty()) return 0f
        val names = new.map { normalizeName(it.name) }.toSet() + new.mapNotNull { c -> c.names.firstOrNull()?.let { normalizeName(it) } }
        return main.count { c -> normalizeName(c.name) in names || normalizeName(c.names.first()) in names }.toFloat() / main.size
    }

    /**
     * The lists a new one takes the place of: one from the same link, and those of your files whose
     * channels are nearly all in it. The closest comes first.
     */
    fun replacedBy(lists: List<TvList>, new: List<TvChannel>, name: String, url: String?): List<TvList> {
        if (url != null) lists.firstOrNull { it.url == url }?.let { return listOf(it) }
        val files = lists.filter { it.url == null }.map { it to overlap(it.channels, new) }.filter { (l, o) -> o >= MOST || l.name == name && o >= SOME }
        return files.sortedByDescending { (l, o) -> l.channels.size * o }.map { it.first }
    }
    private const val MOST = .6f
    private const val SOME = .3f
}
