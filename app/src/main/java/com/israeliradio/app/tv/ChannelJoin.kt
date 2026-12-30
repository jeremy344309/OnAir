package com.israeliradio.app.tv

import com.israeliradio.app.songinfo.hasHebrew
import com.israeliradio.app.songinfo.normalizeName

/**
 * One channel that is in several of your lists, or several times in one of them, is shown once, with every
 * link it has as a backup. The lists themselves stay as they are:
 * this says which of their entries belong together, what the one shown looks like, and how your
 * choices, which may be stored under any of the entries, read and are written.
 */
class Joined(
    /** Every list the answer was made from (to know whether it is the newest). */
    val of: List<TvList>,
    /** The channels, each once, in the lists' order. Your own corrections aren't in them yet. */
    val channels: List<TvChannel>,
    /** The ids of every channel that is there more than once: the shown one first. */
    private val groups: Map<String, List<String>>,
) {
    /** A copy's id → the id it is shown under. (Channels that are only once aren't in it.) */
    private val to: Map<String, String> = HashMap<String, String>().apply { for ((shown, l) in groups) for (id in l) if (id != shown) put(id, shown) }

    /** The id this one is shown under. */
    fun shown(id: String): String = to[id] ?: id
    /** Every id that means the same channel, the shown one first. */
    fun copies(id: String): List<String> = shown(id).let { groups[it] ?: listOf(it) }
    /** Shown ids of the channels that are there more than once (in several lists, or several times in one). */
    val doubles: Set<String> get() = groups.keys
    override fun toString() = "Joined(${channels.size}, ${groups.size} in several)"

    /** An entry's id → the place of its list. */
    private fun where(): Map<String, Int> = HashMap<String, Int>().apply { of.forEachIndexed { i, l -> l.channels.forEach { putIfAbsent(it.id, i) } } }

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

        private const val PICTURE = "sd|hd|fhd|uhd|4k|8k|full ?hd|ultra ?hd|2160p?|1080[pi]|720p|576[pi]|480[pi]|360p|hdr(?:10\\+?)?|hevc|h\\.?26[45]|x26[45]|avc|[2-6]0 ?fps"
        // ("Link TV" is a channel; "News 5 link 2" and "News 5 (alt)" are a second way to News 5.)
        private const val SPARE = "back-?up|spare|גיבוי"
        private const val SOURCE = "mirror|alt|alternative|source|server|link|מקור|שרת"
        // (Each word is told from the next by at least one sign between them: so it can only be read in one way, however long it is.)
        private const val NUMBERED = "(?:$SPARE|$SOURCE)(?:\\s*#?\\d+)?"
        private val IN_BRACKETS = Regex("(?i)[(\\[]\\s*(?:$PICTURE|$NUMBERED)(?:[\\s,/]+(?:$PICTURE|$NUMBERED))*\\s*[)\\]]")
        private val AT_THE_END = Regex("(?i)(?<=[\\p{L}\\p{N})+])[\\s\\-–_.:,]+(?:$PICTURE|(?:$SPARE)(?:\\s*#?\\d+)?|(?:$SOURCE)\\s*#?\\d+)$")
        private val ONLY_PICTURE = Regex("(?i)(?:$PICTURE)")
        /** A name without what it says at its end about the picture or that it is a spare. Never empty when the name isn't. */
        private fun stem(side: String): String {
            // (Small raised letters, as many lists write "HD", are ordinary ones here. A name longer than this isn't one.)
            val whole = side.take(200).let { s -> if (s.all { it < '\u0080' || it in 'א'..'ת' }) s else java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC) }
            var t = (if (whole.any { it == '(' || it == '[' }) whole.replace(IN_BRACKETS, " ") else whole).trim(); if (t.none { it.isLetterOrDigit() }) return whole.trim()
            while (true) { val n = AT_THE_END.find(t, (t.length - 40).coerceAtLeast(0))?.let { t.substring(0, it.range.first).trim() } ?: return t; if (n == t || n.none { it.isLetterOrDigit() }) return t; t = n }
        }

        /** What a name says: the country written before it ("US| Harbor", "UK: Harbor"), and what the channel is called in Latin and in Hebrew letters. */
        internal class Called(val country: String?, val latin: String?, val hebrew: String?) {
            val key: String get() = latin.orEmpty() + "|" + hebrew.orEmpty(); val empty get() = latin == null && hebrew == null
            /** The same name as far as both say it: one side alone isn't enough when the other one says something else. */
            fun same(o: Called) = (latin == null || o.latin == null || latin == o.latin) && (hebrew == null || o.hebrew == null || hebrew == o.hebrew) && (latin != null && latin == o.latin || hebrew != null && hebrew == o.hebrew)
        }
        private val GAP = Regex("(?<=\\p{L}) (?=\\d)")
        /** "Harbor5" and "Harbor 5" are written the same way. */
        private fun core(side: String) = plain(stem(side)).replace(GAP, "")
        /** (Asked several times for each name while lists are joined: remembered for the last ones.) */
        internal fun called(name: String): Called = names[name] ?: work(name).also { if (names.size > 20_000) names.clear(); names[name] = it }
        private val names = java.util.concurrent.ConcurrentHashMap<String, Called>()
        private fun work(name: String): Called {
            val (country, sides) = CountryPrefix.of(name.take(400)); val l = sides.filter { !ONLY_PICTURE.matches(it) }.ifEmpty { sides }
            fun part(hebrew: Boolean) = l.filter { hasHebrew(it) == hebrew }.map(::core).filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { null }
            return Called(country, part(false), part(true))
        }
        /** The name as it is shown when several entries are one channel. */
        internal fun shortName(name: String): String = name.split('|').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" | ") { stem(it).ifEmpty { it } }
        /** A guide id without what it says about the picture ("news5hd.il", "News5.il@HD" → "news5.il"). */
        private fun coreId(id: String?): String? = id?.trim()?.lowercase()?.let { if ('@' in it) it.replace(FEED, "") else it }?.ifEmpty { null }?.let { x -> val dot = x.lastIndexOf('.').takeIf { it > 0 } ?: x.length
            x.substring(0, dot).filter { it.isLetterOrDigit() || it == '+' }.let { n -> (ID_PICTURE.firstOrNull(n::endsWith)?.let(n::removeSuffix) ?: n).ifEmpty { n } } + x.substring(dot) }
        // ("news5.il@HD" is the same channel; "news5.il@Arabic" isn't.)
        private val ID_PICTURE = listOf("uhd", "fhd", "hd", "sd", "4k")
        private val FEED = Regex("@(?:sd|hd|fhd|uhd|4k)$")
        private fun digits(s: String) = s.filter { it.isDigit() } + if ("plus" in s) "+" else ""

        /** What two entries say about their place when it can't be one channel's: another part of a category, or another number in another group. */
        private fun elsewhere(a: TvChannel, b: TvChannel): Boolean {
            fun part(c: TvChannel) = c.sub?.takeIf { !ONLY_PICTURE.matches(it) }
            val x = part(a); val y = part(b); if (x != null && y != null && !x.equals(y, true)) return true
            // (Groups with names of their own, such as towns or shows: a "News" that is in "Movies" too is only listed carelessly.)
            fun own(c: TvChannel) = c.category?.takeIf { it !in TvPlaces.CATEGORIES }
            val g = own(a); val h = own(b); if (g != null && h != null && !g.equals(h, true)) return true
            return a.number != null && b.number != null && a.number != b.number && !a.group.equals(b.group, true)
        }

        /**
         * Entries of one list that are surely the same channel: the same name but for words about the picture or a
         * number of the source, and nothing that says otherwise (another country, another guide channel, another language,
         * another place in the list). Also the same guide channel when it has one name in Hebrew letters and one in Latin ones.
         * @return for each entry the place of the first entry of its channel
         */
        internal fun repeats(l: List<TvChannel>, own: (TvChannel) -> String? = { null }): IntArray {
            val first = IntArray(l.size) { it }; val byName = HashMap<String, ArrayList<Int>>(); val byGuide = HashMap<String, Int>()
            // What each channel's entries have said so far.
            class Known(var country: String?, var own: String?, var id: String?, var language: String?, var latin: String?, var hebrew: String?) { val name get() = Called(null, latin, hebrew) }
            val known = arrayOfNulls<Known>(l.size); val ids = l.map { coreId(it.guideId) }; val names = l.map { called(it.name) }
            // (An id with several names in one alphabet is only carelessly filled in: it says nothing.)
            val latin = HashMap<String, HashSet<String>>(); val hebrew = HashMap<String, HashSet<String>>()
            for (i in l.indices) ids[i]?.let { id -> names[i].latin?.let { latin.getOrPut(id) { HashSet(1) } += it }; names[i].hebrew?.let { hebrew.getOrPut(id) { HashSet(1) } += it } }
            val telling = ids.filterNotNullTo(HashSet()).filterTo(HashSet()) { latin[it]?.size == 1 && hebrew[it]?.size == 1 && digits(latin.getValue(it).first()) == digits(hebrew.getValue(it).first()) }
            for ((i, c) in l.withIndex()) {
                if (c.backupOf != null || TvPlaces.isBackupGroup(c.group)) continue
                val n = names[i]; if (n.empty) continue
                val mine = own(c); val lang = c.languages.firstOrNull(); val land = c.country ?: n.country; val id = ids[i]
                fun agrees(k: Known) = (k.country == null || land == null || k.country == land) && (k.own == null || mine == null || k.own == mine) && (k.language == null || lang == null || k.language == lang || k.id != null && k.id == id)
                fun fits(j: Int): Boolean { val k = known[j]!!; return k.name.same(n) && agrees(k) && (k.id == null || id == null || k.id == id) && (k.id != null && k.id == id || !elsewhere(l[j], c)) }
                val keys = listOfNotNull(n.latin?.let { "l$it" }, n.hebrew?.let { "h$it" })
                var at = keys.firstNotNullOfOrNull { byName[it]?.firstOrNull(::fits) } ?: -1
                if (at < 0 && id != null && id in telling) at = byGuide[id]?.takeIf { agrees(known[it]!!) } ?: -1
                if (at < 0) { known[i] = Known(land, mine, id, lang, n.latin, n.hebrew); keys.forEach { byName.getOrPut(it) { ArrayList(1) } += i }; if (id != null) byGuide.putIfAbsent(id, i) }
                else { first[i] = at; val k = known[at]!!; if (k.country == null) k.country = land; if (k.own == null) k.own = mine; if (k.id == null) k.id = id; if (k.language == null) k.language = lang; if (k.latin == null) k.latin = n.latin; if (k.hebrew == null) k.hebrew = n.hebrew; if (k.id != null) byGuide.putIfAbsent(k.id!!, at)
                    keys.forEach { x -> byName.getOrPut(x) { ArrayList(1) }.let { if (at !in it) it += at } } }
            }
            return first
        }

        /** An entry of a list, or several of the same list that are one channel ([more]). */
        private class Entry(val c: TvChannel, val list: Int, /** the country you gave this very entry */ val own: String?, val more: List<TvChannel> = emptyList()) {
            val name = plain(c.name); private val called = called(c.name); val country = c.country ?: called.country
            private val kind = if (c.backupOf != null || TvPlaces.isBackupGroup(c.group)) "b|" else "m|"
            private val guide = c.guideId?.trim()?.lowercase()?.ifEmpty { null }
            /** From the surest to the least sure; null: can't be told by this. */
            val keys: Array<String?> = if (name.isEmpty()) arrayOfNulls(6) else arrayOf(
                if (guide != null && c.number != null) "$kind$name|$guide|${c.number}" else null,
                if (guide != null) "$kind$name|$guide" else null,
                if (c.number != null) "$kind$name|#${c.number}" else null,
                kind + name,
                if (guide != null) "$kind${withoutQuality(c.name)}|$guide" else null,
                if (called.empty) null else "$kind~${called.key}",
            )
        }
        private class Group(first: Entry) {
            val all = arrayListOf(first)
            var country: String? = first.country; var own: String? = first.own
            val entries: List<TvChannel> get() = all.flatMap { listOf(it.c) + it.more }
            fun fits(e: Entry) = (country == null || e.country == null || country == e.country) && (own == null || e.own == null || own == e.own)
            fun add(e: Entry) { all += e; if (country == null) country = e.country; if (own == null) own = e.own }
        }

        /**
         * Joins entries that are surely the same channel. First inside each list ([repeats]); then across the lists: the same
         * name (or the same guide channel with a name that differs only in a quality word) and no two different
         * countries. At most one channel of each list goes into another list's; where two would do, none does.
         * @param choices to keep apart two entries that you gave different countries yourself
         */
        fun of(lists: List<TvList>, choices: Map<String, ChannelMemory> = emptyMap()): Joined {
            val groups = ArrayList<Group>(); val seen = HashSet<String>()
            for ((n, list) in lists.withIndex()) {
                val every = list.channels.filter { seen.add(it.id) }
                fun own(c: TvChannel) = choices[c.id]?.country?.ifEmpty { null }
                val same = repeats(every, ::own)
                val more = HashMap<Int, ArrayList<TvChannel>>(); for (i in same.indices) if (same[i] != i) more.getOrPut(same[i]) { ArrayList(1) } += every[i]
                val mine = every.indices.filter { same[it] == it }.map { i -> val l = more[i].orEmpty(); Entry(if (l.isEmpty()) every[i] else every[i].let { c -> c.copy(country = c.country ?: l.firstNotNullOfOrNull { it.country }) }, n, own(every[i]) ?: l.firstNotNullOfOrNull(::own), l) }
                val home = arrayOfNulls<Group>(mine.size)
                if (n > 0) {
                    val taken = HashSet<Group>()
                    for (level in 0..5) {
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
            for (g in groups) if (g.entries.size > 1) several[g.all[0].c.id] = g.entries.map { it.id }
            if (several.isEmpty()) return Joined(lists, groups.map { said(it.all[0].c) }, emptyMap())
            val to = HashMap<String, String>(); for ((s, l) in several) for (id in l) to[id] = s
            return Joined(lists, groups.map { g ->
                val c = if (g.entries.size == 1) g.all[0].c.let(::said) else one(g.all.sortedByDescending { it.list }.sortedByDescending { lists[it.list].updatedAt }.flatMap { listOf(it.c) + it.more }, g.all[0].c.id)
                if (c.backupOf != null && c.backupOf in to) c.copy(backupOf = to[c.backupOf]) else c
            }, several)
        }

        /** A channel with several links: its own name says how good the first one is, when the list doesn't. */
        private fun said(c: TvChannel): TvChannel = if (c.sources.size < 2 || c.sources[0].quality != null) c else TvQuality.inName(c.name)?.let { q -> c.copy(sources = listOf(c.sources[0].copy(quality = q)) + c.sources.drop(1)) } ?: c

        /** One channel out of its copies, the newest list's first: that one speaks, the others fill gaps and add their links. */
        private fun one(all: List<TvChannel>, id: String): TvChannel {
            fun <T> first(f: (TvChannel) -> T?): T? = all.firstNotNullOfOrNull(f)
            // (Each link keeps what its own entry said about the picture: "News 5 HD" and "News 5 SD" are one channel then.)
            val l = all.map { c -> val q = TvQuality.inName(c.name); if (q == null) c else c.copy(sources = c.sources.map { s -> if (s.quality != null) s else s.copy(quality = q) }) }
            // (Copies that are written differently: the name without what sets them apart. One in both languages says most.)
            val name = if (all.all { it.name == all[0].name }) all[0].name else (all.firstOrNull { c -> called(c.name).let { it.latin != null && it.hebrew != null } } ?: all[0]).name.let(::shortName)
            val logo = first { it.logo }; val placed = l.firstOrNull { it.category != null }
            return l[0].copy(
                id = id, name = name, number = first { it.number }, guideId = first { it.guideId }, logo = logo,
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
        fun doublesIn(j: Joined): List<String> = j.doubles.let { d -> if (d.isEmpty()) emptyList() else j.where().let { w -> j.channels.filter { it.id in d && it.backupOf == null && !TvPlaces.isBackupGroup(it.group) && j.copies(it.id).mapNotNullTo(HashSet()) { x -> w[x] }.size > 1 }.map { it.id } } }
        /** The channels that one list has several times, by their shown ids. */
        fun repeatedIn(j: Joined): List<String> = j.doubles.let { d -> if (d.isEmpty()) emptyList() else j.where().let { w -> j.channels.filter { it.id in d }.map { it.id }.filter { id -> j.copies(id).groupBy { x -> w[x] }.any { it.value.size > 1 } } } }

        /** Lists that hold nothing the newest one doesn't have: they can go without losing a channel. */
        fun olderLists(j: Joined): List<TvList> {
            val newest = j.of.maxByOrNull { it.updatedAt } ?: return emptyList()
            val has = newest.channels.flatMapTo(HashSet()) { j.copies(it.id) }
            return j.of.filter { l -> l.id != newest.id && l.channels.isNotEmpty() && l.channels.all { it.id in has || it.backupOf != null } }
        }
    }
}

/**
 * A country written before a channel's name, as many lists do: "US| Harbor", "UK: Harbor", "ישראל | הנמל".
 * Only the whole word counts, "TV" is never Tuvalu, and what lists also use for Arabic, Latin America, Africa and the Middle East is no country.
 * "Jordan | ירדן" is a name in two languages.
 */
internal object CountryPrefix {
    private val NONE = setOf("TV", "AR", "LA", "AF", "ME")
    private val COLON = Regex("^([A-Z]{2,3}) ?: ?(?=\\S)")
    private fun land(side: String): String? = if (side.length in 2..3) (if (side in NONE || side.any { it !in 'A'..'Z' }) null else TvPlaces.code(side)) else TvPlaces.country(side)
    private val cache = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** The country (null: none is written there), and the other sides of the name. */
    fun of(name: String): Pair<String?, List<String>> {
        val l = name.split('|').map { it.trim() }.filter { it.isNotEmpty() }
        if (l.size > 1 && (l[0].length <= 3 || l.drop(1).any { hasHebrew(it) == hasHebrew(l[0]) })) { val c = cache.getOrPut(l[0].take(40)) { land(l[0]).orEmpty() }.also { if (cache.size > 2_000) cache.clear() }; if (c.isNotEmpty()) return c to l.drop(1) }
        COLON.find(l.firstOrNull().orEmpty())?.let { m -> val c = land(m.groupValues[1]); if (c != null) return c to listOf(l[0].substring(m.range.last + 1).trim()) + l.drop(1) }
        return null to l
    }
}
