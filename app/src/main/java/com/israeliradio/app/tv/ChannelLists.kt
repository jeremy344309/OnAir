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
    fun carry(replaced: List<List<TvChannel>>, new: List<TvChannel>, taken: Set<String>, listId: String): Carried {
        val old = replaced.flatten(); val inList = replaced.flatMapIndexed { n, l -> l.map { n } }
        val name = { c: TvChannel -> normalizeName(c.name) }
        val spare = { c: TvChannel -> if (c.backupOf != null || TvPlaces.isBackupGroup(c.group)) "b" else "m" }
        val keys: List<(TvChannel) -> String?> = listOf(
            { c -> spare(c) + "|" + name(c) + "|" + c.guideId.orEmpty().lowercase() + "|" + (c.number ?: "") },
            { c -> c.guideId?.let { spare(c) + "|" + name(c) + "|" + it.lowercase() } },
            { c -> c.number?.let { spare(c) + "|" + name(c) + "|" + it } },
            { c -> spare(c) + "|" + name(c) },
            // Another name for the same guide channel, or half of the name ("News 5 | חדשות 5" → "News 5").
            { c -> c.guideId?.let { spare(c) + "|g|" + it.lowercase() } },
            { c -> if (c.names.size > 1) spare(c) + "|h|" + normalizeName(c.names.first()) else if ('|' in c.name) null else spare(c) + "|h|" + normalizeName(c.name) },
            // The same name but for a quality word ("News 5 HD"), then the same name with another country beside it.
            { c -> Joined.withoutQuality(c.name).ifEmpty { null }?.let { spare(c) + "|q|" + it } },
            { c -> spare(c) + "|" + name(c) },
        )
        val from = arrayOfNulls<TvChannel>(new.size); val fromList = IntArray(new.size) { -1 }; val gone = LinkedHashSet(old.indices.toList())
        for ((level, k) in keys.withIndex()) {
            val open = HashMap<String, ArrayDeque<Int>>()
            for (i in gone) k(old[i])?.let { open.getOrPut(it) { ArrayDeque() }.addLast(i) }
            val asks = if (level >= 4) new.indices.filter { from[it] == null }.groupingBy { k(new[it]) }.eachCount() else emptyMap()
            for (i in new.indices) if (from[i] == null) {
                val key = k(new[i]) ?: continue; val l = open[key] ?: continue
                // (These two say less: only when there is no doubt on either side.)
                if (level >= 4 && (l.size != 1 || asks[key] != 1)) continue
                // Two channels of one name in two countries are two channels; one whose country nobody says may be either.
                fun fits(o: TvChannel) = level == keys.lastIndex || o.country == null || new[i].country == null || o.country == new[i].country
                val at = (l.firstOrNull { old[it].country != null && old[it].country == new[i].country } ?: l.firstOrNull { fits(old[it]) } ?: continue).also { l.remove(it) }
                from[i] = old[at]; fromList[i] = inList[at]; gone -= at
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
        // (Two channels of one name inside one list are two channels: nothing moves between them.)
        val kept = HashMap<String, ArrayList<Int>>(); out.indices.forEach { i -> if (from[i] != null) kept.getOrPut(spare(new[i]) + name(new[i])) { ArrayList() } += i }
        val renamed = gone.mapNotNull { i ->
            kept[spare(old[i]) + name(old[i])]?.firstOrNull { k -> fromList[k] != inList[i] && (old[i].country == null || out[k].country == null || old[i].country == out[k].country) }?.let { old[i].id to out[it].id }
        }.toMap()
        return Carried(out, renamed)
    }

    /** Your choices, with channels that go by another id now. */
    fun renamed(p: TvPrefs, to: Map<String, String>): TvPrefs {
        if (to.isEmpty()) return p
        fun List<String>.now() = map { to[it] ?: it }.distinct()
        val memory = LinkedHashMap(p.channels)
        for ((a, b) in to) memory.remove(a)?.let { was -> memory[b] = memory[b]?.let { combined(it, was) } ?: was }
        // A second copy was often hidden because it was one too many: the channel is hidden only when every copy was.
        val copies = to.entries.groupBy({ it.value }, { it.key })
        val hidden = p.hidden.filter { it !in to && it !in copies } + copies.filter { (b, l) -> b in p.hidden && l.all { it in p.hidden } }.keys
        return p.copy(
            favorites = p.favorites.now(), recent = p.recent.now(), hidden = hidden.toSet(), order = p.order.now(),
            channels = memory, last = p.last?.let { to[it] ?: it }, silent = p.silent.map { to[it] ?: it }.toSet(),
        )
    }

    /**
     * What is remembered for two entries that are one channel now, field by field: what you chose
     * counts, wherever it was chosen; [a] wins where both say something. What was only measured comes last.
     */
    fun combined(a: ChannelMemory, b: ChannelMemory) = ChannelMemory(
        audio = a.audio ?: b.audio, subtitles = a.subtitles ?: b.subtitles, size = if (a.size != PictureSize.FIT) a.size else b.size,
        seenHeight = a.seenHeight ?: b.seenHeight, seenBy = b.seenBy + a.seenBy, sound = a.sound ?: b.sound, link = a.link ?: b.link,
        guideId = a.guideId ?: b.guideId, country = a.country ?: b.country, category = a.category ?: b.category, language = a.language ?: b.language, delay = a.delay ?: b.delay,
    )

    /**
     * Your choices after a change of the lists is taken back: only what the change itself did to them
     * is undone; what you chose since stays.
     * @param before as they were before the change, [after] as the change left them, [now] as they are
     * @param to what the change renamed (old id → new id)
     */
    fun undone(before: TvPrefs, after: TvPrefs, now: TvPrefs, to: Map<String, String>): TvPrefs {
        val back = to.entries.groupBy({ it.value }, { it.key })
        /** What was taken out since, under the names of then. */
        fun gone(after: Collection<String>, now: Collection<String>): Set<String> = (after - now.toSet()).flatMapTo(HashSet()) { back[it].orEmpty() + it }
        fun list(b: List<String>, a: List<String>, n: List<String>): List<String> {
            if (n == a) return b
            val out = gone(a, n); val stay = b.filter { it !in out }
            // (Put into another order since: that order stays.)
            val place = n.withIndex().associate { it.value to it.index }; val moved = n.filter { it in a } != a.filter { it in n }
            return ((if (moved) stay.sortedBy { place[it] ?: place[to[it]] ?: n.size } else stay) + n.filter { it !in a }).distinct()
        }
        fun set(b: Set<String>, a: Set<String>, n: Set<String>): Set<String> = if (n == a) b else list(b.toList(), a.toList(), n.toList()).toSet()
        val memory = LinkedHashMap<String, ChannelMemory>()
        for ((id, m) in before.channels) if (now.channels[to[id] ?: id] == after.channels[to[id] ?: id]) memory[id] = m
        for ((id, m) in now.channels) if (m != after.channels[id]) memory[id] = m else if (id !in before.channels && id !in back) memory[id] = m
        return now.copy(
            favorites = list(before.favorites, after.favorites, now.favorites), hidden = set(before.hidden, after.hidden, now.hidden), silent = set(before.silent, after.silent, now.silent),
            recent = if (now.recent == after.recent) before.recent else (now.recent.filter { it !in after.recent } + before.recent).distinct().take(20),
            order = if (now.order == after.order) before.order else now.order, last = if (now.last == after.last) before.last else now.last, channels = memory,
        )
    }

    /** What a new copy of a list would change. */
    class Difference(val kept: Int, val added: List<TvChannel>, val gone: List<TvChannel>)

    /** @param twins second copies of channels that stay: those aren't gone */
    fun difference(old: List<TvChannel>, new: List<TvChannel>, twins: Set<String> = emptySet()): Difference {
        val was = old.filter { it.backupOf == null }.associateBy { it.id }; val now = new.filter { it.backupOf == null }
        val ids = now.map { it.id }.toSet()
        return Difference(now.count { it.id in was }, now.filter { it.id !in was }, was.values.filter { it.id !in ids && it.id !in twins })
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
        // A new address for a list you had: only offered, never assumed (see [sure]).
        val links = if (files.isEmpty()) lists.filter { it.url != null }.map { it to overlap(it.channels, new) }.filter { (_, o) -> o >= MOST } else emptyList()
        return (files + links).sortedByDescending { (l, o) -> l.channels.size * o }.map { it.first }
    }
    /** Whether it surely is a new copy: from the same link, or among your files. */
    fun sure(replaced: List<TvList>, url: String?) = replaced.all { it.url == null || it.url == url }
    private const val MOST = .6f
    private const val SOME = .3f
}
