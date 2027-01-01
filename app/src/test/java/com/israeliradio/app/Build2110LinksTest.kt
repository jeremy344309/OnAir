package com.israeliradio.app

import com.israeliradio.app.tv.M3uReader
import com.israeliradio.app.tv.TvRepository
import com.israeliradio.app.web.YouTubeLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** YouTube links: what is one, what only looks like one. (Every id here is made up.) */
class Build2110LinksTest {
    private val id = "AAAAAAAAAA0"
    private fun of(path: String, host: String = "www.youtube.com") = YouTubeLink.of("https://$host/$path")

    @Test fun everyKindOfLinkIsRead() {
        for (l in listOf(of("watch?v=$id"), of("watch?v=$id&feature=share", "m.youtube.com"), of("$id?si=made-up", "youtu.be"), of("embed/$id"), of("live/$id?feature=share"), of("v/$id"), YouTubeLink.of("youtu.be/$id"), YouTubeLink.of("http://youtube.com/watch?v=$id"))) { assertEquals(id, l?.video); assertFalse(l!!.tall); assertNull(l.list) }
        assertTrue(of("shorts/$id")!!.tall)
        val p = of("playlist?list=PLmadeup_-0")!!; assertNull(p.video); assertEquals("PLmadeup_-0", p.list); assertEquals(p, of("embed/videoseries?list=PLmadeup_-0"))
        val both = of("watch?v=$id&list=PLmadeup_-0&index=3&t=1m30s")!!; assertEquals(id, both.video); assertEquals("PLmadeup_-0", both.list); assertEquals(90, both.start); assertEquals(both, YouTubeLink.of(both.address)); assertEquals(p, YouTubeLink.of(p.address))
    }

    @Test fun whatOnlyLooksLikeOneIsRefused() {
        for (a in listOf("https://www.youtube.com.example.org/watch?v=$id", "https://example.org/watch?v=$id", "https://notyoutube.com/watch?v=$id", "https://www.youtube.com@example.org/watch?v=$id", "https://user:word@www.youtube.com/watch?v=$id", "https://www.youtube.com:8443/watch?v=$id",
            "javascript:alert(1)", "file:///youtube.com/watch?v=$id", "https://www.youtube.com/watch?v=short", "https://www.youtube.com/watch?v=${id}x", "https://www.youtube.com/watch?v=$id&v=BBBBBBBBBB0", "https://www.youtube.com/", "https://www.youtube.com/@somebody", "https://www.youtube.com/playlist", "https://www.youtube.com/redirect?q=https://example.org",
            "https://youtu.be/$id/more", "https://www.youtube.com/watch?v=AAAAAAAA\"A0", "", "   ")) assertNull(a, YouTubeLink.of(a))
        // The same word twice is no contradiction.
        assertNotNull(YouTubeLink.of("https://www.youtube.com/watch?v=$id&v=$id"))
    }

    @Test fun momentsAreRead() { for ((t, s) in listOf("90" to 90, "90s" to 90, "1m30s" to 90, "1h2m3s" to 3723, "2m" to 120, "" to 0, "soon" to 0, "-5" to 0, null to 0)) assertEquals(t, s, YouTubeLink.seconds(t)) }

    @Test fun aSharedTextAndItsName() {
        assertEquals(id, YouTubeLink.inText("Look at this (https://youtu.be/$id?si=made-up).")?.video); assertEquals(id, YouTubeLink.inText("קודם מילים https://www.youtube.com/shorts/$id ואחר כך עוד")?.video)
        assertNull(YouTubeLink.inText("https://example.org/?go=https://youtu.be/$id")); assertNull(YouTubeLink.inText("news about youtube.com today")); assertNull(YouTubeLink.inText(""))
        assertEquals("Harbor at night", YouTubeLink.nameIn("Watch \"Harbor at night\" on YouTube")); assertEquals("הנמל \"הישן\" בלילה", YouTubeLink.nameIn("צפייה בסרטון \"הנמל \"הישן\" בלילה\" ב-YouTube")); assertEquals("", YouTubeLink.nameIn(null)); assertEquals("", YouTubeLink.nameIn("A video"))
    }

    @Test fun onlyYouTubesOwnPagesOpenOutside() {
        for (a in listOf("https://www.youtube.com/watch?v=$id", "https://accounts.google.com/x", "https://policies.google.com/privacy", "https://youtu.be/$id")) assertTrue(a, YouTubeLink.isOurs(a))
        for (a in listOf("http://www.youtube.com/", "https://example.org/", "https://youtube.com.example.org/", "intent://youtube.com", "https://a@www.youtube.com/")) assertFalse(a, YouTubeLink.isOurs(a))
    }

    @Test fun inAListTheyStandApart() {
        val m3u = "#EXTM3U\n#EXTINF:-1,Harbor Live\nhttps://www.youtube.com/watch?v=$id\n#EXTINF:-1,Market TV\nhttps://tv.example.org/market.m3u8\n#EXTINF:-1 group-title=\"backups\",Market TV\nhttps://youtu.be/BBBBBBBBBB0\n#EXTINF:-1 onair=\"web\",Square\nhttps://www.youtube.com/live/CCCCCCCCCC0\n"
        val c = TvRepository.videosApart(M3uReader.channels(M3uReader.parse(m3u).channels)); fun ch(n: String) = c.first { it.name == n && it.backupOf == null }
        assertTrue(ch("Harbor Live").isVideo); assertTrue(ch("Square").isVideo); assertTrue(ch("Harbor Live").isWeb)
        // Beside an ordinary broadcast it is left out: nothing falls back to it unseen.
        ch("Market TV").let { assertFalse(it.isVideo); assertEquals(listOf("https://tv.example.org/market.m3u8"), it.sources.map { s -> s.url }); assertFalse(it.isWeb) }
    }
}
