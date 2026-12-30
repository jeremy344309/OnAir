package com.israeliradio.app

import com.israeliradio.app.tv.ChannelLists
import com.israeliradio.app.tv.ChannelMemory
import com.israeliradio.app.tv.LinkRound
import com.israeliradio.app.tv.ListLock
import com.israeliradio.app.tv.Tried
import com.israeliradio.app.tv.TvProgram
import com.israeliradio.app.tv.XmltvReader
import com.israeliradio.app.ui.firstSentence
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Build2110NextTest {
    // ---- locked lists

    @Test fun aLockedListOpensOnlyWithItsPassword() {
        val list = "#EXTM3U\n" + (1..3000).joinToString("\n") { "#EXTINF:-1,ערוץ Harbor $it\nhttps://tv.example.org/$it.m3u8" }; val key = ListLock.keyOf("made-up-harbor-words-314")
        val a = ListLock.lock(list, key); val b = ListLock.lock(list, key); assertTrue(ListLock.isLocked(a)); assertFalse(ListLock.isLocked(list)); assertTrue(ListLock.isLocked("\uFEFF" + a))
        assertEquals(list, ListLock.open(a, key)); assertEquals(list, ListLock.open("\uFEFF" + a.replace("\n", "\r\n"), key))
        // Two copies of the same list have nothing in common, and nothing of the list can be read in them.
        assertNotEquals(a.lines()[2], b.lines()[2]); assertFalse("example.org" in a || "Harbor" in a || "EXTM3U" in a)
        assertTrue(runCatching { ListLock.open(a, ListLock.keyOf("made-up-harbor-words-315")) }.exceptionOrNull() is ListLock.Wrong)
        // A changed letter, and half a file, are noticed.
        val at = a.length / 2; val changed = a.substring(0, at) + (if (a[at] == 'A') 'B' else 'A') + a.substring(at + 1)
        assertTrue(runCatching { ListLock.open(changed, key) }.exceptionOrNull() is ListLock.Wrong); assertTrue(runCatching { ListLock.open(a.take(a.length / 2), key) }.exceptionOrNull() is ListLock.Wrong)
        assertTrue(runCatching { ListLock.open("#ONAIR-LOCKED:1", key) }.exceptionOrNull() is ListLock.Wrong); assertTrue(runCatching { ListLock.open("#ONAIR-LOCKED:2\nAAAA", key) }.exceptionOrNull() is ListLock.Wrong)
    }

    @Test fun thePasswordIsTheSameHoweverItWasTyped() {
        // Spaces around it, and an accent written as one letter or as two. (This key is what every device works out: it must never change.)
        assertEquals(ListLock.keyOf("caf\u00e9 made up words"), ListLock.keyOf("  cafe\u0301 made up words ")); assertNotEquals(ListLock.keyOf("Made up words 12"), ListLock.keyOf("made up words 12"))
        assertEquals("RspDINCyB6HbezoUKrdYxblUCr12CDQVkCzRTVcnxqU=", ListLock.keyOf("made up words 12")); assertEquals("JpCptLGzR/d5K8h0Qpm2mH6xqsrAVp670TsiBNK1PWw=", ListLock.keyOf("מילים שהמצאנו 12"))
        repeat(20) { val s = ListLock.suggest(); assertTrue(s, s.length >= ListLock.SHORTEST && s.count { it == '-' } == 4) }
    }

    // ---- the channel check beside watching

    @Test fun aBusyWebsiteGetsARestAndGoesOn() = runBlocking {
        // It lets three links through, then asks for a rest, and is content after it.
        val got = HashMap<String, Tried>(); var n = 0; val links = (0 until 12).map { "busy/$it" } + (0 until 6).map { "s$it/1" }
        LinkRound<String>({ it.substringBefore('/') }, { it.substringBefore('/') }, waitMs = 5, restMs = 20, control = { true }) { l -> if (l.startsWith("busy") && ++n % 4 == 0) Tried.NotNow() else Tried.Fine(720) }.run(links) { l, t -> got[l] = t }
        assertEquals(18, got.size); assertTrue(got.values.all { it is Tried.Fine })
        // One that asks to be left alone for hours is left alone today.
        got.clear(); var asked = 0; LinkRound<String>({ it.substringBefore('/') }, { it.substringBefore('/') }, waitMs = 5, restMs = 20, leaveMs = 200, control = { true }) { l -> if (l.startsWith("busy")) { asked++; Tried.NotNow(3_600_000) } else Tried.Fine(720) }.run(links) { l, t -> got[l] = t }
        assertEquals(1, asked); assertEquals(12, got.values.count { it is Tried.NotNow })
    }

    @Test fun theWebsiteYouWatchIsntAskedMeanwhile() = runBlocking {
        val got = HashMap<String, Tried>(); val order = java.util.Collections.synchronizedList(ArrayList<String>()); var watched = setOf("mine"); val links = (0 until 4).map { "mine/$it" } + (0 until 8).map { "s$it/1" }
        LinkRound<String>({ it.substringBefore('/') }, { it.substringBefore('/') }, waitMs = 5, leave = { watched }, control = { true }) { l -> assertFalse(l, l.substringBefore('/') in watched); order += l; Tried.Fine(720) }.run(links) { l, t -> got[l] = t; if (got.size == 8) watched = emptySet() }
        assertEquals(12, got.size); assertTrue(order.takeLast(4).all { it.startsWith("mine") })
        // Watched to the end: those links stay unchecked, and the check still ends.
        got.clear(); watched = setOf("mine"); LinkRound<String>({ it.substringBefore('/') }, { it.substringBefore('/') }, waitMs = 5, leaveMs = 60, leave = { watched }, control = { true }) { Tried.Fine(720) }.run(links) { l, t -> got[l] = t }
        assertEquals(12, got.size); assertEquals(4, got.values.count { it is Tried.NotNow })
    }

    @Test fun aChannelThatOpensHasItsWebsiteForItself() = runBlocking {
        // The link that is being asked is broken off at once, and has its turn again later.
        val got = HashMap<String, Tried>(); var asked = 0; var watched = emptySet<String>(); lateinit var r: LinkRound<String>
        r = LinkRound<String>({ it.substringBefore('/') }, { it.substringBefore('/') }, waitMs = 5, leave = { watched }, control = { true }) { l -> if (l.startsWith("mine")) { asked++; if (asked == 1) { watched = setOf("mine"); r.makeWay("mine"); kotlinx.coroutines.delay(60_000) } } else kotlinx.coroutines.delay(20); Tried.Fine(720) }
        val t = System.currentTimeMillis(); r.run(listOf("mine/1", "mine/2") + (0 until 20).map { "s$it/1" }) { l, x -> got[l] = x; if (got.size == 20) watched = emptySet() }
        assertTrue(System.currentTimeMillis() - t < 20_000); assertEquals(22, got.size); assertTrue(got.values.all { it is Tried.Fine }); assertEquals(3, asked)
    }

    // ---- small things

    @Test fun aBigGuideIsReadWithTheLimitsOfANewJava() {
        val limits = mapOf("jdk.xml.totalEntitySizeLimit" to "100000", "jdk.xml.maxGeneralEntitySizeLimit" to "100000", "jdk.xml.entityExpansionLimit" to "2500"); val was = limits.keys.associateWith { System.getProperty(it) }; limits.forEach { (k, v) -> System.setProperty(k, v) }
        try {
            val xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE tv SYSTEM \"xmltv.dtd\">\n<tv><channel id=\"harbor.example\"><display-name>Harbor</display-name></channel>" + (0 until 4000).joinToString("") { "<programme start=\"20261230%02d0000 +0000\" stop=\"20261230%02d3000 +0000\" channel=\"harbor.example\"><title>Show &amp; tell $it</title><desc>Made up words about it, enough of them to be long.</desc></programme>".format(it % 24, it % 24) } + "</tv>"
            val out = ArrayList<TvProgram>(); XmltvReader.read(xml.byteInputStream(), 0, Long.MAX_VALUE, wanted = { it.keys }) { out += it }; assertEquals(4000, out.size); assertEquals("Show & tell 0", out[0].title)
        } finally { was.forEach { (k, v) -> if (v == null) System.clearProperty(k) else System.setProperty(k, v) } }
    }

    @Test fun soundThatWasMovedStaysWithTheChannel() { assertEquals(250, ChannelLists.combined(ChannelMemory(), ChannelMemory(delay = 250)).delay); assertEquals(-100, ChannelLists.combined(ChannelMemory(delay = -100), ChannelMemory(delay = 250)).delay) }

    @Test fun aLongTextIsCutAfterItsFirstSentence() {
        assertEquals("Looks once a day. " .trim() to "Your favorites stay.", firstSentence("Looks once a day. Your favorites stay.")); assertEquals("One line only" to null, firstSentence("One line only")); assertEquals("One line." to null, firstSentence("One line.")); assertNull(firstSentence(null).first)
    }
}
