package com.israeliradio.app

import com.israeliradio.app.songinfo.Gates
import com.israeliradio.app.songinfo.HttpStatus
import com.israeliradio.app.songinfo.ITunesParser
import com.israeliradio.app.songinfo.PoliteGate
import com.israeliradio.app.songinfo.RawSong
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.songinfo.SourceBusy
import com.israeliradio.app.songinfo.TrackTables
import com.israeliradio.app.songinfo.WikiInfobox
import com.israeliradio.app.songinfo.WikidataParser
import com.israeliradio.app.songinfo.Zemereshet
import com.israeliradio.app.songinfo.albumLine
import com.israeliradio.app.songinfo.artistsMatch
import com.israeliradio.app.songinfo.fillFrom
import com.israeliradio.app.songinfo.titlesMatch
import com.israeliradio.app.songid.ShazamClient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The three songs the app used to miss (all have Hebrew Wikipedia pages), and the new sources. */
class HebrewSourcesTest {
    private fun res(name: String) = javaClass.classLoader!!.getResource(name)!!.readText()
    private fun wikitext(name: String) = WikiInfobox.wikitextOf(res(name))!!

    @Test fun einavBoxWithoutPerformerNeedsWikidata() {
        val text = wikitext("hewiki_einav_wikitext.json")
        val artists = listOf("Jane Bordeaux", "ג'יין בורדו")
        // The infobox names no performer: accepted only when Wikidata says this band sings it.
        assertNull(WikiInfobox.hebrewCredits(text, "עינב", artists, "עינב (שיר)", verified = false))
        val c = WikiInfobox.hebrewCredits(text, "עינב", artists, "עינב (שיר)", verified = true)!!
        assertEquals(listOf("דורון טלמון"), c.lyricists.map { it.he })
        assertEquals(listOf("דורון טלמון"), c.composers.map { it.he })
        assertEquals("ג'יין בורדו (אלבום)", c.albumPage)
    }

    @Test fun yihyeLanuTovTwoLyricists() {
        val c = WikiInfobox.hebrewCredits(wikitext("hewiki_yihye_wikitext.json"), "יהיה לנו טוב", listOf("Dikla", "דיקלה"), "יהיה לנו טוב", verified = false)!!
        assertEquals(listOf("דיקלה", "מור שלומוביץ"), c.lyricists.map { it.he })
        assertEquals(listOf("דיקלה"), c.composers.map { it.he })
        assertEquals("ואם פרידה", c.albumPage)
    }

    @Test fun leitimPicksTheRightBoxOfTwo() {
        val text = wikitext("hewiki_leitim_wikitext.json")
        assertEquals(2, WikiInfobox.allParams(text).size)
        val raash = WikiInfobox.hebrewCredits(text, "לעיתים", listOf("Ra'ash", "רעש"), "לעיתים", verified = false)!!
        assertEquals(listOf("ג'וני שועלי"), raash.lyricists.map { it.he })
        assertEquals(1994, raash.year)
        // Shlomo Artzi's 1998 cover is the second box: its own year.
        val artzi = WikiInfobox.hebrewCredits(text, "לעיתים", listOf("שלמה ארצי"), "לעיתים", verified = false)!!
        assertEquals(1998, artzi.year)
        // Someone else entirely: nothing.
        assertNull(WikiInfobox.hebrewCredits(text, "לעיתים", listOf("עומר אדם"), "לעיתים", verified = false))
    }

    @Test fun wikidataItems() {
        val items = WikidataParser.items(res("wikidata_items.json"))
        val everywhere = WikidataParser.items("""{"entities":{"Q1":{"labels":{"mul":{"language":"mul","value":"Paper Boats"}},"aliases":{"mul":[{"language":"mul","value":"Boats"}]},"claims":{}},"Q2":{"labels":{"mul":{"value":"All"},"en":{"value":"English"}},"claims":{}}}}""")
        assertEquals("Paper Boats", everywhere.getValue("Q1").labelEn); assertEquals(listOf("Paper Boats", "Boats"), everywhere.getValue("Q1").names); assertEquals("English", everywhere.getValue("Q2").labelEn)
        val einav = items["Q97214224"]!!
        assertEquals(listOf("Q20502554"), einav.performers)
        assertEquals(listOf("Q64682743"), einav.lyricists)
        assertEquals(listOf("Q64682743"), einav.composers)
        assertTrue("Q97211988" in einav.albums)
        assertEquals("עינב (שיר)", einav.hewiki)
        assertEquals(2014, einav.year)
        assertEquals(listOf("Q12405808"), items["Q55267022"]!!.lyricists) // Wikidata lists only one lyricist
        val pages = WikidataParser.pagesWithItems(res("hewiki_search_einav.json"))
        assertEquals("עינב (שיר)" to "Q97214224", pages[1])
        // Pages that don't exist (asked for by exact title) are left out.
        val direct = """{"query":{"pages":{"-1":{"ns":0,"title":"לעיתים (שיר)","missing":""},"123":{"pageid":123,"ns":0,"title":"לעיתים","pageprops":{"wikibase_item":"Q115120619"}}}}}"""
        assertEquals(listOf("לעיתים" to "Q115120619"), WikidataParser.pagesWithItems(direct))
    }

    @Test fun albumTrackTable() {
        val html = WikidataParser.parsedHtml(res("hewiki_veim_preida_html.json"))!!
        val row = TrackTables.rows(html).single { titlesMatch(it.title, "יהיה לנו טוב") }
        assertEquals(listOf("דיקלה", "מור שלומוביץ"), row.lyricists)
        assertEquals(listOf("דיקלה"), row.composers)
        // A track list with only titles and lengths gives no rows (no writers to take).
        val noCredits = WikidataParser.parsedHtml(res("hewiki_jane_bordeaux_album_html.json"))!!
        assertTrue(TrackTables.rows(noCredits).isEmpty())
    }

    @Test fun zemereshetPages() {
        val song = Zemereshet.song(res("zemereshet_song.html"))!!
        assertEquals("זמר", Zemereshet.baseTitle(song.title))
        assertEquals(listOf("אברהם שלונסקי"), song.lyricists)
        assertEquals(listOf("מרק לברי"), song.composers)
        assertTrue(song.performers.contains("יפה ירקוני"))
        val results = Zemereshet.results(res("zemereshet_search.html"))
        assertTrue(results.size >= 5)
        assertTrue(results.all { it.second.startsWith("song.asp") })
    }

    @Test fun shazamIds() {
        val m = ShazamClient.parse(res("shazam_kan_gimel.json"))!!
        assertEquals("IL5841516070", m.isrc)
        assertEquals("1113042040", m.appleId)
    }

    @Test fun strictArtistMatching() {
        assertFalse(artistsMatch("עומר אדם", "עומר דן"))
        assertFalse(artistsMatch("The Beatles", "The Who"))
        assertTrue(artistsMatch("Gotye feat. Kimbra", "Gotye"))
        assertTrue(artistsMatch("Bob Marley & The Wailers", "Bob Marley"))
        assertTrue(artistsMatch("Destiny's Child,Wyclef Jean", "Destiny's Child"))
        assertTrue(artistsMatch("Yehunatan Gefen", "Yehonatan Gefen"))
        assertTrue(artistsMatch("Red Hot Chili Peppers", "The Red Hot Chili Peppers"))
        assertTrue(artistsMatch("סטטיק ובן אל תבורי", "בן אל תבורי"))
        assertTrue(artistsMatch("אילן ואילנית", "אילן ואילנית"))
    }

    @Test fun strictTitleMatching() {
        assertFalse(titlesMatch("אהבה גדולה", "אהבה"))
        assertFalse(titlesMatch("אהבה", "אהבה גדולה"))
        assertTrue(titlesMatch("יהלומים - בלינג בלינג", "יהלומים"))
        assertTrue(titlesMatch("Somebody That I Used to Know", "Somebody That I Used To Know (feat. Kimbra)"))
        assertTrue(titlesMatch("בית־ספר", "בית ספר"))
    }

    @Test fun iTunesMatchesHebrewArtistByOtherName() {
        val text = """{"results":[{"kind":"song","trackId":934893392,"trackName":"יהיה לנו טוב","artistName":"Dikla","collectionName":"ואם פרידה","releaseDate":"2014-06-01T07:00:00Z"}]}"""
        val m = ITunesParser.parse(text, RawSong("דיקלה", "יהיה לנו טוב"), listOf("Dikla"))!!
        assertEquals("ואם פרידה", m.album)
        assertEquals("934893392", m.appleId)
    }

    @Test fun albumNamedAfterTitleSongIsShown() {
        val s = SongInfo(artist = "רעש", title = "רעש", album = "רעש", year = 1994)
        assertEquals("רעש · 1994", albumLine(s, hebrew = true))
        assertEquals("סינגל · 2015", albumLine(s.copy(album = "X - Single", year = 2015), hebrew = true))
    }

    @Test fun refreshNeverErasesCredits() {
        val old = SongInfo(artist = "a", title = "t", lyricists = listOf(com.israeliradio.app.songinfo.Person(he = "x")), album = "A", creditSource = "wikipedia")
        val empty = SongInfo(artist = "a", title = "t")
        val merged = empty.fillFrom(old)
        assertEquals(old.lyricists, merged.lyricists)
        assertEquals("A", merged.album)
        assertEquals("wikipedia", merged.creditSource)
    }

    @Test fun gatePausesAndSkipsWhenBusy() = runBlocking {
        var now = 1_000_000L
        val gate = PoliteGate("test", 100, maxWaitMs = 5_000, clock = { now })
        try {
            gate.run<String> { throw HttpStatus(503, 120_000) }
            fail()
        } catch (e: HttpStatus) { }
        // A second caller makes no request during the pause the site asked for.
        var called = false
        try {
            gate.run { called = true; "x" }
            fail()
        } catch (e: SourceBusy) { }
        assertFalse(called)
        now += 121_000
        assertEquals("x", gate.run { "x" })
        assertEquals(120_000L, PoliteGate.parseRetryAfter("120"))
        assertNotNull(PoliteGate.parseRetryAfter("Wed, 21 Oct 2099 07:28:00 GMT"))
        assertNull(PoliteGate.parseRetryAfter("soon"))
        // Separate sites have separate gates.
        assertTrue(Gates.musicBrainz !== Gates.wikimedia)
    }
}
