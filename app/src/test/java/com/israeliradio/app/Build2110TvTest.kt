package com.israeliradio.app

import com.israeliradio.app.tv.Joined
import com.israeliradio.app.tv.LinkBook
import com.israeliradio.app.tv.LinkState
import com.israeliradio.app.tv.M3uReader
import com.israeliradio.app.tv.ShareLinks
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.TvList
import com.israeliradio.app.tv.TvSource
import com.israeliradio.app.tv.fallbackOrder
import com.israeliradio.app.web.WebPage
import com.israeliradio.app.web.WebRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.11: web channels as ordinary entries of a list, the same channel several times in one list, and shared links. */
class Build2110TvTest {
    private fun read(t: String) = M3uReader.parse("#EXTM3U\n" + t.trimIndent())
    /** As the store does it: entries, their places, then each channel once. */
    private fun joined(t: String): Joined = Joined.of(listOf(TvList("A", "A", null, 1, com.israeliradio.app.tv.TvPlaces.let { M3uReader.channels(read(t).channels) }, emptyList())))

    @Test fun webChannelsAreMarkedInFiveWays() {
        val l = read("""
            #EXTINF:-1 tvg-id="a",Above the address
            #ONAIR-WEB
            https://watch.example.org/a
            #ONAIR-WEB
            #EXTINF:-1,Above the name
            https://watch.example.org/b
            #EXTINF:-1 onair="web",In the line
            http://watch.example.org/c
            #EXTINF:-1 type="web" group-title="Israel - News",By its type
            https://watch.example.org/d
            #EXTINF:-1,A broadcast
            https://live.example.org/e.m3u8
        """)
        assertEquals(listOf(true, true, true, true, false), l.channels.map { it.web != null }); assertEquals(0, l.skipped)
        // A page is always opened over https; a broadcast keeps its address.
        assertEquals("https://watch.example.org/c", l.channels[2].url)
        val all = M3uReader.parse("#EXTM3U\n#ONAIR-WEB:1\n#EXTINF:-1,One\nhttps://watch.example.org/a\n#EXTINF:-1 onair=\"tv\",Two\nhttps://live.example.org/b.m3u8\n#EXTINF:-1,Three\n#ONAIR-WEB:0\nhttps://live.example.org/c.m3u8")
        assertEquals(listOf(true, false, false), all.channels.map { it.web != null })
    }

    @Test fun hintsOfAWebListReachItsPages() {
        val l = read("""
            #ONAIR-ORIGIN:https://other.example.com
            #ONAIR-ORIGIN:https://not a site
            #EXTINF:-1 onair="web",One
            #ONAIR-FRAME:/live/player/
            #ONAIR-ALT:/live
            https://watch.example.org/one
            #EXTINF:-1,Two
            https://live.example.org/b.m3u8
        """)
        assertEquals(WebPage("/live/player", "/live", listOf("https://other.example.com")), l.channels[0].web); assertNull(l.channels[1].web)
    }

    @Test fun linesThatCantBeReadAreNamed() {
        val l = read("""
            #EXTINF:-1,No address
            #EXTINF:-1,Fine
            https://live.example.org/a.m3u8
            #EXTINF:-1,Not an address
            live.example.org/b
            #EXTINF:-1 onair="web",A page at home
            https://192.168.1.4/page
            #EXTINF:-1,The end
        """)
        assertEquals(1, l.channels.size); assertEquals(4, l.skipped); assertEquals(listOf(2, 6, 8, 9), l.badLines)
    }

    @Test fun oneListHasEachChannelOnce() {
        val j = joined("""
            #EXTINF:-1 tvg-id="harbor.il" tvg-chno="11" group-title="Israel - News",Harbor
            https://one.example.org/a.m3u8
            #EXTINF:-1 group-title="Israel - News",HARBOR FHD
            https://two.example.org/a.m3u8
            #EXTINF:-1 group-title="Israel - News",Harbor (720p)
            https://three.example.org/a.m3u8
            #EXTINF:-1 group-title="Israel - News",Harbor [Backup 2]
            https://four.example.org/a.m3u8
            #EXTINF:-1 tvg-id="harborhd.il" group-title="Israel - General",הנמל
            https://five.example.org/a.m3u8
            #EXTINF:-1 onair="web" group-title="Israel - News",Harbor
            https://watch.example.org/harbor
            #EXTINF:-1 group-title="Israel - News",Harbor 2
            https://six.example.org/a.m3u8
            #EXTINF:-1 group-title="Israel - News",Harbor+
            https://seven.example.org/a.m3u8
        """)
        assertEquals(listOf("Harbor", "Harbor 2", "Harbor+"), j.channels.map { it.name }); val h = j.channels[0]
        assertEquals(6, h.sources.size); assertEquals(11, h.number); assertEquals("harbor.il", h.guideId)
        // The Full HD one first; the web page and what is known to be low after the unknown ones.
        val first = LinkBook.first(h, 0) { null }; assertEquals("https://two.example.org/a.m3u8", h.sources[first].url)
        val order = fallbackOrder(h.sources, first).map { h.sources[it] }
        assertNotNull("the web page is the last resort", order.last().web); assertEquals(6, order.size)
        assertEquals(listOf(h.id), Joined.repeatedIn(j)); assertTrue("one list: not a channel in two lists", Joined.doublesIn(j).isEmpty())
    }

    @Test fun whatOnlySoundsAlikeStaysApart() {
        fun n(t: String) = joined(t).channels.size
        // Another guide channel, another number in the name, another word.
        assertEquals(2, n("#EXTINF:-1 tvg-id=\"news.us\",News 24\nhttps://a.example.org/a.m3u8\n#EXTINF:-1 tvg-id=\"news.fr\",News 24 HD\nhttps://b.example.org/a.m3u8"))
        assertEquals(3, n("#EXTINF:-1,Harbor 1\nhttps://a.example.org/a.m3u8\n#EXTINF:-1,Harbor 2\nhttps://b.example.org/a.m3u8\n#EXTINF:-1,Harbor Kids\nhttps://c.example.org/a.m3u8"))
        // A guide id that a whole list shares says nothing.
        assertEquals(8, n((1..8).joinToString("\n") { "#EXTINF:-1 tvg-id=\"x\",Moss $it\nhttps://m$it.example.org/a.m3u8" }))
        // Names made of nothing but a word about the picture, and names in signs only.
        assertEquals(3, n("#EXTINF:-1,HD\nhttps://a.example.org/a.m3u8\n#EXTINF:-1,4K\nhttps://b.example.org/a.m3u8\n#EXTINF:-1,!!\nhttps://c.example.org/a.m3u8"))
    }

    @Test fun theSameAddressTwiceIsOneLink() {
        val j = joined("#EXTINF:-1,Harbor\nhttps://a.example.org/a.m3u8\n#EXTINF:-1,Harbor HD\nhttps://a.example.org/a.m3u8"); assertEquals(1, j.channels.size); assertEquals(1, j.channels[0].sources.size)
    }

    @Test fun theBestPictureOpensFirst() {
        fun c(vararg s: TvSource) = TvChannel("c", null, "Harbor", null, null, "", s.toList())
        fun s(u: String, q: Int? = null, web: Boolean = false, special: Boolean = false) = TvSource("https://$u.example.org/a", quality = q, web = if (web) WebPage() else null, special = special)
        assertEquals(1, LinkBook.first(c(s("a", 480), s("b", 1080), s("c", 720)), 0) { null })
        // Of equals the first; unknown is like HD; a web page only when it is the only one, or the better one.
        assertEquals(0, LinkBook.first(c(s("a"), s("b", 720)), 0) { null }); assertEquals(1, LinkBook.first(c(s("a", web = true), s("b", 480)), 0) { null }); assertEquals(0, LinkBook.first(c(s("a", 1080, web = true), s("b", 480)), 0) { null })
        assertEquals(0, LinkBook.first(c(s("a", 720), s("b", 2160, special = true)), 0) { null })
        // The best one didn't answer today: the next best.
        assertEquals(0, LinkBook.first(c(s("a", 480), s("b", 1080)), 1_000) { if ("//b" in it.url) LinkState(false, at = 0) else null })
        assertEquals(listOf(0, 2, 1), fallbackOrder(c(s("a", 1080), s("b", 480), s("c", 720)).sources, 0))
    }

    @Test fun sharedLinksLeadToTheFile() {
        val id = "1AbCdEfGhIjKlMnOp_-Q"
        for (l in listOf("https://drive.google.com/file/d/$id/view?usp=sharing", "https://drive.google.com/file/u/0/d/$id/view", "https://drive.google.com/open?id=$id", "https://drive.google.com/uc?export=download&id=$id"))
            assertEquals("https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t", ShareLinks.direct(l))
        assertEquals("https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t&resourcekey=0-x", ShareLinks.direct("https://drive.google.com/file/d/$id/view?usp=sharing&resourcekey=0-x"))
        assertEquals("https://docs.google.com/document/d/$id/export?format=txt", ShareLinks.direct("https://docs.google.com/document/d/$id/edit?usp=sharing"))
        assertEquals("https://www.dropbox.com/scl/fi/x/tv.m3u?rlkey=k&dl=1", ShareLinks.direct("https://www.dropbox.com/scl/fi/x/tv.m3u?rlkey=k&dl=0"))
        assertEquals("https://raw.githubusercontent.com/a/b/main/tv.m3u", ShareLinks.direct("https://github.com/a/b/blob/main/tv.m3u"))
        assertEquals("https://gist.githubusercontent.com/a/123/raw", ShareLinks.direct("https://gist.github.com/a/123")); assertEquals("https://pastebin.com/raw/AbCd1234", ShareLinks.direct("https://pastebin.com/AbCd1234"))
        for (l in listOf("https://lists.example.org/tv.m3u?id=5", "not a link", "")) assertEquals(l, ShareLinks.direct(l))
        assertTrue(ShareLinks.isShared("https://drive.google.com/x")); assertFalse(ShareLinks.isShared("https://drive.google.com.example.org/x"))
    }

    @Test fun aPageStaysWithItsWebsite() {
        val own = "https://www.example.co.uk/live"; val p = WebPage(sites = listOf("https://partner.example.org"), alt = "/tv")
        assertTrue(WebRules.mayGo(own, p, "https://player.example.co.uk/x", false)); assertFalse(WebRules.mayGo(own, p, "https://other.co.uk/x", false)); assertTrue(WebRules.mayGo(own, p, "https://other.co.uk/x", true))
        assertTrue(WebRules.mayGo(own, p, "https://partner.example.org/tv/", false)); assertFalse(WebRules.mayGo(own, p, "https://partner.example.org/shop", false))
        for (bad in listOf("intent://x", "file:///etc/x", "http://plain.example.org/", "https://127.0.0.1/", "https://me:pw@example.org/", "https://box.local/")) assertFalse(bad, WebRules.mayGo(own, p, bad, true))
        assertEquals("https://example.org/%D7%90", WebRules.tidy("http://example.org/א")); assertNull(WebRules.tidy("https://localhost/x"))
    }

    /** What docs/M3U-FORMAT.txt promises to whoever writes a list. */
    @Test fun theGuideForListsIsTrue() {
        val t = java.io.File("../docs/M3U-FORMAT.txt").readText(); val r = M3uReader.parse(t.substringAfter("--- example begins ---").substringBefore("--- example ends ---").trim())
        assertEquals(0, r.skipped); assertEquals(5, r.channels.size); assertEquals(listOf("https://guide.example.org/guide.xml.gz"), r.guides)
        val j = Joined.of(listOf(TvList("A", "A", null, 1, M3uReader.channels(r.channels), emptyList()))); assertEquals(listOf("Harbor News | חדשות הנמל", "Kite Kids", "Goal Line HD"), j.channels.map { it.name })
        val h = j.channels[0]; assertEquals(3, h.sources.size); val order = fallbackOrder(h.sources, LinkBook.first(h, 0) { null }).map { h.sources[it] }; assertEquals(listOf(1080, 720, null), order.map { it.quality }); assertNotNull(order[2].web); assertEquals(11, h.number)
        // Every category word of the table, in both languages.
        val table = t.substringAfter("Category   Best one of these").substringBefore("Any other word"); val known = com.israeliradio.app.tv.TvPlaces.CATEGORIES
        val words = table.lines().drop(1).flatMap { it.trim().split(Regex("\\s{2,}")) }.filter { it.isNotBlank() }; assertEquals(26, words.size)
        for (w in words) assertTrue(w, com.israeliradio.app.tv.TvPlaces.category(w) in known)
        for (c in listOf("Israel", "USA", "UK", "International", "United States", "ישראל")) assertNotNull(c, com.israeliradio.app.tv.TvPlaces.country(c))
        // The words at the end of a name that don't matter, and those that do.
        val same = listOf("Harbor", "HARBOR SD", "Harbor HD", "Harbor FHD", "Harbor UHD", "Harbor 4K", "Harbor 1080p", "Harbor 720p", "Harbor HEVC", "Harbor H265", "Harbor 50 fps", "Harbor backup", "Harbor spare", "Harbor alt 2", "Harbor mirror 2", "Harbor (alt)", "Harbor (mirror)", "US| Harbor", "Harbor source 2", "Harbor server 3", "Harbor link 2", "Harbor (720p)", "Harbor [Backup 2]")
        fun one(l: List<String>) = joined(l.withIndex().joinToString("\n") { (i, n) -> "#EXTINF:-1,$n\nhttps://h$i.example.org/a.m3u8" }).channels.map { it.name }
        assertEquals(listOf("Harbor"), one(same)); assertEquals(5, one(listOf("Harbor", "Harbor 1", "Harbor 2", "Harbor+", "Harbor Kids")).size)
        for (q in listOf("1920x1080" to 1080, "1080p" to 1080, "4K" to 2160, "FHD" to 1080, "HD" to 720, "SD" to 480, "2160" to 2160)) assertEquals(q.first, q.second, com.israeliradio.app.tv.TvQuality.read(q.first))
        val asked = M3uReader.parse("#EXTM3U\n#EXTINF:-1,A\nhttps://live.example.org/a.m3u8|User-Agent=Some&Referer=https://www.example.org/\n#EXTINF:-1,B\n#EXTVLCOPT:http-user-agent=Some\n#EXTVLCOPT:http-referrer=https://www.example.org/\nhttps://live.example.org/b.m3u8")
        assertEquals(listOf("Some" to "https://www.example.org/", "Some" to "https://www.example.org/"), asked.channels.map { it.userAgent to it.referrer })
    }

    private fun names(vararg n: String) = joined(n.withIndex().joinToString("\n") { (i, x) -> val a = x.substringBefore("::", ""); "#EXTINF:-1 $a,${x.substringAfter("::")}\nhttps://h$i.example.org/a.m3u8" }).channels

    @Test fun aCountryBeforeTheNameTellsChannelsApart() {
        assertEquals(2, names("US| Harbor", "UK| Harbor").size); assertEquals(1, names("US: Harbor", "US| Harbor HD").size); assertEquals(1, names("US| Harbor", "Harbor HD").size)
    }
    @Test fun whatOnlyLooksLikeACountry() {
        fun land(n: String) = com.israeliradio.app.tv.CountryPrefix.of(n).first
        assertEquals("US", land("US| Harbor")); assertEquals("GB", land("UK: Harbor")); for (n in listOf("AR| Harbor", "LA: Harbor", "AF| Harbor", "TV | Harbor", "Jordan | ירדן", "Harbor | הנמל")) assertNull(n, land(n))
        assertEquals(2, names("tvg-id=\"n.il\"::Harbor 5", "tvg-id=\"n.il\"::הנמל 5+").size)
    }
    @Test fun bothHalvesOfANameHaveToAgree() {
        assertEquals(2, names("News 5 | חדשות 5", "News 5 | חדשות אחרות").size); assertEquals(1, names("News 5 | חדשות 5", "חדשות 5 | News 5 HD").size)
        assertEquals(1, names("tvg-id=\"n.il\"::Harbor", "tvg-id=\"n.il\"::הנמל").size); assertEquals(3, names("tvg-id=\"n.il\"::Harbor", "tvg-id=\"n.il\"::הנמל", "tvg-id=\"n.il\"::Lighthouse").size)
    }
    @Test fun townsWithTheSameNameStayApart() {
        fun c(i: Int, group: String, id: String? = null) = TvChannel("c$i", null, "Local", id, null, group, listOf(TvSource("https://h$i.example.org/a.m3u8")), category = group)
        fun n(vararg c: TvChannel) = Joined.of(listOf(TvList("A", "A", null, 1, c.toList(), emptyList()))).channels.size
        assertEquals(2, n(c(1, "Bay"), c(2, "Hill"))); assertEquals(1, n(c(1, "Bay", "l.il"), c(2, "Hill", "l.il"))); assertEquals(1, n(c(1, "news"), c(2, "movies")))
    }
    @Test fun aLongNameTakesNoTime() {
        val t = System.nanoTime(); Joined.shortName("Harbor (" + "HD ".repeat(20_000) + "x"); Joined.shortName("a" + " -".repeat(40_000)); assertTrue((System.nanoTime() - t) / 1_000_000 < 1_500)
    }
    @Test fun theBestOfTwoListsOpensFirst() {
        fun list(id: String, n: String, at: Long) = TvList(id, id, null, at, M3uReader.channels(read("#EXTINF:-1,$n\nhttps://$id.example.org/a.m3u8").channels).map { it.copy(id = it.id + id) }, emptyList())
        val c = Joined.of(listOf(list("one", "Harbor FHD", 1), list("two", "Harbor SD", 2))).channels.single(); assertEquals("Harbor", c.name)
        assertEquals("https://one.example.org/a.m3u8", c.sources[fallbackOrder(c.sources, LinkBook.first(c, 0) { null })[0]].url)
    }
    @Test fun aGuessedPageKeepsTheAddressOfTheList() {
        val l = TvSource("https://watch.example.org/a", web = WebPage(guessed = true), listed = "http://watch.example.org/a"); assertEquals(com.israeliradio.app.tv.linkKey(TvSource("http://watch.example.org/a")), com.israeliradio.app.tv.linkKey(l))
    }

    /** No browser on the device: the channel's next link has its turn at once, and the turn that failed is over. */
    @Test fun withoutABrowserTheNextLinkHasItsTurn() = kotlinx.coroutines.runBlocking {
        val st = kotlinx.coroutines.flow.MutableStateFlow(com.israeliradio.app.tv.TvState(channel = TvChannel("c", null, "Harbor", null, null, "", listOf(TvSource("https://watch.example.org/a", web = WebPage()))))); var over = 0
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined + kotlinx.coroutines.SupervisorJob())
        val w = com.israeliradio.app.tv.WebTurn(scope, { "" }, { throw com.israeliradio.app.web.WebPlayer.NoBrowser(R.string.web_no_webview) }, st, kotlinx.coroutines.flow.MutableStateFlow(null), {}, { false }) { over++ }
        w.open(st.value.channel!!.sources[0], false); assertEquals(1, over); assertFalse(w.on); assertEquals(R.string.web_no_webview, st.value.web?.why)
        w.open(st.value.channel!!.sources[0], false); assertEquals(2, over); assertFalse(w.on)
    }

    private class Pane(val ears: com.israeliradio.app.web.WebEvents) : com.israeliradio.app.web.WebPane {
        val asked = ArrayList<String>(); override val mutes = true
        override fun load(url: String, script: String, sample: ByteArray?) {}
        override fun ask(js: String, then: (String?) -> Unit) { asked += js }
        override fun mute(on: Boolean) {}
        override fun clean(on: Boolean, byItself: Boolean) {}
        override fun leaveFull() = false
        override fun close() {}
    }
    /** Nothing plays on what was only taken for a page; and Pause holds although the picture isn't there yet. */
    @Test fun aGuessThatWasWrongGivesWayAndPauseHolds() = kotlinx.coroutines.runBlocking {
        val st = kotlinx.coroutines.flow.MutableStateFlow(com.israeliradio.app.tv.TvState(channel = TvChannel("c", null, "Harbor", null, null, "", emptyList()))); var doubts = 0; var pane: Pane? = null
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined + kotlinx.coroutines.SupervisorJob())
        val w = com.israeliradio.app.tv.WebTurn(scope, { "" }, { Pane(it).also { p -> pane = p } }, st, kotlinx.coroutines.flow.MutableStateFlow(null), {}, { doubts++; true }) {}
        w.open(TvSource("https://watch.example.org/a", web = WebPage(guessed = true)), false); w.player.original(true, byItself = true); assertEquals(1, doubts)
        w.open(TvSource("https://watch.example.org/a", web = WebPage()), false); w.player.original(true, byItself = true); assertEquals(1, doubts)
        w.open(TvSource("https://watch.example.org/a", web = WebPage()), false); w.player.pause(); assertEquals(com.israeliradio.app.web.WebShow.Step.PAUSED, w.player.state.value.step); assertFalse(st.value.wantsToPlay)
        pane!!.ears.done(); assertTrue(pane!!.asked.last().contains("pause")); w.player.play(); assertEquals(com.israeliradio.app.web.WebShow.Step.OPENING, w.player.state.value.step)
        w.player.pause(); w.player.original(true); assertEquals(com.israeliradio.app.web.WebShow.Step.SHOWN, w.player.state.value.step); w.close(); scope.coroutineContext[kotlinx.coroutines.Job]!!.cancel()
    }
}
