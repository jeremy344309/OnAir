package com.israeliradio.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.drawText
import com.israeliradio.app.songid.AudioTap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Settings → Visualizer. */
enum class VisualizerStyle { OFF, BARS, MIRROR, WAVE, RING, MUSIC_WHEEL }

/**
 * Finds the beat: the lowest notes are clearly louder than they were over their own last half
 * second. At most about three a second, whatever the number of frames.
 */
class BeatFinder {
    private var usual = 0f; private var beat = 0f; private var since = 1f
    /** @param low how loud the lowest notes are, 0..1; @return 1 on a beat, falling to 0 after it */
    fun next(low: Float, dt: Float): Float {
        since += dt
        if (low > usual + 0.09f && low > 0.4f && since >= 0.3f) { beat = 1f; since = 0f } else beat = max(0f, beat - dt * 2.8f)
        usual += (low - usual) * min(1f, dt * 3.2f)
        return beat
    }
}

/**
 * Turns the audio the app is playing into frequency bands and a loudness history for drawing.
 * Uses the app's own decoded audio (no microphone permission, unlike Android's Visualizer API).
 */
class VisualizerEngine(private val tap: AudioTap) {
    companion object {
        const val FFT_SIZE = 2048
        const val BANDS = 48
        const val HISTORY = 72
        /** Audio reaches the app a little before it is heard; draw what is being heard now. */
        const val DELAY_SECONDS = 0.3
    }

    private val samples = FloatArray(FFT_SIZE)
    private val re = FloatArray(FFT_SIZE)
    private val im = FloatArray(FFT_SIZE)
    private val window = FloatArray(FFT_SIZE) { (0.5 - 0.5 * cos(2 * PI * it / (FFT_SIZE - 1))).toFloat() }

    /** Smoothed band levels 0..1, low to high frequencies. */
    val bands = FloatArray(BANDS)
    /** Slowly falling peak markers for the bars. */
    val peaks = FloatArray(BANDS)
    /** Loudness history 0..1, oldest first (for the mirrored waveform). */
    val history = FloatArray(HISTORY)
    /** Bass energy 0..1 (for the glow). */
    var bass = 0f
        private set
    private var lastHistoryNanos = 0L
    private var lastNanos = 0L

    /** The 12 notes (C … B) sounding now, 0..1, for the music wheel (a longer window resolves low notes). */
    val chroma = FloatArray(12)
    /** 1 on a beat, falling to 0 (drives the pulse). */
    var beat = 0f
        private set
    private val beats = BeatFinder()
    /** [beat], also while no style is drawn (the moving background asks for it then). */
    fun beatNow(): Float { val t = System.nanoTime(); if (t - lastNanos > 100_000_000L) update(t); return beat }
    private var chromaFrame = 0
    private val chromaFft = com.israeliradio.app.analysis.Fft(8192)
    private val cSamples = FloatArray(8192)
    private val cRe = FloatArray(8192)
    private val cIm = FloatArray(8192)
    private val cMag = FloatArray(4097)
    private val cWindow = FloatArray(8192) { (0.5 - 0.5 * cos(2 * PI * it / 8191)).toFloat() }
    /** Set by the screen that shows the music wheel (the chroma costs a little more). */
    var wantChroma = false

    private var pcRate = 0
    private var pcTable = IntArray(0)
    /** FFT bin → pitch class (−1 = out of range or between notes), worked out once per sample rate. */
    private fun pitchClasses(rate: Int): IntArray {
        if (rate == pcRate) return pcTable
        pcTable = IntArray(4097) { k ->
            val f = k * rate / 8192.0
            if (k == 0 || f < 80 || f > 4200) -1 else {
                val midi = 69 + 12 * kotlin.math.log2(f / 440.0)
                val near = kotlin.math.round(midi)
                if (kotlin.math.abs(midi - near) > 0.4) -1 else ((near.toInt() % 12) + 12) % 12
            }
        }
        pcRate = rate
        return pcTable
    }

    private fun updateChroma(rate: Int, dt: Float) {
        if (!tap.recent(cSamples, DELAY_SECONDS)) return
        for (i in 0 until 8192) { cRe[i] = cSamples[i] * cWindow[i] }
        chromaFft.magnitudes(cRe, cIm, cMag)
        val acc = FloatArray(12)
        val pcs = pitchClasses(rate)
        for (k in 1 until 4097) {
            val pc = pcs[k]
            if (pc >= 0) acc[pc] += kotlin.math.ln(1f + 50f * cMag[k])
        }
        val m = acc.max()
        for (i in 0 until 12) {
            val v = if (m > 0) acc[i] / m else 0f
            val target = v * v
            chroma[i] += (target - chroma[i]) * min(1f, dt * 4 * 4f)
        }
    }

    /** Call once per frame. Returns false when there is no audio to show. */
    fun update(frameNanos: Long, live: Boolean = true): Boolean {
        val dt = if (lastNanos == 0L) 1f / 60 else ((frameNanos - lastNanos) / 1e9f).coerceIn(0.001f, 0.1f)
        lastNanos = frameNanos
        if (!live || !tap.recent(samples, DELAY_SECONDS)) {
            decay(dt)
            return false
        }
        val rate = tap.sampleRate.takeIf { it > 0 } ?: 44100
        for (i in 0 until FFT_SIZE) { re[i] = samples[i] * window[i]; im[i] = 0f }
        fft(re, im)

        // Log-spaced bands from 40 Hz to 16 kHz (or the stream's upper limit).
        val maxHz = min(16_000.0, rate / 2.0 * 0.95)
        val minHz = 40.0
        val binHz = rate.toDouble() / FFT_SIZE
        var bassAcc = 0f
        for (b in 0 until BANDS) {
            val f0 = minHz * (maxHz / minHz).pow(b.toDouble() / BANDS)
            val f1 = minHz * (maxHz / minHz).pow((b + 1).toDouble() / BANDS)
            val i0 = max(1, (f0 / binHz).toInt())
            val i1 = max(i0 + 1, (f1 / binHz).toInt())
            var m = 0f
            for (k in i0 until min(i1, FFT_SIZE / 2)) {
                val mag = sqrt(re[k] * re[k] + im[k] * im[k])
                if (mag > m) m = mag
            }
            // To decibels relative to a full-scale sine through the Hann window, then to 0..1.
            val db = 20 * log10((m / (FFT_SIZE / 4f)).coerceAtLeast(1e-6f))
            // Gentle lift for higher bands (music has less energy there).
            val tilt = 3f * b / BANDS
            val level = ((db + tilt + 62f) / 56f).coerceIn(0f, 1f)
            // Fast rise, slower fall.
            val cur = bands[b]
            bands[b] = if (level > cur) cur + (level - cur) * min(1f, dt * 28f) else cur - (cur - level) * min(1f, dt * 7f)
            peaks[b] = if (bands[b] > peaks[b]) bands[b] else max(0f, peaks[b] - dt * 0.45f)
            if (f1 < 160) bassAcc = max(bassAcc, bands[b])
        }
        bass += (bassAcc - bass) * min(1f, dt * (if (bassAcc > bass) 20f else 5f))
        beat = beats.next(max(max(bands[1], bands[2]), max(bands[3], bands[4])), dt)
        if (wantChroma && ++chromaFrame % 4 == 0) updateChroma(rate, dt)

        // Loudness history: one step every ~70 ms (about 5 seconds across the screen).
        if (frameNanos - lastHistoryNanos > 70_000_000L) {
            lastHistoryNanos = frameNanos
            var sum = 0f
            val n = min(FFT_SIZE, rate / 14)
            for (i in FFT_SIZE - n until FFT_SIZE) sum += samples[i] * samples[i]
            val rms = sqrt(sum / n)
            val db = 20 * log10(rms.coerceAtLeast(1e-5f))
            val v = ((db + 45f) / 42f).coerceIn(0.03f, 1f)
            System.arraycopy(history, 1, history, 0, HISTORY - 1)
            history[HISTORY - 1] = v
        }
        return true
    }

    val quiet: Boolean get() = bass <= 0f && bands.all { it <= 0f } && peaks.all { it <= 0f } && chroma.all { it <= 0f }

    private fun decay(dt: Float) {
        for (b in 0 until BANDS) { bands[b] = max(0f, bands[b] - dt * 1.5f); peaks[b] = max(0f, peaks[b] - dt * 0.8f) }
        bass = max(0f, bass - dt * 2f)
        beat = max(0f, beat - dt * 3f)
        for (i in 0 until 12) chroma[i] = max(0f, chroma[i] - dt * 0.8f)
    }

    /** In-place iterative radix-2 FFT. */
    private fun fft(x: FloatArray, y: FloatArray) {
        val n = x.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { val tx = x[i]; x[i] = x[j]; x[j] = tx; val ty = y[i]; y[i] = y[j]; y[j] = ty }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang).toFloat(); val wi = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var cr = 1f; var ci = 0f
                for (k in 0 until len / 2) {
                    val ar = x[i + k]; val ai = y[i + k]
                    val br = x[i + k + len / 2] * cr - y[i + k + len / 2] * ci
                    val bi = x[i + k + len / 2] * ci + y[i + k + len / 2] * cr
                    x[i + k] = ar + br; y[i + k] = ai + bi
                    x[i + k + len / 2] = ar - br; y[i + k + len / 2] = ai - bi
                    val ncr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = ncr
                }
                i += len
            }
            len = len shl 1
        }
    }
}

/**
 * Runs [engine] every frame while [active]; returns a frame counter that only the drawing reads,
 * so the screen around the visualizer isn't rebuilt 60 times a second.
 */
@Composable
private fun rememberFrames(engine: VisualizerEngine, active: Boolean): androidx.compose.runtime.State<Long> {
    val frame = remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    LaunchedEffect(engine, active) {
        while (true) {
            // When paused, the picture settles smoothly instead of freezing.
            withFrameNanos { t -> engine.update(t, live = active); frame.longValue = t }
            if (!active && engine.quiet) break
        }
    }
    return frame
}

/** Bars, mirrored waveform or smooth wave, drawn in a strip (e.g. under the album art). */
@Composable
fun VisualizerStrip(
    style: VisualizerStyle,
    engine: VisualizerEngine,
    active: Boolean,
    primary: Color,
    secondary: Color,
    modifier: Modifier,
) {
    val frame = rememberFrames(engine, active)
    Canvas(modifier) {
        frame.value // read here so only the drawing repeats every frame
        when (style) {
            VisualizerStyle.BARS -> drawBars(engine, primary, secondary)
            VisualizerStyle.MIRROR -> drawMirror(engine, primary, secondary)
            VisualizerStyle.WAVE -> drawWave(engine, primary, secondary)
            else -> {}
        }
    }
}

private fun DrawScope.drawBars(e: VisualizerEngine, c1: Color, c2: Color) {
    val n = 32
    val gap = size.width / n * 0.28f
    val w = size.width / n - gap
    val brush = Brush.verticalGradient(listOf(c2, c1), startY = 0f, endY = size.height)
    for (i in 0 until n) {
        // Combine neighbouring bands so 48 → 32 bars.
        val b = i * VisualizerEngine.BANDS / n
        val v = max(e.bands[b], e.bands[min(b + 1, VisualizerEngine.BANDS - 1)] * 0.9f)
        val h = max(size.height * 0.04f, v * size.height)
        val x = i * (w + gap) + gap / 2
        drawRoundRect(brush, Offset(x, size.height - h), Size(w, h), CornerRadius(w / 2, w / 2))
        val p = e.peaks[b]
        if (p > 0.05f) drawRoundRect(c2.copy(alpha = 0.8f), Offset(x, size.height - p * size.height - 4f), Size(w, 3f), CornerRadius(1.5f, 1.5f))
    }
}

private fun DrawScope.drawMirror(e: VisualizerEngine, c1: Color, c2: Color) {
    val n = VisualizerEngine.HISTORY
    val step = size.width / n
    val w = step * 0.6f
    val mid = size.height / 2
    for (i in 0 until n) {
        val v = e.history[i]
        val h = max(2f, v * size.height * 0.48f)
        // Newer sound brighter, older fading out to the left.
        val alpha = 0.25f + 0.75f * (i.toFloat() / n)
        val color = if (i > n - 4) c2 else c1
        drawLine(color.copy(alpha = alpha), Offset(i * step + step / 2, mid - h), Offset(i * step + step / 2, mid + h), strokeWidth = w, cap = StrokeCap.Round)
    }
}

private fun DrawScope.drawWave(e: VisualizerEngine, c1: Color, c2: Color) {
    fun layer(values: (Int) -> Float, color: Color, scale: Float) {
        val n = VisualizerEngine.BANDS
        val path = Path()
        val pts = (0 until n).map { i -> Offset(size.width * i / (n - 1), size.height - values(i) * size.height * scale) }
        path.moveTo(0f, size.height)
        path.lineTo(pts[0].x, pts[0].y)
        for (i in 1 until n) {
            val p0 = pts[i - 1]; val p1 = pts[i]
            val cx = (p0.x + p1.x) / 2
            path.cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
        }
        path.lineTo(size.width, size.height)
        path.close()
        drawPath(path, Brush.verticalGradient(listOf(color.copy(alpha = 0.85f), color.copy(alpha = 0.1f))))
    }
    layer({ e.peaks[it] * 0.85f }, c2.copy(alpha = 0.55f), 0.95f)
    layer({ e.bands[it] }, c1, 0.9f)
}

/**
 * Ring style: the artwork as a circle with bars radiating around it and a soft glow that
 * pulses with the bass. [content] is the artwork.
 */
@Composable
fun VisualizerRing(
    engine: VisualizerEngine,
    active: Boolean,
    primary: Color,
    secondary: Color,
    size: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val frame = rememberFrames(engine, active)
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            frame.value
            val center = Offset(this.size.width / 2, this.size.height / 2)
            val inner = this.size.minDimension * 0.36f
            val maxLen = this.size.minDimension * 0.13f
            // Glow
            val g = engine.bass
            drawCircle(
                Brush.radialGradient(listOf(primary.copy(alpha = 0.18f + 0.35f * g), Color.Transparent), center, inner * (1.25f + 0.25f * g)),
                radius = inner * (1.25f + 0.25f * g), center = center,
            )
            // Bars: mirror the spectrum so low notes sit at the top and bottom.
            val n = 72
            for (i in 0 until n) {
                val t = i.toFloat() / n
                val bandPos = if (t < 0.5f) t * 2 else (1 - t) * 2
                val b = (bandPos * (VisualizerEngine.BANDS - 1)).toInt()
                val v = engine.bands[b]
                val a = (t * 2 * PI - PI / 2).toFloat()
                val start = inner + 6f
                val len = 4f + v * maxLen
                val dir = Offset(cos(a), sin(a))
                drawLine(
                    (if (v > 0.6f) secondary else primary).copy(alpha = 0.55f + 0.45f * v),
                    center + dir * start, center + dir * (start + len),
                    strokeWidth = (this.size.minDimension / 110f).coerceAtLeast(3f), cap = StrokeCap.Round,
                )
            }
        }
        content()
    }
}


/**
 * Music wheel: the artwork in a circle with the 12 notes around it (in circle-of-fifths order, so
 * notes that sound well together sit side by side), each glowing with how much it sounds now, and
 * a ring that pulses on the beat. [keyTonic] (0 = C) marks the song's key when known.
 */
@Composable
fun MusicWheel(
    engine: VisualizerEngine,
    active: Boolean,
    primary: Color,
    secondary: Color,
    size: Dp,
    keyTonic: Int?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    androidx.compose.runtime.DisposableEffect(engine) { engine.wantChroma = true; onDispose { engine.wantChroma = false } }
    val frame = rememberFrames(engine, active)
    val textMeasurer = androidx.compose.ui.text.rememberTextMeasurer(cacheSize = 16)
    val labelColor = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
    // The 12 note names are laid out once, not on every frame.
    val labels = androidx.compose.runtime.remember(labelColor, textMeasurer) {
        com.israeliradio.app.analysis.MusicKey.NOTE_NAMES.map { name ->
            textMeasurer.measure(name, androidx.compose.ui.text.TextStyle(fontSize = androidx.compose.ui.unit.TextUnit(10f, androidx.compose.ui.unit.TextUnitType.Sp), color = labelColor))
        }
    }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            frame.value
            val c = Offset(this.size.width / 2, this.size.height / 2)
            val r0 = this.size.minDimension * 0.355f
            // The box is clipped to a circle (radius 0.5): bars end at 0.41 so the names fit inside it.
            val r1 = this.size.minDimension * 0.41f
            // Beat pulse.
            val b = engine.beat
            drawCircle(Brush.radialGradient(listOf(primary.copy(alpha = 0.10f + 0.30f * b), Color.Transparent), c, r0 * (1.15f + 0.2f * b)), radius = r0 * (1.15f + 0.2f * b), center = c)
            val fifths = intArrayOf(0, 7, 2, 9, 4, 11, 6, 1, 8, 3, 10, 5)
            val seg = 360f / 12
            for (slot in 0 until 12) {
                val pc = fifths[slot]
                val v = engine.chroma[pc]
                val hue = slot * 30f
                val col = Color.hsv(hue, 0.55f + 0.35f * v, 0.55f + 0.45f * v)
                val start = -90f + slot * seg - seg / 2 + 1.5f
                val inner = r0 + 4f
                val outer = inner + (r1 - inner) * (0.25f + 0.75f * v)
                val stroke = outer - inner
                drawArc(
                    col.copy(alpha = 0.35f + 0.65f * v), start, seg - 3f, false,
                    topLeft = Offset(c.x - (inner + stroke / 2), c.y - (inner + stroke / 2)),
                    size = Size((inner + stroke / 2) * 2, (inner + stroke / 2) * 2),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke, cap = StrokeCap.Butt),
                )
                if (keyTonic == pc) {
                    drawArc(secondary, start, seg - 3f, false, topLeft = Offset(c.x - r1 - 6f, c.y - r1 - 6f), size = Size((r1 + 6f) * 2, (r1 + 6f) * 2),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 4f, cap = StrokeCap.Round))
                }
                // Note names just outside the bars, inside the circle.
                val a = Math.toRadians((-90.0 + slot * seg)).toFloat()
                val layout = labels[pc]
                val lr = (r1 + 10f + layout.size.height / 2f).coerceAtMost(this.size.minDimension * 0.5f - layout.size.height * 0.6f)
                drawText(layout, topLeft = Offset(c.x + cos(a) * lr - layout.size.width / 2, c.y + sin(a) * lr - layout.size.height / 2))
            }
        }
        content()
    }
}
