package com.israeliradio.app.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import com.israeliradio.app.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The full player: grows out of the small player (or Home's card) at [from] and shrinks back into
 * it. Swipe down (from the top of the page), the arrow, or Back closes it; Android's back gesture
 * shows it shrinking while the finger moves.
 */
@Composable
fun PlayerSheet(open: Boolean, from: () -> Rect?, onClose: () -> Unit, header: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    // 0 = small player, 1 = full screen.
    val grow = remember { Animatable(0f) }
    var present by remember { mutableStateOf(open) }
    var origin by remember { mutableStateOf<Rect?>(null) }
    val scope = rememberCoroutineScope()
    val close by rememberUpdatedState(onClose)
    LaunchedEffect(open) {
        if (open) {
            origin = from(); present = true
            grow.animateTo(1f, tween(320, easing = FastOutSlowInEasing))
        } else if (present) {
            origin = from() ?: origin
            grow.animateTo(0f, tween(260, easing = FastOutSlowInEasing))
            present = false
        }
    }
    if (!present) return
    // Registered one frame later than the page underneath, also after a rotation: Back closes the player first.
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; late = true }
    if (late) PredictiveBackHandler(enabled = open) { progress ->
        try {
            progress.collect { e -> grow.snapTo(1f - e.progress * 0.25f) }
            close()
        } catch (e: CancellationException) {
            scope.launch { grow.animateTo(1f) }
            throw e
        }
    }
    // Pulling down at the top of the page moves the sheet with the finger.
    var pulled by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(open) { if (open) pulled = 0f else if (pulled > 0f) Animatable(pulled).animateTo(0f, tween(260, easing = FastOutSlowInEasing)) { pulled = value } }
    val density = androidx.compose.ui.platform.LocalDensity.current
    fun release(velocity: Float) {
        val dp = pulled / density.density
        if (dp > 150f || velocity / density.density > 650f && dp > 15f) close()
        else if (pulled > 0f) scope.launch { Animatable(pulled).animateTo(0f) { pulled = value } }
    }
    val pull = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (pulled <= 0f || available.y >= 0f) return Offset.Zero
                val take = maxOf(available.y, -pulled)
                pulled += take
                return Offset(0f, take)
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                // Only a finger pulls the sheet; a fling that reaches the top just stops there.
                if (available.y <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                pulled += available.y
                return Offset(0f, available.y)
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pulled <= 0f) return Velocity.Zero
                release(available.y)
                return available
            }
        }
    }
    val container = MaterialTheme.colorScheme.surface
    val title = stringResource(R.string.player_title)
    Box(Modifier.fillMaxSize()) {
        // The rest of the app gets darker as the player grows, and can't be tapped through it.
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = grow.value }.background(MaterialTheme.colorScheme.scrim.copy(alpha = .4f)).pointerInput(Unit) { detectVerticalDragGestures { _, _ -> } })
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val full = measurable.measure(constraints)
                    val p = grow.value
                    val o = origin ?: Rect(0f, constraints.maxHeight * .85f, constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
                    val w = lerp(o.width, full.width.toFloat(), p).roundToInt().coerceIn(1, full.width.coerceAtLeast(1))
                    val h = lerp(o.height, full.height.toFloat(), p).roundToInt().coerceIn(1, full.height.coerceAtLeast(1))
                    // The page keeps its full size inside; only the window onto it grows.
                    layout(full.width, full.height) {
                        val x = lerp(o.left, 0f, p).roundToInt(); val y = lerp(o.top, 0f, p).roundToInt() + pulled.roundToInt()
                        full.placeWithLayer(0, 0) {
                            translationX = (x + (w - full.width) / 2f)
                            translationY = y.toFloat()
                            clip = true
                            shape = WindowShape((full.width - w) / 2f, w.toFloat(), h.toFloat(), lerp(24.dp, 0.dp, p).toPx())
                        }
                    }
                }
                .semantics { paneTitle = title }
                .background(container),
        ) {
            CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides contentColorFor(container)) {
                Column(
                    Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().nestedScroll(pull)
                        .graphicsLayer { alpha = ((grow.value - .15f) / .45f).coerceIn(0f, 1f) },
                ) {
                    Box(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).zIndex(1f).pointerInput(Unit) {
                            var v = 0f
                            detectVerticalDragGestures(onDragStart = { v = 0f }, onDragEnd = { release(v * 60f) }, onDragCancel = { release(0f) }) { _, dy -> pulled = (pulled + dy).coerceAtLeast(0f); v = dy }
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (header != null) header() else Box(Modifier.size(36.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .4f)))
                        IconButton(onClick = { close() }, modifier = Modifier.align(Alignment.CenterStart)) {
                            Icon(painterResource(R.drawable.ic_arrow_down), stringResource(R.string.close_player))
                        }
                    }
                    content()
                }
            }
        }
    }
}

/** A rounded window of [w] × [h] starting [left] pixels in. */
private data class WindowShape(val left: Float, val w: Float, val h: Float, val radius: Float) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density) =
        androidx.compose.ui.graphics.Outline.Rounded(
            androidx.compose.ui.geometry.RoundRect(left, 0f, left + w, h, androidx.compose.ui.geometry.CornerRadius(radius)),
        )
}
