package com.israeliradio.app.viz

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

internal const val TAU = 2 * PI
internal typealias V = DoubleArray
internal fun v(x: Double, y: Double, z: Double): V = doubleArrayOf(x, y, z)
internal operator fun V.plus(b: V): V = DoubleArray(3) { this[it] + b[it] }
internal operator fun V.minus(b: V): V = DoubleArray(3) { this[it] - b[it] }
internal operator fun V.times(k: Double): V = DoubleArray(3) { this[it] * k }
internal fun dot(a: V, b: V) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
internal fun cross(a: V, b: V): V = v(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
internal fun len(a: V) = sqrt(dot(a, a))
internal fun unit(a: V): V { val l = len(a); return if (l == 0.0) a else a * (1 / l) }
internal fun mix(a: V, b: V, t: Double): V = DoubleArray(3) { a[it] + (b[it] - a[it]) * t }
/** "#rrggbb" as three numbers from 0 to 1. */
internal fun hex(c: Int): V = v((c shr 16 and 255) / 255.0, (c shr 8 and 255) / 255.0, (c and 255) / 255.0)
/** Always the same number from 0 to 1 for the same [n], and no two alike. */
internal fun chance(n: Double): Double { val s = sin(n * 127.1 + 11.7) * 43758.5453; return s - floor(s) }
internal fun chance(n: Int) = chance(n.toDouble())
internal fun Double.wrap(m: Double) = ((this % m) + m) % m

/** Matrices of 4 × 4, column after column. */
internal object M {
    val id: DoubleArray get() = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0)
    fun mul(a: DoubleArray, b: DoubleArray): DoubleArray { val o = DoubleArray(16); for (c in 0 until 4) for (r in 0 until 4) o[c * 4 + r] = a[r] * b[c * 4] + a[4 + r] * b[c * 4 + 1] + a[8 + r] * b[c * 4 + 2] + a[12 + r] * b[c * 4 + 3]; return o }
    fun move(x: Double, y: Double, z: Double) = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, x, y, z, 1.0)
    fun move(p: V) = move(p[0], p[1], p[2])
    fun size(x: Double, y: Double = x, z: Double = x) = doubleArrayOf(x, 0.0, 0.0, 0.0, 0.0, y, 0.0, 0.0, 0.0, 0.0, z, 0.0, 0.0, 0.0, 0.0, 1.0)
    fun rx(a: Double): DoubleArray { val c = cos(a); val s = sin(a); return doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, c, s, 0.0, 0.0, -s, c, 0.0, 0.0, 0.0, 0.0, 1.0) }
    fun ry(a: Double): DoubleArray { val c = cos(a); val s = sin(a); return doubleArrayOf(c, 0.0, -s, 0.0, 0.0, 1.0, 0.0, 0.0, s, 0.0, c, 0.0, 0.0, 0.0, 0.0, 1.0) }
    fun rz(a: Double): DoubleArray { val c = cos(a); val s = sin(a); return doubleArrayOf(c, s, 0.0, 0.0, -s, c, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0) }
    /** Lies flat at [x], [y], [z]. */
    fun flat(x: Double, y: Double, z: Double, sx: Double, sz: Double) = mul(move(x, y, z), mul(rx(-PI / 2), size(sx, sz, 1.0)))
    /** What a camera at [eye] sees that looks at [at]: x to the right, y up. */
    fun see(fov: Double, asp: Double, eye: V, at: V, roll: Double = 0.0): DoubleArray {
        val near = .1; val far = 120.0; val f = 1 / tan(fov / 2); val fy = if (asp < 1) f * asp else f
        val p = doubleArrayOf(fy / asp, 0.0, 0.0, 0.0, 0.0, fy, 0.0, 0.0, 0.0, 0.0, (far + near) / (near - far), -1.0, 0.0, 0.0, 2 * far * near / (near - far), 0.0)
        val z = unit(eye - at); val s = unit(cross(v(sin(roll), cos(roll), 0.0), z)); val u = cross(z, s)
        return mul(p, doubleArrayOf(s[0], u[0], z[0], 0.0, s[1], u[1], z[1], 0.0, s[2], u[2], z[2], 0.0, -dot(s, eye), -dot(u, eye), -dot(z, eye), 1.0))
    }
}

/** Where a knee or an elbow is: from [a] to [b], upper and lower length, bending towards [dir]. */
internal fun joint(a: V, b: V, l1: Double, l2: Double, dir: V): V {
    val d = b - a; val m = min(len(d), (l1 + l2) * .999); val u = unit(d); val k = (l1 * l1 - l2 * l2 + m * m) / (2 * m); val h = sqrt(maxOf(0.0, l1 * l1 - k * k))
    return a + (u * k + unit(dir - u * dot(dir, u)) * h)
}

/** Light and air of a scene. */
internal class Light(val vp: DoubleArray, val eye: V, val sun: V, val sunColor: V, val sky: V, val ground: V, val fog: V, val fogginess: Double, val time: Double, val bendX: Double = 0.0, val bendY: Double = 0.0)
