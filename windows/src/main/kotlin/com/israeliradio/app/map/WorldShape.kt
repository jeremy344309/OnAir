package com.israeliradio.app.map

import org.jetbrains.skia.Path
import org.jetbrains.skia.PathBuilder
import java.io.DataInputStream
import java.util.zip.GZIPInputStream
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.tan

/** Longitude and latitude ↔ the map's own square (0..1, 0..1). */
object Mercator {
    fun x(lon: Double) = (lon + 180) / 360
    fun y(lat: Double): Double { val a = lat.coerceIn(-85.05, 85.05) * PI / 180; return (1 - ln(tan(a) + 1 / kotlin.math.cos(a)) / PI) / 2 }
    fun lon(x: Double) = x * 360 - 180
    fun lat(y: Double) = atan(sinh(PI * (1 - 2 * y))) * 180 / PI
}

/** Coasts and borders of the whole world (Natural Earth, public domain), inside the app: there is a map also without a connection. In units of 1/[SIZE] of the world. */
class WorldShape private constructor(val land: Path, val borders: Path) {
    companion object {
        const val SIZE = 4096f
        val it: WorldShape by lazy { DataInputStream(GZIPInputStream(WorldShape::class.java.getResourceAsStream("/map/world.bin.gz")!!).buffered(1 shl 16)).use { d -> val a = read(d, true); WorldShape(a, read(d, false)) } }
        private fun read(d: DataInputStream, close: Boolean): Path = PathBuilder().use { p -> repeat(d.readShort().toInt()) { val n = d.readShort().toInt(); for (i in 0 until n) { val x = (Mercator.x(d.readShort() / 90.0) * SIZE).toFloat(); val y = (Mercator.y(d.readShort() / 90.0) * SIZE).toFloat(); if (i == 0) p.moveTo(x, y) else p.lineTo(x, y) }; if (close) p.closePath() }; p.detach() }
    }
}
