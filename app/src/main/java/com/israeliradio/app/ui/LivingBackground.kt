package com.israeliradio.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import com.israeliradio.app.analysis.MusicSummary
import kotlin.math.cos
import kotlin.math.sin

/** What the background shows: its colours and how it moves. */
data class Ambience(val colors: List<Color>, val speed: Float, val brightness: Float, val pulse: Boolean)

/**
 * The colours and motion for the player's background.
 * - Colours: the song's cover, else the station's logo.
 * - With [followMood]: warmer and faster for happy/energetic music, cooler and slower for calm or sad music;
 *   talk and ads: the station's colours, dim and almost still.
 */
fun ambienceFor(cover: ArtColors?, station: ArtColors?, summary: MusicSummary?, talk: Boolean, followMood: Boolean): Ambience? {
    val base = (if (talk) station ?: cover else cover ?: station) ?: return null
    var colors = listOf(base.main, base.second, base.third)
    if (!followMood) return Ambience(colors, 0.5f, 1f, false)
    if (talk) return Ambience(colors.map { lerp(it, Color(0xFF1C1430), .35f) }, 0.1f, 0.7f, false)
    val s = summary ?: return Ambience(colors, 0.5f, 1f, true)
    val happy = s.happy ?: .5f; val sad = s.sad ?: .3f; val relaxed = s.relaxed ?: .5f
    val energy = listOfNotNull(s.aggressive, s.party, s.danceable).let { if (it.isEmpty()) .5f else it.average().toFloat() }
    val valence = (happy - sad).coerceIn(-1f, 1f)
    val warm = Color(0xFFFF7A1A); val cool = Color(0xFF2E4FA8)
    colors = colors.map { if (valence >= 0) lerp(it, warm, valence * .25f) else lerp(it, cool, -valence * .3f) }
    val speed = (0.25f + energy * 1.4f - relaxed * 0.25f).coerceIn(0.15f, 1.6f)
    val brightness = (0.75f + valence * .2f + energy * .1f).coerceIn(0.55f, 1.05f)
    return Ambience(colors, speed, brightness, energy > .45f)
}

/**
 * Three soft colour clouds drifting behind the player. Moves only while [playing]; stands still when
 * Android's "Remove animations" is on. [beat] (0..1, from the visualizer) adds a small swell.
 */
@Composable
fun LivingBackground(ambience: Ambience, playing: Boolean, strength: Float, beat: () -> Float, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val noMotion = remember {
        android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    // Colours and speed change smoothly from song to song.
    val c0 by animateColorAsState(ambience.colors[0], tween(1500), label = "c0")
    val c1 by animateColorAsState(ambience.colors[1], tween(1500), label = "c1")
    val c2 by animateColorAsState(ambience.colors[2], tween(1500), label = "c2")
    val speed by animateFloatAsState(if (playing) ambience.speed else 0f, tween(1500), label = "speed")
    var t by remember { mutableFloatStateOf(0f) }
    var swell by remember { mutableFloatStateOf(0f) }
    val current by androidx.compose.runtime.rememberUpdatedState(ambience)
    val speedNow by androidx.compose.runtime.rememberUpdatedState(speed)
    LaunchedEffect(playing, noMotion) {
        if (noMotion) return@LaunchedEffect
        var last = 0L
        var acc = 0f
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) acc += ((now - last) / 1e9f).coerceAtMost(0.1f)
                last = now
                // About 30 updates a second is plenty for slow clouds (and easier on the battery).
                if (acc >= 1f / 31f) {
                    val dt = acc; acc = 0f
                    t += dt * speedNow
                    val b = if (current.pulse) beat() else 0f
                    swell += (b - swell) * (dt * 8f).coerceAtMost(1f)
                }
            }
            if (!playing && speedNow < 0.01f) break
        }
    }
    val a = strength * ambience.brightness
    Canvas(modifier) {
        val w = size.width; val h = size.height
        val r = maxOf(w, h) * (0.55f + swell * 0.04f)
        fun blob(color: Color, cx: Float, cy: Float, rad: Float) = drawCircle(
            Brush.radialGradient(listOf(color.copy(alpha = a.coerceIn(0f, 1f)), color.copy(alpha = 0f)), center = Offset(cx, cy), radius = rad),
            radius = rad, center = Offset(cx, cy),
        )
        blob(c0, w * (0.25f + 0.15f * sin(t * 0.7f)), h * (0.18f + 0.08f * cos(t * 0.5f)), r)
        blob(c1, w * (0.85f + 0.12f * cos(t * 0.6f)), h * (0.45f + 0.10f * sin(t * 0.4f)), r * 0.9f)
        blob(c2, w * (0.35f + 0.18f * sin(t * 0.45f + 1f)), h * (0.85f + 0.06f * cos(t * 0.55f)), r)
    }
}
