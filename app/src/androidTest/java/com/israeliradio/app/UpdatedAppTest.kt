package com.israeliradio.app

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.israeliradio.app.data.Quality
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** After 2.1.0 with made-up data (tools/update-check) was updated to this version: everything is still there. */
@RunWith(AndroidJUnit4::class)
class UpdatedAppTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val s = Screen(ctx, "upd")

    @Test fun kept() = runBlocking {
        val c = ctx.container; val sc = ActivityScenario.launch(MainActivity::class.java); c.tvChannels.awaitLoaded(); c.positions.awaitLoaded(); delay(5_000); s.shot("01_after_update")
        val all = c.tvChannels.all.value; val p = c.tvChannels.prefs.value
        s.must(all.size == 5, "all channels kept (${all.size})"); s.must(p.favorites.map { c.tvChannels.find(it)?.name } == listOf("Kite Kids", "Metro Desk"), "favorite channels: ${p.favorites.map { c.tvChannels.find(it)?.name }}")
        s.must(p.hidden.map { c.tvChannels.find(it)?.name } == listOf("Old Hall"), "hidden channel stays hidden"); s.must(c.tvChannels.find(p.last)?.name == "Harbor TV", "last channel")
        s.must(all.first { it.name == "Kite Kids" }.let { it.country == "IL" && it.category == "kids" }, "old lists got their countries and categories"); s.must(all.first { it.name == "Old Hall" }.let { it.country == null || it.category == null }, "a group it can't read stays as it is: ${all.first { it.name == "Old Hall" }}")
        s.must(c.positions.of("local:content://made.up/1")?.positionMs == 61_000L, "position in a file kept"); s.must(!File(ctx.filesDir, "podcasts.json").exists() && c.positions.of("podcast:x:y") == null, "nothing left of podcasts")
        s.must(c.user.quality.value == Quality.DATA_SAVER, "sound quality choice kept"); s.must(c.user.state.value.myStreams.any { it.name == "My Own Stream" }, "own station kept")
        s.tap("TV"); delay(2_500); s.shot("02_tv"); s.seen("Favorites"); s.seen("Israel"); s.tap("My media"); delay(1_000); s.shot("03_media"); sc.close()
        s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty())
    }
}
