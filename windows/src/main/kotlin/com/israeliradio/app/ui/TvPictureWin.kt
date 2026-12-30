package com.israeliradio.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.tv.PictureSize
import com.israeliradio.app.win.Windows
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode

/** The picture is on the whole screen now: here its place stays dark. */
val LocalPictureElsewhere = androidx.compose.runtime.compositionLocalOf { false }

private val ids = java.util.concurrent.atomic.AtomicInteger()

/** The channel's picture (or a sign that only the sound plays). It is an ordinary part of the window: anything can lie on it. */
@Composable
fun TvPicture(modifier: Modifier = Modifier, forceFit: Boolean = false) {
    val tv = LocalContext.current.container.tv; val st by tv.state.collectAsState(); val size = if (forceFit) PictureSize.FIT else st.size
    if (LocalPictureElsewhere.current) { Box(modifier.background(Color.Black)); return }
    val me = androidx.compose.runtime.remember { "tv" + ids.incrementAndGet() }
    DisposableEffect(Unit) { tv.surfaceShown(true); onDispose { tv.surfaceShown(false); tv.seen(me, 0) } }
    val awake = st.wantsToPlay && !st.soundOnly && !st.gaveUp; DisposableEffect(awake) { Windows.awake(me, awake, screen = true); onDispose { Windows.awake(me, false, screen = true) } }
    // A channel that is a web page stands in a small window of its own, exactly in this place.
    if (st.web != null) { Box(modifier.background(Color.Black)) { if (st.web?.step != com.israeliradio.app.web.WebShow.Step.FAILED) Box(Modifier.fillMaxSize().then(com.israeliradio.app.web.WebStage.place())); WebCover(st) }; return }
    Box(modifier.background(Color.Black).clipToBounds().onSizeChanged { tv.seen(me, it.height) }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val i = tv.frame.value?.image ?: return@Canvas; if (i.isClosed) return@Canvas; val w = this.size.width; val h = this.size.height; val iw = i.width.toFloat(); val ih = i.height.toFloat()
            val k = when (size) { PictureSize.FIT -> minOf(w / iw, h / ih); PictureSize.FILL -> maxOf(w / iw, h / ih); PictureSize.STRETCH -> 0f }
            val dw = if (k == 0f) w else iw * k; val dh = if (k == 0f) h else ih * k
            drawIntoCanvas { c -> c.nativeCanvas.drawImageRect(i, Rect.makeWH(iw, ih), Rect.makeXYWH((w - dw) / 2, (h - dh) / 2, dw, dh), if (dw < iw * .7f) org.jetbrains.skia.FilterMipmap(org.jetbrains.skia.FilterMode.LINEAR, org.jetbrains.skia.MipmapMode.NONE) else SamplingMode.LINEAR, null, true) }
        }
        if (st.soundOnly) Column(Modifier.fillMaxSize().background(Color(0xFF101114)), Arrangement.spacedBy(8.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Icon(painterResource(R.drawable.sym_volume_up), stringResource(R.string.sound_only), Modifier.size(if (forceFit) 24.dp else 40.dp), tint = Color.White.copy(alpha = .8f)); if (!forceFit) Text(stringResource(R.string.sound_only), color = Color.White, style = MaterialTheme.typography.titleMedium)
        }
    }
}
