package com.israeliradio.app.ui

import android.content.Context
import android.view.SurfaceView
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.tv.PictureSize
import com.israeliradio.app.tv.Step
import com.israeliradio.app.tv.TvEngine
import com.israeliradio.app.tv.TvProgram
import com.israeliradio.app.tv.TvState
import kotlinx.coroutines.delay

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

/** What is being tried when the picture stops, in plain words; and what you can do when nothing helped. */
@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
fun TvTrouble(tv: TvEngine, st: TvState, modifier: Modifier = Modifier, buttons: Boolean = true) {
    // A short wait needs no words.
    var late by remember(st.channel?.id, st.step, st.buffering) { mutableStateOf(false) }
    LaunchedEffect(st.channel?.id, st.step, st.buffering) { delay(if (st.step == null) 2_500 else 700); late = true }
    if (st.channel == null || !st.wantsToPlay && !st.gaveUp) return
    val waiting = st.buffering || st.step != null && !st.playing
    if (!waiting && !st.gaveUp) return
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = if (late || st.gaveUp) .66f else 0f)).padding(horizontal = 20.dp, vertical = 14.dp).semantics { liveRegion = LiveRegionMode.Polite },
        Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally,
    ) {
        if (!st.gaveUp) CircularProgressIndicator(Modifier.size(36.dp), color = Color.White, strokeWidth = 3.dp)
        if (st.gaveUp || late) Text(stepText(st.step), color = Color.White, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        if (st.gaveUp && buttons) FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
            // The strong button is the one most likely to help: the same link was just tried several times, and a refusal seldom changes.
            // Another link only by your word: after a refusal nothing goes on by itself.
            val acts = listOfNotNull(
                stringResource(R.string.retry) to { tv.retry() }, st.otherLink?.let { o -> stringResource(R.string.try_other_link) to { tv.useSource(o); Unit } }, stringResource(R.string.next_channel) to { tv.zap(1); Unit },
            ).let { l -> if (st.step == Step.REFUSED) l.reversed() else if (st.otherLink != null) listOf(l[1], l[0], l[2]) else l }
            acts.forEachIndexed { i, (word, act) -> if (i == 0) Button(colors = mainButton(), onClick = act, modifier = Modifier.boxFirst()) { Text(word) } else FilledTonalButton(onClick = act) { Text(word) } }
        }
        if (st.gaveUp && buttons && st.otherLink != null) Text(stringResource(R.string.source_note), color = Color.White.copy(alpha = .8f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
    }
}

@Composable
fun stepText(s: Step?): String = stringResource(when (s) {
    null -> R.string.tv_loading
    Step.RETRY -> R.string.step_retry; Step.REJOIN -> R.string.step_rejoin; Step.RELOAD -> R.string.step_reload; Step.LOWER -> R.string.step_lower; Step.BACKUP -> R.string.step_backup
    Step.GIVE_UP -> R.string.step_give_up; Step.REFUSED -> R.string.step_refused; Step.WAIT_FOR_INTERNET -> R.string.step_no_internet
})

/** What's on now and next on every channel, renewed as time passes and when the guide changes: one query for every page. */
@Composable
fun rememberNowNext(): Map<String, Pair<TvProgram?, TvProgram?>> {
    val m by LocalContext.current.container.tvGuide.current.collectAsStateWithLifecycle()
    return m
}

/** A clock that ticks every few seconds, for "minutes left" and progress lines. */
@Composable
fun rememberNow(everyMs: Long = 15_000): Long {
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val t by produceState(System.currentTimeMillis()) { life.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { while (true) { value = System.currentTimeMillis(); delay(everyMs) } } }
    return t
}

@Composable
fun minutesLeft(p: TvProgram, now: Long): String = minLeft(p.minutesLeft(now))
/** "14 min left". */
@Composable
fun minLeft(n: Int): String = androidx.compose.ui.res.pluralStringResource(R.plurals.min_left_n, n, n)
