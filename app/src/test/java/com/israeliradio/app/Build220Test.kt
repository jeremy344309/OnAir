package com.israeliradio.app

import com.israeliradio.app.data.LocalFile
import com.israeliradio.app.data.LocalFiles
import com.israeliradio.app.data.PlayPosition
import com.israeliradio.app.data.PlaylistImport
import com.israeliradio.app.data.Positions
import com.israeliradio.app.playback.PlayReport
import com.israeliradio.app.playback.StreamInfo
import com.israeliradio.app.playback.StreamRecorder
import com.israeliradio.app.tv.ChannelLists
import com.israeliradio.app.tv.ChannelMemory
import com.israeliradio.app.tv.GuideRows
import com.israeliradio.app.tv.HlsText
import com.israeliradio.app.tv.M3uReader
import com.israeliradio.app.tv.SoundChoice
import com.israeliradio.app.tv.SoundVersion
import com.israeliradio.app.tv.TvBrowse
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.TvFacts
import com.israeliradio.app.tv.TvFilter
import com.israeliradio.app.tv.TvGuide
import com.israeliradio.app.tv.TvList
import com.israeliradio.app.tv.TvLog
import com.israeliradio.app.tv.TvPlaces
import com.israeliradio.app.tv.TvPrefs
import com.israeliradio.app.tv.TvProgram
import com.israeliradio.app.tv.TvRepository
import com.israeliradio.app.tv.TvSource
import com.israeliradio.app.tv.chooseGuide
import com.israeliradio.app.ui.LibraryPage
import com.israeliradio.app.ui.Tab
import com.israeliradio.app.ui.homeChannels
import com.israeliradio.app.ui.initials
import com.israeliradio.app.ui.placeCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/** Channel names and links here are invented. */
class Build220Test {
    // ---------------------------------------------------------------- groups, countries, languages

    @Test fun groupsOfBothListStyles() {
        val a = TvPlaces.group("Israel - Sports - Soccer")
        assertEquals("IL", a.country); assertEquals("sports", a.category); assertEquals("Soccer", a.sub); assertFalse(a.backup)
        assertEquals("GB", TvPlaces.group("United Kingdom - News").country); assertEquals("GB", TvPlaces.group("UK - News", "GB").country)
        val b = TvPlaces.group("Israel - Kids and education - Backups")
        assertEquals("kids", b.category); assertNull(b.sub); assertTrue(b.backup)
        // The older style: the group is the category, as it stands.
        val c = TvPlaces.group("US News"); assertNull(c.country); assertEquals("US News", c.category)
        assertEquals("Sports, Movies and Music", TvPlaces.group("Sports, Movies and Music").category)
        // A category never becomes a country, and one that has a dash in it stays whole.
        assertNull(TvPlaces.group("Sports - Soccer").country); assertEquals("Sports - Soccer", TvPlaces.group("Sports - Soccer").category)
        assertEquals("news", TvPlaces.group("חדשות").category); assertEquals("IL", TvPlaces.group("ישראל - סרטים").country); assertEquals("movies", TvPlaces.group("ישראל - סרטים").category)
        assertEquals("IL", TvPlaces.group("Israel backups").country)
        assertNull(TvPlaces.group(null).category); assertNull(TvPlaces.group("").country)
        assertEquals("INT", TvPlaces.group("International - Documentary").country)
    }

    @Test fun codesAndLanguages() {
        assertEquals("GB", TvPlaces.code("UK")); assertEquals("IL", TvPlaces.code("il")); assertEquals("US", TvPlaces.code("US;CA")); assertNull(TvPlaces.code("")); assertNull(TvPlaces.code("zz9"))
        assertEquals("he", TvPlaces.language("Hebrew")); assertEquals("he", TvPlaces.language("heb")); assertEquals("he", TvPlaces.language("iw")); assertEquals("he", TvPlaces.language("עברית")); assertNull(TvPlaces.language("nothing"))
        assertEquals(listOf("en", "es"), TvPlaces.languages("eng;spa"))
        assertEquals("ar", TvPlaces.languageInName("World Report (Arabic)")); assertNull(TvPlaces.languageInName("Frenchman's Bay TV"))
        assertEquals("IL", TvPlaces.countryOfId("harbor.il@HD")); assertNull(TvPlaces.countryOfId("kx901"))
    }

    private val table = listOf(
        "Harbor.il\tHarbor One;הנמל\tIL\tgeneral\theb\t\thttps://logos.example/h.png",
        "World.fr\tWorld Report\tFR\tnews\tfra\tEnglish=eng,Arabic=ara\t",
        "Channel5a.us\tChannel 5\tUS\tgeneral\teng\t\t", "Channel5b.uk\tChannel 5\tUK\tgeneral\teng\t\t",
        "Twin1.us\tTwin Peak\tUS\tmovies\teng\t\t", "Twin2.us\tTwin-Peak\tUS\tmovies\teng\t\t",
        "Same1.us\tSame\tUS\tmovies\teng\t\t", "Same2.us\tSame\tUS\tmovies\teng\t\t",
        "Kite.il\tKite Kids\tIL\tkids;animation\theb\t\t",
    )

    @Test fun factsByIdThenByName() {
        fun one(name: String, id: String? = null, country: String? = null) = TvFacts.find(table.asSequence(), listOf(TvFacts.Want(name.split(" | "), id, country)))[0]
        assertEquals(listOf("en"), one("x", "World.fr@English")!!.languages); assertEquals(listOf("fr"), one("x", "world.fr")!!.languages)
        assertEquals("Harbor.il", one("Harbor One | הנמל", null, "IL")!!.id); assertEquals("Kite.il", one("Kite Kids HD", null, "IL")!!.id); assertEquals("kids", one("Kite Kids", null, "IL")!!.category)
        assertEquals("Channel5b.uk", one("Channel 5", null, "GB")!!.id)
        // Several could be meant: the exact name wins, else none; a country never comes from a common name.
        assertEquals("Twin1.us", one("Twin Peak", null, "US")!!.id); assertNull(one("Same", null, "US")); assertNull(one("Channel 5")); assertNull(one("Harbor One", null, "US"))
    }

    @Test fun placesInOrderOfTrust() {
        val text = """#EXTM3U url-tvg="https://g.example/a.xml"
#EXTINF:-1 tvg-id="World.fr@Arabic" tvg-country="FR" group-title="France - News",World Report
https://a.example/1.m3u8
#EXTINF:-1 tvg-country="IL" tvg-language="Russian" group-title="Israel - General",Harbor One | הנמל
https://a.example/2.m3u8
#EXTINF:-1 group-title="Sea, Sky",Nowhere TV
https://a.example/3.m3u8
#EXTINF:-1 group-title="Israel - Music",Song Box (English)
https://a.example/4.m3u8
#EXTINF:-1 group-title="Israel - Music",Last one without a link
"""
        val raw = M3uReader.parse(text); assertEquals(1, raw.skipped)
        val said = HashMap<String, TvFacts.RawPlace>()
        val l = TvFacts.placed(M3uReader.channels(raw.channels) { id, e -> said[id] = TvFacts.RawPlace(e.country, e.language) }, { said.getValue(it.id) }, table.asSequence())
        assertEquals(listOf("FR", "IL", null, "IL"), l.map { it.country }); assertEquals(listOf("news", "general", "Sea, Sky", "music"), l.map { it.category })
        assertEquals(listOf(listOf("ar"), listOf("ru"), emptyList(), listOf("en")), l.map { it.languages })
        assertEquals("https://logos.example/h.png", l[1].logo2)
        // Your own word is over all of it, and can also say "none".
        val own = TvRepository.corrected(l, mapOf(l[0].id to ChannelMemory(country = "BE", language = "nl"), l[1].id to ChannelMemory(country = "", category = "kids")))
        assertEquals("BE", own[0].country); assertEquals(listOf("nl"), own[0].languages); assertEquals("news", own[0].category); assertNull(own[1].country); assertEquals("kids", own[1].category)
    }

    // ---------------------------------------------------------------- browsing

    private fun ch(id: String, name: String = id, country: String? = "IL", category: String? = "general", lang: String = "he", sub: String? = null, number: Int? = null, guide: String? = null, backupOf: String? = null, group: String = "") =
        TvChannel(id, number, name, guide, null, group, listOf(TvSource("https://x.example/$id.m3u8")), backupOf, country, category, sub, listOf(lang))

    @Test fun filteredAndSortedOnce() {
        val l = listOf(ch("a", country = "FR", category = "news", lang = "fr"), ch("b"), ch("c", category = "sports", sub = "Soccer"), ch("d", category = "sports"), ch("e", country = "US", category = "news", lang = "en"), ch("f", country = null, category = null), ch("g", country = "INT", category = "Boats"), ch("h", country = "US", category = "movies", lang = "en"))
        val b = TvBrowse(l)
        assertEquals(listOf("IL", "US", "FR", "INT", ""), b.countries.map { it.key }); assertEquals(3, b.countries[0].count)
        assertEquals(listOf("general", "news", "movies", "sports", "Boats", ""), b.categories.map { it.key }); assertEquals(listOf("general", "sports"), b.countries[0].inside.map { it.key })
        assertEquals(listOf("c", "d"), b.list("IL", "sports").map { it.id }); assertEquals(listOf("c"), b.list(null, "sports", "soccer").map { it.id }); assertEquals(1, b.subs("IL", "sports").size); assertTrue(b.subs("IL", null).isEmpty())
        val f = TvBrowse(l, TvFilter(setOf("en", "fr")))
        assertEquals(listOf("a", "e", "h"), f.shown.map { it.id }); assertFalse(f.oneCountry)
        assertEquals(listOf("b"), TvBrowse(l, TvFilter(scheduled = true), scheduled = setOf("b")).shown.map { it.id })
        assertEquals(7, TvBrowse(l, TvFilter(answering = true), silent = setOf("b")).shown.size)
        assertTrue(TvBrowse(l.filter { it.country == "IL" }).oneCountry); assertTrue(TvBrowse(l, TvFilter(setOf("xx"))).shown.isEmpty())
        assertEquals(listOf("he", "en", "fr"), TvBrowse.languages(l.filter { it.id != "x" }).take(3)); assertEquals("fr", TvBrowse.languages(l, "fr").first())
        // Search: numbers, both alphabets, the place of the match.
        val s = listOf(ch("1", "North One | צפון אחת", number = 11), ch("2", "Harbor TV", number = 12), ch("3", "Kite Kids | עפיפון", number = 21))
        assertEquals(listOf("1", "2"), TvBrowse.search(s, "1").map { it.id }); assertEquals(listOf("3"), TvBrowse.search(s, "עפיפ").map { it.id }); assertEquals(listOf("2"), TvBrowse.search(s, "harb").map { it.id }); assertTrue(TvBrowse.search(s, " ").isEmpty())
        assertEquals(listOf("3", "1"), homeChannels(s, listOf("3", "gone", "1"), emptyList()).map { it.id }); assertEquals("2", homeChannels(s, emptyList(), listOf("2")).first().id)
    }

    @Test fun fiveThousandChannelsAreQuick() {
        val l = (0 until 5_000).map { ch("c$it", "Channel $it", country = listOf("IL", "US", "FR", "DE")[it % 4], category = TvPlaces.CATEGORIES[it % 13], lang = listOf("he", "en")[it % 2]) }
        repeat(3) { TvBrowse(l, TvFilter(setOf("he"))) }
        val t = System.nanoTime(); val b = TvBrowse(l, TvFilter(setOf("he"))); b.list("IL", "news"); val ms = (System.nanoTime() - t) / 1e6
        assertTrue("took $ms ms", ms < 250)
    }

    // ---------------------------------------------------------------- lasting ids

    private fun old(list: TvList) = list.channels
    @Test fun idsStayWhenAListIsRemoved() {
        // As 2.1 stored them: the same id in both lists, told apart only at each start.
        val a = TvList("A", "first", channels = listOf(ch("tv:1", "Harbor One", guide = "h.1"), ch("tv:2", "Kite")))
        val b = TvList("B", "second", channels = listOf(ch("tv:1", "Harbor One", guide = "h.2"), ch("tv:1b", "Harbor spare", backupOf = "tv:1")))
        val m = ChannelLists.withLastingIds(listOf(a, b))
        assertEquals(listOf("tv:1", "tv:2", "tv:1@B", "tv:1b"), TvRepository.merge(m).map { it.id }); assertEquals("tv:1@B", m[1].channels[1].backupOf)
        // The first list goes: the second one's channel keeps meaning itself, not the first one's.
        assertEquals(listOf("tv:1@B", "tv:1b"), TvRepository.merge(m.drop(1)).map { it.id })
    }

    @Test fun anUpdateKeepsFavorites() {
        val old = listOf(ch("tv:1", "Harbor One | הנמל", guide = "h", number = 11), ch("tv:2@B", "Kite Kids", guide = "k"), ch("tv:3", "Gone TV"), ch("tv:4", "News 5", guide = "n5"), ch("tv:5", "Kite Kids", guide = "k2"))
        val new = listOf(ch("x1", "Kite Kids", guide = "k2"), ch("x2", "Kite Kids", guide = "k"), ch("x3", "Harbor One | הנמל", guide = "h", number = 12), ch("x4", "News Five", guide = "N5"), ch("x5", "Brand New"), ch("x6", "Harbor One (Backup)", guide = "h", backupOf = "x3", group = "Israel - General - Backups"))
        val c = ChannelLists.carry(listOf(old), new, setOf("tv:9"), "L")
        assertEquals(listOf("tv:5", "tv:2@B", "tv:1", "tv:4", "x5", "x6"), c.channels.map { it.id }); assertEquals("tv:1", c.channels[5].backupOf)
        val d = ChannelLists.difference(old, c.channels); assertEquals(4, d.kept); assertEquals(listOf("x5"), d.added.map { it.id }); assertEquals(listOf("tv:3"), d.gone.map { it.id })
        // A new channel never gets the id of one that is gone, nor of one in another list.
        assertEquals("tv:3@L", ChannelLists.carry(listOf(old), listOf(ch("tv:3", "Something else")), emptySet(), "L").channels[0].id); assertEquals("tv:9@L", ChannelLists.unique(listOf(ch("tv:9")), setOf("tv:9"), "L")[0].id)
    }

    @Test fun oneNewListForTwoOldOnes() {
        val a = TvList("A", "TV", channels = (1..10).map { ch("a$it", "Channel $it") }); val b = TvList("B", "Extra", channels = listOf(ch("b1", "Channel 11"), ch("a3@B", "Channel 3")))
        val link = TvList("C", "Link", url = "https://l.example/x.m3u", channels = listOf(ch("c1", "Channel 1")))
        val new = (1..30).map { ch("n$it", "Channel $it") }
        assertEquals(listOf("A", "B"), ChannelLists.replacedBy(listOf(b, a, link), new, "Live TV", null).map { it.id })
        assertEquals(listOf("C"), ChannelLists.replacedBy(listOf(a, link), new, "x", "https://l.example/x.m3u").map { it.id })
        // The same channels under a new address: offered, but not taken for granted.
        val moved = ChannelLists.replacedBy(listOf(link), new, "y", "https://m.example/y.m3u"); assertEquals(listOf("C"), moved.map { it.id }); assertFalse(ChannelLists.sure(moved, "https://m.example/y.m3u")); assertTrue(ChannelLists.sure(listOf(a, b), null))
        assertTrue(ChannelLists.replacedBy(listOf(a), listOf(ch("z", "Quite another")), "TV", null).isEmpty())
        // What was chosen for the second copy of a channel goes over to the one that stays.
        val c = ChannelLists.carry(listOf(a.channels, b.channels), new, emptySet(), "A")
        assertEquals("a3", c.renamed["a3@B"]); assertEquals("b1", c.channels[10].id)
        val p = ChannelLists.renamed(TvPrefs(favorites = listOf("a3@B", "a1", "a3"), hidden = setOf("a3@B", "a7"), channels = mapOf("a3@B" to ChannelMemory(country = "FR")), last = "a3@B"), c.renamed)
        assertEquals(listOf("a3", "a1"), p.favorites); assertEquals(setOf("a7"), p.hidden) // only its second copy was hidden: it stays in sight
        assertEquals(setOf("a3"), ChannelLists.renamed(TvPrefs(hidden = setOf("a3@B", "a3")), c.renamed).hidden); assertTrue(ChannelLists.renamed(TvPrefs(hidden = setOf("a3")), c.renamed).hidden.isEmpty())
        // And the second copy isn't called "gone".
        assertEquals(emptyList<String>(), ChannelLists.difference(a.channels + b.channels, c.channels, c.renamed.keys).gone.map { it.id })
        // Two channels of one name inside one list: nothing moves from the one that is gone to the other.
        val two = listOf(ch("u1", "News 24").copy(country = "IL"), ch("u2", "News 24").copy(country = "US")); assertTrue(ChannelLists.carry(listOf(two), listOf(ch("v", "News 24").copy(country = "IL")), emptySet(), "A").renamed.isEmpty())
       ; assertEquals("FR", p.channels["a3"]!!.country); assertEquals("a3", p.last)
    }

    @Test fun oneBroadcastIsNoList() {
        assertTrue(M3uReader.isOneStream("#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6,\na.ts")); assertTrue(M3uReader.isOneStream("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\na.m3u8")); assertFalse(M3uReader.isOneStream("#EXTM3U\n#EXTINF:-1,A\nhttps://a.example/a.m3u8"))
    }

    // ---------------------------------------------------------------- guide

    @Test fun theGuideThatHasSomethingOnNow() {
        fun p(s: Long, e: Long) = TvProgram("c", s, e, "$s")
        val a = GuideRows("A", 1, listOf(p(150, 200))); val b = GuideRows("B", 2, listOf(p(90, 200)))
        assertEquals("B", chooseGuide(listOf(a, b), 100)!!.guide); assertEquals("A", chooseGuide(listOf(a, b), 160)!!.guide)
        val full = GuideRows("A", 1, listOf(p(0, 300))); assertEquals("A", chooseGuide(listOf(b, full), 100)!!.guide)
        assertEquals("A", chooseGuide(listOf(b, a), 500)!!.guide); assertNull(chooseGuide(listOf(GuideRows("A", 0, emptyList())), 1))
    }

    @Test fun hiddenChannelsTakeNoPlaceInASearch() {
        val rows = ((0 until 60).map { TvProgram("hidden", it * 10L, it * 10L + 5, "Match $it") } + TvProgram("mine", 5_000, 6_000, "Match") + TvProgram("mine", 5_000, 6_000, "Match")).iterator()
        val got = TvGuide.takeShown(setOf("mine"), 60) { if (rows.hasNext()) rows.next() else null }
        assertEquals(listOf("mine"), got.map { it.channel })
    }

    // ---------------------------------------------------------------- sound

    private fun v(id: String, group: String?, rate: Int? = null, channels: Int? = null, codec: String? = "mp4a.40.2", name: String = "Hebrew", lang: String = "he", weight: Int? = null) = SoundVersion(id, lang, name, 0, codec, rate, channels, null, false, group, weight)
    private fun best(l: List<SoundVersion>, group: String? = null, out: Int = 2) = SoundChoice.best(l, group, out)!!

    @Test fun theBestOfSeveralSounds() {
        // Nothing said: the group of the best picture, not simply the first one.
        assertEquals("0:1" to SoundChoice.Why.BEST_PICTURE, best(listOf(v("0:0", "low"), v("0:1", "high")), "high").let { it.first.id to it.second })
        assertEquals("0:1", best(listOf(v("0:0", "a", 64_000), v("0:1", "b", 128_000)), "a").first.id)
        val surround = listOf(v("0:0", "s", 128_000, 2), v("0:1", "d", 384_000, 6)); assertEquals("0:0", best(surround).first.id); assertEquals("0:1", best(surround, out = 6).first.id)
        assertEquals("0:1" to SoundChoice.Why.CODEC, best(listOf(v("0:0", "a", codec = "mp4a.40.5"), v("0:1", "b"))).let { it.first.id to it.second })
        assertEquals("0:0" to SoundChoice.Why.MEASURED, best(listOf(v("0:0", "a", weight = 130_000), v("0:1", "b", weight = 66_000)), "b").let { it.first.id to it.second })
        assertTrue(SoundChoice.unsure(listOf(v("0:0", "a"), v("0:1", "b")))); assertFalse(SoundChoice.unsure(listOf(v("0:0", "a", 1), v("0:1", "b", 2))))
    }

    @Test fun anotherSoundIsNeverTakenForABetterOne() {
        val he = v("0:0", "a"); val all = listOf(he, v("1:0", "a", 256_000, name = "Commentary"), v("2:0", "a", 256_000, name = "English", lang = "en"), v("0:1", "b", 128_000), v("1:1", "b", 256_000, name = "Commentary"))
        assertEquals(listOf("0:0", "0:1"), SoundChoice.sameSound(all, he).map { it.id })
        // One of its kind in the other group: the same sound under another name.
        assertEquals(listOf("0:0", "3:0"), SoundChoice.sameSound(listOf(he, v("3:0", "c", name = "Surround")), he).map { it.id })
    }

    // ---------------------------------------------------------------- playlists read by the app itself

    @Test fun readsPlaylistText() {
        val base = "https://cdn.example/live/main.m3u8?token=1"
        val l = HlsText.versions("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1920x1080\nhigh.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=64000,CODECS=\"mp4a.40.5\"\nsound.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=400000,RESOLUTION=426x240,CODECS=\"avc1.4d,mp4a.40.2\"\n/abs/low.m3u8?a=1", base)
        assertEquals("https://cdn.example/abs/low.m3u8?a=1", HlsText.leanest(l)!!.url); assertEquals(3, l.size); assertTrue(l[1].soundOnly)
        val m = HlsText.media("#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:9\n#EXT-X-KEY:METHOD=AES-128,URI=\"k.bin\"\n#EXTINF:6,\na.ts\n#EXTINF:6,\nb.ts", base)
        assertEquals("https://cdn.example/live/b.ts", m.pieces.last().part.url); assertEquals(10, m.pieces.last().number); assertEquals("https://cdn.example/live/k.bin", m.pieces.last().key!!.url); assertFalse(m.locked)
        assertTrue(HlsText.media("#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://x\"\n#EXTINF:6,\na.ts", base).locked)
        assertTrue(HlsText.isWebPage("  <!DOCTYPE html><html>", null)); assertTrue(HlsText.isWebPage("x", "text/html; charset=utf-8")); assertFalse(HlsText.isWebPage("G@", "video/mp2t")); assertTrue(HlsText.isPlaylist("\uFEFF#EXTM3U\n"))
    }

    // ---------------------------------------------------------------- the log

    @Test fun nothingOfALinkReachesTheLog() {
        val bad = listOf("HOSTUSER", "SECRETPATH", "SECRETKEY", "MYSONG", "PACKED")
        val lines = ArrayList<String>(); Diag.echo = { lines += it }
        try {
            val c = TvChannel("tv:1", 12, "Harbor One https://SECRETPATH.example/x | הנמל", "g", null, "", listOf(TvSource("https://HOSTUSER:pw@tv.example/SECRETPATH/live.m3u8?key=SECRETKEY"), TvSource("https://b.example/SECRETPATH")), country = "IL", category = "news", languages = listOf("he"))
            Diag.log("tv", TvLog.opened(c, 0)); Diag.log("tv", TvLog.name(c))
            Diag.log("error", "Source error https://HOSTUSER:pw@tv.example/SECRETPATH/a.ts?key=SECRETKEY and https%3A%2F%2Ftv.example%2FPACKED")
            Diag.log("play", Diag.safeUrl("https://tv.example:8080/SECRETPATH/x?key=SECRETKEY"))
            Diag.log("play", "local:content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2FMYSONG.mp3")
            Diag.log("tv", TvLog.offers(listOf(TvLog.Picture(1920, 1080, 25f, 5_000_000, "avc1.640028", "SECRETPATH-group")), listOf(v("0:0", "SECRETPATH-group", name = "SECRETKEY"))))
        } finally { Diag.echo = null }
        val all = lines.joinToString("\n") + Diag.clean("x https://tv.example/SECRETPATH?key=SECRETKEY y\nhttps%3a%2f%2fPACKED")
        for (b in bad) assertFalse("$b in: $all", b in all)
        assertTrue("tv.example" in all); assertTrue("Harbor One" in all); assertTrue("link 1 of 2" in all); assertTrue("sound A" in all)
    }

    @Test fun theTableOfWhatWasPlayed() {
        val l = sequenceOf("12-24 10:00:00 [sum] TV One | 720p", "12-24 10:01:00 [tv] open: One", "12-24 10:05:00 [sum] radio Two | MP3", "12-24 10:06:00 [sum] TV One | 1080p")
        assertEquals(listOf("12-24 10:06:00  TV One | 1080p", "12-24 10:05:00  radio Two | MP3"), Diag.played(l))
        assertEquals(40, Diag.played((0 until 60).asSequence().map { "t [sum] TV $it | x" }).size)
    }

    @Test fun radioIsNotedNowAndThen() {
        val out = ArrayList<String>(); val r = PlayReport { tag, line -> out += "$tag:$line" }
        val i = StreamInfo("a", format = "AAC", kbps = 64, measuredKbps = 66, sampleRateHz = 44100, channels = 2)
        for (t in 0L..700_000L step 2_000) r.tick(1_000 + t, i, "Station A", true)
        assertEquals(2, out.size); assertTrue(out[0], out[0].startsWith("sum:radio Station A | AAC, said 64 kbps, measured 66 kbps"))
        r.tick(800_000, null, "", false); assertEquals(4, out.size); assertTrue(out[3], out[3].startsWith("play:left Station A after 11 min"))
    }

    @Test fun summaryLine() {
        val s = TvLog.line(TvLog.Summary(1920, 1080, "avc1.640028", "c2.vendor.avc", true, 25f, 25f, "SDR", 5_000_000, 4_800_000, "mp4a.40.29", "c2.android.aac", 2, 48_000, null, 31_000, null, 30, 18, 60_000_000, 2))
        assertTrue(s, "sound: mp4a.40.29 2ch 48000Hz said - measured 31k" in s && "1920x1080" in s && "(hardware)" in s && "skipped 2" in s)
    }

    // ---------------------------------------------------------------- files, positions, radio

    @Test fun aLongListIsQueuedAroundTheTap() {
        assertEquals(0 until 200, LocalFiles.window(250, 0)); assertTrue(200 in LocalFiles.window(250, 200)); assertTrue(249 in LocalFiles.window(250, 249)); assertEquals(0 until 5, LocalFiles.window(5, 4))
        for (at in 0 until 250) LocalFiles.window(250, at).let { assertTrue(at in it); assertEquals(200, it.count()); assertTrue(it.last < 250) }
    }

    @Test fun foldersOfTwoPlacesStayApart() {
        fun f(root: String, folder: String, n: String) = LocalFile("content://d/tree/$root/document/$root%2F$n", n, folder)
        assertEquals(f("a", "Rock", "1.mp3").folderKey, f("a", "Rock", "2.mp3").folderKey); assertNotEquals(f("a", "Rock", "1.mp3").folderKey, f("b", "Rock", "1.mp3").folderKey); assertNotEquals(f("a", "", "1.mp3").folderKey, f("b", "", "1.mp3").folderKey)
        assertEquals("content://d/tree/a", f("a", "", "1.mp3").tree)
    }

    @Test fun positionsComeOverOnce() = runBlocking {
        val dir = File.createTempFile("pos", "").let { it.delete(); it.mkdirs(); it }
        try {
            File(dir, "podcasts.json").writeText("""{"subscriptions":[{"id":"1","title":"Show"}],"progress":{"ep:1:2":{"positionMs":9000,"durationMs":100000,"updatedAt":5},"local:content://a":{"positionMs":50000,"durationMs":100000,"updatedAt":6},"rec:content://b":{"positionMs":7000,"updatedAt":7}},"speed":1.5}""")
            File(dir, "feeds").mkdirs(); File(dir, "feeds/x").writeText("x")
            val sc = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val p = Positions(dir, sc); p.awaitLoaded()
            assertEquals(50_000L, p.startOf("local:content://a")); assertEquals(7_000L, p.startOf("rec:content://b")); assertEquals(0L, p.startOf("ep:1:2")); assertEquals(1f, p.speed.value)
            assertFalse(File(dir, "podcasts.json").exists()); assertFalse(File(dir, "feeds").exists())
            p.save("local:content://a", 99_000, 100_000); assertEquals(0L, p.startOf("local:content://a")); p.save("ep:1:2", 5, 6); assertNull(p.of("ep:1:2"))
            val again = Positions(dir, sc); again.awaitLoaded(); assertEquals(99_000L, again.of("local:content://a")!!.positionMs)
        } finally { dir.deleteRecursively() }
        Unit
    }

    @Test fun unfinishedPositionsStayLongest() {
        val m = (0 until 10).associate { "local:$it" to PlayPosition(if (it < 5) 100_000 else 10_000, 100_000, it.toLong()) }
        assertEquals((5 until 10).map { "local:$it" }.toSet() + "local:4", Positions.kept(m, 6).keys)
    }

    @Test fun onlySoundIsRecorded() {
        fun adts(): ByteArray { val f = ByteArray(300); for (o in listOf(0, 100, 200)) { f[o] = -1; f[o + 1] = 0xF1.toByte(); f[o + 3] = 0; f[o + 4] = (100 shr 3).toByte(); f[o + 5] = ((100 and 7) shl 5).toByte() }; return f }
        assertEquals("aac", StreamRecorder.soundKind("", adts())!!.first); assertEquals("aac", StreamRecorder.soundKind("application/octet-stream", adts())!!.first)
        assertEquals("mp3", StreamRecorder.soundKind("audio/mpeg", ByteArray(10))!!.first); assertEquals("mp3", StreamRecorder.soundKind("", "ID3....".toByteArray())!!.first); assertEquals("ogg", StreamRecorder.soundKind("", "OggS...".toByteArray())!!.first)
        assertNull(StreamRecorder.soundKind("text/html", "<html>".toByteArray())); assertNull(StreamRecorder.soundKind("audio/mpeg", "<!doctype html>".toByteArray())); assertNull(StreamRecorder.soundKind("", ByteArray(500)))
    }

    @Test fun aBigStationFileIsRefusedWhole() {
        try { PlaylistImport.readAll(ByteArray(3_000).inputStream(), 2_000); fail() } catch (_: PlaylistImport.TooBig) {}
        assertEquals(2_000, PlaylistImport.readAll(ByteArray(2_000).inputStream(), 2_000).size)
        assertTrue(PlaylistImport.looksLikeTv("#EXTM3U url-tvg=\"https://g.example/x\"")); assertFalse(PlaylistImport.looksLikeTv("#EXTM3U\n#EXTINF:-1,Radio\nhttps://r.example/a"))
    }

    // ---------------------------------------------------------------- old saved screens, small things

    @Test fun namesInSavedScreensStillExist() {
        // Android can hand back a screen that was saved before the update: a name that is gone would crash it.
        for (n in listOf("FAVORITES", "BROWSE", "TV", "GUIDE", "LIBRARY")) Tab.valueOf(n)
        for (n in listOf("SAVED", "ARTISTS", "LISTENING", "RECORDINGS", "FILES", "PODCASTS")) LibraryPage.valueOf(n)
        // A Home order saved with the podcasts row: the row is passed over, the rest keeps its order.
        val o = com.israeliradio.app.data.homeOrderFrom("PODCASTS,TRENDING,FAVORITES"); assertEquals("TRENDING", o.first { it.name in listOf("TRENDING", "FAVORITES") }.name); assertEquals(com.israeliradio.app.data.DEFAULT_HOME_ORDER.toSet(), o.toSet())
    }

    @Test fun lettersOnTiles() {
        assertEquals("N5", initials("News 5")); assertEquals("H1", initials("Harbor 1 HD")); assertEquals("K", initials("Kite")); assertEquals("24", initials("24")); assertEquals("TV", initials("  ")); assertEquals("כש", initials("כל שישי"))
        assertEquals("UK", placeCode("GB")); assertEquals("IL", placeCode("IL"))
    }

    // ---------------------------------------------------------------- the channel check, against a small server here

    @Test fun channelCheckKnowsAliveFromDead() {
        val server = java.net.ServerSocket(0); val base = "http://127.0.0.1:${server.localPort}"
        fun list(vararg l: String) = "#EXTM3U\n#EXT-X-TARGETDURATION:6\n" + l.joinToString("") { "#EXTINF:6,\n$it\n" }
        kotlin.concurrent.thread(isDaemon = true) { while (true) { val c = runCatching { server.accept() }.getOrNull() ?: break; kotlin.concurrent.thread(isDaemon = true) { runCatching { c.use {
            val r = c.getInputStream().bufferedReader(); val path = r.readLine().split(' ')[1]; while (!r.readLine().isNullOrEmpty()) Unit
            fun send(code: String, type: String, body: String, more: String = "") = c.getOutputStream().write("HTTP/1.1 $code\r\nContent-Type: $type\r\n${more}Content-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body".toByteArray())
            when (path) {
                "/good.m3u8", "/deep/live.m3u8" -> send("200 OK", "application/x-mpegurl", list("a.ts", "b.ts"))
                "/b.ts", "/deep/b.ts" -> send("200 OK", "video/mp2t", "G".repeat(5_000))
                "/moved.m3u8" -> send("302 Found", "text/plain", "", "Location: /deep/index.m3u8\r\n")
                "/deep/index.m3u8" -> send("200 OK", "application/x-mpegurl", "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\ngone.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=2\nlive.m3u8\n")
                "/page.m3u8" -> send("200 OK", "text/html", "<html>sign in</html>")
                "/no.m3u8" -> send("403 Forbidden", "text/plain", "")
                "/empty.m3u8" -> send("200 OK", "application/x-mpegurl", "#EXTM3U\n")
                "/pagepieces.m3u8" -> send("200 OK", "application/x-mpegurl", list("page.m3u8"))
                else -> send("404 Not Found", "text/plain", "")
            }
        } } } } }
        val names = listOf("good.m3u8", "b.ts", "moved.m3u8", "page.m3u8", "no.m3u8", "empty.m3u8", "pagepieces.m3u8", "nothing.m3u8")
        val got = java.util.concurrent.ConcurrentHashMap<String, String>()
        runBlocking { com.israeliradio.app.tv.ChannelTest(okhttp3.OkHttpClient()).run(names.map { TvChannel(it, name = it, sources = listOf(TvSource("$base/$it"))) to 0 }) { r -> got[r.channel.id] = if (r.ok) "ok" else r.why!!.name } }
        server.close()
        assertEquals(mapOf("good.m3u8" to "ok", "b.ts" to "ok", "moved.m3u8" to "ok", "page.m3u8" to "WEB_PAGE", "no.m3u8" to "REFUSED", "empty.m3u8" to "NO_BROADCAST", "pagepieces.m3u8" to "WEB_PAGE", "nothing.m3u8" to "NOT_THERE"), got.toMap())
    }

    @Test fun numbersAreSearchedInNamesToo() {
        val l = listOf(ch("a", "Two", number = 240), ch("b", "One", number = 24), ch("c", "News 24"), ch("d", "Kite"))
        assertEquals(listOf("b", "a", "c"), TvBrowse.search(l, "24").map { it.id })
    }

    @Test fun manyBackupsAreMatchedQuickly() {
        val e = (0 until 4_000).map { com.israeliradio.app.tv.RawChannel("Row $it", "https://a.example/$it", null, it, null, null) } + (0 until 2_000).map { com.israeliradio.app.tv.RawChannel("Row $it backup", "https://b.example/$it", null, null, null, "Backups") }
        val t = System.currentTimeMillis(); val c = M3uReader.channels(e)
        assertEquals(2, c[1_999].sources.size); assertTrue("${System.currentTimeMillis() - t} ms", System.currentTimeMillis() - t < 5_000)
    }

    @Test fun stoppedWorkIsNoFailure() = runBlocking {
        // Cancelled work ends at once and as "cancelled", never as an ordinary failure.
        var ended: Throwable? = null
        val j = kotlinx.coroutines.CoroutineScope(Dispatchers.Default).async { try { com.israeliradio.app.tv.withCalls { c -> while (true) { c.check(); Thread.sleep(5) } } } catch (x: Throwable) { ended = x; throw x } }
        kotlinx.coroutines.delay(100); j.cancel(); j.join(); assertTrue(ended is kotlinx.coroutines.CancellationException)
    }
}
