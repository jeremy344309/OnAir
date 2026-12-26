package com.israeliradio.app.viz

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** What the pictures say, in the app's language. */
class VizWords(val quiet: String, val good: String, val loud: String, val loudness: String, val left: String, val right: String, val tooLoud: String, val cymbals: String, val voices: String, val bass: String, val font: Typeface)

/** A moving picture that needs no graphics program: it is drawn like the rest of the screen. */
internal abstract class FlatScene(protected val words: VizWords) {
    open val wants: Set<Hearing.Want> get() = emptySet()
    abstract fun draw(c: Canvas, w: Float, h: Float, s: Hearing)
    protected val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    protected fun ink(color: Int, stroke: Float = 0f) = p.apply { reset(); isAntiAlias = true; isFilterBitmap = true; this.color = color; if (stroke > 0) { style = Paint.Style.STROKE; strokeWidth = stroke } }
    protected fun ink(s: Shader) = ink(Color.WHITE).apply { shader = s }
    protected fun down(y0: Float, y1: Float, vararg c: Pair<Float, Int>) = LinearGradient(0f, y0, 0f, y1, IntArray(c.size) { c[it].second }, FloatArray(c.size) { c[it].first }, Shader.TileMode.CLAMP)
    protected fun around(x: Float, y: Float, r: Float, vararg c: Pair<Float, Int>) = RadialGradient(x, y, max(r, .1f), IntArray(c.size) { c[it].second }, FloatArray(c.size) { c[it].first }, Shader.TileMode.CLAMP)
    protected fun text(c: Canvas, t: String, x: Float, y: Float, size: Float, color: Int, align: Paint.Align = Paint.Align.CENTER) { ink(color).apply { typeface = words.font; textSize = size; textAlign = align }; c.drawText(t, x, y - (p.ascent() + p.descent()) / 2, p) }
    protected fun a(alpha: Double, rgb: Int) = (alpha.coerceIn(0.0, 1.0) * 255).toInt() shl 24 or (rgb and 0xFFFFFF)
    protected fun solid(rgb: Int) = 0xFF shl 24 or rgb
}

/** One studio meter with two needles on one pivot, as radio studios have them: red is the left side, green the right. */
internal class MeterScene(words: VizWords) : FlatScene(words) {
    override val wants get() = setOf(Hearing.Want.NEEDLES)
    private var face: Bitmap? = null; private var forW = 0f; private var forH = 0f
    private var u = 1f; private var px = 0f; private var py = 0f; private var r = 0f
    private fun angle(v: Double) = (-143 + 106 * v) * PI / 180
    private fun volume(db: Int) = 10.0.pow(db / 20.0) * .708
    private fun make(w: Float, h: Float): Bitmap {
        val b = Bitmap.createBitmap(max(1, w.toInt()), max(1, h.toInt()), Bitmap.Config.ARGB_8888); val c = Canvas(b); u = w / 238; px = w / 2; py = h * .80f; r = min(h * .585f, w * .43f); val m = 7 * u
        c.drawRoundRect(0f, 0f, w, h, 26 * u, 26 * u, ink(down(0f, h, 0f to solid(0x3A3432), .5f to solid(0x1D1A19), 1f to solid(0x0C0B0B))))
        c.save(); c.clipPath(Path().apply { addRoundRect(RectF(m, m, w - m, h - m), 20 * u, 20 * u, Path.Direction.CW) }); c.drawColor(solid(0xEFDCAE)); c.drawRect(0f, 0f, w, h, ink(around(px, h * .70f, w * .72f, 0f to solid(0xFFF8DC), .5f to a(.8, 0xFFE6A0), 1f to a(.6, 0xBC7628))))
        fun arc(v0: Double, v1: Double, rad: Float, color: Int, wide: Float) = c.drawArc(RectF(px - rad, py - rad, px + rad, py + rad), Math.toDegrees(angle(v0)).toFloat(), Math.toDegrees(angle(v1) - angle(v0)).toFloat(), false, ink(color, wide))
        arc(0.0, volume(-10), r - 8 * u, a(.13, 0x463C2D), 9 * u); arc(volume(-10), volume(0), r - 8 * u, a(.26, 0x287846), 9 * u); arc(volume(0), 1.0, r - 8 * u, a(.85, 0xC4301F), 9 * u); arc(0.0, 1.0, r, solid(0x2A221C), 1.8f * u)
        fun x(v: Double, q: Float) = px + (cos(angle(v)) * q).toFloat()
        fun y(v: Double, q: Float) = py + (sin(angle(v)) * q).toFloat()
        for (d in intArrayOf(-20, -10, -7, -5, -4, -3, -2, -1, 0, 1, 2, 3)) { val v = volume(d); val big = d in BIG; val col = solid(if (d > 0) 0xB3241A else 0x2A221C); c.drawLine(x(v, r), y(v, r), x(v, r + (if (big) 11 else 7) * u), y(v, r + (if (big) 11 else 7) * u), ink(col, (if (big) 2.1f else 1.2f) * u)); if (big) text(c, if (d > 0) "+$d" else abs(d).toString(), x(v, r + 20 * u), y(v, r + 20 * u), 11 * u, col) }
        for ((t, v) in listOf(words.quiet to .10, words.good to .46, words.loud to .88)) { c.save(); c.translate(x(v, r - 24 * u), y(v, r - 24 * u)); c.rotate(Math.toDegrees(angle(v)).toFloat() + 90); text(c, t, 0f, 0f, 11 * u, a(.72, 0x2A221C)); c.restore() }
        text(c, words.loudness, px, h * .125f, 12 * u, a(.6, 0x2A221C)); c.restore(); return b
    }
    /** What lies over the needles and never changes: the foot they turn in, the names, the shine of the glass. */
    private fun cover(W: Float, H: Float): Bitmap {
        val b = Bitmap.createBitmap(max(1, W.toInt()), max(1, H.toInt()), Bitmap.Config.ARGB_8888); val c = Canvas(b); val m = 7 * u; val path = Path()
        c.clipPath(Path().apply { addRoundRect(m, m, W - m, H - m, 20 * u, 20 * u, Path.Direction.CW) })
        path.moveTo(0f, H); path.lineTo(0f, py + 13 * u); path.quadTo(px - 42 * u, py + 13 * u, px - 25 * u, py); path.arcTo(px - 25 * u, py - 23 * u, px + 25 * u, py + 27 * u, 183.6f, 172.8f, false); path.quadTo(px + 42 * u, py + 13 * u, W, py + 13 * u); path.lineTo(W, H); path.close()
        c.drawPath(path, ink(down(py - 20 * u, H, 0f to solid(0x45403C), .25f to solid(0x24201E), 1f to solid(0x121010)))); c.drawCircle(px, py, 9 * u, ink(around(px - 3 * u, py - 4 * u, 12 * u, 0f to solid(0x8D857D), 1f to solid(0x322D2A))))
        // The names, as far apart as they are long.
        val y = py + 29 * u; val size = 12.5f * u; var x = 22 * u
        for ((t, col) in listOf(words.left to 0xFF6A55, words.right to 0x4FCE84)) { c.drawCircle(x, y, 4.2f * u, ink(solid(col))); text(c, t, x + 8 * u, y, size, solid(0xEFE6D4), Paint.Align.LEFT); x += 24 * u + p.measureText(t) }
        c.drawRect(0f, 0f, W, H, ink(LinearGradient(0f, 0f, W * .5f, H * .8f, intArrayOf(a(.30, 0xFFFFFF), a(.05, 0xFFFFFF), a(.0, 0xFFFFFF)), floatArrayOf(0f, .42f, .425f), Shader.TileMode.CLAMP))); return b
    }
    private var front: Bitmap? = null; private val path = Path(); private var spread: Shader? = null
    override fun draw(c: Canvas, w: Float, h: Float, s: Hearing) {
        val W = min(w, h * 1.12f); val H = min(h, W); if (face == null || forW != W || forH != H) { face = make(W, H); front = cover(W, H); spread = around(px, py, r, .2f to a(.0, 0xFFAA3C), 1f to a(.42, 0xFFA028)); forW = W; forH = H }
        c.save(); c.translate((w - W) / 2, (h - H) / 2); c.drawBitmap(face!!, 0f, 0f, ink(Color.WHITE))
        // Only the needles are drawn anew each time. Between them: how far the two sides are apart.
        val at = DoubleArray(2) { angle(min(1.06, s.needles[it].toDouble())) }; val lo = min(at[0], at[1]); val hi = max(at[0], at[1]); val q = r - 3 * u
        if (hi - lo > .004) c.drawArc(px - q, py - q, px + q, py + q, Math.toDegrees(lo).toFloat(), Math.toDegrees(hi - lo).toFloat(), true, ink(spread!!))
        for (i in intArrayOf(1, 0)) { val l = r + (if (i == 1) 3 else 7) * u; val dx = cos(at[i]).toFloat(); val dy = sin(at[i]).toFloat(); val nx = -dy; val ny = dx; val k = 2.5f * u; val e = .45f * u; val off = if (i == 1) 4 * u else 7 * u
            fun needle(ox: Float, oy: Float, color: Int) { path.rewind(); path.moveTo(px + nx * k + ox, py + ny * k + oy); path.lineTo(px + dx * l + nx * e + ox, py + dy * l + ny * e + oy); path.lineTo(px + dx * l - nx * e + ox, py + dy * l - ny * e + oy); path.lineTo(px - nx * k + ox, py - ny * k + oy); path.close(); c.drawPath(path, ink(color)) }
            needle(off, off * .8f, a(.20, 0x462300)); needle(0f, 0f, solid(if (i == 1) 0x1F7A45 else 0xC4301F)) }
        c.drawBitmap(front!!, 0f, 0f, ink(Color.WHITE))
        val hot = max(s.hot[0], s.hot[1]).toDouble(); val lx = W - 24 * u; val y = py + 29 * u; text(c, words.tooLoud, lx - 10 * u, y, 12.5f * u, if (hot > .3) solid(0xFF8A70) else a(.55, 0xEFE6D4), Paint.Align.RIGHT); if (hot > .02) c.drawCircle(lx, y, 18 * u, ink(around(lx, y, 18 * u, 0f to a(.8 * hot, 0xFF4623), 1f to a(.0, 0xFF3C1E))))
        fun part(from: Int, to: Int) = (from + (to - from) * hot).toInt()
        c.drawCircle(lx, y, 4.6f * u, ink(Color.rgb(part(0x5A, 0xFF), part(0x1A, 0x5A), part(0x14, 0x3C)))); c.restore()
    }
    private companion object { val BIG = setOf(-20, -10, -7, -5, -3, 0, 3) }
}

/** The last six seconds of sound: time from left to right, low notes at the bottom, brighter is louder. */
internal class SoundPictureScene(words: VizWords) : FlatScene(words) {
    private companion object {
        const val SECONDS = 6f; const val COLS = 360; const val ROWS = 320
        val HEAT = IntArray(256) { i -> val s = listOf(0f to 0x0D0A24, .22f to 0x2F1A6B, .45f to 0x9A2F86, .65f to 0xEF5A5A, .83f to 0xFFB545, 1f to 0xFFF7D8); val t = i / 255f; val k = s.indexOfLast { it.first <= t }.coerceAtMost(s.size - 2); val q = ((t - s[k].first) / (s[k + 1].first - s[k].first)).coerceIn(0f, 1f)
            fun ch(b: Int) = ((s[k].second shr b and 255) + ((s[k + 1].second shr b and 255) - (s[k].second shr b and 255)) * q).toInt()
            Color.rgb(ch(16), ch(8), ch(0)) }
    }
    private var image: Bitmap? = null; private val column = IntArray(ROWS); private var next = 0; private var due = 0f; private var rate = 0
    private val src = android.graphics.Rect(); private val dst = RectF()
    private fun put(s: Hearing, back: Float, at: Int) {
        val m = s.spectrum(back); val hz = s.source.rate / 4096f
        for (r in 0 until ROWS) {
            val a = 45 * (14_000 / 45.0).pow(1 - (r + 1.0) / ROWS).toFloat() / hz; val b = 45 * (14_000 / 45.0).pow(1 - r.toDouble() / ROWS).toFloat() / hz; var v = 0f
            if (b - a < 1.5f) { val q = (a + b) / 2; val k = floor(q).toInt(); if (k + 1 < m.size) { val t = q - k; v = m[k] * (1 - t) + m[k + 1] * t } } else for (k in ceil(a).toInt()..min(b.toInt(), m.size - 1)) v = max(v, m[k])
            column[r] = HEAT[((20 * log10(max(1e-7f, v / 1024)) + 7 * (1 - r.toFloat() / ROWS) + 72) / 58 * 255).toInt().coerceIn(0, 255)]
        }
        image!!.setPixels(column, 0, 1, at, 0, 1, ROWS)
    }
    override fun draw(c: Canvas, w: Float, h: Float, s: Hearing) {
        if (image == null || rate != s.source.rate) { image = Bitmap.createBitmap(COLS, ROWS, Bitmap.Config.ARGB_8888).also { it.eraseColor(HEAT[0]) }; rate = s.source.rate; next = 0; due = 0f; for (i in 0 until COLS step 2) { put(s, (COLS - i) / COLS.toFloat() * SECONDS, i); image!!.setPixels(column, 0, 1, i + 1, 0, 1, ROWS) } }
        due += s.dt * COLS / SECONDS; var n = min(COLS, due.toInt()); due -= n; while (n-- > 0) { put(s, n / COLS.toFloat() * SECONDS, next); next = (next + 1) % COLS }
        val b = image!!; val k = w / COLS; val f = next; ink(Color.WHITE); fun part(from: Int, to: Int, x0: Float, x1: Float) { src.set(from, 0, to, ROWS); dst.set(x0, 0f, x1, h); c.drawBitmap(b, src, dst, p) }
        c.drawColor(HEAT[0]); part(f, COLS, -due * k, (COLS - f - due) * k + 1); if (f > 0) part(0, f, (COLS - f - due) * k, (COLS - due) * k + 1); (Math.floorMod(f - 1, COLS)).let { part(it, it + 1, w - due * k - 1, w + 2) }
        val dp = min(w, h) / 238; val wide = 74 * dp; fun y(hz: Double) = (h * (1 - ln(hz / 45) / ln(14_000 / 45.0))).toFloat()
        c.drawRect(0f, 0f, wide, h, ink(LinearGradient(0f, 0f, wide, 0f, a(.78, 0x0D0A24), a(.0, 0x0D0A24), Shader.TileMode.CLAMP)))
        for ((t, q) in listOf(words.cymbals to 8200.0, words.voices to 1150.0, words.bass to 100.0)) text(c, t, 10 * dp, y(q), 11 * dp, a(.95, 0xFFFFFF), Paint.Align.LEFT)
        for (q in doubleArrayOf(250.0, 4000.0)) c.drawLine(0f, y(q), w, y(q), ink(a(.18, 0xFFFFFF), max(1f, dp * .6f)))
    }
}

/** Notes fall onto the keys they are played on. */
internal class PianoScene(words: VizWords) : FlatScene(words) {
    override val wants get() = setOf(Hearing.Want.NOTES)
    private class Key(val black: Boolean, val at: Float, val wide: Float); private class Trace(val n: Int, val from: Float, var to: Float, var loud: Float)
    private companion object {
        const val WHITES = 29; const val LONG = 3.2f; val FIFTHS = intArrayOf(0, 7, 2, 9, 4, 11, 6, 1, 8, 3, 10, 5); val WHITE = intArrayOf(0, 1, 1, 2, 2, 3, 4, 4, 5, 5, 6, 6)
        val KEYS = Array(Hearing.NOTES) { n -> val q = n % 12; val i = n / 12 * 7 + WHITE[q]; if (q in setOf(1, 3, 6, 8, 10)) Key(true, i - .32f, .64f) else Key(false, i.toFloat(), 1f) }
        /** Notes that sound well together have colors that are close. */
        fun hue(n: Int) = FIFTHS.indexOf(n % 12) * 30f
        fun hsv(h: Float, s: Float, v: Float, a: Double = 1.0) = Color.HSVToColor((a.coerceIn(0.0, 1.0) * 255).toInt(), floatArrayOf(h, s, v))
    }
    private val traces = ArrayList<Trace>(); private val open = arrayOfNulls<Trace>(Hearing.NOTES); private var t = 0f; private var top0 = 0f; private var fall: Shader? = null; private var ivory: Shader? = null; private var ebony: Shader? = null; private var fade: Shader? = null; private var shade: Shader? = null; private var forH = 0f; private var forW = 0f
    override fun draw(c: Canvas, w: Float, h: Float, s: Hearing) {
        val kw = w / WHITES; val kh = min(h * .30f, kw * 9); val top = h - kh; val dp = min(w, h) / 238; t += s.dt
        for (n in 0 until Hearing.NOTES) { val v = s.notes[n]; val o = open[n]; if (v > .42f && o == null) open[n] = Trace(n, t, 0f, v).also { traces += it } else if (o != null) { o.loud = max(o.loud, v); if (v < .26f) { o.to = t; open[n] = null } } }
        traces.removeAll { it.to > 0 && t - it.to > LONG + .3f }
        if (forH != h || forW != w) { forH = h; forW = w; top0 = top; fall = down(0f, top, 0f to solid(0x0C0A1C), 1f to solid(0x1D1840)); fade = down(0f, top * .5f, 0f to solid(0x0C0A1C), 1f to a(.0, 0x0C0A1C)); ebony = down(top, top + kh * .62f, 0f to solid(0x2B2730), .85f to solid(0x141118), 1f to solid(0x050407)); ivory = down(top, h, 0f to solid(0xD9D3C6), .12f to solid(0xFBF8F0), .93f to solid(0xF3EEE2), 1f to solid(0xC9C2B2)); shade = down(top, top + 9 * dp, 0f to a(.38, 0), 1f to a(.0, 0)) }
        c.drawRect(0f, 0f, w, h, ink(fall!!)); for (o in 0..4) c.drawLine(o * 7 * kw, 0f, o * 7 * kw, top, ink(a(.06, 0xFFFFFF), 2f))
        val v = top / LONG
        for (o in traces) { val k = KEYS[o.n]; val y1 = top - (t - (if (o.to > 0) o.to else t)) * v; val y0 = top - (t - o.from) * v; val hh = max(6f, y1 - y0); val x = k.at * kw + kw * k.wide * .1f; val pw = kw * k.wide * .8f; val hu = hue(o.n); c.drawRoundRect(x, y0, x + pw, y0 + hh, pw * .45f, pw * .45f, ink(down(y0, y0 + hh, 0f to hsv(hu, .62f, 1f, .55 + .45 * o.loud), 1f to hsv(hu, .82f, .92f, .9)))) }
        c.drawRect(0f, 0f, w, top * .5f, ink(fade!!))
        for (black in booleanArrayOf(false, true)) for (n in 0 until Hearing.NOTES) {
            val k = KEYS[n]; if (k.black != black) continue; val x = k.at * kw; val wide = k.wide * kw; val H = if (black) kh * .62f else kh; val q = max(0f, (s.notes[n] - .3f) / .7f); val hu = hue(n); val gap = if (black) 0f else .8f; val r = kw * .14f
            c.drawRoundRect(x + gap, top - r, x + wide - gap, top + H, r, r, ink(if (black) ebony!! else ivory!!))
            if (q > .03f) { c.drawRoundRect(x + gap, top - r, x + wide - gap, top + H, r, r, ink(down(top, top + H, 0f to hsv(hu, .75f, 1f), 1f to hsv(hu, .9f, .82f))).apply { alpha = (min(1f, q * 1.25f) * 255).toInt() }); val gx = x + wide / 2; val g = kw * 2.6f; c.save(); c.clipRect(gx - g, top - g, gx + g, top); c.drawRect(gx - g, top - g, gx + g, top, ink(around(gx, top, g, 0f to hsv(hu, .7f, 1f, .55 * q), 1f to hsv(hu, .7f, 1f, .0)))); c.restore() }
        }
        c.drawRect(0f, top - 2, w, top + 1, ink(a(.45, 0))); c.drawRect(0f, top, w, top + 9 * dp, ink(shade!!))
    }
}
