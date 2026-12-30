package com.israeliradio.app

import com.israeliradio.app.data.Backup
import com.israeliradio.app.data.PlayPosition
import com.israeliradio.app.data.PlaylistImport
import com.israeliradio.app.data.Station
import com.israeliradio.app.data.StationCatalog
import com.israeliradio.app.data.StationCatalogFile
import com.israeliradio.app.data.Updates
import com.israeliradio.app.playback.ArtworkProvider
import com.israeliradio.app.playback.CarArt
import com.israeliradio.app.playback.bidiJoin
import com.israeliradio.app.songinfo.PersonInfo
import com.israeliradio.app.songinfo.isOtherVersion
import com.israeliradio.app.songinfo.yearsLine
import com.israeliradio.app.ui.ageTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

/** Tests for the fixes from the December 2026 code reviews. */
class ReviewFixesTest {

    @Test
    fun otherVersionsMatchWholeWordsOnly() {
        // Ordinary album names containing a version word inside another word are not "other versions".
        assertFalse(isOtherVersion("One More Time Discovery", "One More Time"))
        assertFalse(isOtherVersion("Strong Enough Believe", "Strong Enough"))
        assertFalse(isOtherVersion("Stayin' Alive Saturday Night Fever", "Stayin' Alive"))
        assertFalse(isOtherVersion("Credit in the Straight World", "Credit in the Straight World"))
        // Real other versions still are.
        assertTrue(isOtherVersion("Song - Live at Wembley", "Song"))
        // A radio edit is the same recording (often the only version a store has).
        assertFalse(isOtherVersion("Song (Radio Edit)", "Song"))
        assertTrue(isOtherVersion("Song (Club Mix)", "Song"))
        assertTrue(isOtherVersion("שיר - הופעה חיה", "שיר"))
        // ...unless the station said so itself.
        assertFalse(isOtherVersion("Song (Live)", "Song (Live)"))
    }

    @Test
    fun approximateAgesForBirthYearOnly() {
        val today = LocalDate.of(2026, 12, 14)
        fun info(born: String?) = PersonInfo(query = "x", found = true, born = born)
        assertEquals("(27)", ageTag(info("1999-05-01"), false, today))
        assertEquals("(about 27)", ageTag(info("1999"), false, today))
        assertNull(ageTag(info("2030"), false, today))
        assertEquals("b. 1947 · age ~79", yearsLine(info("1947"), false, today))
        assertEquals("b. 1947 · age 79", yearsLine(info("1947-02-06"), false, today))
    }

    @Test
    fun carFacesStayInsideThePicture() {
        for (n in 1..3) {
            val faces = CarArt.faceLayout(n, 640f)
            assertEquals(n, faces.size)
            faces.forEach { f ->
                assertTrue("n=$n left", f.x >= 0f)
                assertTrue("n=$n right ${f.x + f.d}", f.x + f.d <= 640f)
                assertTrue("n=$n bottom", f.y + f.d <= 640f)
            }
        }
        assertEquals(288f, CarArt.faceLayout(1, 640f)[0].d, 0.5f) // 45% for one person
        assertEquals(256f, CarArt.faceLayout(3, 640f)[0].d, 0.5f) // 40% for several
        assertTrue(CarArt.faceLayout(0).isEmpty())
        assertEquals(3, CarArt.faceLayout(5).size)
    }

    @Test
    fun carLineKeepsEachPartsDirection() {
        val line = bidiJoin(listOf("רונית שחר", "Kan Gimel (Reshet Gimel)", "192 kbps"))
        assertEquals("⁨רונית שחר⁩ · ⁨Kan Gimel (Reshet Gimel)⁩ · ⁨192 kbps⁩", line)
        // Direction marks a station sent are removed; empty parts are skipped.
        assertEquals("⁨A⁩", bidiJoin(listOf("‫A‬", "  ")))
    }

    @Test
    fun updateVersionNumbers() {
        assertEquals(104, Updates.versionCodeOf("2.0.4"))
        assertEquals(50, Updates.versionCodeOf("1.0.50"))
        assertEquals(110, Updates.versionCodeOf("2.1.0")); assertEquals(113, Updates.versionCodeOf("2.1.3"))
        assertEquals(111, Updates.versionCodeOf("2.2.0")); assertEquals(114, Updates.versionCodeOf("2.2.3"))
        assertEquals(113, Updates.versionCodeOf("2.3.0")); assertEquals(118, Updates.versionCodeOf("2.8.0")); assertEquals(119, Updates.versionCodeOf("2.9.0")); assertEquals(120, Updates.versionCodeOf("2.10.0")); assertEquals(123, Updates.versionCodeOf("2.10.3")); assertEquals(121, Updates.versionCodeOf("2.11.0")); assertEquals(122, Updates.versionCodeOf("2.11.1")); assertEquals(115, Updates.versionCodeOf("2.3.2")); assertEquals(114, Updates.versionCodeOf("2.4.0")); assertEquals(116, Updates.versionCodeOf("2.4.2")); assertEquals(115, Updates.versionCodeOf("2.5.0")); assertEquals(116, Updates.versionCodeOf("2.6.0")); assertEquals(117, Updates.versionCodeOf("2.7.0")); assertNull(Updates.versionCodeOf("3.9.0"))
        assertNull(Updates.versionCodeOf("2.0.7.extra"))
        assertNull(Updates.versionCodeOf("2.0-dev"))
        assertEquals(215, Updates.codeFromNotes("Install: …\n\nChanges: x\n\nversionCode: 215\n"))
        assertNull(Updates.codeFromNotes("no code here"))
        // A commit message can't fake it: the build's own line comes last.
        assertEquals(105, Updates.codeFromNotes("Changes: versionCode: 999\n\nversionCode: 105\n"))
    }

    @Test
    fun temporaryFailures() {
        assertTrue(com.israeliradio.app.songinfo.isTemporary(java.net.SocketTimeoutException()))
        assertTrue(com.israeliradio.app.songinfo.isTemporary(com.israeliradio.app.songinfo.HttpStatus(429)))
        assertTrue(com.israeliradio.app.songinfo.isTemporary(com.israeliradio.app.songinfo.HttpStatus(503)))
        assertFalse(com.israeliradio.app.songinfo.isTemporary(com.israeliradio.app.songinfo.HttpStatus(404)))
        assertFalse(com.israeliradio.app.songinfo.isTemporary(IllegalStateException()))
    }

    @Test
    fun publicAddressesOnly() {
        fun ip(s: String) = java.net.InetAddress.getByName(s)
        assertFalse(ArtworkProvider.isPublic(ip("127.0.0.1")))
        assertFalse(ArtworkProvider.isPublic(ip("192.168.1.1")))
        assertFalse(ArtworkProvider.isPublic(ip("10.0.0.5")))
        assertFalse(ArtworkProvider.isPublic(ip("169.254.1.1")))
        assertFalse(ArtworkProvider.isPublic(ip("100.64.0.1")))
        assertFalse(ArtworkProvider.isPublic(ip("fd00::1")))
        assertTrue(ArtworkProvider.isPublic(ip("8.8.8.8")))
        assertTrue(ArtworkProvider.isPublic(ip("2606:4700::1111")))
    }

    @Test
    fun onlineStationListChecks() {
        fun st(id: String, streams: List<String> = listOf("https://x.example/$id"), builtIn: Boolean = true) = Station(id = id, name = id, streams = streams, builtIn = builtIn)
        val inApp = StationCatalogFile(version = 2, defaultFavorites = listOf("a"), stations = (1..10).map { st("s$it") })
        assertTrue(StationCatalog.isUsable(inApp.copy(stations = inApp.stations.dropLast(1) + st("new")), inApp))
        assertFalse(StationCatalog.isUsable(inApp.copy(version = 1), inApp)) // older than the app's
        assertFalse(StationCatalog.isUsable(inApp.copy(stations = inApp.stations.take(5)), inApp)) // half missing
        assertFalse(StationCatalog.isUsable(inApp.copy(stations = inApp.stations + st("s1")), inApp)) // duplicate id
        assertFalse(StationCatalog.isUsable(inApp.copy(stations = inApp.stations.dropLast(1) + st("x", emptyList())), inApp)) // no stream
        assertFalse(StationCatalog.isUsable(inApp.copy(stations = inApp.stations.dropLast(1) + st("x", listOf("file:///x"))), inApp))
        // The file's own "built-in" mark can't skip the checks.
        assertFalse(StationCatalog.isUsable(inApp.copy(stations = inApp.stations.dropLast(1) + st("x", listOf("ftp://x"), builtIn = false)), inApp))
        assertFalse(StationCatalog.isUsable(inApp.copy(stations = inApp.stations.dropLast(1) + st("x", listOf("https://localhost/a"), builtIn = false)), inApp))
        // 4 in 5 of the app's stations must still be there (8 of 10 yes, 7 of 10 no).
        assertTrue(StationCatalog.isUsable(inApp.copy(stations = inApp.stations.take(8)), inApp))
        assertFalse(StationCatalog.isUsable(inApp.copy(stations = inApp.stations.take(7)), inApp))
        // Only links change: a renamed station keeps the app's name; new stations aren't added.
        val online = inApp.copy(stations = inApp.stations.map { if (it.id == "s1") it.copy(name = "Other", streams = listOf("https://new.example/s1")) else it } + st("extra"))
        val merged = StationCatalog.overlay(online, inApp)
        assertEquals(listOf("https://new.example/s1"), merged.stations.first { it.id == "s1" }.streams)
        assertEquals("s1", merged.stations.first { it.id == "s1" }.name)
        assertEquals(10, merged.stations.size)
    }

    @Test
    fun backupFiles() {
        val st = """{\"favorites\":[{\"id\":\"a\",\"name\":\"A\",\"streams\":[\"https://x/a\"]},{\"id\":\"b\",\"name\":\"B\",\"streams\":[\"tunein:s1\"]}],\"myStreams\":[]}"""
        fun doc(settings: String) = """{"app":"OnAir","format":1,"createdAt":"2026-12-15T10:00:00","appVersion":"2.0.4","settings":[$settings]}"""
        val c = Backup.parse(doc("""{"k":"quality","t":"s","v":"AUTO"},{"k":"leveler","t":"b","v":"false"},{"k":"state_json","t":"s","v":"$st"}"""))
        assertEquals(2, c.favorites)
        assertEquals(0, c.myStations)
        fun refused(text: String) = runCatching { Backup.parse(text) }.exceptionOrNull() is IOException
        assertTrue(refused("""{"app":"Other","format":1,"settings":[]}"""))
        assertTrue(refused("""{"app":"OnAir","format":9,"settings":[]}"""))
        // A setting this version doesn't know is dropped (backups from newer versions still restore).
        assertFalse(refused(doc("""{"k":"x"}""")))
        assertEquals(1, Backup.parse(doc("""{"k":"future","t":"zz","v":1},{"k":"quality","t":"s","v":"HIGH"}""")).checkedCount)
        assertTrue(refused("not json"))
        // A value of the wrong type for one of the app's own settings would break the next start.
        assertTrue(refused(doc("""{"k":"leveler","t":"s","v":"true"}""")))
        assertTrue(refused(doc("""{"k":"leveler","t":"b","v":"yes"}""")))
        assertTrue(refused(doc("""{"k":"quality","t":"s","v":"ULTRA"}""")))
        assertTrue(refused(doc("""{"k":"quality","t":"s","v":"AUTO"},{"k":"quality","t":"s","v":"LOW"}""")))
        assertTrue(refused(doc("""{"k":"state_json","t":"s","v":"{\"favorites\":[{}]}"}""")))
        assertTrue(refused(doc("""{"k":"state_json","t":"s","v":"not json"}""")))
        assertTrue(refused(doc("""{"k":"home_hidden","t":"ss","v":[1,2]}""")))
        // The part older versions kept about podcasts is passed over, whatever is in it.
        assertFalse(refused("""{"app":"OnAir","format":1,"settings":[],"podcasts":[1]}"""))
        assertFalse(refused("""{"app":"OnAir","format":1,"settings":[{"k":"tab_podcasts","t":"b","v":true},{"k":"home_order","t":"s","v":"PODCASTS,FAVORITES"}],"podcasts":{"subscriptions":[],"speed":1.5}}"""))
    }

    @Test
    fun shortItemsAreNotFinishedAtTheStart() {
        assertFalse(PlayPosition(positionMs = 0, durationMs = 20_000).finished)
        assertFalse(PlayPosition(positionMs = 15_000, durationMs = 45_000).finished)
        assertTrue(PlayPosition(positionMs = 43_000, durationMs = 45_000).finished)
        assertTrue(PlayPosition(positionMs = 3_580_000, durationMs = 3_600_000).finished)
        assertFalse(PlayPosition(positionMs = 3_500_000, durationMs = 3_600_000).finished)
    }

    @Test
    fun playlistImportKeepsCaseSensitiveLinks() {
        val list = PlaylistImport.parse("#EXTM3U\nhttp://Example.com/LiveA\nhttp://example.com/livea\nHTTP://EXAMPLE.COM/LiveA\n")
        assertEquals(listOf("http://Example.com/LiveA", "http://example.com/livea"), list.map { it.url })
    }
}
