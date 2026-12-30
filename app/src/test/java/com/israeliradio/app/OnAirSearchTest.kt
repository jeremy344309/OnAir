package com.israeliradio.app

import com.israeliradio.app.data.SongsOnAir
import com.israeliradio.app.data.TitleNames
import com.israeliradio.app.data.WordMatch
import com.israeliradio.app.data.WordMatch.ALMOST
import com.israeliradio.app.data.WordMatch.NONE
import com.israeliradio.app.data.WordMatch.PHRASE
import com.israeliradio.app.data.WordMatch.SAME
import com.israeliradio.app.data.WordMatch.WORDS
import com.israeliradio.app.ui.around
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Song on air now" and "On TV now": what counts as found, and how the services' answers are read. (Stations and links are invented.) */
class OnAirSearchTest {
    private fun o(s: String) = Json.parseToJsonElement(s) as JsonObject

    @Test fun words() {
        assertEquals(SAME, WordMatch.score("love me do", "Love Me Do!")); assertEquals(PHRASE, WordMatch.score("beatles", "The Beatles Love Me Do")); assertEquals(WORDS, WordMatch.score("beatles love", "Love Me Do The Beatles"))
        assertEquals(ALMOST, WordMatch.score("brtiney spears", "Britney Spears")); assertEquals(ALMOST, WordMatch.score("nirvanna", "Nirvana")); assertEquals(ALMOST, WordMatch.score("beetles", "The Beatles"))
        assertEquals(PHRASE, WordMatch.score("beyonce", "Beyoncé Halo")); assertEquals(ALMOST, WordMatch.score("volcano", "Volcanoes of the World", typos = false)); assertEquals(SAME, WordMatch.score("מיניונים", "מיניונים"))
        for ((q, t) in listOf("nirvana" to "Savanna", "queen" to "Green Day", "cher" to "Cheap Trick", "abba" to "Black Sabbath", "muse" to "Museum Night".drop(8), "beatles" to "Battles", "u2" to "B2", "love me do" to "Love Me Tender", "volcano" to "The volleyball final")) assertEquals("$q in $t", NONE, WordMatch.score(q, t))
        assertEquals(NONE, WordMatch.score("brtiney", "Britney", typos = false)); assertEquals(listOf("planet", "earth"), WordMatch.words("The Planet Earth")); assertEquals(1, WordMatch.distance("brtiney", "britney"))
    }

    @Test fun theSongServicesAreRead() {
        fun row(id: String, name: String, artist: String, title: String, at: String, sim: Double, br: Int = 128) = """{"station":{"id":"$id","name":"$name","country":"us","codec":"MP3","bitrate":$br,"is_hls":false,"stream_url":"https://radio.example.org/$id","homepage":"https://example.org","recordability":"x","new":[1]},"raw_title":"x","artist":"$artist","title":"$title","classification":"song","match_grade":"high","confidence":"high","started_at":"$at","similarity":$sim}"""
        val a = o("""{"data":[${row("1", "Pier FM", "The Beatles", "Love Me Do", "2026-12-29T10:00:00.120Z", 1.0)},${row("2", "Hill Radio", "The Beatles", "Help!", "2026-12-29T10:03:00Z", 1.0)},${row("3", "Far FM", "Somebody", "Else", "2026-12-29T10:04:00Z", .2)},${row("4", "Loose FM", "Beatless", "Night", "2026-12-29T10:04:00Z", .7)},{"station":{}},7],"truncated":false,"query":{}}""")
        val h = SongsOnAir.sort(SongsOnAir.readTuneping("beatles", a)); assertEquals(listOf("rb:2", "rb:1", "rb:4"), h.map { it.station.id })
        assertEquals("US", h[0].station.countryCode); assertEquals(1798538580000L, h[0].since); assertEquals(listOf("https://radio.example.org/2"), h[0].station.streams)
        val v = SongsOnAir.readViboplr("queen", o("""{"seen_within_s":300,"stations":[{"stationuuid":"9","name":"Bay FM","monitored":true,"now":{"raw":"Queen - Radio Ga Ga","artist":"Queen","title":"Radio Ga Ga","is_song":true,"since":"2026-12-29T10:00:00Z","checked_at":"x"}},{"stationuuid":"8"}]}""")); assertEquals("rb:9", v.single().station.id); assertEquals("Radio Ga Ga", v.single().title)
        // One station twice, and one station under two entries of the directory: shown once.
        assertEquals(1, SongsOnAir.sort(h.take(1) + h.take(1).map { it.copy(station = it.station.copy(id = "rb:7")) } + h.take(1)).size)
    }

    @Test fun otherLanguages() {
        val ids = TitleNames.ids(o("""{"search":[{"id":"Q1","label":"Minions","match":{"text":"Minions"}},{"id":"Q2","label":"Minions soundtrack"},{"id":"Q3","label":"Les Minions","match":{"text":"minions"}}]}"""), WordMatch.norm("Minions")); assertEquals(listOf("Q1", "Q3"), ids)
        val n = TitleNames.names(o("""{"entities":{"Q1":{"labels":{"en":{"value":"Minions"},"he":{"value":"מיניונים"},"es":{"value":"Los Minions"},"de":{"value":"minions"}}},"Q3":{"missing":""}}}"""), "minions"); assertEquals(listOf("מיניונים", "Los Minions"), n)
    }

    @Test fun whyADescriptionWasFound() {
        val t = "Tonight we travel to an island in the far north, where a sleeping volcano wakes up after three hundred years and the people of a small village have to decide whether to stay or to leave their homes."
        val x = around(t, "volcano")!!; assertTrue(x, x.startsWith("…") && x.endsWith("…") && "volcano" in x && x.length < 160); assertFalse("  " in x); assertEquals(null, around(t, "penguin")); assertEquals("A volcano.", around("A volcano.", "volcano"))
    }
}
