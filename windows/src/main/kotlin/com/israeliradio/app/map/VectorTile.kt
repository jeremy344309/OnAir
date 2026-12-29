package com.israeliradio.app.map

import org.jetbrains.skia.Path
import org.jetbrains.skia.PathBuilder

/** What a map is drawn from, in the order it is drawn. */
enum class Ground { ICE, GRASS, WOOD, PARK, TOWN, WATER, RIVER, BUILDING, SMALL_ROAD, ROAD, BIG_ROAD, HIGHWAY, RAIL, STATE_BORDER, BORDER }
/** A name on the map; [rank]: the smaller, the more important. */
class Place(val name: String, val kind: String, val rank: Int, val x: Double, val y: Double)
/** One tile, ready to be drawn: shapes in tile units (0..[SIZE]). */
class Tile(val shapes: Map<Ground, Path>, val places: List<Place>) { companion object { const val SIZE = 4096f } }

/** Reads the "Mapbox vector tile" format (protocol buffers) as OpenMapTiles fills it. */
object VectorTile {
    private class Reader(val b: ByteArray, var at: Int = 0, val end: Int = b.size) {
        val more get() = at < end
        fun number(): Long { var r = 0L; var s = 0; while (true) { val x = b[at++].toInt(); r = r or ((x and 0x7F).toLong() shl s); if (x >= 0) return r; s += 7; if (s > 63) error("bad number") } }
        fun part(): Reader { val n = number().toInt(); require(n >= 0 && at + n <= end); return Reader(b, at, at + n).also { at += n } }
        fun text(): String { val n = number().toInt(); require(n >= 0 && at + n <= end); return String(b, at, n, Charsets.UTF_8).also { at += n } }
        fun skip(kind: Int) { when (kind) { 0 -> number(); 1 -> at += 8; 2 -> { val n = number().toInt(); at += n }; 5 -> at += 4; else -> error("bad field") } }
        inline fun fields(f: Reader.(Int, Int) -> Unit) { while (more) { val k = number().toInt(); f(k ushr 3, k and 7) } }
    }
    private class Layer { var name = ""; val keys = ArrayList<String>(); val values = ArrayList<Any?>(); val features = ArrayList<Reader>(); var extent = 4096 }
    private val WANTED = setOf("water", "waterway", "landcover", "landuse", "park", "boundary", "transportation", "building", "place", "water_name")

    /** [z]/[x]/[y]: which tile it is. [language] "he" or "en". */
    fun read(bytes: ByteArray, z: Int, x: Int, y: Int, language: String): Tile {
        val paths = HashMap<Ground, PathBuilder>(); val places = ArrayList<Place>()
        Reader(bytes).fields { f, k -> if (f == 3 && k == 2) layer(part())?.let { l -> draw(l, z, x, y, language, paths, places) } else skip(k) }
        return Tile(paths.mapValues { it.value.use { b -> b.detach() } }, places)
    }
    private fun layer(r: Reader): Layer? {
        val l = Layer()
        r.fields { f, k -> when (f) { 1 -> l.name = text(); 2 -> l.features += part(); 3 -> l.keys += text(); 4 -> { var v: Any? = null; part().fields { g, m -> when (g) { 1 -> v = text(); 4, 5 -> v = number(); 6 -> { val n = number(); v = (n ushr 1) xor -(n and 1) }; 7 -> v = number() != 0L; else -> skip(m) } }; l.values += v }; 5 -> l.extent = number().toInt(); else -> skip(k) } }
        return l.takeIf { it.name in WANTED }
    }
    private fun draw(l: Layer, z: Int, tx: Int, ty: Int, language: String, paths: HashMap<Ground, PathBuilder>, places: ArrayList<Place>) {
        val k = Tile.SIZE / l.extent; val world = (1 shl z).toDouble()
        for (feature in l.features) {
            var kind = 0; var shape: Reader? = null; val tags = HashMap<String, Any?>()
            feature.fields { f, w -> when (f) { 2 -> part().let { p -> while (p.more) { val a = p.number().toInt(); val b = p.number().toInt(); tags[l.keys.getOrNull(a) ?: ""] = l.values.getOrNull(b) } }; 3 -> kind = number().toInt(); 4 -> shape = part(); else -> skip(w) } }
            val g = shape ?: continue; val cls = tags["class"] as? String ?: ""
            if (l.name == "place" || l.name == "water_name") {
                if (kind != 1 || cls == "continent") continue; val name = (tags["name:$language"] ?: tags["name:en"] ?: tags["name"]) as? String ?: continue
                g.number(); val px = zig(g.number()); val py = zig(g.number()); val rank = ((tags["rank"] as? Long) ?: 20L).toInt()
                places += Place(name, if (l.name == "place") cls else "sea", when { l.name == "water_name" -> 40; cls == "country" -> rank; cls == "state" -> 60 + rank; cls == "city" -> (if (tags["capital"] == 2L) 8 else 12) + rank; cls == "town" -> 40 + rank; else -> 70 + rank }, (tx + px / l.extent.toDouble()) / world, (ty + py / l.extent.toDouble()) / world); continue
            }
            val ground = when (l.name) {
                "water" -> Ground.WATER; "waterway" -> Ground.RIVER; "park" -> Ground.PARK; "building" -> Ground.BUILDING
                "landcover" -> when (cls) { "ice" -> Ground.ICE; "wood" -> Ground.WOOD; "grass" -> Ground.GRASS; else -> null }
                "landuse" -> if (cls == "residential" || cls == "suburb" || cls == "neighbourhood") Ground.TOWN else null
                "boundary" -> if (tags["maritime"] == 1L) null else when (tags["admin_level"]) { 2L -> Ground.BORDER; 3L, 4L -> Ground.STATE_BORDER; else -> null }
                "transportation" -> when (cls) { "motorway" -> Ground.HIGHWAY; "trunk", "primary" -> Ground.BIG_ROAD; "secondary", "tertiary" -> Ground.ROAD; "minor", "service" -> Ground.SMALL_ROAD; "rail" -> Ground.RAIL; else -> null }
                else -> null
            } ?: continue
            if (kind < 2) continue; val p = paths.getOrPut(ground) { PathBuilder() }; var x = 0; var y = 0
            while (g.more) { val c = g.number().toInt(); val n = c ushr 3; when (c and 7) { 1 -> repeat(n) { x += zig(g.number()); y += zig(g.number()); p.moveTo(x * k, y * k) }; 2 -> repeat(n) { x += zig(g.number()); y += zig(g.number()); p.lineTo(x * k, y * k) }; 7 -> p.closePath() } }
        }
    }
    private fun zig(n: Long): Int = ((n ushr 1) xor -(n and 1)).toInt()
}
