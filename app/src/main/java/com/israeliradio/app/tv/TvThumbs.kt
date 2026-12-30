package com.israeliradio.app.tv

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import android.os.SystemClock
import com.israeliradio.app.Diag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** A picture of what a channel showed at [at]. */
data class Thumb(val file: File, val at: Long)

/**
 * Small pictures of what is on, for the channels in sight. For each one the leanest version's newest
 * piece is fetched (a few hundred kilobytes) and its first picture kept. Only on Wi-Fi, a few at a
 * time, never again and again: a channel that fails is left alone for half an hour.
 *
 * Some services allow only one or two connections at a time, and a picture counts as one. So: one at
 * a time for each website, none from the website of a channel that is open, none during a channel
 * check, and a website that refuses is left alone altogether. The pictures stay in the cache folder
 * and are in no backup and no report.
 */
class TvThumbs(private val context: Context, http: OkHttpClient, private val repo: TvRepository, private val scope: CoroutineScope, private val isBox: Boolean, private val checking: () -> Boolean = { false }) {
    private val http = http.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()
    private val dir = File(context.cacheDir, "tv_thumbs")
    private val _pictures = MutableStateFlow<Map<String, Thumb>>(emptyMap())
    val pictures: StateFlow<Map<String, Thumb>> = _pictures.asStateFlow()

    /** Channels in sight → how many places show them, the newest last. */
    private val wanted = LinkedHashMap<String, Int>()
    /** Those only Home shows: renewed less often. */
    private val calm = HashSet<String>()
    private val failedAt = HashMap<String, Long>(); private val busy = HashMap<String, Job>()
    /** Websites pictures are being fetched from, by channel; and those that said no, with how often. */
    private val busyAt = HashMap<String, String>(); private val refused = java.util.concurrent.ConcurrentHashMap<String, Pair<Int, Long>>()
    /** The websites the open channel plays from: the one of its link, and those its pieces really come from. */
    private val playingAt: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())
    /** Its website is the one that is playing: not now. */
    private class Held : Exception()
    private var loop: Job? = null
    @Volatile private var playingSince = 0L
    private var loaded = false
    private var made = 0; private var failed = 0; private var bytes = 0L; private var toldAt = 0L

    /** Set while a channel is opening or playing. The box has decoders for one picture at a time; a phone goes on once the channel plays. */
    /** @param source the link that plays: its website is left in peace */
    fun channelOpened(c: TvChannel?, source: Int) { playingSince = SystemClock.elapsedRealtime(); playingAt.clear(); c?.sources?.getOrNull(source)?.url?.let { playingAt += TvGuide.siteOf(it) }; stopWork() }
    fun channelClosed() { playingSince = 0L; playingAt.clear() }
    /** A piece of the open channel came from this website (after any forwarding): it is left in peace too. */
    fun playsFrom(host: String) { if (playingSince > 0 && playingAt.add(TvGuide.siteOfHost(host))) { val s = TvGuide.siteOfHost(host); scope.launch(Dispatchers.Main.immediate) { busyAt.filterValues { it == s }.keys.toList().forEach { busyAt.remove(it); busy.remove(it)?.cancel() } } } }

    /** A channel came into sight (main thread). */
    fun show(id: String, calm: Boolean = false) { if (calm) this.calm += id else this.calm -= id; wanted[id] = (wanted.remove(id) ?: 0) + 1; start() }
    fun hide(id: String) { val n = (wanted[id] ?: return) - 1; if (n <= 0) { wanted.remove(id); busyAt.remove(id); busy.remove(id)?.cancel() } else wanted[id] = n; if (wanted.isEmpty()) stop() }

    private fun stopWork() { scope.launch(Dispatchers.Main.immediate) { drop() } }
    private fun stop() { loop?.cancel(); loop = null; drop(); tell() }
    private fun drop() { val l = busy.values.toList(); busy.clear(); busyAt.clear(); l.forEach { it.cancel() } }
    /** A website that refused: several times "not allowed", or once "too many". */
    private fun left(site: String, t: Long) = refused[site]?.let { (n, at) -> n >= 3 && at > t - LEAVE_ALONE_MS } == true

    private fun start() {
        if (loop?.isActive == true) return
        loop = scope.launch(Dispatchers.Main) {
            readOld()
            // A quick look past a list costs nothing.
            delay(300)
            while (true) {
                val now = System.currentTimeMillis(); val t = SystemClock.elapsedRealtime()
                val due = if (!repo.prefs.value.thumbnails) emptyList() else wanted.keys.filter { id -> id !in busy && (_pictures.value[id]?.at ?: 0) <= now - (if (id in calm) CALM_MS else FRESH_MS) && (failedAt[id] ?: Long.MIN_VALUE) <= t - LEAVE_ALONE_MS }
                // (Android is asked about the network only when there is something to do.)
                if (due.isEmpty() && busy.isEmpty()) { delay(1_000); continue }
                if (allowed()) {
                    for (id in due) {
                        if (busy.size >= limit()) break
                        val c = repo.find(id) ?: continue
                        val at = c.sources.getOrNull(repo.opens(c))?.takeIf { it.web == null }?.url?.let(TvGuide::siteOf) ?: continue
                        if (at in playingAt || at in busyAt.values || left(at, t)) continue
                        busyAt[id] = at
                        busy[id] = launch {
                            val fine = online()
                            try {
                                val f = make(c)
                                if (f != null) { made++; refused.remove(at); _pictures.update { it + (id to Thumb(f, System.currentTimeMillis())) } } else if (!fine || online()) { failed++; failedAt[id] = SystemClock.elapsedRealtime() } else delay(5_000)
                            } catch (_: Held) { // (Not its fault: once more in a minute.)
                                failedAt[id] = SystemClock.elapsedRealtime() - LEAVE_ALONE_MS + 60_000
                            } finally { if (busy[id] == coroutineContext[Job]) { busy.remove(id); busyAt.remove(id) } }
                        }
                    }
                } else { if (busy.isNotEmpty()) drop(); delay(3_000) }
                delay(250)
            }
        }
    }

    /** Pictures at a time: decoders are few, above all on a TV box. */
    private fun limit(): Int = if (isBox) 1 else if (playingSince > 0) 1 else minOf(2, decoders)
    private val decoders: Int by lazy {
        runCatching {
            android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder }.mapNotNull { i -> runCatching { i.getCapabilitiesForType("video/avc").maxSupportedInstances }.getOrNull() }.max()
        }.getOrDefault(2).let { (it - 1).coerceIn(1, 2) }
    }

    /** Tests only: the emulator's network counts as metered. */
    @Volatile var anyNetwork = false

    private fun allowed(): Boolean {
        if (!repo.prefs.value.thumbnails) return false
        if (checking()) return false
        val p = playingSince
        if (p > 0 && (isBox || SystemClock.elapsedRealtime() - p < 12_000)) return false
        if (context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true) return false
        if (anyNetwork) return true
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.getNetworkCapabilities(cm.activeNetwork ?: return false)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
    }

    private fun online(): Boolean = runCatching { context.getSystemService(ConnectivityManager::class.java).let { cm -> cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true } }.getOrDefault(true)

    private fun fileOf(id: String) = File(dir, M3uReader.hash(id) + ".jpg")

    /** The pictures of the last visit, until there are new ones; those of channels that are gone go too. */
    private suspend fun readOld() {
        if (loaded) return
        loaded = true; repo.awaitLoaded()
        val all = repo.all.value.ifEmpty { delay(500); repo.all.value }
        val old = withContext(Dispatchers.IO) {
            val names = all.associate { fileOf(it.id).name to it.id }
            dir.listFiles().orEmpty().mapNotNull { f -> val id = names[f.name]; if (id == null || f.lastModified() < System.currentTimeMillis() - 24 * 3600_000L) { f.delete(); null } else id to Thumb(f, f.lastModified()) }.toMap()
        }
        _pictures.update { old + it }
    }

    /** The lists changed: pictures of channels that are gone are deleted. */
    fun forgetGone() { scope.launch(Dispatchers.IO) {
        delay(1_500); val ids = repo.all.value.map { it.id }.toSet(); val names = ids.map { fileOf(it).name }.toSet()
        dir.listFiles()?.forEach { if (it.name !in names) it.delete() }
        _pictures.update { m -> m.filterKeys { it in ids } }
    } }

    fun clear() { scope.launch(Dispatchers.IO) { dir.deleteRecursively(); _pictures.value = emptyMap() } }

    // (Totals only: which channels were in sight is nobody's business.)
    private fun tell() { if (made + failed > 0 && SystemClock.elapsedRealtime() - toldAt > 60_000) { toldAt = SystemClock.elapsedRealtime(); Diag.log("tv", "thumbnails so far: $made made, $failed not possible, ${bytes / 1024} KB in all${if (made > 0) ", ${bytes / 1024 / made} KB each" else ""}") } }
    /** For the diagnostic report and the tests: pictures made, bytes used. */
    fun totals(): Pair<Int, Long> = made to bytes

    // ---------------------------------------------------------------- one picture

    private suspend fun make(c: TvChannel): File? {
        val s = c.sources.getOrNull(repo.opens(c))?.takeIf { it.web == null } ?: return null
        dir.mkdirs()
        val piece = File(dir, M3uReader.hash(c.id) + "-" + System.nanoTime().toString(36) + ".part")
        return try {
            val got = withCalls { calls -> val ok = try { fetchPiece(s, piece, calls) } catch (e: Exception) { false } finally { if (calls.stopped) piece.delete() }; if (!ok && calls.held) throw Held(); ok }
            if (!got) null else runInterruptible(Dispatchers.Default) { firstPicture(piece) }?.let { b ->
                val out = fileOf(c.id)
                withContext(Dispatchers.IO) { val tmp = File(out.path + ".tmp"); tmp.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }; tmp.renameTo(out) }
                out
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Held) { throw e } catch (e: Exception) { null } finally { piece.delete() }
    }

    private fun ask(url: String, s: TvSource, calls: Calls, range: String? = null): okhttp3.Response? {
        val req = Request.Builder().url(url).apply { s.userAgent?.let { header("User-Agent", it) }; s.referrer?.let { header("Referer", it) }; range?.let { header("Range", it) } }.build()
        calls.check()
        val r = calls.add(http.newCall(req)).execute()
        // (Forwarded to the website that is playing: not a second connection there.)
        if (r.isSuccessful) { if (TvGuide.siteOfHost(r.request.url.host) in playingAt) { calls.held = true; r.close(); return null }; return r }
        // A list that answers says nothing yet: its pieces may be refused. Only a finished picture clears the count.
        val site = TvGuide.siteOf(s.url); val n = when (r.code) { 429, 509 -> 3; in REFUSALS -> 1; else -> 0 }
        r.close()
        if (n > 0) refused.merge(site, n to SystemClock.elapsedRealtime()) { a, b -> (a.first + b.first) to b.second }
        return null
    }

    /** A small answer as text with the address it really came from, or null when it is no playlist; then its first bytes are already in [into]. */
    private fun playlist(url: String, s: TvSource, into: File?, calls: Calls): Pair<String, String>? = ask(url, s, calls)?.use { r ->
        val src = r.body?.source() ?: return null
        src.request(4 * 1024)
        val head = String(src.buffer.clone().readByteArray(minOf(src.buffer.size, 4 * 1024L)), Charsets.UTF_8)
        if (HlsText.isPlaylist(head)) { src.request(512 * 1024L); val b = src.buffer.clone().readByteArray(minOf(src.buffer.size, 512 * 1024L)); count(b.size.toLong()); return String(b, Charsets.UTF_8) to r.request.url.toString() }
        // One endless stream instead of a playlist: its beginning is enough.
        if (into != null && !HlsText.isWebPage(head, r.header("Content-Type"))) into.outputStream().use { copy(src.inputStream(), it, MAX_PIECE, calls) }
        null
    }

    private fun fetchPiece(s: TvSource, into: File, calls: Calls): Boolean {
        into.delete()
        val (first, base) = playlist(s.url, s, into, calls) ?: return into.length() > 10_000
        val (text, at) = if (HlsText.isMaster(first)) { val v = HlsText.leanest(HlsText.versions(first, base)) ?: return false; playlist(v.url, s, null, calls) ?: return false } else first to base
        val m = HlsText.media(text, at)
        if (m.locked) return false
        val p = m.pieces.lastOrNull() ?: return false
        val key = p.key?.let { k -> ask(k.url, s, calls)?.use { it.body?.bytes() }?.takeIf { it.size == 16 } ?: return false }
        into.outputStream().use { out ->
            p.init?.let { i -> part(i, s, calls)?.use { r -> copy(r.body!!.byteStream(), out, MAX_PIECE, calls) } ?: return false }
            part(p.part, s, calls)?.use { r ->
                if (HlsText.isWebPage("", r.header("Content-Type"))) return false
                val body = r.body!!.byteStream()
                if (key == null) copy(body, out, MAX_PIECE, calls)
                else {
                    val iv = p.key.iv?.removePrefix("0x")?.removePrefix("0X")?.padStart(32, '0')?.chunked(2)?.map { it.toInt(16).toByte() }?.toByteArray() ?: java.nio.ByteBuffer.allocate(16).putLong(0).putLong(p.number).array()
                    // (Cut off before the end there is no closing block to check: whole blocks only.)
                    val b = java.io.ByteArrayOutputStream().also { copy(body, it, MAX_PIECE, calls) }.toByteArray().let { it.copyOf(it.size / 16 * 16) }
                    out.write(Cipher.getInstance("AES/CBC/NoPadding").run { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv)); doFinal(b) })
                }
            } ?: return false
        }
        return into.length() > 1_000
    }

    private fun part(p: HlsText.Part, s: TvSource, calls: Calls) = ask(p.url, s, calls, if (p.length != null) "bytes=${p.from}-${p.from + minOf(p.length, MAX_PIECE.toLong()) - 1}" else null)?.takeIf { it.body != null }

    private fun copy(from: java.io.InputStream, to: java.io.OutputStream, most: Int, calls: Calls) {
        val b = ByteArray(32 * 1024); var n = 0
        while (n < most) { calls.check(); val k = from.read(b, 0, minOf(b.size, most - n)); if (k < 0) break; to.write(b, 0, k); n += k }
        count(n.toLong())
    }
    @Synchronized private fun count(n: Long) { bytes += n }

    private fun firstPicture(f: File): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(f.path)
            val b = (if (android.os.Build.VERSION.SDK_INT >= 27) runCatching { r.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, WIDTH, WIDTH * 9 / 16) }.getOrNull() else null) ?: r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
            if (b.width <= WIDTH) b else Bitmap.createScaledBitmap(b, WIDTH, (b.height * WIDTH / b.width).coerceAtLeast(1), true)
        } catch (e: RuntimeException) { null } finally { runCatching { r.release() } }
    }

    private companion object {
        const val WIDTH = 320
        const val MAX_PIECE = 1_200_000
        const val FRESH_MS = 4 * 60_000L
        const val CALM_MS = 15 * 60_000L
        const val LEAVE_ALONE_MS = 30 * 60_000L
    }
}
