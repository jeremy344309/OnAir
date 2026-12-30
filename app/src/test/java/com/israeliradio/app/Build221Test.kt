package com.israeliradio.app

import com.israeliradio.app.data.saveText
import com.israeliradio.app.playback.OpenEnded
import com.israeliradio.app.playback.OwnFiles
import com.israeliradio.app.playback.RecordingEnd
import com.israeliradio.app.songinfo.PeopleLookup
import com.israeliradio.app.songinfo.Person
import com.israeliradio.app.songinfo.PersonInfo
import com.israeliradio.app.songinfo.RawSong
import com.israeliradio.app.songinfo.SongEnricher
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.songinfo.SongPerson
import com.israeliradio.app.songinfo.WikiInfobox
import com.israeliradio.app.songinfo.joinSuffixes
import com.israeliradio.app.tv.ChannelLists
import com.israeliradio.app.tv.ChannelMemory
import com.israeliradio.app.tv.Joined
import com.israeliradio.app.tv.PictureSize
import com.israeliradio.app.tv.SoundChoice
import com.israeliradio.app.tv.SoundVersion
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.TvGuide
import com.israeliradio.app.tv.TvList
import com.israeliradio.app.tv.TvPrefs
import com.israeliradio.app.tv.TvSource
import com.israeliradio.app.tv.XmltvReader
import com.israeliradio.app.tv.linkKey
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.IOException
import java.time.Instant

/** Channels, lists, people and files here are invented. */
class Build221Test {
    // ---------------------------------------------------------------- names of your own files

    private class Web { val asked = java.util.Collections.synchronizedList(ArrayList<String>())
        val client = OkHttpClient.Builder().addInterceptor { c ->
            asked += java.net.URLDecoder.decode(c.request().url.toString(), "UTF-8")
            Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).code(404).message("no").body("".toResponseBody()).build()
        }.build() }

    private fun <T> logged(work: suspend () -> T): Pair<T, List<String>> {
        val lines = java.util.Collections.synchronizedList(ArrayList<String>()); Diag.echo = { lines += it }
        try { return runBlocking { work() } to lines.toList() } finally { Diag.echo = null }
    }
    private fun <T> inFolder(work: (File) -> T): T { val d = File.createTempFile("b221", "").also { it.delete(); it.mkdirs() }; try { return work(d) } finally { d.deleteRecursively() } }

    @Test fun aNameReadOffAFileGoesNowhere() = inFolder { dir ->
        val web = Web(); val songs = SongEnricher(dir, web.client, "test"); val people = PeopleLookup(dir, web.client)
        songs.performerInfo = { n, h -> people.lookup(n, performer = true, hint = h) }; songs.hebrewName = { people.hebrewName(it) }; songs.hebrewNames = { people.hebrewNames(it) }
        val raw = RawSong("Zorblax Marker", "Quibble Marker", ownFile = true, guessed = true)
        val (got, log) = logged {
            var seen: SongInfo? = null
            val s = songs.enrich(raw, fresh = true) { seen = it }; assertEquals(s, seen)
            songs.lookAgainLater(raw, "local:x", false); songs.lookAgain()
            people.forSong(s, false); songs.albumTracks(s.copy(appleId = "1")); songs.musicFacts(s)
            com.israeliradio.app.lyrics.LyricsRepository(web.client, File(dir, "l"), "test").find(s, 100.0, ownFile = true)
            assertNull(songs.cached(raw)); s
        }
        assertEquals("Zorblax Marker", got.artist); assertEquals("Quibble Marker", got.title); assertTrue(got.complete && got.guessed)
        assertEquals("nothing may be asked: ${web.asked}", 0, web.asked.size); assertTrue(log.toString(), log.none { "Marker" in it })
        // The same after the names were turned around or copied.
        assertTrue(raw.flipped().guessed)
    }

    @Test fun taggedFilesAreLookedUpButNeverNamedInTheLog() = inFolder { dir ->
        val web = Web(); val songs = SongEnricher(dir, web.client, "test"); val people = PeopleLookup(dir, web.client)
        songs.performerInfo = { n, h -> people.lookup(n, performer = true, hint = h) }; songs.hebrewName = { people.hebrewName(it) }; songs.hebrewNames = { people.hebrewNames(it) }
        val (s, log) = logged {
            val s = songs.enrich(RawSong("Zorblax Marker", "Quibble Marker", ownFile = true)) {}
            people.forSong(s.copy(writers = listOf(Person(en = "Wumbo Marker"))), false); s
        }
        assertTrue(s.ownFile); assertTrue(web.asked.any { "Zorblax" in it }); assertTrue(log.toString(), log.isNotEmpty() && log.none { "Marker" in it })
        // The same song from a station is named as before, and isn't taken for a file.
        val (t, log2) = logged { songs.enrich(RawSong("Zorblax Marker", "Quibble Marker"), fresh = true) {} }
        assertFalse(t.ownFile); assertTrue(log2.any { "Zorblax Marker" in it })
    }

    @Test fun onlyTrustedAppsSeeYourFiles() {
        fun may(app: String, trusted: Boolean = false, companion: Boolean = false) = OwnFiles.mayKnow(app, "me", trusted, companion)
        assertTrue(may("me")); assertTrue(may("com.google.android.projection.gearhead")); assertTrue(may("some.system.part", trusted = true)); assertTrue(may("x", companion = true)); assertFalse(may("some.other.app"))
        for (id in listOf("local:content://d/x", "rec:content://m/1", "browse/files", "files/ab/Music")) assertTrue(id, OwnFiles.isPrivate(id))
        for (id in listOf("galgalatz", "rb:1", "browse", "favorites")) assertFalse(id, OwnFiles.isPrivate(id))
    }

    @Test fun rareSpellingsOfLinksAreCleaned() {
        for (l in listOf("https://h.example/secret/key", "RTSP://h.example/secret", "https%3A%2f%2Fh.example%2Fsecret", "rtmp%3a%2F%2fh.example%2Fsecret", "https:\\/\\/h.example\\/secret", "udp://h.example/secret", "content%3A%2F%2Fd%2Fsecret", "content://d/tree/a secret song.mov", "file:///x/secret.m4b"))
            Diag.clean("got $l now").let { assertFalse("$l → $it", "secret" in it) }
        for (l in listOf("Failed to determine if primary:Music/A - secret.mp3 is child of primary:Music: Missing file for primary:Music/A - secret.mp3 at /storage/emulated/0/Music/A - secret.mp3", "open 1A2B-3C4D:Songs/secret", "primary%3AMusic%2Fsecret one.mp3", "/sdcard/Music/secret"))
            Diag.clean("got $l\nnext line").let { assertFalse("$l → $it", "secret" in it); assertTrue(it.endsWith("\nnext line")) }
        assertEquals("a h.example b", Diag.clean("a h.example b")); assertTrue("h.example" in Diag.clean("https://h.example/a"))
    }

    // ---------------------------------------------------------------- the song that came and went

    @Test fun aSongThatIsOverStaysOver() {
        // The feed says the same thing every 20 seconds; the song's length is only known while the song is shown.
        val o = OpenEnded(); val start = Instant.parse("2026-01-01T10:00:00Z"); var shown = true; var changes = 0
        for (s in 0..1200 step 20) {
            val over = o.over(start, "a|b", if (shown) 180_000L else null, start.plusSeconds(s.toLong()))
            if (shown == over) { shown = !over; changes++ }
        }
        assertFalse(shown); assertEquals("it goes once and doesn't come back", 1, changes)
        // The next item is another matter, also the same song played again later.
        assertFalse(o.over(start.plusSeconds(1200), "a|b", null, start.plusSeconds(1210))); assertFalse(o.over(start.plusSeconds(1200), "c|d", null, start.plusSeconds(1210)))
        val n = OpenEnded(); n.end(start, "a|b"); assertTrue(n.over(start, "a|b", 180_000, start.plusSeconds(5))); n.reset(); assertFalse(n.over(start, "a|b", 180_000, start.plusSeconds(5)))
    }

    // ---------------------------------------------------------------- people

    @Test fun juniorIsPartOfTheName() {
        assertEquals(listOf("Marlo Pinto, Jr.", "Dina Vale"), WikiInfobox.names("Marlo Pinto, Jr., Dina Vale")); assertEquals(listOf("Marlo Pinto, Jr."), WikiInfobox.names("[[Marlo Pinto]], Jr.").takeLast(1).ifEmpty { listOf("") }.map { if (it == "Marlo Pinto") "Marlo Pinto, Jr." else it })
        assertTrue(WikiInfobox.names("Dina Vale, Jr.").none { it == "Jr." })
        assertEquals(listOf(Person(en = "Marlo Pinto, Jr."), Person(en = "Dina Vale")), joinSuffixes(listOf(Person(en = "Marlo Pinto"), Person(en = "Jr."), Person(en = "Dina Vale")))); assertEquals(emptyList<Person>(), joinSuffixes(listOf(Person(en = "Jr."))))
        for (n in listOf("Jr.", ", Sr", "III", "A.", "?")) assertFalse(n, PeopleLookup.tellsSomeone(n)); for (n in listOf("U2", "טל", "Jr Walker")) assertTrue(n, PeopleLookup.tellsSomeone(n))
        assertTrue(PeopleLookup.isFolk("עממי צפון אפריקאי"))
    }

    @Test fun aLastNameAloneIsThePerformer() {
        assertEquals("Ninet Marom", PeopleLookup.wholeName("Marom", listOf("Ninet Marom"), listOf("Marom", "Dan Oz"))); assertEquals("נועה מרום", PeopleLookup.wholeName("מרום", listOf("נועה מרום"), listOf("מרום")))
        assertNull("two of that name", PeopleLookup.wholeName("Marom", listOf("Ninet Marom"), listOf("Gil Marom"))); assertNull(PeopleLookup.wholeName("Marom", listOf("Dan Oz"), listOf("Gil Marom"))); assertNull(PeopleLookup.wholeName("Gil Marom", listOf("Ninet Marom"), emptyList()))
        inFolder { d ->
            val list = runBlocking { PeopleLookup(d, Web().client).forSong(SongInfo("נועה מרום", "שיר", lyricists = listOf(Person(he = "מרום")), composers = listOf(Person(he = "דן עוז"))), true, lookUp = false) }
            assertEquals(listOf("נועה מרום", "דן עוז"), list.map { it.name }); assertTrue(list[0].performer && list[0].words)
        }
    }

    @Test fun aHostWhoSingsIsOnePerson() {
        val p = PeopleLookup.mergeSamePeople(listOf(SongPerson("Dina Vale", performer = true, info = PersonInfo("Dina Vale", true, "Q1")), SongPerson("דינה וייל", host = true, info = PersonInfo("דינה וייל", true, "Q1"))))
        assertEquals(1, p.size); assertTrue(p[0].host && p[0].performer)
    }

    // ---------------------------------------------------------------- sound

    private fun v(id: String, group: String?, channels: Int? = null, codec: String? = "mp4a.40.2", name: String = "Hebrew", lang: String = "he") = SoundVersion(id, lang, name, 0, codec, null, channels, null, false, group, "m$id")

    @Test fun stereoUnlessTheOutputSaysMore() {
        val two = listOf(v("0:0", "a", 6), v("0:1", "b", 2))
        assertEquals("0:1", SoundChoice.best(two, "a", 2)!!.first.id); assertEquals("0:0", SoundChoice.best(two, "b", 6)!!.first.id)
        // Dolby without a count is surround.
        val dolby = listOf(v("0:0", "a", null, "ec-3"), v("0:1", "b")); assertEquals("0:1", SoundChoice.best(dolby, "a", 2)!!.first.id); assertEquals("0:0", SoundChoice.best(dolby, "b", 6)!!.first.id); assertTrue(dolby[0].surround); assertFalse(dolby[1].surround)
        // Nothing tells them apart but the picture they belong to.
        assertEquals("0:1", SoundChoice.best(listOf(v("0:0", "low"), v("0:1", "high")), "high", 2)!!.first.id)
    }

    @Test fun aCommentaryIsNoCopyOfTheSound() {
        val main = v("0:0", "a"); assertEquals(listOf("0:0"), SoundChoice.sameSound(listOf(main, v("0:1", "b", name = "Commentary"), v("0:2", "c", name = "תיאור קולי")), main).map { it.id })
    }

    @Test fun aVersionPickedByHandIsFoundAgain() {
        val before = listOf(v("0:0", "a", 2), v("0:1", "b", 6, "ac-3"), v("1:0", "a", 2, name = "English", lang = "en")); val key = before[1].key
        val after = listOf(v("0:0", "x", 2, name = "English", lang = "en"), v("1:0", "x", 2), v("2:0", "y", null, "ec-3")); assertEquals(listOf("2:0"), SoundChoice.byHand(after, key).map { it.id })
        assertTrue(SoundChoice.byHand(after.take(2), key).isEmpty()); assertNotEquals(before[0].key, before[1].key)
    }

    // ---------------------------------------------------------------- one channel in several lists

    private fun ch(id: String, name: String = id, country: String? = null, number: Int? = null, guide: String? = null, link: String = id, group: String = "", backupOf: String? = null, logo: String? = null, more: List<String> = emptyList(), special: Boolean = false) =
        TvChannel(id, number, name, guide, logo, group, listOf(TvSource("https://$link.example/a.m3u8", special = special)) + more.map { TvSource("https://$it.example/a.m3u8") }, backupOf, country, "general")
    private fun list(id: String, at: Long, vararg c: TvChannel, guides: List<String> = emptyList()) = TvList(id, "List $id", null, at, c.toList(), guides)
    private fun ids(j: Joined) = j.channels.map { it.id }

    @Test fun threeListsShowEachChannelOnce() {
        val j = Joined.of(listOf(
            list("A", 1, ch("a1", "Harbor", "IL", 11, "h.1", logo = "https://l.example/old"), ch("a2", "Kite", "IL")),
            list("B", 3, ch("b1", "Harbor", null, 12, "h.1", more = listOf("a1")), ch("b3", "Lantern", "US")),
            list("C", 2, ch("c1", "HARBOR", "IL", 11, "h.1", logo = "https://l.example/new"), ch("c2", "Kite", "IL"), ch("c4", "Only here")),
        ))
        // The first list's ids and order, whatever is newest.
        assertEquals(listOf("a1", "a2", "b3", "c4"), ids(j)); assertEquals(listOf("a1", "b1", "c1"), j.copies("c1")); assertEquals("a2", j.shown("c2")); assertEquals(setOf("a1", "a2"), j.doubles)
        val h = j.channels[0]
        // The newest list (B) speaks; what it lacks comes from the next newest; every address once, the newest's first.
        assertEquals("Harbor", h.name); assertEquals(12, h.number); assertEquals("https://l.example/new", h.logo); assertEquals("https://l.example/old", h.logo2); assertEquals("IL", h.country)
        assertEquals(listOf("b1", "a1", "c1"), h.sources.map { it.url.removePrefix("https://").substringBefore('.') })
    }

    @Test fun whatIsNotJoined() {
        fun apart(a: TvChannel, b: TvChannel) = assertEquals("${a.name} / ${b.name}", 2, Joined.of(listOf(list("A", 1, a), list("B", 2, b))).channels.size)
        fun same(a: TvChannel, b: TvChannel) = assertEquals("${a.name} / ${b.name}", 1, Joined.of(listOf(list("A", 1, a), list("B", 2, b))).channels.size)
        apart(ch("a", "News 24", "US"), ch("b", "News 24", "FR")); apart(ch("a", "Harbor 5"), ch("b", "Harbor 5+")); apart(ch("a", "Harbor", guide = "h"), ch("b", "Kite", guide = "h")); apart(ch("a", "Harbor", number = 5), ch("b", "Kite", number = 5))
        apart(ch("a", "!!"), ch("b", "??")); apart(ch("a", "Harbor"), ch("b", "Harbor", group = "Israel - Backups"))
        same(ch("a", "Harbor", guide = "h"), ch("b", "Harbor", guide = "other")); same(ch("a", "Harbor", guide = "h"), ch("b", "Harbor FHD", guide = "H")); same(ch("a", "Harbor HD | הנמל HD", guide = "h"), ch("b", "Harbor | הנמל", guide = "h")); same(ch("a", "Harbor", "IL"), ch("b", "harbor", null))
        same(ch("a", "Harbor"), ch("b", "Harbor HD")); same(ch("a", "Harbor", group = "X - Backups"), ch("b", "Harbor", group = "Y - Backups"))
        // Two guide channels of one name stay two in a list; where two would do, none does; numbers and guides decide before names.
        assertEquals(3, Joined.of(listOf(list("A", 1, ch("a", "Harbor", number = 1, guide = "h1"), ch("a2", "Harbor", number = 2, guide = "h2")), list("B", 2, ch("b", "Harbor")))).channels.size)
        val byNumber = Joined.of(listOf(list("A", 1, ch("a", "Harbor", number = 1, guide = "h1"), ch("a2", "Harbor", number = 2, guide = "h2")), list("B", 2, ch("b", "Harbor", number = 2, guide = "h2"), ch("b2", "Harbor", number = 1, guide = "h1")))); assertEquals("a2", byNumber.shown("b")); assertEquals("a", byNumber.shown("b2"))
        val quality = Joined.of(listOf(list("A", 1, ch("a", "Harbor HD", guide = "h")), list("B", 2, ch("b", "Harbor", guide = "h"), ch("b2", "Harbor HD", guide = "h")))); assertEquals(listOf("a"), ids(quality)); assertEquals("a", quality.shown("b2"))
        // A list that names no country can't tie two countries together.
        val chain = Joined.of(listOf(list("A", 1, ch("a", "News", "US")), list("B", 2, ch("b", "News")), list("C", 3, ch("c", "News", "IL")))); assertEquals(listOf("a", "c"), ids(chain)); assertEquals("US", chain.channels[0].country)
    }

    @Test fun backupsFollowTheirChannel() {
        val j = Joined.of(listOf(list("A", 1, ch("a", "Harbor")), list("B", 2, ch("b", "Harbor", link = "b", special = true, more = listOf("b2")), ch("bb", "Harbor spare", group = "X - Backups", backupOf = "b"))))
        assertEquals("a", j.channels.first { it.id == "bb" }.backupOf)
        // A special version stays last, whichever list it is from.
        assertTrue(j.channels[0].sources.last().special); assertEquals(3, j.channels[0].sources.size)
    }

    private val both = Joined.of(listOf(list("A", 1, ch("a", "Harbor"), ch("k", "Kite")), list("B", 2, ch("b", "Harbor"), ch("m", "Moss"))))

    @Test fun choicesOnAnyCopyCount() {
        val j = both
        // Stored under the second copy (as 2.2.0 did, when they were two channels).
        val p = TvPrefs(favorites = listOf("k", "b", "a"), recent = listOf("b", "k", "a"), last = "b", order = listOf("m", "b", "a", "k"), channels = mapOf("b" to ChannelMemory(country = "FR", seenHeight = 720), "a" to ChannelMemory(seenHeight = 1080, subtitles = "")))
        val w = j.view(p); assertEquals(listOf("k", "a"), w.favorites); assertEquals(listOf("a", "k"), w.recent); assertEquals("a", w.last); assertEquals(listOf("m", "a", "k"), w.order); assertEquals(ChannelMemory(country = "FR", seenHeight = 1080, subtitles = ""), w.channels["a"]); assertNull(w.channels["b"])
        // Off means off, whatever it was stored under; on means once.
        for (id in listOf("a", "b")) { val off = j.toggleFavorite(p, id); assertEquals(listOf("k"), off.favorites); assertEquals(listOf("k", "a"), j.toggleFavorite(off, id).favorites) }
        // Twenty recent places for twenty channels.
        assertEquals(listOf("a", "k"), j.watched(p, "b").recent); assertEquals("a", j.watched(p, "b").last)
        // Clearing a word clears it for good.
        val cleared = j.remember(p, "b") { it.copy(country = null) }; assertNull(j.view(cleared).channels["a"]!!.country); assertEquals(720.coerceAtLeast(1080), j.view(cleared).channels["a"]!!.seenHeight)
    }

    @Test fun hiddenMeansEveryCopy() {
        val j = both
        assertEquals(setOf("a", "b"), j.hide(TvPrefs(), "a", true).hidden); assertTrue(j.hide(TvPrefs(hidden = setOf("a", "b", "k")), "b", false).hidden == setOf("k"))
        assertTrue("only the copy that was one too many was hidden", j.view(TvPrefs(hidden = setOf("b"))).hidden.isEmpty()); assertEquals(setOf("a"), j.view(TvPrefs(hidden = setOf("a", "b"))).hidden)
        assertTrue(j.view(TvPrefs(silent = setOf("a"))).silent.isEmpty()); assertEquals(setOf("a", "b", "k"), j.checked(TvPrefs(silent = setOf("k", "m")), setOf("a", "m"), setOf("a")))
        // A new list brings the hidden channel along: it stays hidden.
        val more = Joined.of(both.of + list("C", 9, ch("c", "Harbor"), ch("c2", "Kite"))); val p = Joined.hideNewCopies(TvPrefs(hidden = setOf("a", "b")), both, more)
        assertEquals(setOf("a", "b", "c"), p.hidden); assertEquals(setOf("a"), more.view(p).hidden)
    }

    /** Your choices after the lists change from [from] to [next], as every page sees them. */
    private fun after(p: TvPrefs, from: Joined, next: Joined, renamed: Map<String, String> = emptyMap()): Pair<TvPrefs, Map<String, String>> {
        val to = Joined.moves(from, next, renamed); return Joined.hideNewCopies(ChannelLists.renamed(p, to), from, next) to to
    }

    @Test fun tryToLoseAFavorite() {
        val one = list("A", 1, ch("a", "Harbor", "IL"), ch("k", "Kite")); val two = list("B", 2, ch("b", "Harbor"), ch("m", "Moss")); val three = list("C", 3, ch("c", "Harbor", "IL"), ch("k@C", "Kite"))
        val all = Joined.of(listOf(one, two, three)); val lists = listOf(one, two, three)
        for (stored in listOf("a", "b", "c")) {
            val p = TvPrefs(favorites = listOf("k", stored), hidden = setOf("m"), last = stored, channels = mapOf(stored to ChannelMemory(sound = "x")))
            // Any order in which lists are taken away: the favorite is there until the last list with the channel goes.
            for (first in lists) for (second in lists - first) {
                val j1 = Joined.of(lists - first); val (p1, _) = after(p, all, j1); val j2 = Joined.of(lists - first - second); val (p2, _) = after(p1, j1, j2)
                for ((q, j) in listOf(p1 to j1, p2 to j2)) {
                    val shown = j.channels.first { it.name == "Harbor" }.id
                    assertTrue("$stored, without ${first.id} and ${second.id}", shown in j.view(q).favorites); assertEquals(shown, j.view(q).last); assertEquals("x", j.view(q).channels[shown]!!.sound); assertEquals(j.view(q).favorites.distinct(), j.view(q).favorites)
                }
            }
        }
        // An update that gives the channel's entry another name: the favorite goes on under the other copy.
        val renamedList = list("A", 4, ch("a", "Quite Another", "IL")); val j = Joined.of(listOf(renamedList, two)); val was = Joined.of(listOf(one, two))
        val (p, _) = after(TvPrefs(favorites = listOf("a")), was, j); assertTrue(p.favorites.isNotEmpty())
        // Two lists replaced by one that is a new copy of both.
        val c = ChannelLists.carry(listOf(one.channels, two.channels), listOf(ch("n", "Harbor", "IL"), ch("n2", "Moss")), emptySet(), "A"); val next = Joined.of(listOf(TvList("A", "x", channels = c.channels)))
        for (s in listOf("a", "b")) assertEquals(listOf("a"), next.view(after(TvPrefs(favorites = listOf(s)), was, next, c.renamed).first).favorites)
    }

    @Test fun undoTakesBackOnlyTheChange() {
        val a = list("A", 1, ch("a", "Harbor"), ch("k", "Kite")); val b = list("B", 2, ch("b", "Harbor"), ch("m", "Moss")); val was = Joined.of(listOf(a, b)); val next = Joined.of(listOf(b))
        val before = TvPrefs(favorites = listOf("a", "k", "m"), hidden = setOf("a"), order = listOf("k", "a"), channels = mapOf("a" to ChannelMemory(country = "FR"), "m" to ChannelMemory(audio = "he")), last = "a")
        val (changed, to) = after(before, was, next); assertEquals(mapOf("a" to "b"), to); assertEquals(listOf("b", "k", "m"), changed.favorites)
        // Nothing chosen since: exactly as before.
        assertEquals(before, ChannelLists.undone(before, changed, changed, to))
        // Since then: one more favorite, one taken away, one hidden, a correction, another setting.
        val now = changed.copy(favorites = listOf("b", "m", "z"), hidden = changed.hidden + "m", channels = changed.channels + ("m" to ChannelMemory(audio = "en")), showBackups = true)
        val u = ChannelLists.undone(before, changed, now, to)
        assertEquals(listOf("a", "m", "z"), u.favorites); assertEquals(setOf("a", "m"), u.hidden); assertEquals("en", u.channels["m"]!!.audio); assertEquals("FR", u.channels["a"]!!.country); assertTrue(u.showBackups); assertEquals("a", u.last)
        // The favorite was switched off after the update, under its new id: undoing the update doesn't bring it back.
        assertEquals(listOf("k", "m"), ChannelLists.undone(before, changed, changed.copy(favorites = changed.favorites - "b"), to).favorites)
        assertEquals(ChannelMemory(country = "IL"), ChannelLists.undone(before, changed, changed.copy(channels = mapOf("b" to ChannelMemory(country = "IL"))), to).channels["b"])
    }

    /** As the store does it: change the lists, choose something, take the change back. */
    private fun undo(then: Joined, next: Joined, p: TvPrefs, choose: (TvPrefs) -> TvPrefs): TvPrefs {
        val (left, to) = after(then.tidy(p), then, next)
        return if (left == p) Joined.undone(then, next, choose(p), null, null, emptyMap()) else Joined.undone(then, next, choose(left), p, left, to)
    }

    @Test fun undoKeepsWhatWasChosenUnderANewId() {
        val b = list("B", 2, ch("H", "Harbor"), ch("m", "Moss")); val then = Joined.of(listOf(list("A", 1, ch("k", "Kite")), b)); val next = Joined.of(listOf(list("A", 3, ch("k", "Kite"), ch("H@lA", "Harbor")), b)); assertEquals("H@lA", next.shown("H"))
        val p = TvPrefs(favorites = listOf("H", "m"), channels = mapOf("H" to ChannelMemory(country = "FR")))
        // Watching it, moving it among the favorites: all of that wrote it under the new list's id.
        val u = undo(then, next, p) { next.watched(next.remember(it.copy(favorites = listOf("m", "H@lA")), "H@lA") { m -> m.copy(sound = "s") }, "H@lA") }
        assertEquals(listOf("m", "H"), u.favorites); assertEquals(ChannelMemory(country = "FR", sound = "s"), u.channels["H"]); assertEquals("H", u.last); assertEquals(listOf("H"), u.recent)
        val hidden = undo(then, next, p) { next.hide(it, "H@lA", true) }; assertTrue("H" in then.view(hidden).hidden)
        // The favorites put into another order after a change that renamed some of them.
        val two = Joined.of(listOf(list("A", 1, ch("a", "Harbor"), ch("k", "Kite")), b)); val one = Joined.of(listOf(b.copy(channels = b.channels + ch("k2", "Kite"))))
        assertEquals(listOf("m", "a"), undo(two, one, TvPrefs(favorites = listOf("a", "m"))) { it.copy(favorites = it.favorites.reversed()) }.favorites)
        // What 2.2.0 wrote down: only the choices of then. What was chosen since stays all the same.
        val old = Joined.undone(two, one, TvPrefs(favorites = listOf("H", "m", "k2")), TvPrefs(favorites = listOf("a", "m")), null, emptyMap()); assertEquals(listOf("a", "m", "k2"), old.favorites)
    }

    @Test fun choicesFindTheirChannelOnAnotherDevice() {
        val one = Joined.of(listOf(list("A", 1, ch("tv:H", "Harbor"), ch("tv:M", "Moss")))); val two = Joined.of(listOf(list("A", 1, ch("tv:H", "Harbor"), ch("tv:M", "Moss")), list("B", 2, ch("tv:H@lb", "Harbor"))))
        // The older list was removed on the first device: its choices carry the newer one's id.
        val p = one.adopt(TvPrefs(favorites = listOf("tv:M", "tv:H@lc4"), hidden = setOf("tv:H@lc4"), last = "tv:H@lc4", channels = mapOf("tv:H@lc4" to ChannelMemory(audio = "he"))))
        assertEquals(listOf("tv:M", "tv:H"), p.favorites); assertEquals(setOf("tv:H"), p.hidden); assertEquals("tv:H", p.last); assertEquals("he", p.channels["tv:H"]!!.audio)
        assertEquals(setOf("tv:H"), two.view(two.adopt(TvPrefs(hidden = setOf("tv:H")))).hidden); assertEquals(TvPrefs(favorites = listOf("tv:Z")), one.adopt(TvPrefs(favorites = listOf("tv:Z"))))
        // Two channels it could be: then it is neither.
        assertEquals(listOf("tv:H@lx"), Joined.of(listOf(list("A", 1, ch("tv:H", "Harbor", number = 1, guide = "h1"), ch("tv:H@la-2", "Harbor", number = 2, guide = "h2")))).adopt(TvPrefs(favorites = listOf("tv:H@lx"))).favorites)
        // Added again after everything was removed: only the new list's own channels take them.
        assertEquals(listOf("tv:H"), one.adopt(TvPrefs(favorites = listOf("tv:H@lc4")), setOf("tv:H")).favorites); assertEquals(listOf("tv:H@lc4"), one.adopt(TvPrefs(favorites = listOf("tv:H@lc4")), setOf("tv:M")).favorites)
    }

    @Test fun halfAMarkHidesNothingLater() {
        val a = list("A", 1, ch("a", "Harbor")); val b = list("B", 2, ch("b", "Harbor")); val j = Joined.of(listOf(a, b)); val p = TvPrefs(hidden = setOf("a"), channels = mapOf("a" to ChannelMemory(country = "FR"), "b" to ChannelMemory(country = "IL", audio = "he")))
        assertTrue(j.tidy(p).hidden.isEmpty()); assertEquals(setOf("a", "b"), j.tidy(p.copy(hidden = setOf("a", "b"))).hidden)
        // Both copies had a word on the country: the one that is shown stays the one, also when its list goes.
        assertEquals("FR", j.view(p).channels["a"]!!.country); val alone = Joined.of(listOf(b)); assertEquals(ChannelMemory(country = "FR", audio = "he"), alone.view(after(j.tidy(p), j, alone).first).channels["b"])
        // Two entries without a country that you put into two countries yourself are two channels.
        val own = mapOf("a" to ChannelMemory(country = "US"), "b" to ChannelMemory(country = "FR")); assertEquals(2, Joined.of(listOf(a, b), own).channels.size); assertEquals(1, Joined.of(listOf(a, b), own - "b").channels.size)
    }

    @Test fun theOtherLinkIsOneNotTriedYet() {
        val c = ch("a", "Harbor", more = listOf("a2", "a3")); fun other(at: Int, vararg tried: Int) = com.israeliradio.app.tv.TvState(channel = c, source = at, tried = tried.toSet()).otherLink
        assertEquals(1, other(0)); assertEquals(2, other(1, 0)); assertEquals(0, other(2, 0, 1)); assertEquals(1, other(0, 0, 1, 2)); assertNull(com.israeliradio.app.tv.TvState(channel = ch("b"), source = 0).otherLink)
    }

    @Test fun chosenBeatsMeasured() {
        val m = ChannelLists.renamed(TvPrefs(channels = mapOf("new" to ChannelMemory(seenHeight = 1080, seenBy = mapOf("x" to 1080)), "old" to ChannelMemory(country = "FR", size = PictureSize.FILL, seenHeight = 480, guideId = "g", link = "l", seenBy = mapOf("y" to 480)))), mapOf("old" to "new")).channels["new"]!!
        assertEquals("FR", m.country); assertEquals(PictureSize.FILL, m.size); assertEquals(1080, m.seenHeight); assertEquals("g", m.guideId); assertEquals("l", m.link); assertEquals(mapOf("x" to 1080, "y" to 480), m.seenBy)
    }

    @Test fun aLinkIsRememberedWithoutItsAddress() {
        val c = both.channels[0]; assertEquals(2, c.sources.size); val k = linkKey(c.sources[1]); assertTrue(k.length >= 8 && "example" !in k)
        // The order of the links changes with the lists: the stand-in doesn't.
        assertEquals(k, linkKey(TvSource(c.sources[1].url, "another name")))
    }

    @Test fun olderListsCanGo() {
        assertTrue(Joined.olderLists(both).isEmpty()); assertEquals(listOf("a"), Joined.doublesIn(both))
        val j = Joined.of(listOf(list("A", 1, ch("a", "Harbor")), list("B", 2, ch("b", "Kite"), ch("b9", "Moss")), list("C", 3, ch("c", "Harbor"), ch("c2", "Kite")))); assertEquals(listOf("A"), Joined.olderLists(j).map { it.id })
    }

    @Test fun manyChannelsAreJoinedQuickly() {
        fun big(id: String, at: Long) = TvList(id, id, null, at, (0 until 5_000).map { ch("$id$it", "Channel number $it", listOf("IL", "US", null)[it % 3], it, if (it % 2 == 0) "g$it" else null) })
        val l = listOf(big("A", 1), big("B", 2)); repeat(4) { Joined.of(l) }
        val ms = (1..5).minOf { val t = System.nanoTime(); assertEquals(5_000, Joined.of(l).channels.size); (System.nanoTime() - t) / 1e6 }
        assertTrue("took $ms ms", ms < 200)
    }

    // ---------------------------------------------------------------- saving, recording, guides, websites

    @Test fun aFailedSaveKeepsWhatWasThere() = inFolder { d ->
        val f = File(d, "x.json"); f.saveText("one"); f.saveText("two"); assertEquals("two", f.readText()); assertEquals(1, d.listFiles()!!.size)
        // The place is taken by something that can't be replaced: the save fails, and nothing is lost.
        val dir = File(d, "y.json").also { it.mkdirs(); File(it, "inside").writeText("kept") }
        try { dir.saveText("no"); fail() } catch (_: IOException) {}
        assertEquals("kept", File(dir, "inside").readText()); assertFalse(File(d, "y.json.tmp").exists())
    }

    @Test fun aRecordingEndsWithOneTrueMessage() {
        assertEquals(RecordingEnd.Nothing, RecordingEnd.of(null, 0, false, null, 0)); assertEquals(RecordingEnd.Nothing, RecordingEnd.of("a.mp3", 0, true, null, 0)); assertEquals(RecordingEnd.Saved("a.mp3", 2), RecordingEnd.of("a.mp3", 9, true, null, 2))
        assertTrue(RecordingEnd.of("a.mp3", 9, false, null, 0) is RecordingEnd.Failed); assertEquals(RecordingEnd.Failed("HTTP 404"), RecordingEnd.of(null, 0, false, "HTTP 404", 0)); assertTrue(RecordingEnd.of("a.mp3", 9, true, "broke off", 0) is RecordingEnd.Saved)
    }

    @Test fun websitesAreToldApartByTheirMainName() {
        assertEquals("service.example", TvGuide.siteOf("https://edge7.cdn.service.example/live/a.m3u8")); assertEquals("shop.co.il", TvGuide.siteOf("http://www.live.shop.co.il/x")); assertEquals("10.0.0.7", TvGuide.siteOf("http://10.0.0.7:80/x")); assertEquals("a.tv", TvGuide.siteOf("https://a.tv/x")); assertNotEquals(TvGuide.siteOf("https://a.one.example/x"), TvGuide.siteOf("https://a.two.example/x"))
    }

    @Test fun aGuideThatIsTooBigStops() {
        val xml = buildString { append("<tv><channel id=\"a\"><display-name>A</display-name></channel>"); repeat(2_000) { append("<programme channel=\"a\" start=\"20260101000000 +0000\" stop=\"20260101010000 +0000\"><title>T$it</title></programme>") }; append("</tv>") }.toByteArray()
        fun read(most: Long) = XmltvReader.read(xml.inputStream(), 0, Long.MAX_VALUE, most = most, wanted = { it.keys }) {}
        assertEquals(1, read(10_000_000).size); try { read(20_000); fail() } catch (_: XmltvReader.TooBig) {}
    }
}
