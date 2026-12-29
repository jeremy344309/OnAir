package androidx.palette.graphics

import android.graphics.Bitmap

/** The colors a picture is made of: how many dots have each, and from those the strong, the soft, the light and the dark one. */
class Palette private constructor(val swatches: List<Swatch>) {
    class Swatch(val rgb: Int, val population: Int) { val hsl: FloatArray by lazy { hslOf(rgb) } }
    private fun best(light: ClosedFloatingPointRange<Float>, aim: Float, strong: ClosedFloatingPointRange<Float>, strongAim: Float, taken: Set<Swatch>): Swatch? {
        val most = swatches.maxOfOrNull { it.population }?.toFloat() ?: return null
        return swatches.filter { it !in taken && it.hsl[2] in light && it.hsl[1] in strong }.maxByOrNull { .24f * (1 - kotlin.math.abs(it.hsl[1] - strongAim)) + .52f * (1 - kotlin.math.abs(it.hsl[2] - aim)) + .24f * (it.population / most) }
    }
    val dominantSwatch: Swatch? = swatches.maxByOrNull { it.population }
    val lightVibrantSwatch: Swatch?; val vibrantSwatch: Swatch?; val darkVibrantSwatch: Swatch?; val lightMutedSwatch: Swatch?; val mutedSwatch: Swatch?; val darkMutedSwatch: Swatch?
    init {
        val t = HashSet<Swatch>(); fun pick(l: ClosedFloatingPointRange<Float>, a: Float, s: ClosedFloatingPointRange<Float>, b: Float) = best(l, a, s, b, t)?.also { t += it }
        lightVibrantSwatch = pick(.55f..1f, .74f, .35f..1f, 1f); vibrantSwatch = pick(.3f..(.7f), .5f, .35f..1f, 1f); darkVibrantSwatch = pick(0f..(.45f), .26f, .35f..1f, 1f)
        lightMutedSwatch = pick(.55f..1f, .74f, 0f..(.4f), .3f); mutedSwatch = pick(.3f..(.7f), .5f, 0f..(.4f), .3f); darkMutedSwatch = pick(0f..(.45f), .26f, 0f..(.4f), .3f)
    }
    class Builder(private val b: Bitmap) { private var most = 16; fun maximumColorCount(n: Int) = apply { most = n }; fun generate() = Palette(quantize(b, most)) }
    companion object {
        fun from(b: Bitmap) = Builder(b)
        internal fun hslOf(c: Int): FloatArray { val r = (c shr 16 and 255) / 255f; val g = (c shr 8 and 255) / 255f; val b = (c and 255) / 255f; val hi = maxOf(r, g, b); val lo = minOf(r, g, b); val l = (hi + lo) / 2; val d = hi - lo; if (d == 0f) return floatArrayOf(0f, 0f, l); val h = when (hi) { r -> ((g - b) / d) % 6; g -> (b - r) / d + 2; else -> (r - g) / d + 4 } * 60; return floatArrayOf((h + 360) % 360, d / (1 - kotlin.math.abs(2 * l - 1)), l) }
        /** Median cut, as Android's does it: the box with the most room is split where half its dots lie. */
        private fun quantize(bmp: Bitmap, most: Int): List<Swatch> {
            val w = bmp.width; val h = bmp.height; val px = IntArray(w * h); bmp.getPixels(px, 0, w, 0, 0, w, h); val hist = HashMap<Int, Int>()
            for (p in px) if (p ushr 24 > 128) { val k = (p shr 19 and 31 shl 10) or (p shr 11 and 31 shl 5) or (p shr 3 and 31); hist.merge(k, 1, Int::plus) }
            // (Nearly white, nearly black and the red side of the skin's colors say nothing about a picture.)
            fun rgb(k: Int) = (k shr 10 and 31) * 255 / 31 shl 16 or ((k shr 5 and 31) * 255 / 31 shl 8) or ((k and 31) * 255 / 31)
            fun dull(k: Int) = hslOf(rgb(k)).let { it[2] >= .95f || it[2] <= .05f || it[0] in 10f..37f && it[1] <= .82f }
            var keys = hist.keys.filterNot(::dull); if (keys.isEmpty()) keys = hist.keys.toList(); if (keys.isEmpty()) return emptyList()
            fun ch(k: Int, i: Int) = k shr (10 - 5 * i) and 31
            fun span(l: List<Int>) = (0..2).map { i -> l.maxOf { ch(it, i) } - l.minOf { ch(it, i) } }
            val boxes = ArrayList<List<Int>>().apply { add(keys) }
            while (boxes.size < most) { val b = boxes.filter { it.size > 1 }.maxByOrNull { l -> span(l).fold(1) { a, s -> a * (s + 1) } } ?: break; val s = span(b); val i = s.indexOf(s.max()); val o = b.sortedBy { ch(it, i) }; val half = o.sumOf { hist[it]!! } / 2; var n = 0; var at = 0; while (at < o.size - 1) { n += hist[o[at]]!!; at++; if (n >= half) break }; boxes -= b; boxes += o.subList(0, at.coerceIn(1, o.size - 1)); boxes += o.subList(at.coerceIn(1, o.size - 1), o.size) }
            return boxes.map { l -> val n = l.sumOf { hist[it]!! }; val mean = { sh: Int -> l.sumOf { k -> ((rgb(k) shr sh) and 255).toLong() * hist[k]!! } / n }; Swatch(0xFF shl 24 or (mean(16).toInt() shl 16) or (mean(8).toInt() shl 8) or mean(0).toInt(), n) }
        }
    }
}
