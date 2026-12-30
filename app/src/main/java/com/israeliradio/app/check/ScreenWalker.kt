package com.israeliradio.app.check

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Goes through the app's own screens the way a screen reader does: it finds things by their words and
 * presses them. It only ever looks for the words it is given, so nothing else can be pressed, and it
 * can't reach Android's own windows. Main thread only.
 */
class ScreenWalker(private val activity: () -> Activity?) {
    /** A key of its own is on its way (not one of the real remote). */
    @Volatile var pressing = false; private set
    /** It goes back by itself right now (your own Back ends the test). */
    @Volatile var goingBack = false; private set
    /** Something may have been opened: whoever answers your Back has to be asked before it. */
    var opened: () -> Unit = {}
    /** A sheet or a dialog is over the app. */
    val covered: Boolean get() = over().isNotEmpty()
    /** Sheets have windows of their own: fingers go through them, to the bar with "Stop". */
    fun still() { val wm = activity()?.windowManager ?: return; for (v in over()) runCatching { val lp = v.layoutParams as android.view.WindowManager.LayoutParams; if (lp.flags and android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE == 0) { lp.flags = lp.flags or android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE; wm.updateViewLayout(v, lp) } } }

    private fun windows(): List<View> {
        val main = activity()?.window?.decorView ?: return emptyList()
        if (Build.VERSION.SDK_INT < 29) return listOf(main)
        return runCatching { android.view.inspector.WindowInspector.getGlobalWindowViews().filter { it.isShown && it.width > 0 } }.getOrDefault(emptyList()).let { l -> if (main in l) l else listOf(main) + l }
    }
    /** Windows over the app's own (a sheet, a dialog), the top one last. */
    private fun over(): List<View> { val main = activity()?.window?.decorView; return windows().filter { it !== main && compose(it).isNotEmpty() } }
    private fun compose(v: View): List<RootForTest> = if (v is RootForTest) listOf(v) else if (v is ViewGroup) (0 until v.childCount).flatMap { compose(v.getChildAt(it)) } else emptyList()
    private fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::all)
    private fun top(): List<RootForTest> = (over().lastOrNull() ?: activity()?.window?.decorView)?.let(::compose).orEmpty()
    private fun nodes(merged: Boolean = true): List<SemanticsNode> = top().flatMap { r -> runCatching { all(if (merged) r.semanticsOwner.rootSemanticsNode else r.semanticsOwner.unmergedRootSemanticsNode) }.getOrDefault(emptyList()) }

    private fun words(n: SemanticsNode): List<String> = n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    private fun seen(n: SemanticsNode) = n.boundsInRoot.let { it.width > 0 && it.height > 0 }
    private fun off(n: SemanticsNode) = SemanticsProperties.Disabled in n.config

    fun find(word: String): SemanticsNode? = nodes().filter { seen(it) && word in words(it) }.let { l -> l.lastOrNull { SemanticsActions.OnClick in it.config && !off(it) } ?: l.lastOrNull() }
    private fun inMenu(word: String): SemanticsNode? = nodes().filter { seen(it) && SemanticsActions.OnClick in it.config && !off(it) && words(it).filter { w -> w.isNotBlank() }.distinct() == listOf(word) }.let { l -> if (tv()) l.firstOrNull() else l.lastOrNull() }
    private fun tv() = activity()?.packageManager?.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK) == true
    fun shows(word: String): Boolean = nodes().any { n -> seen(n) && words(n).any { word in it } }

    suspend fun wait(ms: Long, ok: () -> Boolean): Boolean { val end = android.os.SystemClock.uptimeMillis() + ms; while (true) { still(); if (runCatching(ok).getOrDefault(false)) return true; if (android.os.SystemClock.uptimeMillis() >= end) return false; delay(60) } }

    /** Presses what has these words; scrolls down for it when it isn't there. False: it can't be found. */
    suspend fun press(word: String, wait: Long = 2_500, /** one of the menu: nothing else is written on it, and on a TV it comes first */ menu: Boolean = false, /** the first one: further down the same word can lead out of the app (a song's lyrics on a website) */ first: Boolean = false): Boolean {
        fun hit(): Boolean { val n = (if (menu) inMenu(word) else if (first) nodes().firstOrNull { seen(it) && word in words(it) && SemanticsActions.OnClick in it.config && !off(it) } else null) ?: find(word) ?: return false; return click(n).also { opened() } }
        if (wait(wait) { find(word) != null } && hit()) return true
        repeat(10) { if (!scroll()) return false; delay(220); if (hit()) return true }
        return false
    }
    /** Presses what does this when pressed (its action has these words). */
    suspend fun pressFor(action: String, wait: Long = 2_500): Boolean {
        fun it() = nodes().lastOrNull { n -> seen(n) && n.config.getOrNull(SemanticsActions.OnClick)?.label == action }
        return wait(wait) { it() != null } && it()?.let(::click) == true
    }
    private fun click(n: SemanticsNode): Boolean { var x: SemanticsNode? = n; while (x != null) { val a = x.config.getOrNull(SemanticsActions.OnClick)?.action; if (a != null && !off(x)) return a(); x = x.parent }; return false }
    private fun scroll(): Boolean {
        val n = nodes().filter { seen(it) && it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.let { r -> r.value() < r.maxValue() } == true }.maxByOrNull { it.boundsInRoot.height } ?: return false
        return n.config.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, n.boundsInRoot.height * .7f) == true
    }

    /** Back, for whatever is on top. */
    suspend fun back() {
        val up = over().lastOrNull()
        if (up == null) { goingBack = true; try { (activity() as? ComponentActivity)?.onBackPressedDispatcher?.onBackPressed() } finally { goingBack = false } }
        // (Since Android 16 a Back key no longer reaches a window: it is asked itself.)
        else if (up.answersBack()?.let { it.onBackPressed(); true } != true) { val t = android.os.SystemClock.uptimeMillis(); for (a in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) up.dispatchKeyEvent(KeyEvent(t, t, a, KeyEvent.KEYCODE_BACK, 0)) }
        delay(450)
    }
    private fun View.answersBack() = findViewTreeOnBackPressedDispatcherOwner()?.takeIf { it !== activity() }?.onBackPressedDispatcher?.takeIf { it.hasEnabledCallbacks() }
    /** A key of the remote, the way it reaches the app on a TV. */
    suspend fun key(code: Int) {
        val a = activity() ?: return; val t = android.os.SystemClock.uptimeMillis(); val up = over().lastOrNull(); pressing = true
        try { for (x in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) KeyEvent(t, t, x, code, 0).let { e -> if (up == null) a.dispatchKeyEvent(e) else up.dispatchKeyEvent(e) } } finally { pressing = false }
        delay(140)
    }
    /** The words of what the remote is on; null: it is nowhere. */
    fun focused(): String? = nodes().lastOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true && seen(it) }?.let { n -> all(n).flatMap(::words).firstOrNull { it.isNotBlank() } ?: "" }

    /** Waits until the screen stops changing; how long that took. */
    suspend fun settle(most: Long = 4_000): Long {
        val from = android.os.SystemClock.uptimeMillis(); var last = -1; var since = from
        while (android.os.SystemClock.uptimeMillis() - from < most) {
            val n = nodes().sumOf { words(it).hashCode() * 31 + it.id }; val t = android.os.SystemClock.uptimeMillis()
            if (n != last) { last = n; since = t; opened() } else if (t - since > 350) return since - from
            delay(60)
        }
        return most
    }

    fun facts(density: Float, private: PrivateWords): PageFacts {
        val merged = nodes().filter(::seen); val press = merged.filter { SemanticsActions.OnClick in it.config && !off(it) }
        val cut = nodes(false).filter(::seen).mapNotNull { n ->
            val out = ArrayList<TextLayoutResult>(1); n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
            out.firstOrNull()?.takeIf { l -> l.lineCount > 0 && l.isLineEllipsized(l.lineCount - 1) }?.layoutInput?.text?.text?.takeUnless(private::has)
        }
        return PageFacts(
            merged.sumOf { n -> words(n).count { it.isNotBlank() } }, press.size, press.count { n -> all(n).flatMap(::words).none { it.isNotBlank() } && SemanticsProperties.StateDescription !in n.config && SemanticsProperties.ToggleableState !in n.config },
            press.count { n -> n.touchBoundsInRoot.let { it.width < 47.5f * density || it.height < 47.5f * density } }, cut.distinct(),
        )
    }

    // ---------------------------------------------------------------- pictures

    /** The screen as it is, half as wide, with private words covered. Null when Android gives none. */
    suspend fun picture(private: PrivateWords): Bitmap? {
        val a = activity() ?: return null; val main = a.window.decorView; if (main.width <= 0 || main.height <= 0) return null
        val whole = Bitmap.createBitmap(main.width, main.height, Bitmap.Config.ARGB_8888)
        val got = withTimeoutOrNull(3_000) { suspendCancellableCoroutine { k -> runCatching { PixelCopy.request(a.window, whole, { r -> if (k.isActive) k.resume(r == PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper())) }.onFailure { if (k.isActive) k.resume(false) } } } == true
        if (!got) return null
        val c = Canvas(whole); val black = Paint().apply { color = android.graphics.Color.rgb(40, 40, 40) }; val at = IntArray(2); main.getLocationOnScreen(at); val x0 = at[0]; val y0 = at[1]
        for (v in over()) {
            v.getLocationOnScreen(at); val dx = (at[0] - x0).toFloat(); val dy = (at[1] - y0).toFloat()
            c.drawColor(android.graphics.Color.argb(110, 0, 0, 0))
            val b = above(v) ?: return null // (Without the sheet the picture would show something else.)
            c.drawBitmap(b, dx, dy, null)
        }
        for (v in listOf(main) + over()) {
            v.getLocationOnScreen(at); val dx = at[0] - x0; val dy = at[1] - y0
            for (r in compose(v)) for (n in runCatching { all(r.semanticsOwner.unmergedRootSemanticsNode) }.getOrDefault(emptyList())) if (SemanticsActions.SetText in n.config || words(n).any(private::has)) n.boundsInWindow.let { b -> c.drawRect(b.left + dx, b.top + dy, b.right + dx, b.bottom + dy, black) }
        }
        val w = minOf(whole.width, if (whole.width > whole.height) 1280 else 640)
        return if (w == whole.width) whole else Bitmap.createScaledBitmap(whole, w, whole.height * w / whole.width, true)
    }

    /** A window over the app's own. */
    private suspend fun above(v: View): Bitmap? {
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        if (Build.VERSION.SDK_INT >= 34) {
            val r = withTimeoutOrNull(3_000) { suspendCancellableCoroutine<Bitmap?> { k -> runCatching { PixelCopy.request(PixelCopy.Request.Builder.ofWindow(v).setDestinationBitmap(b).build(), { it.run() }) { r -> if (k.isActive) k.resume(if (r.status == PixelCopy.SUCCESS) r.bitmap else null) } }.onFailure { if (k.isActive) k.resume(null) } } }
            if (r != null) return r
        }
        // (Pictures from the internet are kept in the graphics chip and can't be drawn this way: then there is no picture.)
        return runCatching { v.draw(Canvas(b)); b }.getOrNull()
    }
}
