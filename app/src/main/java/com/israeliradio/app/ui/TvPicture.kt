package com.israeliradio.app.ui

import android.content.Context
import android.view.SurfaceView
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.tv.PictureSize

/** The channel's picture (or a sign that only the sound plays). Nothing on it takes a touch: the screen around it does. */
@OptIn(UnstableApi::class)
@Composable
fun TvPicture(modifier: Modifier = Modifier, forceFit: Boolean = false) {
    val tv = LocalContext.current.container.tv
    val player by tv.player.collectAsStateWithLifecycle()
    val st by tv.state.collectAsStateWithLifecycle()
    val shown = player
    LifecycleStartEffect(Unit) { tv.surfaceShown(true); onStopOrDispose { tv.surfaceShown(false) } }
    // The screen stays on while a picture plays.
    val view = LocalView.current
    val awake = st.wantsToPlay && !st.soundOnly && !st.gaveUp
    DisposableEffect(awake) { view.keepScreenOn = awake; onDispose { view.keepScreenOn = false } }
    // A channel that is a web page: its page takes the place of the player's picture. One page, which moves along from place to place.
    if (st.web != null) { val pane by tv.web.player.pane.collectAsStateWithLifecycle(); val act = LocalContext.current.activity()
        Box(modifier.background(Color.Black)) { (pane as? com.israeliradio.app.web.AndroidPane)?.let { p -> androidx.compose.runtime.key(p) {
            AndroidView({ c -> android.widget.FrameLayout(c).also { it.setBackgroundColor(android.graphics.Color.BLACK) } }, Modifier.fillMaxSize(), update = { f -> if (p.screen.parent !== f) { (p.screen.parent as? ViewGroup)?.removeView(p.screen); p.showIn(act); f.addView(p.screen, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)) } }, onRelease = { f -> f.removeAllViews() })
        } }; WebCover(st) }
        return }
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { ctx: Context ->
                PlayerView(ctx).apply {
                    useController = false; isFocusable = false; isClickable = false; descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER); setShutterBackgroundColor(android.graphics.Color.BLACK)
                    importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    (videoSurfaceView as? SurfaceView)?.isFocusable = false
                }
            },
            update = { v ->
                if (v.player !== shown) v.player = shown
                v.resizeMode = when (if (forceFit) PictureSize.FIT else st.size) {
                    PictureSize.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT; PictureSize.FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM; PictureSize.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                }
            },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize(),
        )
        if (st.soundOnly) Column(Modifier.fillMaxSize().background(Color(0xFF101114)), Arrangement.Center, Alignment.CenterHorizontally) {
            // In a small picture the sign alone; else the words, below the pause button.
            if (forceFit) Icon(painterResource(R.drawable.sym_volume_up), stringResource(R.string.sound_only), Modifier.size(24.dp), tint = Color.White.copy(alpha = .8f))
            else Text(stringResource(R.string.sound_only), color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 92.dp))
        }
    }
}
