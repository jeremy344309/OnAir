package com.israeliradio.app.logos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.core.graphics.toColorInt
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.israeliradio.app.data.Station
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Official station logos: downloaded once from the station's own website,
 * placed on the station's background color as a square, and saved on the
 * phone so they also work offline, in Android Auto and in the widget.
 * If a logo can't be loaded, callers fall back to the bundled tile.
 */
class StationLogos(private val context: Context) {
    private val dir = File(context.filesDir, "logos").apply { mkdirs() }
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val failedAt = ConcurrentHashMap<String, Long>()
    /** Last failure reason per station (shown in diagnostics). */
    val lastError = ConcurrentHashMap<String, String>()

    /**
     * Built-in stations now ship with their official logos inside the app (res/drawable-nodpi,
     * made by tools/make_official_logos.py), so nothing has to be downloaded — some station
     * sites (e.g. glz.co.il) block downloads from some networks. Downloading remains only for
     * built-in stations that have a logo address but no bundled tile.
     */
    fun hasOfficialLogo(st: Station): Boolean = st.builtIn && st.logo != null && st.logoRes == null

    private fun fileFor(st: Station): File = File(dir, safe(st.id) + "_" + (st.logo ?: "").hashCode().toUInt().toString(16) + ".png")

    /** The saved logo square, if it was already made. */
    fun cachedFile(st: Station): File? = fileFor(st).takeIf { hasOfficialLogo(st) && it.exists() && it.length() > 0 }

    /** Makes (or returns) the logo square; null if it can't be loaded right now. */
    suspend fun ensure(st: Station, timeoutMs: Long = 12_000): File? {
        if (!hasOfficialLogo(st)) return null
        cachedFile(st)?.let { return it }
        val lastFail = failedAt[st.id]
        if (lastFail != null && System.currentTimeMillis() - lastFail < 90_000L) return null
        val lock = locks.getOrPut(st.id) { Mutex() }
        return lock.withLock {
            cachedFile(st) ?: withTimeoutOrNull(timeoutMs) { render(st) }.also { if (it == null) failedAt[st.id] = System.currentTimeMillis() }
        }
    }

    private suspend fun render(st: Station): File? {
        val request = ImageRequest.Builder(context)
            .data(st.logo)
            .size(SIZE)
            .allowHardware(false)
            .build()
        val result = SingletonImageLoader.get(context).execute(request)
        if (result !is SuccessResult) {
            val err = (result as? coil3.request.ErrorResult)?.throwable
            lastError[st.id] = (err?.let { it::class.java.simpleName + ": " + it.message } ?: "unknown")
            // (The kind of trouble only: a logo's address, or a message with it, stays out of Android's log.)
            android.util.Log.w("StationLogos", "Logo failed for ${st.id}: ${err?.let { it::class.java.simpleName } ?: "unknown"}")
            return null
        }
        val src = result.image.toBitmap()
        return withContext(Dispatchers.IO) {
            val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(parseColor(st.logoBg) ?: android.graphics.Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val w = src.width.toFloat(); val h = src.height.toFloat()
            when (st.logoMode) {
                "fill" -> canvas.drawBitmap(src, null, RectF(0f, 0f, SIZE.toFloat(), SIZE.toFloat()), paint)
                "crop" -> {
                    val s = minOf(src.width, src.height)
                    val l = (src.width - s) / 2; val t = (src.height - s) / 2
                    canvas.drawBitmap(src, Rect(l, t, l + s, t + s), RectF(0f, 0f, SIZE.toFloat(), SIZE.toFloat()), paint)
                }
                else -> {
                    val inner = SIZE * (1f - 2f * st.logoPad.coerceIn(0f, 0.4f))
                    val scale = minOf(inner / w, inner / h)
                    val dw = w * scale; val dh = h * scale
                    val left = (SIZE - dw) / 2f; val top = (SIZE - dh) / 2f
                    canvas.drawBitmap(src, null, RectF(left, top, left + dw, top + dh), paint)
                }
            }
            val file = fileFor(st)
            val tmp = File(dir, file.name + ".tmp")
            tmp.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (!tmp.renameTo(file)) {
                lastError[st.id] = "could not save logo file"
                tmp.delete()
                return@withContext null
            }
            // Only now remove older versions of this station's logo (never the new file).
            dir.listFiles()?.filter { it.name.startsWith(safe(st.id) + "_") && it.name != file.name }?.forEach { it.delete() }
            file
        }
    }

    /** Small bitmap for the widget: official logo if saved, otherwise null. */
    fun cachedBitmap(st: Station, size: Int): Bitmap? = cachedFile(st)?.let { f ->
        runCatching {
            BitmapFactory.decodeFile(f.absolutePath)?.let { Bitmap.createScaledBitmap(it, size, size, true) }
        }.getOrNull()
    }

    companion object {
        const val SIZE = 384
        private val UNSAFE = Regex("[^A-Za-z0-9_]")
        private fun safe(id: String) = id.replace(UNSAFE, "_")
        fun parseColor(s: String?): Int? = s?.let { runCatching { it.toColorInt() }.getOrNull() }
    }
}
