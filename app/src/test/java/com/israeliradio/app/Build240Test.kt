package com.israeliradio.app

import com.israeliradio.app.check.CheckReport
import com.israeliradio.app.check.CheckResult
import com.israeliradio.app.check.CheckRun
import com.israeliradio.app.check.PrivateWords
import com.israeliradio.app.check.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.4: what "Test this device" may show and say. */
class Build240Test {
    @Test fun privateWordsAreFound() {
        val p = PrivateWords(listOf("tv.example.net", "a.b"), listOf("Grandma's birthday song", "Lista", "x", "שיר"))
        for (t in listOf("https://some.where/x.m3u8", "from TV.example.net, 12 channels", "grandma's birthday song", "Playing: Grandma's Birthday Song", "lista", "rtmp://z/1", "\u2067שיר\u2069 · 24 Dec", "Lista, 13 channels")) assertTrue(t, p.has(t))
        for (t in listOf("", "Harbor TV", "Listas and more", "x", "11:30 PM", "1920 × 1080", "a.b", "שירים")) assertFalse(t, p.has(t))
    }

    @Test fun theReportSaysWhatHappened() {
        val run = CheckRun(1_700_000_000_000, "2.4.0", false, listOf(
            CheckResult("רדיו", "Radio: Harbor FM", Verdict.OK, details = "started in 900 ms"), CheckResult("לוח", "TV guide", Verdict.PROBLEM, "ריק", "The page is empty.", picture = "03_tv_guide.jpg"),
            CheckResult("ערוץ", "TV: Kite Kids", Verdict.SKIPPED, "", "A channel refused, so no others were tried."),
        ), finished = true, stopped = "יצאת", stoppedEn = "you left the app", seconds = 61)
        val t = CheckReport.text(run, "Maker Model") { it.replace("900", "###") }
        assertTrue(t, "Fine 1 · problems 1 · can't tell 0 · skipped 1" in t); assertTrue("Ended early: you left the app" in t); assertTrue("PROBLEM TV guide · The page is empty. · picture 03_tv_guide.jpg" in t); assertTrue("### ms" in t)
        assertFalse("only English in the report", t.any { it in 'א'..'ת' }); assertTrue(t.indexOf("== Problems") < t.indexOf("== Every step")); assertEquals(1, run.count(Verdict.SKIPPED))
    }

    @Test fun aTestIsNeverCountedAsListening() {
        val saved = ArrayList<com.israeliradio.app.data.Heard>(); val m = com.israeliradio.app.playback.ListeningMeter { saved += it }
        fun np(t: String) = com.israeliradio.app.playback.NowPlaying("s", song = com.israeliradio.app.songinfo.SongInfo("Someone", t))
        try {
            repeat(20) { m.tick(np("Mine"), true, null, 2f) }; com.israeliradio.app.data.Quiet.on = true
            repeat(40) { m.tick(np("Tested"), true, null, 2f) }; com.israeliradio.app.data.Quiet.on = false
            repeat(20) { m.tick(np("Mine again"), true, null, 2f) }; m.finish()
        } finally { com.israeliradio.app.data.Quiet.on = false }
        assertEquals(listOf("Mine", "Mine again"), saved.map { it.title })
    }
}
