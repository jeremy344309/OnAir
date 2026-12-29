package com.israeliradio.app.ui

import android.content.Context
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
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

/** Something that takes the whole screen for itself: a window without a frame, on the screen where the app is. Esc closes it. */
@androidx.compose.runtime.Composable
fun WholeScreen(onClose: () -> Unit, content: @androidx.compose.runtime.Composable () -> Unit) {
    val b = androidx.compose.runtime.remember { java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow?.graphicsConfiguration?.bounds ?: java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }; val stack = androidx.compose.runtime.remember { androidx.activity.compose.BackStack() }
    val state = androidx.compose.ui.window.rememberWindowState(position = androidx.compose.ui.window.WindowPosition(b.x.dp, b.y.dp), width = b.width.dp, height = b.height.dp)
    androidx.compose.ui.window.Window(onClose, state, title = "OnAir", undecorated = true, resizable = false, onKeyEvent = { e -> if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && e.key == androidx.compose.ui.input.key.Key.Escape) { if (!stack.back()) onClose(); true } else false }) {
        androidx.compose.runtime.LaunchedEffect(Unit) { window.bounds = b; window.toFront(); window.requestFocus() }
        androidx.compose.runtime.CompositionLocalProvider(androidx.activity.compose.LocalBackStack provides stack) { com.israeliradio.app.win.InPane(b.width.dp, b.height.dp) { content() } }
    }
}
fun wholeWindow() = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, usePlatformInsets = false)
