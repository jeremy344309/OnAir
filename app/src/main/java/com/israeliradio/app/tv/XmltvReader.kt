package com.israeliradio.app.tv

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.zip.GZIPInputStream
import javax.xml.parsers.SAXParserFactory

/**
 * Reads a TV guide (XMLTV, gzipped or not) as a stream: nothing but the piece being read is in
 * memory, however large the file is.
 */
object XmltvReader {
    /** Thrown inside the reader to stop early (cancelled). */
    private class Stop : RuntimeException()
    /** More than any real guide holds: reading it would fill the device. The last good copy is kept. */
    class TooBig : java.io.IOException("too big")
    /** Unpacked, in bytes (a guide of a whole continent is about half of this), and its channels. */
    private const val MOST_BYTES = 1_500_000_000L
    private const val MOST_CHANNELS = 60_000

    /** Counts what is read, stops at [most], and notices in between that nobody wants it any more. */
    private class Counted(private val s: InputStream, private val most: Long, private val stop: () -> Boolean) : InputStream() {
        private var n = 0L; private var asked = 0L
        private fun more(k: Int): Int { if (k > 0) { n += k; if (n > most) throw TooBig(); if (n - asked > 4_000_000) { asked = n; if (stop()) throw Stop() } }; return k }
        override fun read(): Int = s.read().also { if (it >= 0) more(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = more(s.read(b, off, len))
        override fun close() = s.close()
    }

    /**
     * @param wanted called once, with every channel of the guide (id → names), before the first
     *   programme; returns the ids whose programmes are wanted
     * @param from programmes ending before this are left out
     * @param until programmes starting after this are left out
     * @param shiftMs added to every time
     * @return the guide's channels
     */
    fun read(
        input: InputStream, from: Long, until: Long, shiftMs: Long = 0, stop: () -> Boolean = { false },
        most: Long = MOST_BYTES, wanted: (Map<String, List<String>>) -> Set<String>, onProgram: (TvProgram) -> Unit,
    ): Map<String, List<String>> {
        val channels = LinkedHashMap<String, MutableList<String>>()
        var want: Set<String>? = null
        val handler = object : DefaultHandler() {
            val text = StringBuilder()
            var channel: String? = null
            var pid: String? = null; var start = 0L; var end = 0L
            var title: String? = null; var titleRank = -1; var desc: String? = null; var descRank = -1
            var tags = ArrayList<String>(); var rank = 0; var collecting = false; var count = 0

            override fun startElement(uri: String?, local: String?, q: String?, a: Attributes) {
                when (q?.ifEmpty { local } ?: local) {
                    "channel" -> channel = a.getValue("id")?.trim()?.ifEmpty { null }?.also { channels.getOrPut(it) { ArrayList(2) }; if (channels.size > MOST_CHANNELS) throw org.xml.sax.SAXException(TooBig()) }
                    "display-name" -> begin(0)
                    "programme" -> {
                        if (++count % 512 == 0 && stop()) throw Stop()
                        val w = want ?: wanted(channels).also { want = it }
                        val id = a.getValue("channel")?.trim()
                        pid = null
                        if (id != null && id in w) {
                            val s = time(a.getValue("start")); val e = time(a.getValue("stop"))
                            if (s != null) {
                                start = s + shiftMs; end = if (e != null) e + shiftMs else 0L
                                if (start < until && (end == 0L || end > from) && (end == 0L || end > start)) { pid = id; title = null; titleRank = -1; desc = null; descRank = -1; tags = ArrayList(2) }
                            }
                        }
                    }
                    // Hebrew texts first, then the guide's own first one.
                    "title", "desc" -> if (pid != null) begin(when (a.getValue("lang")?.lowercase()?.take(2)) { "he", "iw" -> 2; else -> 1 })
                    "category" -> if (pid != null) begin(0)
                }
            }

            private fun begin(r: Int) { collecting = true; rank = r; text.setLength(0) }
            override fun characters(ch: CharArray, s: Int, n: Int) { if (collecting && text.length < 2_000) text.append(ch, s, n) }

            override fun endElement(uri: String?, local: String?, q: String?) {
                when (q?.ifEmpty { local } ?: local) {
                    "display-name" -> { channel?.let { c -> clean(text)?.let { channels.getValue(c).let { l -> if (l.size < 20) l.add(it) } } }; collecting = false }
                    "channel" -> channel = null
                    "title" -> if (collecting) { collecting = false; if (rank > titleRank) clean(text)?.let { title = it; titleRank = rank } }
                    "desc" -> if (collecting) { collecting = false; if (rank > descRank) clean(text)?.let { desc = it.take(600); descRank = rank } }
                    "category" -> if (collecting) { collecting = false; if (tags.size < 6) clean(text)?.let { tags += it.take(60) } }
                    "programme" -> { pid?.let { id -> title?.let { t -> onProgram(TvProgram(id, start, end, t, desc?.takeIf { it != t }, tags)) } }; pid = null; collecting = false }
                }
            }

            // Guides name a file with rules for the format; it's never fetched.
            override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(java.io.StringReader(""))
            override fun warning(e: org.xml.sax.SAXParseException?) = Unit
        }
        val f = SAXParserFactory.newInstance().apply { isNamespaceAware = false; isValidating = false }
        try {
            val parser = f.newSAXParser()
            // (Java counts the letters of a document, and lately stops at a hundred thousand: a guide of a day is bigger. How much is read is watched by [Counted];
            // a file that unfolds into something huge is still stopped. Android knows none of these and says so.)
            for ((k, v) in listOf("totalEntitySizeLimit" to "0", "maxGeneralEntitySizeLimit" to "0", "entityReplacementLimit" to "3000000", "entityExpansionLimit" to "64000")) runCatching { parser.setProperty("jdk.xml.$k", v) }
            parser.xmlReader.apply {
                contentHandler = handler; entityResolver = handler; errorHandler = handler
                parse(InputSource(Counted(unzipped(input), most, stop)))
            }
        } catch (e: org.xml.sax.SAXException) { throw (e.exception as? TooBig) ?: e
        } catch (e: Stop) { throw kotlin.coroutines.cancellation.CancellationException("stopped") }
        return channels
    }

    private fun clean(s: CharSequence): String? = s.toString().replace(Regex("\\s+"), " ").trim().ifEmpty { null }

    /** Unpacks gzip whatever the file is called. */
    private fun unzipped(input: InputStream): InputStream {
        val b = java.io.PushbackInputStream(input.buffered(64 * 1024), 2)
        val head = ByteArray(2); var n = 0
        while (n < 2) { val r = b.read(head, n, 2 - n); if (r < 0) break; n += r }
        if (n > 0) b.unread(head, 0, n)
        return if (n == 2 && head[0] == 0x1f.toByte() && head[1] == 0x8b.toByte()) GZIPInputStream(b, 64 * 1024) else b
    }

    private val TIME = Regex("^(\\d{8})(\\d{2})?(\\d{2})?(\\d{2})?\\s*(Z|UTC|GMT|[+-]\\d{2}:?\\d{2})?.*$")

    /** "20261224060000 +0200" → milliseconds. Without an offset the time is UTC, as the format says. */
    fun time(s: String?): Long? {
        val m = TIME.find(s?.trim() ?: return null) ?: return null
        val (d, h, mi, sec, off) = m.destructured
        return runCatching {
            val t = LocalDateTime.of(d.substring(0, 4).toInt(), d.substring(4, 6).toInt(), d.substring(6, 8).toInt(), h.ifEmpty { "0" }.toInt(), mi.ifEmpty { "0" }.toInt(), sec.ifEmpty { "0" }.toInt().coerceAtMost(59))
            val zone = if (off.isEmpty() || off[0] !in "+-") ZoneOffset.UTC else ZoneOffset.of(if (':' in off) off else off.substring(0, 3) + ":" + off.substring(3))
            t.toInstant(zone).toEpochMilli()
        }.getOrNull()
    }
}
