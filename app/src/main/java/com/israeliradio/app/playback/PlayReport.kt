package com.israeliradio.app.playback

import com.israeliradio.app.Diag

/**
 * One line in the diagnostic log about how a station plays: after 10 steady seconds, every 10
 * minutes, and when it is left. Your own files: their format only, never a name.
 */
class PlayReport(private val log: (String, String) -> Unit = Diag::log) {
    private var id: String? = null; private var last: StreamInfo? = null; private var name = ""
    private var since = 0L; private var nextAt = 0L; private var played = 0L; private var lastTick = 0L

    /** Called every couple of seconds. [info] null: nothing is known yet, or it is no station. */
    fun tick(now: Long, info: StreamInfo?, stationName: String, playing: Boolean) {
        if (info?.stationId != id) { leave(); id = info?.stationId; name = Diag.clean(stationName).replace('|', '/').take(40) }
        if (info == null) return
        last = info
        if (!playing) { since = 0; lastTick = 0; return }
        if (since == 0L) since = now
        if (lastTick > 0) played += (now - lastTick).coerceIn(0, 5_000)
        lastTick = now
        if (now - since >= STEADY_MS && now >= nextAt) { nextAt = now + EVERY_MS; log("sum", "radio $name | " + line(info)) }
    }

    /** Another station, or the player closed. */
    fun leave() {
        val i = last
        if (i != null && played >= STEADY_MS) { log("sum", "radio $name | " + line(i)); log("play", "left $name after ${played / 60_000} min ${played / 1000 % 60} s") }
        id = null; last = null; since = 0; nextAt = 0; played = 0; lastTick = 0
    }

    companion object {
        private const val STEADY_MS = 10_000L
        private const val EVERY_MS = 10 * 60_000L

        fun line(i: StreamInfo): String = listOfNotNull(
            i.format ?: "format not said", "said ${i.kbps ?: "-"} kbps", "measured ${i.measuredKbps ?: "-"} kbps", i.sampleRateHz?.let { "$it Hz" }, i.channels?.let { "${it}ch" },
            i.stereoSideDb?.let { "stereo width ${"%.0f".format(java.util.Locale.US, it)} dB" }, i.streamType, i.server, "link ${i.linkNumber} of ${i.linkCount}", "low-data link".takeIf { i.savingData },
            i.bufferSeconds?.let { "buffer ${it}s" }, "dropouts ${i.dropouts}", "reconnects ${i.reconnects}", "${i.bytes / 1024} KB",
        ).joinToString(", ")
    }
}
