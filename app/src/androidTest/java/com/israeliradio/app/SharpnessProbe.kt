package com.israeliradio.app

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Test
import org.junit.runner.RunWith

/** Measures how long a channel takes to become sharp. */
@RunWith(AndroidJUnit4::class)
class SharpnessProbe {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val s = Screen(ctx, "probe")
    private val c get() = ctx.container

    @OptIn(UnstableApi::class)
    @Test fun probe() = runBlocking {
        val server = TestTv(); s.noUpdates(ctx)
        ctx.getSharedPreferences("tv_speed", 0).edit().clear().putLong("2", 900_000).putLong("7", 900_000).putLong("5", 900_000).putLong("9", 900_000).commit()
        val scenario = ActivityScenario.launch(MainActivity::class.java); delay(3_000)
        try {
            withContext(Dispatchers.IO) { c.tvChannels.add(server.list(), "Probe", null) }; delay(2_000)
            val ch = c.tvChannels.channels.value.first { it.name.startsWith("Harbor TV") }; val t0 = System.currentTimeMillis(); fun at() = "%5.1f".format((System.currentTimeMillis() - t0) / 1000.0)
            withContext(Dispatchers.Main) {
                c.tv.play(ch); val p = c.tv.player.value!!; val e = generateSequence<Any>(p) { x -> x.javaClass.methods.firstOrNull { it.name == "getWrappedPlayer" }?.invoke(x) }.last() as ExoPlayer
                e.addAnalyticsListener(object : AnalyticsListener {
                    override fun onLoadCompleted(t: AnalyticsListener.EventTime, l: LoadEventInfo, m: MediaLoadData) = s.log("${at()} loaded type=${m.dataType} track=${m.trackType} h=${m.trackFormat?.height} ${m.mediaStartTimeMs}..${m.mediaEndTimeMs} ${l.bytesLoaded} B in ${l.loadDurationMs} ms")
                    override fun onUpstreamDiscarded(t: AnalyticsListener.EventTime, m: MediaLoadData) = s.log("${at()} DISCARDED ${m.trackType} ${m.mediaStartTimeMs}..${m.mediaEndTimeMs}")
                    override fun onDownstreamFormatChanged(t: AnalyticsListener.EventTime, m: MediaLoadData) = s.log("${at()} now plays ${m.trackFormat?.height} (${m.trackSelectionReason})")
                    override fun onBandwidthEstimate(t: AnalyticsListener.EventTime, ms: Int, bytes: Long, est: Long) = s.log("${at()} speed ${est / 1000} kbps ($bytes B in $ms ms)")
                    override fun onVideoInputFormatChanged(t: AnalyticsListener.EventTime, f: Format, r: DecoderReuseEvaluation?) = s.log("${at()} decoder ${f.height}")
                })
            }
            repeat(28) { delay(2_500); withContext(Dispatchers.Main) { val p: Player = c.tv.player.value!!; s.log("${at()} position ${p.currentPosition} stored ${p.totalBufferedDuration} ms, live ${p.isCurrentMediaItemLive}, ${p.videoSize.height}p, says ${c.tv.state.value.videoHeight}p, loading ${p.isLoading}") } }
        } finally { scenario.close(); server.close() }
        s.log("== done, 0 problems")
    }
}
