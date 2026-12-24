package com.israeliradio.app

import com.israeliradio.app.playback.SongGap
import com.israeliradio.app.playback.SwappedStations
import com.israeliradio.app.playback.isKanStream
import com.israeliradio.app.playback.liveOffsetMs
import com.israeliradio.app.playback.shazamStillOn
import com.israeliradio.app.schedule.LiveInfo
import com.israeliradio.app.schedule.LiveSegment
import com.israeliradio.app.songid.SongIdentifier
import com.israeliradio.app.songinfo.HttpStatus
import com.israeliradio.app.songinfo.PeopleLookup
import com.israeliradio.app.songinfo.PersonInfo
import com.israeliradio.app.songinfo.PoliteGate
import com.israeliradio.app.songinfo.RawSong
import com.israeliradio.app.songinfo.SongEnricher
import com.israeliradio.app.songinfo.SongHint
import com.israeliradio.app.songinfo.SourceBusy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The radio fixes of 2.1. */
class Build210RadioTest {
    private val t0: Instant = Instant.parse("2026-12-23T15:46:00Z")
    private fun at(sec: Long) = t0.plusSeconds(sec)

    // ---- An old Shazam song must not return

    @Test fun shazamSongDoesNotReturnAfterTheStationNamedAnother() {
        // Station song A, Shazam hears B at 100 s, the station names C at 300 s, then a gap at 520 s.
        assertTrue(shazamStillOn(at(100), 20.0, at(0), at(120), 200_000))
        assertFalse(shazamStillOn(at(100), 20.0, at(300), at(520), 200_000))
        // The case from the log: fourteen minutes later, with no other station song.
        assertFalse(shazamStillOn(at(0), 0.0, Instant.EPOCH, at(840), null))
        // Its length unknown: about six minutes.
        assertTrue(shazamStillOn(at(0), 0.0, Instant.EPOCH, at(300), null))
        // Heard near its end: over soon after.
        assertFalse(shazamStillOn(at(0), 180.0, Instant.EPOCH, at(90), 200_000))
        assertTrue(shazamStillOn(at(0), 180.0, Instant.EPOCH, at(40), 200_000))
    }

    @Test fun shortHolesInTheFeedDontFlicker() {
        val a = RawSong("A", "One"); val g = SongGap()
        assertEquals(a, g.next(a, null, at(0), null, false, at(0)))
        assertEquals(a, g.next(null, a, at(0), 200_000, false, at(20))); assertTrue(g.bridging)
        assertEquals(a, g.next(null, a, at(0), 200_000, false, at(40)))
        // Back again: the count starts over.
        assertEquals(a, g.next(a, a, at(0), 200_000, false, at(60))); assertFalse(g.bridging)
        assertEquals(a, g.next(null, a, at(0), 200_000, false, at(80)))
        assertNull(g.next(null, a, at(0), 200_000, false, at(126)))
        // The feed moved on, or the song's length is over: at once.
        assertNull(g.next(null, a, at(0), null, true, at(130)))
        assertNull(g.next(null, a, at(0), 100_000, false, at(140)))
        assertNull(g.next(null, null, at(0), null, false, at(150)))
    }

    @Test fun feedMovedOn() {
        val song = LiveSegment("Show", "Artist - Title", at(0), at(100)); val talk = LiveSegment("News", "News", at(110), null)
        assertFalse(LiveInfo(listOf(song), null, null).movedOn(at(130)))
        assertTrue(LiveInfo(listOf(song, talk), null, null).movedOn(at(130)))
        assertFalse(LiveInfo(listOf(song, talk), null, null).movedOn(at(105)))
    }

    // ---- MusicBrainz

    @Test fun aBusyAnswerPausesOnlyBriefly() = runTest {
        var now = 0L
        val g = PoliteGate("x", 0, firstPauseMs = 2_500, clock = { now })
        fun fail() { g.slowDown(null) }
        fail(); assertEquals(2_500, g.pauseUntil); now = 2_500; fail(); assertEquals(7_500, g.pauseUntil)
        now = 7_500; fail(); assertEquals(17_500, g.pauseUntil)
        try { g.run { 1 }; throw AssertionError("should be busy") } catch (e: SourceBusy) { }
        now = 17_500; assertEquals(1, g.run { 1 })
        // A good answer: the next pause is short again.
        try { g.run { throw HttpStatus(503) } } catch (e: HttpStatus) { }
        assertEquals(20_000, g.pauseUntil)
        // The site's own wish wins.
        g.slowDown(30_000); assertEquals(47_500, g.pauseUntil)
    }

    // ---- Shazam's pace

    @Test fun fewerQuestionsWhenNothingIsRecognized() {
        assertEquals(listOf(20_000L, 40_000L, 60_000L, 120_000L, 300_000L, 300_000L), (1..6).map { SongIdentifier.afterMiss(it) })
        // Three hours without a match: far fewer than one a minute.
        var t = 0L; var n = 0; while (t < 3 * 3600_000L) { n++; t += SongIdentifier.afterMiss(n) }
        assertTrue("$n", n < 45)
    }

    // ---- Kan

    @Test fun kanPlaysFurtherFromLive() {
        val kan = "https://r.il.cdn-redge.media/livehls/oil/kancdn-live/live/radio/kan_gimel/live.livx/playlist.m3u8"
        assertTrue(isKanStream(kan)); assertEquals(28_000L, liveOffsetMs(kan)); assertEquals(12_000L, liveOffsetMs("https://example.com/a.m3u8")); assertFalse(isKanStream(null))
    }

    // ---- People

    @Test fun bandsAndMembersAreToldApart() {
        val m = PeopleLookup::nameMatches
        assertFalse(m("Van Halen", "Eddie Van Halen")); assertTrue(m("Van Halen", "Van Halen (band)"))
        assertFalse(m("Michael Anthony", "Anthony Michael Hall")); assertFalse(m("Adrian \"IZES\" Marshall", "Chris Marshall"))
        assertTrue(m("Adrian \"IZES\" Marshall", "Adrian Marshall")); assertTrue(m("John Kennedy", "John Fitzgerald Kennedy"))
        assertTrue(m("Talma Alyagon", "Talma Alyagon-Rose")); assertTrue(m("Bryan Adams", "Bryan Adams (singer)"))
    }

    @Test fun shortBandNamesNeedAMatchingSong() {
        val mothers = PersonInfo(query = "THE MOTHERS", found = true, qid = "Q1", isGroup = true, born = "1964", died = "1975")
        assertFalse(SongHint(hebrew = true).fits(mothers)); assertFalse(SongHint(false, 2019).fits(mothers)); assertTrue(SongHint(false, 1968).fits(mothers))
        assertTrue(SongHint(true).fits(mothers.copy(israeli = true, died = null)))
        assertTrue(SongHint(true).fits(PersonInfo(query = "Rita", found = true)))
        assertFalse(SongHint(false, 1955).fits(mothers))
    }

    @Test fun suffixesBracketsAndFolk() {
        assertEquals(listOf("George Pajon, Jr.", "will.i.am"), PeopleLookup.splitArtists("George Pajon, Jr., will.i.am"))
        assertEquals(listOf("Hank Williams, III"), PeopleLookup.splitArtists("Hank Williams, III"))
        assertEquals(listOf("A", "Irene"), PeopleLookup.splitArtists("A, Irene"))
        assertEquals("אליאור אנטווי (בוי אצ'י)", PeopleLookup.closed("אליאור אנטווי (בוי אצ'י"))
        assertEquals("A (B)", PeopleLookup.closed("A (B)")); assertEquals("A", PeopleLookup.closed("A (")); assertEquals("A B", PeopleLookup.closed("A B)"))
        for (f in listOf("עממי צפון אפריקאי", "Traditional", "Traditional, arr. X", "Trad.", "Folk song", "עממי")) assertTrue(f, PeopleLookup.isFolk(f))
        for (f in listOf("Folkways", "Ben Folds", "עממיה", "Tradition", "Folk Implosion")) assertFalse(f, PeopleLookup.isFolk(f))
    }

    // ---- First year

    @Test fun oddStoreYearsAreDropped() {
        fun best(start: Int?, stores: List<Int>, databases: List<Int>) = SongEnricher.Years(start).apply { stores.forEach { store(it) }; databases.forEach { database(it) } }.best()
        assertEquals(1981, best(1964, listOf(1974), listOf(1981)))
        assertEquals(1985, best(1954, listOf(1972), listOf(1985)))
        assertEquals(1976, best(1963, listOf(1965), listOf(1976)))
        // A later reissue in the store never replaces the first year a database knows.
        assertEquals(1969, best(1960, listOf(2005), listOf(1969)))
        assertEquals(1979, best(1960, listOf(1979), listOf(1981)))
        // Before the performer's time.
        assertEquals(2012, best(1999, listOf(1985, 2012), emptyList())); assertNull(best(2010, listOf(1985), emptyList()))
        assertEquals(1962, best(1964, listOf(1962), emptyList()))
        assertNull(best(null, emptyList(), emptyList())); assertNull(best(null, listOf(1), emptyList()))
    }

    // ---- Title and artist the wrong way round

    @Test fun swappedTitles() {
        val raw = RawSong("Stop The Wedding", "Ashe")
        assertTrue(SongEnricher.swapFits(raw, "Ashe", "Stop The Wedding")); assertFalse(SongEnricher.swapFits(raw, "Ashe", "Moral of the Story"))
        assertFalse(SongEnricher.swapFits(RawSong("Bad Company", "Bad Company"), "Bad Company", "Bad Company"))
        assertEquals(RawSong("Ashe", "Stop The Wedding"), raw.flipped())
        val s = SwappedStations(null); assertFalse("x" in s); assertTrue(s.toggle("x")); assertTrue("x" in s); assertFalse(s.toggle("x"))
    }

    // ---- Diagnostics

    @Test fun oldLogLinesAreCleaned() {
        val old = "12-21 09:02:17 [life] playing local:content://com.android/tree/My%20Music/document/Secret Song.mp3\n12-21 09:02:18 [play] galgalatz https://x.example/y"
        val clean = Diag.scrubAll(old)
        assertFalse(clean.contains("Secret")); assertFalse(clean.contains("Music")); assertTrue(clean.contains("galgalatz https://x.example/y")); assertEquals(2, clean.lines().size)
    }
}
