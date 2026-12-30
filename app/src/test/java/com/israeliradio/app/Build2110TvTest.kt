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
}
