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
 * Builds the album art shown in the car with small round photos of the artist and
 * songwriters in its bottom corner (Android Auto shows only one picture per song).
 * Images are read through this app's [ArtworkProvider], which downloads and caches them.
 */
object CarArt {
    private const val SIZE = 640
    private const val CIRCLE = 176
    private const val RING = 7

    /** Returns a content URI for the composed picture, or null if nothing could be drawn. */
    suspend fun compose(context: Context, key: String, base: Uri?, photos: List<Uri>): Uri? = withContext(Dispatchers.IO) {
        if (photos.isEmpty()) return@withContext null
        val dir = File(context.cacheDir, "artwork").apply { mkdirs() }
        val name = "comp_" + ArtworkProvider.sha1(key + "|" + base + "|" + photos.joinToString()) + ".png"
        val out = File(dir, name)
        if (out.exists() && out.length() > 0) return@withContext ArtworkProvider.compositeUri(context, name)
        val faces = photos.take(3).mapNotNull { load(context, it, CIRCLE * 2) }
        if (faces.isEmpty()) return@withContext null
        val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val baseBmp = base?.let { load(context, it, SIZE) }
        if (baseBmp != null) drawCropped(canvas, baseBmp, RectF(0f, 0f, SIZE.toFloat(), SIZE.toFloat()), paint)
        else canvas.drawColor(0xFF263238.toInt())
        // Darken the bottom so the photos stand out on any cover.
        paint.shader = LinearGradient(0f, SIZE * 0.55f, 0f, SIZE.toFloat(), 0x00000000, 0xB0000000.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, SIZE * 0.55f, SIZE.toFloat(), SIZE.toFloat(), paint)
        paint.shader = null
        val step = (CIRCLE * 0.78f)
        val y = SIZE - 26f - CIRCLE
        // Draw right-to-left so the first person (the singer) sits on top at the left.
        for (i in faces.indices.reversed()) {
            val x = 26f + i * step
            val r = RectF(x, y, x + CIRCLE, y + CIRCLE)
            paint.color = 0x66000000
            canvas.drawOval(RectF(r.left + 3, r.top + 6, r.right + 3, r.bottom + 6), paint)
            paint.color = 0xFFFFFFFF.toInt()
            canvas.drawOval(r, paint)
            val inner = RectF(r.left + RING, r.top + RING, r.right - RING, r.bottom - RING)
            canvas.save()
            canvas.clipPath(Path().apply { addOval(inner, Path.Direction.CW) })
            drawCropped(canvas, faces[i], inner, paint)
            canvas.restore()
        }
        val tmp = File(dir, "$name.tmp")
        tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        tmp.renameTo(out)
        bmp.recycle()
        ArtworkProvider.compositeUri(context, name)
    }

    private fun load(context: Context, uri: Uri, target: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= target && bounds.outHeight / (sample * 2) >= target) sample *= 2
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
