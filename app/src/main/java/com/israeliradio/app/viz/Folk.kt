package com.israeliradio.app.viz

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Invented people. Whoever sings in the song is a woman or a man here too; everything else about them is thrown like a dice, once for each song. */
internal class Person(val seed: Int, val voice: Voice, val shirt: V, val legs: V) {
    val skin = SKINS[(chance(seed + 1) * SKINS.size).toInt()]; val hair = HAIRS[(chance(seed + 2) * HAIRS.size).toInt()]
    val woman = voice == Voice.WOMAN || voice != Voice.MAN && chance(seed + 5) < .5; val cut = (chance(seed + 3) * 3).toInt()
    companion object { private val SKINS = listOf(0xF1C7A5, 0xE0AC84, 0xC68A5E, 0x9A6440, 0x6E4630).map(::hex); private val HAIRS = listOf(0x2A1C18, 0x4A2C1C, 0x7A4A28, 0xB5763A, 0x1A1A22, 0x8E2F2A).map(::hex)
        fun colors(seed: Int, accent: V): Pair<V, V> = mix(accent, hue(chance(seed + 7), .95, .2), .35) to listOf(0x2B2F55, 0x3A3A44, 0x5A3E36, 0x27474E).map(::hex)[(chance(seed + 8) * 4).toInt()] }
}

/** Draws people out of round limbs. */
internal class Folk(private val kit: Kit) {
    private val one = v(1.0, 1.0, 1.0)
    private val ball get() = kit.mesh("ball") { ball(0.0, 0.0, 0.0, 1.0, one, fine = 12) }
    private fun tube(k: Double): Kit.Mesh { val q = Math.round(k.coerceIn(.3, 1.6) * 10); return kit.mesh("tube$q") { add(Shapes.tube(q / 10.0, 10), M.id, one) } }
    fun bone(a: V, b: V, ra: Double, rb: Double, c: V, base: DoubleArray, shadow: Boolean = false) { val m = M.mul(base, Bake.along(a, b, ra)); val t = tube(rb / ra); if (shadow) kit.shadow(t, m) else kit.draw(t, m, c, sp = .2) }
    fun dot(p: V, r: V, c: V, base: DoubleArray, em: Double = 0.0, turn: DoubleArray? = null) = kit.draw(ball, M.mul(base, M.mul(M.move(p), if (turn == null) M.size(r[0], r[1], r[2]) else M.mul(turn, M.size(r[0], r[1], r[2])))), c, em)

    /** The head looks along x; [open] 0..1 how far the mouth is open. */
    fun head(p: Person, model: DoubleArray, open: Double, cap: Int = 0) {
        val name = "head ${p.woman} ${p.cut} $cap"; val skinMesh = kit.mesh("face") { ball(v(0.0, 0.0, 0.0), v(.104, .125, .098), one, fine = 16); ball(v(.018, -.055, 0.0), v(.084, .075, .078), one); ball(v(.108, -.012, 0.0), v(.020, .022, .016), one * .97, fine = 8); for (o in SIDES) ball(v(-.005, -.01, o * .098), v(.022, .030, .012), one * .92, fine = 8) }
        val eyes = kit.mesh("eyes") { for (o in SIDES) { ball(v(.088, .022, o * .040), v(.016, .021, .021), v(1.0, 1.0, 1.0), fine = 9); ball(v(.101, .022, o * .040), v(.006, .012, .012), hex(0x1C1820), fine = 8); ball(v(.096, .056, o * .042), v(.010, .006, .024), hex(0x2A1C18), fine = 7) } }
        val hair = kit.mesh(name) {
            if (cap == 1) { ball(v(-.012, .045, 0.0), v(.128, .100, .112), v(1.0, 1.0, 1.0), soft = .85, fine = 14); for (i in -1..1) ball(v(-.02, .062, i * .055), v(.120, .092, .014), v(.35, .35, .4), fine = 10) }
            if (p.woman) when (p.cut) {
                0 -> { if (cap == 0) ball(v(-.022, .036, 0.0), v(.110, .112, .110), one); ball(v(-.075, -.10, 0.0), v(.050, .15, .092), one); ball(v(-.085, -.20, 0.0), v(.042, .10, .070), one) }
                1 -> { if (cap == 0) ball(v(-.022, .036, 0.0), v(.108, .110, .106), one); hose(listOf(v(-.11, .05, 0.0), v(-.19, .03, 0.0), v(-.23, -.07, 0.0), v(-.225, -.17, 0.0)), .040, one, wide = { 1.1 - .55 * it }) }
                else -> { if (cap == 0) ball(v(-.018, .045, 0.0), v(.115, .115, .115), one); for (i in 0 until 9) { val a = i * PI / 8 - PI / 2; ball(-.045 - .05 * cos(a), -.06 - .03 * (i % 2), .092 * sin(a), .046, one, fine = 8) } } }
            else when (p.cut) {
                0 -> { if (cap == 0) ball(v(-.020, .040, 0.0), v(.106, .102, .103), one) }
                1 -> { if (cap == 0) ball(v(-.020, .040, 0.0), v(.106, .104, .103), one); ball(v(.030, -.088, 0.0), v(.074, .052, .074), one) }
                else -> { if (cap == 0) ball(v(-.012, .055, 0.0), v(.124, .118, .122), one, facet = .12) } }
            if (cap == 2) { ring(v(-.01, .03, 0.0), .118, .13, v(.25, .25, .3), part = .5, n = 16, turn = M.ry(PI / 2)); for (o in SIDES) ball(v(-.01, .0, o * .112), v(.042, .050, .028), v(.9, .3, .3), fine = 10) }
        }
        kit.draw(skinMesh, model, p.skin); kit.draw(eyes, model); kit.draw(hair, model, if (cap == 1) mix(p.hair, p.shirt, .75) else p.hair, sp = .35)
        val o = .006 + .034 * open; dot(v(.086 - .010 * open, -.066 - .012 * open, 0.0), v(.020, o, .026 + .010 * open), if (open > .12) hex(0x5A1622) else hex(0xA8463F), model); if (open > .45) dot(v(.092, -.066 - .012 * open - o * .4, 0.0), v(.014, o * .4, .018), hex(0xE8707A), model)
    }

    class Pose(val hip: V, val chest: V, val head: V, val hands: List<V>, val feet: List<V>, val lean: Double = 0.0, val nod: Double = 0.0, val kneeDir: V = v(1.0, .2, 0.0), val elbowDir: V = v(-.4, -1.0, 0.0), val turn: Double = 0.0)
    /** Someone in the pose [q], in a room where x is ahead. [shadow]: only the shadow. */
    fun draw(p: Person, q: Pose, base: DoubleArray, open: Double, cap: Int = 0, shadow: Boolean = false, shoes: V = hex(0xF4F0E8)) {
        val w = if (p.woman) .92 else 1.04; val head = q.chest + (q.head - q.chest) * .87; val body = Bake.along(q.hip, q.chest, .200 * w, .128 * (if (p.woman) 1.04 else 1.0)); val torso = kit.mesh("torso") { turned(v(0.0, 0.0, 0.0), listOf(.0 to -.10, .70 to -.10, .82 to .0, .74 to .30, .84 to .66, .97 to .92, .84 to 1.06, .40 to 1.17, .0 to 1.19), one, n = 14) }
        if (shadow) kit.shadow(torso, M.mul(base, body)) else { kit.draw(torso, M.mul(base, body), p.shirt); dot(q.hip + v(0.0, -.01, 0.0), v(.118, .085, .162 * w), p.legs, base) }
        for ((i, o) in SIDES.withIndex()) {
            val h = q.hip + v(0.0, 0.0, o * .075); val f = q.feet[i]; val ankle = v(f[0] - .03, f[1] + .07, f[2]); val knee = joint(h, ankle, .44, .43, q.kneeDir); bone(h, knee, .082, .056, p.legs, base, shadow); bone(knee, ankle, .054, .036, p.legs * .96, base, shadow)
            val s = q.chest + v(0.0, -.02, o * .172 * w); val hand = q.hands[i]; val el = joint(s, hand, .28, .27, v(q.elbowDir[0], q.elbowDir[1], o * .5)); bone(s, el, .050, .040, p.shirt * 1.04, base, shadow); bone(el, hand, .038, .028, p.skin, base, shadow)
            if (!shadow) { dot(knee, v(.056, .056, .056), p.legs, base); dot(s, v(.062, .062, .060), p.shirt * 1.04, base); dot(el, v(.040, .040, .040), p.skin, base); dot(hand, v(.040, .034, .034), p.skin, base); dot(f + v(.04, .035, 0.0), v(.115, .046, .050), shoes, base) }
        }
        if (shadow) { kit.shadow(ball, M.mul(base, M.mul(M.move(head), M.size(.12)))); return }
        bone(q.chest, head, .046, .044, p.skin, base); head(p, M.mul(base, M.mul(M.move(head), M.mul(M.ry(q.turn), M.rz(q.nod)))), open, cap)
    }
}
