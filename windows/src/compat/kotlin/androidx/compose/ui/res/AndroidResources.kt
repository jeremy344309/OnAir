package androidx.compose.ui.res

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import org.jetbrains.compose.resources.decodeToImageVector
import java.util.concurrent.ConcurrentHashMap

@Composable
fun stringResource(id: Int): String = LocalContext.current.resources.getString(id)
@Composable
fun stringResource(id: Int, vararg formatArgs: Any): String = LocalContext.current.resources.getString(id, *formatArgs)
@Composable
fun pluralStringResource(id: Int, count: Int): String = LocalContext.current.resources.getQuantityString(id, count)
@Composable
fun pluralStringResource(id: Int, count: Int, vararg formatArgs: Any): String = LocalContext.current.resources.getQuantityString(id, count, *formatArgs)

private val vectors = ConcurrentHashMap<Int, ImageVector>(); private val pictures = ConcurrentHashMap<Int, Painter>()
/** One of the app's own drawings. */
@Composable
fun painterResource(id: Int): Painter {
    val name = remember(id) { Resources.fileName(id) ?: error("no drawing $id") }
    return if (name.endsWith(".xml")) { val d = LocalDensity.current; rememberVectorPainter(vectors.getOrPut(id) { Resources.bytes(id).decodeToString().replace("@android:color/white", "#FFFFFFFF").encodeToByteArray().decodeToImageVector(d) }) }
    else pictures.getOrPut(id) { BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(Resources.bytes(id)).toComposeImageBitmap()) }
}
