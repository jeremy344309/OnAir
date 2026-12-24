package com.israeliradio.app

import java.net.ServerSocket
import java.net.Socket
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.thread

/**
 * A small web server on the emulator itself: a live channel made of Apple's public sample pieces, a
 * guide, and switches that break things on purpose. All names are made up.
 */
class TestTv {
    private val socket = ServerSocket(0)
    val base get() = "http://127.0.0.1:${socket.localPort}"
    @Volatile var mainBroken = false
    @Volatile var spareBroken = false
    @Volatile var guideBroken = false
    @Volatile var asked = 0
    private val began = System.currentTimeMillis()

    init { thread(isDaemon = true) { while (true) { val s = runCatching { socket.accept() }.getOrNull() ?: break; thread(isDaemon = true) { runCatching { serve(s) }; runCatching { s.close() } } } } }
    fun close() = socket.close()

    private fun serve(s: Socket) {
        val line = s.getInputStream().bufferedReader().let { r -> val f = r.readLine() ?: return; while (!r.readLine().isNullOrEmpty()) Unit; f }
        val path = line.split(' ').getOrNull(1)?.substringBefore('?') ?: return
        asked++
        when {
            path == "/guide.xml.gz" && !guideBroken -> send(s, "application/gzip", java.io.ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(guide().toByteArray()) } }.toByteArray())
            path == "/list.m3u" -> send(s, "audio/x-mpegurl", list().toByteArray())
            path == "/main.m3u8" && !mainBroken || path == "/spare.m3u8" && !spareBroken -> send(s, "application/vnd.apple.mpegurl", live().toByteArray())
            else -> s.getOutputStream().write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
        }
    }
    private fun send(s: Socket, type: String, b: ByteArray) { s.getOutputStream().apply { write("HTTP/1.1 200 OK\r\nContent-Type: $type\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush() } }

    /** A live broadcast: six pieces of about ten seconds that move on with the clock. */
    private fun live(): String {
        val n = ((System.currentTimeMillis() - began) / 10_000).toInt()
        return "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:10\n#EXT-X-MEDIA-SEQUENCE:$n\n" + (n until n + 6).joinToString("") { "#EXT-X-PROGRAM-DATE-TIME:${Instant.ofEpochMilli(began + (it - 6) * 10_000L)}\n#EXTINF:9.97667,\n$APPLE/bipbop_4x3/gear2/fileSequence${it % 180}.ts\n" }
    }

    fun list() = """
        #EXTM3U url-tvg="$base/guide.xml.gz"
        #EXTINF:-1 tvg-id="north.one" tvg-chno="11" group-title="Home, News and More",North One | צפון אחת
        $base/main.m3u8?key=secret
        #EXTINF:-1 tvg-id="" tvg-chno="12" group-title="Home, News and More",Harbor TV | טלוויזיית הנמל
        $APPLE/bipbop_16x9/bipbop_16x9_variant.m3u8
        #EXTINF:-1 tvg-id="kite" tvg-chno="21" group-title="Kids",Kite Kids | עפיפון
        $APPLE/bipbop_4x3/bipbop_4x3_variant.m3u8
        #EXTINF:-1 tvg-chno="30" group-title="Kids",Silent Hill Walks
        $base/nothing.m3u8
        #EXTINF:-1 tvg-id="north.one" tvg-chno="911" group-title="Home backups",North One backup
        $base/spare.m3u8
    """.trimIndent()

    private fun guide(): String {
        val f = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC); val now = System.currentTimeMillis() / 3600_000 * 3600_000
        val b = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><tv>")
        val names = listOf("north.one" to listOf("North One", "צפון אחת"), "harbor" to listOf("Harbor TV"), "kite" to listOf("Kite Kids"), "other" to listOf("Someone else's channel"))
        for ((id, l) in names) b.append("<channel id=\"$id\">").append(l.joinToString("") { "<display-name>${it.replace("'", "&apos;")}</display-name>" }).append("</channel>")
        val shows = listOf("Morning on the Pier", "חדשות הצפון", "The Lighthouse Keepers", "מבט אל הים", "Weather and Tides", "סיפורים מהנמל")
        for ((id, _) in names) for (h in -3 until 60) {
            val a = now + h * 3600_000L; val t = shows[Math.floorMod(h + id.length, shows.size)]
            b.append("<programme start=\"${f.format(Instant.ofEpochMilli(a))} +0000\" stop=\"${f.format(Instant.ofEpochMilli(a + 3600_000))} +0000\" channel=\"$id\"><title>$t</title><desc>A made-up programme for tests.</desc></programme>")
        }
        return b.append("</tv>").toString()
    }

    companion object { private const val APPLE = "https://devstreaming-cdn.apple.com/videos/streaming/examples" }
}
