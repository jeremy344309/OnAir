package com.israeliradio.app.playback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Builds the picture shown in the car: the album cover (or the singer's photo when there's no
 * cover) with round photos of the artist and songwriters in its bottom corner (Android Auto shows
 * only one picture per song).
 * Images are read through this app's [ArtworkProvider], which downloads and caches them.
 */
object CarArt {
    private const val SIZE = 640
    private const val MARGIN = 26f
    /** Changes whenever the drawing changes, so pictures made by an older version aren't reused. */
    const val LAYOUT_VERSION = 3

    /** Where each round photo goes: left, top and diameter, for [count] photos (at most 3). */
    data class Face(val x: Float, val y: Float, val d: Float)

    /**
     * Photo circles big enough to recognise a face in the car: 45% of the picture for one person,
     * 40% for two or three, overlapping as needed so the last one never runs off the edge.
     */
    fun faceLayout(count: Int, size: Float = SIZE.toFloat()): List<Face> {
        val n = count.coerceIn(0, 3)
        if (n == 0) return emptyList()
        val d = size * (if (n == 1) 0.45f else 0.40f)
        val step = if (n == 1) 0f else minOf(d * 0.78f, (size - 2 * MARGIN - d) / (n - 1))
        val y = size - MARGIN - d
        return List(n) { i -> Face(MARGIN + i * step, y, d) }
    }

    /**
     * Returns the composed picture (content URI and its file), or null if nothing could be drawn.
     * [base] fills the picture (album cover, or the singer's photo); [photos] become round faces in
     * the bottom corner; [badge] (the station logo) goes small in the top corner.
     */
    suspend fun compose(context: Context, key: String, base: Uri?, photos: List<Uri>, badge: Uri? = null, baseIsPhoto: Boolean = badge != null, lines: List<String> = emptyList()): Pair<Uri, File>? = withContext(Dispatchers.IO) {
        if (photos.isEmpty() && !baseIsPhoto && lines.isEmpty()) return@withContext null
        val dir = File(context.cacheDir, "artwork").apply { mkdirs() }
        val name = "comp_" + ArtworkProvider.sha1(key + "|" + base + "|" + photos.joinToString() + "|" + badge + "|" + lines.joinToString("\n")) + ".png"
        val out = File(dir, name)
        if (out.exists() && out.length() > 0) return@withContext ArtworkProvider.compositeUri(context, name) to out
        val layout = faceLayout(photos.size)
        val faces = photos.take(3).mapNotNull { load(context, it, layout.firstOrNull()?.d?.toInt()?.times(2) ?: 512) }
        val baseBmp = base?.let { load(context, it, SIZE) }
        // The singer's photo is the whole picture: without it, there's nothing worth drawing.
        if (baseIsPhoto && baseBmp == null) return@withContext null
        if (faces.isEmpty() && !baseIsPhoto && lines.isEmpty()) return@withContext null
        val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (baseBmp != null) drawCropped(canvas, baseBmp, RectF(0f, 0f, SIZE.toFloat(), SIZE.toFloat()), paint)
        else canvas.drawColor(0xFF263238.toInt())
        if (faces.isNotEmpty()) {
            // Darken the bottom so the photos stand out on any cover.
            paint.shader = LinearGradient(0f, SIZE * 0.45f, 0f, SIZE.toFloat(), 0x00000000, 0xB0000000.toInt(), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, SIZE * 0.45f, SIZE.toFloat(), SIZE.toFloat(), paint)
            paint.shader = null
        }
        val spots = faceLayout(faces.size)
        // Drawn right-to-left so the first person (the singer) sits on top at the left.
        for (i in faces.indices.reversed()) {
            val f = spots[i]
            val ring = f.d * 0.035f
            val r = RectF(f.x, f.y, f.x + f.d, f.y + f.d)
            paint.color = 0x66000000
            canvas.drawOval(RectF(r.left + 3, r.top + 6, r.right + 3, r.bottom + 6), paint)
            paint.color = 0xFFFFFFFF.toInt()
            canvas.drawOval(r, paint)
            val inner = RectF(r.left + ring, r.top + ring, r.right - ring, r.bottom - ring)
            canvas.save()
            canvas.clipPath(Path().apply { addOval(inner, Path.Direction.CW) })
            drawCropped(canvas, faces[i], inner, paint)
            canvas.restore()
        }
        badge?.let { load(context, it, 256) }?.let { logo ->
            val side = SIZE * 0.22f
            val r = RectF(SIZE - MARGIN - side, MARGIN, SIZE - MARGIN, MARGIN + side)
            val corner = side * 0.18f
            paint.color = 0x66000000
            canvas.drawRoundRect(RectF(r.left + 2, r.top + 5, r.right + 2, r.bottom + 5), corner, corner, paint)
            canvas.save()
            canvas.clipPath(Path().apply { addRoundRect(r, corner, corner, Path.Direction.CW) })
            drawCropped(canvas, logo, r, paint)
            canvas.restore()
        }
        if (lines.isNotEmpty()) drawLines(canvas, lines.take(2), if (badge != null) SIZE - 2 * MARGIN - SIZE * 0.24f else SIZE - 2 * MARGIN)
        val tmp = File(dir, "$name.tmp")
        val written = runCatching { tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }.getOrDefault(false)
        bmp.recycle()
        // Only a fully written picture is used.
        if (!written || !tmp.renameTo(out)) { tmp.delete(); return@withContext null }
        // Keep the car pictures from piling up (each is a few hundred KB): the newest 60 stay.
        runCatching {
            dir.listFiles { f -> f.name.startsWith("comp_") && f.name.endsWith(".png") }
                ?.sortedByDescending { it.lastModified() }?.drop(60)?.forEach { it.delete() }
        }
        ArtworkProvider.compositeUri(context, name) to out
    }

    /**
     * What the strip at the top says: the first year, and who wrote the words and the music.
     * At most two lines; names that don't fit end with "…".
     */
    fun strip(song: com.israeliradio.app.songinfo.SongInfo, hebrew: Boolean): List<String> {
        val year = song.year?.takeIf { it in 1900..2100 }?.toString()
        val credits = com.israeliradio.app.songinfo.creditsLine(song, hebrew)?.split(" · ").orEmpty()
        return when {
            credits.isEmpty() -> listOfNotNull(year)
            credits.size == 1 -> listOfNotNull(year, credits[0])
            else -> listOf(listOfNotNull(year, credits[0]).joinToString(" · "), credits.drop(1).joinToString(" · "))
        }
    }

    /** Large white letters on a dark strip across the top, away from the round photos at the bottom. */
    private fun drawLines(canvas: Canvas, lines: List<String>, width: Float) {
        val p = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); typeface = android.graphics.Typeface.DEFAULT_BOLD }
        val rtl = lines.any { com.israeliradio.app.songinfo.hasHebrew(it) }
        var size = 46f
        p.textSize = size
        while (size > 34f && lines.any { p.measureText(it) > width }) { size -= 2f; p.textSize = size }
        val row = size * 1.28f; val height = MARGIN + row * lines.size + size * 0.35f
        val band = Paint()
        band.color = 0xB8000000.toInt()
        canvas.drawRect(0f, 0f, SIZE.toFloat(), height, band)
        band.shader = LinearGradient(0f, height, 0f, height + 70f, 0xB8000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, height, SIZE.toFloat(), height + 70f, band)
        for ((i, l) in lines.withIndex()) {
            val t = android.text.TextUtils.ellipsize(l, p, width, android.text.TextUtils.TruncateAt.END).toString()
            // The mark at the start keeps a line that begins with a year reading from the right.
            val s = if (rtl) "\u200F$t\u200F" else t
            // (The station's picture is in the top right corner: Hebrew ends before it.)
            val x = if (rtl) MARGIN + width - p.measureText(s) else MARGIN
            canvas.drawText(s, x, MARGIN * 0.55f + row * (i + 1) - size * 0.22f, p)
        }
    }

    private fun load(context: Context, uri: Uri, target: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        // Shrink while the picture is still twice the size needed, and further for a very wide or
        // tall one, so no more than a few million pixels are ever decoded.
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= target ||
            (bounds.outWidth.toLong() / sample) * (bounds.outHeight.toLong() / sample) > 4_000_000L
        ) sample *= 2
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
    }.getOrNull()

    /** Center-crops [src] into [dst]; faces in portraits are usually in the upper part, so crop a bit higher. */
    private fun drawCropped(canvas: Canvas, src: Bitmap, dst: RectF, paint: Paint) {
        val sw = src.width; val sh = src.height
        val side = minOf(sw, sh)
        val left = (sw - side) / 2
        val top = if (sh > sw) ((sh - side) * 0.25f).toInt() else (sh - side) / 2
        canvas.drawBitmap(src, Rect(left, top, left + side, top + side), dst, paint)
    }
}
