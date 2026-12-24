package com.israeliradio.app

import com.israeliradio.app.lyrics.Lyrics
import com.israeliradio.app.schedule.ISRAEL
import com.israeliradio.app.tv.ChannelTest
import com.israeliradio.app.tv.ScreenMode
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.fittingMode
import com.israeliradio.app.ui.GROUP_ALL
import com.israeliradio.app.ui.GROUP_FAVORITES
import com.israeliradio.app.ui.GROUP_RECENT
import com.israeliradio.app.ui.GuideDays
import com.israeliradio.app.ui.GuideItem
import com.israeliradio.app.ui.GuideSteps
import com.israeliradio.app.ui.GuideWhen
import com.israeliradio.app.ui.channelsOf
import com.israeliradio.app.ui.searchChannels
import com.israeliradio.app.ui.tvGroups
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Screens' own logic, new in 2.1. Channels are made up. */
class Build210UiTest {
    private val h = 3600_000L
    private fun ch(id: String, n: Int?, name: String, group: String) = TvChannel(id, n, name, group = group)

    @Test fun guideDayOnClockChanges() {
        // Israel's clocks went forward on 27 March 2026 at 2:00 and back on 25 October 2026 at 2:00.
        for ((day, hours) in listOf(LocalDate.of(2026, 3, 27) to 23L, LocalDate.of(2026, 10, 25) to 25L, LocalDate.of(2026, 6, 1) to 24L)) {
            val a = GuideDays.start(day, ISRAEL); val b = GuideDays.start(day.plusDays(1), ISRAEL)
            assertEquals(hours * h, b - a)
            // "Tonight" is 20:00 on the clock whatever happened that morning.
            val t = GuideDays.openAt(GuideWhen.TONIGHT, day, ISRAEL, a)
            assertEquals(20, Instant.ofEpochMilli(t).atZone(ISRAEL).hour)
            assertTrue(t in a until b)
        }
        val ny = ZoneId.of("America/New_York")
        // Just before midnight in New York it is already tomorrow in Israel.
        val late = Instant.parse("2026-12-25T04:30:00Z").toEpochMilli()
        assertEquals(LocalDate.of(2026, 12, 24), GuideDays.day(GuideWhen.NOW, null, ny, late))
        assertEquals(LocalDate.of(2026, 12, 25), GuideDays.day(GuideWhen.NOW, null, ISRAEL, late))
        assertEquals(LocalDate.of(2026, 12, 26), GuideDays.day(GuideWhen.TOMORROW, null, ISRAEL, late))
    }

    @Test fun onlyWhatShowsIsDrawn() {
        val l = (0 until 2000).map { GuideItem("a", it * h, (it + 1) * h, "p$it") }
        assertEquals(listOf("p10", "p11"), GuideDays.visible(l, 10 * h + 1, 12 * h).map { it.title })
        assertEquals(emptyList<GuideItem>(), GuideDays.visible(l, 3000 * h, 3001 * h))
        assertEquals(3, GuideDays.visible(l, 0, 3 * h).size)
    }

    @Test fun remoteStepsThroughGuide() {
        val l = listOf(GuideItem("a", 0, 2 * h, "one"), GuideItem("a", 2 * h, 3 * h, "two"), GuideItem("a", 5 * h, 6 * h, "after a gap"))
        val now = h
        assertEquals("one", GuideSteps.at(l, now)?.title)
        val t2 = GuideSteps.later(l, now, 30 * h)!!; assertEquals("two", GuideSteps.at(l, t2)?.title)
        val t3 = GuideSteps.later(l, t2, 30 * h)!!; assertEquals("after a gap", GuideSteps.at(l, t3)?.title)
        assertNull(GuideSteps.later(l, t3, 30 * h))
        val back = GuideSteps.earlier(l, t3, now)!!; assertEquals("two", GuideSteps.at(l, back)?.title)
        val first = GuideSteps.earlier(l, back, now)!!; assertEquals("one", GuideSteps.at(l, maxOf(first, now))?.title)
        // Nothing before now: the remote leaves the guide for the menu.
        assertNull(GuideSteps.earlier(l, maxOf(first, now), now))
        // A channel without a schedule can still be crossed.
        assertNull(GuideSteps.at(emptyList(), now)); assertTrue(GuideSteps.later(emptyList(), now, 30 * h)!! > now)
        assertNull(GuideSteps.earlier(emptyList(), now, now))
    }

    @Test fun groupsAndSearch() {
        val l = listOf(ch("1", 11, "North One | צפון אחת", "News"), ch("2", 12, "Harbor TV", "News"), ch("3", 21, "Kite Kids | עפיפון", "Kids"))
        assertEquals(listOf("News", "Kids", GROUP_ALL), tvGroups(l, emptyList(), emptyList()))
        assertEquals(listOf(GROUP_FAVORITES, "News", "Kids", GROUP_RECENT, GROUP_ALL), tvGroups(l, listOf("3"), listOf("1", "2")))
        assertEquals(listOf("3", "1"), channelsOf(GROUP_FAVORITES, l, listOf("3", "1", "gone"), emptyList()).map { it.id })
        assertEquals(listOf("1", "2"), searchChannels(l, "1").map { it.id })
        assertEquals(listOf("3"), searchChannels(l, "עפיפ").map { it.id })
        assertEquals(listOf("2"), searchChannels(l, "harb").map { it.id })
        assertEquals(emptyList<TvChannel>(), searchChannels(l, "  "))
        // One group only: "All" would say the same thing twice.
        assertEquals(listOf("News"), tvGroups(l.take(2), emptyList(), emptyList()))
    }

    @Test fun channelTestFollowsPlaylists() {
        val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nlow/index.m3u8?a=1\n#EXT-X-STREAM-INF:BANDWIDTH=2\nhigh/index.m3u8\n"
        assertEquals("https://example.org/live/low/index.m3u8?a=1", ChannelTest.nextLink(master, "https://example.org/live/main.m3u8?k=9"))
        val media = "#EXTM3U\n#EXTINF:6,\nseg1.ts\n#EXTINF:6,\n/abs/seg2.ts\n"
        assertEquals("https://example.org/abs/seg2.ts", ChannelTest.nextLink(media, "https://example.org/live/low/index.m3u8"))
        assertNull(ChannelTest.nextLink("#EXTM3U\n", "https://example.org/x"))
    }

    @Test fun refreshRateFitsThePictures() {
        val m60 = ScreenMode(1, 3840, 2160, 60f)
        val modes = listOf(m60, ScreenMode(2, 3840, 2160, 50f), ScreenMode(3, 1920, 1080, 50f), ScreenMode(4, 3840, 2160, 59.94f), ScreenMode(5, 3840, 2160, 24f))
        assertEquals(2, fittingMode(m60, modes, 25f)); assertEquals(2, fittingMode(m60, modes, 50f))
        assertEquals(1, fittingMode(m60, modes, 30f)); assertEquals(1, fittingMode(m60, modes, 29.97f)) // (a tenth of a percent isn't worth a black screen)
        assertEquals(5, fittingMode(m60, modes, 24f))
        assertNull(fittingMode(m60, listOf(m60), 25f))
    }

    @Test fun lyricsTag() {
        val live = Lyrics.fromText("[00:01.00]one\n[00:05.00]two\n[00:09.00]three", "x")
        val plain = Lyrics.fromText("one\ntwo\nthree", "x")
        assertEquals("LIVE", com.israeliradio.app.ui.lyricsTagOf(live, true).name)
        // Timed words are of no use when the place in the song can't be found.
        assertEquals("TEXT", com.israeliradio.app.ui.lyricsTagOf(live, false).name)
        assertEquals("TEXT", com.israeliradio.app.ui.lyricsTagOf(plain, true).name)
        assertEquals("NONE", com.israeliradio.app.ui.lyricsTagOf(null, true).name)
    }

    @Test fun systemLogKeepsOnlyWebsites() {
        val t = Diag.hostsOnly("GET https://user:pw@tv.example.org:8443/live/abc.m3u8?token=xyz failed, see (http://other.example/a)")
        assertEquals("GET https://tv.example.org:8443/… failed, see (http://other.example/…)", t)
    }
}
