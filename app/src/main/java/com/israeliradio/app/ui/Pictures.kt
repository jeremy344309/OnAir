package com.israeliradio.app.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.nativeCanvas
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap

/** Asks for a picture: a link, a file or one of the app's own. (In one place: a computer loads them a little differently.) */
fun pictureRequest(ctx: Context, data: Any?, size: Int? = null, /** its pixels will be looked at */ readable: Boolean = false, key: String? = null): ImageRequest =
    ImageRequest.Builder(ctx).data(data).apply { if (size != null) size(size); if (readable) allowHardware(false); if (key != null) memoryCacheKey(key) }.build()

/** The picture's pixels, or null when it can't be loaded; [failed] is told why. */
suspend fun pictureBitmap(ctx: Context, data: Any?, size: Int? = null, failed: (Throwable) -> Unit = {}): Bitmap? =
    when (val r = SingletonImageLoader.get(ctx).execute(pictureRequest(ctx, data, size, readable = true))) { is SuccessResult -> r.image.pixels(); is coil3.request.ErrorResult -> { failed(r.throwable); null } }

/** Whether the picture can be loaded at all (it is kept for later). */
suspend fun pictureOpens(ctx: Context, data: Any?): Boolean = SingletonImageLoader.get(ctx).execute(pictureRequest(ctx, data)) is SuccessResult
/** Fetches the picture ahead of time. */
fun pictureAhead(ctx: Context, data: Any?, size: Int) { SingletonImageLoader.get(ctx).enqueue(pictureRequest(ctx, data, size)) }

fun coil3.Image.pixels(): Bitmap = toBitmap()

/** The screen's canvas in the form the flat pictures draw on. */
fun pen(c: androidx.compose.ui.graphics.Canvas): android.graphics.Canvas = c.nativeCanvas

/** A page of its own over everything, to the edges of the screen. */
/** Something that takes the whole screen for itself. */
@androidx.compose.runtime.Composable
fun WholeScreen(onClose: () -> Unit, content: @androidx.compose.runtime.Composable () -> Unit) = androidx.compose.ui.window.Dialog(onClose, wholeWindow(), content)
fun wholeWindow() = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
