package com.israeliradio.app.check

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.window.application
import com.israeliradio.app.Diag
import com.israeliradio.app.RadioApp
import com.israeliradio.app.TestTv
import com.israeliradio.app.container
import com.israeliradio.app.ui.PlayerViewModel
import com.israeliradio.app.win.OnAirWindow
import com.israeliradio.app.win.Place
import com.israeliradio.app.win.Speaker
import com.israeliradio.app.win.WindowActs
import com.israeliradio.app.win.startApp
import java.awt.Robot
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/** Tries the real app out on a real desktop: its own window, a made-up web server, a speaker that listens instead of sounding. */
class ListeningSpeaker : Speaker {
    @Volatile var samples = 0L; @Volatile var loud = 0.0; @Volatile var gaps = 0; @Volatile var jumps = 0; private var rate = 44_100; private var ch = 2; private var due = 0L; private var last = 0; @Volatile var held = false
    override fun open(rate: Int, channels: Int) { this.rate = rate; ch = channels }
    override fun play(x: ByteArray, n: Int) {
        val now = System.nanoTime(); if (due == 0L || due < now) { if (due != 0L && now - due > 20_000_000L) gaps++; due = now }
        var sum = 0.0; var i = 0; while (i + 1 < n) { val v = (x[i].toInt() and 255) or (x[i + 1].toInt() shl 8); if (i % (ch * 2) == 0) { if (kotlin.math.abs(v - last) > 24_000) jumps++; last = v }; sum += v.toDouble() * v; i += 2 }
        loud = Math.sqrt(sum / (n / 2).coerceAtLeast(1)); samples += n / 2 / ch; due += n * 1_000_000_000L / (rate * ch * 2); val wait = (due - now) / 1_000_000 - 160; if (wait > 0) Thread.sleep(wait)
    }
    override val behind: Long get() = 160; override fun hold() { held = true; due = 0 }; override fun go() { held = false; due = 0 }; override fun drop() { due = 0 }; override fun finish() {}; override fun close() {}
}

@OptIn(ExperimentalComposeUiApi::class, androidx.compose.runtime.tooling.ComposeToolingApi::class)
class Tester(private val app: RadioApp, private val w: ComposeWindow, private val acts: () -> WindowActs, val vm: PlayerViewModel, private val out: File) {
    private val notes = File(out, "report.txt"); var bad = 0; private var n = 0
    fun say(t: String) { println(t); notes.appendText("$t\n") }
    fun check(what: String, ok: Boolean, more: String = "") { if (!ok) bad++; say((if (ok) "ok       " else "PROBLEM  ") + what + if (more.isEmpty()) "" else "  ($more)") }
    fun <T> ui(f: () -> T): T { var r: Result<T>? = null; SwingUtilities.invokeAndWait { r = runCatching(f) }; return r!!.getOrThrow() }
    fun until(s: Double, f: () -> Boolean): Boolean { val t = System.nanoTime(); while (System.nanoTime() - t < s * 1e9) { if (runCatching { ui(f) }.getOrDefault(false)) return true; Thread.sleep(100) }; return false }
    fun shot(name: String, window: java.awt.Window = w) { Thread.sleep(500); runCatching { val b = window.bounds; val i = Robot().createScreenCapture(b); ImageIO.write(i, "png", File(out, "%02d-%s.png".format(++n, name))) }.onFailure { say("no picture of $name: $it") } }
    private fun nodes(): List<SemanticsNode> { val l = ArrayList<SemanticsNode>(); fun walk(x: SemanticsNode) { l += x; x.children.forEach(::walk) }; w.semanticsOwners.forEach { walk(it.rootSemanticsNode) }; return l }
    private fun words(x: SemanticsNode): List<String> = x.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + x.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + if (x.config.contains(SemanticsActions.OnClick)) x.children.filter { !it.config.contains(SemanticsActions.OnClick) }.flatMap(::words) else emptyList()
    fun sees(t: String) = nodes().any { x -> words(x).any { it.contains(t, true) } }
    fun press(t: String, exact: Boolean = false): Boolean { val ok = until(6.0) { nodes().any { x -> x.config.contains(SemanticsActions.OnClick) && words(x).any { if (exact) it == t else it.contains(t, true) } } }; if (ok) ui { nodes().last { x -> x.config.contains(SemanticsActions.OnClick) && words(x).any { if (exact) it == t else it.contains(t, true) } }.config[SemanticsActions.OnClick].action?.invoke() } else say("PROBLEM  no button \"$t\" (there are: ${ui { nodes().filter { it.config.contains(SemanticsActions.OnClick) }.flatMap(::words).distinct().take(60).joinToString(" | ") }})").also { bad++ }; Thread.sleep(350); return ok }
    fun go(p: Place) { ui { acts().go(p) }; Thread.sleep(700) }
    val window: java.awt.Window get() = w
    private val robot = Robot()
    /** A real click on the title bar: then the keys come to the window. */
    fun focus() { val b = w.bounds; ui { w.toFront() }; robot.mouseMove(b.x + b.width / 2, b.y + 14); robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK); Thread.sleep(150); if (!ui { w.isFocused }) say("(the window has no keys)") }
    fun esc() { robot.keyPress(java.awt.event.KeyEvent.VK_ESCAPE); robot.keyRelease(java.awt.event.KeyEvent.VK_ESCAPE); Thread.sleep(250) }
    fun type(t: String) { for (c in t) { val k = java.awt.event.KeyEvent.getExtendedKeyCodeForChar(c.code); robot.keyPress(k); robot.keyRelease(k); Thread.sleep(40) } }
    /** The button at the side of the mouse, over the middle of the window. */
    fun sideButton() { val b = w.bounds; robot.mouseMove(b.x + b.width / 2, b.y + b.height / 2); val m = java.awt.event.InputEvent.getMaskForButton(4); robot.mousePress(m); robot.mouseRelease(m); Thread.sleep(500) }
    fun at(): Place = ui { acts().place.value }
    fun save(f: File, name: String) { if (f.exists()) f.copyTo(File(out, "%02d-%s".format(++n, name)), overwrite = true) }
    fun full(on: Boolean) { ui { acts().setFull(on) }; Thread.sleep(1_200) }
    fun mini() { ui { acts().mini() }; Thread.sleep(1_500) }
    fun other(): java.awt.Window? = java.awt.Window.getWindows().firstOrNull { it !== w && it.isVisible && it is ComposeWindow }
}

@OptIn(ExperimentalComposeUiApi::class, androidx.compose.runtime.tooling.ComposeToolingApi::class)
fun main(args: Array<String>) {
    val out = File(args[0]).apply { mkdirs() }; val only = args.getOrNull(1)?.split(',')?.filter { it.isNotBlank() }?.toSet().orEmpty(); val speaker = ListeningSpeaker(); Diag.echo = { println(it) }
    Thread.setDefaultUncaughtExceptionHandler { t, e -> File(out, "report.txt").appendText("PROBLEM  crash on ${t.name}: ${e.stackTraceToString().take(3_000)}\n") }
    val sound = Media.radio(); val site = TestTv(sound); val app = startApp(speaker); var now: WindowActs? = null; var begun = false
    application { OnAirWindow(app, onClose = { exitApplication() }, onReady = { w, a, vm -> now = a; if (!begun) { begun = true; thread(name = "tester") { val t = Tester(app, w as ComposeWindow, { now!! }, vm, out); runCatching { Script(t, app, site, speaker, only).run() }.onFailure { t.say("PROBLEM  the test stopped: ${it.stackTraceToString().take(2_000)}"); t.bad++ }; t.say("${t.bad} problems"); File(out, "log.txt").writeText(Diag.stored()); exitProcess(0) } } }) }
}
