package com.israeliradio.app

import com.israeliradio.app.playback.CarLine
import com.israeliradio.app.playback.CarLineMode
import com.israeliradio.app.playback.Latin
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.tv.ChannelMemory
import com.israeliradio.app.tv.FreezeGuard
import com.israeliradio.app.tv.M3uReader
import com.israeliradio.app.tv.Recovery
import com.israeliradio.app.tv.Step
import com.israeliradio.app.tv.Trouble
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.TvEngine
import com.israeliradio.app.tv.TvPrefs
import com.israeliradio.app.tv.TvProgram
import com.israeliradio.app.tv.TvRepository
import com.israeliradio.app.tv.TvSource
import com.israeliradio.app.tv.XmltvReader
import com.israeliradio.app.tv.fallbackOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.ZonedDateTime
import java.util.zip.GZIPOutputStream

/** Live TV: lists, guide, recovery; and the car radio's text. All channels and links are invented. */
class Build210TvTest {
    private val list = "\uFEFF#EXTM3U url-tvg=\"https://guide.example/a.xml.gz, https://guide.example/b.xml,https://guide.example/c.xml.gz\"\r\n" +
        "#EXTINF:-1 tvg-id=\"ערוץ.ראשון.il\" tvg-chno=\"11\" tvg-logo=\"https://x.example/1.png\" group-title=\"Shore\",First 11 | ראשון 11\r\nhttps://tv.example/1/index.m3u8?key=abc\r\n" +
        "#EXTINF:-1 tvg-id=\"\" tvg-chno=\"701\" group-title=\"Books, Boats and Birds\",Action, Live\r\nhttps://tv.example/2.m3u8\r\n" +
        "#EXTINF:-1 tvg-id=\"ערוץ.ראשון.il\" tvg-chno=\"911\" group-title=\"Shore backups\",First 11 backup | ראשון 11 גיבוי\r\nhttps://tv.example/3.m3u8\r\n" +
        "#EXTINF:-1 tvg-id=\"ערוץ.ראשון.il\" tvg-chno=\"912\" group-title=\"Shore backups\",First 11 with subtitles | ראשון 11 כתוביות\r\nhttps://tv.example/4.m3u8\r\n" +
        "#EXTINF:-1 group-title=\"Shore backups\",Second backup\r\nhttps://tv.example/5.m3u8\r\n" +
        "#EXTINF:-1,Second\r\n#EXTVLCOPT:http-user-agent=Agent/1\r\n#EXTVLCOPT:http-referrer=https://ref.example/\r\nhttps://tv.example/6.m3u8\r\n" +
        "#EXTINF:-1,No link\r\n#EXTINF:-1 broken=\"x,Lost quote\r\nhttps://tv.example/7.m3u8|User-Agent=Two%2F2\r\n" +
        "#EXTINF:-1,Odd\r\nrtmp://tv.example/8\r\nnot a link\r\n"

    @Test fun readsAnAwkwardList() {
        val r = M3uReader.parse(list)
        assertEquals(listOf("https://guide.example/a.xml.gz", "https://guide.example/b.xml", "https://guide.example/c.xml.gz"), r.guides)
        assertEquals(7, r.channels.size); assertEquals(3, r.skipped)
        val (a, b) = r.channels
        assertEquals("First 11 | ראשון 11", a.name); assertEquals(11, a.number); assertEquals("ערוץ.ראשון.il", a.guideId); assertEquals("Shore", a.group)
        assertEquals("Books, Boats and Birds", b.group); assertEquals("Action, Live", b.name); assertNull(b.guideId)
        val f = r.channels[5]; assertEquals("Agent/1", f.userAgent); assertEquals("https://ref.example/", f.referrer)
        assertEquals("Lost quote", r.channels[6].name); assertEquals("Two/2", r.channels[6].userAgent); assertEquals("https://tv.example/7.m3u8", r.channels[6].url)
        assertTrue(M3uReader.parse("<html>hello</html>").channels.isEmpty()); assertTrue(M3uReader.parse("").channels.isEmpty())
        // Links never show up in a log by accident.
        assertFalse(a.toString().contains("tv.example")); assertFalse(TvSource("https://tv.example/x").toString().contains("tv.example"))
    }

    @Test fun backupsBecomeSources() {
        val c = M3uReader.channels(M3uReader.parse(list).channels)
        val first = c.first { it.number == 11 }
        assertEquals(3, first.sources.size); assertTrue(first.sources.last().special); assertEquals(M3uReader.SUBTITLED, first.sources.last().name); assertFalse(first.sources[1].special)
        assertEquals(2, c.first { it.name == "Second" }.sources.size) // by name, without an id
        val shown = TvRepository.visible(c, TvPrefs()); assertTrue(shown.none { it.group == "Shore backups" }); assertEquals(4, shown.size)
        assertEquals(7, TvRepository.visible(c, TvPrefs(showBackups = true)).size)
        assertEquals("ראשון 11", first.displayName(true)); assertEquals("First 11", first.displayName(false)); assertEquals("Second", c.first { it.name == "Second" }.displayName(true))
        assertEquals(c.size, c.map { it.id }.toSet().size)
        // The same list again: the same ids, so favorites stay.
        assertEquals(c.map { it.id }, M3uReader.channels(M3uReader.parse(list.replace("key=abc", "key=new")).channels).map { it.id })
    }

    @Test fun sourcesAreTriedInOrder() {
        val s = listOf(TvSource("a"), TvSource("b", special = true), TvSource("c"))
        assertEquals(listOf(0, 2, 1), fallbackOrder(s, 0)); assertEquals(listOf(1, 0, 2), fallbackOrder(s, 1)); assertEquals(listOf(2, 0, 1), fallbackOrder(s, 9)); assertTrue(fallbackOrder(emptyList(), 0).isEmpty())
    }

    @Test fun orderAndNumbers() {
        val c = (1..5).map { TvChannel(id = "c$it", number = it * 10, name = "C$it", group = if (it % 2 == 0) "even" else "odd") }
        val o = TvRepository.moved(c.map { it.id }, listOf("c1", "c3", "c5"), "c5", -1)
        assertEquals(listOf("c1", "c5", "c3"), TvRepository.visible(c, TvPrefs(order = o)).filter { it.group == "odd" }.map { it.id })
        assertEquals(listOf("c1", "c2"), TvRepository.moved(listOf("c1", "c2"), listOf("c1", "c2"), "c1", -1))
        assertEquals(listOf("c2", "c1"), TvRepository.moved(listOf("c1", "c2"), listOf("c1", "c2"), "c1", 1))
        assertEquals("c2", TvRepository.byNumber(c, 20)!!.id); assertEquals("c2", TvRepository.byNumber(c, 2)!!.id); assertNull(TvRepository.byNumber(c, 7))
        assertTrue(TvRepository.visible(c, TvPrefs(hidden = setOf("c1"))).none { it.id == "c1" })
        // A channel new in the list comes after its neighbour, not at the end.
        val more = c.toMutableList().apply { add(1, TvChannel(id = "new", name = "New")) }
        assertEquals(1, TvRepository.visible(more, TvPrefs(order = c.map { it.id })).indexOfFirst { it.id == "new" })
    }

    // ---- guide

    @Test fun guideTimes() {
        fun t(s: String) = ZonedDateTime.parse(s).toInstant().toEpochMilli()
        assertEquals(t("2026-12-24T04:00:00Z"), XmltvReader.time("20261224060000 +0200")); assertEquals(t("2026-12-24T06:00:00Z"), XmltvReader.time("20261224060000"))
        assertEquals(t("2026-12-24T11:00:00Z"), XmltvReader.time("202612240600 -0500")); assertEquals(t("2026-12-24T04:00:00Z"), XmltvReader.time("20261224060000 +02:00"))
        // The night Israel's clocks go forward: 01:59 is +0200, 03:00 is +0300, one minute later.
        assertEquals(60_000L, XmltvReader.time("20270326030000 +0300")!! - XmltvReader.time("20270326015900 +0200")!!)
        // The night they go back: the same clock time twice, an hour apart.
        assertEquals(3_600_000L, XmltvReader.time("20261025013000 +0200")!! - XmltvReader.time("20261025013000 +0300")!!)
        assertNull(XmltvReader.time("soon")); assertNull(XmltvReader.time(null)); assertNull(XmltvReader.time("20261399000000 +0000"))
    }

    private val xml = """<?xml version="1.0" encoding="UTF-8"?><!DOCTYPE tv SYSTEM "xmltv.dtd"><tv>
        <channel id="one.il"><display-name>ראשון 11</display-name><display-name>First</display-name></channel><channel id="13"><display-name>13</display-name></channel>
        <channel id="x.us"><display-name>Second HD</display-name></channel>
        <programme start="20261224060000 +0200" stop="20261224070000 +0200" channel="one.il"><title lang="en">Morning &amp; more</title><title lang="he">בוקר</title><desc>About
          it</desc></programme>
        <programme start="20261224070000 +0200" channel="one.il"><title>Later</title></programme>
        <programme start="20261224060000 +0200" stop="20261224070000 +0200" channel="13"><title>Other</title></programme>
        <programme start="20201224060000 +0200" stop="20201224070000 +0200" channel="one.il"><title>Old</title></programme>
        <programme start="20261224080000 +0200" stop="20261224070000 +0200" channel="one.il"><title>Backwards</title></programme></tv>"""

    @Test fun readsAGuideAsAStream() {
        val from = XmltvReader.time("20261224000000 +0000")!!
        for (packed in listOf(false, true)) {
            val bytes = if (!packed) xml.toByteArray() else ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(xml.toByteArray()) } }.toByteArray()
            val out = ArrayList<TvProgram>(); var asked = 0
            val names = XmltvReader.read(ByteArrayInputStream(bytes), from - 1, from + 86_400_000, shiftMs = 3_600_000, wanted = { asked++; assertEquals(3, it.size); setOf("one.il") }) { out += it }
            assertEquals(1, asked); assertEquals(listOf("ראשון 11", "First"), names["one.il"])
            assertEquals(listOf("בוקר", "Later"), out.map { it.title }); assertEquals("About it", out[0].text)
            assertEquals(XmltvReader.time("20261224070000 +0200"), out[0].start); assertEquals(0L, out[1].end)
        }
    }

    @Test fun guideChannelsAreMatchedCarefully() {
        val guide = mapOf("one.il" to listOf("ראשון 11", "First"), "13" to listOf("13"), "x.us" to listOf("Second HD"), "y.us" to listOf("Twin"), "z.us" to listOf("Twin"))
        val names = M3uReader.guideNames(guide)
        fun m(name: String, id: String? = null, picked: String? = null) = M3uReader.matchGuide(TvChannel("a", name = name, guideId = id), picked, guide, names)
        assertEquals("one.il", m("whatever", "ONE.il")); assertEquals("x.us", m("Second")); assertEquals("one.il", m("Eleven | ראשון 11"))
        assertNull(m("Pier 13")); assertNull(m("Twin")); assertNull(m("Unknown")); assertEquals("13", m("Second", null, "13")); assertNull(m("Second", null, ""))
    }

    @Test fun programTimeLeft() {
        val p = TvProgram("a", 0, 60 * 60_000L, "x")
        assertEquals(60, p.minutesLeft(0)); assertEquals(1, p.minutesLeft(59 * 60_000L + 30_000)); assertEquals(0, p.minutesLeft(61 * 60_000L)); assertTrue(p.on(0)); assertFalse(p.on(60 * 60_000L)); assertEquals(.5f, p.progress(30 * 60_000L), .001f)
    }

    // ---- recovery

    @Test fun stepsFromMildToStrong() {
        val r = Recovery(); r.opened(1); var t = 0L
        fun next(why: Trouble = Trouble.SEGMENT, lower: Boolean = true): Step { t += 5_000; return r.trouble(why, t, true, lower) }
        assertEquals(listOf(Step.RETRY, Step.REJOIN, Step.RELOAD, Step.LOWER, Step.BACKUP, Step.RETRY), List(6) { next() })
        // Six in a minute: enough.
        assertEquals(Step.GIVE_UP, next())
        t += 61_000; assertEquals(Step.REJOIN, next()); assertEquals(Step.RELOAD, next(lower = false)); assertEquals(Step.GIVE_UP, next(lower = false))
    }

    @Test fun neverGoesRoundForEver() {
        val r = Recovery(); r.opened(2); var t = 0L; var n = 0
        val faults = Trouble.entries - Trouble.REFUSED
        while (r.trouble(faults[n % faults.size], t, true, true) != Step.GIVE_UP) { n++; t += 20_000; assertTrue(n < 40) }
    }

    @Test fun otherTroubles() {
        val r = Recovery(); r.opened(1)
        assertEquals(Step.REJOIN, r.trouble(Trouble.BEHIND_LIVE, 0, true, true))
        r.opened(1); assertEquals(Step.RELOAD, r.trouble(Trouble.NOT_THERE, 0, true, true)); assertEquals(Step.BACKUP, r.trouble(Trouble.NOT_THERE, 1, true, true))
        assertEquals(Step.RELOAD, r.trouble(Trouble.NOT_THERE, 2, true, true)); assertEquals(Step.GIVE_UP, r.trouble(Trouble.NOT_THERE, 3, true, true))
        // A refusal is an answer: nothing is tried by itself, however many links are left; not even when it comes in the middle.
        r.opened(3); assertEquals(Step.REFUSED, r.trouble(Trouble.REFUSED, 0, true, true)); assertEquals(Step.REFUSED, r.current)
        r.opened(3); r.playing(0); r.playing(60_000); assertEquals(Step.REFUSED, r.trouble(Trouble.REFUSED, 61_000, true, true))
        r.opened(0); assertEquals(Step.WAIT_FOR_INTERNET, r.trouble(Trouble.SEGMENT, 0, false, true)); r.online(); assertEquals(Step.RELOAD, r.current)
        // Playing steadily for half a minute: everything may be tried again.
        assertEquals(Step.RETRY, r.trouble(Trouble.SEGMENT, 1_000, true, false)); r.playing(2_000); r.playing(5_000); assertNull(r.current); r.playing(33_000)
        assertEquals(Step.RETRY, r.trouble(Trouble.SEGMENT, 40_000, true, false))
    }

    @Test fun noticesAFrozenPicture() {
        val f = FreezeGuard(8_000)
        for (s in 0..20) assertFalse(f.frozen(s * 1000L, true, s * 1000L, s * 25))
        // The sound goes on, the picture stands.
        assertTrue((21..32).any { f.frozen(it * 1000L, true, it * 1000L, 500) })
        f.reset(); assertFalse((0..30).any { f.frozen(it * 1000L, false, 0, 0) })
        f.reset(); assertFalse((0..30).any { f.frozen(it * 1000L, true, it * 1000L, null) })
        f.reset(); assertTrue((0..12).any { f.frozen(it * 1000L, true, 7, null) })
    }

    @Test fun frameRates() {
        assertEquals(25f, TvEngine.usualFps(24.98f)); assertEquals(50f, TvEngine.usualFps(49.8f)); assertEquals(29.97f, TvEngine.usualFps(29.96f)); assertEquals(15f, TvEngine.usualFps(15f))
    }

    // ---- the car radio's text

    @Test fun plainLetters() {
        assertEquals("Emtza Blues", Latin.of("אמצע בלוז"))
        assertEquals("Shalom", Latin.of("שלום")); assertEquals("Yalda Shel Aba", Latin.of("ילדה של אבא"))
        assertEquals("Beyonce - Deja Vu", Latin.of("Beyoncé – Déjà Vu")); assertEquals("Don't \"Stop\"...", Latin.of("Don’t “Stop”…"))
        assertEquals("Halaila", Latin.of("הלילה")); assertEquals("Vehalaila", Latin.of("והלילה"))
        for (s in listOf("גלגל״צ", "רשת ב׳", "ג'ורג' מייקל", "צ׳יקי", "חברים של נטאשה", "משינה", "בְּרֵאשִׁית", "וואו", "תיסלם", "אי אי אי", "שיר ♫ 日本", "א", "ו", "\u200Fשיר\u202B")) {
            val l = Latin.of(s)
            assertTrue("$s → $l", l.isNotEmpty() && l.all { it.code in 32..126 })
        }
        assertTrue(Latin.of("ג'ורג' מייקל").startsWith("J")); assertTrue(Latin.of("צ׳יקי").startsWith("Ch"))
        println("spelled: " + listOf("משינה", "כלב", "מדבר", "אוהבים", "שומרים", "תיסלם", "פורטיסחרוף", "מכתבים", "חולמים", "ירושלים", "געגועים", "הופה היי", "אתניקס").joinToString { it + "=" + Latin.of(it) })
    }

    @Test fun longLinesAreSplitNotCut() {
        assertEquals(listOf("The Long and", "Winding Road"), CarLine.split("The Long and Winding Road", 12)); assertEquals(listOf("Abc"), CarLine.split(" Abc ", 16)); assertTrue(CarLine.split("  ", 16).isEmpty())
        assertEquals(listOf("Supercali-", "fragilist"), CarLine.split("Supercalifragilist", 10))
        for (w in 8..40) for (s in listOf("One two three four five six seven eight nine ten eleven twelve thirteen", "Supercalifragilisticexpialidocious and more", "a b c")) {
            val p = CarLine.split(s, w)
            assertTrue(p.size <= 4); assertEquals(s.replace(" ", ""), p.joinToString("") { it }.replace(" ", "").replace("-", ""))
        }
    }

    @Test fun rotation() {
        fun texts(m: CarLineMode, album: String? = "Album", year: Int? = 1981) = CarLine.round(m, 16, "Title", "Artist", album, year, "Station").map { it.text }
        assertEquals(listOf("Title", "Artist", "Album (1981)", "Station"), texts(CarLineMode.ROTATE)); assertEquals(listOf("Artist - Title"), texts(CarLineMode.ARTIST_TITLE)); assertEquals(listOf("Title"), texts(CarLineMode.TITLE))
        assertEquals(listOf("Title", "Artist", "1981", "Station"), texts(CarLineMode.ROTATE, null)); assertEquals(listOf("Title", "Artist", "Station"), texts(CarLineMode.ROTATE, null, null)); assertEquals(listOf("Title", "Artist", "1981", "Station"), texts(CarLineMode.ROTATE, "title"))
        val r = CarLine.round(CarLineMode.ROTATE, 16, "Title", "Artist", null, null, "Station"); assertEquals(CarLine.FIRST_MS, r[0].ms); assertEquals(CarLine.STEP_MS, r[1].ms)
        assertEquals(listOf("Show", "Host", "Station"), CarLine.round(CarLineMode.ROTATE, 16, null, null, null, null, "Station", "Show", "Host").map { it.text })
        assertEquals(1, CarLine.round(CarLineMode.ROTATE, 16, null, null, null, null, "Station").size)
        val ruler = CarLine.ruler(); for (n in listOf(5, 10, 25, 40)) assertTrue(ruler.take(n).endsWith("$n"))
        assertEquals("Emtza Blues", CarLine.latinTitle(SongInfo(artist = "x", title = "אמצע בלוז"))); assertEquals("Known", CarLine.latinTitle(SongInfo(artist = "x", title = "אמצע בלוז", titleEn = "Known")))
        assertNotEquals("", CarLine.latinArtist(SongInfo(artist = "משינה", title = "x")))
    }
}
