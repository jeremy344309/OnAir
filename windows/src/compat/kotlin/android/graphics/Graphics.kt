package android.graphics

import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PaintStrokeJoin
import org.jetbrains.skia.PathBuilder
import org.jetbrains.skia.PathDirection
import org.jetbrains.skia.RRect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.paragraph.FontCollection
import org.jetbrains.skia.paragraph.Paragraph
import org.jetbrains.skia.paragraph.ParagraphBuilder
import org.jetbrains.skia.paragraph.ParagraphStyle
import org.jetbrains.skia.paragraph.TextStyle
import org.jetbrains.skia.paragraph.TypefaceFontProvider
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

// Android's drawing, over the same library that draws the rest of the window.

object Color {
    const val WHITE = -1; const val BLACK = 0xFF shl 24; const val TRANSPARENT = 0
    fun rgb(r: Int, g: Int, b: Int) = 0xFF shl 24 or (r and 255 shl 16) or (g and 255 shl 8) or (b and 255)
    fun argb(a: Int, r: Int, g: Int, b: Int) = a and 255 shl 24 or (r and 255 shl 16) or (g and 255 shl 8) or (b and 255)
    fun red(c: Int) = c shr 16 and 255; fun green(c: Int) = c shr 8 and 255; fun blue(c: Int) = c and 255; fun alpha(c: Int) = c ushr 24
    fun colorToHSV(c: Int, out: FloatArray) {
        val r = red(c) / 255f; val g = green(c) / 255f; val b = blue(c) / 255f; val hi = maxOf(r, g, b); val lo = minOf(r, g, b); val d = hi - lo
        val h = when { d == 0f -> 0f; hi == r -> 60 * (((g - b) / d) % 6); hi == g -> 60 * ((b - r) / d + 2); else -> 60 * ((r - g) / d + 4) }
        out[0] = if (h < 0) h + 360 else h; out[1] = if (hi == 0f) 0f else d / hi; out[2] = hi
    }
    fun HSVToColor(hsv: FloatArray) = HSVToColor(255, hsv)
    fun HSVToColor(alpha: Int, hsv: FloatArray): Int {
        val h = ((hsv[0] % 360) + 360) % 360 / 60; val s = hsv[1].coerceIn(0f, 1f); val v = hsv[2].coerceIn(0f, 1f); val c = v * s; val x = c * (1 - kotlin.math.abs(h % 2 - 1)); val m = v - c
        val (r, g, b) = when (h.toInt()) { 0 -> Triple(c, x, 0f); 1 -> Triple(x, c, 0f); 2 -> Triple(0f, c, x); 3 -> Triple(0f, x, c); 4 -> Triple(x, 0f, c); else -> Triple(c, 0f, x) }
        fun i(q: Float) = ((q + m) * 255 + .5f).toInt().coerceIn(0, 255)
        return argb(alpha, i(r), i(g), i(b))
    }
    fun parseColor(s: String): Int { val t = s.removePrefix("#"); require(s.startsWith("#") && (t.length == 6 || t.length == 8)) { "Unknown color" }; val v = t.toLong(16); return if (t.length == 6) (v or 0xFF000000).toInt() else v.toInt() }
}

class Rect(@JvmField var left: Int = 0, @JvmField var top: Int = 0, @JvmField var right: Int = 0, @JvmField var bottom: Int = 0) { fun set(l: Int, t: Int, r: Int, b: Int) { left = l; top = t; right = r; bottom = b }; fun width() = right - left; fun height() = bottom - top }
class RectF(@JvmField var left: Float = 0f, @JvmField var top: Float = 0f, @JvmField var right: Float = 0f, @JvmField var bottom: Float = 0f) { fun set(l: Float, t: Float, r: Float, b: Float) { left = l; top = t; right = r; bottom = b } }

class Bitmap internal constructor(internal val sk: org.jetbrains.skia.Bitmap) {
    enum class Config { ARGB_8888, RGB_565, HARDWARE }
    enum class CompressFormat { PNG, JPEG, WEBP }
    val width: Int get() = sk.width; val height: Int get() = sk.height; val config: Config get() = Config.ARGB_8888
    private fun bytes(n: Int) = ByteBuffer.allocate(n * 4).order(ByteOrder.LITTLE_ENDIAN)
    private fun plain(w: Int, h: Int) = ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL)
    fun getPixels(out: IntArray, offset: Int, stride: Int, x: Int, y: Int, w: Int, h: Int) { val b = sk.readPixels(plain(w, h), w * 4, x, y) ?: error("no pixels"); val i = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer(); for (r in 0 until h) i.get(out, offset + r * stride, w) }
    fun getPixel(x: Int, y: Int): Int = sk.getColor(x, y)
    fun setPixels(src: IntArray, offset: Int, stride: Int, x: Int, y: Int, w: Int, h: Int) {
        val b = bytes(w * h); val i = b.asIntBuffer(); for (r in 0 until h) i.put(src, offset + r * stride, w)
        val img = org.jetbrains.skia.Image.makeRaster(plain(w, h), b.array(), w * 4); try { org.jetbrains.skia.Canvas(sk).use { c -> org.jetbrains.skia.Paint().use { p -> p.blendMode = org.jetbrains.skia.BlendMode.SRC; c.drawImage(img, x.toFloat(), y.toFloat(), p) } } } finally { img.close() }
    }
    fun eraseColor(c: Int) { sk.erase(c) }
    fun image(): org.jetbrains.skia.Image = org.jetbrains.skia.Image.makeFromBitmap(sk)
    private var gone = false; val isRecycled: Boolean get() = gone
    /** (Its memory goes by itself: something may still be drawing it.) */
    fun recycle() { gone = true }
    fun compress(f: CompressFormat, quality: Int, out: OutputStream): Boolean {
        val img = org.jetbrains.skia.Image.makeFromBitmap(sk); try { val d = img.encodeToData(when (f) { CompressFormat.PNG -> org.jetbrains.skia.EncodedImageFormat.PNG; CompressFormat.JPEG -> org.jetbrains.skia.EncodedImageFormat.JPEG; CompressFormat.WEBP -> org.jetbrains.skia.EncodedImageFormat.WEBP }, quality) ?: return false; out.write(d.bytes); return true } finally { img.close() }
    }
    fun skia(): org.jetbrains.skia.Bitmap = sk
    companion object {
        fun of(b: org.jetbrains.skia.Bitmap) = Bitmap(b)
        private fun room(w: Int, h: Int) = org.jetbrains.skia.Bitmap().apply { require(w > 0 && h > 0) { "empty picture" }; allocPixels(ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.PREMUL)); erase(0) }
        fun createBitmap(w: Int, h: Int, c: Config) = Bitmap(room(w, h))
        fun createBitmap(px: IntArray, w: Int, h: Int, c: Config) = Bitmap(room(w, h)).also { it.setPixels(px, 0, w, 0, 0, w, h) }
        fun createBitmap(b: Bitmap, x: Int, y: Int, w: Int, h: Int): Bitmap = createBitmap(w, h, Config.ARGB_8888).also { o -> Canvas(o).drawBitmap(b, Rect(x, y, x + w, y + h), Rect(0, 0, w, h), Paint()) }
        fun createScaledBitmap(b: Bitmap, w: Int, h: Int, smooth: Boolean): Bitmap = createBitmap(w, h, Config.ARGB_8888).also { o -> Canvas(o).drawBitmap(b, Rect(0, 0, b.width, b.height), Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG)) }
    }
}

object BitmapFactory {
    class Options { @JvmField var inJustDecodeBounds = false; @JvmField var inSampleSize = 1; @JvmField var outWidth = 0; @JvmField var outHeight = 0; @JvmField var inPreferredConfig = Bitmap.Config.ARGB_8888 }
    fun decodeByteArray(b: ByteArray, from: Int, n: Int): Bitmap? = decode(if (from == 0 && n == b.size) b else b.copyOfRange(from, from + n), null)
    fun decodeFile(path: String, o: Options? = null): Bitmap? = runCatching { java.io.File(path).readBytes() }.getOrNull()?.let { decode(it, o) }
    fun decodeStream(s: java.io.InputStream): Bitmap? = decode(s.readBytes(), null)
    private fun decode(b: ByteArray, o: Options?): Bitmap? = runCatching {
        val i = org.jetbrains.skia.Image.makeFromEncoded(b); o?.let { it.outWidth = i.width; it.outHeight = i.height; if (it.inJustDecodeBounds) return null }
        val k = maxOf(1, o?.inSampleSize ?: 1); Bitmap.createBitmap(maxOf(1, i.width / k), maxOf(1, i.height / k), Bitmap.Config.ARGB_8888).also { r -> org.jetbrains.skia.Canvas(r.sk).use { c -> c.drawImageRect(i, org.jetbrains.skia.Rect.makeWH(i.width.toFloat(), i.height.toFloat()), org.jetbrains.skia.Rect.makeWH(r.width.toFloat(), r.height.toFloat()), SamplingMode.LINEAR, null, true) } }
    }.getOrNull()
}

open class Shader internal constructor(internal val sk: org.jetbrains.skia.Shader) { enum class TileMode(internal val sk: androidx.compose.ui.graphics.TileMode) { CLAMP(androidx.compose.ui.graphics.TileMode.Clamp), REPEAT(androidx.compose.ui.graphics.TileMode.Repeated), MIRROR(androidx.compose.ui.graphics.TileMode.Mirror) } }
class LinearGradient(x0: Float, y0: Float, x1: Float, y1: Float, colors: IntArray, at: FloatArray?, tile: TileMode) : Shader(raw(androidx.compose.ui.graphics.LinearGradientShader(androidx.compose.ui.geometry.Offset(x0, y0), androidx.compose.ui.geometry.Offset(x1, y1), colors.map { androidx.compose.ui.graphics.Color(it) }, at?.toList(), tile.sk))) {
    constructor(x0: Float, y0: Float, x1: Float, y1: Float, a: Int, b: Int, tile: TileMode) : this(x0, y0, x1, y1, intArrayOf(a, b), null, tile)
}
/** (Made by the screen's own library, taken in the form Skia knows.) */
@Suppress("DEPRECATION", "DEPRECATION_ERROR")
private fun raw(s: androidx.compose.ui.graphics.Shader): org.jetbrains.skia.Shader = androidx.compose.ui.graphics.Paint().apply { shader = s }.asFrameworkPaint().shader!!
class RadialGradient(x: Float, y: Float, r: Float, colors: IntArray, at: FloatArray?, tile: TileMode) : Shader(raw(androidx.compose.ui.graphics.RadialGradientShader(androidx.compose.ui.geometry.Offset(x, y), r, colors.map { androidx.compose.ui.graphics.Color(it) }, at?.toList(), tile.sk)))

class Typeface internal constructor(internal val sk: org.jetbrains.skia.Typeface?, internal val bold: Boolean = false) {
    companion object {
        const val NORMAL = 0; const val BOLD = 1
        val DEFAULT by lazy { Typeface(org.jetbrains.skia.FontMgr.default.matchFamilyStyle("Segoe UI", org.jetbrains.skia.FontStyle.NORMAL)) }
        val DEFAULT_BOLD by lazy { Typeface(org.jetbrains.skia.FontMgr.default.matchFamilyStyle("Segoe UI", org.jetbrains.skia.FontStyle.BOLD), true) }
        fun create(t: Typeface, style: Int) = Typeface(t.sk, style == BOLD)
        internal val names = java.util.concurrent.ConcurrentHashMap<org.jetbrains.skia.Typeface, String>()
        private val given = TypefaceFontProvider()
        internal val fonts = FontCollection().apply { setAssetFontManager(given); setDefaultFontManager(org.jetbrains.skia.FontMgr.default) }
        @Synchronized internal fun name(t: org.jetbrains.skia.Typeface): String = names.getOrPut(t) { "own${names.size}".also { given.registerTypeface(t, it) } }
    }
}

open class Paint(flags: Int = 0) {
    enum class Style { FILL, STROKE, FILL_AND_STROKE }
    enum class Align { LEFT, CENTER, RIGHT }
    enum class Join { MITER, ROUND, BEVEL }
    constructor(o: Paint) : this() { isAntiAlias = o.isAntiAlias; isFilterBitmap = o.isFilterBitmap; color = o.color; style = o.style; strokeWidth = o.strokeWidth; shader = o.shader; typeface = o.typeface; textSize = o.textSize; textAlign = o.textAlign; strokeJoin = o.strokeJoin }
    var isAntiAlias = flags and ANTI_ALIAS_FLAG != 0; var isFilterBitmap = flags and FILTER_BITMAP_FLAG != 0
    var color: Int = Color.BLACK; var style = Style.FILL; var strokeWidth = 0f; var shader: Shader? = null; var typeface: Typeface? = null; var textSize = 12f; var textAlign = Align.LEFT; var strokeJoin = Join.MITER
    var alpha: Int get() = color ushr 24; set(v) { color = v.coerceIn(0, 255) shl 24 or (color and 0xFFFFFF) }
    fun reset() { isAntiAlias = false; isFilterBitmap = false; color = Color.BLACK; style = Style.FILL; strokeWidth = 0f; shader = null; typeface = null; textSize = 12f; textAlign = Align.LEFT; strokeJoin = Join.MITER }
    private val p = org.jetbrains.skia.Paint()
    internal fun sk(): org.jetbrains.skia.Paint = p.apply {
        isAntiAlias = this@Paint.isAntiAlias; color = this@Paint.color; shader = this@Paint.shader?.sk
        mode = when (style) { Style.FILL -> PaintMode.FILL; Style.STROKE -> PaintMode.STROKE; Style.FILL_AND_STROKE -> PaintMode.STROKE_AND_FILL }
        this.strokeWidth = this@Paint.strokeWidth; this.strokeJoin = when (this@Paint.strokeJoin) { Join.MITER -> PaintStrokeJoin.MITER; Join.ROUND -> PaintStrokeJoin.ROUND; Join.BEVEL -> PaintStrokeJoin.BEVEL }
    }
    private fun <T> font(what: (org.jetbrains.skia.Font) -> T): T { val f = org.jetbrains.skia.Font((typeface ?: Typeface.DEFAULT).sk, textSize); try { return what(f) } finally { f.close() } }
    fun ascent(): Float = font { it.metrics.ascent }
    fun descent(): Float = font { it.metrics.descent }
    fun hasGlyph(s: String): Boolean = font { f -> f.getStringGlyphs(s).none { it.toInt() == 0 } } || s.codePoints().allMatch { cp -> org.jetbrains.skia.FontMgr.default.matchFamilyStyleCharacter(null, org.jetbrains.skia.FontStyle.NORMAL, null, cp) != null } && s.codePoints().noneMatch { it in 0x1F1E6..0x1F1FF } || com.israeliradio.app.desk.Flags.find(s)?.let { com.israeliradio.app.desk.Flags.at(it.second) >= 0 } == true
    /** The words laid out: right-to-left letters, signs from other typefaces. */
    internal fun laid(t: String): Paragraph {
        val face = typeface ?: Typeface.DEFAULT; val ts = TextStyle().apply { fontSize = textSize; foreground = sk(); face.sk?.let { fontFamilies = arrayOf(Typeface.name(it)) }; if (face.bold) fontStyle = org.jetbrains.skia.FontStyle.BOLD }
        val b = ParagraphBuilder(ParagraphStyle().apply { maxLinesCount = 1; textStyle = ts }, Typeface.fonts); b.pushStyle(ts); b.addText(t); return b.build().layout(100_000f)
    }
    fun measureText(t: String): Float { val l = laid(t); try { return l.maxIntrinsicWidth } finally { l.close() } }
    companion object { const val ANTI_ALIAS_FLAG = 1; const val FILTER_BITMAP_FLAG = 2; const val SUBPIXEL_TEXT_FLAG = 128 }
}

class Path {
    enum class Direction(internal val sk: PathDirection) { CW(PathDirection.CLOCKWISE), CCW(PathDirection.COUNTER_CLOCKWISE) }
    private var b = PathBuilder(); internal val sk: org.jetbrains.skia.Path get() = b.snapshot()
    fun rewind() { b.reset() }; fun reset() { b.reset() }
    fun moveTo(x: Float, y: Float) { b.moveTo(x, y) }; fun lineTo(x: Float, y: Float) { b.lineTo(x, y) }; fun quadTo(x1: Float, y1: Float, x2: Float, y2: Float) { b.quadTo(x1, y1, x2, y2) }; fun close() { b.closePath() }
    fun arcTo(l: Float, t: Float, r: Float, bt: Float, start: Float, sweep: Float, move: Boolean) { b.arcTo(org.jetbrains.skia.Rect.makeLTRB(l, t, r, bt), start, sweep, move) }
    fun addRoundRect(r: RectF, rx: Float, ry: Float, d: Direction) = addRoundRect(r.left, r.top, r.right, r.bottom, rx, ry, d)
    fun addRoundRect(l: Float, t: Float, r: Float, bt: Float, rx: Float, ry: Float, d: Direction) { b.addRRect(RRect.makeLTRB(l, t, r, bt, rx, ry), d.sk) }
}

class Canvas(private val c: org.jetbrains.skia.Canvas) {
    constructor(b: Bitmap) : this(org.jetbrains.skia.Canvas(b.sk))
    fun save(): Int = c.save(); fun restore() { c.restore() }
    fun translate(x: Float, y: Float) { c.translate(x, y) }; fun rotate(d: Float) { c.rotate(d) }; fun scale(x: Float, y: Float) { c.scale(x, y) }
    fun clipPath(p: Path) { c.clipPath(p.sk, true) }; fun clipRect(l: Float, t: Float, r: Float, b: Float) { c.clipRect(org.jetbrains.skia.Rect.makeLTRB(l, t, r, b)) }
    fun drawColor(col: Int) { org.jetbrains.skia.Paint().use { p -> p.color = col; c.drawPaint(p) } }
    private fun box(l: Float, t: Float, r: Float, b: Float) = org.jetbrains.skia.Rect.makeLTRB(minOf(l, r), minOf(t, b), maxOf(l, r), maxOf(t, b))
    fun drawRect(l: Float, t: Float, r: Float, b: Float, p: Paint) { c.drawRect(box(l, t, r, b), p.sk()) }
    fun drawOval(l: Float, t: Float, r: Float, b: Float, p: Paint) { c.drawOval(box(l, t, r, b), p.sk()) }
    fun drawRoundRect(l: Float, t: Float, r: Float, b: Float, rx: Float, ry: Float, p: Paint) { c.drawRRect(RRect.makeLTRB(minOf(l, r), minOf(t, b), maxOf(l, r), maxOf(t, b), rx, ry), p.sk()) }
    fun drawRoundRect(q: RectF, rx: Float, ry: Float, p: Paint) = drawRoundRect(q.left, q.top, q.right, q.bottom, rx, ry, p)
    fun drawCircle(x: Float, y: Float, r: Float, p: Paint) { c.drawCircle(x, y, r, p.sk()) }
    fun drawLine(x0: Float, y0: Float, x1: Float, y1: Float, p: Paint) { c.drawLine(x0, y0, x1, y1, p.sk().also { it.mode = PaintMode.STROKE }) }
    fun drawPath(q: Path, p: Paint) { c.drawPath(q.sk, p.sk()) }
    fun drawArc(q: RectF, a: Float, s: Float, center: Boolean, p: Paint) = drawArc(q.left, q.top, q.right, q.bottom, a, s, center, p)
    fun drawArc(l: Float, t: Float, r: Float, b: Float, a: Float, s: Float, center: Boolean, p: Paint) { c.drawArc(l, t, r, b, a, s, center, p.sk()) }
    private fun soft(p: Paint?) = if (p?.isFilterBitmap == true) SamplingMode.LINEAR else SamplingMode.DEFAULT
    private fun put(b: Bitmap, s: org.jetbrains.skia.Rect, d: org.jetbrains.skia.Rect, p: Paint?) { val i = org.jetbrains.skia.Image.makeFromBitmap(b.sk); try { c.drawImageRect(i, s, d, soft(p), p?.sk(), true) } finally { i.close() } }
    fun drawBitmap(b: Bitmap, x: Float, y: Float, p: Paint?) = put(b, org.jetbrains.skia.Rect.makeWH(b.width.toFloat(), b.height.toFloat()), org.jetbrains.skia.Rect.makeXYWH(x, y, b.width.toFloat(), b.height.toFloat()), p)
    fun drawBitmap(b: Bitmap, s: Rect?, d: RectF, p: Paint?) = put(b, s?.let { org.jetbrains.skia.Rect.makeLTRB(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat()) } ?: org.jetbrains.skia.Rect.makeWH(b.width.toFloat(), b.height.toFloat()), org.jetbrains.skia.Rect.makeLTRB(d.left, d.top, d.right, d.bottom), p)
    fun drawBitmap(b: Bitmap, s: Rect?, d: Rect, p: Paint?) = drawBitmap(b, s, RectF(d.left.toFloat(), d.top.toFloat(), d.right.toFloat(), d.bottom.toFloat()), p)
    /** (Windows' letters have no flags of countries: those are pictures.) */
    private fun flagged(t: String, x: Float, y: Float, p: Paint): Boolean {
        val f = com.israeliradio.app.desk.Flags; val (at, land) = f.find(t) ?: return false; val i = f.at(land); if (i < 0) return false; val before = t.substring(0, at).trimEnd(); val after = t.substring(at + 4).trimStart(); val h = p.textSize * .92f; val fw = h * 4 / 3; val gap = p.textSize * .35f
        fun wide(s: String): Float { if (s.isEmpty()) return 0f; val l = p.laid(s); try { return l.maxIntrinsicWidth } finally { l.close() } }
        val a = wide(before); val b = wide(after); val w = a + (if (a > 0) gap else 0f) + fw + (if (b > 0) gap else 0f) + b; val left = when (p.textAlign) { Paint.Align.LEFT -> x; Paint.Align.CENTER -> x - w / 2; Paint.Align.RIGHT -> x - w }; val was = p.textAlign; p.textAlign = Paint.Align.LEFT
        if (a > 0) drawText(before, left, y, p); val fx = left + a + if (a > 0) gap else 0f; c.drawImageRect(f.sheet, f.box(i), org.jetbrains.skia.Rect.makeXYWH(fx, y - h * .84f, fw, h), org.jetbrains.skia.SamplingMode.LINEAR, null, true); if (b > 0) drawText(after, fx + fw + gap, y, p); p.textAlign = was; return true
    }
    fun drawText(t: String, x: Float, y: Float, p: Paint) { if (t.isEmpty() || '\uD83C' in t && flagged(t, x, y, p)) return; val l = p.laid(t); try { val w = l.maxIntrinsicWidth; val left = when (p.textAlign) { Paint.Align.LEFT -> x; Paint.Align.CENTER -> x - w / 2; Paint.Align.RIGHT -> x - w }; l.layout(w + 2f); l.paint(c, left, y - l.alphabeticBaseline) } finally { l.close() } }
}
