package com.israeliradio.app

import com.israeliradio.app.data.Station
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import com.israeliradio.app.data.StationCatalog
import com.israeliradio.app.playback.Leveler
import com.israeliradio.app.songinfo.DeezerParser
import com.israeliradio.app.songinfo.ITunesParser
import com.israeliradio.app.songinfo.MusicBrainzParser
import com.israeliradio.app.songinfo.Person
import com.israeliradio.app.songinfo.RawSong
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.songinfo.WikiInfobox
import com.israeliradio.app.songinfo.albumLine
import com.israeliradio.app.songinfo.creditsLine
import com.israeliradio.app.songinfo.lyricsUrl
import com.israeliradio.app.songinfo.parseStreamTitle
import com.israeliradio.app.playback.StreamResolver
import com.israeliradio.app.schedule.Fm100Parser
import com.israeliradio.app.schedule.GlzLiveParser
import com.israeliradio.app.schedule.GlzWeekParser
import com.israeliradio.app.schedule.ISRAEL
import com.israeliradio.app.schedule.KanScheduleParser
import com.israeliradio.app.schedule.withEnds
import com.israeliradio.app.songinfo.sameSong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

class ParsersTest {
    private fun res(name: String): String =
        javaClass.classLoader!!.getResourceAsStream(name)!!.bufferedReader(Charsets.UTF_8).use { it.readText() }

    @Test
    fun kanSchedule() {
        val list = KanScheduleParser.parse(res("kan_4483_2026-12-12.html"))
        assertEquals(48, list.size)
        assertEquals("חדשות כאן ב", list.first().title)
        assertEquals(Instant.parse("2026-12-12T00:00:00Z"), list.first().start)
        val withEnds = list.withEnds()
        assertTrue(withEnds.zipWithNext().all { (a, b) -> a.end == b.start })
        // The program on air at 07:55 UTC (the time the fixture was captured) started at 07:02 UTC.
        val current = withEnds.last { it.contains(Instant.parse("2026-12-12T07:55:00Z")) }
        assertEquals(Instant.parse("2026-12-12T07:02:00Z"), current.start)
    }

    @Test
    fun glzWeekGalatz() {
        val list = GlzWeekParser.parse(res("glz_week_galatz.html"))
        assertTrue(list.size > 100)
        // First day of the grid: Sunday 6 Dec 2026, 06:00 Israel time.
        assertEquals(LocalDate.of(2026, 12, 6).atTime(6, 0).atZone(ISRAEL).toInstant(), list.first().start)
        assertEquals("בוקר טוב ישראל", list.first().title)
        assertTrue(list.zipWithNext().all { (a, b) -> !b.start.isBefore(a.start) })
    }

    @Test
    fun glzWeekGalgalatz() {
        val list = GlzWeekParser.parse(res("glz_week_galgalatz.html"))
        assertTrue(list.size > 50)
        val days = list.groupBy { it.start.atZone(ISRAEL).minusHours(6).toLocalDate() }
        assertEquals(7, days.size)
        days.values.forEach { day ->
            val minutes = day.sumOf { Duration.between(it.start, it.end).toMinutes() }
            assertEquals(24 * 60L, minutes)
        }
    }

    @Test
    fun glzLiveGalgalatzHasSong() {
        val info = GlzLiveParser.parse(res("glz_live_1920.json"))
        val seg = info.current(Instant.parse("2026-12-12T07:50:00Z"))
        assertNotNull(seg)
        assertEquals("עדן לוי", seg!!.title)
        assertTrue(GlzLiveParser.looksLikeSong(seg.desc))
        assertEquals("מיכל פורת", info.nextTitle)
    }

    @Test
    fun glzLiveGalatzIsPrograms() {
        val info = GlzLiveParser.parse(res("glz_live_1051.json"))
        assertTrue(info.segments.size >= 5)
        val seg = info.current(Instant.parse("2026-12-12T08:30:00Z"))
        assertNotNull(seg)
        assertFalse(GlzLiveParser.looksLikeSong(seg!!.desc))
    }

    @Test
    fun fm100Week() {
        val week = Fm100Parser.parseWeek(res("fm100_broadcast.html"))
        assertEquals(7, week.size)
        val sunday = week[DayOfWeek.SUNDAY]!!
        assertEquals(LocalTime.of(6, 0), sunday.first().time)
        val programs = Fm100Parser.expand(week, listOf(LocalDate.of(2026, 12, 13), LocalDate.of(2026, 12, 14)))
        assertTrue(programs.isNotEmpty())
        assertTrue(programs.all { it.end != null && it.end!!.isAfter(it.start) })
    }

    @Test
    fun catalogIsValid() {
        val file = listOf(File("src/main/assets/stations.json"), File("app/src/main/assets/stations.json")).first { it.exists() }
        val cat = StationCatalog.parse(file.readText())
        assertEquals(cat.stations.size, cat.stations.map { it.id }.toSet().size)
        assertEquals(8, cat.defaultFavorites().size)
        cat.stations.forEach { st ->
            assertTrue(st.id, st.streams.isNotEmpty())
            assertTrue(st.id, (st.streams + st.lowStreams).all { it.startsWith("http") })
        }
        listOf("galgalatz", "kan_bet", "kan_gimel", "galatz").forEach { assertNotNull(cat.byId(it)) }
    }

    @Test
    fun voiceAliasesMatch() {
        val file = listOf(File("src/main/assets/stations.json"), File("app/src/main/assets/stations.json")).first { it.exists() }
        val cat = StationCatalog.parse(file.readText())
        fun match(q: String) = cat.stations.firstOrNull { st -> st.searchKeys().any { it == Station.normalize(q) } }?.id
        assertEquals("kan_bet", match("Reshet Bet"))
        assertEquals("kan_bet", match("רשת ב"))
        assertEquals("galatz", match("Army Radio"))
        assertEquals("galatz", match("גלי צה\"ל"))
        assertEquals("galgalatz", match("גלגלצ"))
        assertEquals("kan_gimel", match("Reshet Gimel"))
    }

    @Test
    fun streamTitleParsing() {
        val keys = listOf(Station.normalize("Radios 100FM"))
        assertNull(parseStreamTitle("CDN - Powered By Multix Technologies", keys))
        assertNull(parseStreamTitle("", keys))
        assertNull(parseStreamTitle("Radios 100FM", keys))
        assertEquals(RawSong("Omer Adam", "Tel Aviv"), parseStreamTitle(" Omer Adam - Tel Aviv ", keys))
        assertEquals(RawSong("שלומי שבת", "יש לך"), parseStreamTitle("שלומי שבת - יש לך"))
        // iHeart format: music vs. station imaging
        assertEquals(RawSong("Drake", "God's Plan"), parseStreamTitle("Drake - text=\"God's Plan\" song_spot=\"M\" MediaBaseId=\"1\""))
        assertNull(parseStreamTitle("LA's NEW Home for Hip Hop - text=\"Real 92-3\" song_spot=\"T\" MediaBaseId=\"0\""))
    }

    @Test
    fun glzStaleSongIsNotCurrent() {
        val info = GlzLiveParser.parse(res("glz_live_1920_b.json"))
        // Song 2 started 17:23:41 with no end: current at 17:25.
        assertEquals("נדב חנציס - קאט לדבר הבא", info.currentSong(Instant.parse("2026-12-12T17:25:00Z"))?.desc)
        // Song 1 ended 17:23:41; at 17:23:50 we are within the grace period of song 2 anyway.
        val onlyFirst = info.copy(segments = info.segments.take(1))
        assertNull(onlyFirst.currentSong(Instant.parse("2026-12-12T17:26:00Z")))
        assertNotNull(onlyFirst.currentSong(Instant.parse("2026-12-12T17:22:00Z")))
        assertEquals("עמית קלדרון", info.nextTitle)
        assertTrue(info.segments.first().image!!.startsWith("https://glz.co.il/media/"))
    }

    @Test
    fun itunesMatch() {
        val m = ITunesParser.parse(res("itunes_gotye.json"), RawSong("Gotye", "Somebody That I Used To Know"))!!
        assertEquals("Making Mirrors", m.album)
        assertEquals(2011, m.year)
        assertTrue(m.artworkUrl!!.contains("600x600bb"))
        // Hebrew song, artist listed in English by Apple
        val h = ITunesParser.parse(res("itunes_omer_adam.json"), RawSong("עומר אדם", "תל אביב"))!!
        assertEquals("Omer Adam", h.artist)
        assertEquals("מוזיקה ושקט", h.album)
        assertEquals(2013, h.year)
        // No match for a different song
        assertNull(ITunesParser.parse(res("itunes_gotye.json"), RawSong("Gotye", "Eyes Wide Open")))
    }

    @Test
    fun deezerMatch() {
        val m = DeezerParser.parse(res("deezer_gotye.json"), RawSong("Gotye", "Somebody That I Used to Know"))!!
        assertEquals("Making Mirrors", m.album)
        assertTrue(m.artworkUrl!!.startsWith("https://"))
    }

    @Test
    fun musicBrainzCredits() {
        val ids = MusicBrainzParser.searchIds(res("mb_search_gotye.json"), RawSong("Gotye", "Somebody That I Used to Know"))
        assertTrue(ids.isNotEmpty())
        val c = MusicBrainzParser.parseRecording(res("mb_recording_gotye.json"))
        assertEquals(listOf("Gotye"), c.lyricists.map { it.en })
        assertEquals(setOf("Luiz Bonfá", "Gotye"), c.composers.map { it.en }.toSet())
    }

    @Test
    fun hebrewWikipediaCredits() {
        val text = WikiInfobox.wikitextOf(res("wiki_he_tel_aviv.json"))!!
        val c = WikiInfobox.hebrewCredits(text, RawSong("עומר אדם", "תל אביב"), "Omer Adam", "תל אביב (שיר של עומר אדם)")!!
        assertEquals(listOf("דורון מדלי"), c.lyricists.map { it.he })
        assertEquals(listOf("דורון מדלי"), c.composers.map { it.he })
        assertEquals(2013, c.year)
        assertEquals("מוזיקה ושקט", c.album)
        // Wrong artist: rejected
        assertNull(WikiInfobox.hebrewCredits(text, RawSong("שלמה ארצי", "תל אביב"), null, "תל אביב (שיר)"))
    }


    @Test
    fun fm102Schedule() {
        val week = com.israeliradio.app.schedule.Fm102Parser.parseWeek(res("fm102_broadcasts.json"))
        assertEquals(7, week.size)
        val sun = week[java.time.DayOfWeek.SUNDAY]!!
        assertEquals("מוזיקה ב-102 תל אביב", sun.first().title)
        assertEquals(null, sun.first().host) // "#" means no host
        assertTrue(sun.any { it.title == "שרלוט בעשר" && it.host == "שרלוט לוי" })
        val progs = com.israeliradio.app.schedule.Fm100Parser.expand(week, listOf(java.time.LocalDate.of(2026, 12, 13)))
        assertTrue(progs.all { it.end != null })
    }

    @Test
    fun fm103Schedule() {
        val week = com.israeliradio.app.schedule.Fm103Parser.parseWeek(res("fm103_brodcasts.html"))
        assertTrue("days: ${week.keys}", week.size >= 6)
        val sun = week[java.time.DayOfWeek.SUNDAY]!!
        assertEquals(java.time.LocalTime.of(6, 0), sun.first().time)
        assertEquals("פנינה בת צבי", sun.first().title)
    }

    @Test
    fun tuneInSearchAndTune() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val search = json.parseToJsonElement(res("tunein_search_magic.json")).jsonObject["body"]!!.jsonArray
        val stations = com.israeliradio.app.data.TuneInClient.parseSearch(search)
        assertEquals("ti:s31005", stations.first().id)
        assertEquals("Magic 98.3", stations.first().name)
        assertTrue(stations.none { it.id.startsWith("ti:p") || it.id.startsWith("ti:t") })
        assertEquals("tunein:s31005#0", stations.first().streams.first())
        assertEquals("s31005" to 2, com.israeliradio.app.data.TuneInClient.parseLink("tunein:s31005#2"))
        val tune = json.parseToJsonElement(res("tunein_tune_magic.json")).jsonObject["body"]!!.jsonArray
        val urls = com.israeliradio.app.data.TuneInClient.parseTune(tune)
        assertTrue(urls.size >= 2)
        assertTrue(urls.all { it.startsWith("http") })
    }

    @Test
    fun sameSongAcrossLanguages() {
        fun s(artist: String, title: String, artistHe: String? = null, titleHe: String? = null) =
            com.israeliradio.app.songinfo.SongInfo(artist = artist, title = title, artistHe = artistHe, titleHe = titleHe)
        // Station's Hebrew title vs Shazam's English one (the reported duplicate).
        assertTrue(sameSong(s("Uzi Fox", "ילדונת"), s("Uzi Fox", "Yaldonet")))
        assertTrue(sameSong(s("עוזי פוקס", "ילדונת"), s("Uzi Fox", "Yaldonet")))
        assertTrue(sameSong(s("Gotye", "Somebody That I Used to Know"), s("Gotye feat. Kimbra", "Somebody That I Used To Know")))
        // Different songs by the same artist stay separate.
        assertFalse(sameSong(s("Uzi Fox", "ילדונת"), s("Uzi Fox", "Mazal")))
        assertFalse(sameSong(s("Omer Adam", "תל אביב"), s("Omer Adam", "Shnei Meshugaim")))
        // Same title, different artist: not the same song.
        assertFalse(sameSong(s("Shlomo Artzi", "Tirza"), s("Arik Einstein", "Tirza")))
        assertEquals("ldnt", com.israeliradio.app.songinfo.consonantSkeleton("ילדונת"))
        assertEquals("ldnt", com.israeliradio.app.songinfo.consonantSkeleton("Yaldonet"))
    }

    @Test
    fun playlistImport() {
        val P = com.israeliradio.app.data.PlaylistImport
        val m3u = "#EXTM3U\n#EXTINF:-1,Kol Chai\nhttps://live.example.com/kolchai.mp3\n\n# comment\nhttp://x.example.com:8000/stream\nnot a link\n"
        val a = P.parse(m3u)
        assertEquals(2, a.size)
        assertEquals("Kol Chai", a[0].name)
        assertEquals(null, a[1].name)
        val pls = "[playlist]\nNumberOfEntries=2\nFile1=https://a.example.com/1\nTitle1=One\nFile2=https://b.example.com/2\nTitle2=\nVersion=2\n"
        val b = P.parse(pls)
        assertEquals(listOf("One", null), b.map { it.name })
        assertEquals("https://b.example.com/2", b[1].url)
        // Same link → same id (adding twice doesn't duplicate); name falls back to the host.
        assertEquals(P.station("x", "https://a.example.com/1").id, P.station("y", "https://a.example.com/1").id)
        assertEquals("x.example.com", P.station(null, "http://x.example.com:8000/stream").name)
    }

    @Test
    fun equalizer() {
        val rate = 44100
        fun tone(hz: Double, n: Int = rate) = ShortArray(n * 2) { i -> (8000 * kotlin.math.sin(2 * Math.PI * hz * (i / 2) / rate)).toInt().toShort() }
        fun rms(s: ShortArray, from: Int) = kotlin.math.sqrt(s.drop(from).sumOf { it.toDouble() * it } / (s.size - from))
        val e = com.israeliradio.app.playback.EqualizerEngine()
        e.configure(rate, 2)
        // Off or flat: untouched.
        val x = tone(1000.0); val y = x.copyOf()
        e.set(false, List(10) { 6f }); e.process(y)
        assertTrue(x.contentEquals(y))
        e.set(true, List(10) { 0f }); e.process(y)
        assertTrue(x.contentEquals(y))
        // Bass boost: lows get louder relative to highs.
        val bass = com.israeliradio.app.playback.EqPresets.byId("bass")!!.gains
        e.set(true, bass); e.reset()
        val low = tone(62.0); e.process(low)
        e.reset()
        val high = tone(8000.0); e.process(high)
        val ratio = rms(low, rate) / rms(high, rate)
        assertTrue("bass/treble ratio $ratio", ratio > 1.6)
        // Never clips even with everything at +12 dB.
        e.set(true, List(10) { 12f }); e.reset()
        val loud = ShortArray(rate * 2) { i -> (30000 * kotlin.math.sin(2 * Math.PI * 250.0 * (i / 2) / rate)).toInt().toShort() }
        val input = loud.copyOf()
        e.process(loud)
        // No wrap-around: a strongly positive input never comes out negative (and vice versa).
        assertTrue(loud.indices.drop(rate).all { i -> input[i] < 20000 && input[i] > -20000 || (input[i] > 0) == (loud[i] > 0) })
    }

    @Test
    fun discoverQualityFilter() {
        val good = { s: com.israeliradio.app.data.Station -> com.israeliradio.app.data.Discover.good(s) }
        fun st(name: String, tags: List<String> = emptyList(), br: Int = 128) =
            com.israeliradio.app.data.Station(id = name, name = name, streams = listOf("https://x/$name"), tags = tags, bitrate = br)
        assertTrue(good(st("Classic Vinyl HD")))
        assertFalse(good(st("Christmas FM Non-stop!")))
        assertFalse(good(st("Radio X", listOf("pop", "xmas"))))
        assertFalse(good(st("Tiny", br = 24)))
        assertTrue(good(st("Unknown bitrate", br = 0)))
    }

    @Test
    fun songLanguageBySong() {
        val by = com.israeliradio.app.data.SongLanguage.BY_SONG
        fun he(song: SongInfo, ui: Boolean = false) = com.israeliradio.app.songinfo.songInHebrew(by, song, ui)
        // Hebrew song → Hebrew, even with the app in English.
        assertTrue(he(SongInfo(artist = "אבנר טואג", title = "הים הזה")))
        assertTrue(he(SongInfo(artist = "Hi Five", title = "Yaldonet", titleHe = "ילדונת", titleEn = "Yaldonet")))
        // English song → English, even when the station wrote the singer's name in Hebrew, or the app is in Hebrew.
        assertFalse(he(SongInfo(artist = "נועה קירל", title = "Unicorn"), ui = true))
        assertFalse(he(SongInfo(artist = "Bryan Adams", title = "Summer of '69"), ui = true))
        // The fixed choices still win.
        assertTrue(com.israeliradio.app.songinfo.songInHebrew(com.israeliradio.app.data.SongLanguage.HEBREW, SongInfo(artist = "Bryan Adams", title = "Heaven"), false))
        assertFalse(com.israeliradio.app.songinfo.songInHebrew(com.israeliradio.app.data.SongLanguage.ENGLISH, SongInfo(artist = "שלמה ארצי", title = "תרצה"), true))
    }

    @Test
    fun podcastFeed() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd" xmlns:content="http://purl.org/rss/1.0/modules/content/">
<channel>
  <title>אחד ביום</title>
  <itunes:author>N12</itunes:author>
  <itunes:image href="https://img.example.com/show.jpg"/>
  <description><![CDATA[<p>Daily <b>news</b> podcast</p>]]></description>
  <item>
    <title>Episode one</title>
    <guid>abc-1</guid>
    <pubDate>Sun, 13 Dec 2026 11:00:00 +0000</pubDate>
    <itunes:duration>00:51:24</itunes:duration>
    <enclosure url="https://cdn.example.com/1.mp3" length="1" type="audio/mpeg"/>
    <description>First &amp; best</description>
  </item>
  <item>
    <title>Episode two</title>
    <pubDate>Sat, 12 Dec 2026 21:11:00 -0000</pubDate>
    <itunes:duration>1105</itunes:duration>
    <itunes:image href="https://img.example.com/ep2.jpg"/>
    <enclosure url="https://cdn.example.com/2.mp3" type="audio/mpeg"/>
  </item>
  <item><title>Video only</title><enclosure url="https://cdn.example.com/v.mp4" type="video/mp4"/></item>
  <item><title>No audio</title></item>
</channel></rss>"""
        val r = com.israeliradio.app.data.PodcastFeed.parse(xml, "1553686409", "https://feed")
        assertEquals("אחד ביום", r.podcast.title)
        assertEquals("N12", r.podcast.author)
        assertEquals("https://img.example.com/show.jpg", r.podcast.artwork)
        assertEquals("Daily news podcast", r.podcast.description)
        assertEquals(2, r.episodes.size)
        val e1 = r.episodes[0]
        assertEquals("Episode one", e1.title)
        assertEquals(51 * 60 + 24, e1.durationSec)
        assertEquals("First & best", e1.description)
        assertEquals(java.time.Instant.parse("2026-12-13T11:00:00Z").toEpochMilli(), e1.published)
        assertEquals("https://img.example.com/show.jpg", e1.artwork)
        assertEquals(1105, r.episodes[1].durationSec)
        assertEquals("https://img.example.com/ep2.jpg", r.episodes[1].artwork)
        assertTrue(e1.toStation().isOnDemand)
        assertEquals("ep:1553686409:" + e1.id, e1.toStation().id)
        assertEquals(62 * 60 + 3, com.israeliradio.app.data.PodcastFeed.parseDuration("62:03"))
        assertEquals(null, com.israeliradio.app.data.PodcastFeed.parseDuration("abc"))
    }

    @Test
    fun homeOrder() {
        val def = com.israeliradio.app.data.DEFAULT_HOME_ORDER
        assertEquals(def, com.israeliradio.app.data.homeOrderFrom(null))
        // A saved order keeps its order; rows it doesn't mention come back in their default place; junk is ignored.
        val o = com.israeliradio.app.data.homeOrderFrom("TRENDING,FAVORITES,NOPE,TRENDING")
        assertTrue(o.indexOf(com.israeliradio.app.data.HomeSection.TRENDING) < o.indexOf(com.israeliradio.app.data.HomeSection.FAVORITES))
        // A full saved order comes back exactly.
        val full = def.reversed()
        assertEquals(full, com.israeliradio.app.data.homeOrderFrom(full.joinToString(",") { it.name }))
        assertEquals(def.toSet(), o.toSet())
        assertEquals(def.size, o.size)
    }

    @Test
    fun tsAudioExtract() {
        // Build a tiny MPEG-TS: PAT → PMT (AAC on PID 0x100) → one PES split over two packets.
        fun pkt(pid: Int, start: Boolean, payload: ByteArray): ByteArray {
            val b = ByteArray(188) { 0xFF.toByte() }
            b[0] = 0x47; b[1] = ((if (start) 0x40 else 0) or (pid shr 8)).toByte(); b[2] = (pid and 0xFF).toByte()
            val room = 184
            if (payload.size >= room) { b[3] = 0x10; payload.copyInto(b, 4, 0, room) }
            else {
                // Adaptation field to pad.
                b[3] = 0x30; val af = room - payload.size - 1; b[4] = af.toByte()
                if (af > 0) b[5] = 0
                payload.copyInto(b, 4 + 1 + af)
            }
            return b
        }
        val pat = byteArrayOf(0, 0x00, 0xB0.toByte(), 0x0D, 0, 1, 0xC1.toByte(), 0, 0, 0, 1, 0xF0.toByte(), 0x00, 0, 0, 0, 0)
        val pmt = byteArrayOf(0, 0x02, 0xB0.toByte(), 0x12, 0, 1, 0xC1.toByte(), 0, 0, 0xE1.toByte(), 0x00, 0xF0.toByte(), 0x00,
            0x0F, 0xE1.toByte(), 0x00, 0xF0.toByte(), 0x00, 0, 0, 0, 0)
        val audio = ByteArray(300) { (it % 251).toByte() }
        val pesHeader = byteArrayOf(0, 0, 1, 0xC0.toByte(), 0, 0, 0x80.toByte(), 0x80.toByte(), 5, 0x21, 0, 1, 0, 1)
        val pes = pesHeader + audio
        val ts = pkt(0, true, pat) + pkt(0x1000, true, pmt) + pkt(0x100, true, pes.copyOfRange(0, 184)) + pkt(0x100, false, pes.copyOfRange(184, pes.size))
        val out = java.io.ByteArrayOutputStream()
        val x = com.israeliradio.app.playback.TsAudioExtractor()
        x.extract(ts, out)
        assertEquals("aac", x.format)
        assertTrue(audio.contentEquals(out.toByteArray()))
    }

    @Test
    fun hebrewFromTransliteration() {
        val m = com.israeliradio.app.songinfo.HebrewMatch
        assertEquals("מעלי דממה", m.best("Mealay Dmama", listOf("שיר אחר", "Mealay Dmama", "מעלי דממה")))
        assertEquals("ילדונת", m.best("Yaldonet", listOf("ילדונת", "ילדה")))
        assertEquals(null, m.best("Heaven", listOf("הבן")))          // too short to be sure
        assertEquals(null, m.best("Summer of 69", listOf("שמש", "מעלי דממה")))
        // Real iTunes IL list for אהובה עוזרי (Dec 2026): the duet is listed under Shai Tsabari.
        assertEquals("מעליי דממה", m.best("Mealay Dmama", listOf("מחר אזיל דמעה", "מעליי דממה", "גם מחר אזיל דמעה-ערבית", "דמעה חמה", "Me'alay Dmama")))
    }

    @Test
    fun mergeSamePeople() {
        val P = com.israeliradio.app.songinfo.PeopleLookup
        fun info(q: String, qid: String?, he: String? = null, en: String? = null, img: String? = null) =
            com.israeliradio.app.songinfo.PersonInfo(query = q, found = true, qid = qid, nameHe = he, nameEn = en, imageUrl = img)
        // sombr is Shane Boose: same Wikipedia entry → one person, singer and writer.
        val a = com.israeliradio.app.songinfo.SongPerson("sombr", performer = true, info = info("sombr", "Q1", en = "sombr", img = "x"))
        val b = com.israeliradio.app.songinfo.SongPerson("Shane Boose", writer = true, info = info("Shane Boose", "Q1", en = "sombr", img = "x"))
        val c = com.israeliradio.app.songinfo.SongPerson("Tony Berg", writer = true, info = info("Tony Berg", "Q2"))
        val merged = P.mergeSamePeople(listOf(a, b, c))
        assertEquals(2, merged.size)
        assertTrue(merged[0].performer && merged[0].writer)
        // Same person by name in the other language.
        val h1 = com.israeliradio.app.songinfo.SongPerson("שלום חנוך", performer = true, info = info("שלום חנוך", null, he = "שלום חנוך", en = "Shalom Hanoch"))
        val h2 = com.israeliradio.app.songinfo.SongPerson("Shalom Hanoch", words = true, music = true)
        val m2 = P.mergeSamePeople(listOf(h1, h2))
        assertEquals(1, m2.size)
        assertTrue(m2[0].words && m2[0].music && m2[0].performer)
    }

    @Test
    fun reviewFixes() {
        // #EXTINF with commas inside quoted attributes.
        val e = com.israeliradio.app.data.PlaylistImport.parse("#EXTM3U\n#EXTINF:-1 group-title=\"Pop, Rock\" tvg-name=\"a,b\",Kol Chai\nhttps://x.example.com/s\n")
        assertEquals("Kol Chai", e.single().name)
        // Same artist across scripts; a different artist isn't accepted.
        assertTrue(com.israeliradio.app.songinfo.crossScriptArtistMatch("שלום חנוך", "Shalom Hanoch"))
        assertTrue(com.israeliradio.app.songinfo.crossScriptArtistMatch("עומר אדם", "Omer Adam"))
        assertFalse(com.israeliradio.app.songinfo.crossScriptArtistMatch("שלום חנוך", "Ninet Tayeb"))
        // One-word names match only a description, not another person's full name.
        val nm = { a: String, b: String -> com.israeliradio.app.songinfo.PeopleLookup.nameMatches(a, b) }
        assertTrue(nm("Talma", "Talma singer"))
        assertFalse(nm("Eden", "Eden Ben Zaken"))
        assertTrue(nm("Omer Adam", "Omer Adam"))
        // Duplicate episodes in a feed are listed once.
        val dup = "<rss><channel><title>T</title><item><title>A</title><guid>1</guid><enclosure url=\"https://x/1.mp3\" type=\"audio/mpeg\"/></item>" +
            "<item><title>A again</title><guid>1</guid><enclosure url=\"https://x/1.mp3\" type=\"audio/mpeg\"/></item></channel></rss>"
        assertEquals(1, com.israeliradio.app.data.PodcastFeed.parse(dup, "p", null).episodes.size)
    }

    @Test
    fun splitArtists() {
        val s = { x: String? -> com.israeliradio.app.songinfo.PeopleLookup.splitArtists(x) }
        assertEquals(listOf("אבנר טואג", "שי המבר"), s("אבנר טואג,שי המבר"))
        assertEquals(listOf("Jamie Miller", "Hayley Warner"), s("Jamie Miller feat. Hayley Warner"))
        assertEquals(listOf("Simon & Garfunkel"), s("Simon & Garfunkel"))
        assertEquals(emptyList<String>(), s(null))
    }

    @Test
    fun peopleYearsAndNames() {
        val today = java.time.LocalDate.of(2026, 12, 13)
        fun info(born: String?, died: String? = null, group: Boolean = false) =
            com.israeliradio.app.songinfo.PersonInfo(query = "x", found = true, born = born, died = died, isGroup = group)
        val y = { p: com.israeliradio.app.songinfo.PersonInfo, he: Boolean -> com.israeliradio.app.songinfo.yearsLine(p, he, today) }
        assertEquals("1930–2004", y(info("1930-07-13", "2004-06-26"), false))
        assertEquals("b. 1947 · age 79", y(info("1947-02-06"), false))
        assertEquals("b. 1959 · age 67", y(info("1959-11-05"), false))
        assertEquals("נ. 1947 · גיל 79", y(info("1947-02-06"), true))
        assertEquals("formed 1996", y(info("1996", group = true), false))
        assertEquals("1987–2010", y(info("1987", "2010", group = true), false))
        assertNull(y(info(null), false))
        val m = { a: String, b: String -> com.israeliradio.app.songinfo.PeopleLookup.nameMatches(a, b) }
        assertTrue(m("Talma Alyagon", "Talma Alyagon-Rose"))
        assertTrue(m("תלמה אליגון", "תלמה אליגון-רוז"))
        assertTrue(m("Bryan Adams", "Bryan Adams"))
        assertFalse(m("Uzi Fox", "Israeli rock"))
        assertFalse(m("Omer Adam", "Adam"))
    }

    @Test
    fun visualizerFindsTheRightBand() {
        val tap = com.israeliradio.app.songid.AudioTap()
        tap.configure(44100)
        val chunk = ShortArray(4410 * 2)
        var n = 0L
        repeat(10) {
            for (i in 0 until 4410) {
                val v = (12000 * Math.sin(2 * Math.PI * 1000 * (n + i) / 44100.0)).toInt().toShort()
                chunk[2 * i] = v; chunk[2 * i + 1] = v
            }
            n += 4410
            tap.write(chunk, chunk.size, 2)
        }
        val e = com.israeliradio.app.ui.VisualizerEngine(tap)
        var t = 0L
        repeat(30) { t += 16_000_000L; e.update(t) }
        val loudest = e.bands.indices.maxBy { e.bands[it] }
        // 1 kHz on a log scale from 40 Hz to 16 kHz sits about 54% of the way up.
        val expected = (Math.log(1000.0 / 40) / Math.log(16000.0 / 40) * com.israeliradio.app.ui.VisualizerEngine.BANDS).toInt()
        assertTrue("loudest band $loudest, expected about $expected", kotlin.math.abs(loudest - expected) <= 2)
        assertTrue(e.bands[loudest] > 0.5f)
        assertTrue(e.bands[2] < 0.2f)
        // Identical left and right = mono content.
        assertNull(tap.stereoSideDb)
    }

    @Test
    fun bilingualTitles() {
        val f = { s: String -> com.israeliradio.app.songinfo.splitBilingualTitle(s) }
        assertEquals("לולה" to "Lola", f("Lola (לולה)"))
        assertEquals("אף פעם לא תדעי" to null, f("אף פעם לא תדעי (Remastered)"))
        assertEquals(null to "Heaven", f("Heaven"))
        assertEquals(null to "Silence (feat. Sarah McLachlan)", f("Silence (feat. Sarah McLachlan)"))
        assertEquals("ילדונת" to null, f("ילדונת"))
    }

    @Test
    fun historyMergesSameAiring() {
        val h = com.israeliradio.app.songinfo.SongHistory()
        val t0 = java.time.Instant.parse("2026-12-13T13:39:00Z")
        h.add("galgalatz", com.israeliradio.app.songinfo.SongInfo(artist = "Uzi Fox", title = "ילדונת"), t0)
        h.add("galgalatz", com.israeliradio.app.songinfo.SongInfo(artist = "Uzi Fox", title = "Yaldonet", identifiedBy = "shazam"), t0.plusSeconds(360))
        assertEquals(1, h.list("galgalatz").size)
        assertEquals("ילדונת", h.list("galgalatz").first().song.title)
    }

    @Test
    fun streamDetailsFromHeaders() {
        val M = com.israeliradio.app.playback.StreamMonitor
        assertEquals(128, M.announcedKbps(mapOf("icy-br" to "128")))
        assertEquals(128, M.announcedKbps(mapOf("icy-br" to "128Kbps")))
        assertEquals(64, M.announcedKbps(mapOf("ice-audio-info" to "ice-samplerate=48000;ice-bitrate=64;ice-channels=2")))
        assertEquals(1, M.announcedInt(mapOf("ice-audio-info" to "ice-samplerate=44100;ice-bitrate=128;ice-channels=1"), "channels"))
        assertEquals("HE-AAC", M.formatName(null, "audio/aacp"))
        assertEquals("MP3", M.formatName(null, "audio/mpeg"))
        assertEquals("Triton Digital", M.serverName(mapOf("server" to "MediaGateway 6.17.0-521")))
        assertEquals("Nimble Streamer", M.serverName(mapOf("server" to "Nimble/4.3.4-5")))
        assertNull(M.announcedKbps(emptyMap()))
    }

    @Test
    fun shazamResponses() {
        val gimel = com.israeliradio.app.songid.ShazamClient.parse(res("shazam_kan_gimel.json"))!!
        assertEquals("נכון להיום", gimel.title)
        assertEquals("Dafna Rechter", gimel.artist)
        assertEquals("ביום טוב", gimel.album)
        assertEquals(2016, gimel.year)
        assertTrue(gimel.artworkUrl!!.startsWith("https://"))
        assertEquals(135.1, gimel.offsetSec, 0.1)
        val lola = com.israeliradio.app.songid.ShazamClient.parse(res("shazam_fm102_lola.json"))!!
        assertEquals("Lola (לולה)", lola.title)
        assertEquals("Dudu Tassa", lola.artist)
        assertEquals(2006, lola.year)
        assertNull(com.israeliradio.app.songid.ShazamClient.parse(res("shazam_nomatch.json")))
        assertNull(com.israeliradio.app.songid.ShazamClient.parse("not json"))
    }

    @Test
    fun fingerprintFromTappedAudio() {
        val tap = com.israeliradio.app.songid.AudioTap()
        tap.configure(44100)
        // 13 s of a stereo chord at 44.1 kHz, written in small chunks like the player does.
        val chunk = ShortArray(4096)
        var n = 0L
        while (tap.available() < 13.0) {
            for (i in 0 until chunk.size / 2) {
                val t = (n + i) / 44100.0
                val v = (6000 * (Math.sin(2 * Math.PI * 440 * t) + Math.sin(2 * Math.PI * 1320 * t) + Math.sin(2 * Math.PI * 2750 * t))).toInt()
                chunk[2 * i] = v.toShort(); chunk[2 * i + 1] = v.toShort()
            }
            n += chunk.size / 2
            tap.write(chunk, chunk.size, 2)
        }
        val clip = tap.snapshot(12.0)!!
        assertEquals(12.0 * 16000, clip.size.toDouble(), 2.0)
        val sig = io.github.hitenpatel.songprint.SignatureGenerator().generateSignature(clip)
        // Shazam signature header magic 0xcafe2580 (little-endian).
        assertEquals(0x80.toByte(), sig[0]); assertEquals(0x25.toByte(), sig[1])
        assertEquals(0xfe.toByte(), sig[2]); assertEquals(0xca.toByte(), sig[3])
        assertTrue(sig.size > 48)
        tap.reset()
        assertNull(tap.snapshot(12.0))
    }

    @Test
    fun kanSongRecognition() {
        val body = """{"title":"על דרך הטבע","artists":["Efrat Ben Zur"],"startTime":"2026-12-12T23:55:00Z","endTime":"2026-12-13T00:01:09.46Z","delayTime":5000,"programData":{"programName":null,"programLink":null,"imageSrc":"/media/5hqfgdfb/169_kan_gimel_epg.jpg"}}"""
        val k = com.israeliradio.app.songinfo.KanTrackParser.parse(body, java.time.Instant.parse("2026-12-12T23:58:00Z"))!!
        assertEquals("על דרך הטבע", k.title)
        assertEquals(listOf("Efrat Ben Zur"), k.artists)
        assertEquals("https://www.kan.org.il/media/5hqfgdfb/169_kan_gimel_epg.jpg", k.programImage)
        // A song that ended long ago is not shown.
        assertEquals(null, com.israeliradio.app.songinfo.KanTrackParser.parse(body, java.time.Instant.parse("2026-12-13T00:10:00Z")))
        assertEquals(null, com.israeliradio.app.songinfo.KanTrackParser.parse(""))
    }

    @Test
    fun hebrewAndSplitting() {
        assertEquals(listOf("דולב רם", "פן חזות"), WikiInfobox.splitHebrewAnd("דולב רם ופן חזות"))
        assertEquals(listOf("אבי ורד"), WikiInfobox.splitHebrewAnd("אבי ורד"))
        assertEquals(listOf("Simon and Garfunkel"), WikiInfobox.splitHebrewAnd("Simon and Garfunkel"))
        assertEquals(listOf("נעמי שמר", "יוסי בנאי", "שלום חנוך"), WikiInfobox.splitHebrewAnd("נעמי שמר ויוסי בנאי ושלום חנוך"))
    }

    @Test
    fun englishWikipediaCredits() {
        val text = WikiInfobox.wikitextOf(res("wiki_en_gotye.json"))!!
        val c = WikiInfobox.englishCredits(text, RawSong("Gotye", "Somebody That I Used to Know"), null)!!
        assertEquals(setOf("Wally De Backer", "Luiz Bonfá"), c.writers.mapNotNull { it.en }.toSet())
        assertEquals(2011, c.year)
        assertEquals("Making Mirrors", c.album)
    }

    @Test
    fun creditLines() {
        val base = SongInfo(artist = "Omer Adam", title = "Tel Aviv")
        val same = base.copy(lyricists = listOf(Person(he = "דורון מדלי")), composers = listOf(Person(he = "דורון מדלי")))
        assertEquals("מילים ולחן: דורון מדלי", creditsLine(same, hebrew = true))
        val diff = base.copy(lyricists = listOf(Person(en = "A")), composers = listOf(Person(en = "B"), Person(en = "C")))
        assertEquals("Lyrics: A · Music: B, C", creditsLine(diff, hebrew = false))
        assertEquals("Written by: X", creditsLine(base.copy(writers = listOf(Person(en = "X"))), hebrew = false))
        assertNull(creditsLine(base, hebrew = false))
        assertEquals("Making Mirrors · 2011", albumLine(base.copy(album = "Making Mirrors", year = 2011), hebrew = false))
        assertEquals("סינגל · 2013", albumLine(base.copy(album = "Tel Aviv - Single", isSingle = true, year = 2013), hebrew = true))
        assertNull(albumLine(base, hebrew = false))
        assertTrue(lyricsUrl(SongInfo(artist = "עומר אדם", title = "תל אביב")).startsWith("https://shironet.mako.co.il/"))
        assertTrue(lyricsUrl(SongInfo(artist = "Gotye", title = "Somebody")).startsWith("https://genius.com/"))
    }

    @Test
    fun levelerBringsQuietAudioUp() {
        val lev = Leveler()
        lev.configure(44100)
        // 20 s of a quiet sine (about -36 dBFS RMS), stereo
        val n = 44100 * 2
        repeat(20) { sec ->
            val buf = ShortArray(n) { i -> (Math.sin((sec * n + i) / 2.0 * 2 * Math.PI * 440 / 44100) * 0.022 * 32767).toInt().toShort() }
            lev.process(buf, 2)
        }
        assertTrue("gain ${lev.currentGainDb}", lev.currentGainDb > 6.0)
        // Never clips on a loud signal
        val loud = ShortArray(n) { i -> (Math.sin(i / 2.0 * 2 * Math.PI * 440 / 44100) * 0.99 * 32767).toInt().toShort() }
        lev.process(loud, 2)
        assertTrue(loud.all { it in -32767..32767 })
        // Disabled: gain returns towards 0 dB
        lev.enabled = false
        repeat(20) { lev.process(ShortArray(n) { 1000 }, 2) }
        assertTrue("gain ${lev.currentGainDb}", kotlin.math.abs(lev.currentGainDb) < 0.5)
    }

    @Test
    fun playlistParsing() {
        assertEquals("http://x.example/stream", StreamResolver.parsePlaylist("[playlist]\nNumberOfEntries=1\nFile1=http://x.example/stream\n"))
        assertEquals("https://y.example/live.mp3", StreamResolver.parsePlaylist("#EXTM3U\n#EXTINF:-1,Y\nhttps://y.example/live.mp3\n"))
        assertNull(StreamResolver.parsePlaylist("nothing here"))
    }

    @Test
    fun build5() {
        val S = com.israeliradio.app.songinfo.PeopleLookup
        assertEquals(null, com.israeliradio.app.songinfo.parseStreamTitle("????? ?? - ???? ??? ???"))
        assertEquals(true, com.israeliradio.app.songinfo.isGarbled("????? ??"))
        assertEquals(false, com.israeliradio.app.songinfo.isGarbled("Who Are You?"))
        assertEquals(false, com.israeliradio.app.songinfo.isGarbled("Why? Why?? - Band"))
        assertEquals(listOf("אסף ליברמן", "קובי מידן"), S.hostNames("עם אסף ליברמן וקובי מידן"))
        assertEquals(listOf("אפי טריגר"), S.hostNames("אפי טריגר"))
        assertEquals(listOf("דנה ויס"), S.hostNames("דנה ויס"))
        assertEquals(listOf("Anna Smith", "Bob Lee"), S.hostNames("Hosted by Anna Smith and Bob Lee"))
        val band = com.israeliradio.app.songinfo.PersonInfo(query = "x", found = true, isGroup = true, born = "1982-01-01")
        assertEquals("formed 1982", com.israeliradio.app.songinfo.yearsLine(band, false))
        // Hebrew צ matches Latin "tz"/"ts"; a hard "c" stays a k.
        val sk = { t: String -> com.israeliradio.app.songinfo.consonantSkeleton(t) }
        assertEquals(sk("צברי"), sk("Tsabari"))
        assertEquals(sk("Shai Tsabari"), sk("Shay Tzabari"))
        assertEquals("kpr", sk("Capri"))
        assertEquals(sk("אהבת שלום"), sk("Ahavat Shalom"))
        assertEquals(sk("בת שישים"), sk("Bat Shishim"))
        assertEquals(sk("ציפורים"), sk("Tziporim"))
        assertTrue(com.israeliradio.app.songinfo.crossScriptArtistMatch("שי צברי", "Shai Tsabari"))
        // Native crash record: readable parts only.
        val bytes = byteArrayOf(10, 7) + "SIGSEGV".toByteArray() + byteArrayOf(0, 1, 2) + "libmaplibre.so".toByteArray() + byteArrayOf(-1, 3) + "SIGSEGV".toByteArray()
        assertEquals("  SIGSEGV\n  libmaplibre.so\n", com.israeliradio.app.Diag.tombstoneText(bytes))
    }

    @Test
    fun stationPositions() {
        val shapes = com.israeliradio.app.data.CountryShapes.parse(java.io.File("src/main/assets/geo/countries.json").readText())
        // Tel Aviv, Jerusalem (Israel/Palestine margin), Paris: right as they are.
        assertEquals(com.israeliradio.app.data.CountryShapes.Fix.OK, shapes.place("IL", 32.08, 34.78, "a").third)
        assertEquals(com.israeliradio.app.data.CountryShapes.Fix.OK, shapes.place("IL", 31.77, 35.21, "b").third)
        assertEquals(com.israeliradio.app.data.CountryShapes.Fix.OK, shapes.place("FR", 48.85, 2.35, "c").third)
        // "Mizrahit FM Best": listed in Israel, placed in Antarctica → moved into Israel.
        val miz = shapes.place("IL", -67.22, 20.14, "abfcd777")
        assertEquals(com.israeliradio.app.data.CountryShapes.Fix.MOVED_TO_COUNTRY, miz.third)
        assertTrue(shapes.contains("IL", miz.first, miz.second))
        // Bangkok station with latitude and longitude swapped; French station with the sign lost.
        assertEquals(com.israeliradio.app.data.CountryShapes.Fix.SWAPPED, shapes.place("TH", 100.50, 13.76, "d").third)
        assertEquals(com.israeliradio.app.data.CountryShapes.Fix.SIGN, shapes.place("FR", 50.73, -2.36, "e").third)
        // Unknown country code: left alone.
        assertEquals(com.israeliradio.app.data.CountryShapes.Fix.UNKNOWN_COUNTRY, shapes.place("XX", 10.0, 10.0, "f").third)
    }

    @Test
    fun onAirVersion() {
        val today = java.time.LocalDate.of(2026, 12, 14)
        fun info(born: String?, died: String? = null, group: Boolean = false) =
            com.israeliradio.app.songinfo.PersonInfo(query = "x", found = true, born = born, died = died, isGroup = group)
        // Ages and years
        assertEquals("(27)", com.israeliradio.app.ui.ageTag(info("1999-05-01"), false, today))
        assertEquals("(1903–1967)", com.israeliradio.app.ui.ageTag(info("1903", "1967"), false, today))
        assertEquals("(formed 1982)", com.israeliradio.app.ui.ageTag(info("1982", group = true), false, today))
        assertEquals("(הוקמה ב־1982)", com.israeliradio.app.ui.ageTag(info("1982", group = true), true, today))
        assertEquals(null, com.israeliradio.app.ui.ageTag(info(null), false, today))
        // Rows: performer, "Lyrics & music" for both, separate lyrics/music, writers, album with its own year
        val song = com.israeliradio.app.songinfo.SongInfo(artist = "A", title = "Song", album = "Greatest Hits", year = 1968, albumYear = 2003)
        val people = listOf(
            com.israeliradio.app.songinfo.SongPerson("A", performer = true),
            com.israeliradio.app.songinfo.SongPerson("B", words = true, music = true),
            com.israeliradio.app.songinfo.SongPerson("C", words = true),
            com.israeliradio.app.songinfo.SongPerson("D", music = true),
            com.israeliradio.app.songinfo.SongPerson("E", writer = true),
        )
        val rows = com.israeliradio.app.ui.creditRows(song, people, false)
        assertEquals(listOf("Artist", "Lyrics & music", "Lyrics", "Music", "Written by", "Album"), rows.map { it.label })
        assertEquals("Greatest Hits (2003)", rows.last().text)
        // A single named after the song: only its year if it differs; Hebrew labels
        val single = com.israeliradio.app.songinfo.SongInfo(artist = "א", title = "שיר", album = "שיר - Single", isSingle = true, year = 2020, albumYear = 2020)
        assertEquals(listOf("ביצוע"), com.israeliradio.app.ui.creditRows(single, emptyList(), true).map { it.label })
        // Bigger pictures
        assertEquals("https://is1-ssl.mzstatic.com/image/thumb/x/1500x1500bb.jpg", com.israeliradio.app.ui.hiResUrl("https://is1-ssl.mzstatic.com/image/thumb/x/600x600bb.jpg"))
        assertEquals("https://upload.wikimedia.org/wikipedia/commons/a/ab/Billy_Joel.jpg",
            com.israeliradio.app.ui.hiResUrl("https://upload.wikimedia.org/wikipedia/commons/thumb/a/ab/Billy_Joel.jpg/330px-Billy_Joel.jpg"))
        assertEquals("https://upload.wikimedia.org/wikipedia/commons/thumb/a/ab/Logo.svg/330px-Logo.svg.png",
            com.israeliradio.app.ui.hiResUrl("https://upload.wikimedia.org/wikipedia/commons/thumb/a/ab/Logo.svg/330px-Logo.svg.png"))
        // Original release first
        assertEquals(0, com.israeliradio.app.songinfo.releaseTier("Piano Man"))
        assertEquals(1, com.israeliradio.app.songinfo.releaseTier("Piano Man - Single"))
        assertEquals(3, com.israeliradio.app.songinfo.releaseTier("The Essential Billy Joel"))
        assertEquals(3, com.israeliradio.app.songinfo.releaseTier("Summer Party", "Various Artists"))
        val itunes = """{"results":[
          {"kind":"song","trackName":"Piano Man","artistName":"Billy Joel","collectionName":"The Essential Billy Joel","releaseDate":"2001-10-02T07:00:00Z","artworkUrl100":"https://x/100x100bb.jpg"},
          {"kind":"song","trackName":"Piano Man","artistName":"Billy Joel","collectionName":"Piano Man (Legacy Edition)","releaseDate":"2011-11-08T08:00:00Z","artworkUrl100":"https://y/100x100bb.jpg"},
          {"kind":"song","trackName":"Piano Man","artistName":"Billy Joel","collectionName":"Piano Man - Single","releaseDate":"1973-11-02T08:00:00Z","artworkUrl100":"https://z/100x100bb.jpg"}]}"""
        val m = com.israeliradio.app.songinfo.ITunesParser.parse(itunes, com.israeliradio.app.songinfo.RawSong("Billy Joel", "Piano Man"))!!
        assertEquals("Piano Man (Legacy Edition)", m.album)
        assertEquals(1973, m.year)
        assertEquals(2011, m.albumYear)
        // Update version numbers
        assertEquals(107, com.israeliradio.app.data.Updates.versionCodeOf("2.0.7"))
        assertEquals(50, com.israeliradio.app.data.Updates.versionCodeOf("1.0.50"))
        assertEquals(null, com.israeliradio.app.data.Updates.versionCodeOf("2.0-dev"))
    }
}
