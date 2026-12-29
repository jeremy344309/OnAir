package com.israeliradio.app.map

import kotlin.math.floor

/** Stations close together, shown as one circle with a number. [x], [y]: 0..1. */
class Dot(val id: String, val x: Double, val y: Double, val name: String, /** the more popular, the smaller */ val order: Int)
class Bunch(val x: Double, val y: Double, val dots: List<Dot>)

object Bunches {
    /** From here on every station stands for itself. */
    const val LAST = 12
    /** [dots] at zoom [z]: whoever is within [radius] of another goes with it, the most popular first. */
    fun at(dots: List<Dot>, z: Int, radius: Double = 44.0): List<Bunch> {
        if (z >= LAST) return dots.map { Bunch(it.x, it.y, listOf(it)) }
        val r = radius / (512.0 * (1L shl z)); val cells = HashMap<Long, ArrayList<Int>>(dots.size); fun cell(v: Double) = floor(v / r).toLong()
        fun key(a: Long, b: Long) = a * 4_000_037L + b
        for ((i, d) in dots.withIndex()) cells.getOrPut(key(cell(d.x), cell(d.y))) { ArrayList(2) } += i
        val taken = BooleanArray(dots.size); val out = ArrayList<Bunch>()
        for ((i, d) in dots.withIndex()) { if (taken[i]) continue; val l = ArrayList<Dot>(); val cx = cell(d.x); val cy = cell(d.y)
            for (a in cx - 1..cx + 1) for (b in cy - 1..cy + 1) for (j in cells[key(a, b)] ?: continue) if (!taken[j]) { val e = dots[j]; val dx = e.x - d.x; val dy = e.y - d.y; if (dx * dx + dy * dy <= r * r) { taken[j] = true; l += e } }
            out += Bunch(l.sumOf { it.x } / l.size, l.sumOf { it.y } / l.size, l) }
        return out
    }
}
