package com.israeliradio.app.viz

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Someone on the way through a [World] along x. What all of them share: the land and what stands on it, the
 * song's instruments beside the road, the melody as a ribbon of light, the name of the place over the road,
 * a landmark on the horizon, and a camera that goes elsewhere when a new part of the song begins.
 */
internal abstract class Trip(stage: Stage) : Scene(stage) {
    override val wants get() = setOf(Hearing.Want.TUNE)
    protected val world = World(stage); protected val kit get() = stage.kit; protected val folk by lazy { Folk(kit) }; protected val tools by lazy { Tools(kit) }
    protected var way = 0.0; protected var speed = 2.0; protected var time = 0.0; protected var life = .4; private var view = 0; private var eye: V? = null; private var look = v(0.0, 1.0, 0.0); private var fov = .8; private var singer: List<Person> = emptyList(); private var singerKey = ""
    protected class Shot(val eye: V, val look: V, val fov: Double)
    protected abstract val shots: List<Shot>
    protected open val roadWide = 1.45; protected open val roadAt = .15
    /** Things on this side of the road too. */
    protected open val both = false; private var level = 0.0
    protected fun ground(y: Double) { level = y; kit.level = y }
    /** How fast it goes: with the song's energy, its tempo and how much is going on right now. */
    protected fun go(s: Hearing, slow: Double, fast: Double) { val dt = s.dt.toDouble(); time += dt; kit.hills.fill(0f); val e = .45 * s.song.energy + .30 * (s.low * .6 + s.mid * .6) + .25 * s.parts.level; life += (min(1.0, e) - life) * min(1.0, dt * 1.2); speed += ((slow + (fast - slow) * life) * (if (s.playing) 1.0 else 0.0) - speed) * min(1.0, dt * 1.5); way += speed * dt; swayed += dt * (1.2 + life) }
    /** (Added up picture by picture: time multiplied by something that changes would tremble more the longer it runs.) */
    private var swayed = 0.0

    /** One singer, or two, or three: the same ones as long as the song plays. */
    protected fun singers(t: SongTraits): List<Person> { val k = "${t.key} ${t.voice} ${t.singers}"; if (k != singerKey) { singerKey = k; val n = t.singers.coerceIn(1, 3); singer = List(n) { i -> val seed = Math.floorMod(t.key.hashCode(), 9973) + i * 37; /* (A clear man's or woman's voice all through: all are. Neither, and two of them: one of each.) */ val voice = if (n > 1 && t.voice == Voice.SOMEONE) (if (i % 2 == 0) Voice.WOMAN else Voice.MAN) else t.voice; val c = Person.colors(seed, keyColor(t.tonic ?: (seed % 12))); Person(seed, voice, c.first, c.second) } }; return singer }
    protected fun mouth(s: Hearing, i: Int = 0): Double = (world.sings * (.65 + .45 * sin(time * (if (s.song.rap) 17.0 else 9.0) + i * 1.9)) * (if (s.song.rap) 1.1 else 1.0 + .2 * s.tune.height)).coerceIn(0.0, 1.0)

    protected fun camera(w: Int, h: Int, s: Hearing, follow: Double = 0.0): Pair<DoubleArray, Boolean> {
        val dt = s.dt.toDouble(); if (s.parts.turned) view++; val all = shots; val shot = all[view % all.size]; val asp = w / h.toDouble(); val tall = asp < .8; val near = 1 - .10 * s.parts.level
        val sway = v(sin(time * .23) * .35, sin(time * .31) * .10, cos(time * .19) * .25); val e = (shot.eye - shot.look) * (near * (if (tall) 1.18 else 1.0)) + shot.look + sway + v(0.0, follow, 0.0); val l = shot.look + v(0.0, follow + (if (tall) .25 else 0.0), 0.0); val k = if (eye == null) 1.0 else min(1.0, dt * 1.9)
        eye = mix(eye ?: e, e, k); look = mix(look, l, k); fov += (shot.fov - fov) * k; return M.see(fov, asp, eye!!, look) to tall
    }
    /** The sky behind it all, its horizon where the camera has it. */
    protected fun horizon(w: Int, h: Int, vp: DoubleArray, s: Hearing, water: Boolean = false) { val d = lookNow - eyeNow; val l = kotlin.math.sqrt(d[0] * d[0] + d[2] * d[2]).coerceAtLeast(1e-6); val x = eyeNow[0] + d[0] / l * 400; val z = eyeNow[2] + d[2] / l * 400; fun q(i: Int) = vp[i] * x + vp[8 + i] * z + vp[12 + i]
        world.sky(w, h, q(1) / q(3) * .5 * h / min(w, h), d[0] / l, s, water); kit.again(); kit.flush() }
    protected val eyeNow get() = eye!!; protected val lookNow get() = look

    protected fun land(): Kit.Land { val t = world.tone; return Kit.Land(t.a, t.b, t.road, t.line, roadAt, roadWide, way, t.kinds, t.wet, mix(t.glow, world.accent, .5), world.spectrum[0].toDouble(), if (t.sea > .02) -7.5 - (1 - t.sea) * 22 else -999.0, mix(t.zenith, t.middle, .5) * .8) }

    /** Everything that stands beside the way. Solid things only. */
    protected fun land(s: Hearing, sunAt: V) {
        val t = world.tone; val e = eyeNow; val turn = unit(look - e); val lift = .28 + .5 * world.spectrum[0]
        val front = Kit.Far(-34.0, t.farHigh * .72, t.far, t.farTop, 3.0, way * .55, t.jag, t.town, t.flat, lift, mix(t.glow, world.accent, .3), t.snow); val back = Kit.Far(-58.0, t.farHigh * 1.9, mix(t.far, t.middle, .45), mix(t.farTop, t.horizon, .4), 11.0, way * .3, t.jag, t.town, t.flat, lift * .7, t.glow, t.snow)
        kit.far(back, world.spectrum, 125.0); if (t.sea < .5) kit.far(front, world.spectrum, 80.0)
        kit.ground(land(), 0.0, -20.0, 74.0, 40.0)
        val hop = .10 * (world.plays[Tool.DRUMS] ?: 0.0) + .05 * s.hit; val sway = Wave(.035 + .03 * life + .05 * (world.plays[Tool.VIOLIN] ?: 0.0), 0.0, swayed, 3)
        fun row(step: Double, reach: Int, z: (Int) -> Double, kind: Int, scale: (Int) -> Double, share: Double, shade: Boolean) { val n0 = floor(way / step).toInt()
            for (i in -reach..reach) { val n = n0 + i; if (chance(n * 3 + kind * 71) > share) continue; val x = n * step - way + (chance(n + kind * 17) - .5) * step * .4; val zz = z(n); val l = world.lookAt(x + way); val v3 = (chance(n * 5 + kind * 31) * 3).toInt().coerceAtMost(2); val m = when (kind) { 0, 3 -> Pieces.small(kit, l, v3); 1, 4 -> Pieces.middle(kit, l, v3); else -> Pieces.large(kit, l, v3) }
                if (!inSight(x, zz)) continue
                val y = level + (if (zz > -6) kit.hill(x) else 0.0); val k = scale(n); val model = M.mul(M.move(x, y, zz), M.mul(M.ry((chance(n + 5) - .5) * (if (kind == 1) 1.2 else .25) + (if (kind == 5) PI else 0.0)), M.size(k, k * (1 + (if (kind == 0) hop * 1.6 else 0.0)), k)))
                if (shade && abs(x) < 7) shadows += m to model; solids += Triple(m, model, if ((kind == 1 || kind == 4) && l != Look.CLASSICAL && l != Look.ELECTRONIC) sway else null) } }
        row(1.55, 9, { -1.55 - chance(it) * .35 - (roadWide - 1.45) }, 0, { .9 + .4 * chance(it + 8) }, .62, true); row(2.3, 8, { -2.9 - chance(it) * 1.1 }, 1, { .9 + .4 * chance(it + 6) }, .80, true); row(3.0, 9, { if (t.sea > .5) -5.6 - chance(it) * .8 else -6.2 - chance(it) * 1.6 }, 2, { 1.05 + .3 * chance(it + 6) }, if (t.sea > .5) .42 else .86, false)
        if (both) { row(2.3, 8, { 3.4 + chance(it + 3) * 1.1 }, 4, { .9 + .4 * chance(it + 6) }, .75, true); row(3.0, 9, { 6.6 + chance(it + 1) * 1.6 }, 5, { 1.05 + .3 * chance(it + 6) }, .8, false) }
        row(2.1, 5, { 2.75 + chance(it) * .7 + (roadWide - 1.45) }, 3, { .55 + .2 * chance(it + 4) }, .62, true)
        for ((m, model) in shadows) kit.shadow(m, model); shadows.clear(); for ((m, model, wave) in solids) kit.draw(m, model, wave = wave); solids.clear()
        Landmarks.of(s.song)?.let { name -> val x = ((26 - way * .30).wrap(46.0)) - 23; val m = Landmarks.mesh(kit, name); val k = 2.5 * (1 + .03 * s.hit); kit.draw(m, M.mul(M.move(x, level - .1, -15.5), M.mul(M.ry(.25), M.size(k))), mix(v(1.0, 1.0, 1.0), t.horizon, .12), em = .10 * t.night) }
        band(s, sunAt); arch(s)
    }
    /** Roughly: is something at this place in the picture? */
    protected fun inSight(x: Double, z: Double, room: Double = 2.4): Boolean { val m = kit.vp; val w = m[3] * x + m[7] + m[11] * z + m[15]; return w > -1.0 && abs(m[0] * x + m[4] + m[8] * z + m[12]) < w * 1.05 + room * 1.6 }
    private val shadows = ArrayList<Pair<Kit.Mesh, DoubleArray>>(); private val solids = ArrayList<Triple<Kit.Mesh, DoubleArray, Wave?>>()

    /** The instruments one hears stand beside the road, as tall as a person; each moves when it plays. */
    protected open fun band(s: Hearing, sunAt: V) {
        val list = world.there.entries.sortedBy { it.key.ordinal }; if (list.isEmpty()) return; val step = 2.7; val n0 = floor(way / step).toInt()
        for (i in -4..5) { val n = n0 + i; val x = n * step - way; val (tool, there) = list[Math.floorMod(n, list.size)]; val p = world.plays[tool] ?: 0.0; val y = level + kit.hill(x); val side = -2.15 - (roadWide - 1.45); val k = 1.35 * there * (1 + .10 * p); if (k < .05 || !inSight(x, side)) continue
            tools.stand(tool, M.mul(M.move(x, y + .06 * p, side), M.mul(M.ry(.12 * sin(time * 2 + n) * p), M.size(k))), p, time, s, world.accent) }
    }

    /** Over the road from time to time: where the song comes from. */
    protected open fun arch(s: Hearing) {
        val words = stage.words(s.song) ?: return; if (!words.hasPlace) return; val step = 40.0; val n = floor((way + 12) / step).toInt(); val x = n * step + 6 - way; if (x < -9 || x > 16 || n < 0) return; val y = kit.hill(x); val c = mix(world.accent, v(1.0, 1.0, 1.0), .15); val w = roadWide + .55
        val m = kit.mesh("arch") { for (o in SIDES) { tube(v(0.0, -.1, o), v(0.0, 2.35, o), .055, .055, v(.95, .95, .98), n = 10); ball(0.0, 2.4, o, .09, v(1.0, 1.0, 1.0), .6) }; box(0.0, 2.35, 0.0, .035, .40, 1.0, v(.13, .14, .24)); for (o in SIDES) box(0.0, 2.35 + o * .40, 0.0, .045, .03, 1.02, v(1.0, 1.0, 1.0), .7) }
        kit.draw(m, M.mul(M.move(x, y, roadAt), M.size(1.0, 1.0, w)), mix(v(1.0, 1.0, 1.0), c, .3)); val away = if (eyeNow[0] > x) 1.0 else -1.0
        kit.picture(words.texture, M.mul(M.move(x + away * .06, y + 2.35, roadAt), M.mul(M.ry(away * PI / 2), M.size(w * .97, .37, 1.0))), 0.0, 0.0, 1.0, .25, lit = .1)
    }

    /** The melody of the last seconds: a ribbon of light that starts at [from] and floats away behind. New notes sparkle. */
    protected fun ribbon(s: Hearing, from: V, back: V, high: Double, wide: Double = .10) = stage.ribbon.draw(kit, s.tune, from, back, high, wide, world, time, s.song, stage.words(s.song))
}

/** The bicycle: the land itself rises and falls with the melody, and the rider climbs the tune. Whoever sings, rides. */
internal class BikeTrip(stage: Stage) : Trip(stage) {
    override val shots = listOf(Shot(v(3.1, 1.55, 4.0), v(.25, 1.05, -.2), .80), Shot(v(-3.6, 1.9, 3.4), v(1.4, 1.0, -.6), .82), Shot(v(.6, 1.25, 4.7), v(.2, 1.1, 0.0), .80), Shot(v(4.6, .75, 1.9), v(-.2, 1.05, -.2), .74), Shot(v(1.6, 3.3, 5.2), v(.4, .8, -1.0), .86))
    private var crank = 0.0; private val rise = ArrayDeque<Double>(); private var made = 0L; private var soft = .5; private var follow = 0.0
    private fun wheel() = kit.mesh("wheel") { ring(v(0.0, 0.0, 0.0), .325, .058, hex(0x20222E), n = 32); ring(v(0.0, 0.0, 0.0), .295, .030, hex(0xD8DCE6), n = 32); for (i in 0 until 14) { val a = i * TAU / 14; tube(v(0.0, 0.0, 0.0), v(cos(a) * .295, sin(a) * .295, 0.0), .0045, .0045, hex(0xD8DCE6), n = 4) }; ball(v(0.0, 0.0, 0.0), v(.032, .032, .05), hex(0xD8DCE6), fine = 8) }
    private fun frame() = kit.mesh("bike") { val c = v(1.0, 1.0, 1.0); val steel = hex(0xD8DCE6); val dark = hex(0x20222E); val rear = v(-.52, .34, 0.0); val front = v(.55, .34, 0.0); val low = v(-.08, .30, 0.0); val seat = v(-.24, .87, 0.0); val head = v(.40, .84, 0.0)
        for ((a, b, r) in listOf(Triple(low, seat, .021), Triple(low, head, .026), Triple(seat, head, .023), Triple(low, rear, .014))) tube(a, b, r, r, c); for (o in SIDES) { tube(seat + v(0.0, 0.0, o * .02), rear + v(0.0, 0.0, o * .045), .011, .011, c, n = 7); tube(v(.42, .74, o * .03), front + v(0.0, 0.0, o * .045), .015, .012, c, n = 8) }
        tube(head, v(.40, .97, 0.0), .018, .018, steel); hose(listOf(v(.40, .97, 0.0), v(.47, .99, 0.0)), .014, steel); hose(listOf(v(.36, .96, -.24), v(.46, .99, -.15), v(.47, .99, 0.0), v(.46, .99, .15), v(.36, .96, .24)), .013, steel); for (o in SIDES) tube(v(.36, .96, o * .24), v(.42, .98, o * .19), .018, .018, dark, n = 8)
        tube(seat, v(-.27, .95, 0.0), .014, .014, steel); ball(v(-.27, .97, 0.0), v(.15, .03, .065), dark, soft = .7); ring(v(low[0], low[1], .045), .095, .10, steel, n = 20); ball(v(.50, .80, 0.0), v(.045, .045, .045), steel, fine = 9); ball(v(.535, .80, 0.0), v(.016, .036, .036), hex(0xFFF2C0), 1.2, fine = 9)
        for ((q, r) in listOf(rear to .36, front to .36)) ring(q, r, .022, c, n = 22, part = .42, turn = M.rz(.5)); box(-.60, .72, 0.0, .15, .012, .06, steel) }

    override fun draw(w: Int, h: Int, s: Hearing, cover: Cover) {
        go(s, 1.4, 6.4); val dt = s.dt.toDouble(); val t = s.song; world.step(s, way); hills(s)
        crank += speed / .34 / 2.6 * dt; val people = singers(t); val here = kit.hill(0.0); follow += (here - follow) * min(1.0, dt * 3); val (vp, _) = camera(w, h, s, follow * .85); val sun = world.sunFrom(); g.view(w, h); g.depthWrite(true); g.clear()
        kit.begin(world.light(vp, eyeNow, sun), v(1.0, 2.1 + here, 1.2), mix(world.tone.glow, world.accent, .5) * (.35 + .9 * world.tone.night)); land(s, sun)
        for ((i, p) in people.withIndex()) rider(s, p, i, people.size, true); for ((i, p) in people.withIndex()) rider(s, p, i, people.size, false)
        horizon(w, h, vp, s); ribbon(s, v(.05, 1.62 + here, 0.0), v(-1.55, .10, -.25), 1.35); world.weather(s, eyeNow, lookNow, speed); kit.end()
    }
    /** The land that comes along in front has the shape of the melody that was heard just now. */
    private fun hills(s: Hearing) {
        val step = 32.0 / 23; soft += ((if (s.tune.heard) s.tune.height.toDouble() else .4) - soft) * min(1.0, s.dt * 2.2); val n = floor(way / step).toLong(); if (rise.isEmpty()) { made = n; repeat(26) { rise.addLast(0.0) } }
        val high = (.55 + .75 * s.song.energy) * (if (s.song.talk) .2 else 1.0); while (made < n) { made++; rise.removeFirst(); rise.addLast((soft - .5) * 1.9 * high) }
        val f = way / step - n; for (i in 0 until 24) { val e = f * f * (3 - 2 * f); val edge = if (i > 20) (24 - i) / 4.0 else 1.0; kit.hills[i] = ((rise[i] * (1 - e) + rise[i + 1] * e) * edge).toFloat() }
    }
    private fun rider(s: Hearing, p: Person, i: Int, n: Int, shadow: Boolean) {
        val x = -.55 * i + .25 * (n - 1); val z = (if (n == 1) .1 else (i - (n - 1) / 2.0) * -1.0 + .1); val y = kit.hill(x); val slope = (kit.hill(x + .5) - kit.hill(x - .5)); val c = crank + i * 1.3; val bob = abs(sin(c)) * .014 + s.hit * .018; val lean = sin(time * .9 + i) * .04; val base = M.mul(M.move(x, y, z), M.mul(M.rz(kotlin.math.atan(slope) * .9), M.rx(lean)))
        val hard = (life * .6 + max(0.0, slope) * 1.2).coerceIn(0.0, 1.0); val hip = v(-.23 + .05 * hard, 1.04 + bob + .05 * hard, 0.0); val chest = v(.06 + .06 * hard, 1.45 + bob - .05 * hard, 0.0); val head = v(.17 + .07 * hard, 1.69 + bob * 1.5 - .07 * hard, 0.0)
        val feet = SIDES.map { o -> val a = -c + (if (o > 0) 0.0 else PI); v(-.08 + cos(a) * .165, .30 + sin(a) * .165 - .02, o * .10) }; val pose = Folk.Pose(hip, chest, head, SIDES.map { v(.40, 1.0, it * .21) }, feet, nod = .10 * s.hit - .06 + .10 * hard - .12 * world.sings, elbowDir = v(-.2, -1.0, 0.0), turn = -.35 * (.5 + .5 * sin(time * .37 + i)) * (if (eyeNow[2] > 0) 1 else -1))
        if (shadow) { kit.shadow(frame(), base); for (q in listOf(-.52, .55)) kit.shadow(wheel(), M.mul(base, M.move(q, .34, 0.0))); folk.draw(p, pose, base, 0.0, shadow = true); return }
        kit.draw(frame(), base, mix(world.accent, p.shirt, .2), sp = .8); for (q in listOf(-.52, .55)) kit.draw(wheel(), M.mul(base, M.mul(M.move(q, .34, 0.0), M.rz(-way / .34))), sp = .6)
        for (o in SIDES) { val a = -c + (if (o > 0) 0.0 else PI); val e = v(-.08 + cos(a) * .165, .30 + sin(a) * .165, o * .085); folk.bone(v(-.08, .30, o * .06), e, .013, .011, hex(0xD8DCE6), base); folk.dot(e + v(0.0, 0.0, o * .03), v(.05, .013, .035), hex(0x20222E), base) }
        folk.draw(p, pose, base, mouth(s, i), if (s.song.voice == Voice.NONE) 2 else if (p.seed % 2 == 0) 1 else 0)
    }
}
