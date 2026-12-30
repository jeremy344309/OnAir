package com.israeliradio.app

import com.israeliradio.app.web.PictureGeometry
import com.israeliradio.app.web.PlaybackGate
import com.israeliradio.app.web.PlaybackGate.Action
import com.israeliradio.app.web.WebProblem
import com.israeliradio.app.web.WebProblem.Kind
import com.israeliradio.app.web.WebRules
import com.israeliradio.app.web.WebStore
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Web channels: what is read, what is refused, where a page may lead, and what is kept. (All names are invented.) */
class WebChannelsUnitTest {
    private val head = "#EXTM3U\n#ONAIR-WEB:1\n"; private val base = "https://watch.example.org"
    private var n = 0
    private fun read(t: String) = WebRules.read(t) { "id${n++}" }
    private fun refuse(t: String, kind: Kind, line: Int? = null) { val e = runCatching { read(t) }.exceptionOrNull() as? WebProblem ?: throw AssertionError("taken: $t"); assertEquals(t, kind, e.kind); if (line != null) assertEquals(t, line, e.line) }

    @Test fun aListIsRead() {
        val t = head + "#ONAIR-ORIGIN:https://player.example.org\n#EXTINF:-1 group-title=\"Education\",Lecture Hall\n#ONAIR-FRAME:/stage/room/\n#ONAIR-ALT:/watch/other\n$base/watch/lecture\n\n# a remark\n#EXTINF:-1,אירועים\n$base/events?day=1\n"
        for (x in listOf(t, "\uFEFF" + t.replace("\n", "\r\n"))) {
            val f = read(x); assertEquals(listOf("https://player.example.org"), f.sites); assertEquals(listOf("Lecture Hall", "אירועים"), f.channels.map { it.title })
            assertEquals("/stage/room", f.channels[0].frame); assertEquals("/watch/other", f.channels[0].alt); assertEquals("", f.channels[1].frame)
        }
        assertTrue(WebRules.isWebList(t)); assertTrue(WebRules.isWebList("#EXTM3U\n\n#onair-web:2\nhttps://a.example.org/x")); assertFalse(WebRules.isWebList("#EXTM3U\n#EXTINF:-1,A\nhttps://a.example.org/a.m3u8"))
    }

    @Test fun whatIsWrongIsNamedByItsLine() {
        val e = "#EXTINF:-1,News\n"
        refuse("", Kind.NOT_WEB); refuse("<html></html>", Kind.NOT_WEB, 1); refuse("#EXTM3U\n${e}$base/a", Kind.NOT_WEB, 2); refuse("#EXTM3U\n#ONAIR-WEB:2\n${e}$base/a", Kind.NOT_WEB, 2)
        refuse(head, Kind.EMPTY); refuse(head + e, Kind.NO_ADDRESS, 3); refuse(head + e + e + "$base/a", Kind.NO_ADDRESS, 3); refuse(head + "$base/a", Kind.BAD_LINE, 3)
        refuse(head + e + "$base/a\n" + e + "$base/a", Kind.DOUBLE, 6); refuse(head + e + "#ONAIR-SCRIPT:/x\n$base/a", Kind.BAD_LINE, 4); refuse(head + "#EXTINF:-1\n$base/a", Kind.BAD_LINE, 3)
        refuse(head + e + "#ONAIR-ORIGIN:https://b.example.org\n$base/a", Kind.BAD_LINE, 4); refuse(head + "#ONAIR-ORIGIN:https://b.example.org/x\n" + e + "$base/a", Kind.BAD_ADDRESS, 3)
        refuse(head + (1..7).joinToString("") { "#ONAIR-ORIGIN:https://b$it.example.org\n" } + e + "$base/a", Kind.BAD_LINE, 9); refuse(head + e + "#ONAIR-FRAME://b.example.org/x\n$base/a", Kind.BAD_ADDRESS, 4); refuse(head + e + "#ONAIR-FRAME:/x?y\n$base/a", Kind.BAD_ADDRESS, 4)
        refuse(head + (0..500).joinToString("") { "$e$base/$it\n" }, Kind.TOO_MANY); assertEquals(500, read(head + (1..500).joinToString("") { "$e$base/$it\n" }).channels.size)
        assertEquals(Kind.TOO_BIG, (runCatching { WebStore.read(ByteArray(300_000) { 35 }.inputStream()) }.exceptionOrNull() as WebProblem).kind); assertEquals(Kind.NOT_WEB, (runCatching { WebStore.read(byteArrayOf(-1, -2, 0, 65).inputStream()) }.exceptionOrNull() as WebProblem).kind)
        for (u in listOf("http://watch.example.org/a", "https://127.0.0.1/a", "https://localhost/a", "https://[::1]/a", "https://box.local/a", "javascript:alert(1)", "https://user@watch.example.org/a", "data:text/plain,x", "$base/%2e/a", "$base/../a", "$base/a%2Fb", "$base:443/a", "$base/a#b", "file:///a", "content://x/a", "$base/a|Cookie=x", "https://2130706433/a", "https://watch.example.org.\u200B/a", "https:/watch.example.org/a", "https://a..example.org/")) { assertNull(u, WebRules.page(u)); refuse("$head$e$u", Kind.BAD_ADDRESS, 4) }
    }

    @Test fun aPageStaysWhereItIs() {
        val f = read(head + "#ONAIR-ORIGIN:https://view.example.org\n#EXTINF:-1,A\n#ONAIR-ALT:/watch/a\n$base/a"); val c = f.channels[0]; val sites = listOf(base) + f.sites
        for (u in listOf("$base/a", "$base/a/", "https://view.example.org/watch/a", "https://WATCH.example.org/a")) assertTrue(u, WebRules.allows(c, sites, u))
        for (u in listOf("$base/b", "$base/a?x=1", "$base/", "https://view.example.org.evil.example/a", "https://other.example.org/a", "http://watch.example.org/a", "intent://a", "market://a", "")) assertFalse(u, WebRules.allows(c, sites, u))
        assertNull(WebRules.site("https://a.example.org/x")); assertNull(WebRules.site("https://a.example.org\" onload")); assertNull(WebRules.site(null)); assertEquals("https://a.example.org", WebRules.site("https://a.example.org"))
        // (Neither the list nor a channel says its address when it is written somewhere.)
        assertFalse("example" in c.toString() + f.channels)
    }

    @Test fun listsAreKept() = runBlocking {
        val dir = File.createTempFile("web", "").apply { delete(); mkdirs() }; val scope = CoroutineScope(Dispatchers.IO); val s = WebStore(dir, scope)
        fun now() = s.lists.value.orEmpty()
        assertEquals(emptyList<Any>(), s.lists.first { it != null })
        s.save(read("$head#EXTINF:-1,A\n$base/a\n#EXTINF:-1,B\n$base/b"), "Mine", null); val l = now().single(); val a = l.channels[0].id
        s.allow(l.id, "https://far.example.net"); s.allow(l.id, "javascript:x"); assertEquals(listOf("https://far.example.net"), now().single().players)
        // An allowed player is not a place the page may go to.
        assertEquals(listOf(base), now().single().sitesFor(l.channels[0])); assertTrue("https://far.example.net" in now().single().allSites())
        assertTrue(s.add("C", "$base/c", l.id, "x")); assertFalse(s.add("C", "$base/c", l.id, "x")); assertTrue(s.add("A", "$base/a", null, "My pages")); assertEquals(listOf("Mine", "My pages"), now().map { it.name })
        // Renewed from a file: the same page keeps its id, the players are asked about again.
        s.save(read("$head#EXTINF:-1,A new\n$base/a\n#EXTINF:-1,D\n$base/d"), "other", l.id); now().first().let { assertEquals("Mine", it.name); assertEquals(a, it.channels[0].id); assertEquals(listOf("A new", "D"), it.channels.map { c -> c.title }); assertTrue(it.players.isEmpty()) }
        s.save(read("$head#EXTINF:-1,A\n$base/a"), "Mine", null); assertEquals("Mine 2", now().last().name)
        val again = WebStore(dir, scope); assertEquals(now(), again.lists.first { it != null })
        s.removeChannel(now().last().channels[0].id); assertEquals(2, now().size); s.removeList(l.id); assertEquals(listOf("My pages"), now().map { it.name })
        File(dir, "web_channels.json").writeText("{broken"); val bad = WebStore(dir, scope); assertEquals(0, bad.lists.first { it != null }!!.size); assertTrue(bad.add("Z", "$base/z", null, "New")); dir.deleteRecursively(); Unit
    }

    @Test fun thePictureStaysInItsWindow() {
        val up = PictureGeometry(684, 1536, 420, true); assertEquals(0, up.pageTop); assertEquals(1536, up.pageHeight); assertTrue(up.includes(0f, 576f)); assertFalse(up.includes(100f, 70f))
        val side = PictureGeometry(1536, 684, 420, true); assertEquals(160, side.left); assertEquals(1216, side.width); assertEquals(-420, side.pageTop); assertFalse(side.includes(1376f, 683f))
        for (w in listOf(320, 685, 1080, 1920, 2560, 3840)) for (h in listOf(240, 721, 1080, 1537, 2424)) for (d in 1..4) {
            val g = PictureGeometry(w, h, 240 * d, true); assertTrue(g.top >= 0 && g.left >= 0 && g.left + g.width <= w && g.top + g.height <= h); assertEquals(h, g.pageTop * 2 + g.pageHeight); assertTrue(abs(g.width * 9.0 / 16 - g.height) < 4.01)
            val o = PictureGeometry(w, h, 240 * d, false); assertEquals(listOf(w, h, h, 0), listOf(o.width, o.height, o.pageHeight, o.pageTop))
        }
    }

    @Test fun waitingForThePlayer() {
        assertEquals(Action.WAIT, PlaybackGate.decide(7_000, false, false, false, false, false, 0)); assertEquals(Action.OPEN, PlaybackGate.decide(900, false, false, false, true, false, 0)); assertEquals(Action.WAIT, PlaybackGate.decide(40_000, false, false, false, true, true, 1)); assertEquals(Action.OFFER, PlaybackGate.decide(4_000, false, false, false, true, false, 1))
        assertEquals(Action.TIMEOUT, PlaybackGate.decide(33_000, false, false, false, false, false, 0)); assertEquals(Action.WAIT, PlaybackGate.decide(3_600_000, false, false, true, false, false, 1)); assertEquals(Action.TIMEOUT, PlaybackGate.decide(19_000, true, false, false, true, false, 1)); assertEquals(Action.WAIT, PlaybackGate.decide(19_000, true, true, false, true, false, 1))
    }
}
