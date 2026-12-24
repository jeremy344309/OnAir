package com.israeliradio.app.songinfo

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** A site asked us to wait longer than is worth waiting for this song: try again later. */
class SourceBusy(val site: String, val retryInMs: Long) : IOException("$site busy, retry in ${retryInMs / 1000}s")

/**
 * One request at a time to a site, with a minimum gap between requests, shared by every part of
 * the app that uses that site. When the site says "too many requests" or "busy" (429/503), all
 * callers pause for the time it asks (Retry-After) or 10–30 s, longer if it keeps happening.
 * A caller is never kept waiting long: if the pause is longer than [maxWaitMs] it gets
 * [SourceBusy] at once (the lookup is saved unfinished and retried later).
 */
class PoliteGate(
    val site: String,
    private val gapMs: Long,
    private val maxWaitMs: Long = 6_000,
    /** The first pause after a "busy" answer without a time of its own; doubled each time it repeats. Null: 10-30 s. */
    private val firstPauseMs: Long? = null,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val mutex = Mutex()
    @Volatile private var last = 0L
    @Volatile var pauseUntil = 0L
        private set
    @Volatile private var strikes = 0

    suspend fun <T> run(block: suspend () -> T): T {
        // Don't even queue while the site has asked for a long pause.
        busyCheck()
        return mutex.withLock {
            busyCheck()
            val wait = maxOf(last + gapMs, pauseUntil) - clock()
            if (wait > 0) delay(wait)
            try {
                block().also { strikes = 0 }
            } catch (e: HttpStatus) {
                if (e.code == 429 || e.code == 503) slowDown(e.retryAfterMs)
                throw e
            } finally {
                last = clock()
            }
        }
    }

    private fun busyCheck() {
        val left = pauseUntil - clock()
        if (left > (if (Gates.waitLonger) maxOf(maxWaitMs, 30_000) else maxWaitMs)) throw SourceBusy(site, left)
    }

    /** Records a "slow down" answer: honours the site's own delay (up to 10 minutes). */
    fun slowDown(retryAfterMs: Long?) {
        strikes = (strikes + 1).coerceAtMost(6)
        val base = retryAfterMs?.coerceIn(1_000L, 600_000L)
            ?: firstPauseMs?.let { (it shl (strikes - 1)).coerceAtMost(60_000L) }
            ?: ((10_000L + (Math.random() * 20_000).toLong()) shl (strikes - 1)).coerceAtMost(300_000L)
        pauseUntil = maxOf(pauseUntil, clock() + base)
    }

    companion object {
        /** Retry-After as seconds or an HTTP date; null when missing or unreadable. */
        fun parseRetryAfter(value: String?, now: Long = System.currentTimeMillis()): Long? {
            val v = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            v.toLongOrNull()?.let { return if (it >= 0) it * 1000 else null }
            return runCatching {
                java.time.ZonedDateTime.parse(v, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() - now
            }.getOrNull()?.takeIf { it > 0 }
        }
    }
}

/** The shared gates, one per site (MusicBrainz asks for ~1/s, Apple ~20/min, Wikimedia: be gentle). */
object Gates {
    /** Tests that measure many songs in a row: wait up to 30 s for a site instead of skipping it. */
    @Volatile var waitLonger = false

    /** MusicBrainz says "busy" to anyone for a second or two when it is loaded, then works again. */
    val musicBrainz = PoliteGate("MusicBrainz", 1_100, firstPauseMs = 2_500)
    val wikimedia = PoliteGate("Wikipedia", 500)
    val apple = PoliteGate("Apple", 3_200, maxWaitMs = 8_000)
    val zemereshet = PoliteGate("Zemereshet", 2_000)

    /** LRCLIB asks for one request at a time with short pauses. */
    val lrclib = PoliteGate("LRCLIB", 400, maxWaitMs = 8_000)

    fun forHost(host: String): PoliteGate? = when {
        host.endsWith("musicbrainz.org") -> musicBrainz
        host.endsWith("wikipedia.org") || host.endsWith("wikidata.org") || host.endsWith("wikimedia.org") -> wikimedia
        host == "itunes.apple.com" -> apple
        host.endsWith("zemereshet.co.il") -> zemereshet
        else -> null
    }
}
