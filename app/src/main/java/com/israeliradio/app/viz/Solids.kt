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

/** Draws lit solids, soft lights, shadows and clouds with two small programs. */
internal class Solids(private val g: Gl) {
    class Mesh(val buffer: Int, val n: Int)
    enum class Soft { LIGHT, SHADOW, CLOUD, SHEET }

    private class Prog(g: Gl, vertex: String, fragment: String, names: List<String>) { val p = g.program(vertex, fragment); private val at = names.associateWith { g.place(p, it) }; operator fun get(n: String) = at.getValue(n) }
    private val lit = Prog(g, LIT_V, LIT_F, listOf("VP", "M", "BEND", "C", "SUN", "SC", "SKY", "GND", "FOG", "EYE", "X", "FD", "LV"))
    private val lM = lit["M"]; private val lC = lit["C"]; private val lX = lit["X"]; private val lLV = lit["LV"]
    private val glow = Prog(g, GLOW_V, GLOW_F, listOf("VP", "M", "BEND", "C", "K", "T"))
    private val gM = glow["M"]; private val gC = glow["C"]; private val gK = glow["K"]

    private fun mesh(o: FloatArray) = Mesh(g.buffer(o), o.size / 6)
    private fun grid(nu: Int, nv: Int, f: (Double, Double) -> Pair<V, V>): Mesh {
        val o = FloatArray(nu * nv * 36); var k = 0
        fun put(p: Pair<V, V>) { for (x in p.first) o[k++] = x.toFloat(); for (x in p.second) o[k++] = x.toFloat() }
        for (i in 0 until nu) for (j in 0 until nv) { val a = f(i / nu.toDouble(), j / nv.toDouble()); val b = f((i + 1) / nu.toDouble(), j / nv.toDouble()); val c = f((i + 1) / nu.toDouble(), (j + 1) / nv.toDouble()); val d = f(i / nu.toDouble(), (j + 1) / nv.toDouble()); put(a); put(b); put(c); put(a); put(c); put(d) }
        return mesh(o)
    }
    private fun pw(x: Double, e: Double) = sign(x) * abs(x).pow(e)
    /** 1: a ball; less: the same with ever flatter sides. */
    private fun round(e: Double) = grid(28, 18) { u, w -> val a = u * TAU; val b = w * PI; val k = 2 - e
        v(pw(sin(b), e) * pw(cos(a), e), pw(cos(b), e), pw(sin(b), e) * pw(sin(a), e)) to unit(v(pw(sin(b), k) * pw(cos(a), k), pw(cos(b), k), pw(sin(b), k) * pw(sin(a), k))) }
    val ball by lazy { round(1.0) }
    val soft by lazy { round(.38) }
    val pill by lazy { round(.68) }
    val box by lazy {
        val o = ArrayList<Float>()
        for ((n, u, w) in listOf(
            Triple(v(1.0, 0.0, 0.0), v(0.0, 1.0, 0.0), v(0.0, 0.0, 1.0)), Triple(v(-1.0, 0.0, 0.0), v(0.0, 0.0, 1.0), v(0.0, 1.0, 0.0)), Triple(v(0.0, 1.0, 0.0), v(0.0, 0.0, 1.0), v(1.0, 0.0, 0.0)),
            Triple(v(0.0, -1.0, 0.0), v(1.0, 0.0, 0.0), v(0.0, 0.0, 1.0)), Triple(v(0.0, 0.0, 1.0), v(1.0, 0.0, 0.0), v(0.0, 1.0, 0.0)), Triple(v(0.0, 0.0, -1.0), v(0.0, 1.0, 0.0), v(1.0, 0.0, 0.0)),
        )) for ((a, b) in listOf(-1.0 to -1.0, 1.0 to -1.0, 1.0 to 1.0, -1.0 to -1.0, 1.0 to 1.0, -1.0 to 1.0)) { for (x in n + (u * a + w * b)) o += x.toFloat(); for (x in n) o += x.toFloat() }
        mesh(o.toFloatArray())
    }
    private val quad by lazy { mesh(floatArrayOf(-1f, -1f, 0f, 0f, 0f, 1f, 1f, -1f, 0f, 0f, 0f, 1f, 1f, 1f, 0f, 0f, 0f, 1f, -1f, -1f, 0f, 0f, 0f, 1f, 1f, 1f, 0f, 0f, 0f, 1f, -1f, 1f, 0f, 0f, 0f, 1f)) }
    private val tubes = HashMap<Int, Mesh>(); private val rings = HashMap<Int, Mesh>()
    /** One end 1 wide, the other [k]. */
    private fun tubeMesh(k: Double) = tubes.getOrPut(Math.round(k * 100).toInt()) { grid(14, 1) { u, w -> val a = u * TAU; val q = 1 + (k - 1) * w; v(cos(a) * q, w, sin(a) * q) to unit(v(cos(a), 1 - k, sin(a))) } }
    /** A tire: 1 wide, [k] thick. */
    fun ring(k: Double) = rings.getOrPut(Math.round(k * 1000).toInt()) { grid(40, 12) { u, w -> val a = u * TAU; val b = w * TAU; val q = 1 + k * cos(b); v(cos(a) * q, sin(a) * q, k * sin(b)) to v(cos(a) * cos(b), sin(a) * cos(b), sin(b)) } }

    /** Everything drawn stands on this. */
    var base = M.id
    private var bound: Mesh? = null; private var using = 0
    private var light: Light? = null
    private val f16 = FloatArray(16)
    private fun matrix(place: Int, m: DoubleArray) { for (i in 0 until 16) f16[i] = m[i].toFloat(); g.setMatrix(place, f16) }
    private fun program(p: Int) { if (using != p) { g.use(p); using = p } }
    private fun bind(m: Mesh) { if (bound !== m) { g.attribute(0, m.buffer, 3, 24, 0); g.attribute(1, m.buffer, 3, 24, 12); bound = m } }
    private fun set3(n: String, x: V) = g.set(lit[n], x[0].toFloat(), x[1].toFloat(), x[2].toFloat())

    fun begin(l: Light) {
        light = l; bound = null; using = 0; program(glow.p); matrix(glow["VP"], l.vp); g.set(glow["BEND"], l.bendX.toFloat(), l.bendY.toFloat()); g.set(glow["T"], (l.time % 3600).toFloat())
        program(lit.p); matrix(lit["VP"], l.vp); g.set(lit["BEND"], l.bendX.toFloat(), l.bendY.toFloat())
        set3("SUN", unit(l.sun)); set3("SC", l.sunColor); set3("SKY", l.sky); set3("GND", l.ground); set3("FOG", l.fog); set3("EYE", l.eye); g.set(lit["FD"], l.fogginess.toFloat())
        g.depth(true); g.depthWrite(true); g.mix(Gl.Mix.REPLACE); base = M.id
    }

    /** @param em how much it shines by itself; @param sp how shiny it is; @param windows above 0: a building whose windows are lit up to [upTo] */
    fun solid(m: Mesh, model: DoubleArray, c: V, em: Double = 0.0, sp: Double = .25, windows: Double = 0.0, upTo: Double = 0.0) {
        program(lit.p); bind(m); matrix(lM, M.mul(base, model)); g.set(lC, c[0].toFloat(), c[1].toFloat(), c[2].toFloat()); g.set(lX, em.toFloat(), sp.toFloat(), windows.toFloat(), if (windows > 0) 1f else 0f); g.set(lLV, upTo.toFloat()); g.triangles(m.n)
    }
    fun ball(p: V, s: V, c: V, shape: Mesh = ball, turned: DoubleArray? = null, em: Double = 0.0, sp: Double = .25) = solid(shape, M.mul(M.move(p), if (turned == null) M.size(s[0], s[1], s[2]) else M.mul(turned, M.size(s[0], s[1], s[2]))), c, em, sp)
    fun ball(p: V, r: Double, c: V, em: Double = 0.0, sp: Double = .25) = solid(ball, M.mul(M.move(p), M.size(r)), c, em, sp)
    fun boxAt(x: Double, y: Double, z: Double, sx: Double, sy: Double, sz: Double, c: V, em: Double = 0.0, sp: Double = .25) = solid(box, M.mul(M.move(x, y, z), M.size(sx, sy, sz)), c, em, sp)
    fun tube(a: V, b: V, ra: Double, rb: Double, c: V, em: Double = 0.0, sp: Double = .25) {
        val d = b - a; val l = len(d); val y = unit(d); val x = unit(cross(if (abs(y[1]) > .95) v(1.0, 0.0, 0.0) else v(0.0, 1.0, 0.0), y)); val z = cross(x, y)
        solid(tubeMesh(rb / ra), doubleArrayOf(x[0] * ra, x[1] * ra, x[2] * ra, 0.0, y[0] * l, y[1] * l, y[2] * l, 0.0, z[0] * ra, z[1] * ra, z[2] * ra, 0.0, a[0], a[1], a[2], 1.0), c, em, sp)
    }
    /** A tube with round ends. */
    fun limb(a: V, b: V, ra: Double, rb: Double, c: V, em: Double = 0.0, sp: Double = .25) { tube(a, b, ra, rb, c, em, sp); ball(a, ra, c, em, sp); ball(b, rb, c, em, sp) }
    fun glow(model: DoubleArray, c: V, a: Double, kind: Soft = Soft.LIGHT, add: Boolean = true) {
        program(glow.p); bind(quad); g.mix(if (add) Gl.Mix.ADD else Gl.Mix.OVER); g.depthWrite(false); matrix(gM, M.mul(base, model)); g.set(gC, c[0].toFloat(), c[1].toFloat(), c[2].toFloat(), a.toFloat()); g.set(gK, kind.ordinal.toFloat()); g.triangles(quad.n)
        g.depthWrite(true); g.mix(Gl.Mix.REPLACE)
    }

    private companion object {
        const val LIT_V = """precision highp float;attribute vec3 v;attribute vec3 n;uniform mat4 VP,M;uniform vec2 BEND;varying vec3 P,N;void main(){vec4 w=M*vec4(v,1.);P=w.xyz;N=(M*vec4(n,0.)).xyz;float d=max(0.,-w.z);w.x+=BEND.x*d*d;w.y+=BEND.y*d*d;gl_Position=VP*w;}"""
        const val LIT_F = """precision highp float;varying vec3 P,N;uniform vec3 C,SUN,SC,SKY,GND,FOG,EYE;uniform vec4 X;uniform float FD;uniform float LV;
float ss(float a,float b,float x){float t=clamp((x-a)/(b-a),0.,1.);return t*t*(3.-2.*t);}
float H(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
void main(){vec3 n=normalize(N);float d=dot(n,SUN);vec3 v=normalize(EYE-P);vec3 c=C;float em=X.x;
if(X.w>.5){
vec2 q=abs(n.x)>.5?vec2(P.z,P.y):vec2(P.x,P.y);vec2 cell=q*vec2(1.25,1.45),id=floor(cell),f=fract(cell);float w=ss(.16,.20,f.x)*ss(.84,.80,f.x)*ss(.24,.29,f.y)*ss(.78,.73,f.y)*step(abs(n.y),.5);float h=H(id+floor(X.z*50.));float lit=step(P.y,LV)*step(.16,h)+step(.86,h)*.35;vec3 warm=mix(C*1.2+.12,vec3(1.,.86,.58),step(.55,h));float top=ss(.5,.0,abs(P.y-LV))*step(abs(n.y),.5);
c=vec3(.030,.034,.075)+vec3(.02)*n.y;c=mix(c,warm*(.55+.75*lit),w*lit);c+=C*top*.55;em=1.;d=0.;}
float wrap=clamp(d*.6+.4,0.,1.);vec3 li=mix(GND,SKY,n.y*.5+.5)+SC*wrap*wrap;float sp=pow(max(0.,dot(reflect(-SUN,n),v)),26.)*X.y;float rim=pow(1.-max(0.,dot(n,v)),3.);
c=mix(c*li+SC*sp+SKY*rim*.35*(1.-em),c,em);float fd=length(P-EYE)*FD;float fog=1.-exp(-fd*fd);gl_FragColor=vec4(mix(c,FOG,fog),1.);}"""
        const val GLOW_V = """precision highp float;attribute vec3 v;uniform mat4 VP,M;uniform vec2 BEND;varying vec2 q;void main(){q=v.xy;vec4 w=M*vec4(v.xy,0.,1.);float d=max(0.,-w.z);w.x+=BEND.x*d*d;w.y+=BEND.y*d*d;gl_Position=VP*w;}"""
        const val GLOW_F = """precision highp float;varying vec2 q;uniform vec4 C;uniform float K,T;
float ss(float a,float b,float x){float t=clamp((x-a)/(b-a),0.,1.);return t*t*(3.-2.*t);}
float H(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}float n2(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);return mix(mix(H(i),H(i+vec2(1,0)),f.x),mix(H(i+vec2(0,1)),H(i+vec2(1,1)),f.x),f.y);}
void main(){float r=length(q);float a;if(K<.5){a=max(0.,1.-r);a*=a;}else if(K<1.5)a=ss(1.,.35,r);else a=ss(1.,.15,r+.55*(n2(q*2.4+T)-.5)+.25*(n2(q*6.+T)-.5));vec3 c=C.rgb;if(K>1.5)c*=.86+.22*q.y;gl_FragColor=vec4(c,a*C.a);}"""
    }
}
