package com.israeliradio.app.win

import org.bytedeco.ffmpeg.avcodec.AVCodecContext
import org.bytedeco.ffmpeg.avcodec.AVPacket
import org.bytedeco.ffmpeg.avformat.AVFormatContext
import org.bytedeco.ffmpeg.avformat.AVIOInterruptCB
import org.bytedeco.ffmpeg.avutil.AVChannelLayout
import org.bytedeco.ffmpeg.avutil.AVDictionary
import org.bytedeco.ffmpeg.avutil.AVFrame
import org.bytedeco.ffmpeg.avutil.AVRational
import org.bytedeco.ffmpeg.global.avcodec
import org.bytedeco.ffmpeg.global.avformat
import org.bytedeco.ffmpeg.global.avutil
import org.bytedeco.ffmpeg.global.swresample
import org.bytedeco.ffmpeg.global.swscale
import org.bytedeco.ffmpeg.swresample.SwrContext
import org.bytedeco.javacpp.BytePointer
import org.bytedeco.javacpp.DoublePointer
import org.bytedeco.javacpp.Pointer
import org.bytedeco.javacpp.PointerPointer
import java.io.IOException

/** What went wrong with a stream or a file. [http] is the server's answer, when that was the trouble. */
class AvException(message: String, val code: Int, val http: Int? = null) : IOException(message) {
    val ended: Boolean get() = code == avutil.AVERROR_EOF
    val noConnection: Boolean get() = http == null && (code == avutil.AVERROR_EIO() || code == -110 || code == -138 || code in setOf(-10060, -10061, -10050, -10051, -10064, -10065) || CONNECTION.any { it in message.orEmpty().lowercase() })
    /** The server says no; asking again wouldn't be right. */
    val refused: Boolean get() = http == 401 || http == 403 || http == 451
    private companion object { val CONNECTION = listOf("connection", "network", "unreachable", "host", "timed out", "resolve", "i/o error", "10060", "10061") }
}

/** What a stream or file says about its sound. */
class SoundFacts(val codec: String?, val profile: String?, val rate: Int, val channels: Int, val bitrate: Long, val bits: Int)

/**
 * Opens a stream or a file and gives its sound as 16-bit samples, a piece at a time, to whoever asks for it:
 * nothing runs ahead by itself. Everything on one thread except [stop].
 */
class AvInput(val link: String, private val options: Map<String, String> = emptyMap(), private val most: Long = 25_000_000_000L) : AutoCloseable {
    @Volatile private var stopped = false; @Volatile private var since = System.nanoTime()
    /** (Kept here: the library calls it, and Java must not throw it away.) */
    private val interrupt = object : AVIOInterruptCB.Callback_Pointer() { override fun call(opaque: Pointer?): Int = if (stopped || System.nanoTime() - since > most) 1 else 0 }
    private var f: AVFormatContext? = null; private var codec: AVCodecContext? = null; private var swr: SwrContext? = null
    private val pkt: AVPacket = avcodec.av_packet_alloc(); private val frame: AVFrame = avutil.av_frame_alloc()
    var audio = -1; private set
    var rate = 0; private set; var channels = 2; private set
    var facts: SoundFacts? = null; private set
    /** Seconds; 0 when it has no end. */
    var seconds = 0.0; private set
    private var out: BytePointer? = null; private var room = 0; private var drained = false
    /** Where the sound handed out last begins, in milliseconds. */
    var at = 0L; private set
    /** How long one network read may take. */
    fun stop() { stopped = true }
    private fun busy() { since = System.nanoTime() }

    fun open(): AvInput {
        busy(); val c = avformat.avformat_alloc_context(); val cb = AVIOInterruptCB(); cb.callback(interrupt); c.interrupt_callback(cb)
        val d = AVDictionary(null as Pointer?)
        for ((k, v) in options) avutil.av_dict_set(d, k, v, 0)
        val r = avformat.avformat_open_input(c, link, null, d); avutil.av_dict_free(d)
        if (r < 0) { val e = failure(r); close(); throw e }
        f = c; busy(); avformat.avformat_find_stream_info(c, null as AVDictionary?).let { if (it < 0) { val e = failure(it); close(); throw e } }
        seconds = c.duration().let { if (it == avutil.AV_NOPTS_VALUE || it <= 0) 0.0 else it / 1e6 }
        return this
    }
    private fun failure(r: Int): AvException {
        val http = HTTP[r]; val b = ByteArray(256); avutil.av_strerror(r, b, 256L); val t = String(b, 0, b.indexOf(0).coerceAtLeast(0))
        return AvException(if (stopped) "stopped" else if (http != null) "HTTP $http" else t, r, http)
    }

    /** Begins with the sound; [to]: the sample rate wanted (0: as it is) with one or two channels (0: as many as there are, at most two). */
    fun sound(to: Int = 0, ch: Int = 0): AvInput {
        val c = f ?: error("not open"); val i = avformat.av_find_best_stream(c, avutil.AVMEDIA_TYPE_AUDIO, -1, -1, null as org.bytedeco.ffmpeg.avcodec.AVCodec?, 0); if (i < 0) throw AvException("no sound in it", i)
        val par = c.streams(i).codecpar(); val dec = avcodec.avcodec_find_decoder(par.codec_id()) ?: throw AvException("unknown kind of sound", -1)
        val x = avcodec.avcodec_alloc_context3(dec); codec = x; avcodec.avcodec_parameters_to_context(x, par); x.pkt_timebase(c.streams(i).time_base()); x.thread_count(1); avcodec.avcodec_open2(x, dec, null as AVDictionary?).let { if (it < 0) throw failure(it) }
        for (k in 0 until c.nb_streams()) if (k != i) c.streams(k).discard(if (c.streams(k).codecpar().codec_type() == avutil.AVMEDIA_TYPE_DATA) avcodec.AVDISCARD_DEFAULT else avcodec.AVDISCARD_ALL)
        val most = if (to == 0 && par.sample_rate() > 192_000) 96_000 else to; audio = i; wantRate = most; wantCh = ch; drained = false
        val name = avcodec.avcodec_get_name(par.codec_id())?.string; val prof = avcodec.avcodec_profile_name(par.codec_id(), par.profile())?.string
        facts = SoundFacts(name, prof, par.sample_rate(), par.ch_layout().nb_channels(), par.bit_rate().takeIf { it > 0 } ?: c.bit_rate(), par.bits_per_raw_sample().takeIf { it > 0 } ?: par.bits_per_coded_sample())
        rate = if (most > 0) most else par.sample_rate(); channels = if (ch > 0) ch else par.ch_layout().nb_channels().coerceIn(1, 2)
        return this
    }
    private var wantRate = 0; private var wantCh = 0; private var inRate = 0; private var inFmt = -1; private var inCh = 0

    /** The next piece of sound, interleaved; null at the end. [bytes]: told how much was read. A stream's title comes through [title]. */
    fun next(): ShortArray? {
        val c = f ?: return null; val x = codec ?: return null
        while (true) {
            val r = avcodec.avcodec_receive_frame(x, frame)
            if (r == 0) { val s = convert(); avutil.av_frame_unref(frame); if (s.isNotEmpty()) return s; continue }
            if (r == avutil.AVERROR_EOF) return null
            if (drained) return null
            busy(); val n = avformat.av_read_frame(c, pkt)
            if (n == avutil.AVERROR_EOF) { drained = true; avcodec.avcodec_send_packet(x, null as AVPacket?); continue }
            if (n < 0) { if (n == avutil.AVERROR_EAGAIN()) continue; throw failure(n) }
            read += pkt.size()
            if (pkt.stream_index() == audio) avcodec.avcodec_send_packet(x, pkt) else other()
            avcodec.av_packet_unref(pkt); icy()
        }
    }
    /** Bytes of sound (and what comes with it) so far. */
    @Volatile var read = 0L; private set
    var title: ((String) -> Unit)? = null; private var lastIcy: String? = null
    private fun option(name: String): ByteArray? { val pb = f?.pb() ?: return null; val v = PointerPointer<BytePointer>(1L); v.put(0L, null as Pointer?); try { val p = BytePointer(null as Pointer?); if (avutil.av_opt_get(pb, name, avutil.AV_OPT_SEARCH_CHILDREN, p) < 0 || p.isNull) return null; val s = p.stringBytes; avutil.av_free(p); return s } finally { v.close() } }
    /** What the server says about the stream: "icy-name: …" */
    fun headers(): Map<String, String> = runCatching { option("icy_metadata_headers")?.let { text(it) }?.lines()?.mapNotNull { l -> l.indexOf(':').takeIf { it > 0 }?.let { l.substring(0, it).trim().lowercase() to l.substring(it + 1).trim() } }?.toMap() }.getOrNull().orEmpty()
    fun mime(): String? = runCatching { option("mime_type")?.let { text(it) }?.takeIf { it.isNotBlank() } }.getOrNull()
    /** (Asked of the library once a second: the station sends a new one only now and then.) */
    private var asked = 0L
    private fun icy() {
        val say = title ?: return; val now = System.nanoTime(); if (now - asked < 700_000_000L) return; asked = now
        val b = runCatching { option("icy_metadata_packet") }.getOrNull() ?: return; val t = text(b); if (t == lastIcy || t.isBlank()) return; lastIcy = t
        Regex("(?s)StreamTitle='(.*?)';").find(t + ";")?.groupValues?.get(1)?.let(say)
    }
    /** Titles inside a stream of small files (ID3 between the sound). */
    private fun other() { val say = title ?: return; val s = f!!.streams(pkt.stream_index()); if (s.codecpar().codec_type() != avutil.AVMEDIA_TYPE_DATA || pkt.size() < 20) return; val b = ByteArray(pkt.size()); pkt.data().get(b); Id3.titleOf(b)?.let(say) }

    private fun convert(): ShortArray {
        val ch = frame.ch_layout().nb_channels(); val r = frame.sample_rate(); val fmt = frame.format()
        if (swr == null || r != inRate || fmt != inFmt || ch != inCh) {
            swr?.let { swresample.swr_free(it) }; swr = null; inRate = r; inFmt = fmt; inCh = ch
            if (wantRate == 0) rate = r; if (wantCh == 0) channels = ch.coerceIn(1, 2)
            val to = AVChannelLayout(); avutil.av_channel_layout_default(to, channels); val from = AVChannelLayout(); if (frame.ch_layout().order() == avutil.AV_CHANNEL_ORDER_UNSPEC) avutil.av_channel_layout_default(from, ch) else avutil.av_channel_layout_copy(from, frame.ch_layout())
            val s = SwrContext(null as Pointer?); val e = swresample.swr_alloc_set_opts2(s, to, avutil.AV_SAMPLE_FMT_S16, rate, from, fmt, r, 0, null as Pointer?); if (e < 0) throw failure(e)
            swresample.swr_init(s).let { if (it < 0) throw failure(it) }; swr = s
        }
        val pts = frame.best_effort_timestamp(); if (pts != avutil.AV_NOPTS_VALUE) at = (pts * avutil.av_q2d(f!!.streams(audio).time_base()) * 1000).toLong() - start
        val n = swresample.swr_get_out_samples(swr, frame.nb_samples()).coerceAtLeast(0); val need = n * channels * 2; if (need == 0) return ShortArray(0)
        if (room < need) { out?.close(); out = BytePointer(need.toLong()); room = need }
        val got = swresample.swr_convert(swr, PointerPointer<BytePointer>(1L).also { it.put(0L, out) }, n, frame.extended_data(), frame.nb_samples()); if (got <= 0) return ShortArray(0)
        val a = ShortArray(got * channels); out!!.position(0).limit((got * channels * 2).toLong()).asByteBuffer().order(java.nio.ByteOrder.nativeOrder()).asShortBuffer().get(a); out!!.limit(room.toLong()); return a
    }
    private val start: Long by lazy { val s = f!!.streams(audio).start_time(); if (s == avutil.AV_NOPTS_VALUE) 0L else (s * avutil.av_q2d(f!!.streams(audio).time_base()) * 1000).toLong() }

    fun seek(ms: Long): Boolean {
        val c = f ?: return false; busy(); val t = ms * 1000 + (c.start_time().takeIf { it != avutil.AV_NOPTS_VALUE } ?: 0L)
        val r = avformat.avformat_seek_file(c, -1, Long.MIN_VALUE, t, t, 0).let { if (it < 0) avformat.av_seek_frame(c, -1, t, avformat.AVSEEK_FLAG_BACKWARD) else it }; if (r < 0) return false
        codec?.let { avcodec.avcodec_flush_buffers(it) }; drained = false; at = ms; return true
    }

    /** Every word the file says about itself, with the sound's own. */
    fun tags(): Map<String, String> {
        val m = LinkedHashMap<String, String>(); val c = f ?: return m
        fun read(d: AVDictionary?) { var e: org.bytedeco.ffmpeg.avutil.AVDictionaryEntry? = null; while (true) { e = avutil.av_dict_get(d ?: return, "", e, avutil.AV_DICT_IGNORE_SUFFIX) ?: return; if (e.isNull) return; val v = e.value()?.let { text(it.stringBytes) }?.trim().orEmpty(); if (v.isNotEmpty()) m.putIfAbsent(e.key().string.lowercase(), v) } }
        read(c.metadata()); for (i in 0 until c.nb_streams()) if (c.streams(i).codecpar().codec_type() == avutil.AVMEDIA_TYPE_AUDIO) read(c.streams(i).metadata()); return m
    }
    /** The picture inside a music file. */
    fun cover(): ByteArray? { val c = f ?: return null; for (i in 0 until c.nb_streams()) { val s = c.streams(i); if (s.disposition() and avformat.AV_DISPOSITION_ATTACHED_PIC != 0) { val p = s.attached_pic(); if (p.size() in 1..8_000_000) return ByteArray(p.size()).also { p.data().get(it) } } }; return null }
    val container: String? get() = f?.iformat()?.name()?.string
    val hasPicture: Boolean get() = f?.let { c -> (0 until c.nb_streams()).any { c.streams(it).codecpar().codec_type() == avutil.AVMEDIA_TYPE_VIDEO && c.streams(it).disposition() and avformat.AV_DISPOSITION_ATTACHED_PIC == 0 } } == true

    /** One picture of a video near [ms], at most [w] wide: its dots from the top row down. */
    fun picture(ms: Long, w: Int): Triple<IntArray, Int, Int>? {
        val c = f ?: return null; val i = avformat.av_find_best_stream(c, avutil.AVMEDIA_TYPE_VIDEO, -1, -1, null as org.bytedeco.ffmpeg.avcodec.AVCodec?, 0); if (i < 0) return null
        val par = c.streams(i).codecpar(); val dec = avcodec.avcodec_find_decoder(par.codec_id()) ?: return null; val x = avcodec.avcodec_alloc_context3(dec)
        try {
            avcodec.avcodec_parameters_to_context(x, par); x.thread_count(2); if (avcodec.avcodec_open2(x, dec, null as AVDictionary?) < 0) return null
            if (ms > 0) seek(ms); var tries = 0; var end = false
            while (tries++ < 3_000) {
                val r = avcodec.avcodec_receive_frame(x, frame)
                if (r == 0) {
                    // (A picture that begins in the middle is broken: the next whole one.)
                    if (frame.flags() and 1 != 0 && tries < 400) { avutil.av_frame_unref(frame); continue }
                    try { return dots(w) } finally { avutil.av_frame_unref(frame) }
                }
                if (r == avutil.AVERROR_EOF || end && r < 0) return null
                busy(); if (avformat.av_read_frame(c, pkt) < 0) { end = true; avcodec.avcodec_send_packet(x, null as AVPacket?); continue }
                if (pkt.stream_index() == i) avcodec.avcodec_send_packet(x, pkt); avcodec.av_packet_unref(pkt)
            }
            return null
        } finally { avcodec.avcodec_free_context(x) }
    }
    private fun dots(most: Int): Triple<IntArray, Int, Int>? {
        val sar: AVRational = frame.sample_aspect_ratio(); val wide = if (sar.num() > 0 && sar.den() > 0) frame.width() * sar.num().toDouble() / sar.den() else frame.width().toDouble(); if (frame.width() <= 0 || frame.height() <= 0) return null
        val w = minOf(most.toDouble(), wide).toInt().coerceAtLeast(2); val h = (w / wide * frame.height()).toInt().coerceAtLeast(2)
        val s = swscale.sws_getContext(frame.width(), frame.height(), frame.format(), w, h, avutil.AV_PIX_FMT_BGRA, swscale.SWS_AREA, null, null, null as DoublePointer?) ?: return null
        val b = BytePointer((w * h * 4 + 64).toLong()); try {
            val ls = org.bytedeco.javacpp.IntPointer(4L); ls.put(0L, w * 4); val pp = PointerPointer<BytePointer>(4L); pp.put(0L, b)
            swscale.sws_scale(s, frame.data(), frame.linesize(), 0, frame.height(), pp, ls)
            val px = IntArray(w * h); b.asByteBuffer().order(java.nio.ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(px); for (k in px.indices) px[k] = px[k] or (0xFF shl 24); return Triple(px, w, h)
        } finally { b.close(); swscale.sws_freeContext(s) }
    }

    override fun close() {
        stopped = true; codec?.let { avcodec.avcodec_free_context(it) }; codec = null; swr?.let { swresample.swr_free(it) }; swr = null
        f?.let { avformat.avformat_close_input(it) }; f = null; avcodec.av_packet_free(pkt); avutil.av_frame_free(frame); out?.close(); out = null; interrupt.close()
    }

    companion object {
        init { runCatching { avutil.av_log_set_level(avutil.AV_LOG_QUIET); avformat.avformat_network_init() } }
        private fun tag(a: Int, b: Char, c: Char, d: Char) = -(a or (b.code shl 8) or (c.code shl 16) or (d.code shl 24))
        private val HTTP = mapOf(tag(0xF8, '4', '0', '0') to 400, tag(0xF8, '4', '0', '1') to 401, tag(0xF8, '4', '0', '3') to 403, tag(0xF8, '4', '0', '4') to 404, tag(0xF8, '4', '2', '9') to 429, tag(0xF8, '4', 'X', 'X') to 499, tag(0xF8, '5', 'X', 'X') to 500)
        private val STRICT = ThreadLocal.withInitial { Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT) }
        /** Letters as the station or file wrote them: UTF-8, else the old Hebrew ones when they look like Hebrew, else western. */
        fun text(b: ByteArray): String = runCatching { STRICT.get().reset().decode(java.nio.ByteBuffer.wrap(b)).toString() }.getOrElse {
            val high = b.count { it.toInt() and 0xFF >= 0x80 }; val he = b.count { (it.toInt() and 0xFF) in 0xE0..0xFA }; if (high > 0 && he * 10 >= high * 9) String(b, charset("windows-1255")) else String(b, Charsets.ISO_8859_1) }
        /** A link as the library wants it: files by their path. */
        fun linkOf(s: String): String = if (s.startsWith("content:") || s.startsWith("file:")) android.net.Uri.parse(s).toFile()?.absolutePath?.let { "file:$it" } ?: s else s
    }
}

/** The few things asked of ID3 between pieces of a stream. */
object Id3 {
    /** "Artist - Title" from its TIT2 and TPE1. */
    fun titleOf(b: ByteArray): String? = runCatching {
        if (b.size < 20 || b[0] != 'I'.code.toByte() || b[1] != 'D'.code.toByte() || b[2] != '3'.code.toByte()) return null
        val v = b[3].toInt(); fun size(i: Int) = if (v >= 4) (b[i].toInt() and 127 shl 21) or (b[i + 1].toInt() and 127 shl 14) or (b[i + 2].toInt() and 127 shl 7) or (b[i + 3].toInt() and 127) else (b[i].toInt() and 255 shl 24) or (b[i + 1].toInt() and 255 shl 16) or (b[i + 2].toInt() and 255 shl 8) or (b[i + 3].toInt() and 255)
        var i = 10; var t: String? = null; var a: String? = null
        while (i + 10 < b.size) { val id = String(b, i, 4, Charsets.ISO_8859_1); if (!id[0].isLetter()) break; val n = size(i + 4); if (n <= 0 || i + 10 + n > b.size) break; val x = b.copyOfRange(i + 10, i + 10 + n); if (id == "TIT2") t = words(x); if (id == "TPE1") a = words(x); i += 10 + n }
        listOfNotNull(a, t).filter { it.isNotBlank() }.takeIf { t != null }?.joinToString(" - ")
    }.getOrNull()
    private fun words(x: ByteArray): String { val s = x.copyOfRange(1, x.size); return when (x[0].toInt()) { 0 -> AvInput.text(s); 1 -> String(s, Charsets.UTF_16); 2 -> String(s, Charsets.UTF_16BE); else -> String(s, Charsets.UTF_8) }.trim('\u0000', ' ') }
}
