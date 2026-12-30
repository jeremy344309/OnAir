package com.israeliradio.app.web

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.WebView
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** When the player is shown, offered, or given up. A page that can't tell whether its video moves is left alone once it is on the screen. */
object PlaybackGate {
    enum class Action { WAIT, OFFER, OPEN, TIMEOUT }

    fun decide(waited: Long, playing: Boolean, paused: Boolean, shown: Boolean, frame: Boolean, asking: Boolean, requests: Int): Action = when {
        shown || paused || asking -> Action.WAIT
        playing -> if (waited > 18_000) Action.TIMEOUT else Action.WAIT
        frame -> if (requests == 0) Action.OPEN else Action.OFFER
        else -> if (waited > 32_000) Action.TIMEOUT else Action.WAIT
    }
}

/**
 * Where the picture is: a window of 16:9 in the middle, in pixels. The page itself is higher than the
 * window: a phone held upright keeps its whole height, and on its side the page gets room above and
 * below, so what a site pins to its edges stays outside the picture.
 */
class PictureGeometry(w: Int, h: Int, clearance: Int, clean: Boolean) {
    val width = if (clean) min(w, (h * 16 + 4) / 9) else w
    val left = (w - width) / 2
    private val rows = if (clean) min(h, (width * 9 + 15) / 16 + 2) else h
    val top = (h - rows) / 2
    val height = h - 2 * top
    private val margin = if (clean) max(top, min(clearance, (width + 1) / 2)) else 0
    val pageHeight = height + 2 * margin
    val pageTop = top - margin
    fun includes(x: Float, y: Float) = x >= left && x < left + width && y >= top && y < top + height
}

/** Holds the one web page of the player, also while the phone is turned. */
@SuppressLint("ViewConstructor")
class PictureWindow(context: Context, private val web: WebView) : ViewGroup(context) {
    private var clean = true
    private var g: PictureGeometry? = null
    init { setBackgroundColor(android.graphics.Color.BLACK); addView(web, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }

    fun setClean(on: Boolean) { if (clean != on) { clean = on; requestLayout(); invalidate() } }

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws); val h = MeasureSpec.getSize(hs); setMeasuredDimension(w, h)
        val p = PictureGeometry(w, h, (240 * resources.displayMetrics.density).roundToInt(), clean); g = p
        web.measure(MeasureSpec.makeMeasureSpec(p.width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(p.pageHeight, MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) { g?.let { web.layout(it.left, it.pageTop, it.left + it.width, it.pageTop + it.pageHeight) } }

    override fun dispatchDraw(c: Canvas) {
        val p = g ?: return; val save = c.save()
        c.clipRect(p.left, p.top, p.left + p.width, p.top + p.height); super.dispatchDraw(c); c.restoreToCount(save)
    }

    /** A finger on the black edges doesn't press something of the page that isn't seen. */
    override fun dispatchTouchEvent(e: MotionEvent): Boolean = if (e.actionMasked == MotionEvent.ACTION_DOWN && g?.includes(e.x, e.y) != true) false else super.dispatchTouchEvent(e)
}
