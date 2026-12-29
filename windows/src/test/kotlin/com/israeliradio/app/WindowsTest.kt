package com.israeliradio.app

import com.israeliradio.app.data.Signature
import com.israeliradio.app.desk.Flags
import com.israeliradio.app.map.Bunches
import com.israeliradio.app.map.Dot
import com.israeliradio.app.map.Ground
import com.israeliradio.app.map.Mercator
import com.israeliradio.app.map.VectorTile
import com.israeliradio.app.map.WorldShape
import com.israeliradio.app.win.FilePreferences
import com.israeliradio.app.win.OnlyOne
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

class WindowsTest {
    @Test fun `a file on this computer is never named in the log`() {
        for (t in listOf("couldn't open C:\\Users\\Dana\\Music\\secret song.mp3", "at file:/C:/Users/Dana/x.mp3 (no)", "\\\\server\\music\\secret.flac is gone", "D:/My things/secret.m3u")) { val c = Diag.clean(t); assertFalse(c, "secret" in c || "Dana" in c) }
        assertEquals("ratio 3:4 and 12:30:01", Diag.clean("ratio 3:4 and 12:30:01"))
    }
    @Test fun `only a newer version signed with the right key is taken`() {
        val f = File.createTempFile("setup", ".exe").apply { writeText("a made-up installer") }; val pair = java.security.KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.genKeyPair()
        fun sign(code: Int, k: java.security.PrivateKey, said: Int = code): ByteArray { val s = java.security.Signature.getInstance("SHA256withRSA"); s.initSign(k); s.update(Signature.text(code, Signature.sha(f)).toByteArray()); return "$said\n${java.util.Base64.getEncoder().encodeToString(s.sign())}\n".toByteArray() }
        fun good(b: ByteArray, code: Int) = Signature.good(f, b, code, pair.public)
        val new = BuildConfig.VERSION_CODE + 5
        assertTrue(good(sign(new, pair.private), new)); assertFalse("an old one with a new number", good(sign(3, pair.private, new), new)); assertFalse("not newer", good(sign(BuildConfig.VERSION_CODE, pair.private), BuildConfig.VERSION_CODE))
        val other = java.security.KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.genKeyPair(); assertFalse("another key", good(sign(new, other.private), new)); val was = sign(new, pair.private); f.appendText("!"); assertFalse("changed", good(was, new)); assertFalse(Signature.good(f, was, new))
    }
    @Test fun `flags are found in words`() { val (at, land) = Flags.find("Radio \uD83C\uDDEE\uD83C\uDDF1 one")!!; assertEquals(6, at); assertEquals("il", land); assertTrue(Flags.at("IL") >= 0 && Flags.at("us") >= 0); assertEquals(-1, Flags.at("zz")); assertEquals(null, Flags.find("🌙 night")) }
    @Test fun `the map's places come back`() { for ((lon, lat) in listOf(34.78 to 32.08, -122.4 to 37.8, 151.2 to -33.9)) { assertEquals(lon, Mercator.lon(Mercator.x(lon)), 1e-6); assertEquals(lat, Mercator.lat(Mercator.y(lat)), 1e-6) }; assertFalse(WorldShape.it.land.isEmpty); assertTrue(WorldShape.it.land.contains((Mercator.x(-100.0) * WorldShape.SIZE).toFloat(), (Mercator.y(40.0) * WorldShape.SIZE).toFloat())); assertFalse(WorldShape.it.land.contains((Mercator.x(-30.0) * WorldShape.SIZE).toFloat(), (Mercator.y(30.0) * WorldShape.SIZE).toFloat())) }
    @Test fun `stations close together are one circle, and none is lost`() {
        val r = java.util.Random(1); val l = List(3_000) { Dot("$it", r.nextDouble(), r.nextDouble(), "s$it", it) } + List(20) { Dot("t$it", .5, .5, "t", 9) }
        for (z in listOf(0, 3, 7, Bunches.LAST)) { val b = Bunches.at(l, z); assertEquals(l.size, b.sumOf { it.dots.size }); assertEquals(l.map { it.id }.toSet(), b.flatMap { it.dots }.map { it.id }.toSet()) }; assertTrue(Bunches.at(l, 0).size < 200); assertEquals(l.size, Bunches.at(l, Bunches.LAST).size)
    }
    @Test fun `a tile is read`() {
        fun num(o: ByteArrayOutputStream, v: Long) { var x = v; while (x >= 128) { o.write((x and 127 or 128).toInt()); x = x ushr 7 }; o.write(x.toInt()) }
        fun part(o: ByteArrayOutputStream, f: Int, b: ByteArray) { num(o, (f shl 3 or 2).toLong()); num(o, b.size.toLong()); o.write(b) }
        fun make(f: ByteArrayOutputStream.() -> Unit) = ByteArrayOutputStream().apply(f).toByteArray()
        fun zig(n: Int) = ((n shl 1) xor (n shr 31)).toLong()
        fun pack(vararg n: Long) = make { n.forEach { num(this, it) } }
        val water = make { part(this, 1, "water".toByteArray()); part(this, 2, make { num(this, 24); num(this, 3); part(this, 4, pack(9, zig(0), zig(0), 26, zig(4096), zig(0), zig(0), zig(4096), zig(-4096), zig(0), 15)) }); num(this, 40); num(this, 4096) }
        val place = make { part(this, 1, "place".toByteArray()); part(this, 2, make { part(this, 2, pack(0, 0, 1, 1)); num(this, 24); num(this, 1); part(this, 4, pack(9, zig(2048), zig(2048))) }); part(this, 3, "class".toByteArray()); part(this, 3, "name:en".toByteArray()); part(this, 4, make { part(this, 1, "city".toByteArray()) }); part(this, 4, make { part(this, 1, "Harbor Town".toByteArray()) }); num(this, 40); num(this, 4096) }
        val t = VectorTile.read(make { part(this, 3, water); part(this, 3, place) }, 1, 1, 0, "en"); assertNotNull(t.shapes[Ground.WATER]); assertTrue(t.shapes[Ground.WATER]!!.contains(100f, 100f)); assertEquals("Harbor Town", t.places.single().name); assertEquals(.75, t.places.single().x, 1e-9); assertEquals(.25, t.places.single().y, 1e-9)
    }
    @Test fun `settings are on the disk when the app closes`() {
        val d = Files.createTempDirectory("prefs").toFile(); val f = File(d, "a.json"); val p = FilePreferences(f); p.edit().putString("name", "עברית").putInt("n", 5).putFloat("v", .4f).putBoolean("on", true).putStringSet("s", setOf("a", "b")).apply(); p.flush()
        val q = FilePreferences(f); assertEquals("עברית", q.getString("name", null)); assertEquals(5, q.getInt("n", 0)); assertEquals(.4f, q.getFloat("v", 0f), 1e-5f); assertTrue(q.getBoolean("on", false)); assertEquals(setOf("a", "b"), q.getStringSet("s", null)); p.edit().putInt("n", 6).commit(); f.writeText("{half"); assertEquals("the one before, when the file is broken", 5, FilePreferences(f).getInt("n", 0))
    }
    @Test fun `a second start hands its files over`() {
        val d = Files.createTempDirectory("one").toFile(); val got = java.util.concurrent.LinkedBlockingQueue<List<String>>(); assertTrue(OnlyOne(d).first(emptyList()) { got += it }); val (port, _) = File(d, "running.port").readText().split(' ')
        // A web page that finds the door knows no word for it.
        java.net.Socket("127.0.0.1", port.toInt()).use { it.getOutputStream().write("GET / HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray()) }; Thread.sleep(300); assertTrue(got.isEmpty())
    }
}
