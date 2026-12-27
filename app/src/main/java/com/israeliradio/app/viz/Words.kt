package com.israeliradio.app.viz

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What is written in the pictures, as one picture of [SIZE] × [SIZE]: the place with its flag (upper quarter),
 * the title (second), the artist (third), then eight letters of the song's language and the flag alone.
 */
class Writing(val argb: IntArray, val hasPlace: Boolean, val hasTitle: Boolean, val hasFlag: Boolean, /** the title and the artist read from right to left */ val rtl: Boolean) { companion object { const val SIZE = 512 } }

/** [Writing] on the graphics chip. */
internal class Words(val texture: Int, val hasPlace: Boolean, val hasTitle: Boolean, val hasFlag: Boolean, val rtl: Boolean) {
    /** Where the letter [i] stands: x, y, width, height in parts of the whole. */
    fun letter(i: Int) = doubleArrayOf((i % 8) / 8.0, .75, .125, .125)
}

/** The melody as a ribbon of light: as high as it is sung, as wide as it is loud, in pieces when it is rapped, side by side when several sing. Letters of the song's language (or notes) ride on it. */
internal class Ribbon(private val g: Gl) {
    private val data = FloatArray((Tune.KEEP - 1) * 6 * 8); private val buffer by lazy { g.buffer(data) }
    private val program by lazy { g.program("precision highp float;attribute vec4 v;attribute vec4 n;uniform mat4 VP;varying vec4 c;varying float q;void main(){c=n;q=v.w;gl_Position=VP*vec4(v.xyz,1.);}", "precision highp float;varying vec4 c;varying float q;uniform float G;void main(){float d=abs(q);float a=G>.5?pow(max(0.,1.-d),2.)*.55:smoothstep(1.,.72,d);vec3 k=G>.5?c.rgb:mix(c.rgb,vec3(1.),pow(max(0.,1.-d*1.6),2.)*.65);gl_FragColor=vec4(k,a*c.a);}") }
    private var mv = -1; private var glow = -1; private val f16 = FloatArray(16); private val strong = FloatArray(Tune.KEEP); private val line = FloatArray(Tune.KEEP * 5); private var seen = 0; private var push = .5f

    /** Where the ribbon is, [age] seconds ago. */
    fun at(t: Tune, from: V, back: V, high: Double, age: Double): V { val i = (Tune.KEEP - 1 - (age / STEP)).toInt().coerceIn(0, Tune.KEEP - 1); val h = t.past[i].let { if (it < 0) .5f else it }; return from + back * age + v(0.0, (h - .5) * high * min(1.0, .35 + age * 2.0), 0.0) }
    fun draw(kit: Kit, t: Tune, from: V, back: V, high: Double, wide: Double, w: World, time: Double, song: SongTraits, words: Words?, rows: Int = song.singers) {
        if (program == 0) return; if (mv < 0) { mv = g.place(program, "VP"); glow = g.place(program, "G") }
        push += ((.45 + .55 * max(w.sings, .5 * w.energy)).toFloat() - push) * .09f; val moved = t.moved.toInt(); if (moved > 0) { System.arraycopy(strong, moved, strong, 0, strong.size - moved); for (i in strong.size - moved until strong.size) strong[i] = push }
        kit.end(); g.use(program); for (i in 0 until 16) f16[i] = kit.vp[i].toFloat(); g.setMatrix(mv, f16); g.depth(true); g.depthWrite(false); val n = Tune.KEEP; val c0 = w.accent
        // (Smoothed once more here: a ribbon has no corners.)
        for (row in 0 until rows.coerceIn(1, 3)) {
            var k = 0; val off = v(0.0, row * wide * -1.7, row * -.10); fun y(i: Int): Float { var s = 0f; var m = 0; for (j in i - 11..i + 11) if (j in 0 until n && t.past[j] >= 0) { val q = 12 - kotlin.math.abs(i - j); s += t.past[j] * q; m += q }; return if (m == 0) -1f else s / m }
            // First the line itself, then a band around it: neighbours share their edges, so it has no teeth.
            for (i in 0 until n) { val yy = y(i); line[i * 5 + 3] = if (yy < 0) 0f else 1f; val age = (n - 1 - i) * STEP; val h = if (yy < 0) (if (i > 0) line[i * 5 + 4] else .5f) else yy; line[i * 5 + 4] = h; val q = from + off + back * age.toDouble(); line[i * 5] = q[0].toFloat(); line[i * 5 + 1] = (q[1] + (h - .5) * high * min(1.0, .35 + age * 2.0) + sin(time * 2 - age * 3.0) * .03).toFloat(); line[i * 5 + 2] = q[2].toFloat() }
            for (pass in 0..1) { k = 0
                fun put(i: Int, o: Float) { val a = max(0, i - 2) * 5; val b = min(n - 1, i + 2) * 5; val dx = line[b] - line[a]; val dy = line[b + 1] - line[a + 1]; val l = sqrt(dx * dx + dy * dy).coerceAtLeast(1e-6f); val yy = line[i * 5 + 4]; val h = (wide * strong[i] * (1 + .5 * yy) * (if (pass == 0) 1.0 else 2.6)).toFloat() * o; val c = mix(c0, hue(yy * .72 + .02, 1.0, .15), .55)
                    val age = n - 1 - i; val on = line[i * 5 + 3] > 0 && line[max(0, i - 1) * 5 + 3] > 0 && line[min(n - 1, i + 1) * 5 + 3] > 0 && (!song.rap || (i + seen) % 9 < 6); data[k++] = line[i * 5] - dy / l * h; data[k++] = line[i * 5 + 1] + dx / l * h; data[k++] = line[i * 5 + 2]; data[k++] = o; data[k++] = c[0].toFloat(); data[k++] = c[1].toFloat(); data[k++] = c[2].toFloat(); data[k++] = (if (on) 1f else 0f) * min(1f, age / 4f + .3f) * min(1f, i / 40f) }
                for (i in 0 until n - 1) { put(i, -1f); put(i, 1f); put(i + 1, 1f); put(i, -1f); put(i + 1, 1f); put(i + 1, -1f) }
                g.update(buffer, data); g.attribute(0, buffer, 4, 32, 0); g.attribute(1, buffer, 4, 32, 16); g.mix(if (pass == 0) Gl.Mix.OVER else Gl.Mix.ADD); g.set(glow, pass.toFloat()); g.triangles(k / 8) }
        }
        seen = (seen + moved) % 6000; g.depthWrite(true); g.mix(Gl.Mix.REPLACE); kit.again()
        if (words != null) for (j in 0 until 4) { val age = (time * .8 + j * 1.35).wrap(5.4); val i = (n - 1 - (age / STEP)).toInt().coerceIn(0, n - 1); if (t.past[i] < 0) continue; val q = at(t, from, back, high, age); val which = ((time * .8 + j * 1.35) / 5.4).toInt() * 3 + j; val u = words.letter(Math.floorMod(which, 8)); val a = min(1.0, age * 2) * min(1.0, (5.4 - age)); val e = (wide * 2.5).coerceIn(.09, .24) * (1 + .25 * w.sings)
            kit.picture(words.texture, M.mul(kit.facing(q + v(0.0, e * 1.15 + wide, .05)), M.mul(M.rz(.18 * sin(time * 2 + j)), M.size(e, e, 1.0))), u[0], u[1], u[2], u[3], mix(v(1.0, 1.0, 1.0), w.accent, .25), a, lit = 0.0) }
        if (t.fresh > .05f && t.heard) { val q = at(t, from, back, high, .06); kit.glow(q, .16 + .22 * (1 - t.fresh), mix(w.accent, v(1.0, 1.0, 1.0), .4), t.fresh * .9) }
    }
}
