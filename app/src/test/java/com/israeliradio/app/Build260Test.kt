package com.israeliradio.app

import com.israeliradio.app.data.MapFilter
import com.israeliradio.app.data.MapKind
import com.israeliradio.app.data.MapSort
import com.israeliradio.app.data.Station
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.TvQuality
import com.israeliradio.app.tv.TvSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.6.0: one map for radio and TV. */
class Build260Test {
    private fun st(id: String, tags: String = "", lang: String? = null, kbps: Int = 0, own: Boolean = false) = Station(id, id, streams = listOf("https://radio.example.com/$id"), tags = tags.split(',').filter { it.isNotEmpty() }, language = lang, bitrate = kbps, builtIn = own)
    private fun ch(id: String, country: String?, category: String?, vararg lang: String) = TvChannel(id = id, name = id, country = country, category = category, languages = lang.toList(), sources = listOf(TvSource("https://tv.example.com/$id.m3u8")))
    private val radio = listOf(st("a", "Pop,Hits", "english", 128), st("b", "news", "hebrew,english", 320), st("c", "Jazz", "french"), st("d", "", null, 64, own = true))
    private val tv = listOf(ch("n", "IL", "news", "he"), ch("m", "IL", "movies", "en"), ch("w", "INT", "news", "en"), ch("x", null, null))
    private fun r(f: MapFilter) = MapSort.radio(radio, f).fit.map { it.id }
    private fun t(f: MapFilter) = MapSort.tv(tv, mapOf("n" to 1080, "m" to 576), f).fit.mapValues { (_, l) -> l.map { it.id } }

    @Test fun everythingWithoutAFilter() {
        assertEquals(listOf("a", "b", "c", "d"), r(MapFilter())); assertEquals(mapOf("IL" to listOf("n", "m"), "INT" to listOf("w"), "" to listOf("x")), t(MapFilter()))
        assertTrue(r(MapFilter(show = MapFilter.Show.TV)).isEmpty()); assertTrue(t(MapFilter(show = MapFilter.Show.RADIO)).isEmpty())
    }

    @Test fun categoryLanguageAndQuality() {
        assertEquals(listOf("b"), r(MapFilter(kind = "news"))); assertEquals(setOf("IL", "INT"), t(MapFilter(kind = "news")).keys)
        assertEquals(listOf("a", "c"), r(MapFilter(kind = "music")))
        // What only one of them has leaves nothing of the other.
        assertTrue(r(MapFilter(kind = "t:movies")).isEmpty()); assertEquals(mapOf("IL" to listOf("m")), t(MapFilter(kind = "t:movies"))); assertTrue(t(MapFilter(kind = "r:jazz")).isEmpty())
        assertEquals(listOf("b", "d"), r(MapFilter(languages = setOf("he")))); assertEquals(mapOf("IL" to listOf("n")), t(MapFilter(languages = setOf("he"))))
        MapSort.radio(radio, MapFilter(sound = 128)).let { assertEquals(listOf("a", "b"), it.fit.map { s -> s.id }); assertEquals(1, it.unknown) }
        MapSort.tv(tv, mapOf("n" to 1080, "m" to 576), MapFilter(picture = TvQuality.HD)).let { assertEquals(setOf("IL"), it.fit.keys); assertEquals(2, it.unknown) }
        assertEquals(listOf("he", "en", "fr"), MapSort.languages(radio, tv, "he"))
    }

    @Test fun switchingForgetsWhatTheOtherDoesntHave() {
        assertNull(MapFilter(kind = "t:movies").showing(MapFilter.Show.RADIO).kind); assertEquals("news", MapFilter(kind = "news").showing(MapFilter.Show.RADIO).kind)
        assertEquals(MapKind.of(MapFilter.Show.BOTH).size, MapKind.of(MapFilter.Show.BOTH).map { it.id }.toSet().size)
        assertEquals(1, MapFilter(show = MapFilter.Show.RADIO, sound = 128, picture = 720).choices)
    }

    /** Every flag stands inside its country's borders, as the bundled outlines have them. */
    @Test fun flagsStandInTheirCountries() {
        val dir = java.io.File("src/main/assets/geo").let { if (it.exists()) it else java.io.File("app/src/main/assets/geo") }
        val points = MapSort.points(java.io.File(dir, "labels.json").readText()); val shapes = com.israeliradio.app.data.CountryShapes.parse(java.io.File(dir, "countries.json").readText())
        assertTrue(points.size > 230)
        for (c in listOf("IL", "US", "FR", "GB", "NO", "CA", "CL", "JP", "NZ", "ID", "HR", "RU")) { val (lon, lat) = points.getValue(c); assertEquals(c, com.israeliradio.app.data.CountryShapes.Fix.OK, shapes.place(c, lat, lon, "x").third) }
    }
}
