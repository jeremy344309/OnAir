package com.israeliradio.app.viz

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

private val SKIN = hex(0xE9B18C)
private val DARK = hex(0x20222E)
private val WHITE = v(1.0, 1.0, 1.0)

/** Someone on the way through a landscape made of the sound. The louder the music, the faster. */
internal abstract class Ride(stage: Stage) : Scene(stage) {
    protected val k get() = stage.solids
    protected var time = 0.0
    /** The way gone, the speed now, and how lively the music is (0..1), without jerks. */
    protected var way = 0.0; protected var speed = 0.0; protected var life = .4
    protected fun go(s: Hearing, slow: Double, fast: Double) { val dt = s.dt.toDouble(); time += dt; life += (min(1.0, s.low * .75 + s.mid * .55) - life) * min(1.0, dt * 1.8); speed = slow + (fast - slow) * life; way += speed * dt }
    protected fun band(s: Hearing, q: Double): Double { val f = q.coerceIn(0.0, 1.0) * (Hearing.BANDS - 1); val i = floor(f).toInt(); val t = f - i; return s.bands[i] * (1 - t) + s.bands[min(Hearing.BANDS - 1, i + 1)] * t }
    protected fun start(w: Int, h: Int) { g.view(w, h); g.depthWrite(true); g.clear() }
    /** The sky, with the horizon where the camera has it. */
    protected fun sky(w: Int, h: Int, vp: DoubleArray, eye: V, farX: Double, farZ: Double, hit: Float, o: Sky) { fun q(i: Int) = vp[i] * farX + vp[4 + i] * eye[1] + vp[8 + i] * farZ + vp[12 + i]
        sky(w, h, q(1) / q(3) * .5 * h / min(w, h), time, hit, o) }
    protected fun at(x: Double, y: Double, z: Double, sx: Double, sy: Double = sx, sz: Double = 1.0) = M.mul(M.move(x, y, z), M.size(sx, sy, sz))
}

/** A cyclist, seen from the side, on a coast road. The far hills are the spectrum. */
internal class BikeScene(stage: Stage) : Ride(stage) {
    private var crank = 0.0
    override fun draw(w: Int, h: Int, s: Hearing, cover: Cover) {
        val asp = w / h.toDouble(); go(s, 1.6, 7.5); val t = time; val hit = s.hit.toDouble(); val tall = asp < .8
        crank += speed / .34 / 2.6 * s.dt; val wheel = -way / .34; val bob = abs(sin(crank)) * .012 + hit * .012; val sway = sin(t * .22) * .5
        val eye = v(1.35 + sway, 1.35 + .1 * sin(t * .31), 4.7 * (if (tall) 1.12 else 1.0)); val vp = M.see(.66, asp, eye, v(.12, .98 + (if (tall) .35 else 0.0), 0.0))
        start(w, h); sky(w, h, vp, eye, 0.0, -90.0, s.hit, Sky(.80 + .06 * sin(t * .03), .1, -.24, .17, .085 + .006 * hit))
        k.begin(Light(vp, eye, v(-.45, .55, .55), v(.80, .70, .52), v(.62, .62, .74), v(.34, .28, .32), hex(0xF5B8A0), .021, t))
        // Sea, with glitter; then the hills of the far coast, bass on the left.
        k.boxAt(0.0, -.55, -34.0, 70.0, .05, 31.0, hex(0x4F8FB0), sp = 1.2)
        for (l in 0..1) for (i in 0 until 26) { val q = i / 25.0; val near = l == 1; val b = band(s, if (near) q else 1 - q * .8); val hh = .5 + b.pow(1.4) * (if (near) 4.6 else 7.5) * (.7 + .5 * chance(i + l * 40))
            k.ball(v((q - .5) * (if (near) 40 else 58) + (if (near) 0 else 1), -.7, if (near) -26.0 else -42.0), v(if (near) 1.9 else 2.9, hh, 1.6), mix(hex(if (near) 0x7C5A86 else 0xC98AA0), hex(0xFF9D73), b * .55 * (if (near) 1.0 else .62)), sp = 0.0) }
        // Meadow, road, line and kerb.
        k.boxAt(0.0, -.30, -1.6, 40.0, .28, 2.6, hex(0x6FAE6A), sp = 0.0); k.boxAt(0.0, -.1, 1.0, 40.0, .10, 1.7, hex(0x5B5870), sp = .1); k.boxAt(0.0, -.02, -.78, 40.0, .05, .06, hex(0xEFE6DA), sp = 0.0)
        k.boxAt(0.0, -.14, 5.2, 40.0, .16, 2.5, hex(0x7DBA6F), sp = 0.0); k.boxAt(0.0, -.02, 2.70, 40.0, .05, .06, hex(0xEFE6DA), sp = 0.0)
        if (tall) for (i in -10..10) { val n = floor(way / .42) + i; val px = n * .42 - way; val a = chance(n + 31); val z = 2.85 + a * .75; k.tube(v(px, 0.0, z), v(px - .04 * life, .10 + a * .09, z), .008, .004, hex(0x4F9560)); k.ball(v(px - .04 * life, .11 + a * .09, z), .028 + .012 * a, hex(FLOWERS[(chance(n) * 4).toInt()]), em = .15) }
        for (i in -7..7) k.boxAt(i * 1.9 - way % 1.9, .003, 1.35, .5, .002, .035, hex(0xF7EFDF), em = .35, sp = 0.0)
        // What passes by: trees, reeds and lamp posts, each at its own depth.
        for (i in -5..6) { val n = floor(way / 3.1) + i; val px = n * 3.1 - way; val r = chance(n); val z = -1.7 - r * 1.9; val q = .75 + .5 * chance(n + 9); val beat = 1 + .10 * hit
            if (r < .62) { k.tube(v(px, -.05, z), v(px + .05, .75 * q, z), .055, .04, hex(0x7A4D3A)); val leaf = hex(if (r < .3) 0x3F8F6A else 0xE08A4F); k.ball(v(px, 1.15 * q, z), v(.50 * q * beat, .58 * q * beat, .5 * q), leaf, sp = 0.0); k.ball(v(px + .28 * q, .95 * q, z + .1), .33 * q * beat, leaf * 1.12, sp = 0.0); k.ball(v(px - .27 * q, 1.0 * q, z + .05), .30 * q, leaf * .9, sp = 0.0) }
            else { k.tube(v(px, -.05, z), v(px, 1.9, z), .035, .025, hex(0x4A4560)); k.tube(v(px, 1.9, z), v(px + .32, 1.98, z), .022, .022, hex(0x4A4560)); k.ball(v(px + .34, 1.95, z), .07, hex(0xFFF0C0), em = 1.0) } }
        for (i in -9..9) { val n = floor(way / .8) + i; val px = n * .8 - way; val a = chance(n + 77); if (a > .45) for (j in 0..2) k.tube(v(px + j * .05, -.03, -.95 - a * .3), v(px + j * .05 + (j - 1) * .05 - .05 * life, .13 + a * .13, -.95 - a * .3), .012, .003, hex(0x4F9560)); if (a < .16) k.ball(v(px, .06, -1.0), .05, hex(0xFF6F91), em = .3) }
        k.glow(M.flat(0.0, .006, .1, .95, .30), v(.10, .06, .16), .55, Solids.Soft.SHADOW, false)
        val steel = hex(0x23B0AA); val silver = hex(0xD8DCE6); val rear = v(-.52, .34, 0.0); val front = v(.55, .34, 0.0); val low = v(-.08, .30, 0.0); val seat = v(-.24, .87, 0.0); val head = v(.40, .84, 0.0)
        for (q in listOf(rear, front)) { k.solid(k.ring(.055), M.mul(M.move(q), M.size(.325)), DARK, sp = .3); k.solid(k.ring(.03), M.mul(M.move(q), M.size(.295)), silver, sp = .9); for (i in 0 until 9) { val a = wheel + i * TAU / 9; k.tube(q, v(q[0] + cos(a) * .295, q[1] + sin(a) * .295, 0.0), .0045, .0045, silver, sp = .8) }; k.ball(q, v(.03, .03, .05), silver) }
        fun bar(a: V, b: V, r: Double) = k.tube(a, b, r, r, steel, sp = .8)
        bar(low, seat, .021); bar(low, head, .025); bar(seat, head, .022); bar(seat, rear, .013); bar(low, rear, .014); bar(head, front, .017)
        val grip = v(.40, .97, 0.0); val saddle = v(-.27, .95, 0.0); k.tube(head, grip, .018, .018, silver); k.tube(v(grip[0] + .06, grip[1], -.2), v(grip[0] + .06, grip[1], .2), .014, .014, DARK); k.tube(seat, saddle, .014, .014, silver); k.ball(v(saddle[0], saddle[1] + .02, 0.0), v(.14, .03, .06), DARK, k.pill)
        k.solid(k.ring(.10), M.mul(M.move(low[0], low[1], .045), M.size(.095)), silver, sp = .9)
        val hip = v(-.23, 1.04 + bob, 0.0); val chest = v(.10, 1.41 + bob, 0.0); val face = v(.225, 1.63 + bob * 1.4, 0.0); val shirt = hex(0xFF6B57); val shorts = hex(0x2B2F55)
        for (o in SIDES) { val a = -crank + (if (o > 0) 0.0 else PI); val z = o * .085; val ped = v(low[0] + cos(a) * .165, low[1] + sin(a) * .165, z); k.tube(v(low[0], low[1], z * .7), ped, .013, .011, silver); k.boxAt(ped[0], ped[1], z + o * .02, .05, .012, .035, DARK)
            val ank = v(ped[0] - .055, ped[1] + .085, z + o * .01); val hp = v(hip[0], hip[1], o * .075); val kn = joint(hp, ank, .44, .43, v(1.0, .3, 0.0)); k.limb(hp, kn, .080, .058, shorts); k.limb(kn, ank, .052, .034, SKIN); k.tube(v(ank[0], ank[1] + .10, ank[2]), ank, .042, .040, WHITE); k.ball(v(ped[0] + .02, ped[1] + .045, z + o * .012), v(.105, .042, .042), hex(0xFFD45C), k.pill) }
        k.limb(hip, mix(hip, chest, .55), .125, .130, shorts); k.limb(mix(hip, chest, .30), chest, .132, .142, shirt); k.tube(mix(hip, chest, .62), mix(hip, chest, .72), .1465, .1475, hex(0xFFF1DC))
        for (o in SIDES) { val sho = v(chest[0] + .02, chest[1] + .02, o * .14); val hand = v(grip[0] + .07, grip[1] + .02, o * .16); val el = joint(sho, hand, .27, .27, v(-.2, -1.0, o * .4)); k.limb(sho, mix(sho, el, .6), .058, .050, shirt); k.limb(mix(sho, el, .6), el, .043, .040, SKIN); k.limb(el, hand, .038, .030, SKIN); k.ball(hand, v(.05, .036, .036), DARK) }
        k.tube(chest, face, .055, .05, SKIN); k.ball(face, v(.102, .118, .096), SKIN); k.ball(v(face[0] + .10, face[1] - .012, 0.0), v(.022, .02, .018), SKIN); k.ball(v(face[0] - .015, face[1] + .045, 0.0), v(.128, .092, .108), hex(0xF7F4FF), sp = .9); k.ball(v(face[0] - .015, face[1] + .062, 0.0), v(.13, .080, .035), steel, sp = .9)
        k.ball(v(face[0] + .073, face[1] + .015, 0.0), v(.036, .026, .088), hex(0x1C2033), sp = 1.2)
        // A scarf in the wind.
        var q = v(chest[0] - .05, 1.50 + bob, .04); for (i in 0 until 9) { val n = v(q[0] - .058 - .02 * life, q[1] - .016 * (1 - life) * 1.6 + sin(t * 9 - i * .85) * .017 * (i / 4.0), q[2] + cos(t * 7 - i * .7) * .010); k.limb(q, n, .030 - i * .0014, .029 - i * .0014, hex(if (i % 2 == 1) 0xFFD45C else 0xFFB347)); q = n }
        for (i in 0 until 14) { val n = i + 1; k.glow(at((n * 1.7 - way * 1.6).wrap(9.0) - 4.5, .35 + chance(n) * 1.9, 1.2 + chance(n + 5), .12 + .28 * life, .0035), WHITE, .30 * life, Solids.Soft.SHADOW, true) }
    }
    private companion object { val FLOWERS = intArrayOf(0xFF6F91, 0xFFE066, 0xFFFFFF, 0xC59BFF); val SIDES = doubleArrayOf(-1.0, 1.0) }
}

/** A little radio on legs, in a park of music blocks. Its walk becomes a run as the music gets louder; its mouth is the loudspeaker. */
internal class RunnerScene(stage: Stage) : Ride(stage) {
    private var step = 0.0; private var up = 0.0; private var rise = 0.0; private var squeeze = 0.0; private var beats = 0
    override fun draw(w: Int, h: Int, s: Hearing, cover: Cover) {
        val asp = w / h.toDouble(); val tall = asp < .8; val dt = s.dt.toDouble(); go(s, .25, 4.6); val run = ((speed - 1.2) / 2.6).coerceIn(0.0, 1.0); val t = time; step += dt * (3.0 + speed * 2.35); val ph = step; val hit = s.hit.toDouble()
        if (s.struck && run > .35 && up <= 0 && ++beats % 4 == 0) rise = 2.5; rise -= 9 * dt; up = max(0.0, up + rise * dt); if (up <= 0) { if (rise < -1.5) squeeze = 1.0; rise = 0.0 }; squeeze = max(0.0, squeeze - dt * 4); val flying = up > .02
        val a0 = .48 + .20 * sin(t * .19); val dist = 3.5 * (if (tall) .86 else 1.0); val eye = v(sin(a0) * dist, 1.02 + .16 * sin(t * .27), cos(a0) * dist); val look = v(0.0, .80 + (if (tall) -.02 else 0.0) + up * .35, 0.0); val vp = M.see(.70, asp, eye, look); val far = unit(look - eye) * 90.0
        start(w, h); sky(w, h, vp, eye, far[0], far[2], s.hit, Sky(.93, .1, .22, .27, .07))
        k.begin(Light(vp, eye, v(.4, .8, .55), v(.70, .64, .52), v(.72, .72, .86), v(.42, .34, .42), hex(0xFFC3B0), .030, t))
        k.boxAt(0.0, -.30, -6.0, 60.0, .29, 24.0, hex(0x8FD18A), sp = 0.0)
        // The path is a row of tiles; the one under a foot gives a little.
        for (i in -9..11) { val n = floor(way / .62) + i; val px = n * .62 - way; val near = exp(-(px * px) * 9) * (if (flying) 0.0 else 1.0); k.solid(k.soft, M.mul(M.move(px, -.075 - near * .03, 0.0), M.size(.295, .085, .55)), mix(BLOCKS[n.wrap(7.0).toInt()], WHITE, .12 + near * .35), sp = .3) }
        // Behind: a wall of soft columns that dance, bass on one side, high sounds on the other. In front: small ones.
        for (r in 0..2) for (i in -9..9) { val u = way * (.8 - r * .18); val n = floor(u / 1.05) + i; val px = (n * 1.05 - u) * (1 + r * .28); val q = (n * 5 + r * 3).wrap(24.0) / 23; val b = band(s, q); val hh = .16 + b.pow(1.5) * (1.5 + r * 1.2); val z = -1.5 - r * 1.7
            k.solid(k.soft, M.mul(M.move(px, hh - .05, z), M.size(.36 + r * .1, hh, .36 + r * .1)), mix(BLOCKS[(q * 6.99).toInt()], WHITE, .10 + .25 * b), sp = .35); if (hh > .5) k.ball(v(px, hh * 2 + .08 + .12 * b, z), .11 + r * .03, hex(0xFFF6DA), em = .25) }
        for (i in -4..5) { val n = floor(way / 2.3) + i; val px = n * 2.3 - way; val u = chance(n); val z = 1.05 + u * .5; if (u > .35) { for (j in 0 until 5) { val f = j / 5.0 * TAU; k.ball(v(px + cos(f) * .045, .20 + sin(f) * .045, z), .032, BLOCKS[n.wrap(7.0).toInt()]) }; k.ball(v(px, .2, z + .02), .026, hex(0xFFE066)); k.tube(v(px, -.05, z), v(px, .17, z), .009, .008, hex(0x4F9A58)) } }
        if (tall) for (i in -5..5) { val n = floor(way / .5) + i; val q = (n * 7).wrap(20.0) / 19; val hh = .05 + .13 * band(s, q); k.solid(k.soft, M.mul(M.move(n * .5 - way, hh - .03, 1.0), M.size(.15, hh, .13)), mix(BLOCKS[(q * 6.99).toInt()], WHITE, .15), sp = .35) }
        for (i in 0 until 6) k.glow(at((i * 4.3 - way * .10).wrap(26.0) - 13, 3.0 + (i % 3) * .8, -13.0, 1.7, .6), v(1.0, .98, .96), .85, Solids.Soft.CLOUD, false)
        val amp = .15 + .30 * run; val lean = -.04 - .20 * run; val y = up + abs(sin(ph)) * (.035 + .075 * run) - squeeze * .05; val body = hex(0xFF7043); val dark = hex(0x3B2352); val cream = hex(0xFFF3DC); val hip = .54 + y
        k.glow(M.flat(0.0, .015, 0.0, .42 / (1 + up), .30 / (1 + up)), v(.18, .08, .2), .5 / (1 + up * 1.5), Solids.Soft.SHADOW, false)
        for (o in SIDES) { val p = ph + (if (o > 0) 0.0 else PI); val fx = cos(p) * amp * (1 + .15 * run); val lift = max(0.0, -sin(p)) * (.08 + .22 * run); val air = if (flying) .12 else 0.0; val foot = v(fx - air * .8 * o, .06 + lift + up + air * .4, o * .13); val hp = v(0.0, hip - .02, o * .12); val ank = v(foot[0] - .02, foot[1] + .05, foot[2]); val kn = joint(hp, ank, .27, .27, v(1.0, .1, 0.0))
            k.limb(hp, kn, .052, .048, dark); k.limb(kn, ank, .048, .044, dark); val tilt = M.rz(-(lift * 1.9) * (if (cos(p) < 0) 1.25 else -.4)); k.ball(v(foot[0] + .045, foot[1] + .012, foot[2]), v(.150, .068, .080), hex(0x2FB9B9), k.pill, tilt, sp = .6); k.ball(v(foot[0] + .045, foot[1] - .036, foot[2]), v(.155, .024, .084), cream, k.pill, tilt) }
        val squash = 1 + .06 * hit - .16 * squeeze; val wide = 1 + (1 - squash) * .6; val whole = M.mul(M.move(0.0, hip + .285 * squash, 0.0), M.mul(M.rz(lean + sin(ph) * .035), M.mul(M.ry(sin(ph) * .12 * (.4 + run)), M.size(wide, squash, wide))))
        // Its front looks where it runs, turned a little to us.
        k.base = M.mul(whole, M.ry(-.78 + .16 * sin(t * .5))); val f = .215
        k.ball(v(0.0, 0.0, 0.0), v(.225, .285, .335), body, k.soft, sp = .55); k.ball(v(f - .012, 0.0, 0.0), v(.022, .235, .285), cream, k.soft, sp = .3)
        val blink = t % 3.7 < .13; val gaze = sin(t * .8) * .012
        for (o in SIDES) { k.ball(v(f + .010, .105, o * .115), v(.020, .072 * (if (blink) .12 else 1.0), .062), WHITE, sp = .8); if (!blink) { k.ball(v(f + .026, .100, o * .115 + gaze), v(.012, .036, .030), dark, sp = 1.0); k.ball(v(f + .036, .114, o * .115 + gaze - .012), .009, WHITE, em = 1.0) }; k.ball(v(f + .006, .19 + .018 * hit, o * .118), v(.010, .012, .052), dark, turned = M.rx(o * .03)) }
        val m = .022 + .062 * max(0.0, s.mid * 1.3 - .12) + .014 * hit; k.ball(v(f + .008, -.095, 0.0), v(.016, m + .022, .088 + m * .35 + .022), hex(0x2B1A3D)); k.ball(v(f + .016, -.095, 0.0), v(.014, m, .088 + m * .35), hex(0x7A2F55)); k.ball(v(f + .022, -.108 - m * .30, 0.0), v(.012, m * .42, .050 + m * .25), hex(0xFF8FA3))
        for (o in SIDES) { k.limb(v(f + .004, -.085, o * (.098 + m * .35)), v(f + .002, -.058, o * (.118 + m * .35)), .011, .008, dark); k.ball(v(f + .004, -.015, o * .215), v(.010, .030, .036), hex(0xFF9D8A)) }
        k.boxAt(0.0, .292, 0.0, .10, .012, .16, dark); k.tube(v(0.0, .30, -.17), v(0.0, .43, -.12), .014, .014, dark); k.tube(v(0.0, .43, -.12), v(0.0, .43, .12), .016, .016, dark); k.tube(v(0.0, .43, .12), v(0.0, .30, .17), .014, .014, dark)
        var a = v(-.06, .27, .24); var an = .25; for (i in 0 until 6) { an += sin(t * 7 - i * .5) * .04 * (.5 + run) + .02 * life; val n = v(a[0] - sin(an) * .068, a[1] + cos(an) * .068, a[2] + .008); k.tube(a, n, .009, .008, hex(0xD9DCE8), sp = 1.0); a = n }; k.ball(a, .030 + .014 * hit, hex(0xFFE066), em = .5 + .5 * hit)
        k.base = whole; for (o in SIDES) { val p = ph + (if (o > 0) PI else 0.0); val sho = v(.02, .06, o * .31); val hand = v(cos(p) * (.13 + .15 * run) - .08 * run, -.19 + .06 * run + abs(cos(p)) * .08 * run + (if (flying) .30 else 0.0), o * (.42 + (if (flying) .08 else 0.0))); val el = joint(sho, hand, .17, .17, v(-1.0, -.6, o * .5)); k.limb(sho, el, .040, .037, dark); k.limb(el, hand, .037, .034, dark); k.ball(hand, v(.062, .062, .056), hex(0xFFD45C), sp = .5) }
        k.base = M.id; if (run > .5) for (i in 0 until 5) { val q = (t * 2.2 + i * .2) % 1; k.glow(at(-.25 - q * .9, .08 + q * .12, .1 * (i - 2), .05 + q * .13), v(1.0, .97, .92), .55 * (1 - q) * run, Solids.Soft.CLOUD, false) }
    }
    private companion object { val BLOCKS = listOf(0xFF7A6B, 0xFFB347, 0xFFE066, 0x7ED8A4, 0x5BC8E8, 0x8F8CF0, 0xE58AE0).map(::hex); val SIDES = doubleArrayOf(-1.0, 1.0) }
}

/** A small plane over the mountains of [ValleyScene]. It leans towards the louder side. */
internal class PlaneScene(stage: Stage) : ValleyScene(stage) {
    override val wants get() = setOf(Hearing.Want.SIDES, Hearing.Want.NEEDLES)
    override val height get() = 1.95; override val pitch get() = -.22; override val banking get() = .6
    private var roll = 0.0; private var spin = 0.0
    override fun draw(w: Int, h: Int, s: Hearing, cover: Cover) {
        val dt = s.dt.toDouble(); roll += (sin(time * .42) * .34 + (s.needles[1] - s.needles[0]) * 2.2 - roll) * min(1.0, dt * 1.4); spin += dt * (26 + 22 * s.low)
        val seen = valley(w, h, s); val night = seen.night; val day = seen.day; val t = time; val hit = s.hit.toDouble(); val asp = w / h.toDouble(); val q = stage.solids; val vp = M.see(.62, asp, v(0.0, 0.0, 0.0), v(0.0, 0.0, -1.0)); val dusk = if (day < .5) 1 - day * 2 else 0.0; val dawn = if (day > .5) day * 2 - 1 else 0.0
        g.attributeOff(1); g.clear(color = false)
        q.begin(Light(vp, v(0.0, 0.0, 0.0), v(.35, .55, -.55), v(1.05, .62, .38) * dusk + v(.50, .62, .95) * night + v(1.0, .82, .62) * dawn, v(.50, .40, .62) * (1 - night * .6) + v(.05, .06, .12), v(.10, .09, .16) + v(.30, .16, .20) * (1 - night), v(0.0, 0.0, 0.0), 0.0, t))
        // Clouds that drift by, behind and in front of it.
        val cloud = v(1.0, .74, .72) * (1 - night) + v(.34, .42, .72) * night
        fun clouds(front: Boolean) { for (i in 0 until 9) { val z = 2.2 + (i * 2.9 - t * (2.2 + 3 * .4)).wrap(24.0); if ((z < 4.6) != front) continue; val px = (chance(i) - .5) * z * 1.5 + (if (chance(i) < .5) -1 else 1) * z * .22; val py = (chance(i + 30) - .62) * z * .42; q.glow(M.mul(M.move(px, py, -z), M.size(.55 + .4 * chance(i + 7) + z * .05, .22 + z * .015, 1.0)), cloud, min(1.0, (z - 2.2) * 1.2) * min(1.0, (26 - z) * .3) * .62, Solids.Soft.CLOUD, false) } }
        clouds(false)
        val y0 = .02 + sin(t * .9) * .035 + hit * .012 + (if (asp < .8) .12 else 0.0); q.base = M.mul(M.move(sin(t * .33) * .22, y0 - .16, -4.7), M.mul(M.rz(-roll), M.mul(M.ry(.42 + sin(t * .21) * .22 + roll * .25), M.rx(.20 + sin(t * .9 + 1) * .03)))); val red = hex(0xF4553F); val cream = hex(0xFFF0D8); val teal = hex(0x1FA7A4); val iron = hex(0x3A3444)
        // Nose towards -z. Fuselage, wings, tail, cockpit, wheels, propeller.
        q.ball(v(0.0, 0.0, .05), v(.235, .245, .95), red, sp = .9); q.tube(v(0.0, 0.0, -.72), v(0.0, 0.0, -.95), .205, .150, cream, sp = .9); q.ball(v(0.0, 0.0, -.94), v(.150, .150, .05), iron); q.ball(v(0.0, .02, .10), v(.240, .13, .80), cream, sp = .9)
        q.ball(v(0.0, -.10, -.22), v(1.32, .035, .27), red, q.pill, sp = .9); q.ball(v(0.0, .40, -.24), v(1.42, .035, .27), red, q.pill, sp = .9)
        for (o in SIDES) { q.ball(v(o * 1.10, .402, -.24), v(.20, .038, .275), cream, q.pill, sp = .9); q.ball(v(o * 1.02, -.098, -.22), v(.18, .038, .275), cream, q.pill, sp = .9); for (z in doubleArrayOf(-.40, -.08)) q.tube(v(o * .88, -.09, z), v(o * .94, .39, z), .014, .014, cream); q.tube(v(o * .17, .15, -.35), v(o * .24, .39, -.35), .014, .014, cream); q.tube(v(o * .15, -.18, -.35), v(o * .27, -.38, -.33), .018, .014, iron); q.solid(q.ring(.34), M.mul(M.move(o * .29, -.42, -.33), M.mul(M.ry(PI / 2), M.size(.085))), DARK) }
        q.ball(v(0.0, .02, .93), v(.46, .024, .15), teal, q.pill, sp = .9); q.ball(v(0.0, .19, .93), v(.024, .22, .16), teal, q.pill, sp = .9)
        // The pilot, with helmet and a scarf.
        q.ball(v(0.0, .20, .12), v(.13, .07, .17), hex(0x2A2136)); q.ball(v(0.0, .28, .13), v(.085, .095, .09), hex(0x7A4A2E), sp = .4); q.ball(v(0.0, .275, .075), v(.066, .072, .05), SKIN); q.ball(v(0.0, .295, .055), v(.078, .026, .050), hex(0x1C2033), sp = 1.2); q.tube(v(0.0, .20, -.03), v(0.0, .33, -.06), .10, .085, hex(0xA9D4E6), sp = 1.4)
        var c = v(0.0, .22, .20); for (i in 0 until 7) { val n = v(c[0] + sin(t * 8 - i * .8) * .012 * i * .5, c[1] + sin(t * 10 - i) * .010 + .006, c[2] + .075); q.limb(c, n, .028, .026, if (i % 2 == 1) hex(0xFFD45C) else WHITE); c = n }
        val nose = v(0.0, 0.0, -1.02); q.ball(nose, v(.05, .05, .08), hex(0xFFD45C), sp = 1.0); for (i in 0..1) { val a = spin + i * PI; q.tube(nose, v(cos(a) * .46, sin(a) * .46, -1.02), .024, .034, hex(0x5A4032)) }; q.glow(M.mul(M.move(0.0, 0.0, -1.03), M.size(.50)), WHITE, .13, Solids.Soft.SHADOW, true)
        for (o in SIDES) { q.glow(M.mul(M.move(o * 1.40, .40, .75), M.mul(M.rx(PI / 2), M.size(.022, .9, 1.0))), v(1.0, .98, .95), .5 * min(1.0, s.high * 2.6), Solids.Soft.SHADOW, true); q.glow(M.mul(M.move(o * 1.42, .40, -.20), M.size(.12 + .10 * hit)), if (o < 0) v(1.0, .25, .2) else v(.2, 1.0, .4), .7) }
        q.base = M.id; clouds(true)
    }
    private companion object { val SIDES = doubleArrayOf(-1.0, 1.0) }
}

/** A motorcycle at night; the city is the equalizer: the left side of the sound on the left, the right on the right. */
internal class MotorcycleScene(stage: Stage) : Ride(stage) {
    override val wants get() = setOf(Hearing.Want.SIDES)
    private var lean = 0.0
    override fun draw(w: Int, h: Int, s: Hearing, cover: Cover) {
        val asp = w / h.toDouble(); val tall = asp < .8; go(s, 5.0, 24.0); val t = time; val hit = s.hit.toDouble(); val curve = sin(way * .010) * .8 + sin(way * .023) * .5; lean += (curve * .30 - lean) * min(1.0, s.dt * 2.4)
        val eye = v(sin(t * .21) * .9 + .25, 1.36 + .12 * sin(t * .33), 3.55 * (if (tall) 1.1 else 1.0)); val vp = M.see(.78, asp, eye, v(lean * .5, .95 + (if (tall) .28 else 0.0), -2.0), -lean * .16)
        start(w, h); sky(w, h, vp, eye, 0.0, -100.0, s.hit, Sky(.47, .12 + s.high * .4, .20 - curve * .12, .30, .07))
        val air = Light(vp, eye, v(.3, .8, -.4), v(.22, .26, .42), v(.30, .32, .52), v(.26, .12, .26), hex(0x1C1840), .0135, t, curve * .0032, sin(way * .013) * .0011); k.begin(air)
        // Buildings on both sides, bass in front. Mirrored in the wet road first.
        fun city(f: Double) { for (i in 0 until 19) for (o in SIDES) for (r in 0..1) { val n = floor(way / 5.2) + i; val z = -(n * 5.2 - way) + 3; val u = chance(n * 2 + (if (o > 0) 1 else 0) + r * 71); val q = (n * 3 + r).wrap(12.0) / 11; val b = (if (o < 0) s.left else s.right)[(q * 40).toInt()].toDouble(); val hh = 2.2 + u * 5.5 + r * 3
            k.solid(k.box, M.mul(M.move(o * (6.0 + r * 4.6 + u * 1.2), f * hh, z), M.size(1.7 + u * .5, hh, 2.05)), NEON[(n * 2 + r + (if (o > 0) 3 else 0)).wrap(7.0).toInt()], windows = u + r + .01, upTo = if (f > 0) .4 + b.pow(1.2) * hh * 2.05 else 99.0) } }
        city(-1.0); g.clear(color = false); k.begin(air)
        for (i in 0 until 24) k.glow(M.mul(M.move(0.0, 0.0, 1.5 - i * 5), M.mul(M.rx(-PI / 2), M.size(60.0, 2.56, 1.0))), v(.040, .038, .095), .90, Solids.Soft.SHEET, false)
        for (i in 0 until 30) { val z = 4 - (i * 3.4 - way % 3.4); for (px in doubleArrayOf(-1.15, 1.15)) k.boxAt(px, .004, z, .04, .003, .8, v(.80, .80, .92), em = 1.0) }
        for (i in 0 until 44) for (o in SIDES) k.boxAt(o * 3.05, .02, 5 - i * 2.4 + way % 2.4, .05, .03, 1.18, hex(if (o > 0) 0x3CC8FF else 0xFF4D7E), em = 1.0)
        city(1.0); val post = hex(0x3A3A5E)
        for (i in 0 until 12) for (o in SIDES) { val z = 5 - (i * 9 - way % 9); val top = v(o * 2.5, 2.9, z); k.tube(v(o * 3.25, 0.0, z), v(o * 3.25, 2.75, z), .04, .03, post); k.tube(v(o * 3.25, 2.75, z), top, .03, .025, post); k.ball(top, v(.16, .035, .07), v(1.0, .93, .75), em = 1.0); k.glow(M.mul(M.move(top), M.size(.8)), v(1.0, .82, .52), .55); k.glow(M.flat(o * 2.2, .012, z, .75, 1.1), v(1.0, .80, .50), .20) }
        // Other lights far ahead and coming towards us.
        for (i in 0 until 5) { val coming = i % 2 == 1; val z = -(i * 23 + 7 - way * (if (coming) 1.7 else .45)).wrap(105.0) + 3; val px = if (coming) -2.1 else 2.1; for (o in SIDES) { k.ball(v(px + o * .30, .45, z), .07, if (coming) v(1.0, .97, .85) else v(1.0, .15, .12), em = 1.0); k.glow(M.mul(M.move(px + o * .30, .45, z + .05), M.size(if (coming) .75 else .35)), if (coming) v(1.0, .95, .8) else v(1.0, .2, .15), .8) }; k.ball(v(px, .55, z - .5), v(.50, .32, .9), hex(0x23233F), k.soft, sp = .8) }
        // The motorcycle, leaning into the bend.
        val bump = sin(way * 2.3) * .006 + hit * .012; k.base = M.mul(M.move(0.0, bump, 0.0), M.rz(-lean)); val turn = -way / .33; val body = hex(0xE8364F); val black = hex(0x15161F); val chrome = hex(0xB9C2D8); val jacket = hex(0x2A2D44); val pants = hex(0x22243A); val rear = .62; val front = -.86
        k.glow(M.flat(0.0, .010, 0.0, .55, 1.25), v(0.0, 0.0, .02), .8, Solids.Soft.SHADOW, false)
        for (z in doubleArrayOf(rear, front)) { val side = M.ry(PI / 2); k.solid(k.ring(if (z > 0) .34 else .26), M.mul(M.move(0.0, .335, z), M.mul(side, M.size(.25))), black, sp = .35); k.solid(k.ring(.05), M.mul(M.move(0.0, .335, z), M.mul(side, M.size(.185))), chrome, sp = 1.0); for (i in 0 until 5) { val a = turn + i * TAU / 5; k.tube(v(0.0, .335, z), v(0.0, .335 + sin(a) * .18, z + cos(a) * .18), .014, .012, chrome, sp = 1.0) } }
        k.tube(v(0.0, .335, rear), v(0.0, .50, -.05), .035, .05, black)
        for (o in SIDES) { k.tube(v(o * .085, .335, front), v(o * .085, .92, -.56), .022, .024, chrome, sp = 1.2); k.tube(v(o * .15, .32, .15), v(o * .17, .44, .93), .050, .062, chrome, sp = 1.3); k.ball(v(o * .17, .44, .93), v(.050, .050, .02), hex(0x0B0B12)); val e = .02 + .025 * s.low; k.ball(v(o * .17, .44, .95), v(e, e, .01), v(1.0, .55, .2), em = 1.0); k.glow(M.mul(M.move(o * .17, .44, .97), M.size(.20 * s.low + .12 * hit + .001)), v(1.0, .5, .15), .8) }
        k.ball(v(0.0, .48, -.10), v(.17, .19, .30), hex(0x33364F), k.soft, sp = .8); k.ball(v(0.0, .79, -.22), v(.175, .145, .33), body, k.pill, sp = 1.3); k.ball(v(0.0, .73, .36), v(.150, .055, .34), black, k.pill); k.ball(v(0.0, .77, .74), v(.115, .060, .22), body, k.pill, M.rx(.22), sp = 1.2); k.ball(v(0.0, .84, -.62), v(.17, .20, .20), body, k.pill, sp = 1.3)
        k.ball(v(0.0, .755, .945), v(.095, .030, .022), v(1.0, .14, .12), k.pill, em = 1.0); k.glow(M.mul(M.move(0.0, .755, .985), M.size(.36 + .16 * hit)), v(1.0, .12, .10), .85); k.glow(M.flat(0.0, .018, 1.45, .30, .9), v(1.0, .12, .12), .45); k.boxAt(0.0, .60, .93, .085, .05, .006, hex(0xE9E9F2), em = .35)
        k.tube(v(-.34, 1.00, -.50), v(.34, 1.00, -.50), .017, .017, black); for (o in SIDES) { k.tube(v(o * .27, 1.0, -.5), v(o * .36, 1.17, -.52), .008, .008, black); k.ball(v(o * .39, 1.19, -.52), v(.075, .046, .016), hex(0x54618F), sp = 1.6) }
        val hip = v(0.0, .88, .30); val chest = v(0.0, 1.27 + bump, -.02); val head = v(0.0, 1.52 + bump * 1.6, -.12)
        for (o in SIDES) { val hp = v(o * .12, .87, .27); val ft = v(o * .21, .40, .28); val kn = joint(hp, ft, .40, .40, v(o * .5, .15, -1.0)); k.limb(hp, kn, .092, .072, pants); k.limb(kn, ft, .068, .050, pants); k.ball(v(ft[0], ft[1] - .03, ft[2] - .04), v(.055, .052, .12), black, k.pill); val sho = v(o * .185, chest[1] + .04, chest[2]); val hand = v(o * .31, 1.02, -.47); val el = joint(sho, hand, .29, .28, v(o, -.5, .3)); k.limb(sho, el, .070, .056, jacket); k.limb(el, hand, .054, .042, jacket); k.ball(hand, .050, black) }
        k.limb(hip, chest, .150, .175, jacket); k.ball(v(0.0, chest[1] + .02, chest[2] + .01), v(.215, .13, .155), jacket, k.pill); val back = v(0.0, 0.0, .012); k.tube(mix(hip, chest, .18) + back, mix(hip, chest, .26) + back, .160, .162, hex(0xFFD45C), em = .55)
        // On its back: five little lights that move with the sound.
        for (i in 0 until 5) { val hh = .012 + .070 * band(s, i / 5.0 + .05); k.solid(k.box, M.mul(M.move((i - 2) * .046, 1.12 + hh, .245), M.mul(M.rx(-.68), M.size(.015, hh, .006))), NEON[i + 1], em = 1.0) }
        k.ball(head, v(.140, .155, .160), hex(0xF4F1FF), sp = 1.4); k.ball(v(0.0, head[1] + .012, head[2] + .004), v(.036, .160, .164), body, sp = 1.4); k.ball(v(0.0, head[1] - .01, head[2] - .055), v(.128, .062, .118), hex(0x10121C), sp = 1.8)
        k.glow(M.mul(M.move(0.0, .85, -.95), M.size(.9)), v(.9, .95, 1.0), .20); k.glow(M.flat(0.0, .016, -4.6, 1.25, 3.4), v(.95, .95, 1.0), .36)
        k.base = M.id; val fast = (speed - 5) / 19; for (i in 0 until 20) k.glow(M.mul(M.move((chance(i) - .5) * 7, .3 + chance(i + 3) * 2.6, 3.2 - (i * 1.9 + way * 1.4) % 34), M.mul(M.rx(PI / 2), M.size(.006, .3 + 1.2 * fast, 1.0))), v(.75, .85, 1.0), .45 * fast, Solids.Soft.SHADOW, true)
    }
    private companion object { val NEON = listOf(0xFF4D7E, 0xFF9A3D, 0xFFE066, 0x3FE0B0, 0x3CC8FF, 0x9A7BFF, 0xFF6BE0).map(::hex); val SIDES = doubleArrayOf(-1.0, 1.0) }
}
