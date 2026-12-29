package com.israeliradio.app.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.nativeCanvas
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap

// The phone's Pictures.kt, for the computer's picture library. The app's own drawings are named by a number, as there.

fun pictureRequest(ctx: Context, data: Any?, size: Int? = null, readable: Boolean = false, key: String? = null): ImageRequest =
    ImageRequest.Builder(PlatformContext.INSTANCE).data(if (data is Int) OwnDrawing(data) else data).apply { if (size != null) size(size); if (key != null) memoryCacheKey(key) }.build()
private val loader: ImageLoader get() = SingletonImageLoader.get(PlatformContext.INSTANCE)
suspend fun pictureBitmap(ctx: Context, data: Any?, size: Int? = null, failed: (Throwable) -> Unit = {}): Bitmap? = when (val r = loader.execute(pictureRequest(ctx, data, size))) { is SuccessResult -> r.image.pixels(); is ErrorResult -> { failed(r.throwable); null } }
suspend fun pictureOpens(ctx: Context, data: Any?): Boolean = loader.execute(pictureRequest(ctx, data)) is SuccessResult
fun pictureAhead(ctx: Context, data: Any?, size: Int) { loader.enqueue(pictureRequest(ctx, data, size)) }
fun coil3.Image.pixels(): Bitmap = Bitmap.of(toBitmap())

/** One of the app's own drawings, by its number. */
data class OwnDrawing(val id: Int)
class OwnDrawingFetcher(private val d: OwnDrawing) : coil3.fetch.Fetcher {
    override suspend fun fetch(): coil3.fetch.FetchResult = coil3.fetch.SourceFetchResult(coil3.decode.ImageSource(okio.Buffer().write(android.content.res.Resources.bytes(d.id)), okio.FileSystem.SYSTEM), null, coil3.decode.DataSource.DISK)
    class Factory : coil3.fetch.Fetcher.Factory<OwnDrawing> { override fun create(data: OwnDrawing, options: coil3.request.Options, imageLoader: ImageLoader) = if (android.content.res.Resources.fileName(data.id)?.endsWith(".xml") == true) null else OwnDrawingFetcher(data) }
    class Key : coil3.key.Keyer<OwnDrawing> { override fun key(data: OwnDrawing, options: coil3.request.Options) = "own:${data.id}" }
}

fun pen(c: androidx.compose.ui.graphics.Canvas): android.graphics.Canvas = android.graphics.Canvas(c.nativeCanvas)

fun wholeWindow() = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, usePlatformInsets = false)
