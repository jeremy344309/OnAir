package com.israeliradio.app.playback

import kotlinx.coroutines.currentCoroutineContext
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.israeliradio.app.data.Station
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/** Pulls the audio out of MPEG-TS segments (as used by Kan's live streams). Pure, unit-tested. */
class TsAudioExtractor {
    private var pmtPid = -1
    private var audioPid = -1
    /** "aac" or "mp3" once the stream type is known. */
    var format: String? = null
        private set

    fun extract(ts: ByteArray, out: OutputStream) {
        var i = 0
        // Find the first sync byte.
        while (i < ts.size && ts[i] != 0x47.toByte()) i++
        while (i + 188 <= ts.size) {
            if (ts[i] != 0x47.toByte()) { i++; continue }
            packet(ts, i, out)
            i += 188
        }
    }

    private fun packet(b: ByteArray, at: Int, out: OutputStream) {
        val start = (b[at + 1].toInt() and 0x40) != 0
        val pid = ((b[at + 1].toInt() and 0x1F) shl 8) or (b[at + 2].toInt() and 0xFF)
        val afc = (b[at + 3].toInt() shr 4) and 0x3
        var p = at + 4
        if (afc == 2 || afc == 0) return
        if (afc == 3) p += 1 + (b[p].toInt() and 0xFF)
        val end = at + 188
        if (p >= end) return
        when {
            pid == 0 && start -> { // PAT
                p += 1 + (b[p].toInt() and 0xFF)
                // First program entry after the 8-byte table header.
                val e = p + 8
                if (e + 4 <= end) pmtPid = ((b[e + 2].toInt() and 0x1F) shl 8) or (b[e + 3].toInt() and 0xFF)
            }
            pid == pmtPid && start -> { // PMT
                p += 1 + (b[p].toInt() and 0xFF)
                val sectionLen = ((b[p + 1].toInt() and 0x0F) shl 8) or (b[p + 2].toInt() and 0xFF)
                val infoLen = ((b[p + 10].toInt() and 0x0F) shl 8) or (b[p + 11].toInt() and 0xFF)
                var e = p + 12 + infoLen
                val last = minOf(end, p + 3 + sectionLen - 4)
                while (e + 5 <= last) {
                    val type = b[e].toInt() and 0xFF
                    val epid = ((b[e + 1].toInt() and 0x1F) shl 8) or (b[e + 2].toInt() and 0xFF)
                    val esLen = ((b[e + 3].toInt() and 0x0F) shl 8) or (b[e + 4].toInt() and 0xFF)
                    val f = when (type) { 0x0F, 0x11 -> "aac"; 0x03, 0x04 -> "mp3"; else -> null }
                    if (f != null && audioPid < 0) { audioPid = epid; format = f }
                    e += 5 + esLen
                }
            }
            pid == audioPid -> {
                if (start) {
                    // PES header: 00 00 01, stream id, length (2), flags (2), header length.
                    if (p + 9 > end || b[p] != 0.toByte() || b[p + 1] != 0.toByte() || b[p + 2] != 1.toByte()) return
                    p += 9 + (b[p + 8].toInt() and 0xFF)
                }
                if (p < end) out.write(b, p, end - p)
            }
        }
    }
}

/** What's being recorded right now. */
data class RecordingState(
    /** Identifies one recording (so an old one never changes a newer one's state). */
    val token: Long,
    val stationId: String,
    val stationName: String,
    val startedAt: Long,
    val bytes: Long = 0,
    val fileName: String,
)

/** How a recording ended. Said once, when its file is closed: nothing is called saved before it is. */
sealed interface RecordingEnd {
    data class Saved(val fileName: String, /** pieces that were lost on the way */ val missing: Int = 0) : RecordingEnd
    /** It was stopped before any sound arrived: there is no file. */
    data object Nothing : RecordingEnd
    data class Failed(val why: String) : RecordingEnd

    companion object {
        fun of(name: String?, bytes: Long, finished: Boolean, error: String?, missing: Int): RecordingEnd = when {
            // (What had been saved until the station broke off is still a recording.)
            name != null && bytes > 0 && finished -> Saved(name, missing)
            error != null -> Failed(error)
            name != null && bytes > 0 -> Failed("couldn't save the file")
            else -> Nothing
        }
    }
}

/** A finished recording on the phone. */
data class Recording(val uri: Uri, val name: String, val sizeBytes: Long, val dateMs: Long, val durationMs: Long)

/**
 * Records a station to the phone's Music/OnAir folder, separately from playback
 * (so switching stations doesn't cut it). Continuous streams (MP3/AAC) are saved as they
 * arrive; HLS streams (Kan) are fetched segment by segment and turned into a plain .aac file.
 */
class StreamRecorder(private val context: Context, baseClient: OkHttpClient, private val userAgent: String, private val scope: CoroutineScope) {
    private val http = baseClient.newBuilder().readTimeout(30, TimeUnit.SECONDS).callTimeout(0, TimeUnit.SECONDS).build()
    private val _state = MutableStateFlow<RecordingState?>(null)
    val state: StateFlow<RecordingState?> = _state
    private val _ended = kotlinx.coroutines.channels.Channel<RecordingEnd>(4, kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
    /** How each recording ended, once its file is closed. */
    val ended: kotlinx.coroutines.flow.Flow<RecordingEnd> = _ended.receiveAsFlow()
    private val _saved = MutableStateFlow(0)
    /** Bumps whenever a recording is finished or deleted (lists refresh). */
    val version: StateFlow<Int> = _saved
    private var job: Job? = null
    @Volatile private var activeCall: okhttp3.Call? = null
    private val maxMs = 4 * 3600_000L
    /** Keeps the phone and Wi-Fi awake while recording (the player may be paused or on another station). */
    private val hold by lazy { WakeHold(context, "record") }

    init {
        // A recording cut off by a crash or a restart is left "pending" (hidden): finish or remove it.
        scope.launch(Dispatchers.IO) { runCatching { recoverPending() } }
    }

    private fun recoverPending() {
        if (Build.VERSION.SDK_INT == 29) { recoverPending29(); return }
        if (Build.VERSION.SDK_INT < 30) return
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val args = android.os.Bundle().apply {
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, "(${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ? OR ${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?)")
            putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf("$FOLDER%", "$OLD_FOLDER%"))
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_ONLY)
        }
        val found = mutableListOf<Pair<Uri, Long>>()
        context.contentResolver.query(collection, arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.SIZE), args, null)?.use { c ->
            while (c.moveToNext()) found += android.content.ContentUris.withAppendedId(collection, c.getLong(0)) to c.getLong(1)
        }
        for ((uri, listed) in found) {
            val size = runCatching { context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } }.getOrNull() ?: listed
            if (size > 16_000) context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            else context.contentResolver.delete(uri, null, null)
        }
        if (found.isNotEmpty()) { com.israeliradio.app.Diag.log("record", "recovered ${found.size} unfinished recording(s)"); _saved.value++ }
    }

    /** Android 10: the same, using the older way of listing unfinished files. */
    @Suppress("DEPRECATION")
    @android.annotation.SuppressLint("NewApi")
    private fun recoverPending29() {
        val collection = MediaStore.setIncludePending(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY))
        val found = mutableListOf<Pair<Uri, Long>>()
        context.contentResolver.query(
            collection, arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.SIZE),
            "${MediaStore.Audio.Media.IS_PENDING} = 1 AND (${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ? OR ${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?)",
            arrayOf("$FOLDER%", "$OLD_FOLDER%"), null,
        )?.use { c -> while (c.moveToNext()) found += android.content.ContentUris.withAppendedId(collection, c.getLong(0)) to c.getLong(1) }
        for ((uri, listed) in found) {
            if (listed > 16_000) context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            else context.contentResolver.delete(uri, null, null)
        }
        if (found.isNotEmpty()) { com.israeliradio.app.Diag.log("record", "recovered ${found.size} unfinished recording(s)"); _saved.value++ }
    }

    fun isRecording(stationId: String?) = stationId != null && _state.value?.stationId == stationId && job?.isActive == true

    @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun start(station: Station, url: String, displayName: String) {
        stop()
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm"))
        val base = "${displayName.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim()} $stamp"
        val token = System.nanoTime()
        val startedAt = System.currentTimeMillis()
        _state.value = RecordingState(token, station.id, displayName, startedAt, fileName = base)
        RecordingService.start(context)
        com.israeliradio.app.Diag.log("record", "start ${station.id} ${com.israeliradio.app.Diag.safeUrl(url)}")
        hold.hold(maxMs + 60_000L)
        job = scope.launch(Dispatchers.IO, kotlinx.coroutines.CoroutineStart.ATOMIC) { // (Atomic: stopped before it began, it still says how it ended.)
            var sink: Sink? = null
            var skipped = 0; var got = 0L; var error: String? = null
            val mine = { _state.value?.token == token }
            val timeUp = { System.currentTimeMillis() - startedAt > maxMs }
            val added = { n: Int -> got += n; if (mine()) _state.value = _state.value?.copy(bytes = (_state.value?.bytes ?: 0) + n) }
            val sinkFor = { ext: String, mime: String ->
                sink ?: open(base, ext, mime).also { s -> sink = s; if (mine()) _state.value = _state.value?.copy(fileName = s.name) }
            }
            try {
                // (Some links to HLS don't end in .m3u8: what comes back tells.)
                val hls = url.substringBefore('?').endsWith(".m3u8", true) || withContext(Dispatchers.IO) { isPlaylist(url) }
                if (hls) recordHls(url, timeUp, added, sinkFor) { skipped++ } else recordContinuous(url, timeUp, added, sinkFor)
            } catch (e: Exception) {
                if (e !is kotlinx.coroutines.CancellationException && currentCoroutineContext().isActive) {
                    error = e.message ?: e.javaClass.simpleName
                    com.israeliradio.app.Diag.log("record", "failed: $e")
                }
            } finally {
                val ok = sink?.finish() == true
                // A file without any sound in it isn't left behind.
                if (sink != null && got == 0L) sink?.discard()
                val end = RecordingEnd.of(sink?.name, got, ok, error, skipped)
                com.israeliradio.app.Diag.log("record", "stopped: " + when (end) {
                    is RecordingEnd.Saved -> if (end.missing > 0) "saved, ${end.missing} part(s) missing" else "saved"
                    is RecordingEnd.Nothing -> "nothing recorded"
                    is RecordingEnd.Failed -> "not saved (${end.why})"
                })
                if (end is RecordingEnd.Saved) _saved.value++
                _ended.trySend(end)
                // Only clear the state if it's still this recording's (a newer one may have started).
                if (mine()) hold.release()
                if (mine()) _state.value = null
            }
        }
    }

    /** The app closes: what was recorded is written to its end. */
    suspend fun finish() { val j = job; stop(); j?.join() }
    fun stop() {
        job?.cancel()
        job = null
        hold.release()
        // Abort the network read at once (a blocked read doesn't notice the coroutine being cancelled).
        activeCall?.cancel()
        _state.value = null
    }

    /** Runs [call] so that cancelling the coroutine also aborts the network read. */
    private fun <T> cancellable(call: okhttp3.Call, block: (okhttp3.Response) -> T): T {
        activeCall = call
        try { return call.execute().use(block) } finally { if (activeCall === call) activeCall = null }
    }

    /** The link leads to something the recorder can't save as sound (a web page, an unknown kind of file). */
    class NotSound : IOException("This station sends something that can't be recorded")

    private fun isPlaylist(url: String): Boolean = runCatching {
        cancellable(http.newCall(Request.Builder().url(url).header("User-Agent", userAgent).build())) { r ->
            val s = if (r.isSuccessful) r.body?.source() else null
            if (s == null) false
            else { s.request(64); String(s.buffer.clone().readByteArray(minOf(s.buffer.size, 64L)), Charsets.UTF_8).trimStart('\uFEFF', ' ', '\r', '\n').startsWith("#EXTM3U") }
        }
    }.getOrDefault(false)

    private suspend fun recordContinuous(url: String, timeUp: () -> Boolean, added: (Int) -> Unit, sinkFor: (String, String) -> Sink) {
        var failures = 0
        val me = currentCoroutineContext()[Job]
        // Reconnects when the stream drops (server restart, network change), up to a point.
        while (me?.isActive != false && !timeUp()) {
            try {
                // No "Icy-MetaData" header: the server then sends pure audio with no song titles mixed in.
                val call = http.newCall(Request.Builder().url(url).header("User-Agent", userAgent).build())
                cancellable(call) { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    val type = r.header("Content-Type").orEmpty().lowercase()
                    val input = java.io.BufferedInputStream(r.body?.byteStream() ?: throw IOException("empty"), 32 * 1024)
                    input.mark(8 * 1024); val head = ByteArray(4 * 1024); var h = 0
                    while (h < head.size) { val n = input.read(head, h, head.size - h); if (n < 0) break; h += n }
                    input.reset()
                    val (ext, mime) = soundKind(type, head.copyOf(h)) ?: throw NotSound()
                    val sink = sinkFor(ext, mime)
                    val buf = ByteArray(32 * 1024)
                    var got = 0L
                    while (me?.isActive != false && !timeUp()) {
                        val n = input.read(buf)
                        if (n < 0) break
                        sink.out.write(buf, 0, n)
                        added(n)
                        got += n
                        if (got > 64_000) failures = 0
                    }
                    // A server that answers and then closes at once counts as a failure.
                    if (got < 64_000) failures++
                }
            } catch (e: NotSound) { throw e } catch (e: IOException) {
                if (me?.isActive == false) return
                if (++failures > 10) throw e
                com.israeliradio.app.Diag.log("record", "stream dropped ($e), reconnecting")
            }
            if (me?.isActive == false || timeUp()) return
            if (failures > 10) throw IOException("The station keeps closing the stream")
            delay(2_000)
        }
    }

    private suspend fun recordHls(url: String, timeUp: () -> Boolean, added: (Int) -> Unit, sinkFor: (String, String) -> Sink, onSkip: () -> Unit = {}) {
        var playlist = url
        val extractor = TsAudioExtractor()
        var lastSeq = -1L
        var sink: Sink? = null
        var failures = 0
        while (currentCoroutineContext().isActive && !timeUp()) {
            val (finalUrl, text) = try { get(playlist).also { failures = 0 } } catch (e: IOException) {
                if (++failures > 10) throw e
                delay(3_000); continue
            }
            val lines = text.lines().map { it.trim() }
            // A master playlist: switch to the best audio variant.
            if (lines.any { it.startsWith("#EXT-X-STREAM-INF") }) {
                var best: String? = null; var bw = -1L
                lines.forEachIndexed { i, l ->
                    if (l.startsWith("#EXT-X-STREAM-INF")) {
                        val b = Regex("BANDWIDTH=(\\d+)").find(l)?.groupValues?.get(1)?.toLongOrNull() ?: 0
                        val next = lines.drop(i + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                        if (next != null && b > bw) { bw = b; best = next }
                    }
                }
                playlist = resolve(finalUrl, best ?: throw IOException("no variant"))
                continue
            }
            val target = lines.firstOrNull { it.startsWith("#EXT-X-TARGETDURATION") }?.substringAfter(':')?.toDoubleOrNull() ?: 4.0
            var seq = lines.firstOrNull { it.startsWith("#EXT-X-MEDIA-SEQUENCE") }?.substringAfter(':')?.trim()?.toLongOrNull() ?: 0L
            val segs = mutableListOf<Pair<Long, String>>()
            for (l in lines) {
                if (l.isEmpty() || l.startsWith("#")) continue
                segs += seq to resolve(finalUrl, l); seq++
            }
            // The server restarted its numbering: pick up at the live edge again.
            if (lastSeq >= 0 && segs.isNotEmpty() && segs.last().first < lastSeq) lastSeq = -1
            // Start at the live edge (last 2 segments), then take each new one once.
            val todo = if (lastSeq < 0) segs.takeLast(2) else segs.filter { it.first > lastSeq }
            for ((n, segUrl) in todo) {
                // Stopped: write nothing more.
                if (!currentCoroutineContext().isActive || timeUp()) return
                // One more try for a part that failed; then it is skipped (and counted).
                val bytes = try { getBytes(segUrl) } catch (e: IOException) {
                    if (!currentCoroutineContext().isActive) return
                    delay(500)
                    try { getBytes(segUrl) } catch (e2: IOException) {
                        if (!currentCoroutineContext().isActive) return
                        onSkip(); lastSeq = n; continue
                    }
                }
                val audio = ByteArrayOutputStream()
                val path = segUrl.substringBefore('?').lowercase()
                when {
                    path.endsWith(".ts") || (bytes.isNotEmpty() && bytes[0] == 0x47.toByte()) -> extractor.extract(bytes, audio)
                    path.endsWith(".aac") || path.endsWith(".mp3") -> audio.write(stripId3(bytes))
                    else -> throw IOException("This station's stream format can't be recorded")
                }
                val ext = extractor.format ?: if (path.endsWith(".mp3")) "mp3" else "aac"
                val s = sink ?: sinkFor(ext, if (ext == "mp3") "audio/mpeg" else "audio/aac").also { sink = it }
                audio.writeTo(s.out)
                added(audio.size())
                lastSeq = n
            }
            delay((target * 1000 / 2).toLong().coerceIn(1000, 6000))
        }
    }

    private fun resolve(base: String, ref: String): String = base.toHttpUrl().resolve(ref)?.toString() ?: ref

    // Both go through [cancellable], so Stop also aborts a download that's waiting on the network.
    private fun get(url: String): Pair<String, String> =
        cancellable(http.newCall(Request.Builder().url(url).header("User-Agent", userAgent).build())) { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            r.request.url.toString() to (r.body?.string() ?: "")
        }

    private fun getBytes(url: String): ByteArray =
        cancellable(http.newCall(Request.Builder().url(url).header("User-Agent", userAgent).build())) { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            r.body?.bytes() ?: ByteArray(0)
        }

    private fun stripId3(b: ByteArray): ByteArray {
        if (b.size < 10 || b[0] != 'I'.code.toByte() || b[1] != 'D'.code.toByte() || b[2] != '3'.code.toByte()) return b
        val size = ((b[6].toInt() and 0x7F) shl 21) or ((b[7].toInt() and 0x7F) shl 14) or ((b[8].toInt() and 0x7F) shl 7) or (b[9].toInt() and 0x7F)
        val skip = (10 + size).coerceAtMost(b.size)
        return b.copyOfRange(skip, b.size)
    }

    // ------------------------------------------------------------- files

    private inner class Sink(val out: OutputStream, val uri: Uri?, val file: File?, val name: String) {
        /** Closes the file and makes it visible to other apps; false if either failed. */
        fun finish(): Boolean {
            val closed = runCatching { out.flush(); out.close() }.isSuccess
            val u = uri
            val published = if (u != null && Build.VERSION.SDK_INT >= 29) {
                runCatching {
                    context.contentResolver.update(u, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null) > 0
                }.getOrDefault(false)
            } else true
            return closed && published
        }
        fun discard() { runCatching { if (uri != null) context.contentResolver.delete(uri, null, null) else file?.delete() } }
    }

    private fun open(base: String, ext: String, mime: String): Sink {
        val name = "$base.$ext"
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, name)
                put(MediaStore.Audio.Media.MIME_TYPE, mime)
                put(MediaStore.Audio.Media.RELATIVE_PATH, FOLDER)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                ?: throw IOException("Couldn't create the file")
            val out = context.contentResolver.openOutputStream(uri) ?: throw IOException("Couldn't open the file")
            return Sink(out.buffered(64 * 1024), uri, null, name)
        }
        val dir = File(context.getExternalFilesDir(android.os.Environment.DIRECTORY_MUSIC), "OnAir").apply { mkdirs() }
        var f = File(dir, name); var k = 2; while (f.exists()) f = File(dir, name.substringBeforeLast('.') + " (${k++})." + name.substringAfterLast('.'))
        return Sink(f.outputStream().buffered(64 * 1024), null, f, f.name)
    }

    /** Recordings made by this app, newest first. */
    suspend fun list(): List<Recording> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= 29) {
            val out = mutableListOf<Recording>()
            val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val cols = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.SIZE, MediaStore.Audio.Media.DATE_ADDED, MediaStore.Audio.Media.DURATION)
            context.contentResolver.query(
                collection, cols, "(${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ? OR ${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?) AND ${MediaStore.Audio.Media.IS_PENDING} = 0",
                arrayOf("$FOLDER%", "$OLD_FOLDER%"), "${MediaStore.Audio.Media.DATE_ADDED} DESC",
            )?.use { c ->
                while (c.moveToNext()) {
                    out += Recording(
                        uri = android.content.ContentUris.withAppendedId(collection, c.getLong(0)),
                        name = c.getString(1) ?: "",
                        sizeBytes = c.getLong(2),
                        dateMs = c.getLong(3) * 1000,
                        durationMs = c.getLong(4),
                    )
                }
            }
            out
        } else {
            listOf("OnAir", "Israeli Radio").flatMap { File(context.getExternalFilesDir(android.os.Environment.DIRECTORY_MUSIC), it).listFiles().orEmpty().toList() }
                .sortedByDescending { it.lastModified() }
                .map { Recording(Uri.fromFile(it), it.name, it.length(), it.lastModified(), 0) }
        }
    }

    suspend fun delete(r: Recording) = withContext(Dispatchers.IO) {
        runCatching {
            if (r.uri.scheme == "file") File(r.uri.path!!).delete() else context.contentResolver.delete(r.uri, null, null)
        }
        _saved.value++
    }

    companion object {
        /** File ending and type for what a station sends: by its first bytes, then by what the server says. Null: not sound. */
        fun soundKind(type: String, head: ByteArray): Pair<String, String>? {
            fun b(i: Int) = head.getOrNull(i)?.toInt()?.and(0xFF) ?: -1
            val text = String(head, 0, minOf(head.size, 400), Charsets.ISO_8859_1).trimStart()
            if (text.startsWith("<") || type.startsWith("text/html") || text.startsWith("#EXTM3U")) return null
            val aac = "aac" to "audio/aac"; val mp3 = "mp3" to "audio/mpeg"
            // A stream joined in the middle starts anywhere: look for two frames of a kind, one after the other.
            for (i in 0 until minOf(head.size - 7, 2_000)) if (b(i) == 0xFF) {
                if (b(i + 1) and 0xF6 == 0xF0) { val n = (b(i + 3) and 3 shl 11) or (b(i + 4) shl 3) or (b(i + 5) shr 5); if (n > 7 && b(i + n) == 0xFF && b(i + n + 1) and 0xF6 == 0xF0) return aac }
            }
            return when {
                text.startsWith("OggS") || "ogg" in type || "opus" in type -> "ogg" to "audio/ogg"
                text.startsWith("fLaC") || "flac" in type -> "flac" to "audio/flac"
                "aac" in type || "mp4a" in type -> aac
                text.startsWith("ID3") || "mpeg" in type || "mp3" in type -> mp3
                // Nothing said: MP3 frames, or it isn't known what this is.
                (0 until minOf(head.size - 4, 2_000)).any { i -> b(i) == 0xFF && b(i + 1) and 0xE0 == 0xE0 && b(i + 1) and 0x06 != 0 && b(i + 2) and 0xF0 !in listOf(0x00, 0xF0) && b(i + 2) and 0x0C != 0x0C } -> mp3
                else -> null
            }
        }

        const val FOLDER = "Music/OnAir/"
        /** Where recordings went before the app was renamed (still listed). */
        const val OLD_FOLDER = "Music/Israeli Radio/"

        /** A recording as something the player can play. */
        fun toStation(r: Recording): Station = Station(
            id = "rec:" + r.uri.toString(),
            name = r.name.substringBeforeLast('.'),
            streams = listOf(r.uri.toString()),
            kind = "recording",
            show = null,
            durationSec = (r.durationMs / 1000).toInt().takeIf { it > 0 },
        )
    }
}
