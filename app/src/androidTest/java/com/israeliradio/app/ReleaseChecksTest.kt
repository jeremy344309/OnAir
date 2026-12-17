package com.israeliradio.app

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.israeliradio.app.playback.MediaIds
import com.israeliradio.app.playback.PlaybackService
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Checks with hard pass/fail results (the device check's other test only reports): playback
 * through a Media3 browser as the car uses it, closing after a pause and starting again, the
 * update signature check, and a backup round trip.
 */
@RunWith(AndroidJUnit4::class)
class ReleaseChecksTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val c get() = ctx.container
    private val main = InstrumentationRegistry.getInstrumentation()

    private fun browser(): MediaBrowser =
        MediaBrowser.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))).buildAsync().get(20, TimeUnit.SECONDS)

    private fun <T> onMain(block: () -> T): T {
        var r: Result<T>? = null
        main.runOnMainSync { r = runCatching(block) }
        return r!!.getOrThrow()
    }

    private fun waitFor(ms: Long, check: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (check()) return true; Thread.sleep(250) }
        return check()
    }

    @Test
    fun browseAndPlayLikeTheCar() {
        val b = browser()
        try {
            val root = onMain { b.getLibraryRoot(null) }.get(20, TimeUnit.SECONDS)
            assertEquals(MediaIds.ROOT, root.value!!.mediaId)
            val tabs = onMain { b.getChildren(MediaIds.ROOT, 0, 20, null) }.get(20, TimeUnit.SECONDS).value!!
            assertTrue("root tabs", tabs.isNotEmpty())
            val favs = onMain { b.getChildren(MediaIds.FAVORITES, 0, 50, null) }.get(30, TimeUnit.SECONDS).value!!
            assertTrue("favorites", favs.isNotEmpty())
            onMain { b.setMediaItem(MediaItem.Builder().setMediaId(favs.first().mediaId).build()); b.prepare(); b.play() }
            assertTrue("plays within 40 s", waitFor(40_000) { onMain { b.isPlaying } })
            onMain { b.pause() }
        } finally {
            onMain { b.release() }
        }
    }

    @Test
    fun closesAfterPauseAndStartsAgain() {
        c.idleStopTestMs = 4_000
        try {
            var b = browser()
            val favs = onMain { b.getChildren(MediaIds.FAVORITES, 0, 50, null) }.get(30, TimeUnit.SECONDS).value!!
            onMain { b.setMediaItem(MediaItem.Builder().setMediaId(favs.first().mediaId).build()); b.prepare(); b.play() }
            assertTrue("plays", waitFor(40_000) { onMain { b.isPlaying } })
            onMain { b.pause() }
            // With nobody connected, the paused player closes after the set time.
            onMain { b.release() }
            assertTrue("player closed", waitFor(20_000) { !PlaybackService.alive })
            // Pressing play again starts a new player.
            b = browser()
            onMain { b.setMediaItem(MediaItem.Builder().setMediaId(favs.first().mediaId).build()); b.prepare(); b.play() }
            assertTrue("plays again", waitFor(40_000) { onMain { b.isPlaying } })
            onMain { b.stop(); b.release() }
        } finally {
            c.idleStopTestMs = null
        }
    }

    @Test
    fun updateSignatureCheckSeesTheSameKey() {
        val mine = c.updates.signersOfInstalled()
        val file = c.updates.signersOfFile(File(ctx.applicationInfo.sourceDir))
        assertTrue("installed app's certificate", mine.isNotEmpty())
        assertEquals(mine, file)
    }

    @Test
    fun backupRoundTrip() = runBlocking {
        val before = c.backup.text()
        val contents = c.backup.contentsOf(before)
        c.backup.restore(contents)
        val after = c.backup.text()
        fun settings(t: String) = org.json.JSONObject(t).getJSONArray("settings").toString()
        assertEquals(settings(before), settings(after))
        assertFalse(File(ctx.filesDir, "restore_journal.json").exists())
    }
}
