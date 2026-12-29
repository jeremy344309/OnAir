package com.israeliradio.app.win

import com.israeliradio.app.tv.HlsText
import com.israeliradio.app.tv.REFUSALS
import com.israeliradio.app.tv.TvSource
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Stands between the player and a channel's website, inside this computer only: every request goes out from here with what the
 * list says to send, every answer is seen, and a "no" is taken for one: nothing more is asked after it. It also measures the
 * connection, and picks which of a channel's pictures is loaded.
 */
class Relay(base: OkHttpClient) {
    private val http = base.newBuilder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(0, TimeUnit.SECONDS).followRedirects(true).build()
    private val key = java.util.UUID.randomUUID().toString().replace("-", "")
    private val server: HttpServer by lazy { HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 32).apply { executor = Executors.newCachedThreadPool { r -> Thread(r, "relay").apply { isDaemon = true } }; createContext("/$key/") { answer(it) }; start() } }
    private val sessions = ConcurrentHashMap<String, Session>(); private var n = 0

    class Version(val url: String, val bandwidth: Int, val average: Int, val width: Int?, val height: Int?, val fps: Float?, val codecs: String?, val sound: String?, val line: String)
    class Sound(val group: String, val name: String?, val language: String?, val default: Boolean, val channels: String?, val url: String?)

    inner class Session internal constructor(val id: String, val source: TvSource, private val agent: String, /** the most lines worth having */ private val screen: Int, @Volatile var height: Int?, @Volatile var limit: Int?, /** bits a second, from before */ start: Long?) {
        /** The addresses behind the links; what wasn't asked for longest goes first (a list that is read again and again stays). */ internal val links: MutableMap<String, String> = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, String>(512, .75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, String>) = size > 40_000 }); @Volatile var closed = false
        @Volatile var refused: Int? = null; @Volatile var missing: Int? = null; @Volatile var waitMs = 0L
        @Volatile var versions: List<Version> = emptyList(); @Volatile var sounds: List<Sound> = emptyList(); @Volatile var now: Version? = null; @Volatile var isHls = false; /** the link the player knows the picture by, whichever is loaded behind it */ @Volatile internal var base: String? = null; internal val unfit: MutableSet<String> = ConcurrentHashMap.newKeySet()
        /** What the connection gives, in bits a second. */
        @Volatile var speed: Long? = start; @Volatile var measured = false
        /** Seconds the player has in hand (told by the engine). */
        @Volatile var ahead = 0.0
        @Volatile var bytes = 0L; @Volatile var onRefused: (Int) -> Unit = {}; @Volatile var onHost: (String) -> Unit = {}
        val pieces = java.util.ArrayDeque<Pair<Long, Double>>(); private val calls = java.util.Collections.synchronizedSet(HashSet<okhttp3.Call>())
        val link: String get() = local(source.url, "play" + ext(source.url, ".ts"))
        internal val port get() = server.address.port
        fun local(url: String, name: String): String { val k = Integer.toHexString(url.hashCode()) + Integer.toHexString(url.reversed().hashCode()); links[k] = url; return "http://127.0.0.1:$port/$key/$id/$k/$name" }

        fun ask(url: String, range: String?, use: (okhttp3.Response) -> Unit) {
            refused?.let { throw Refusal(it) }; if (closed) throw IOException("closed")
            val r = Request.Builder().url(url).header("User-Agent", source.userAgent ?: agent).apply { source.referrer?.let { header("Referer", it) }; if (range != null) header("Range", range) }.build(); val call = http.newCall(r); calls += call
            try { call.execute().use { a ->
                a.request.url.host.let(onHost)
                if (a.code in REFUSALS) { refused = a.code; calls.toList().forEach { it.cancel() }; onRefused(a.code); throw Refusal(a.code) }
                if (a.code == 429) waitMs = a.header("Retry-After")?.let { com.israeliradio.app.songinfo.PoliteGate.parseRetryAfter(it) } ?: 0
                if (!a.isSuccessful) { missing = a.code } else missing = null
                use(a)
            } } finally { calls -= call }
        }
        fun close() { closed = true; calls.toList().forEach { it.cancel() }; sessions.remove(id) }

        /** The picture to load: what you chose; else the best the connection carries and the window shows. */
        fun choose(list: List<Version>, cur: Version?): Version {
            val withPicture = list.filter { it.height != null || it.codecs?.contains(Regex("avc|hvc|hev|vp0?9|av01|mp4v")) != false }.ifEmpty { list }
            height?.let { h -> withPicture.filter { it.height == h }.maxByOrNull { it.bandwidth }?.let { return it } }
            val l = withPicture.filter { limit == null || (it.height ?: 0) <= limit!! }.ifEmpty { withPicture }.sortedBy { it.bandwidth }
            // (Nothing above the screen's own lines, unless there is nothing else.)
            val fits = l.filter { (it.height ?: 0) <= screen * 1.1 }.ifEmpty { l.take(1) }; val s = speed ?: 6_000_000L
            val best = fits.lastOrNull { it.bandwidth <= s * .7 } ?: fits.first()
            if (cur == null || cur !in list) return best
            return if (best.bandwidth > cur.bandwidth) (if (ahead >= 7) best else cur) else if (best.bandwidth < cur.bandwidth && (ahead < 6 || cur.bandwidth > s * .95)) best else cur
        }
        fun took(b: Long, ns: Long) { if (b < 60_000 || ns < 1_000_000) return; val v = b * 8_000_000_000L / ns; speed = speed?.takeIf { measured }?.let { (it * 6 + v * 4) / 10 } ?: v; measured = true }
    }
    class Refusal(val code: Int) : IOException("HTTP $code")

    fun open(source: TvSource, agent: String, screen: Int, height: Int?, limit: Int?, speed: Long?): Session = Session((++n).toString(), source, agent, screen, height, limit, speed).also { server; sessions[it.id] = it }

    private fun ext(u: String, other: String): String { val e = u.substringBefore('?').substringBefore('#').substringAfterLast('/').substringAfterLast('.', "").lowercase(); return if (e in KINDS) ".$e" else other }
    private fun answer(x: HttpExchange) {
        val p = x.requestURI.path.split('/'); val s = sessions[p.getOrNull(2)]; val url = s?.links?.get(p.getOrNull(3))
        try {
            if (s == null || url == null) { x.sendResponseHeaders(404, -1); return }
            val main = url == s.base; s.ask(if (main) s.now?.url ?: url else url, x.requestHeaders.getFirst("Range")) { r ->
                if (main && !r.isSuccessful && s.now?.url != url) s.now = s.versions.firstOrNull { it.url == url }
                if (!r.isSuccessful) { x.sendResponseHeaders(r.code, -1); return@ask }
                val body = r.body!!; val src = body.source(); val type = r.header("Content-Type").orEmpty()
                src.request(16); val head = src.buffer.clone().readByteArray(minOf(16, src.buffer.size)).toString(Charsets.UTF_8)
                if (HlsText.isPlaylist(head)) { src.request(4_000_000); playlist(x, s, src.buffer.clone().readUtf8(), r.request.url.toString(), main); return@ask }
                if (type.contains("text/html", true)) { src.request(300); if (HlsText.isWebPage(src.buffer.clone().readByteArray(minOf(300, src.buffer.size)).toString(Charsets.UTF_8), type)) { s.missing = 404; x.sendResponseHeaders(404, -1); return@ask } }
                val len = body.contentLength(); r.header("Content-Range")?.let { x.responseHeaders.set("Content-Range", it) }; x.responseHeaders.set("Content-Type", type.ifEmpty { "application/octet-stream" }); x.sendResponseHeaders(if (r.code == 206) 206 else 200, if (len > 0) len else 0)
                val out = x.responseBody; val b = ByteArray(64 * 1024); val input = src.inputStream(); var total = 0L; var spent = 0L
                while (!s.closed) { val t = System.nanoTime(); val k = input.read(b); spent += System.nanoTime() - t; if (k < 0) break; total += k; s.bytes += k; out.write(b, 0, k); if (total > 512 * 1024 && len <= 0 && total < 640 * 1024) out.flush() }
                if (len > 0 || s.isHls) s.took(total, spent)
            }
        } catch (e: Refusal) { runCatching { x.sendResponseHeaders(e.code, -1) } } catch (e: IOException) { runCatching { x.sendResponseHeaders(502, -1) } } catch (e: RuntimeException) { runCatching { x.sendResponseHeaders(500, -1) } } finally { x.close() }
    }

    private fun playlist(x: HttpExchange, s: Session, text: String, at: String, main: Boolean) {
        s.isHls = true
        val out = if (HlsText.isMaster(text)) master(s, text, at) else media(s, text, at, main)
        val b = out.toByteArray(); x.responseHeaders.set("Content-Type", "application/vnd.apple.mpegurl"); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.write(b)
    }
    private fun attr(l: String, n: String) = Regex("(?:^|[:,])$n=(\"[^\"]*\"|[^,]*)").find(l)?.groupValues?.get(1)?.trim('"')?.ifEmpty { null }
    private fun uri(s: Session, l: String, at: String, kind: String) = Regex("URI=\"([^\"]*)\"").replace(l) { m -> HlsText.resolve(at, m.groupValues[1])?.takeIf { it.startsWith("http") }?.let { "URI=\"${s.local(it, "x" + ext(it, kind))}\"" } ?: m.value }

    /** Only the chosen picture, with the sounds and subtitles that belong to it. */
    private fun master(s: Session, text: String, at: String): String {
        val ls = text.lines().map { it.trim() }.filter { it.isNotEmpty() }; val vs = ArrayList<Version>(); val media = ArrayList<String>(); val head = ArrayList<String>(); var inf: String? = null
        for (l in ls) when {
            l.startsWith("#EXT-X-STREAM-INF") -> inf = l; l.startsWith("#EXT-X-MEDIA:") -> media += l; l.startsWith("#EXT-X-I-FRAME") || l.startsWith("#EXT-X-SESSION") -> Unit
            l.startsWith("#") -> head += l
            inf != null -> { val i = inf; inf = null; HlsText.resolve(at, l)?.let { u -> val res = attr(i, "RESOLUTION"); val bw = attr(i, "BANDWIDTH")?.toIntOrNull() ?: 0; vs += Version(u, bw, attr(i, "AVERAGE-BANDWIDTH")?.toIntOrNull() ?: bw, res?.substringBefore('x')?.toIntOrNull(), res?.substringAfter('x', "")?.toIntOrNull(), attr(i, "FRAME-RATE")?.toFloatOrNull(), attr(i, "CODECS"), attr(i, "AUDIO"), i) } }
        }
        if (vs.isEmpty()) throw IOException("empty playlist")
        s.versions = vs; s.sounds = media.filter { attr(it, "TYPE") == "AUDIO" }.map { Sound(attr(it, "GROUP-ID").orEmpty(), attr(it, "NAME"), attr(it, "LANGUAGE"), attr(it, "DEFAULT") == "YES", attr(it, "CHANNELS"), attr(it, "URI")) }
        val v = s.choose(vs, null); s.now = v; s.base = v.url; s.unfit.clear(); val group = v.sound
        // (All groups of sounds stay, each marked with its name: the engine picks the best of them.)
        return (head.ifEmpty { listOf("#EXTM3U") } + media.filter { attr(it, "TYPE") != "CLOSED-CAPTIONS" }.map { l -> if (attr(l, "TYPE") == "AUDIO" && group != null) uri(s, l.replace("GROUP-ID=\"${attr(l, "GROUP-ID")}\"", "GROUP-ID=\"$group\"").let { x -> if (attr(l, "GROUP-ID") != group) x.replace("DEFAULT=YES", "DEFAULT=NO") else x }, at, ".m3u8") else uri(s, l, at, ".m3u8") } + v.line.replace(Regex(",?CLOSED-CAPTIONS=[^,]*"), "") + s.local(v.url, "v.m3u8")).joinToString("\n") + "\n"
    }

    /** The pieces of now. While it plays, this is also where another picture is chosen, when its pieces fit onto these. */
    private fun media(s: Session, text: String, at: String, main: Boolean): String {
        var t = text; var from = at; val cur = s.now
        if (main && cur != null && s.versions.size > 1) {
            val v = s.choose(s.versions.filter { it === cur || it.url !in s.unfit }, cur)
            if (v !== cur && v.sound == cur.sound && v.codecs?.substringBefore('.')?.take(4) == cur.codecs?.substringBefore('.')?.take(4)) runCatching {
                s.ask(v.url, null) { r -> if (r.isSuccessful) { val o = r.body!!.string(); if (fits(text, o)) { t = o; from = r.request.url.toString(); s.now = v; com.israeliradio.app.Diag.log("tv", "picture ${cur.height ?: "?"}p → ${v.height ?: "?"}p (${(s.speed ?: 0) / 100_000 / 10.0} Mbit/s, ${s.ahead.toInt()} s in hand)") } else s.unfit += v.url } else s.unfit += v.url }
            }
        }
        val sb = StringBuilder(); for (l0 in t.lineSequence()) { val l = l0.trim(); if (l.isEmpty()) continue
            if (l.startsWith("#EXT-X-KEY") || l.startsWith("#EXT-X-MAP") || l.startsWith("#EXT-X-PART:") || l.startsWith("#EXT-X-MEDIA:")) sb.append(uri(s, l, from, ".bin")) else if (l.startsWith("#")) sb.append(l)
            else HlsText.resolve(from, l)?.let { u -> sb.append(if (u.startsWith("http")) s.local(u, "p" + ext(u, ".ts")) else u) }
            sb.append('\n') }
        return sb.toString()
    }
    /** The pieces have the same numbers and lengths, and are of the kind that can follow each other. */
    private fun fits(a: String, b: String): Boolean {
        if (HlsText.isMaster(b) || a.contains("#EXT-X-MAP") || b.contains("#EXT-X-MAP") || a.contains("#EXT-X-ENDLIST") || a.contains("#EXT-X-BYTERANGE")) return false
        fun num(t: String, k: String) = Regex("#$k:(\\d+)").find(t)?.groupValues?.get(1)?.toLong()
        fun len(t: String) = Regex("#EXTINF:([\\d.]+)").findAll(t).map { it.groupValues[1].toDouble() }.toList()
        val x = len(a); val y = len(b); val m = num(a, "EXT-X-MEDIA-SEQUENCE") ?: 0; val k = num(b, "EXT-X-MEDIA-SEQUENCE") ?: 0
        if (x.isEmpty() || y.isEmpty() || num(a, "EXT-X-TARGETDURATION") != num(b, "EXT-X-TARGETDURATION") || kotlin.math.abs(m - k) > 1) return false
        val o = (k - m).toInt(); return y.indices.all { i -> x.getOrNull(i + o)?.let { kotlin.math.abs(it - y[i]) < .35 } ?: true } && a.contains("DISCONTINUITY") == b.contains("DISCONTINUITY")
    }
    private companion object { val KINDS = setOf("m3u8", "ts", "aac", "mp4", "m4s", "m4a", "m4v", "mp3", "ac3", "ec3", "vtt", "webvtt", "cmfv", "cmfa", "key", "mkv", "flv", "mpg", "mpeg", "ogg") }
}
