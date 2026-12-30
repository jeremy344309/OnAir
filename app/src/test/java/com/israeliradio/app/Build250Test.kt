package com.israeliradio.app

import com.israeliradio.app.tv.ChannelLists
import com.israeliradio.app.tv.ChannelMemory
import com.israeliradio.app.tv.LinkBook
import com.israeliradio.app.tv.LinkResult
import com.israeliradio.app.tv.LinkRound
import com.israeliradio.app.tv.LinkState
import com.israeliradio.app.tv.M3uReader
import com.israeliradio.app.tv.Tried
import com.israeliradio.app.tv.TvBrowse
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.TvFilter
import com.israeliradio.app.tv.TvOrder
import com.israeliradio.app.tv.TvPrefs
import com.israeliradio.app.tv.TvQuality
import com.israeliradio.app.tv.TvRepository
import com.israeliradio.app.tv.TvSort
import com.israeliradio.app.tv.TvSource
import com.israeliradio.app.tv.fallbackOrder
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.5.0: the order of channels, picture quality, and a channel check that isn't fooled by a missing connection. */
class Build250Test {
    private fun ch(id: String, name: String = id, country: String? = "IL", number: Int? = null, guide: String? = null, links: Int = 1) =
        TvChannel(id, number, name, guide, sources = (0 until links).map { TvSource("https://s$it.example/$id.m3u8") }, country = country, category = "general")

    // ---------------------------------------------------------------- order

    private val some = listOf(ch("k", "Kite", "FR", 3), ch("n14", number = 14), ch("w", "World", "INT"), ch("n11", number = 11), ch("none", "Anchor"), ch("u", "Buoy", "US", 1), ch("lost", "Lost", null), ch("n12", number = 12), ch("b", "Boat", "BE", 9))

    @Test fun channelsStandByNumber() {
        assertEquals(listOf("n11", "n12", "n14", "none", "b", "k", "u", "w", "lost"), TvRepository.visible(some, TvPrefs()).map { it.id })
        // The phone's own country comes right after Israel.
        assertEquals(listOf("n11", "n12", "n14", "none", "u", "b", "k", "w", "lost"), TvRepository.visible(some, TvPrefs(), TvOrder("US")).map { it.id })
        assertEquals(listOf("none", "n11", "n12", "n14"), TvRepository.visible(some, TvPrefs(sort = TvSort.NAME)).filter { it.country == "IL" }.map { it.id })
    }

    @Test fun anOrderMadeByHandStays() {
        val p = Json { ignoreUnknownKeys = true }.decodeFromString(TvPrefs.serializer(), """{"order":["n14","n11"]}""")
        assertNull(p.sort); assertEquals(TvSort.OWN, p.sorting)
        assertEquals(listOf("n14", "n11"), TvRepository.visible(some, p).map { it.id }.filter { it == "n14" || it == "n11" })
        assertEquals(TvSort.NUMBER, TvPrefs().sorting); assertEquals(TvSort.NUMBER, p.copy(sort = TvSort.NUMBER).sorting)
        // An order this version doesn't know is no reason to lose everything else.
        val later = Json { ignoreUnknownKeys = true; coerceInputValues = true }.decodeFromString(TvPrefs.serializer(), """{"sort":"BY_COLOR","favorites":["a"]}"""); assertEquals(listOf("a"), later.favorites); assertNull(later.sort)
    }

    @Test fun thousandsAreSortedQuickly() {
        val codes = listOf("IL", "US", "FR", "DE", "GB", "BR", "JP", "IN"); val l = (0 until 5_000).map { ch("c$it", "Channel ${it * 7919 % 5000}", codes[it % 8], if (it % 3 == 0) null else 5_000 - it) }
        for (s in TvSort.entries) TvRepository.visible(l, TvPrefs(sort = s, order = listOf("c1")))
        val t = System.nanoTime(); for (s in TvSort.entries) TvRepository.visible(l, TvPrefs(sort = s, order = listOf("c1"))); val ms = (System.nanoTime() - t) / 1e6; assertTrue("took $ms ms", ms < 900)
    }

    // ---------------------------------------------------------------- quality

    @Test fun qualityIsReadFromTheList() {
        val raw = M3uReader.parse("#EXTM3U\n#EXTINF:-1 x-quality=\"1080\",One\nhttps://a.example/1.m3u8\n#EXTINF:-1 tvg-quality=\"FHD\",Two\nhttps://a.example/2.m3u8\n#EXTINF:-1 resolution=\"3840x2160\",Three\nhttps://a.example/3.m3u8\n#EXTINF:-1,Four HD\nhttps://a.example/4.m3u8\n#EXTINF:-1,Five\nhttps://a.example/5.m3u8\n")
        assertEquals(listOf(1080, 1080, 2160, null, null), raw.channels.map { it.quality })
        val c = M3uReader.channels(raw.channels); assertEquals(listOf(1080, 1080, 2160, 720, null), c.map { TvQuality.of(it.sources[0], it.name, null, null) })
        assertEquals(2160, TvQuality.inName("Harbor 4K")); assertEquals(1080, TvQuality.inName("Harbor (1080p)")); assertEquals(2160, TvQuality.inName("הנמל UHD")); assertNull(TvQuality.inName("HDtown 720 AM")); assertEquals(480, TvQuality.inName("Harbor SD"))
        assertEquals("4K", TvQuality.badge(2160)); assertEquals("FHD", TvQuality.badge(804)); assertEquals("HD", TvQuality.badge(720)); assertNull(TvQuality.badge(576)); assertNull(TvQuality.badge(null))
        // What was found counts more than what the list says, and a slow evening doesn't make a channel worse than it is.
        assertEquals(720, TvQuality.of(TvSource("u", quality = 1080), "x 4K", 720, 480))
    }

    @Test fun filteredByPicture() {
        val pic = mapOf("k" to 1080, "n14" to 2160, "n11" to 720, "u" to 576)
        val b = TvBrowse(some, TvFilter(picture = TvQuality.FULL_HD), picture = pic); assertEquals(listOf("k", "n14"), b.shown.map { it.id }); assertEquals(5, b.unknownPicture)
        assertEquals(listOf("n14"), TvBrowse(some, TvFilter(picture = TvQuality.UHD), picture = pic).shown.map { it.id }); assertEquals(0, TvBrowse(some, picture = pic).unknownPicture); assertTrue(TvFilter(picture = 720).active)
    }

    // ---------------------------------------------------------------- the check

    private fun round(net: () -> Boolean, dead: Set<String> = emptySet(), log: MutableList<String> = ArrayList(), many: Set<String> = emptySet(), after: (Int) -> Unit = {}): LinkRound<String> { var n = 0
        return LinkRound({ it.substringBefore('/') }, { it.substringBefore('/') }, waitMs = 5, patienceMs = 400, restMs = 5, control = { net() }) { l -> synchronized(log) { log += l; after(++n) }; when { !net() -> Tried.Silence(); l in many -> Tried.NotNow(); l in dead -> Tried.Silence(l.startsWith("nowhere")); else -> Tried.Fine(720) } } }

    @Test fun withoutInternetNothingIsDead() = runBlocking {
        var up = true; val got = java.util.concurrent.ConcurrentHashMap<String, Tried>(); val links = (0 until 200).map { "s${it % 40}/$it" }; var waited = 0
        // The connection goes away after 60 links and comes back a while later.
        val r = round({ up }, after = { if (it == 60) { up = false; Thread { Thread.sleep(120); up = true }.start() } })
        r.run(links, onWait = { if (it) waited++ }) { l, t -> got[l] = t }
        assertEquals(200, got.size); assertTrue("dead: ${got.filterValues { it !is Tried.Fine }}", got.values.all { it is Tried.Fine }); assertTrue(waited >= 1)
    }

    @Test fun deadLinksAreFound() = runBlocking {
        val dead = setOf("s1/1", "s2/2", "s3/3", "s4/4", "s5/5", "s6/6", "s7/7"); val got = HashMap<String, Tried>(); val log = ArrayList<String>()
        round({ true }, dead + (0 until 40).map { "nowhere/$it" } + "s9/x", log).run((0 until 60).map { "s${it % 12}/$it" } + (0 until 40).map { "nowhere/$it" } + "s9/x") { l, t -> got[l] = t }
        assertEquals(dead + (0 until 40).map { "nowhere/$it" } + "s9/x", got.filterValues { it is Tried.Bad }.keys)
        // A website that isn't there isn't asked forty times.
        assertTrue("asked ${log.count { it.startsWith("nowhere") }} times", log.count { it.startsWith("nowhere") } < 20)
    }

    @Test fun aShortHoleInTheConnectionKillsNothing() = runBlocking {
        // Eight links are silent the first time, although the address that is always there answers again right after.
        val got = HashMap<String, Tried>(); val asked = java.util.concurrent.ConcurrentHashMap<String, Int>(); val links = (0 until 40).map { "s$it/$it" }
        LinkRound<String>({ it.substringBefore('/') }, { it.substringBefore('/') }, waitMs = 5, patienceMs = 400, control = { true }) { l -> if (asked.merge(l, 1, Int::plus) == 1 && l in links.take(8)) Tried.Silence() else Tried.Fine(720) }.run(links) { l, t -> got[l] = t }
        assertEquals(40, got.size); assertTrue(got.values.all { it is Tried.Fine }); assertEquals(48, asked.values.sum())
        // Without a connection no website is found either: that is no answer about the channel.
        val gone = HashMap<String, Tried>(); asked.clear(); val one = (0 until 40).map { "one/$it" }
        LinkRound<String>({ it }, { it.substringBefore('/') }, waitMs = 5, control = { true }) { l -> if (asked.merge(l, 1, Int::plus) == 1 && l in one.take(8)) Tried.Silence(true) else Tried.Fine(720) }.run(one) { l, t -> gone[l] = t }
        assertEquals(40, gone.size); assertTrue(gone.values.all { it is Tried.Fine })
        // Addresses nobody can read have nothing to do with each other.
        val odd = HashMap<String, Tried>(); LinkRound<String>({ it }, { "?" }, waitMs = 5, control = { true }) { l -> if (l.startsWith("gone")) Tried.Silence(true) else Tried.Fine(null) }.run((0 until 6).map { "gone$it" } + (0 until 6).map { "fine$it" }) { l, t -> odd[l] = t }
        assertEquals(6, odd.values.count { it is Tried.Fine })
    }

    @Test fun aWebsiteThatIsAskedTooOftenIsLeftAlone() = runBlocking {
        val log = ArrayList<String>(); val got = HashMap<String, Tried>(); val busy = (0 until 20).map { "busy/$it" }
        round({ true }, log = log, many = busy.toSet()).run(busy + "s/1") { l, t -> got[l] = t }
        assertTrue(got.filterKeys { it in busy }.values.all { it is Tried.NotNow }); assertEquals(6, log.count { it in busy }); assertTrue(got["s/1"] is Tried.Fine)
    }

    @Test fun itStopsWhenTheInternetStaysAway() = runBlocking {
        val got = HashMap<String, Tried>()
        assertTrue(runCatching { round({ false }).run((0 until 30).map { "s$it/$it" }) { l, t -> got[l] = t } }.exceptionOrNull() is LinkRound.Offline); assertTrue(got.isEmpty())
    }

    @Test fun deadLinksComeLast() {
        val c = ch("a", links = 4); val book = LinkBook(null); val now = System.currentTimeMillis()
        book.put(mapOf(book.key(c.sources[0]) to LinkState(false, LinkResult.Why.NOT_THERE, null, now), book.key(c.sources[1]) to LinkState(false, LinkResult.Why.NOT_THERE, null, now - LinkBook.STALE_MS - 1)))
        assertEquals(1, LinkBook.first(c, now) { book[it] }) // (An old answer says nothing any more.)
        assertEquals(listOf(1, 2, 3, 0), fallbackOrder(c.sources, 1) { LinkBook.dead(book[c.sources[it]], now) })
        assertTrue(book.played(c.sources[0])); assertEquals(0, LinkBook.first(c, now) { book[it] }); assertFalse(book.played(c.sources[2]))
        assertTrue(LinkBook.silent(listOf(c), book.data.value.links, book::key).isEmpty())
        book.put(c.sources.associate { book.key(it) to LinkState(false, LinkResult.Why.REFUSED, null, now) }); assertEquals(setOf("a"), LinkBook.silent(listOf(c, ch("b")), book.data.value.links, book::key))
        assertTrue(book.keep(setOf(book.key(c.sources[0])))); assertEquals(1, book.data.value.links.size); assertFalse(book.keep(setOf(book.key(c.sources[0]))))
    }

    @Test fun aCheckThatAndroidCutOffIsForgotten() {
        val bad = TvPrefs(silent = setOf("a", "b", "c"), checkedAt = 5, checkedCount = 4, filter = TvFilter(answering = true)); val p = bad.withoutBadCheck()
        assertTrue(p.silent.isEmpty()); assertEquals(0L, p.checkedAt); assertFalse(p.filter.answering)
        val fine = bad.copy(checkedCount = 10); assertEquals(fine, fine.withoutBadCheck())
    }

    // ---------------------------------------------------------------- a new copy of a list

    @Test fun aQualityWordIsNoNewChannel() {
        val old = listOf(ch("a", "Harbor", "IL"), ch("b", "Kite HD", "FR"), ch("c", "Twin", "FR"), ch("d", "Gone", "FR"))
        val new = listOf(ch("x", "Harbor FHD", null), ch("y", "Kite", "FR"), ch("z1", "Twin", "BE"), ch("z2", "Twin", "FR"))
        val c = ChannelLists.carry(listOf(old), new, emptySet(), "L"); assertEquals(listOf("a", "b", "z1", "c"), c.channels.map { it.id })
        assertEquals(listOf("d"), ChannelLists.difference(old, c.channels).gone.map { it.id })
    }

    @Test fun guideIdsAreFoundWhateverTheirLetters() {
        val guide = mapOf("Harbor.IL" to listOf("Harbor"), "kite" to listOf("Kite TV")); val names = M3uReader.guideNames(guide)
        assertEquals("Harbor.IL", M3uReader.matchGuide(ch("a", guide = "harbor.il"), null, guide, names)); assertEquals("kite", M3uReader.matchGuide(ch("b", "Kite TV", guide = "nothing"), null, guide, names)); assertEquals("", ChannelMemory(guideId = "").guideId)
    }

    // ---------------------------------------------------------------- the radio's queue

    private fun st(id: String, vararg urls: String = arrayOf("https://r.example/$id")) = com.israeliradio.app.data.Station(id = id, name = id, streams = urls.toList())

    @Test fun previousAndNextGoThroughTheListYouChoseFrom() {
        val fav = listOf(st("a"), st("b")); val list = (1..120).map { st("s$it") }
        // A favorite: the favorites. Any other: its own list. None: the favorites come after it.
        assertEquals(listOf("a", "b"), com.israeliradio.app.playback.stationQueue(fav[1], fav, list + fav[1]).map { it.id })
        val q = com.israeliradio.app.playback.stationQueue(list[60], fav, list); assertEquals(50, q.size); assertTrue(list[59] in q && list[60] in q && list[61] in q)
        assertEquals(listOf("x", "a", "b"), com.israeliradio.app.playback.stationQueue(st("x"), fav, emptyList()).map { it.id })
        // The ends of a long list, a station twice, and one without a link.
        assertEquals("s1", com.israeliradio.app.playback.queueWindow(list, list[0]).first().id); assertEquals("s120", com.israeliradio.app.playback.queueWindow(list, list[119]).last().id)
        assertEquals(listOf("a", "c"), com.israeliradio.app.playback.queueWindow(listOf(st("a"), st("a"), com.israeliradio.app.data.Station(id = "b", name = "b", streams = emptyList()), st("c")), st("a")).map { it.id })
        assertTrue(com.israeliradio.app.playback.queueWindow(list, st("elsewhere")).isEmpty())
    }

    // ---------------------------------------------------------------- people

    @Test fun onePictureStandsForOnePerson() {
        val k = { u: String -> com.israeliradio.app.songinfo.PeopleLookup.pictureKey(u) }
        assertEquals(k("https://commons.wikimedia.org/wiki/Special:FilePath/Two%20Singers.jpg?width=400"), k("https://upload.wikimedia.org/wikipedia/commons/thumb/a/ab/Two_Singers.jpg/250px-Two_Singers.jpg"))
        assertEquals(k("https://e-cdns-images.dzcdn.net/images/artist/abc123/250x250.jpg"), k("https://e-cdns-images.dzcdn.net/images/artist/abc123/500x500.jpg"))
        assertFalse(k("https://upload.wikimedia.org/a/One.jpg") == k("https://upload.wikimedia.org/a/Two.jpg"))
        fun p(n: String, u: String?) = com.israeliradio.app.songinfo.SongPerson(n, info = com.israeliradio.app.songinfo.PersonInfo(query = n, found = true, imageUrl = u))
        val out = com.israeliradio.app.songinfo.PeopleLookup.onePictureEach(listOf(p("Noa", "https://x.example/1.jpg"), p("Tom", "https://x.example/1.jpg"), p("Dana", "https://x.example/2.jpg")))
        assertEquals(listOf("https://x.example/1.jpg", null, "https://x.example/2.jpg"), out.map { it.info?.imageUrl }); assertEquals(listOf("Noa", "Tom", "Dana"), out.map { it.name })
    }

    // ---------------------------------------------------------------- the moving picture finds the beat

    @Test fun beatsAreFound() {
        val b = com.israeliradio.app.ui.BeatFinder(); var hits = 0; var was = 0f
        // Two beats a second for ten seconds.
        for (i in 0 until 600) { val low = if (i % 30 < 3) .9f else .25f; val v = b.next(low, 1 / 60f); if (v == 1f && was < 1f) hits++; was = v }
        assertTrue("$hits", hits in 17..21)
        // An even hum has none.
        val h = com.israeliradio.app.ui.BeatFinder(); repeat(120) { h.next(.6f, 1 / 60f) }; for (i in 0 until 300) assertTrue(h.next(.6f, 1 / 60f) < .2f)
    }

    // ---------------------------------------------------------------- the device test tells the truth

    @Test fun softPicturesAndCutWordsAreProblems() {
        val all = listOf(2160, 1080, 720, 360)
        assertEquals(1080, com.israeliradio.app.check.bestFor(all, 1080)); assertEquals(2160, com.israeliradio.app.check.bestFor(all, 2160)); assertNull(com.israeliradio.app.check.bestFor(listOf(576), 1080)); assertEquals(1080, com.israeliradio.app.check.bestFor(listOf(1080, 2160), 720))
        assertTrue(com.israeliradio.app.check.tooSoft(360, all, 1080)); assertTrue(com.israeliradio.app.check.tooSoft(720, all, 1080)); assertFalse(com.israeliradio.app.check.tooSoft(1080, all, 2000)); assertFalse(com.israeliradio.app.check.tooSoft(576, listOf(576), 1080)); assertFalse(com.israeliradio.app.check.tooSoft(0, all, 1080))
        assertEquals(listOf("Stop recording"), com.israeliradio.app.check.ownCut(listOf("A very long song name", "Stop recording"), setOf("Stop recording", "Share")))
        // A folder called like something the app says is not covered; its other names are.
        val p = com.israeliradio.app.check.PrivateWords(listOf("tv.example.net"), listOf("Music", "2019", "Grandma sings"), listOf("Music", "Radio"))
        assertFalse(p.has("Music")); assertFalse(p.has("Born 2019")); assertTrue(p.has("Grandma sings")); assertTrue(p.has("on tv.example.net")); assertTrue(com.israeliradio.app.check.PrivateWords(emptyList(), listOf("0501234567")).has("0501234567"))
    }

    // ---------------------------------------------------------------- reasons in plain words

    @Test fun reasonsAreInPlainWords() {
        fun r(m: String?) = com.israeliradio.app.ui.plainReason(m)
        assertEquals(R.string.reason_no_internet, r("Unable to resolve host \"x\": No address associated with hostname")); assertEquals(R.string.reason_no_internet, r("timeout"))
        assertEquals(R.string.reason_storage, r("write failed: ENOSPC (No space left on device)")); assertEquals(R.string.reason_not_backup, r("not an OnAir backup file")); assertEquals(R.string.reason_newer, r("made by a newer version of OnAir: update the app first"))
        assertEquals(R.string.reason_server, r("HTTP 404")); assertEquals(R.string.reason_not_ours, r("signed with a different key")); assertEquals(R.string.reason_bad_file, r("incomplete download")); assertEquals(R.string.reason_format, r("This station sends something that can't be recorded")); assertEquals(R.string.reason_other, r(null))
    }

    /** A channel starts with what the connection was measured at the last time: a little less, within sensible limits. */
    @Test fun startsWithTheSpeedOfTheLastTime() {
        assertEquals(6_000_000L, com.israeliradio.app.tv.startSpeed(8_000_000)); assertEquals(600_000L, com.israeliradio.app.tv.startSpeed(90_000)); assertEquals(20_000_000L, com.israeliradio.app.tv.startSpeed(300_000_000))
    }
}
