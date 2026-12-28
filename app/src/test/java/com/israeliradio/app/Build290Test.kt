package com.israeliradio.app

import com.israeliradio.app.data.Updates
import org.junit.Assert.assertEquals
import com.israeliradio.app.tv.SportShow
import com.israeliradio.app.tv.SportShows
import com.israeliradio.app.tv.Sports
import com.israeliradio.app.tv.TvBrowse
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.TvProgram
import org.junit.Test

class Build290Test {
    /** Each kind of device updates itself with the file made for it. */
    @Test fun theRightFileForEachDevice() {
        assertEquals("OnAir.apk", Updates.apkName(listOf("arm64-v8a", "armeabi-v7a", "armeabi")))
        assertEquals("OnAir-32bit.apk", Updates.apkName(listOf("armeabi-v7a", "armeabi")))
        assertEquals("OnAir-emulator.apk", Updates.apkName(listOf("x86_64", "arm64-v8a", "x86")))
        assertEquals("OnAir.apk", Updates.apkName(emptyList()))
    }

    /** Which sport a programme is about, and that films and talk about it aren't games. */
    @Test fun sportsOfProgrammes() {
        val sp = TvChannel("s", name = "Shore Sports", category = "sports", country = "IL"); val us = TvChannel("u", name = "Prairie Sports", category = "sports", country = "US"); val gen = TvChannel("g", name = "North One", category = "general", country = "IL")
        val wrong = ArrayList<String>()
        fun t(title: String, want: String, ch: TvChannel = sp, text: String? = null, tags: List<String> = emptyList()) { val got = Sports.read(title, text, tags)?.let { Sports.of(it, ch) }.orEmpty().sorted().joinToString(","); if (got != want) wrong += "$title: '$got', not '$want'" }
    t("ליגת האלופות: ריאל מדריד - ליברפול","soccer"); t("ליגת העל בכדורגל, מחזור 14","soccer"); t("ליגת העל בכדורסל: הפועל ירושלים - מכבי","basketball"); t("יורוליג: מכבי תל אביב - פנאתינייקוס","basketball"); t("NBA","basketball"); t("NBA: לייקרס - בוסטון","basketball")
    t("טניס: רולאן גארוס","tennis"); t("אליפות העולם בטניס שולחן","table_tennis"); t("World Table Tennis Championships","table_tennis"); t("Ping Pong World Cup","table_tennis"); t("כדורעף חופים","volleyball"); t("Volleyball Nations League","volleyball"); t("אליפות אירופה באתלטיקה","athletics"); t("Track & Field: Diamond League","athletics"); t("Track and Field Championships","athletics")
    t("WWE Raw","wrestling"); t("WWE SmackDown","wrestling"); t("היאבקות חופשית","wrestling"); t("אליפות העולם בג'ודו","fighting"); t("UFC 300","fighting"); t("MLB: Yankees at Red Sox","baseball"); t("World Series Game 3","baseball"); t("NFL Football","american_football",us); t("Football: Lions at Bears","american_football",us); t("Football: City v United","soccer"); t("College Football Live","american_football",us); t("Fútbol Americano","american_football"); t("Fútbol: Liga MX","soccer"); t("NHL Hockey","hockey"); t("Handball Champions League","handball"); t("Volleyball Champions League","volleyball"); t("UEFA Champions League","soccer"); t("Basketball Champions League","basketball")
    t("Formula 1: Monaco Grand Prix","motorsport"); t("פורמולה 1","motorsport"); t("טור דה פראנס","cycling"); t("PGA Tour Golf","golf"); t("Six Nations Rugby","rugby"); t("Alpine Skiing World Cup","winter"); t("מונדיאל 2026: תקציר","soccer"); t("Bundesliga Highlights","soccer"); t("Basketball Bundesliga","basketball"); t("Handball-Bundesliga","handball"); t("Fußball Live","soccer"); t("Tennis de table","table_tennis"); t("Tenis de mesa: final","table_tennis"); t("US Open Tennis","tennis"); t("Women's World Cup Soccer","soccer")
    t("כדורסל נשים","basketball"); t("בכדורעף","volleyball"); t("השחייה הצורנית","swimming"); t("Swimming World Aquatics","swimming"); t("Gymnastics World Championships","gymnastics"); t("Boxing: Heavyweight Title","fighting"); t("Calcio: Serie A","soccer"); t("Футбол. Обзор","soccer"); t("Хоккей. КХЛ","hockey"); t("كرة القدم: الدوري","soccer"); t("Cricket: T20","cricket"); t("Snooker Masters","table_games")
    t("Sports Center",""); t("חדשות הספורט",""); t("Magazine",""); t("Olympics Today",""); t("מכבי תל אביב - הפועל","basketball",sp,"משחק בליגת העל בכדורסל"); t("Transfer news","",sp,"Football and basketball and tennis"); 
    t("The Wrestler","",gen); t("Basketball Wives","",gen); t("Bend It Like Beckham","",gen,"A girl who loves football."); t("Boxing Day","",gen); t("Boxing Day","",sp); t("Love & Basketball","",gen,null,listOf("Movie")); t("Swimming Pool","",gen); t("The Karate Kid","",gen); t("Karate Kid Part 3","",sp); t("Tennis, Live from Wimbledon","tennis",gen); t("כדורגל: ישראל - צרפת, שידור חי","soccer",gen); t("מונדיאל 2026: ישראל - צרפת","soccer",gen); t("Premier League Football","soccer",gen); t("Soccer","soccer",gen,null,listOf("Sports","Soccer")); t("גולף","",gen); t("Open House: Golf Estate","",gen); t("League of Legends","",gen,null,listOf("Movie")); t("City vs United","soccer",gen,null,listOf("Sports event","Soccer")); t("מבט ספורט","",gen); t("Live: News","",gen); t("חדשות עם ג'ודי ניר מוזס","",sp); t("The Rookie","",gen,"Baseball film",listOf("Movie")); t("אופניים","cycling"); t("Curling: Women's Final","winter",gen); t("Hockey Night: Leafs v Habs","hockey",gen); t("Barcelona Tour","",gen); t("הקרב הגדול","",sp); t("Marathon Man","",gen); t("Movie Marathon","",gen); t("Bonanza Marathon","",sp); t("Poker Face","",gen); t("Skippy","",sp); t("Skinny Kitchen","",sp); t("Rally Report with the President","",gen)
    t("עסקי ספורט",""); t("ישראלי בליגה",""); t("גביע המדינה בכדורגל","soccer"); t("אגודות הספורט",""); t("ראלי דקאר","motorsport"); t("אליפות העולם בסקי","winter"); t("ליגת נתניה בגולף","golf"); t("הוקי קרח","hockey"); t("ליגת האלופות בכדוריד","handball"); t("ליגת האלופות בכדורעף","volleyball"); t("הליגה הלאומית בכדורסל","basketball")
        t("MLB Baseball: Athletics at Harbors", "baseball"); t("Athletics vs. Harbors", ""); t("UEFA Champions League Football", "soccer", us); t("World Series of Poker", "table_games"); t("Figure Skating Grand Prix", "winter"); t("Grand Prix of the Bay", "motorsport"); t("Serie Animada: Copa", ""); t("La vuelta al mundo", ""); t("La Vuelta: Stage 4", "cycling")
        assertEquals(emptyList<String>(), wrong)
    }

    @Test fun sportsOfChannels() {
        val wrong = ArrayList<String>()
        fun c(n: String, want: String, cat: String? = "sports", sub: String? = null, co: String? = "US") { val g = Sports.ofChannel(TvChannel("x", name = n, category = cat, sub = sub, country = co)).sorted().joinToString(","); if (g != want) wrong += "$n: '$g', not '$want'" }
        c("NBA TV","basketball"); c("MLB Network","baseball"); c("NFL Network","american_football"); c("Tennis Channel","tennis"); c("Golf Channel","golf"); c("Shore Sports Plus",""); c("Goal Line","soccer",sub="Soccer"); c("Real Madrid TV","soccer"); c("FIFA+","soccer"); c("TNA Wrestling","wrestling"); c("Hits","", "music", "Football"); c("Court","american_football",sub="Football"); c("Court2","soccer",sub="Football",co="GB"); c("כדורגל ישראלי","soccer"); c("ESPORT3",""); c("PokerGO","table_games"); c("beIN SPORTS",""); c("World Poker Tour","table_games")
        c("Fight Network", "fighting"); c("Shore SoloCalcio", "soccer"); c("Horse TV", "horses")
        assertEquals(emptyList<String>(), wrong)
    }

    /** What is on now first, then the soonest, then the channels of which only the name says it; also on channels that aren't about sports. */
    @Test fun oneSport() {
        val a = TvChannel("a", name = "Goal Line", category = "sports", sub = "Soccer", country = "IL"); val b = TvChannel("b", name = "North One", category = "general", country = "IL"); val d = TvChannel("d", name = "Shore Sports", category = "sports", country = "US"); val e = TvChannel("e", name = "Kite Kids", category = "kids", country = "IL")
        fun p(id: String, from: Long) = TvProgram(id, from, from + 100, "x")
        val shows = SportShows(1_000, mapOf("b" to listOf(SportShow(setOf("soccer"), p("b", 950))), "d" to listOf(SportShow(setOf("tennis"), p("d", 900)), SportShow(setOf("soccer"), p("d", 1_500)))))
        val x = TvBrowse(listOf(a, d, e, b)); assertEquals(listOf("b", "d", "a"), x.list(null, "sports", "soccer", shows).map { it.id }); assertEquals(listOf("b", "a"), x.list("IL", "sports", "soccer", shows).map { it.id })
        assertEquals(listOf("soccer" to 3, "tennis" to 1), x.subs(null, "sports", shows).map { it.key to it.count }); assertEquals(2, x.list(null, "sports").size); assertEquals(null, shows.first("a", "soccer", 1_000)); assertEquals(1_500L, shows.first("d", "soccer", 1_000)?.start)
    }

    @Test fun kindsOfProgrammesAreRead() {
        val xml = "<tv><channel id=\"a\"><display-name>A</display-name></channel><programme channel=\"a\" start=\"20260101000000 +0000\" stop=\"20260101010000 +0000\"><title>City v Harbor</title><category>Sports event</category><category>Soccer</category></programme></tv>"
        val out = ArrayList<TvProgram>(); com.israeliradio.app.tv.XmltvReader.read(xml.byteInputStream(), 0, Long.MAX_VALUE, wanted = { it.keys }) { out += it }
        assertEquals(listOf("Sports event", "Soccer"), out[0].tags); assertEquals("!soccer", Sports.read(out[0].title, null, out[0].tags))
    }
}
