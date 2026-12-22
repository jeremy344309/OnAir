package com.israeliradio.app

import com.israeliradio.app.data.CountryPage
import com.israeliradio.app.data.CountryPages
import com.israeliradio.app.data.FileExtras
import com.israeliradio.app.data.FollowedArtist
import com.israeliradio.app.data.Heard
import com.israeliradio.app.data.ListeningLog
import com.israeliradio.app.data.ListeningPeriod
import com.israeliradio.app.data.Picks
import com.israeliradio.app.data.SoundPrint
import com.israeliradio.app.data.SoundPrints
import com.israeliradio.app.data.Station
import com.israeliradio.app.data.StationCatalog
import com.israeliradio.app.data.StationCatalogFile
import com.israeliradio.app.data.StationNames
import com.israeliradio.app.data.TuneInEntry
import com.israeliradio.app.lyrics.Lyrics
import com.israeliradio.app.lyrics.LyricsRepository
import com.israeliradio.app.songinfo.PeopleLookup
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.songinfo.sameShowAndHost
import com.israeliradio.app.ui.artistsOf
import com.israeliradio.app.ui.databaseGenres
import com.israeliradio.app.ui.hiResUrl
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/** Everything new in 2.0.9 that can be checked without a phone. */
class Build209Test {
    private fun st(id: String, name: String, tags: List<String> = emptyList(), clicks: Int = 0, url: String = "http://s/$id", logo: String? = "http://l/$id.png") =
        Station(id = id, name = name, streams = listOf(url), logo = logo, tags = tags, clicks = clicks, countryCode = "UG")

    // ---- Station names

    @Test fun stationNamesAreTidied() {
        assertEquals("Beat FM - Kampala", StationNames.clean("🔴 Beat FM - Kampala (MP3)"))
        assertEquals("Radio X", StationNames.clean("Radio  X 128k"))
        assertEquals("#", StationNames.clean("#").take(1))
        assertEquals("88.2 Sanyu FM", StationNames.clean("88.2 Sanyu FM"))
        assertEquals("רדיו תל אביב", StationNames.clean(" רדיו תל אביב "))
    }

    @Test fun oneStationHasOneKey() {
        assertEquals(StationNames.key("91.2 Crooze FM", "UG"), StationNames.key("crooze fm", "UG"))
        assertEquals(StationNames.key("KFM - Kampala - 93.3 FM", "UG"), StationNames.key("KFM", "UG"))
        assertFalse(StationNames.key("Radio One", "UG") == StationNames.key("Radio Two", "UG"))
        // Never empty, or all unnamed stations would become one.
        assertTrue(StationNames.key("FM Radio", "UG").isNotEmpty())
    }

    @Test fun linksAndLogos() {
        assertEquals(StationNames.linkKey("https://www.a.com/live/"), StationNames.linkKey("http://a.com/live;?x=1"))
        assertTrue(StationNames.foreignLogo("https://www.google.com/s2/favicons?domain=x"))
        assertFalse(StationNames.foreignLogo("https://kfm.co.ug/logo.png"))
        assertFalse(StationNames.usefulTag("UG", "UG")); assertFalse(StationNames.usefulTag("uganda", "UG")); assertTrue(StationNames.usefulTag("gospel", "UG"))
    }

    // ---- Country pages

    @Test fun countryPageHasSections() {
        val played = listOf(
            st("1", "91.2 Crooze FM", listOf("hits"), 50), st("1b", "Crooze FM", emptyList(), 20, url = "http://other/crooze", logo = null),
            st("2", "Capital FM", listOf("pop", "top 40"), 40), st("3", "Radio Simba", emptyList(), 30), st("4", "Power FM Christian", listOf("christian"), 25),
            st("5", "Impact Gospel", listOf("gospel"), 5), st("6", "BBC World Service", listOf("news"), 90), st("7", "CBS News", listOf("news"), 80),
            st("8", "KFM", listOf("news", "talk"), 15), st("9", "Vybez", listOf("dancehall"), 3), st("10", "Galaxy FM", listOf("music"), 4),
        )
        val tuneIn = listOf(TuneInEntry("s1", "Radio Simba 97.3", "News", 95, 64, "mp3"), TuneInEntry("s2", "Sanyu FM 88.2", "Top 40", 97, 64, "mp3"), TuneInEntry("s3", "Broken FM", "Top 40", 10, 64, "mp3"))
        val p = CountryPages.build("UG", played, tuneIn)
        fun ids(k: CountryPage.Kind) = p.sections.firstOrNull { it.kind == k }?.stations.orEmpty().map { it.id }
        // One entry per station, plays added up, the other link kept as a spare.
        val crooze = p.all.first { it.id == "1" }
        assertEquals(70, crooze.clicks); assertEquals(2, crooze.streams.size); assertTrue(p.all.none { it.id == "1b" })
        assertEquals("1", p.top.first().id)
        // Foreign broadcasters aren't "Uganda's top stations".
        assertTrue(p.top.none { it.id == "6" || it.id == "7" })
        assertEquals(setOf("6", "7"), ids(CountryPage.Kind.ABROAD).toSet())
        // TuneIn supplies the missing genre, and stations the other directory doesn't have.
        assertTrue("3" in ids(CountryPage.Kind.NEWS)); assertTrue("8" in ids(CountryPage.Kind.NEWS))
        assertTrue(p.all.any { it.name.contains("Sanyu") }); assertTrue(p.all.none { it.name.contains("Broken") })
        assertEquals(setOf("4", "5"), ids(CountryPage.Kind.RELIGION).toSet())
        // Failing ones are left out.
        assertTrue(CountryPages.build("UG", played, tuneIn, setOf("2")).all.none { it.id == "2" })
        // One station can't make a section.
        assertTrue(p.sections.none { it.stations.size < 2 && it.kind != CountryPage.Kind.ABROAD })
    }

    @Test fun countryPageWithoutAnyAnswer() { val p = CountryPages.build("XX", emptyList(), emptyList()); assertTrue(p.all.isEmpty() && p.sections.isEmpty()) }

    @Test fun foreignOrNot() {
        assertTrue(CountryPages.isForeign(st("a", "CNN International"), "UG")); assertFalse(CountryPages.isForeign(st("a", "CNN"), "US"))
        assertFalse(CountryPages.isForeign(st("a", "Radio Uganda"), "UG")); assertTrue(CountryPages.isForeign(st("a", "Radio Rwanda"), "UG"))
        assertFalse(CountryPages.isForeign(st("a", "Georgia FM"), "US"))
    }

    @Test fun everyCountryHasATuneInRegion() {
        assertEquals("r100433", CountryPages.TUNEIN_REGIONS["UG"]); assertEquals("r100358", CountryPages.TUNEIN_REGIONS["IL"])
        assertTrue(CountryPages.TUNEIN_REGIONS.values.all { Regex("r\\d{6}").matches(it) })
    }

    // ---- Hand-picked lists

    @Test fun picksAreComplete() {
        val json = Json { ignoreUnknownKeys = true }
        val catalog = StationCatalog(json.decodeFromString(StationCatalogFile.serializer(), File("src/main/assets/stations.json").readText()))
        val picks = Picks.parse(File("src/main/assets/picks.json").readText(), catalog)
        for (l in listOf("israeli_hits", "mizrahi", "jewish", "top40", "classic_rock", "jazz", "eighties", "chill", "news_en", "classical", "dance", "morning", "afternoon", "evening", "night")) {
            val list = picks.list(l)
            assertTrue("$l has only ${list.size}", list.size >= 8)
            assertEquals("$l has doubles", list.size, list.distinctBy { it.id }.size)
            assertTrue("$l: a station without a link", list.all { it.streams.isNotEmpty() })
        }
        // Newer details never replace a checked link that still works, or the checked name.
        val one = picks.stations.first()
        picks.update(listOf(one.copy(name = "Other", streams = listOf("http://new/") + one.streams, clicks = 9)))
        val now = picks.stations.first()
        assertEquals(one.name, now.name); assertEquals(one.streams.first(), now.streams.first()); assertEquals(9, now.clicks)
    }

    // ---- Lyrics

    @Test fun lrcIsRead() {
        val l = Lyrics.parseLrc("[ti:X]\n[offset:+500]\n[00:01.50]One\n[00:03.5][00:09.250]Two <00:03.9>words\n[00:05]\n[00:06]\n[01:02:50]Last")
        assertEquals(listOf(1.0, 3.0, 4.5, 8.75, 62.0), l.map { it.at }); assertEquals("Two words", l[1].text); assertEquals("", l[2].text)
        val w = Lyrics(l)
        assertEquals(-1, w.lineAt(0.5)); assertEquals(0, w.lineAt(1.0)); assertEquals(3, w.lineAt(30.0)); assertEquals(4, w.lineAt(1000.0))
        assertNull(Lyrics.fromText("  ", "file")); assertFalse(Lyrics.fromText("Just words\nwithout any times", "file")!!.synced)
        assertTrue(Lyrics.fromText("\uFEFF[00:01.00]א\r\n[00:02.00]ב", "file")!!.synced)
    }

    @Test fun lyricsOfAnotherLengthAreNotSynced() {
        fun rec(d: Double, synced: String? = "[00:01.00]a\n[00:02.00]b", plain: String? = "a b") = LyricsRepository.Record("T", "A", d, synced, plain, false)
        assertEquals(200.0, LyricsRepository.choose(listOf(rec(240.0), rec(200.0)), 201.0)!!.duration, 0.0)
        // Only a live version is known: the words stand still instead of running wrong.
        LyricsRepository.choose(listOf(rec(260.0)), 200.0)!!.let { assertFalse(it.synced); assertEquals("a b", it.plain) }
        // On the radio the length isn't known: two that agree win; a single one isn't trusted.
        assertEquals(200.0, LyricsRepository.choose(listOf(rec(260.0), rec(200.0), rec(201.0)), null)!!.duration, 1.0)
        assertFalse(LyricsRepository.choose(listOf(rec(260.0)), null)!!.synced)
        assertNull(LyricsRepository.choose(emptyList(), null))
    }

    // ---- Sound

    @Test fun loudnessAndLyricsTags() {
        assertEquals(-7.25f, FileExtras.gain("-7.25 dB")!!, 0f); assertEquals(3f, FileExtras.gain("+3,0 dB")!!, 0f); assertNull(FileExtras.gain("x")); assertNull(FileExtras.gain("-99 dB"))
        assertEquals("שלום", FileExtras.uslt(byteArrayOf(3) + "heb".toByteArray() + "d".toByteArray() + 0 + "שלום".toByteArray()))
        assertEquals("hello", FileExtras.uslt(byteArrayOf(1) + "eng".toByteArray() + byteArrayOf(-1, -2, 0, 0) + "hello".toByteArray(Charsets.UTF_16)))
        assertNull(FileExtras.uslt(byteArrayOf(0, 1, 2)))
    }

    @Test fun soundsLikeThis() {
        fun p(id: String, base: Int, bpm: Float = 120f) = SoundPrint(id, 1, SoundPrints.pack(FloatArray(64) { i -> 1f + (if (i / 16 == base) 1f else 0f) + ((id.hashCode() * 31 + i * 7919) and 15) / 60f }), 0f, .5f, bpm, 0, false, "Rock")
        val all = (0 until 40).map { p("f$it", it % 4) }
        val near = SoundPrints.similar(all[0], all, 9)
        assertEquals(9, near.size); assertTrue(near.none { it.first.id == "f0" })
        assertTrue("others first: ${near.map { it.first.id }}", near.all { it.first.id.drop(1).toInt() % 4 == 0 })
        assertTrue(near.zipWithNext().all { (a, b) -> a.second >= b.second })
        assertTrue(SoundPrints.similar(all[0], listOf(all[0])).isEmpty())
    }

    // ---- My listening, followed artists

    @Test fun listeningIsCounted() {
        val zone = ZoneId.of("UTC"); val today = LocalDate.of(2026, 12, 23) // a Wednesday
        fun h(day: LocalDate, a: String, t: String, s: Int = 200, mood: String? = "happy") = Heard(day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli(), s, "$a|$t", a, t, style = "Pop", mood = mood)
        val all = listOf(h(LocalDate.of(2026, 11, 30), "Old", "One"), h(LocalDate.of(2026, 12, 19), "A", "One"), h(LocalDate.of(2026, 12, 20), "A", "One"), h(today, "A", "One"), h(today, "A", "Two", mood = null), h(today, "B", "Three"))
        val w = ListeningLog.summarize(all, ListeningPeriod.THIS_WEEK, today, zone, DayOfWeek.SUNDAY)
        assertEquals(800, w.seconds); assertEquals("One", w.songs.first().item.title); assertEquals(2, w.songs.first().times); assertEquals("A", w.artists.first().item.artist); assertEquals(3, w.artists.first().times)
        assertEquals(1, ListeningLog.summarize(all, ListeningPeriod.LAST_WEEK, today, zone, DayOfWeek.SUNDAY).songs.size)
        assertEquals(1, ListeningLog.summarize(all, ListeningPeriod.LAST_MONTH, today, zone, DayOfWeek.SUNDAY).songs.size)
        ListeningLog.summarize(all, ListeningPeriod.ALL, today, zone, DayOfWeek.SUNDAY).let { assertEquals(4, it.songs.size); assertEquals(all.first().at, it.since) }
        // The turn of the year.
        assertEquals(LocalDate.of(2026, 12, 1), ListeningLog.range(ListeningPeriod.LAST_MONTH, LocalDate.of(2027, 1, 5), DayOfWeek.MONDAY)!!.first)
    }

    @Test fun followedArtistsAreRecognized() {
        val f = FollowedArtist("Omer Adam", "עומר אדם", "Omer Adam")
        assertTrue(f.plays("עומר אדם")); assertTrue(f.plays("Eden Ben Zaken, Omer Adam")); assertFalse(f.plays("Adam")); assertFalse(f.plays("")); assertEquals("עומר אדם", f.name(true))
        val s = SongInfo("Static & Ben El", "T", artistHe = "סטטיק ובן אל")
        assertTrue(artistsOf(s).isNotEmpty())
        assertEquals("Tyler, The Creator", artistsOf(SongInfo("Tyler, The Creator", "T")).single().name)
    }

    // ---- Names and pictures

    @Test fun namesakesAreToldApart() {
        assertFalse(PeopleLookup.nameMatches("Static", "Static-X")); assertTrue(PeopleLookup.nameMatches("John Kennedy", "John F. Kennedy")); assertTrue(PeopleLookup.nameMatches("static", "Static"))
        assertTrue(sameShowAndHost("אברי גלעד", "אברי גלעד")); assertFalse(sameShowAndHost("הבוקר הזה", "אברי גלעד"))
    }

    @Test fun picturesInFullSize() {
        assertEquals("https://upload.wikimedia.org/wikipedia/commons/4/45/Uzifux1.jpg", hiResUrl("https://thumb.wikimedia.org/wikipedia/commons/thumb/4/45/Uzifux1.jpg/250px-Uzifux1.jpg?x=1"))
        assertTrue("1500x1500" in hiResUrl("https://is1-ssl.mzstatic.com/image/thumb/a/100x100bb.jpg"))
    }

    @Test fun genreIsShownOnce() {
        assertEquals(listOf("Pop", "Rock"), databaseGenres("pop", listOf("Pop music", "Rock", "rock"))); assertTrue(databaseGenres(null, emptyList()).isEmpty())
    }

    // ---- Texts

    @Test fun bothLanguagesHaveTheSameTexts() {
        fun map(f: String) = Regex("<(?:string|plurals) name=\"([^\"]+)\"( translatable=\"false\")?[^>]*>(.*?)</(?:string|plurals)>", RegexOption.DOT_MATCHES_ALL).findAll(File(f).readText())
            .filter { it.groupValues[2].isEmpty() }.associate { it.groupValues[1] to it.groupValues[3] }
        val en = map("src/main/res/values/strings.xml"); val he = map("src/main/res/values-iw/strings.xml")
        assertEquals(emptySet<String>(), en.keys - he.keys - setOf("language_he", "language_en")); assertEquals(emptySet<String>(), he.keys - en.keys)
        val arg = Regex("%\\d?\\$?[sd]")
        for ((k, v) in en) he[k]?.let { h -> assertEquals("placeholders of $k", arg.findAll(v).map { it.value }.toSet(), arg.findAll(h).map { it.value }.toSet()) }
        assertNotNull(en["my_listening"]); assertTrue(File("src/main/res/xml/backup_rules.xml").readText().contains("listening.jsonl"))
    }
}
