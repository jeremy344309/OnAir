package com.israeliradio.app

import com.israeliradio.app.data.News
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 2.11: what changed in each version. */
class Build2110NewsTest {
    private fun file(l: String) = File("src/main/assets/news/$l.txt").readText()

    @Test fun bothLanguagesSayTheSame() {
        val en = News.parse(file("en")); val he = News.parse(file("he"))
        assertEquals(en.map { it.name to it.date }, he.map { it.name to it.date }); assertEquals(en.map { it.points.size }, he.map { it.points.size })
        assertTrue(en.size >= 10 && en.all { it.points.isNotEmpty() && it.date.length == 10 })
        for (i in 1 until en.size) assertTrue("the newest first: ${en[i].name}", News.compare(en[i - 1].name, en[i].name) > 0)
    }

    @Test fun onlyWhatIsNewHere() {
        val all = News.parse("intro\n# 2.12.0 2027-01-02\n- a\n- b\n# 2.11.0 2026-12-31\n- c\n# 2.10.0\n- d"); assertEquals("", all[2].date)
        assertEquals(listOf("2.12.0", "2.11.0"), News.since(all, "2.10.0").map { it.name }); assertTrue(News.since(all, "2.12.0").isEmpty())
        assertTrue(News.compare("2.10.0", "2.9.0") > 0); assertEquals(0, News.compare("v2.11", "2.11.0"))
    }

    @Test fun thePageOfAReleaseIsEnough() {
        val t = News.fromPage("2.12.0", "OnAir 2.12.0\n\nTV\n- One\n* no\n- Two\nversionCode: 122"); assertEquals(listOf("One", "Two"), News.inLanguage(t, false).single().points)
        // (Without the Hebrew file the English one is better than nothing.)
        assertEquals(listOf("One", "Two"), News.inLanguage(t, true).single().points)
    }
}
