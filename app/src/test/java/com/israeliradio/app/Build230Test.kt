package com.israeliradio.app

import androidx.compose.ui.unit.dp
import com.israeliradio.app.data.DEFAULT_HOME_ORDER
import com.israeliradio.app.data.HOME_ORDER_UNTIL_2_2
import com.israeliradio.app.data.HomeSection
import com.israeliradio.app.data.homeOrderFrom
import com.israeliradio.app.songinfo.PersonInfo
import com.israeliradio.app.songinfo.SongPerson
import com.israeliradio.app.ui.CreditRow
import com.israeliradio.app.ui.PlayerLayout
import com.israeliradio.app.ui.PlayerRoom
import com.israeliradio.app.ui.fillPlaces
import com.israeliradio.app.ui.keepFound
import com.israeliradio.app.ui.layoutFor
import com.israeliradio.app.ui.linesBeside
import com.israeliradio.app.ui.placesFor
import com.israeliradio.app.ui.roleText
import com.israeliradio.app.ui.rowSizes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.3: who gets a place in the player's pictures, and how large they are. People here are invented. */
class Build230Test {
    private fun p(name: String, sings: Boolean = false, words: Boolean = false, music: Boolean = false, wrote: Boolean = false, host: Boolean = false, photo: Boolean = true) =
        SongPerson(name, sings, words, music, wrote, if (photo) PersonInfo(query = name, found = true, imageUrl = "https://p.example/$name.jpg") else null, host)
    private fun names(l: List<SongPerson>) = l.map { it.name }

    @Test fun whoGetsAPlace() {
        val noa = p("Noa", sings = true, words = true); val dan = p("Dan", music = true); val lior = p("Lior", words = true); val tom = p("Tom", wrote = true); val yael = p("Yael", host = true); val mia = p("Mia", sings = true); val ada = p("Ada", sings = true)
        assertEquals(listOf("Noa", "Lior", "Dan", "Yael"), names(placesFor(listOf(noa, lior, dan, tom), listOf(yael), 4)))
        // Two singers at most, while others have done something too; the host is always last.
        assertEquals(listOf("Noa", "Mia", "Dan", "Yael"), names(placesFor(listOf(noa, mia, ada, dan), listOf(yael), 4))); assertEquals(listOf("Noa", "Lior", "Yael"), names(placesFor(listOf(noa, lior, dan), listOf(yael), 3)))
        assertEquals(listOf("Noa", "Lior", "Dan", "Tom"), names(placesFor(listOf(noa, lior, dan, tom), emptyList(), 4))); assertTrue(placesFor(listOf(noa), listOf(yael), 0).isEmpty())
        // Without a photo there is no place; one place goes to whoever sings, without anyone singing to the host.
        assertEquals(listOf("Dan"), names(placesFor(listOf(p("Noa", sings = true, photo = false), dan), emptyList(), 4))); assertEquals(listOf("Noa"), names(placesFor(listOf(noa, dan), listOf(yael), 1))); assertEquals(listOf("Yael"), names(placesFor(emptyList(), listOf(yael), 1)))
        // The host who also sings is there once.
        assertEquals(listOf("Yael", "Dan"), names(placesFor(listOf(p("Yael", sings = true), dan), listOf(yael), 4))); assertEquals(listOf("Yael", "Omer"), names(placesFor(emptyList(), listOf(p("Omer", host = true), yael), 4)).sorted().reversed())
    }

    @Test fun laterFindsFillEmptyPlaces() {
        val noa = p("Noa", sings = true); val dan = p("Dan", music = true); val yael = p("Yael", host = true)
        assertEquals(listOf("Noa", "Dan", "Yael"), names(fillPlaces(listOf(noa, yael), listOf(noa, dan, yael), 4))); assertEquals(listOf("Noa", "Yael"), names(fillPlaces(listOf(noa, yael), listOf(dan, yael), 2)))
        // What was found stays, whatever a later answer leaves out.
        assertEquals("https://p.example/Noa.jpg", keepFound(listOf(noa), listOf(p("Noa", sings = true, photo = false)))[0].info!!.imageUrl); assertNull(keepFound(emptyList(), listOf(p("Noa", photo = false)))[0].info)
    }

    @Test fun nobodyIsNamedTwice() {
        val noa = p("Noa", sings = true, words = true); val tom = p("Tom", words = true, photo = false); val dan = p("Dan", music = true)
        val rows = listOf(CreditRow("Artist", listOf(noa)), CreditRow("Lyrics", listOf(noa, tom)), CreditRow("Music", listOf(dan)), CreditRow("Album", emptyList(), "Small Harbor", true))
        val l = linesBeside(rows, listOf(noa), false); assertEquals(listOf("Other writers", "Music", "Album"), l.map { it.label }); assertEquals(listOf("Tom"), names(l[0].people))
        assertEquals(listOf("Lyrics", "Music", "Album"), linesBeside(rows, emptyList(), false).map { it.label }); assertEquals("כותבים נוספים", linesBeside(rows, listOf(noa), true)[0].label)
    }

    @Test fun rolesInAFewWords() {
        assertEquals("Artist, words", roleText(p("a", sings = true, words = true), false)); assertEquals("Artist and writer", roleText(p("a", sings = true, words = true, music = true), false)); assertEquals("Words, music", roleText(p("a", words = true, music = true), false))
        assertEquals("Writer", roleText(p("a", wrote = true), false)); assertEquals("בשידור עכשיו", roleText(p("a", host = true), true)); assertEquals("לחן", roleText(p("a", music = true), true))
    }

    @Test fun sizesFitThePhone() {
        fun room(w: Int, h: Int, t: Float = 1f, v: com.israeliradio.app.ui.VisualizerStyle = com.israeliradio.app.ui.VisualizerStyle.BARS) = PlayerRoom(w.dp, h.dp, t, v, false)
        assertEquals(PlayerLayout.ROW, layoutFor(PlayerLayout.AROUND, room(360, 600), 4)); assertEquals(PlayerLayout.AROUND, layoutFor(PlayerLayout.AROUND, room(390, 680), 4)); assertEquals(PlayerLayout.LIST, layoutFor(PlayerLayout.ROW, room(390, 680, 1.3f), 4)); assertEquals(PlayerLayout.ROW, layoutFor(PlayerLayout.ROW, room(390, 680, 1.3f), 2))
        for (w in listOf(360, 390, 412)) for (h in listOf(420, 560, 680, 760)) for (n in 0..4) { val z = rowSizes(room(w, h), n, false); assertTrue("$w×$h: ${z.cover}", z.cover >= 116.dp && z.cover <= (w - 64).dp); assertTrue(z.photo * minOf(n, 4) <= w.dp || n <= 2) }
        // The cover has one size for two people and for four: nothing jumps from song to song.
        assertEquals(rowSizes(room(390, 700), 2, false).cover, rowSizes(room(390, 700), 4, false).cover)
    }

    @Test fun homeKeepsItsOrder() {
        assertEquals(HomeSection.entries.size - 1, DEFAULT_HOME_ORDER.size); assertEquals(DEFAULT_HOME_ORDER.toSet(), HOME_ORDER_UNTIL_2_2.toSet()); assertEquals(HOME_ORDER_UNTIL_2_2, homeOrderFrom(HOME_ORDER_UNTIL_2_2.joinToString(",") { it.name })); assertEquals(DEFAULT_HOME_ORDER, homeOrderFrom(null))
        assertTrue(DEFAULT_HOME_ORDER.indexOf(HomeSection.FAVORITES) < DEFAULT_HOME_ORDER.indexOf(HomeSection.ON_TV))
    }

    @Test fun anOlderOrderIsCompletedAsItWas() {
        // An order saved before the TV row was there: that row belongs where it was until 2.2, not where new installations have it.
        val old = HOME_ORDER_UNTIL_2_2.filter { it != HomeSection.ON_TV }.joinToString(",") { it.name }
        assertEquals(HOME_ORDER_UNTIL_2_2, homeOrderFrom(old, HOME_ORDER_UNTIL_2_2))
    }

    @Test fun aHostWithoutPictureIsStillNamed() {
        val a = p("Yael Stern", host = true); val b = p("Tamar Gil", photo = false, host = true); val singer = p("Noa Arbel", sings = true)
        assertEquals(listOf(b), com.israeliradio.app.ui.hostsWithout(listOf(a, b), listOf(singer, a)))
        assertEquals(emptyList<SongPerson>(), com.israeliradio.app.ui.hostsWithout(listOf(a, b), listOf(singer))); assertEquals(emptyList<SongPerson>(), com.israeliradio.app.ui.hostsWithout(listOf(a), listOf(singer, a)))
    }
}
