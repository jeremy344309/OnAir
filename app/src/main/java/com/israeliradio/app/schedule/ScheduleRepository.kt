package com.israeliradio.app.schedule

import com.israeliradio.app.data.Station
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Downloads and caches program schedules from the stations' own websites.
 * These are not official feeds; if a site changes, that station's schedule
 * simply comes back empty (playback is never affected).
 */
class ScheduleRepository(baseClient: OkHttpClient) {
    private val http = baseClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private data class Entry<T>(val at: Long, val value: T)
    private val cache = ConcurrentHashMap<String, Entry<Any>>()

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> cached(key: String, ttlMs: Long, /** whether this answer is worth keeping: an empty one never is */ keep: (T) -> Boolean = { true }, load: suspend () -> T): T {
        val hit = cache[key]
        if (hit != null && System.currentTimeMillis() - hit.at < ttlMs) return hit.value as T
        return try {
            load().also { if (keep(it)) cache[key] = Entry(System.currentTimeMillis(), it) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Serve stale data rather than nothing if the site is briefly down.
            if (hit != null) hit.value as T else throw e
        }
    }

    private suspend fun get(url: String, headers: Map<String, String> = emptyMap()): String = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(url).header("User-Agent", BROWSER_UA).header("Accept-Language", "he-IL,he;q=0.9,en;q=0.8")
        headers.forEach { (k, v) -> b.header(k, v) }
        http.newCall(b.build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code} for $url")
            r.body?.string() ?: throw IOException("empty body")
        }
    }

    fun hasSchedule(station: Station) = station.schedule != null

    /** Programs overlapping the given calendar day in [zone]. */
    suspend fun programsForDay(station: Station, date: LocalDate, zone: ZoneId): List<Program> {
        val from = date.atStartOfDay(zone).toInstant()
        val to = date.plusDays(1).atStartOfDay(zone).toInstant()
        return programsBetween(station, from, to)
    }

    suspend fun programsBetween(station: Station, from: Instant, to: Instant): List<Program> {
        val key = station.schedule ?: return emptyList()
        val all = when {
            key.startsWith("kan:") -> kan(key.removePrefix("kan:"), from, to)
            key.startsWith("glzweek:") -> glzWeek(key.removePrefix("glzweek:"), from, to)
            key == "fm100" -> fm100(from, to)
            key == "fm102" -> weekly("fm102", from, to) { Fm102Parser.parseWeek(get("https://www.102fm.co.il/api/getBroadcasts")) }
            key == "fm103" -> weekly("fm103", from, to) { Fm103Parser.parseWeek(get("https://103fm.maariv.co.il/brodcasts/")) }
            else -> emptyList()
        }
        return all.filter { (it.end ?: it.start).isAfter(from) && it.start.isBefore(to) }
    }

    suspend fun currentProgram(station: Station, now: Instant = Instant.now()): Program? {
        if (station.schedule == null) return null
        val list = runCatching { programsBetween(station, now.minus(6, ChronoUnit.HOURS), now.plus(6, ChronoUnit.HOURS)) }
            .getOrElse { return null }
        return list.lastOrNull { it.contains(now) && !isShortItem(it) } ?: list.lastOrNull { it.contains(now) }
    }

    /** The next program after the current one (skipping news flashes), if known. */
    suspend fun nextProgram(station: Station, now: Instant = Instant.now()): Program? {
        if (station.schedule == null) return null
        val list = runCatching { programsBetween(station, now, now.plus(12, ChronoUnit.HOURS)) }.getOrElse { return null }
        return list.firstOrNull { it.start.isAfter(now) && !isShortItem(it) }
    }

    /** @param fresh skip the 15-second cache (the listener asked to re-check). */
    suspend fun live(station: Station, fresh: Boolean = false): LiveInfo? {
        val key = station.live ?: return null
        if (!key.startsWith("glzlive:")) return null
        val root = key.removePrefix("glzlive:")
        return cached("live:$root", if (fresh) 0L else 15_000L) {
            GlzLiveParser.parse(get("https://glz.co.il/umbraco/api/playerv2/LiveSchedule?rootId=$root"))
        }
    }

    /** What is on right now as the station itself says (not its schedule); null when it doesn't say. Its end isn't always known. */
    suspend fun onNow(station: Station, now: Instant = Instant.now()): Program? {
        live(station)?.current(now)?.let { s -> return Program(s.title, s.desc?.takeIf { !GlzLiveParser.looksLikeSong(it) }, s.start ?: now, s.end, s.image) }
        val kan = station.schedule?.takeIf { it.startsWith("kan:") }?.removePrefix("kan:") ?: return null
        val text = cached("kannow:$kan", 60_000L) { get("https://www.kan.org.il/api/arc-cloud/get-live-track-data?channelId=$kan", mapOf("Referer" to "https://www.kan.org.il/", "X-Requested-With" to "XMLHttpRequest")) }
        return com.israeliradio.app.songinfo.KanTrackParser.show(text)?.let { (name, image) -> Program(name, null, now, null, image) }
    }

    // ---- Kan ----
    private val kanDay = DateTimeFormatter.ofPattern("dd-MM-yyyy")

    private suspend fun kan(channel: String, from: Instant, to: Instant): List<Program> = coroutineScope {
        val first = from.atOffset(ZoneOffset.UTC).toLocalDate().minusDays(1)
        val last = to.atOffset(ZoneOffset.UTC).toLocalDate()
        val days = generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.toList()
        val got = days.map { d ->
            async {
                runCatching {
                    cached<List<Program>>("kan:$channel:$d", 3 * 3600_000L, { it.isNotEmpty() }) {
                        val url = "https://www.kan.org.il/umbraco/surface/LoadBroadcastSchedule/LoadSchedule" +
                            "?day=${kanDay.format(d)}&channelId=$channel&currentPageId=1517"
                        KanScheduleParser.parse(get(url, mapOf("X-Time-Offset" to "0", "X-Requested-With" to "XMLHttpRequest")))
                    }
                }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            }
        }.awaitAll()
        // (Nothing arrived at all: that is a failure, not an empty schedule.)
        if (got.isNotEmpty() && got.all { it.isFailure }) throw got.first().exceptionOrNull() ?: IOException("not reached")
        got.flatMap { it.getOrDefault(emptyList()) }.withEnds()
    }

    // ---- Galei Tzahal / Galgalatz ----
    private suspend fun glzWeek(path: String, from: Instant, to: Instant): List<Program> {
        val grid = cached<List<Program>>("glzweek:$path", 6 * 3600_000L) {
            val url = "https://glz.co.il/" + enc(path) + "/" + enc("לוח-שידורים")
            GlzWeekParser.parse(get(url)).ifEmpty { throw IOException("empty lineup") }
        }
        // The grid covers this week (Sun-Sat, each day from 06:00). For days outside it,
        // reuse the same weekday from the grid: the lineup repeats weekly.
        fun gridDay(p: Program): LocalDate = p.start.atZone(ISRAEL).minusHours(6).toLocalDate()
        val byDay = grid.groupBy { gridDay(it) }
        val out = mutableListOf<Program>()
        val startDay = from.atZone(ISRAEL).minusHours(6).toLocalDate().minusDays(1)
        val endDay = to.atZone(ISRAEL).toLocalDate()
        var d = startDay
        while (!d.isAfter(endDay)) {
            val exact = byDay[d]
            if (exact != null) out += exact
            else {
                val template = byDay.entries.firstOrNull { it.key.dayOfWeek == d.dayOfWeek }
                if (template != null) {
                    val shift = ChronoUnit.DAYS.between(template.key, d)
                    out += template.value.map { p ->
                        p.copy(
                            start = p.start.atZone(ISRAEL).plusDays(shift).toInstant(),
                            end = p.end?.atZone(ISRAEL)?.plusDays(shift)?.toInstant(),
                            typical = true,
                        )
                    }
                }
            }
            d = d.plusDays(1)
        }
        return out.withEnds()
    }

    // ---- Radius 100FM ----
    private suspend fun fm100(from: Instant, to: Instant): List<Program> {
        val week = cached("fm100", 12 * 3600_000L) { Fm100Parser.parseWeek(get("https://www.100fm.co.il/broadcast/")).also { if (it.isEmpty()) throw IOException("empty lineup") } }
        val first = from.atZone(ISRAEL).toLocalDate().minusDays(1)
        val last = to.atZone(ISRAEL).toLocalDate()
        val dates = generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.toList()
        return Fm100Parser.expand(week, dates)
    }

    /** Stations that publish one weekly lineup (repeats every week). */
    private suspend fun weekly(
        key: String, from: Instant, to: Instant,
        load: suspend () -> Map<java.time.DayOfWeek, List<Fm100Parser.Slot>>,
    ): List<Program> {
        val week = cached(key, 12 * 3600_000L) { load().also { if (it.isEmpty()) throw IOException("empty lineup") } }
        val first = from.atZone(ISRAEL).toLocalDate().minusDays(1)
        val last = to.atZone(ISRAEL).toLocalDate()
        val dates = generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.toList()
        return Fm100Parser.expand(week, dates)
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    companion object {
        const val BROWSER_UA = "Mozilla/5.0 (Linux; Android 15; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"

        /** Hourly news flashes and similar fillers (a few minutes long). */
        fun isShortItem(p: Program): Boolean {
            val end = p.end ?: return false
            return java.time.Duration.between(p.start, end).toMinutes() < 5
        }
    }
}
