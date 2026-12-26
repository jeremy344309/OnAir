package com.israeliradio.app.data

import com.israeliradio.app.Diag
import com.israeliradio.app.songinfo.SongInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** One song you really heard (half a minute or more of it). Short names: there will be many thousands of these. */
@Serializable
data class Heard(
    @SerialName("t") val at: Long,
    @SerialName("s") val seconds: Int,
    @SerialName("k") val key: String,
    @SerialName("a") val artist: String,
    @SerialName("n") val title: String,
    @SerialName("ah") val artistHe: String? = null,
    @SerialName("nh") val titleHe: String? = null,
    @SerialName("ae") val artistEn: String? = null,
    @SerialName("ne") val titleEn: String? = null,
    @SerialName("g") val style: String? = null,
    @SerialName("m") val mood: String? = null,
    @SerialName("i") val art: String? = null,
    /** The station; null for one of your files (which one is never written down). */
    @SerialName("st") val station: String? = null,
) {
    fun artist(he: Boolean) = (if (he) artistHe else artistEn) ?: artist
    fun title(he: Boolean) = (if (he) titleHe else titleEn) ?: title
}

enum class ListeningPeriod { THIS_WEEK, LAST_WEEK, THIS_MONTH, LAST_MONTH, ALL }

data class Counted<T>(val item: T, val times: Int, val seconds: Int)

data class ListeningSummary(
    val seconds: Int, val songs: List<Counted<Heard>>, val artists: List<Counted<Heard>>, val styles: List<Counted<String>>, val moods: List<Counted<String>>,
    val since: Long?,
    /** All songs heard, also those not among [songs]. */
    val plays: Int = 0,
)

/**
 * The songs you heard, kept on the phone only (from version 2.0.9 on), for "My listening". The
 * list under the player also holds songs a station played while you weren't listening; this one
 * doesn't.
 */
class ListeningLog(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val lock = Mutex()
    private var list: ArrayList<Heard>? = null
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private suspend fun loaded(): ArrayList<Heard> = list ?: withContext(Dispatchers.IO) {
        val out = ArrayList<Heard>()
        // One song per line: a line cut off by a crash loses that line only.
        if (file.exists()) runCatching { file.forEachLine { l -> if (l.isNotBlank()) runCatching { json.decodeFromString(Heard.serializer(), l) }.getOrNull()?.let { out += it } } }
            .onFailure { Diag.log("error", "listening log unreadable: ${it.javaClass.simpleName}") }
        // Two years are plenty (and keep the file small).
        val old = System.currentTimeMillis() - 2 * 366L * 24 * 3600_000
        if (out.size > MAX || out.firstOrNull()?.let { it.at < old } == true) {
            val keep = out.filter { it.at >= old }.takeLast(MAX)
            out.clear(); out += keep
            runCatching { val tmp = File(file.path + ".tmp"); tmp.bufferedWriter().use { w -> keep.forEach { w.appendLine(json.encodeToString(Heard.serializer(), it)) } }; file.replaceWith(tmp) }
        }
        out
    }.also { list = it }

    suspend fun add(h: Heard) = lock.withLock {
        if (Quiet.on) return@withLock
        val l = loaded()
        l += h
        withContext(Dispatchers.IO) { runCatching { file.appendText(json.encodeToString(Heard.serializer(), h) + "\n") } }
        _version.value++
    }

    suspend fun clear() = lock.withLock { loaded().clear(); withContext(Dispatchers.IO) { file.delete() }; _version.value++ }

    /** When each of these artists was last heard (in this app). */
    suspend fun lastHeard(artists: List<FollowedArtist>): Map<FollowedArtist, Long> {
        val all = lock.withLock { loaded().toList() }
        return withContext(Dispatchers.Default) { artists.mapNotNull { a -> all.lastOrNull { a.plays(it.artist) }?.let { a to it.at } }.toMap() }
    }

    suspend fun summary(p: ListeningPeriod, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): ListeningSummary {
        val all = lock.withLock { loaded().toList() }
        return withContext(Dispatchers.Default) { summarize(all, p, today, zone) }
    }

    companion object {
        private const val MAX = 40_000
        /** Shorter than this isn't "heard a song". */
        const val MIN_SECONDS = 30

        fun of(song: SongInfo, seconds: Int, station: String?, style: String?, mood: String?, at: Long) = Heard(
            at, seconds, song.key, song.artist, song.title, song.artistHe, song.titleHe, song.artistEn, song.titleEn,
            style ?: song.genre, mood, song.artworkUrl?.takeIf { it.startsWith("http") }, station,
        )

        fun range(p: ListeningPeriod, today: LocalDate, week: java.time.DayOfWeek): Pair<LocalDate, LocalDate>? {
            val w = today.with(TemporalAdjusters.previousOrSame(week)); val m = today.withDayOfMonth(1)
            return when (p) {
                ListeningPeriod.THIS_WEEK -> w to w.plusWeeks(1)
                ListeningPeriod.LAST_WEEK -> w.minusWeeks(1) to w
                ListeningPeriod.THIS_MONTH -> m to m.plusMonths(1)
                ListeningPeriod.LAST_MONTH -> m.minusMonths(1) to m
                ListeningPeriod.ALL -> null
            }
        }

        fun summarize(all: List<Heard>, p: ListeningPeriod, today: LocalDate, zone: ZoneId, week: java.time.DayOfWeek = java.time.temporal.WeekFields.of(java.util.Locale.getDefault()).firstDayOfWeek): ListeningSummary {
            val r = range(p, today, week)
            val from = r?.first?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: Long.MIN_VALUE
            val to = r?.second?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: Long.MAX_VALUE
            val l = all.filter { it.at in from until to }
            fun <K> top(key: (Heard) -> K?): List<Triple<K, List<Heard>, Int>> = l.mapNotNull { h -> key(h)?.let { it to h } }.groupBy({ it.first }, { it.second })
                .map { (k, v) -> Triple(k, v, v.sumOf { it.seconds }) }.sortedWith(compareByDescending<Triple<K, List<Heard>, Int>> { it.second.size }.thenByDescending { it.third })
            // The latest entry has the fullest details (a cover or Hebrew name found later).
            return ListeningSummary(
                l.sumOf { it.seconds },
                top { it.key }.map { Counted(it.second.last(), it.second.size, it.third) }.take(50),
                top { com.israeliradio.app.songinfo.normalizeName(it.artistEn ?: it.artistHe ?: it.artist).ifEmpty { null } }.map { Counted(it.second.last(), it.second.size, it.third) }.take(30),
                top { it.style }.map { Counted(it.first, it.second.size, it.third) }.take(10),
                top { it.mood }.map { Counted(it.first, it.second.size, it.third) }.take(8),
                all.firstOrNull()?.at, l.size,
            )
        }

    }
}
