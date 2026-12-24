package com.israeliradio.app.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator

/**
 * Generous buffer: starts fast (2.5 s of sound) but keeps up to 90 s in reserve to ride out a weak
 * signal. A stream that tends to run dry ([slow]) starts with 8 s in hand.
 */
@OptIn(UnstableApi::class)
class RadioLoadControl(private val slow: () -> Boolean) : DefaultLoadControl(
    DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    30_000, 30_000, 90_000, 90_000, 2_500, 2_500, 6_000, 6_000,
    C.LENGTH_UNSET, true, true, 0, false,
) {
    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        if (!super.shouldStartPlayback(parameters)) return false
        if (!slow()) return true
        var need = SLOW_START_US
        // Never more than half the distance from live, or it could wait for what isn't there yet.
        if (parameters.targetLiveOffsetUs != C.TIME_UNSET) need = minOf(need, parameters.targetLiveOffsetUs / 2)
        return parameters.bufferedDurationUs >= need
    }

    private companion object { const val SLOW_START_US = 8_000_000L }
}
