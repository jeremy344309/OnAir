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

/** After 2.2.0 with made-up data (tools/update-check) was updated to this version: everything is still there. */
@RunWith(AndroidJUnit4::class)
class UpdatedAppTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val s = Screen(ctx, "upd")

    @Test fun kept() = runBlocking {
        val c = ctx.container; s.noUpdates(ctx); val sc = ActivityScenario.launch(MainActivity::class.java); c.tvChannels.awaitLoaded(); c.positions.awaitLoaded(); delay(5_000); s.shot("01_after_update")
        val all = c.tvChannels.all.value; val p = c.tvChannels.prefs.value; fun name(id: String?) = c.tvChannels.find(id)?.name
        s.must(c.tvChannels.lists.value.size == 3, "the three lists are untouched"); s.must(all.map { it.name } == listOf("North One", "Harbor TV", "Kite Kids", "Metro Desk", "Old Hall", "Moss Radio Vision", "Morning Tide"), "each channel once: ${all.map { it.name }}")
        // (2.3 already shows each channel once: there the second press on "the same" channel took it out again, and hiding one hides it.)
        val from23 = ctx.getSharedPreferences("seed", Context.MODE_PRIVATE).getString("from", "").orEmpty().let { !it.startsWith("2.2.") && !it.startsWith("2.1.") }; s.log("from ${ctx.getSharedPreferences("seed", Context.MODE_PRIVATE).getString("from", "")}")
        if (from23) {
            s.must(p.favorites.map(::name) == listOf("Kite Kids", "Metro Desk"), "favorites as they were: ${p.favorites.map(::name)}"); s.must(p.hidden.mapTo(HashSet(), ::name) == setOf("North One", "Old Hall"), "hidden as they were: ${p.hidden.map(::name)}"); s.must(c.positions.of("local:content://made.up/1")?.positionMs == 61_000L, "position in a file kept")
            s.must(c.user.quality.value == Quality.DATA_SAVER, "sound quality choice kept"); s.must(c.user.state.value.myStreams.any { it.name == "My Own Stream" }, "own station kept"); s.tap("TV"); delay(2_500); s.shot("02_tv"); s.reach("Israel"); sc.close()
            s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty()); return@runBlocking
        }
        s.must(p.favorites.map(::name) == listOf("Kite Kids", "Metro Desk", "Harbor TV"), "favorites, each once: ${p.favorites.map(::name)}"); s.must(p.hidden.map(::name) == listOf("Old Hall"), "hidden in every list stays hidden, hidden in one doesn't hide it: ${p.hidden.map(::name)}"); s.must(name(p.last) == "Harbor TV", "last channel")
        s.must(all.first { it.name == "Harbor TV" }.let { it.number == 14 && it.sources.size == 3 }, "the newest list's number, every list's link"); s.must("OLDPRIVATENAME" !in Diag.stored(), "old log lines are gone"); s.must(c.positions.of("local:content://made.up/1")?.positionMs == 61_000L, "position in a file kept")
        c.tvChannels.toggleFavorite(p.favorites[2]); delay(600); s.must(c.tvChannels.prefs.value.favorites.size == 2, "a favorite stored twice goes off with one press"); c.tvChannels.toggleFavorite(p.favorites[2]); delay(600)
        s.must(c.user.quality.value == Quality.DATA_SAVER, "sound quality choice kept"); s.must(c.user.state.value.myStreams.any { it.name == "My Own Stream" }, "own station kept")
        s.tap("TV"); delay(2_500); s.shot("02_tv"); s.seen("Favorites"); s.reach("Israel"); s.tap("My media"); delay(1_000); s.shot("03_media"); sc.close()
        s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty())
    }
}
