package com.israeliradio.app.playback

import com.israeliradio.app.data.Station
import com.israeliradio.app.schedule.GlzLiveParser
import com.israeliradio.app.schedule.ScheduleRepository
import com.israeliradio.app.songinfo.RawSong
import com.israeliradio.app.songinfo.SongEnricher
import com.israeliradio.app.songinfo.SongHistory
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.songinfo.hasCredits
import com.israeliradio.app.songinfo.hasHebrew
import com.israeliradio.app.songinfo.parseStreamTitle
import com.israeliradio.app.songinfo.sameSong
import com.israeliradio.app.songid.Identified
import com.israeliradio.app.songid.SongIdMode
import com.israeliradio.app.songid.SongIdentifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant
import kotlin.coroutines.coroutineContext

/**
 * Kan's song recognition uses its own channel numbers (not the schedule ids), and is only
 * switched on for its music channels. Found on kan.org.il/live (data-channel-id).
 */
fun Station.kanSongChannel(): String? = when (schedule) {
    "kan:4490" -> "9"   // Kan Gimel
    "kan:4504" -> "4"   // Kan 88
    "kan:4518" -> "5"   // Kan Kol HaMusica
    else -> null
}

/** Result of asking to re-check the song (tap on the song area). */
enum class RefreshStart { STARTED, TOO_SOON, NOTHING_PLAYING }

/** What is on air right now. Every field except [stationId] is optional. */
data class NowPlaying(
    val stationId: String,
    val program: String? = null,
    val host: String? = null,
    val programImage: String? = null,
    val nextProgram: String? = null,
    val song: SongInfo? = null,
    /** Where song names come from: "feed" (station's song list), "icy" (stream titles), "shazam", "listening" (Shazam, nothing yet), or null. */
    val songSource: String? = null,
)

/**
 * Keeps track of what is on air for the current station by combining:
 *  - the station's schedule (current and next show),
 *  - Galei Tzahal's live feed (includes the current Galgalatz song),
 *  - Kan's song recognition (Kan Gimel, Kan 88 …),
 *  - song titles embedded in the audio stream (ICY), used by many stations worldwide,
 *  - song identification from the audio itself (Shazam), when the station doesn't say,
 * then looks up details (album art, credits …) for the song in the background.
 */
class NowPlayingTracker(
    private val scope: CoroutineScope,
    private val schedules: ScheduleRepository,
    private val enricher: SongEnricher,
    private val history: SongHistory,
    private val identifier: SongIdentifier? = null,
    private val idMode: () -> SongIdMode = { SongIdMode.OFF },
    private val playing: () -> Boolean = { false },
    private val onChange: (NowPlaying) -> Unit,
) {
    private var job: Job? = null
    private var idJob: Job? = null
    /** The song as named by the station itself (feed or stream title), and since when. */
    private var stationRaw: RawSong? = null
    private var stationSince: Instant = Instant.EPOCH
    /** When the station last began a song of its own: what Shazam heard before that is over. */
    private var lastSongAt: Instant = Instant.EPOCH
    private val gap = SongGap()
    private val openEnded = OpenEnded()
    /** Radio stations whose stream titles come as "Title - Artist" (learned from lookups). */
    var swapped: SwappedStations? = null
    /** The last song the station itself named (with details), to recognise it if Shazam hears it too. */
    private var lastStationSong: SongInfo? = null
    private var lastStationRaw: RawSong? = null
    /** True while checking whether the news has replaced the feed's song (see loop). */
    @Volatile private var newsCheck = false
    private var newsSince: Instant = Instant.EPOCH
    private var enrichJob: Job? = null
    private var station: Station? = null
    private var program: String? = null
    private var host: String? = null
    private var programImage: String? = null
    private var nextProgram: String? = null
    private var song: SongInfo? = null
    private var songRaw: RawSong? = null
    private var icyRaw: RawSong? = null
    private var sourceHasSongs = false
    private var last: NowPlaying? = null
    /** When the listener last asked to re-check (Shazam heard after this wins over the station's feed). */
    private var manualAt: Instant = Instant.EPOCH
    /**
     * A Hebrew song the station named in English letters whose Hebrew title couldn't be found:
     * one recognition is asked for, and if Shazam hears the same song its Hebrew title is used.
     */
    private var heCheckKey: String? = null
    private var heCheckAt: Instant = Instant.EPOCH
    private var heCheckedKey: String? = null

    val current: NowPlaying? get() = last

    /**
     * The listener tapped the song: ask the station's feed again now, look the song's details up
     * again (ignoring what was saved), and listen to the audio to confirm the song.
     * At most once every 20 seconds (Shazam's free service blocks apps that ask too often).
     */
    fun manualRefresh(): RefreshStart {
        val st = station ?: return RefreshStart.NOTHING_PLAYING
        if (job?.isActive != true) return RefreshStart.NOTHING_PLAYING
        val now = Instant.now()
        if (java.time.Duration.between(manualAt, now).seconds < 20) return RefreshStart.TOO_SOON
        manualAt = now
        com.israeliradio.app.Diag.log("song", "refresh asked (${if (st.kind == com.israeliradio.app.data.LocalFiles.KIND) "a file" else songRaw?.named() ?: "no song"})")
        if (st.kind == com.israeliradio.app.data.LocalFiles.KIND) {
            // A file of yours: listen to it again and look its song up again.
            if (idMode() != SongIdMode.OFF && identifier?.available == true) { manualAt = now; identifier.requestNow() }
            songRaw?.let { raw -> enrichSong(st, raw, if (song?.identifiedBy == "shazam") song else null, null, fresh = true) }
            return RefreshStart.STARTED
        }
        job?.cancel()
        job = scope.launch { loop(st, freshFirst = true) }
        if (idMode() != SongIdMode.OFF && identifier?.available == true) identifier.requestNow()
        songRaw?.let { raw -> enrichSong(st, raw, if (song?.identifiedBy == "shazam") song else null, null, fresh = true) }
        return RefreshStart.STARTED
    }

    fun start(st: Station) {
        if (station?.id == st.id && job?.isActive == true) return
        if (station?.id != st.id) {
            program = null; host = null; programImage = null; nextProgram = null
            song = null; songRaw = null; icyRaw = null; sourceHasSongs = false; last = null
            stationRaw = null; stationSince = Instant.EPOCH; lastSongAt = Instant.EPOCH; gap.reset(); openEnded.reset(); kanEnd = null; lastStationSong = null; lastStationRaw = null
            enrichJob?.cancel()
            idJob?.cancel(); idJob = null
            identifier?.reset()
            // State from the previous station's news check or tap-to-refresh doesn't carry over.
            newsCheck = false; newsSince = Instant.EPOCH; manualAt = Instant.EPOCH
            heCheckKey = null; heCheckedKey = null
            fileTags = null; fileChecked = false; hiddenKey = null
        }
        job?.cancel()
        station = st
        job = scope.launch { loop(st) }
        startLateLookups()
        val ident = identifier
        if (ident != null && idJob?.isActive != true) {
            idJob = scope.launch { ident.run(st.id, { idWanted() }, playing, { idMode() != SongIdMode.OFF }) { applySong(st) } }
        }
    }

    /**
     * One of your files: its tags name the song (looked up like a station's song); a file without
     * tags is recognised from the audio (Shazam, unless turned off), else named from its file name.
     */
    fun startFile(st: Station, readTags: suspend () -> com.israeliradio.app.data.FileTags?) {
        if (station?.id == st.id && job?.isActive == true) return
        val same = station?.id == st.id
        if (!same) {
            program = null; host = null; programImage = null; nextProgram = null
            song = null; songRaw = null; icyRaw = null; sourceHasSongs = false; last = null
            stationRaw = null; stationSince = Instant.EPOCH; lastSongAt = Instant.EPOCH; gap.reset(); openEnded.reset(); kanEnd = null; lastStationSong = null; lastStationRaw = null
            enrichJob?.cancel(); idJob?.cancel(); idJob = null
            identifier?.reset()
            newsCheck = false; newsSince = Instant.EPOCH; manualAt = Instant.EPOCH
            heCheckKey = null; heCheckedKey = null
            fileTags = null; fileChecked = false; hiddenKey = null
            fileStart = Instant.now()
        }
        job?.cancel()
        station = st
        job = scope.launch {
            if (!same || !fileChecked) {
                val tags = runCatching { readTags() }.getOrNull()
                if (station?.id != st.id) return@launch
                fileTags = tags; fileChecked = true
                val raw = if (tags?.named == true) RawSong(tags.artist!!, tags.title!!, ownFile = true)
                    else if (idMode() == SongIdMode.OFF || identifier?.available != true)
                        com.israeliradio.app.data.FileTags.fromName(st.name)?.let(::guessedFrom)
                    else null
                sourceHasSongs = raw != null
                updateStationSong(st, raw)
                if (raw == null) publish(st)
            }
            // Untagged and Shazam didn't know it (twice): the file name, if it reads "Artist - Title".
            val ident = identifier
            while (ident != null && stationRaw == null && ident.current?.stationId != st.id) {
                if (ident.missesSince(fileStart) >= 2 || idMode() == SongIdMode.OFF) {
                    com.israeliradio.app.data.FileTags.fromName(st.name)?.let { (a, t) -> sourceHasSongs = true; updateStationSong(st, guessedFrom(a to t)) }
                    break
                }
                kotlinx.coroutines.delay(5_000)
            }
            kotlinx.coroutines.awaitCancellation()
        }
        val ident = identifier
        if (ident != null && idJob?.isActive != true) {
            idJob = scope.launch { ident.run(st.id, { fileChecked && stationRaw == null && ident.current?.stationId != st.id && ident.missesSince(fileStart) < 2 }, playing, { idMode() != SongIdMode.OFF }) { applySong(st) } }
        }
    }

    /**
     * The station's song was hidden after a stretch of pure talk (its feed hadn't moved on yet):
     * that song stays hidden until the feed names another one, or Shazam hears it playing.
     */
    private var hiddenKey: String? = null
    private var hiddenAt: Instant = Instant.EPOCH
    /** Music came back after the song was hidden: Shazam may check what's playing (twice at most). */
    private var hiddenMusic = false

    /**
     * Music insights heard only talk since [talkSince] (20 s or more): the station's old song is no
     * longer shown. A song the station named after the talk began stays (its feed may run ahead).
     */
    fun hideDuringTalk(talkSince: Instant) {
        val st = station ?: return
        if (st.kind == com.israeliradio.app.data.LocalFiles.KIND || job?.isActive != true) return
        val raw = songRaw ?: return
        if (song?.identifiedBy == "shazam" || raw.key != stationRaw?.key) return
        if (stationSince.isAfter(talkSince)) return
        hiddenKey = raw.key; hiddenAt = Instant.now(); hiddenMusic = false
        com.israeliradio.app.Diag.log("song", "${st.id}: only talk for 20 s, hiding ${raw.named()} (the station's feed hasn't moved on)")
        setSong(st, null)
    }

    /**
     * Music again after a hidden song. Without Shazam to tell, a song hidden soon after the feed named
     * it (feeds sometimes run ahead of the audio) is shown again.
     */
    fun musicAgain() {
        val st = station ?: return
        val key = hiddenKey ?: return
        if (stationRaw?.key != key) return
        if (idMode() != SongIdMode.OFF && identifier?.available == true) {
            // Let Shazam tell whether the hidden song is playing after all, or another one.
            if (!hiddenMusic) { hiddenMusic = true; identifier.poke() }
            return
        }
        if (java.time.Duration.between(stationSince, hiddenAt).seconds > 90) return
        hiddenKey = null
        applySong(st)
    }

    /** The tags of the file playing (null when it's a station, or not read yet). */
    private var fileTags: com.israeliradio.app.data.FileTags? = null
    private var fileChecked = false
    private var fileStart: Instant = Instant.EPOCH

    /**
     * What a file's tags add to its song (cover, album, year, genre where nothing better was found).
     * Shown only: never saved with the song, so the shared song details and backups stay clean.
     */
    private fun withFileTags(s: SongInfo?): SongInfo? {
        val t = fileTags?.takeIf { it.named } ?: return s
        val r = songRaw ?: return s
        if (s == null || r.artist != t.artist || r.title != t.title) return s
        return s.copy(
            artworkUrl = s.artworkUrl ?: t.cover?.let { "file://" + it.absolutePath },
            album = s.album ?: t.album, year = s.year ?: t.year, genre = s.genre ?: t.genre,
            genreFrom = if (s.genre != null) s.genreFrom else t.genre?.let { "tags" },
        )
    }

    fun stop() {
        job?.cancel()
        job = null
        idJob?.cancel()
        idJob = null
        lateJob?.cancel()
        lateJob = null
        newsCheck = false
    }

    // "Off" comes first: nothing is identified then, not even during the news check.
    private fun idWanted(): Boolean = if (idMode() == SongIdMode.OFF) false else if (newsCheck) true else when (idMode()) {
        SongIdMode.OFF -> false
        // Stations with their own song feed often have short gaps between songs (or their feed
        // runs a little ahead of the audio); only step in when the gap lasts.
        // A song hidden during talk: checked only once music is back, and twice at most.
        SongIdMode.AUTO -> if (hiddenKey != null && stationRaw?.key == hiddenKey) hiddenMusic && (identifier?.missesSince(hiddenAt) ?: 0) < 2
            else stationRaw == null &&
            (!sourceHasSongs || java.time.Duration.between(stationSince, Instant.now()).seconds > 60)
        SongIdMode.ALWAYS -> true
    }

    /** Re-evaluates the song after the identification setting changed. */
    fun refresh() { station?.let { applySong(it) } }

    /** Called with each stream title from the audio stream (ICY metadata). */
    fun onStreamTitle(raw: String?) {
        val st = station ?: return
        icyRaw = parseStreamTitle(raw, st.searchKeys())?.let { if (swapped?.contains(st.id) == true) it.flipped() else it }
        if (!sourceHasSongs) updateStationSong(st, icyRaw)
    }

    /** When Kan's current song is due to end. */
    private var kanEnd: Instant? = null

    private fun kanChannel(st: Station): String? = st.kanSongChannel()

    private suspend fun loop(st: Station, freshFirst: Boolean = false) {
        var fresh = freshFirst
        while (coroutineContext.isActive) {
            val now = Instant.now()
            var poll = 300_000L
            var raw: RawSong? = null
            var hasSongSource = false
            // The song is known to be over (its time is up, or the feed went on to something else).
            var over = false

            val live = runCatching { schedules.live(st, fresh) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
            fresh = false
            if (live != null) {
                hasSongSource = st.live?.startsWith("glzlive:1920") == true || live.segments.any { GlzLiveParser.looksLikeSong(it.desc) }
                val prog = live.current(now)
                program = prog?.title; programImage = prog?.image
                // Galgalatz names many shows after their host ("אחינעם בר") and gives no host line.
                host = prog?.desc?.takeIf { !GlzLiveParser.looksLikeSong(it) }
                    ?: com.israeliradio.app.songinfo.PeopleLookup.hostFromTitle(prog?.title)
                nextProgram = live.nextTitle
                val seg = live.currentSong(now)
                raw = seg?.desc?.let { parseStreamTitle(it) }
                over = seg == null && live.movedOn(now)
                val wasChecking = newsCheck
                newsCheck = false
                if (seg != null && raw != null && seg.end == null && seg.start != null) {
                    // The feed's latest song has no end time: it stays "current" until the next
                    // item is posted, even through the news. End it once it must be over.
                    val dur = song?.takeIf { it.key == raw!!.key }?.durationMs
                    if (openEnded.over(seg.start, raw!!.key, dur, now)) { raw = null; over = true }
                    // News is read on the hour: if the song began before the hour, check the
                    // audio (Shazam) during the first minutes; two misses = it's not that song.
                    val hour = now.truncatedTo(java.time.temporal.ChronoUnit.HOURS)
                    val into = java.time.Duration.between(hour, now).seconds
                    if (raw != null && seg.start.isBefore(hour) && into in 25..360 && identifier != null && idMode() != SongIdMode.OFF) {
                        newsCheck = true
                        newsSince = hour
                        if (!wasChecking) identifier.poke()
                        if (identifier.missesSince(hour) >= 2) { openEnded.end(seg.start, raw!!.key); raw = null; over = true }
                    }
                }
                // Fill "recently played" with songs the feed already lists.
                live.pastSongs(now).forEach { seg ->
                    parseStreamTitle(seg.desc)?.let { r ->
                        val cached = enricher.cached(r) ?: basic(r)
                        history.add(st.id, cached, seg.start ?: now)
                    }
                }
                poll = if (hasSongSource) 20_000L else 90_000L
            } else if (st.live != null && sourceHasSongs) {
                hasSongSource = true // the feed didn't answer this time
                poll = 20_000L
            } else if (st.schedule != null) {
                val p = runCatching { schedules.currentProgram(st, now) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
                val next = runCatching { schedules.nextProgram(st, now)?.title }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                program = p?.title; host = p?.host ?: com.israeliradio.app.songinfo.PeopleLookup.hostFromTitle(p?.title); programImage = p?.image
                nextProgram = next
                poll = 60_000L
            }

            kanChannel(st)?.let { ch ->
                val kt = enricher.kanTrack(ch)
                if (kt != null) {
                    hasSongSource = true
                    raw = RawSong(kt.artists.joinToString(", "), kt.title)
                    kanEnd = kt.endTime
                    kt.program?.let { program = it }
                    kt.programImage?.let { programImage = it }
                }
                else if (sourceHasSongs) {
                    // One empty answer in the middle of a song: Kan still names its songs.
                    hasSongSource = true
                    over = kanEnd?.let { now.isAfter(it.plusSeconds(20)) } == true
                }
                // Ask again shortly after the current song is due to end.
                val untilEnd = kt?.endTime?.let { java.time.Duration.between(now, it).toMillis() + 6_000L }
                poll = minOf(poll, (untilEnd ?: 25_000L).coerceIn(8_000L, 30_000L))
            }

            // Radius group stations (100FM, Nostalgia 96.3) publish their song names in a feed of their own.
            st.radiusFeed()?.let { name ->
                val rt = enricher.radiusTrack(name)
                if (rt != null) {
                    hasSongSource = true
                    raw = rt.takeIf { it.artist.isNotEmpty() }
                    over = raw == null // the feed says "talk"
                } else if (sourceHasSongs) hasSongSource = true
                poll = minOf(poll, 20_000L)
            }

            // Songs only Shazam names end by the clock: look often enough to notice.
            if (!hasSongSource && identifier != null && idMode() != SongIdMode.OFF) poll = minOf(poll, 60_000L)

            // A loop that was replaced (station change, tap to re-check) must not overwrite the new one's state.
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            sourceHasSongs = hasSongSource
            val length = song?.takeIf { it.key == stationRaw?.key }?.durationMs
            val held = if (hasSongSource) gap.next(raw, stationRaw, stationSince, length, over, now) else icyRaw
            updateStationSong(st, held)
            publish(st)
            // While a gap is being bridged, look again soon enough to end it on time.
            delay(if (gap.bridging) minOf(poll, 20_000L) else poll)
        }
    }

    private fun basic(r: RawSong) = SongInfo(
        artist = r.artist, title = r.title,
        artistHe = r.artist.takeIf { hasHebrew(it) }, artistEn = r.artist.takeIf { !hasHebrew(it) },
        titleHe = r.title.takeIf { hasHebrew(it) }, titleEn = r.title.takeIf { !hasHebrew(it) },
        ownFile = r.ownFile, guessed = r.guessed,
    )

    /** For the log: never the names of a file of yours. */
    private fun RawSong.named() = if (ownFile) "a file of yours" else "$artist – $title"
    private fun guessedFrom(n: Pair<String, String>) = RawSong(n.first, n.second, ownFile = true, guessed = true)

    private fun updateStationSong(st: Station, raw: RawSong?) {
        if (raw?.key != stationRaw?.key) {
            stationRaw = raw
            stationSince = Instant.now()
            if (raw != null) lastSongAt = stationSince
            if (raw?.key != hiddenKey) hiddenKey = null
            // Double-check mode: listen to the new song once a full clip of it has played.
            if (raw != null && idMode() == SongIdMode.ALWAYS) identifier?.poke()
        }
        applySong(st)
    }

    /** Picks between what the station says and what was recognised from the audio. */
    private fun applySong(st: Station) {
        if (station?.id != st.id) return
        val mode = idMode()
        val id = identifier?.current?.takeIf { it.stationId == st.id && mode != SongIdMode.OFF }
        val useId = id != null && (
            // The station names nothing now: what Shazam heard counts only while it can still be playing.
            (stationRaw == null && (st.kind == com.israeliradio.app.data.LocalFiles.KIND ||
                shazamStillOn(id.at, id.match.offsetSec, lastSongAt, Instant.now(), song?.takeIf { it.identifiedBy == "shazam" && songRaw?.key == shazamSong(id).first.key }?.durationMs))) ||
                // The station's song was hidden during talk: what Shazam hears since then wins.
                (hiddenKey != null && stationRaw?.key == hiddenKey && id.at.isAfter(hiddenAt)) ||
                (mode == SongIdMode.ALWAYS && id.at.isAfter(stationSince)) ||
                // During the on-the-hour check, what Shazam hears now wins.
                (newsCheck && id.at.isAfter(newsSince.plusSeconds(20))) ||
                // After a tap to re-check, what Shazam hears wins until the station names a new song.
                (manualAt.isAfter(stationSince) && id.at.isAfter(manualAt))
            )
        // The Hebrew check asked for this song: Shazam's answer only adds to it, never replaces it.
        val heCheck = id != null && !useId && heCheckKey != null && heCheckKey == stationRaw?.key && id.at.isAfter(heCheckAt)
        if (heCheck && id != null) {
            heCheckKey = null
            val (_, base) = shazamSong(id)
            val prev = lastStationSong
            val prevRaw = lastStationRaw
            if (prev != null && prevRaw != null && prevRaw.key == stationRaw?.key && sameSong(prev, base)) addShazamDetails(st, prevRaw, prev, base)
            else com.israeliradio.app.Diag.log("song", "Hebrew check: Shazam heard ${if (base.ownFile) "another song" else "${base.artist} – ${base.title}"}, not the station's song")
            setSong(st, stationRaw)
            return
        }
        if (useId && id != null) {
            val (raw, base) = shazamSong(id)
            val prev = lastStationSong
            val prevRaw = lastStationRaw
            // (A name that was only read off the file's name gives way to what Shazam heard.)
            if (prev != null && prevRaw != null && !prevRaw.guessed && sameSong(prev, base) &&
                java.time.Duration.between(stationSince, Instant.now()).toMinutes() < 15
            ) {
                // Shazam hears the song the station already named (e.g. "Yaldonet" vs "ילדונת"):
                // keep the station's version so it isn't listed twice, adding what Shazam knows better.
                if (songRaw?.key == prevRaw.key) addShazamDetails(st, prevRaw, prev, base)
                // Shazam hears the song that was hidden during talk: it's playing after all.
                if (prevRaw.key == hiddenKey) hiddenKey = null
                setSong(st, prevRaw)
            } else {
                if (raw.key == hiddenKey) hiddenKey = null
                setSong(st, raw, base, id.match.title)
            }
        } else {
            setSong(st, stationRaw)
        }
    }

    /**
     * Shazam heard the song the station named: its Hebrew title, cover and IDs fill what the
     * station's version lacks (history row and saved details too). With a newly found Hebrew
     * title the writers are looked up again.
     */
    private fun addShazamDetails(st: Station, raw: RawSong, current: SongInfo, heard: SongInfo) {
        val shazamTitle = heard.titleHe?.takeIf { current.titleHe == null }
        val merged = current.copy(
            titleHe = current.titleHe ?: heard.titleHe,
            artistHe = current.artistHe ?: heard.artistHe,
            artworkUrl = current.artworkUrl ?: heard.artworkUrl,
            album = current.album ?: heard.album,
            isrc = current.isrc ?: heard.isrc,
            appleId = current.appleId ?: heard.appleId,
        )
        if (merged == current) return
        song = merged
        lastStationSong = merged
        history.update(st.id, merged)
        publish(st)
        scope.launch { runCatching { enricher.remember(merged) } }
        if (shazamTitle != null) {
            com.israeliradio.app.Diag.log("song", "Shazam gave the Hebrew title of ${raw.named()}${if (raw.ownFile) "" else ": $shazamTitle"}")
            enrichSong(st, raw, merged, null, fresh = true)
        }
    }

    private fun shazamSong(id: Identified): Pair<RawSong, SongInfo> {
        val m = id.match
        val (he, en) = com.israeliradio.app.songinfo.splitBilingualTitle(m.title)
        val titleHe = he
        val titleEn = en
        val title = titleHe ?: titleEn ?: m.title
        val own = station?.kind == com.israeliradio.app.data.LocalFiles.KIND
        val raw = RawSong(m.artist, title, ownFile = own)
        val base = SongInfo(
            artist = m.artist, title = title,
            artistHe = m.artist.takeIf { hasHebrew(it) }, artistEn = m.artist.takeIf { !hasHebrew(it) },
            titleHe = titleHe, titleEn = titleEn,
            album = m.album, year = m.year, artworkUrl = m.artworkUrl, genre = m.genre, genreFrom = m.genre?.let { "Shazam" },
            isSingle = m.album?.endsWith(" - Single") == true,
            isrc = m.isrc, appleId = m.appleId,
            identifiedBy = "shazam", ownFile = own,
        )
        return raw to base
    }

    private fun setSong(st: Station, raw0: RawSong?, base: SongInfo? = null, matchTitle: String? = null) {
        val raw = raw0?.takeIf { it.key != hiddenKey }
        // (Shazam can recognise what was only read off a file's name: from then on it counts as known.)
        if (raw?.key == songRaw?.key && !(songRaw?.guessed == true && raw?.guessed == false)) return
        songRaw = raw
        enrichJob?.cancel()
        if (raw == null) {
            song = null
            publish(st)
            return
        }
        song = base ?: basic(raw)
        history.add(st.id, song!!)
        publish(st)
        enrichSong(st, raw, base, matchTitle)
    }

    private fun enrichSong(st: Station, raw: RawSong, base: SongInfo?, matchTitle: String?, fresh: Boolean = false) {
        enrichJob?.cancel()
        enrichJob = scope.launch {
            val me = coroutineContext[Job]
            runCatching {
                enricher.enrich(raw, base, israeli = israeliSong(st, raw), fresh = fresh) { found ->
                    val info = found.copy(identifiedBy = base?.identifiedBy)
                    // A replaced lookup (e.g. by a tap to re-check) keeps quiet.
                    if (me?.isActive == true && songRaw?.key == raw.key && station?.id == st.id) {
                        song = info
                        if (base == null || raw.key == lastStationRaw?.key) { lastStationSong = info; lastStationRaw = raw }
                        history.update(st.id, info)
                        publish(st)
                        if (matchTitle != null) identifier?.setDuration(matchTitle, info.durationMs)
                        if (info.complete && base == null) maybeHebrewCheck(st, raw, info)
                    }
                }
            }.onSuccess { info ->
                if (me?.isActive != true) return@onSuccess
                if (st.kind == null && base == null && raw == icyRaw && !sourceHasSongs && checkSwapped(st, raw, info)) return@onSuccess
                if (info.partial) enricher.lookAgainLater(raw, st.id, israeliSong(st, raw))
            }
        }
    }

    private fun israeliSong(st: Station, raw: RawSong) = st.builtIn || st.countryCode == "IL" || (st.kind == com.israeliradio.app.data.LocalFiles.KIND && hasHebrew(raw.artist + raw.title))

    /**
     * Some stations send "Title - Artist". When a stream title is found nowhere as it is but fits
     * a real song the other way round, it is turned around, for this station's next songs too.
     */
    private suspend fun checkSwapped(st: Station, raw: RawSong, info: SongInfo): Boolean {
        val store = swapped ?: return false
        val foundNothing = info.album == null && info.appleId == null && info.mbRecording == null && !info.hasCredits
        if (!foundNothing || hasHebrew(raw.artist + raw.title)) return false
        if (!enricher.fitsSwapped(raw)) return false
        if (station?.id != st.id || songRaw?.key != raw.key) return false
        val now = store.toggle(st.id)
        com.israeliradio.app.Diag.log("song", "${st.id}: titles are ${if (now) "\"title - artist\"" else "\"artist - title\""}, turned around")
        icyRaw = raw.flipped()
        history.remove(st.id, raw.key)
        updateStationSong(st, icyRaw)
        return true
    }

    private var lateJob: Job? = null

    /** Songs whose writers couldn't be looked up (a site was busy): asked for again while the radio plays. */
    private fun startLateLookups() {
        if (lateJob?.isActive == true) return
        lateJob = scope.launch {
            while (isActive) {
                delay(LATE_EVERY_MS)
                if (!playing()) continue
                // The song playing now comes first; its own lookup is left alone while it runs.
                if (enrichJob?.isActive == true) continue
                val (stationId, info) = runCatching { enricher.lookAgain() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull() ?: continue
                history.update(stationId, info)
                val shown = song
                if (station?.id == stationId && shown != null && shown.key == info.key) {
                    song = info.copy(identifiedBy = shown.identifiedBy)
                    if (lastStationRaw?.key == info.key) lastStationSong = song
                    station?.let { publish(it) }
                }
            }
        }
    }

    /**
     * An Israeli station named a song in English letters ("Dikla – Yi'eh Lanu Tov") and its Hebrew
     * title wasn't found: in Auto mode, listen once (one Shazam request for this song).
     */
    private fun maybeHebrewCheck(st: Station, raw: RawSong, info: SongInfo) {
        val israeli = st.builtIn || st.countryCode == "IL"
        if (!israeli || idMode() != SongIdMode.AUTO || identifier?.available != true) return
        if (hasHebrew(raw.artist + raw.title) || info.titleHe != null || !info.israeliArtist) return
        if (heCheckedKey == raw.key || stationRaw?.key != raw.key) return
        heCheckedKey = raw.key
        heCheckKey = raw.key
        heCheckAt = Instant.now()
        com.israeliradio.app.Diag.log("song", "Hebrew check: listening once to ${raw.named()}")
        identifier.requestNow()
    }

    private companion object { const val LATE_EVERY_MS = 40_000L }

    private fun publish(st: Station) {
        val source = when {
            song?.identifiedBy == "shazam" -> "shazam"
            sourceHasSongs -> "feed"
            icyRaw != null -> "icy"
            song == null && identifier != null && idMode() != SongIdMode.OFF && identifier.missesSince(stationSince) > 0 -> "unrecognized"
            identifier != null && idMode() != SongIdMode.OFF -> "listening"
            else -> null
        }
        val np = NowPlaying(st.id, program, host, programImage, nextProgram, withFileTags(song), source)
        if (np != last) {
            last = np
            onChange(np)
        }
    }
}
