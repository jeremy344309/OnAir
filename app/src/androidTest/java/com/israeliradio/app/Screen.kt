package com.israeliradio.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File

/** What the 2.1 tests share: finding and tapping things, pictures, and a list of problems. */
class Screen(private val ctx: Context, private val tag: String) {
    /** How many tests have run in this process so far, this one included. */
    companion object { var made = 0 }
    init { made++ }
    val ins = InstrumentationRegistry.getInstrumentation()
    val dev: UiDevice = UiDevice.getInstance(ins)
    private val out = File((if (android.os.Build.VERSION.SDK_INT <= 30) ctx.filesDir else ctx.getExternalFilesDir(null)), "check").apply { mkdirs() }
    private val report = StringBuilder()
    val problems = ArrayList<String>()
    val w get() = dev.displayWidth
    val h get() = dev.displayHeight

    fun log(s: String) { android.util.Log.i("CheckLog", s.take(300)); report.append(s).append('\n'); File(out, "report_$tag.txt").writeText(report.toString()) }
    fun problem(s: String) { problems += s; log("PROBLEM: $s"); shot("P${problems.size}") }
    fun must(ok: Boolean, s: String): Boolean { if (ok) log("ok: $s") else problem(s); return ok }
    fun shot(name: String) { android.util.Log.i("CheckLog", "picture $name"); runCatching { ins.uiAutomation.takeScreenshot()?.let { b -> File(out, "${tag}_$name.png").outputStream().use { o -> b.compress(Bitmap.CompressFormat.PNG, 90, o) } } } }
    fun sh(cmd: String): String = dev.executeShellCommand(cmd)
    private fun one(s: BySelector, ms: Long): UiObject2? = dev.wait(Until.findObject(s), ms)
    /** The screen as it is now, not as it was read before. (Older versions forget what they read when their settings are set again.) */
    fun fresh() { runCatching { if (android.os.Build.VERSION.SDK_INT >= 34) ins.uiAutomation.clearCache() else ins.uiAutomation.let { it.serviceInfo = it.serviceInfo } } }
    fun find(text: String, ms: Long = 4_000): UiObject2? { fresh(); return one(By.text(text), ms) ?: one(By.desc(text), 500) ?: one(By.textContains(text), 500) ?: one(By.descContains(text), 500) }
    fun gone(text: String): Boolean { fresh(); return one(By.text(text), 300) == null }
    fun tap(text: String, ms: Long = 4_000): Boolean {
        repeat(2) { val o = find(text, ms); if (o != null && runCatching { o.click() }.isSuccess) { dev.waitForIdle(1_500); return true } }
        problem("\"$text\" not on screen"); return false
    }
    /** Writes into the one text field on the screen (it may still be on its way there). */
    fun type(text: String): Boolean {
        repeat(4) { fresh(); val o = one(By.clazz("android.widget.EditText"), 3_000); if (o != null && runCatching { o.text = text; Thread.sleep(400); fresh(); one(By.clazz("android.widget.EditText"), 1_000)?.text == text }.getOrDefault(false)) { dev.waitForIdle(1_000); return true } }
        problem("couldn't type \"$text\""); return false
    }
    fun hold(text: String): Boolean { val o = find(text) ?: run { problem("\"$text\" not on screen"); return false }; val b = o.visibleBounds; dev.swipe(b.centerX(), b.centerY(), b.centerX(), b.centerY(), 160); Thread.sleep(800); return true }
    fun seen(text: String, ms: Long = 5_000) = must(find(text, ms) != null, "shows \"$text\"")
    fun up(px: Float = .45f) { dev.swipe(w / 2, (h * .75f).toInt(), w / 2, (h * (.75f - px)).toInt(), 25); Thread.sleep(700) }
    fun reach(text: String, tries: Int = 9): Boolean {
        repeat(tries) { val o = find(text, 700); if (o != null && runCatching { o.visibleBounds }.getOrDefault(Rect()).let { it.height() > 0 && it.centerY() < h * .84f }) return true; up(.3f) }
        problem("\"$text\" not reached by scrolling"); return false
    }
    fun back() { dev.pressBack(); Thread.sleep(1_000) }
    fun front() { ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)); Thread.sleep(1_500) }
    /** Opens the full player from the small bar (left of its button; right of it in Hebrew). */
    fun openPlayer(he: Boolean = false) {
        fresh(); val b = (one(By.desc(if (he) "השהיה" else "Pause"), 3_000) ?: one(By.desc(if (he) "ניגון" else "Play"), 1_000))?.visibleBounds ?: run { problem("no small player bar"); return }
        dev.click(if (he) (b.right + w) / 2 else b.left / 2, b.centerY()); Thread.sleep(2_000)
    }
    /** (Test builds are older than any release: the "newer version" message would cover things.) */
    fun noUpdates(ctx: Context) { val now = System.currentTimeMillis(); ctx.getSharedPreferences("updates", Context.MODE_PRIVATE).edit().putLong("checked", now).commit() }
    fun key(code: Int, times: Int = 1) { repeat(times) { dev.pressKeyCode(code); Thread.sleep(220) } }
    /** What the remote is on: its own words, or the words inside it. */
    /** (A web page always calls itself focused, also a small one in the corner.) */
    private fun focus(): UiObject2? = dev.findObjects(By.pkg(ctx.packageName).focused(true)).lastOrNull { o -> runCatching { o.className != "android.webkit.WebView" }.getOrDefault(false) }
    fun focused(): String { fresh(); Thread.sleep(150); return focus()?.let { o -> runCatching { (listOfNotNull(o.text, o.contentDescription) + inside(o)).distinct().joinToString(" / ") }.getOrDefault("") } ?: "" }
    /** Whether the remote is in the page, not in the menu at the side (a TV box in English: the menu is on the left). */
    fun inPage(): Boolean { fresh(); return focus()?.let { runCatching { it.visibleBounds.left > w * .12f }.getOrDefault(false) } == true }
    private fun inside(o: UiObject2): List<String> = o.children.flatMap { c -> listOfNotNull(c.text, c.contentDescription) + inside(c) }
    suspend fun step(name: String, f: suspend () -> Unit) {
        val t = System.currentTimeMillis(); log("== $name")
        runCatching { f() }.onFailure { problem("$name stopped: ${it.stackTraceToString().take(500)}") }
        log("   (${(System.currentTimeMillis() - t) / 1000} s)")
    }
}
