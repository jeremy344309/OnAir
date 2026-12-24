package com.israeliradio.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Put into a copy of version 2.1.0 by the emulator check: fills it with made-up data, then the new version is installed over it (UpdatedAppTest looks at the result). */
@RunWith(AndroidJUnit4::class)
class SeedOldVersion {
    @Test fun seed() = runBlocking {
        val c = ApplicationProvider.getApplicationContext<Context>().container
        c.tvChannels.awaitLoaded()
        fun e(name: String, no: Int, group: String, link: String, id: String = "") = "#EXTINF:-1 tvg-id=\"$id\" tvg-chno=\"$no\" group-title=\"$group\",$name\nhttps://tv.example.com/$link\n"
        c.tvChannels.add("#EXTM3U\n" + e("North One", 11, "Israel - General", "1.m3u8", "north.one") + e("Harbor TV", 12, "Israel - General", "2.m3u8") + e("Kite Kids", 21, "Israel - Kids", "3.m3u8") + e("Metro Desk", 30, "United States - News", "4.m3u8") + e("Old Hall", 31, "Hall Shows", "5.m3u8"), "Seed", null)
        val ch = c.tvChannels.channels.value; fun id(n: String) = ch.first { it.name == n }.id
        c.tvChannels.toggleFavorite(id("Kite Kids")); c.tvChannels.toggleFavorite(id("Metro Desk")); c.tvChannels.setHidden(id("Old Hall"), true); c.tvChannels.watched(id("Harbor TV"))
        c.podcasts.awaitLoaded(); c.podcasts.saveProgress("local:content://made.up/1", 61_000, 600_000); c.podcasts.saveProgress("podcast:x:y", 5_000, 600_000)
        c.user.setQuality(com.israeliradio.app.data.Quality.DATA_SAVER); c.user.addMyStreams(listOf(com.israeliradio.app.data.Station("custom:seed", "My Own Stream", streams = listOf("https://radio.example.com/a.mp3"))))
        delay(3_000); assertEquals(2, c.tvChannels.prefs.value.favorites.size)
    }
}
