package com.israeliradio.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Put into a copy of version 2.2.0 by the emulator check: fills it with made-up data (three lists that overlap), then the new version is installed over it (UpdatedAppTest looks at the result). */
@RunWith(AndroidJUnit4::class)
class SeedOldVersion {
    @Test fun seed() = runBlocking {
        val c = ApplicationProvider.getApplicationContext<Context>().container; val tv = c.tvChannels
        tv.awaitLoaded(); ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("seed", Context.MODE_PRIVATE).edit().putString("from", BuildConfig.VERSION_NAME).commit()
        fun e(name: String, no: Int?, group: String, link: String, id: String = "") = "#EXTINF:-1 tvg-id=\"$id\"${no?.let { " tvg-chno=\"$it\"" } ?: ""} group-title=\"$group\",$name\nhttps://tv.example.com/$link\n"
        // Added beside each other, as someone does who doesn't notice the offer to update.
        suspend fun add(name: String, vararg l: String) { tv.apply(tv.preview("#EXTM3U\n" + l.joinToString(""), name, null), update = false); delay(400) }
        add("First", e("North One", 11, "Israel - General", "1.m3u8", "north.one"), e("Harbor TV", 12, "Israel - General", "2.m3u8"), e("Kite Kids", 21, "Israel - Kids", "3.m3u8"), e("Metro Desk", 30, "United States - News", "4.m3u8"), e("Old Hall", 31, "Hall Shows", "5.m3u8"))
        add("Second", e("Harbor TV", 12, "Israel - General", "2b.m3u8"), e("Moss Radio Vision", null, "Israel - Music", "6.m3u8"))
        add("Third", e("North One", 11, "Israel - General", "1.m3u8", "north.one"), e("Harbor TV", 14, "Israel - General", "2c.m3u8"), e("Kite Kids", 21, "Israel - Kids", "3c.m3u8"), e("Metro Desk", 30, "United States - News", "4c.m3u8"), e("Old Hall", 31, "Hall Shows", "5c.m3u8"), e("Morning Tide", 40, "Israel - News", "7.m3u8"))
        fun id(list: Int, n: String) = tv.lists.value[list].channels.first { it.name == n }.id
        // Favorites under different copies, one of them twice; one channel hidden in both its lists, another only where it was one too many.
        tv.toggleFavorite(id(2, "Kite Kids")); delay(300); tv.toggleFavorite(id(0, "Metro Desk")); delay(300); tv.toggleFavorite(id(1, "Harbor TV")); delay(300); tv.toggleFavorite(id(2, "Harbor TV"))
        tv.setHidden(id(0, "Old Hall"), true); tv.setHidden(id(2, "Old Hall"), true); tv.setHidden(id(2, "North One"), true); tv.watched(id(1, "Harbor TV"))
        c.user.setQuality(com.israeliradio.app.data.Quality.DATA_SAVER); c.user.addMyStreams(listOf(com.israeliradio.app.data.Station("custom:seed", "My Own Stream", streams = listOf("https://radio.example.com/a.mp3"))))
        c.positions.awaitLoaded(); c.positions.save("local:content://made.up/1", 61_000, 600_000)
        Diag.log("song", "an old line about OLDPRIVATENAME"); Diag.flush()
        delay(3_000); assertEquals(3, tv.lists.value.size); assertEquals(4, tv.prefs.value.favorites.size)
    }
}
