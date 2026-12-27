package com.israeliradio.app.viz

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/**
 * A river between mountains. Whoever sings is in the boat ahead, the instruments ride on rafts around it, and the
 * melody rises from the boat. Each mountain is a part of the sound: bass far out, high sounds by the water, left and
 * right as one hears them. The style decides what they are made of: pines, desert, ice, lava, light.
 */
internal class PeaksTrip(stage: Stage) : Trip(stage) {
    override val wants get() = setOf(Hearing.Want.TUNE, Hearing.Want.SIDES)
    override val shots = listOf(Shot(v(.45, .95, 1.5), v(0.0, .50, -3.4), .95), Shot(v(-.9, .55, .4), v(.35, .55, -3.6), .92), Shot(v(.2, 2.1, 2.0), v(0.0, .35, -4.0), .98), Shot(v(1.1, .70, -.4), v(-.7, .55, -4.2), .95))
    private companion object {
        const val NX = 97; const val NZ = 84; const val STEP = .26
        val X = DoubleArray(NX) { val q = it / (NX - 1.0) * 2 - 1; sign(q) * (abs(q) * 2.6 + abs(q).pow(2.3) * 6.4) }
        val INDEX = ShortArray((NX - 1) * (NZ - 1) * 6).also { o -> var k = 0; for (j in 0 until NZ - 1) for (i in 0 until NX - 1) { val a = j * NX + i; for (x in intArrayOf(a, a + 1, a + NX, a + 1, a + NX + 1, a + NX)) o[k++] = x.toShort() } }
        fun hs(a: Double, b: Double): Double { val s = sin(a * 127.1 + b * 311.7) * 43758.5453; return s - floor(s) }
        fun sm(t: Double) = t * t * (3 - 2 * t)
        fun noise(x: Double, y: Double): Double { val i = floor(x); val j = floor(y); val a = sm(x - i); val b = sm(y - j); val j0 = j.wrap(4096.0); val j1 = (j0 + 1) % 4096; return (hs(i, j0) * (1 - a) + hs(i + 1, j0) * a) * (1 - b) + (hs(i, j1) * (1 - a) + hs(i + 1, j1) * a) * b }
        /** [jag] 1: sharp ridges, 0: soft hills; [flat]: table mountains. */
        fun shape(x0: Double, y0: Double, jag: Double, flat: Double): Double { var x = x0; var y = y0; var s = 0.0; var a = .56; var m = 1.0; repeat(4) { val n = noise(x, y); val r = 1 - abs(n * 2 - 1); s += a * (r * r * m * jag + n * (1 - jag) * .85); m = min(1.0, r * 1.4); a *= if (jag > .5) .47 else .36; x = x * 2.07 + 5; y *= 2.07 }; if (flat > .02) { val t = sm(((noise(x0 * .9 + 3, y0 * .9) - .42) / .14).coerceIn(0.0, 1.0)) * .85 + .06 * noise(x0 * 5, y0 * 5); s = s * (1 - flat) + t * flat }; return s }
        fun river(z: Double) = sin(z * .16) * .70 + sin(z * .067) * .9
    }
    private val land = FloatArray(NX * NZ * 4); private val normal = FloatArray(NX * NZ * 3); private var last: DoubleArray? = null; private var changed = true; private val rows = ArrayDeque<DoubleArray>()
    private var n = 0L; private var part = 0.0; private var lift = 1.0; private var vb = 0; private var nb = 0
    private val water by lazy { room(floatArrayOf(-12f, 0f, 3f, 0f, 12f, 0f, 3f, 0f, -12f, 0f, -30f, 0f, 12f, 0f, 3f, 0f, 12f, 0f, -30f, 0f, -12f, 0f, -30f, 0f)) }
    private val index by lazy { room(INDEX) }

    /** One line across the valley, [n] steps from the start: heights, then how loud the sound was there. */
    private fun line(n: Long, l: FloatArray, r: FloatArray, quiet: Boolean): DoubleArray {
        val a = DoubleArray(NX * 2); val z = n * STEP; val bend = river(z); val end = Hearing.BANDS - 1; val t = world.tone; val e = world.energy
        for (i in 0 until NX) {
            val wx = X[i]; val d = abs(wx - bend); val q = ((d - .80) / 6.0).coerceIn(0.0, 1.0); val f = (1 - q.pow(.62)) * (Hearing.BANDS - 5) + 1; val k = floor(f).toInt(); val u = f - k; val b = if (wx < bend) l else r
            val v = if (quiet) .3 else (b[k] * (1 - u) + b[k + 1] * u) * .8 + .2 * b[min(end, k + 3)]; val bank = ((d - .74) / .85).coerceIn(0.0, 1.0); val base = .24 + .95 * q
            a[i] = bank * bank * (3 - 2 * bank) * shape(wx * .46 + 40, z * .46, .25 + .75 * t.jag + .15 * t.snow, t.flat) * (base + v.pow(1.5) * (1.0 + (2.6 + 1.4 * e) * q)) * 1.45 - .06 * (1 - bank); a[NX + i] = v
        }
        return a
    }
    private fun put(q: DoubleArray) {
        System.arraycopy(land, NX * 4, land, 0, land.size - NX * 4); System.arraycopy(normal, NX * 3, normal, 0, normal.size - NX * 3)
        for (j in 0 until NZ - 1) { val z = (2.4 - j * STEP).toFloat(); for (i in 0 until NX) land[(j * NX + i) * 4 + 2] = z }
        val o0 = (NZ - 1) * NX; val z = (2.4 - (NZ - 1) * STEP).toFloat(); val before = last
        for (i in 0 until NX) { val o = o0 + i; land[o * 4] = X[i].toFloat(); land[o * 4 + 1] = q[i].toFloat(); land[o * 4 + 2] = z; land[o * 4 + 3] = q[NX + i].toFloat(); val l = max(0, i - 1); val r = min(NX - 1, i + 1); normal[o * 3] = (-(q[r] - q[l]) / (X[r] - X[l])).toFloat(); normal[o * 3 + 1] = 1f; normal[o * 3 + 2] = if (before != null) ((q[i] - before[i]) / STEP).toFloat() else 0f }
        last = q; changed = true; rows.addLast(q); if (rows.size > NZ) rows.removeFirst()
    }
    /** How far along the valley the point [z] in front of the camera is. */
    private fun along(z: Double) = (n - NZ + part) * STEP + (2.4 - z)
    private fun height(x: Double, z: Double): Double { val j = ((2.4 - z) / STEP + part).toInt().coerceIn(0, rows.size - 1); val q = rows[j]; var i = 0; while (i < NX - 2 && X[i + 1] < x) i++; val f = ((x - X[i]) / (X[i + 1] - X[i])).coerceIn(0.0, 1.0); return (q[i] * (1 - f) + q[i + 1] * f) * lift }

    override fun draw(w: Int, h: Int, s: Hearing, cover: Cover) {
        val dt = s.dt.toDouble(); go(s, .9, 3.4); world.step(s, way); if (n == 0L) repeat(NZ) { put(line(n++, s.left, s.right, true)) }
        part += speed * dt / STEP; while (part >= 1) { part--; put(line(n++, s.left, s.right, !s.playing)) }
        // The sound also lifts what is already there: the land breathes with the bass, and stands up in the big parts.
        lift += ((.72 + .30 * s.bass + .12 * s.hit + .22 * s.parts.level) - lift) * min(1.0, dt * 7)
        val x0 = river(along(-2.6)); val (vp0, _) = camera(w, h, s); val vp = M.mul(vp0, M.move(-x0, 0.0, 0.0)); val eye = eyeNow + v(x0, 0.0, 0.0); val t = world.tone; val sun = unit(v(t.sunX * 1.6, .40 + t.sunY, -.55)); g.view(w, h); g.depthWrite(true); g.clear()
        val light = world.light(vp, eye, sun).let { Light(it.vp, it.eye, it.sun, it.sunColor, it.sky, it.ground, it.fog, it.fogginess * 2.1, it.time) }; kit.begin(light, v(x0, 1.0, -2.0), mix(t.glow, world.accent, .4) * (.3 + .9 * t.night)); kit.end()
        if (vb == 0) { vb = room(land); nb = room(normal) } else if (changed) { g.update(vb, land); g.update(nb, normal) }; changed = false
        fun go(name: String, vs: String, fr: String): Int { val p = stage.program(name, vs, fr); g.use(p); for (i in 0 until 16) f16[i] = vp[i].toFloat(); g.setMatrix(stage.place(p, "VP"), f16); set(p, "T", time % 3600); set(p, "ZO", along(0.0) % 200); set(p, "SCR", part * STEP); set(p, "LIFT", lift); set(p, "HIT", s.hit.toDouble()); set(p, "FD", light.fogginess)
            fun c(n: String, x: V) = set(p, n, x[0], x[1], x[2])
            c("FOG", light.fog); c("EYE", eye); c("SUN", sun); c("SC", light.sunColor); c("SKY", light.sky); c("LOW", t.a); c("GRASS", t.b); c("ROCK", t.far); c("TOP", t.farTop); c("AC", world.accent); set(p, "KIND", t.kinds[3], t.kinds[4], min(1.0, t.jag * .9 + t.kinds[0] * .3), t.kinds[6]); c("SEA", mix(t.zenith, t.middle, .45)); return p }
        fun ground(up: Double) { val p = go("peaks", LAND_V, LAND_F); g.attributeOff(2); g.attribute(0, vb, 4); g.attribute(1, nb, 3); set(p, "F", up); g.triangles(index, INDEX.size); g.attributeOff(1) }
        // First upside down, as it is seen in the water; then the water; then everything itself.
        g.depth(true); g.mix(Gl.Mix.REPLACE); ground(-1.0); horizon(w, h, vp0, s, true); g.clear(color = false); g.mix(Gl.Mix.OVER); g.depthWrite(false); go("river", WATER_V, WATER_F); g.attributeOff(1); g.attributeOff(2); g.attribute(0, water, 4); g.triangles(6); g.depthWrite(true); g.mix(Gl.Mix.REPLACE); ground(1.0); kit.again(); shore(s); boats(s, x0)
        ribbon(s, v(x0 - .02, 1.25, -2.6), v(-.66, .13, -.34), 1.05, .085); world.weather(s, eye, lookNow + v(x0, 0.0, 0.0), 0.0); kit.end()
    }
    private val f16 = FloatArray(16)
    private fun seen(x: Double, z: Double, room: Double): Boolean { val m = kit.vp; val w = m[3] * x + m[7] * .4 + m[11] * z + m[15]; return w > .1 && abs(m[0] * x + m[4] * .4 + m[8] * z + m[12]) < w * 1.05 + room }
    /** Trees, houses and what else the style has, on the banks and slopes. */
    private fun shore(s: Hearing) {
        val step = .62; val start = floor(along(1.0) / step).toLong(); val look = s.song.look; val sway = Wave(.04 + .03 * life, 0.0, time * 1.4, 3)
        for (i in 0..24) for ((k, o) in SIDES.withIndex()) { val m = start + i; val r = chance(m.toInt() * 5 + k * 31); if (r > .84) continue; val z = 2.4 - (m * step - (n - NZ + part) * STEP); if (z > .1 || z < -14) continue; val d = .98 + 1.7 * chance(m.toInt() * 3 + k * 17).pow(1.6); val x = river(along(z)) + o * d; if (!seen(x, z, .8)) continue; val y = height(x, z); if (y > 1.25) continue; val kind = (chance(m.toInt() * 7 + k * 13) * 3).toInt().coerceAtMost(2); val house = r < .13 && d < 1.7
            val mesh = if (house) Pieces.large(kit, look, kind) else if (r < .30) Pieces.small(kit, look, kind) else Pieces.middle(kit, look, kind); val size = (if (house) .30 else if (r < .30) .42 else .36) * (.85 + .35 * chance(m.toInt() + 77)) * (1 + .05 * s.hit); kit.draw(mesh, M.mul(M.move(x, y - .02, z), M.mul(M.ry(-o * .55 + chance(m.toInt() + 5) * .5), M.size(size))), wave = if (house || look == Look.CLASSICAL || look == Look.ELECTRONIC) null else sway) }
        Landmarks.of(s.song)?.let { name -> val z = -13.5; kit.draw(Landmarks.mesh(kit, name), M.mul(M.move(river(along(z)) * .7 + river(along(-2.6)) * .3, -.05, z), M.size(1.75 * (1 + .03 * s.hit))), mix(v(1.0, 1.0, 1.0), world.tone.horizon, .15), em = .12 * world.tone.night) }
    }
    private fun boats(s: Hearing, x0: Double) {
        val bob = .02 * sin(time * 1.7) + .03 * s.hit; val m = M.mul(M.move(x0, bob, -2.6), M.mul(M.ry(PI / 2 + .5), M.mul(M.rz(.05 * sin(time * 1.2)), M.size(.60)))); val hull = kit.mesh("boat") { hose((0..14).map { val t = it / 14.0 * 2 - 1; v(t * 1.15, .10 + .30 * t * t * t * t, 0.0) }, .24, hex(0x8A4B2A), n = 10, wide = { t -> .22 + 3.0 * t * (1 - t) }); for (o in SIDES) hose((0..14).map { val t = it / 14.0 * 2 - 1; v(t * 1.15, .27 + .28 * t * t * t * t, o * .235 * (1 - t * t * .92)) }, .025, hex(0xF2E2C4), n = 6); ball(v(0.0, .235, 0.0), v(.95, .02, .20), hex(0xB98452)); for (o in SIDES) { ball(o * 1.17, .56, 0.0, .07, hex(0xFFD98A), 1.3); tube(v(o * 1.15, .38, 0.0), v(o * 1.17, .52, 0.0), .014, .014, hex(0x3A2A22), n = 6) } }
        kit.draw(hull, m, sp = .5); mirror(hull, m)
        val people = singers(s.song); if (s.song.voice == Voice.NONE) { val list = world.there.entries.sortedByDescending { it.value * 10 + (world.plays[it.key] ?: 0.0) }; list.firstOrNull()?.let { (t, k) -> tools.stand(t, M.mul(m, M.mul(M.move(0.0, .25, 0.0), M.mul(M.ry(-PI / 2 - .5), M.size(1.35 * k)))), world.plays[t] ?: 0.0, time, s, world.accent, shadow = false) } }
        else for ((i, p) in people.withIndex()) { val x = (i - (people.size - 1) / 2.0) * .62; val q = s.clock * PI + i; val arm = .35 + .35 * world.sings; folk.draw(p, Folk.Pose(v(0.0, .895, 0.0), v(.02, 1.31 + .015 * sin(q * 2), 0.0), v(.05, 1.54 + .015 * sin(q * 2), 0.0), listOf(v(.24, 1.30 - .05 * sin(q), .10), v(.10 + .12 * sin(q * .5), 1.05 + arm * (.6 + .4 * sin(q * .5)), .42)), SIDES.map { v(.0, .0, it * .10) }, nod = .15 * world.sings), M.mul(m, M.mul(M.move(x, .25, 0.0), M.ry(-PI / 2 - .9 + .25 * sin(time * .5 + i)))), mouth(s, i)); if (i == 0) folk.bone(v(x + .10, 1.62, .24), v(x + .06, 1.76, .19), .022, .034, hex(0x2A2A32), m) }
        val raft = kit.mesh("raft") { for (i in 0..5) tube(v(-.75, 0.0, (i - 2.5) * .19), v(.75, 0.0, (i - 2.5) * .19), .10, .10, hex(0x9A6B42) * (.9 + .08 * (i % 3)), n = 8); for (x in SIDES) box(x * .5, .09, 0.0, .05, .03, .56, hex(0x6A4428)) }
        val list = world.there.entries.sortedBy { it.key.ordinal }; for ((i, e) in list.withIndex()) { val (t, k) = e; if (s.song.voice == Voice.NONE && i == 0 && list.size > 1) continue; val p = world.plays[t] ?: 0.0; val z = -1.25 - i * 1.02 - (if (i >= 1) .75 else 0.0); val o = if (i % 2 == 0) -1 else 1; val x = river(along(z)) + o * .50; val up = .02 * sin(time * 1.9 + i * 2) + .05 * p; val q = M.mul(M.move(x, up, z), M.mul(M.ry(.12 * sin(time * .6 + i) - o * .15), M.mul(M.rz(.04 * sin(time * 1.5 + i)), M.size(.44 * k)))); if (k < .05) continue; kit.draw(raft, q); mirror(raft, q); val up2 = M.mul(q, M.mul(M.move(0.0, .10, 0.0), M.size(1.15))); tools.stand(t, up2, p, time, s, world.accent, shadow = false); mirror(tools.mesh(t), up2) }
    }
    /** Its picture in the water. */
    private fun mirror(m: Kit.Mesh, model: DoubleArray) = kit.glass(m, M.mul(M.size(1.0, -1.0, 1.0), model), mix(world.tone.middle, v(1.0, 1.0, 1.0), .3) * .8, .30, 0.0)
}
private const val PART = """precision highp float;uniform float T,ZO,HIT,FD;uniform vec3 FOG,EYE,SUN,SC,SKY,LOW,GRASS,ROCK,TOP,AC,SEA;uniform vec4 KIND;varying vec3 P;
float ss(float a,float b,float x){float t=clamp((x-a)/(b-a),0.,1.);return t*t*(3.-2.*t);}
float H(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
float n2(vec2 p,float w){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);float a=mod(i.y,w),b=mod(i.y+1.,w);return mix(mix(H(vec2(i.x,a)),H(vec2(i.x+1.,a)),f.x),mix(H(vec2(i.x,b)),H(vec2(i.x+1.,b)),f.x),f.y);}
"""
private const val LAND_V = """precision highp float;attribute vec4 v;attribute vec3 n;uniform mat4 VP;uniform float F,LIFT,SCR;varying vec3 P,N;varying float W;void main(){float k=v.y>0.?LIFT:1.;P=vec3(v.x,v.y*k,v.z+SCR);N=vec3(n.x*k,1.,n.z*k);W=v.w;gl_Position=VP*vec4(P.x,P.y*F,P.z,1.);}"""
private const val LAND_F = PART + """uniform float F;varying vec3 N;varying float W;void main(){if(P.y<-.02)discard;vec3 n=normalize(N);vec2 q=vec2(P.x,P.z-ZO);vec3 e=EYE-P;float l=length(e);float nr=ss(9.,1.5,l);
float g=n2(q*1.7,340.)*.5+n2(q*5.,1000.)*.3+mix(.1,n2(q*17.,3400.)*.25,nr);vec2 bump=vec2(n2(q*9.,1800.)-.5,n2(q*9.+31.,1800.)-.5)*.9*nr;n=normalize(n+vec3(bump.x,0.,bump.y)*(1.2-n.y));
float up=n.y;vec3 grass=mix(LOW,GRASS,g*1.2);vec3 c=mix(grass,mix(ROCK*.85,ROCK*1.35+.05,g),ss(.86,.55,up+.18*(g-.5)));c=mix(c,LOW*1.12,ss(.16,.02,P.y+.05*g));
float strata=.5+.5*sin(P.y*16.+g*5.);c*=.90+.16*strata*ss(.8,.4,up);float hi=ss(1.05,1.9,P.y+.55*g);c=mix(c,TOP*1.1+.06,hi*.55);
float snow=ss(1.35,1.95,P.y+.6*g+.55*up-.45)*KIND.z*(1.-KIND.y);c=mix(c,vec3(.90,.94,1.),snow);
float d=clamp(dot(n,SUN)*.68+.32,0.,1.);vec3 li=SKY*(.45+.55*up)+SC*d*d*1.35;vec3 o=c*li;o+=SC*pow(1.-clamp(dot(n,e/l),0.,1.),3.)*.16;
float ln=ss(.06,.0,abs(fract(P.y*3.5-T*.05)-.5));o+=AC*ln*ss(.45,.95,W)*(.55+.7*HIT)*exp(-l*.10);
if(KIND.x>.01){vec2 u=abs(fract(q*1.6)-.5);float w=.02+.004*l;float gr=max(ss(.5-w*2.,.5,u.x),ss(.5-w*2.,.5,u.y));o=mix(o,LOW*.35+mix(AC,vec3(.16,.85,1.),.5)*gr*(.6+1.3*W),KIND.x);}
if(KIND.y>.01){float cr=abs(n2(q*1.3+3.,260.)-.5)+abs(n2(q*3.1,620.)-.5)*.45;o+=vec3(1.,.32,.06)*ss(.085,.0,cr)*(.5+1.4*W)*KIND.y;}
if(KIND.w>.01){o=mix(o,mix(GRASS,TOP,step(.5,fract(P.y*2.2+g*.2)))*li*1.05,KIND.w*.8);}
o*=mix(.62,1.,ss(.0,.35,P.y));float f=l*FD;o=mix(o,FOG,1.-exp(-f*f));if(F<0.)o=o*.70+SEA*.08;gl_FragColor=vec4(o,1.);}"""
private const val WATER_V = "precision highp float;attribute vec4 v;uniform mat4 VP;varying vec3 P;void main(){P=v.xyz;gl_Position=VP*vec4(v.xyz,1.);}"
private const val WATER_F = PART + """void main(){vec2 q=vec2(P.x,P.z-ZO);vec3 e=EYE-P;float l=length(e);float a=n2(vec2(q.x*7.,q.y*13.)+T*.8,2600.),b=n2(vec2(q.x*19.,q.y*31.)-T*1.1,6200.);float r=a*.55+b*.45;
vec3 h=normalize(SUN+e/l);float gl=pow(clamp(h.y+(r-.5)*.22,0.,1.),90.)*.8+ss(.70,.92,r)*.10;float fr=pow(1.-clamp(e.y/l,0.,1.),2.);vec3 c=SEA*(.55+.5*r)+SC*gl*(1.+.6*HIT)+AC*ss(.70,.9,b)*.18;
float al=mix(.62,.26,fr)+gl*.35;if(KIND.y>.01){float cr=n2(q*3.+vec2(0.,T*.5),600.);c=mix(c,mix(vec3(.95,.22,.03),vec3(1.,.78,.25),ss(.35,.8,cr))*(.8+.4*HIT),KIND.y);al=mix(al,.97,KIND.y);}
if(KIND.x>.01){vec2 u=abs(fract(q*1.6+vec2(0.,0.))-.5);float w=.02+.004*l;c=mix(c,vec3(.02,.01,.08)+AC*max(ss(.5-w*2.,.5,u.x),ss(.5-w*2.,.5,u.y)),KIND.x);al=mix(al,.72,KIND.x);}
float f=l*FD;float fg=1.-exp(-f*f);gl_FragColor=vec4(mix(c,FOG,fg),clamp(mix(al,.98,fg),0.,1.));}"""
