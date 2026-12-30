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
class TestTv(private val sound: ByteArray = ByteArray(0)) {
    private val socket = ServerSocket(0)
    val base get() = "http://127.0.0.1:${socket.localPort}"
    @Volatile var mainBroken = false
    @Volatile var spareBroken = false
    /** The main link says "you may not" from now on, also in the middle of watching. */
    @Volatile var mainRefused = false
    @Volatile var guideBroken = false
    /** Games in the guide: soccer on now on a general channel, later volleyball and tennis. */
    @Volatile var games = false
    /** Radio: how long between two pieces (1000: just as fast as it is heard), and nothing at all comes for now. */
    @Volatile var pace = 350L
    @Volatile var silent = false
    @Volatile var asked = 0
    /** What lies at /locked.m3u now. */
    @Volatile var locked = ""
    /** Every address that was asked for, without what follows a question mark. */
    val paths: MutableList<String> = java.util.Collections.synchronizedList(ArrayList())
    private val began = System.currentTimeMillis()

    init { thread(isDaemon = true) { while (true) { val s = runCatching { socket.accept() }.getOrNull() ?: break; thread(isDaemon = true) { runCatching { serve(s) }; runCatching { s.close() } } } } }
    fun close() = socket.close()

    private fun serve(s: Socket) {
        val line = s.getInputStream().bufferedReader().let { r -> val f = r.readLine() ?: return; while (!r.readLine().isNullOrEmpty()) Unit; f }
        val path = line.split(' ').getOrNull(1)?.substringBefore('?') ?: return
        asked++; paths += path
        when {
            path == "/locked.m3u" -> send(s, "application/octet-stream", locked.toByteArray())
            path == "/new.m3u" -> send(s, "audio/x-mpegurl", list(true).toByteArray())
            path == "/page.m3u8" -> send(s, "text/html", "<!DOCTYPE html><html><body>Please sign in</body></html>".toByteArray())
            path == "/moved.m3u8" -> s.getOutputStream().write("HTTP/1.1 302 Found\r\nLocation: /deep/index.m3u8\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            // Two versions, the first one broken; the links in it start from where it really is.
            path == "/deep/index.m3u8" -> send(s, "application/vnd.apple.mpegurl", "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=300000,RESOLUTION=400x300\ngone.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=640x480\nlive.m3u8\n".toByteArray())
            path == "/deep/live.m3u8" -> send(s, "application/vnd.apple.mpegurl", live().toByteArray())
            path == "/sounds.m3u8" -> send(s, "application/vnd.apple.mpegurl", sounds().toByteArray())
            path == "/refused.m3u8" -> s.getOutputStream().write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            path.endsWith(".mp3") && sound.isNotEmpty() -> { val o = s.getOutputStream(); o.write("HTTP/1.1 200 OK\r\nContent-Type: audio/mpeg\r\nConnection: close\r\n\r\n".toByteArray()); while (true) { var i = 0; while (i < sound.size) { val n = minOf(16_000, sound.size - i); o.write(sound, i, n); o.flush(); i += n; Thread.sleep(pace); while (silent) Thread.sleep(50) } } }
            path.startsWith("/face/") -> send(s, "image/png", face(path.filter { it.isDigit() }.toIntOrNull() ?: 0))
            path == "/guide.xml.gz" && !guideBroken -> send(s, "application/gzip", java.io.ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(guide().toByteArray()) } }.toByteArray())
            path == "/list.m3u" -> send(s, "audio/x-mpegurl", list().toByteArray())
            path == "/main.m3u8" && mainRefused -> s.getOutputStream().write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            // A playlist whose address doesn't say that it is one, nor does the server.
            path == "/watch/7" -> send(s, "application/octet-stream", live().toByteArray())
            path == "/tongues.m3u8" -> send(s, "application/vnd.apple.mpegurl", tongues().toByteArray())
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

    /** The same sound twice, and nothing says which is better: the poorer one comes first. */
    private fun sounds() = """
        #EXTM3U
        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="thin",NAME="Main",LANGUAGE="en",DEFAULT=YES,AUTOSELECT=YES,URI="$APPLE/bipbop_4x3/gear0/prog_index.m3u8"
        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="full",NAME="Main",LANGUAGE="en",DEFAULT=YES,AUTOSELECT=YES,URI="$APPLE/img_bipbop_adv_example_ts/a1/prog_index.m3u8"
        #EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=640x360,CODECS="avc1.64001f,mp4a.40.2",AUDIO="thin"
        $APPLE/img_bipbop_adv_example_ts/v3/prog_index.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=2200000,RESOLUTION=960x540,CODECS="avc1.640020,mp4a.40.2",AUDIO="full"
        $APPLE/img_bipbop_adv_example_ts/v5/prog_index.m3u8
    """.trimIndent()

    /** A drawn face: nobody real is ever in a test's pictures. */
    private fun face(n: Int): ByteArray {
        val b = android.graphics.Bitmap.createBitmap(300, 380, android.graphics.Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(b); val p = android.graphics.Paint(1)
        c.drawColor(intArrayOf(0xFFC75D7B.toInt(), 0xFF5A8F7B.toInt(), 0xFF3F7CB5.toInt(), 0xFF8E6BB0.toInt(), 0xFFF4A259.toInt())[n % 5]); if (n == 4) { p.color = 0xFF2A7A8A.toInt(); c.drawRect(0f, 230f, 300f, 380f, p); p.color = -1; c.drawCircle(200f, 110f, 45f, p) }
        else { p.color = 0xFF3A2430.toInt(); c.drawOval(75f, 60f, 225f, 270f, p); p.color = 0xFFF2C09A.toInt(); c.drawOval(95f, 85f, 205f, 235f, p); p.color = 0xFFF2F0E0.toInt(); c.drawOval(30f, 260f, 270f, 520f, p); p.color = 0xFF222222.toInt(); c.drawCircle(130f, 150f, 8f, p); c.drawCircle(170f, 150f, 8f, p) }
        return java.io.ByteArrayOutputStream().also { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it) }.toByteArray()
    }

    /** Two languages; the player by itself takes the first. */
    private fun tongues() = """
        #EXTM3U
        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",NAME="English",LANGUAGE="en",DEFAULT=YES,AUTOSELECT=YES,URI="$APPLE/img_bipbop_adv_example_ts/a1/prog_index.m3u8"
        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",NAME="Hebrew",LANGUAGE="he",DEFAULT=NO,AUTOSELECT=YES,URI="$APPLE/bipbop_4x3/gear0/prog_index.m3u8"
        #EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=640x360,CODECS="avc1.64001f,mp4a.40.2",AUDIO="a"
        $APPLE/img_bipbop_adv_example_ts/v3/prog_index.m3u8
    """.trimIndent()

    /** A few channels with something special about each. */
    fun extra(): String = "#EXTM3U\n#EXTINF:-1 group-title=\"Israel - General\",Nameless Link\n$base/watch/7\n#EXTINF:-1 group-title=\"Israel - General\",Two Voices\n$base/tongues.m3u8\n#EXTINF:-1 group-title=\"Israel - General\",Harbor TV | טלוויזיית הנמל\n$base/spare.m3u8\n"

    /** [newer]: the same list some weeks later. The links hold words no report may show. */
    fun list(newer: Boolean = false): String {
        val b = StringBuilder("#EXTM3U url-tvg=\"$base/guide.xml.gz\"\n")
        fun add(name: String, link: String, country: String, group: String, id: String = "", no: Int? = null, lang: String? = null) {
            b.append("#EXTINF:-1 tvg-id=\"$id\"${no?.let { " tvg-chno=\"$it\"" } ?: ""} tvg-country=\"$country\"${lang?.let { " tvg-language=\"$it\"" } ?: ""} group-title=\"$group\",$name\n$link\n")
        }
        val a43 = "$APPLE/bipbop_4x3/bipbop_4x3_variant.m3u8"; val a169 = "$APPLE/bipbop_16x9/bipbop_16x9_variant.m3u8"
        add("North One | צפון אחת", "$base/main.m3u8?key=secret", "IL", "Israel - General", "north.one", 11)
        add("Harbor TV | טלוויזיית הנמל", a169, "IL", "Israel - General", "", if (newer) 14 else 12)
        add("Kite Kids | עפיפון", a43, "IL", "Israel - Kids and education", "kite", 21)
        if (!newer) add("Silent Hill Walks", "$base/nothing.m3u8", "IL", "Israel - Lifestyle", "", 30)
        add("Goal Line", a169, "IL", "Israel - Sports - Soccer", "goal")
        add("Court and Field", a43, "IL", "Israel - Sports")
        add("Metro Desk 24", a169, "US", "United States - News", "metro")
        add("Prairie Weather", a43, "US", "United States - Weather")
        add("Two Tongues (Spanish)", a43, "US", "United States - Entertainment")
        add("Sound Garden Hall", "$base/sounds.m3u8", "GB", "United Kingdom - Music", "hall")
        add("Quai Neuf", a169, "FR", "France - Culture")
        add("Blue Planet Hours", "$base/moved.m3u8", "INT", "International - Documentary")
        add("Members Only", "$base/refused.m3u8", "US", "United States - Movies")
        if (newer) { add("Morning Tide", a43, "IL", "Israel - News", "tide"); add("Lantern Street", a169, "GB", "United Kingdom - Entertainment") }
        add("North One backup", "$base/spare.m3u8", "IL", "Israel - General - Backups", "north.one")
        return b.toString()
    }

    /** Thousands of channels, as some lists have. */
    fun huge(n: Int): String = buildString {
        append("#EXTM3U\n"); val places = listOf("Israel" to "IL", "United States" to "US", "France" to "FR", "Germany" to "DE", "Japan" to "JP"); val kinds = listOf("News", "Movies", "Kids", "Sports", "Music", "General")
        for (i in 0 until n) { val (c, k) = places[i % 5]; append("#EXTINF:-1 tvg-country=\"$k\" group-title=\"$c - ${kinds[i / 5 % 6]}\",Row Channel $i\n$base/none/$i.m3u8\n") }
    }

    private fun guide(): String {
        val f = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC); val now = System.currentTimeMillis() / 3600_000 * 3600_000
        val b = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><tv>")
        val names = listOf("north.one" to listOf("North One", "צפון אחת"), "harbor" to listOf("Harbor TV"), "kite" to listOf("Kite Kids"), "goal" to listOf("Goal Line"), "metro" to listOf("Metro Desk 24"), "hall" to listOf("Sound Garden Hall"), "tide" to listOf("Morning Tide"), "other" to listOf("Someone else's channel"))
        for ((id, l) in names + if (games) listOf("sea" to listOf("Prairie Weather"), "court" to listOf("Court and Field")) else emptyList()) b.append("<channel id=\"$id\">").append(l.joinToString("") { "<display-name>${it.replace("'", "&apos;")}</display-name>" }).append("</channel>")
        val shows = listOf("Morning on the Pier", "חדשות הצפון", "The Lighthouse Keepers", "מבט אל הים", "Weather and Tides", "סיפורים מהנמל")
        for ((id, _) in names) for (h in -3 until 60) {
            val a = now + h * 3600_000L; val t = shows[Math.floorMod(h + id.length, shows.size)]
            b.append("<programme start=\"${f.format(Instant.ofEpochMilli(a))} +0000\" stop=\"${f.format(Instant.ofEpochMilli(a + 3600_000))} +0000\" channel=\"$id\"><title>$t</title><desc>A made-up programme for tests.</desc></programme>")
        }
        if (games) for ((id, h, t) in listOf(Triple("sea", 0, "Football: Harbor v Meadow, live"), Triple("sea", 3, "Volleyball League: Harbor v Pine"), Triple("court", 5, "Tennis: Women's Final"), Triple("court", 0, "Studio Talk"))) {
            val a = now + h * 3600_000L; b.append("<programme start=\"${f.format(Instant.ofEpochMilli(a))} +0000\" stop=\"${f.format(Instant.ofEpochMilli(a + 3600_000))} +0000\" channel=\"$id\"><title>$t</title></programme>")
        }
        return b.append("</tv>").toString()
    }

    companion object { private const val APPLE = "https://devstreaming-cdn.apple.com/videos/streaming/examples" }
}
