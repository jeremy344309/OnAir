package com.israeliradio.app.check

import android.content.Context
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import com.israeliradio.app.AppContainer
import com.israeliradio.app.Diag
import com.israeliradio.app.R
import com.israeliradio.app.data.LocalFiles
import com.israeliradio.app.data.Quiet
import com.israeliradio.app.data.Station
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.ui.PlayerViewModel
import com.israeliradio.app.win.Place
import com.israeliradio.app.win.WindowActs
import com.israeliradio.app.win.Windows
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.awt.image.BufferedImage
import java.io.File
import java.util.Locale

/** Something to say in the app's language and, for the report, in English. */
private class Say(val res: Int, vararg val args: Any)
data class CheckProgress(val step: String, val at: Int, val of: Int)

/**
 * "Test this device" on a computer: the same as on the phone, in the app's own window. It plays a station or two and the
 * channels you picked (one link each, one at a time, never again after a refusal), opens the full screen, the mini window
 * and every page, goes back from each, and writes down what it saw. Nothing it does is saved ([Quiet]).
 */
@OptIn(ExperimentalComposeUiApi::class, androidx.compose.runtime.tooling.ComposeToolingApi::class)
class DeviceCheck(private val context: Context, private val c: AppContainer) {
    private val dir = File(context.filesDir, "device_test"); private val pictures = File(dir, "pictures"); private val file = File(dir, "run.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val _progress = MutableStateFlow<CheckProgress?>(null); val progress = _progress.asStateFlow()
    private val _run = MutableStateFlow<CheckRun?>(null); val run = _run.asStateFlow()
    val shooting = MutableStateFlow(false); val open = MutableStateFlow(false)
    @Volatile var barBottom = 0f
    val running: Boolean get() = _progress.value != null
    /** The app's window, what it can be asked for, and Esc (set by the window itself). */
    @Volatile var window: ComposeWindow? = null; @Volatile var acts: WindowActs? = null; @Volatile var back: () -> Boolean = { false }
    private var job: Job? = null; private var full = false; @Volatile private var stopping: Say? = null; private var refused = false
    fun left() {}

    private fun texts(l: Locale) = context.createConfigurationContext(android.content.res.Configuration().apply { setLocale(l) }).resources
    private val inEnglish by lazy { texts(Locale.ENGLISH) }; private val here get() = texts(com.israeliradio.app.win.uiLocale())
    private fun word(res: Int, vararg a: Any): String = if (a.isEmpty()) here.getString(res) else here.getString(res, *a)
    private fun english(res: Int, vararg a: Any): String = if (a.isEmpty()) inEnglish.getString(res) else inEnglish.getString(res, *a)
    private fun Say.here(): String = word(res, *args.map { if (it is Say) it.here() else it }.toTypedArray())
    private fun Say.english(): String = english(res, *args.map { if (it is Say) it.english() else it }.toTypedArray())

    init {
        c.appScope.launch(Dispatchers.IO) {
            val old = runCatching { json.decodeFromString(CheckRun.serializer(), file.readText()) }.getOrNull() ?: return@launch
            // The app died in the middle of it: the step it was in is the finding.
            _run.compareAndSet(null, if (old.finished) old else {
                val r = old.copy(results = old.results + listOfNotNull(old.now?.let { CheckResult(it, old.nowEn ?: it, Verdict.PROBLEM, word(R.string.ck_died), english(R.string.ck_died)) }), now = null, nowEn = null, finished = true, stopped = word(R.string.ck_died_short), stoppedEn = english(R.string.ck_died_short))
                runCatching { file.writeText(json.encodeToString(CheckRun.serializer(), r)) }; r
            })
        }
    }

    fun cannot(): Int? = if (c.recorder.state.value != null) R.string.ck_no_recording else if (c.tvTest.state.value.running || c.fileScanner.progress.value.running) R.string.ck_no_busy else null

    fun start(vm: PlayerViewModel, full: Boolean, channels: List<TvChannel>, shoot: Boolean) {
        if (running || cannot() != null || window == null) return
        this.full = full; stopping = null; refused = false; _progress.value = CheckProgress("", 0, 1); open.value = false
        job = c.appScope.launch(Dispatchers.Main) {
            val began = System.currentTimeMillis(); var before: PlayerViewModel.Before? = null; val tv = c.tv.state.value; val place = acts?.place?.value
            try {
                before = vm.beforeCheck()
                withContext(Dispatchers.IO) { runCatching { dir.deleteRecursively(); pictures.mkdirs() } }
                _run.value = CheckRun(began, com.israeliradio.app.BuildConfig.VERSION_NAME, full); Diag.log("check", "test of this device started (${if (full) "full" else "quick"}, ${channels.size} channels)")
                runCatching { c.tv.stop() }; if (vm.ui.value.wantsToPlay) vm.togglePlay(); delay(1_000); runCatching { c.localFiles.load() }
                Quiet.on = true; delay(2_500); Work(vm, channels.take(3), shoot).all()
            } catch (e: CancellationException) { if (stopping == null) stopping = Say(R.string.ck_stop_you)
            } catch (e: Throwable) { Diag.log("error", "device test: $e"); stopping = Say(R.string.ck_stop_error, e.javaClass.simpleName)
            } finally { withContext(kotlinx.coroutines.NonCancellable) { try { ended(vm, began, before, tv, place) } finally { Quiet.on = false; _progress.value = null; open.value = true } } }
        }
    }
    /** Everything as it was. */
    private suspend fun ended(vm: PlayerViewModel, began: Long, before: PlayerViewModel.Before?, tv: com.israeliradio.app.tv.TvState, place: Place?) {
        keep { it.copy(now = null, nowEn = null, finished = true) }
        runCatching { acts?.setFull?.invoke(false) }; others().forEach(::close); runCatching { c.tv.stop() }; runCatching { if (vm.ui.value.wantsToPlay) vm.togglePlay() }; delay(1_500); Quiet.on = false
        if (before != null) runCatching { vm.afterCheck(before) }; if (place != null) runCatching { acts?.go?.invoke(place) }
        if (tv.channel != null && tv.wantsToPlay && !tv.gaveUp && !refused) c.appScope.launch(Dispatchers.Main) { delay(10_000); if (c.tv.state.value.channel == null && !c.isRadioPlaying() && !running) c.tv.play(tv.channel, tv.source, tv.soundOnly) }
        val s = stopping; keep { it.copy(now = null, nowEn = null, finished = true, stopped = s?.here(), stoppedEn = s?.english(), seconds = ((System.currentTimeMillis() - began) / 1000).toInt()) }
        Diag.log("check", "test ended: ${_run.value?.count(Verdict.PROBLEM)} problems" + (s?.english()?.let { ", early: $it" } ?: ""))
    }
    fun stop() { stopping = Say(R.string.ck_stop_you); job?.cancel() }
    private suspend fun keep(change: (CheckRun) -> CheckRun) { val r = change(_run.value ?: return); _run.value = r; withContext(Dispatchers.IO) { runCatching { dir.mkdirs(); file.writeText(json.encodeToString(CheckRun.serializer(), r)) } } }

    fun picture(name: String): File = File(pictures, name)
    fun drop(name: String) { c.appScope.launch(Dispatchers.Main) { withContext(Dispatchers.IO) { picture(name).delete() }; keep { r -> r.copy(results = r.results.map { if (it.picture == name) it.copy(picture = null) else it }) } } }
    fun forget() { c.appScope.launch(Dispatchers.Main) { withContext(Dispatchers.IO) { dir.deleteRecursively() }; _run.value = null } }
    /** One file with everything: the results, the pictures that are left, and the diagnostic report. */
    suspend fun pack(vm: PlayerViewModel): File = withContext(Dispatchers.IO) {
        val r = _run.value ?: error("no test"); val diag = runCatching { vm.buildReport() }.getOrNull(); val reports = File(context.cacheDir, "reports").apply { mkdirs() }
        val out = File(reports, "OnAir-test-${r.version}-${java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))}.zip")
        java.util.zip.ZipOutputStream(out.outputStream().buffered()).use { z ->
            fun put(name: String, bytes: ByteArray) { z.putNextEntry(java.util.zip.ZipEntry(name)); z.write(bytes); z.closeEntry() }
            put("test.txt", CheckReport.text(r, System.getProperty("os.name") + " " + System.getProperty("os.version") + " · " + System.getProperty("os.arch"), Diag::scrubAll).toByteArray())
            for (p in r.results.mapNotNull { it.picture }) picture(p).takeIf { it.exists() }?.let { put("pictures/$p", it.readBytes()) }
            if (diag != null) { put("diagnostics.txt", diag.readBytes()); diag.delete() }
        }; out
    }

    // ------------------------------------------------------------ the window, read the way a screen reader does
    private fun others() = java.awt.Window.getWindows().filter { it !== window && it.isVisible && it is ComposeWindow }
    private fun close(w: java.awt.Window) { w.dispatchEvent(java.awt.event.WindowEvent(w, java.awt.event.WindowEvent.WINDOW_CLOSING)) }
    private fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::all)
    private fun nodes(merged: Boolean = true): List<SemanticsNode> = window?.semanticsOwners.orEmpty().flatMap { o -> runCatching { all(if (merged) o.rootSemanticsNode else o.unmergedRootSemanticsNode) }.getOrDefault(emptyList()) }
    private fun words(n: SemanticsNode): List<String> = n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    private fun seen(n: SemanticsNode) = n.boundsInRoot.let { it.width > 0 && it.height > 0 }
    private fun pressable(n: SemanticsNode) = SemanticsActions.OnClick in n.config && SemanticsProperties.Disabled !in n.config
    private fun find(word: String): SemanticsNode? = nodes().filter { seen(it) && word in words(it) }.let { l -> l.lastOrNull(::pressable) ?: l.lastOrNull() }
    private fun shows(word: String) = nodes().any { n -> seen(n) && words(n).any { word in it } }
    private suspend fun wait(ms: Long, ok: () -> Boolean): Boolean { val end = System.nanoTime() + ms * 1_000_000; while (true) { if (runCatching(ok).getOrDefault(false)) return true; if (System.nanoTime() >= end) return false; delay(60) } }
    private fun click(n: SemanticsNode): Boolean { var x: SemanticsNode? = n; while (x != null) { val a = x.config.getOrNull(SemanticsActions.OnClick)?.action; if (a != null && pressable(x)) return a(); x = x.parent }; return false }
    private fun scroll(): Boolean { val n = nodes().filter { seen(it) && it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.let { r -> r.value() < r.maxValue() } == true }.maxByOrNull { it.boundsInRoot.height } ?: return false; return n.config.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, n.boundsInRoot.height * .7f) == true }
    private suspend fun press(word: String): Boolean { if (wait(2_500) { find(word) != null } && find(word)?.let(::click) == true) return true; repeat(10) { if (!scroll()) return false; delay(220); if (find(word)?.let(::click) == true) return true }; return false }
    private suspend fun settle(most: Long): Long { val from = System.nanoTime(); var last = -1; var since = from; while (System.nanoTime() - from < most * 1_000_000) { val n = nodes().sumOf { words(it).hashCode() * 31 + it.id }; val t = System.nanoTime(); if (n != last) { last = n; since = t } else if (t - since > 350_000_000) return (since - from) / 1_000_000; delay(60) }; return most }
    private fun facts(private: PrivateWords): PageFacts {
        val merged = nodes().filter(::seen); val press = merged.filter(::pressable)
        val cut = nodes(false).filter(::seen).mapNotNull { n -> val out = ArrayList<TextLayoutResult>(1); n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out); out.firstOrNull()?.takeIf { l -> l.lineCount > 0 && l.isLineEllipsized(l.lineCount - 1) }?.layoutInput?.text?.text?.takeUnless(private::has) }
        return PageFacts(merged.sumOf { n -> words(n).count { it.isNotBlank() } }, press.size, press.count { n -> all(n).flatMap(::words).none { it.isNotBlank() } && SemanticsProperties.StateDescription !in n.config && SemanticsProperties.ToggleableState !in n.config }, 0, cut.distinct())
    }

    /** Where the buttons without a name are. */
    private fun unnamed() = nodes().filter { seen(it) && pressable(it) && all(it).flatMap(::words).none { w -> w.isNotBlank() } && SemanticsProperties.StateDescription !in it.config && SemanticsProperties.ToggleableState !in it.config }.take(3).joinToString("") { n -> " (at ${n.boundsInRoot.left.toInt()},${n.boundsInRoot.top.toInt()}, ${n.boundsInRoot.width.toInt()}×${n.boundsInRoot.height.toInt()})" }

    /** What is in the app's window, also when another one lies over it; private words are covered. Null: Windows gives none. */
    private fun shot(private: PrivateWords): BufferedImage? {
        val w = window ?: return null; if (!Windows.here || !w.isShowing || w.extendedState and java.awt.Frame.ICONIFIED != 0) return null
        val h = com.sun.jna.platform.win32.WinDef.HWND(com.sun.jna.Native.getWindowPointer(w)); val u = com.sun.jna.platform.win32.User32.INSTANCE; val g = com.sun.jna.platform.win32.GDI32.INSTANCE
        val r = com.sun.jna.platform.win32.WinDef.RECT(); u.GetClientRect(h, r); val wide = r.right - r.left; val high = r.bottom - r.top; if (wide <= 0 || high <= 0) return null
        val dc = u.GetDC(h); val mem = g.CreateCompatibleDC(dc); val bmp = g.CreateCompatibleBitmap(dc, wide, high); val was = g.SelectObject(mem, bmp)
        try {
            // (3: only what is inside the frame, and also what the graphics chip draws.)
            if (com.sun.jna.Function.getFunction("user32", "PrintWindow").invokeInt(arrayOf<Any?>(h, mem, 3)) == 0) return null
            val info = com.sun.jna.platform.win32.WinGDI.BITMAPINFO(); info.bmiHeader.biWidth = wide; info.bmiHeader.biHeight = -high; info.bmiHeader.biPlanes = 1; info.bmiHeader.biBitCount = 32; info.bmiHeader.biCompression = com.sun.jna.platform.win32.WinGDI.BI_RGB
            val buf = com.sun.jna.Memory(wide * high * 4L); if (g.GetDIBits(dc, bmp, 0, high, buf, info, com.sun.jna.platform.win32.WinGDI.DIB_RGB_COLORS) == 0) return null
            val i = BufferedImage(wide, high, BufferedImage.TYPE_INT_RGB); i.setRGB(0, 0, wide, high, buf.getIntArray(0, wide * high), 0, wide)
            val p = i.createGraphics(); p.color = java.awt.Color(40, 40, 40); for (n in nodes(false)) if (SemanticsActions.SetText in n.config || words(n).any(private::has)) n.boundsInWindow.let { b -> p.fillRect(b.left.toInt(), b.top.toInt(), b.width.toInt() + 1, b.height.toInt() + 1) }; p.dispose()
            val to = minOf(wide, 1280); if (to == wide) return i
            return BufferedImage(to, high * to / wide, BufferedImage.TYPE_INT_RGB).also { x -> val q = x.createGraphics(); q.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC); q.drawImage(i, 0, 0, x.width, x.height, null); q.dispose() }
        } finally { g.SelectObject(mem, was); g.DeleteObject(bmp); g.DeleteDC(mem); u.ReleaseDC(h, dc) }
    }

    // ------------------------------------------------------------
    private inner class Work(val vm: PlayerViewModel, val channels: List<TvChannel>, val shoot: Boolean) {
        /** A page's picture, taken before going back from it. */
        private var taken: String? = null; private var at = 0; private var shots = 0; private lateinit var private: PrivateWords
        private val app: Set<String> = R.string::class.java.declaredFields.filter { it.type == Int::class.javaPrimitiveType }.mapNotNullTo(HashSet()) { f -> runCatching { here.getString(f.getInt(null)).trim() }.getOrNull()?.ifEmpty { null } }
        private val a get() = acts ?: throw CancellationException("no window")
        private val stations = c.user.state.value.let { u -> ((u.favorites + u.recents).filter { it.kind != LocalFiles.KIND && !it.id.startsWith(LocalFiles.PREFIX) && it.streams.isNotEmpty() && it.streams.first().startsWith("http") } + c.catalog.stations.filter { it.streams.isNotEmpty() }).distinctBy { it.id }.take(if (full) 3 else 1) }
        private val pages = pages(); private val total = 2 + stations.size + maxOf(1, channels.size) + (if (channels.isEmpty()) 0 else 2) + pages.size + if (full) pages.size + 1 else 0
        private fun hebrew() = here.configuration.locales[0].language in setOf("he", "iw")

        suspend fun all() {
            private = withContext(Dispatchers.Default) {
                val u = c.user.state.value; val lists = c.tvChannels.lists.value; val files = c.localFiles.files.value; val mine = { x: Station -> x.kind == LocalFiles.KIND || x.kind == "recording" || x.id.startsWith(LocalFiles.PREFIX) }
                val known = (c.catalog.stations + (u.favorites + u.recents + u.myStreams).filterNot(mine)).flatMapTo(HashSet()) { listOfNotNull(it.name, it.nameHe) }
                val own = files.flatMap { listOf(it.title, it.name) + it.folder.split('/', '\\') } + (u.favorites + u.recents).filter(mine).map { it.name } + u.savedSongs.mapNotNull { it.stationName }.filter { it !in known } + runCatching { c.recorder.list().map { it.name } }.getOrDefault(emptyList()) + listOfNotNull(System.getProperty("user.name"))
                PrivateWords((lists.mapNotNull { it.url } + lists.flatMap { l -> l.guides + l.channels.flatMap { x -> x.sources.map { it.url } } } + (u.myStreams + u.favorites + u.recents).filter { x -> x.id.startsWith("custom:") || u.myStreams.any { it.id == x.id } }.flatMap { it.streams }).mapNotNull { runCatching { java.net.URI(it).host }.getOrNull() }.distinct(), own + lists.map { it.name }, known + app)
            }
            step(Say(R.string.ck_device)) { computer() }
            step(Say(R.string.ck_internet)) { internet() }
            for ((i, s) in stations.withIndex()) step(Say(R.string.ck_station_fmt, s.displayName(hebrew()))) { radio(s, i == stations.lastIndex) }
            if (pages.any { it.player }) { a.go(Place.HOME); vm.showPlayer(); delay(700) }
            for (p in pages.filter { it.player }) step(p.title) { page(p, false) }
            if (vm.ui.value.wantsToPlay) vm.togglePlay()
            tv(); val before = memory()
            for (p in pages.filter { !it.player }) step(p.title) { page(p, false) }
            if (full) { for (p in pages) step(Say(R.string.ck_again_fmt, p.title)) { page(p, true) }; step(Say(R.string.ck_memory)) { val now = memory(); val d = "before $before MB, after two rounds $now MB"; if (now - before > 200 && now > before * 1.8) Found(Verdict.PROBLEM, Say(R.string.ck_grown_fmt, now - before), d) else fine(d) } }
            a.go(Place.HOME)
        }
        private inner class Found(val verdict: Verdict, val say: Say? = null, val details: String = "", val shot: Boolean = false)
        private fun fine(details: String = "", shot: Boolean = false) = Found(Verdict.OK, null, details, shot)
        private suspend fun step(title: Say, work: suspend () -> Found) {
            val name = title.here(); val en = title.english(); at++; _progress.value = CheckProgress(name, minOf(at, total), total); keep { it.copy(now = name, nowEn = en) }
            val f = try { work() } catch (e: CancellationException) { throw e } catch (e: Throwable) { Diag.log("check", "$en: $e"); Found(Verdict.UNSURE, Say(R.string.ck_broke), e.javaClass.simpleName) }
            val pic = if (taken != null) taken.also { taken = null } else if (f.shot && shoot) try { take(en) } catch (e: CancellationException) { throw e } catch (e: Throwable) { Diag.log("check", "no picture: $e"); null } else null
            keep { it.copy(now = null, nowEn = null, results = it.results + CheckResult(name, en, f.verdict, f.say?.here().orEmpty(), f.say?.english().orEmpty(), f.details, pic)) }
        }
        private suspend fun skip(title: Say, why: Say) { at++; keep { it.copy(results = it.results + CheckResult(title.here(), title.english(), Verdict.SKIPPED, why.here(), why.english())) } }
        private suspend fun take(name: String): String? {
            shooting.value = true; delay(200); val i = try { shot(private) } finally { shooting.value = false } ?: return null
            val n = "%02d_%s_%s.jpg".format(Locale.ROOT, ++shots, name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_').take(40).ifEmpty { "screen" }, (_run.value?.startedAt ?: 0) / 1_000 % 100_000)
            return withContext(Dispatchers.IO) { runCatching { pictures.mkdirs(); javax.imageio.ImageIO.write(i, "jpg", picture(n)); n }.getOrNull() }
        }

        private suspend fun computer(): Found = withContext(Dispatchers.IO) {
            val os = java.lang.management.ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean; val free = context.filesDir.usableSpace / 1_000_000
            val screens = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.joinToString { d -> d.displayMode.let { "${it.width}×${it.height} at ${it.refreshRate} Hz" } + ", scale ${d.defaultConfiguration.defaultTransform.scaleX}" }
            val web = com.israeliradio.app.web.version2(); val u = c.user.state.value; val tp = c.tvChannels.prefs.value
            val d = "language ${here.configuration.locales[0].language}, theme ${c.user.look.value}, moving picture ${c.user.visualizer.value} (last: ${com.israeliradio.app.viz.Painter.lately.ifEmpty { "-" }}), ${u.favorites.size} favorites, ${c.tvChannels.channels.value.size} channels in ${c.tvChannels.lists.value.size} lists, thumbnails ${tp.thumbnails}; ${os.totalMemorySize / 1_000_000} MB memory, ${os.freeMemorySize / 1_000_000} free, app may use ${Runtime.getRuntime().maxMemory() / 1_000_000}; ${os.availableProcessors} processors; storage free $free MB; $screens; window ${window?.width}×${window?.height}; Edge's web view ${web ?: "missing"}; sound to ${runCatching { Windows.soundDevice() }.getOrNull()?.let { "a device" } ?: "nothing"}"
            val anyWeb = c.tvChannels.channels.value.any { it.isWeb }
            if (free < 500) Found(Verdict.PROBLEM, Say(R.string.ck_storage_fmt, free), d) else if (runCatching { Windows.soundDevice() }.getOrNull() == null && Windows.here) Found(Verdict.PROBLEM, Say(R.string.ck_no_sound), d) else if (web == null && anyWeb) Found(Verdict.PROBLEM, Say(R.string.web_no_webview), d) else fine(d)
        }
        private suspend fun internet(): Found { val from = System.currentTimeMillis(); val list = withContext(Dispatchers.IO) { runCatching { c.directory.search("jazz") } }; val ms = System.currentTimeMillis() - from; val d = "station directory: ${list.getOrNull()?.size ?: "no answer"} in $ms ms"
            return if (!android.net.ConnectivityManager.online) Found(Verdict.PROBLEM, Say(R.string.ck_no_internet), d) else if (list.getOrNull().isNullOrEmpty()) Found(Verdict.PROBLEM, Say(R.string.ck_directory), d) else if (ms > 8_000) Found(Verdict.PROBLEM, Say(R.string.ck_slow_fmt, ms / 1000), d) else fine(d) }

        private fun ui() = vm.ui.value; private val samples = FloatArray(2_048)
        private fun loud() = c.audioTap.recent(samples, .1) && samples.any { kotlin.math.abs(it) > .004f }
        private suspend fun radio(s: Station, last: Boolean): Found {
            a.go(Place.HOME); val from = System.currentTimeMillis(); vm.play(s)
            if (!wait(20_000) { ui().station?.id == s.id && ui().playing && !ui().buffering }) return Found(Verdict.PROBLEM, Say(if (ui().error != null) R.string.ck_radio_error else R.string.ck_radio_silent), "after 20 s; ${ui().error ?: "loading"}", true)
            val start = System.currentTimeMillis() - from; val end = System.currentTimeMillis() + if (full) 60_000 else 12_000; var waits = 0; var was = false; var loud = false
            while (System.currentTimeMillis() < end) { val b = ui().buffering; if (b && !was) waits++; was = b; if (loud()) loud = true; delay(200) }
            vm.togglePlay(); val paused = wait(3_000) { !ui().playing }; delay(700); vm.togglePlay(); val on = wait(12_000) { ui().playing && !ui().buffering }
            val d = "started in $start ms; ${c.streamInfo.value?.summary ?: "format unknown"}; stopped to load $waits×; pause ${if (paused) "ok" else "NOT"}, on again ${if (on) "ok" else "NOT"}"
            if (!last) { vm.togglePlay(); delay(500) }
            return when { !paused || !on -> Found(Verdict.PROBLEM, Say(R.string.ck_radio_pause), d, last); waits > 1 -> Found(Verdict.PROBLEM, Say(R.string.ck_radio_waits_fmt, waits), d, last); start > 10_000 -> Found(Verdict.PROBLEM, Say(R.string.ck_radio_slow_fmt, start / 1000), d, last); !loud -> Found(Verdict.UNSURE, Say(R.string.ck_radio_quiet), d, last); else -> fine(d, last) }
        }

        private fun st() = c.tv.state.value
        private suspend fun tv() {
            if (!c.user.tvTab.value) { skip(Say(R.string.ck_tv), Say(R.string.ck_tv_off)); return }
            if (channels.isEmpty()) { skip(Say(R.string.ck_tv), Say(if (c.tvChannels.channels.value.isEmpty()) R.string.ck_tv_none else R.string.ck_tv_not_picked)); return }
            var no = false
            for ((i, ch) in channels.withIndex()) { val title = Say(R.string.ck_channel_fmt, ch.displayName(hebrew())); if (no) { skip(title, Say(R.string.ck_tv_after_refusal)); continue }
                step(title) { if (i > 0) { c.tv.stop(); delay(10_000) }; channel(ch).also { no = st().refused; if (no) refused = true } } }
            // The last one that plays, in its two other windows.
            if (!no && st().playing) { step(Say(R.string.full_screen)) { other({ a.setFull(true) }) { a.setFull(false) } }; step(Say(R.string.mini_window)) { other(a.mini) { others().forEach(::close) } } } else { skip(Say(R.string.full_screen), Say(R.string.ck_tv_none_plays)); skip(Say(R.string.mini_window), Say(R.string.ck_tv_none_plays)) }
            c.tv.stop()
        }
        private suspend fun other(open: () -> Unit, shut: () -> Unit): Found {
            open(); val came = wait(4_000) { others().isNotEmpty() }; delay(3_000); val n = shown(); delay(2_000); val moves = moved(n); val plays = st().playing; shut(); val gone = wait(4_000) { others().isEmpty() }; delay(2_500); val m = shown(); delay(2_000); val back = moved(m) && st().playing
            val d = "window ${if (came) "opened" else "did NOT open"}, picture ${if (plays && moves) "goes on" else "stands still"}, closed ${if (gone) "ok" else "NOT"}, then in the app ${if (back) "goes on" else "stands still"}"
            return if (!came || !gone) Found(Verdict.PROBLEM, Say(R.string.ck_window), d) else if (!plays || !moves || !back) Found(Verdict.PROBLEM, Say(R.string.ck_window_still), d, true) else fine(d, true)
        }
        /** Pictures shown so far; null for a web page, which doesn't count them. */
        private fun shown(): Long? = if (st().web != null) null else c.tv.frame.value?.number
        private fun moved(from: Long?) = if (st().web != null) st().playing else (shown() ?: 0) > (from ?: 0)
        private suspend fun channel(ch: TvChannel): Found {
            val from = System.currentTimeMillis(); c.tv.play(ch.copy(sources = listOfNotNull(ch.sources.getOrNull(c.tvChannels.opens(ch)) ?: ch.sources.firstOrNull())), 0, false); vm.openTv()
            wait(30_000) { st().gaveUp || st().picture && st().playing }
            if (st().refused) return Found(Verdict.PROBLEM, Say(R.string.ck_tv_refused), "refused by the channel; nothing more was tried", true)
            if (!st().picture) return Found(Verdict.PROBLEM, Say(R.string.ck_tv_dark), "no picture after ${(System.currentTimeMillis() - from) / 1000} s, ${st().web?.step ?: st().step}", true)
            val start = System.currentTimeMillis() - from; val radioOff = !c.isRadioPlaying(); var waits = 0; var was = false; var frames = 0L; var seconds = 0.0; var still = 0; var worst = 0; val end = System.currentTimeMillis() + if (full) 60_000 else 15_000; var last = shown(); var lastAt = System.currentTimeMillis()
            while (System.currentTimeMillis() < end && !st().gaveUp) { delay(250); val b = st().buffering; if (b && !was) waits++; was = b
                val t = System.currentTimeMillis(); if (t - lastAt >= 1_000) { val n = shown(); val l = last; if (n != null && l != null) { val d = (n - l).coerceAtLeast(0); frames += d; seconds += (t - lastAt) / 1000.0; if (d == 0L) { still++; worst = maxOf(worst, still) } else still = 0 }; last = n; lastAt = t } }
            val i = c.tv.info.value; val fps = if (seconds > 0) frames / seconds else null; val web = st().web
            val d = "picture after $start ms; ${st().videoWidth}×${st().videoHeight} of ${st().heights.joinToString("/").ifEmpty { "one size" }}; ${if (web != null) "a web page, sound ${web.heard}" else "${fps?.let { "%.1f".format(Locale.ROOT, it) } ?: "?"} pictures a second${i?.fps?.let { " (the channel sends ${"%.0f".format(Locale.ROOT, it)})" } ?: ""}; ${i?.videoFormat ?: "?"}, ${when (i?.hardware) { true -> "graphics chip"; false -> "main processor"; null -> "decoder unknown" }}; sound ${i?.audioFormat ?: "?"}"}; stopped to load $waits×"
            return when { st().refused -> Found(Verdict.PROBLEM, Say(R.string.ck_tv_refused), d, true); st().gaveUp -> Found(Verdict.PROBLEM, Say(R.string.ck_tv_stopped), d, true); !radioOff -> Found(Verdict.PROBLEM, Say(R.string.ck_tv_radio), d, true); worst >= 3 -> Found(Verdict.PROBLEM, Say(R.string.ck_tv_froze_fmt, worst), d, true)
                waits > 1 -> Found(Verdict.PROBLEM, Say(R.string.ck_tv_waits_fmt, waits), d, true); start > 15_000 -> Found(Verdict.PROBLEM, Say(R.string.ck_tv_slow_fmt, start / 1000), d, true); web == null && fps == null -> Found(Verdict.UNSURE, Say(R.string.ck_tv_unsure), d, true); else -> fine(d, true) }
        }

        // ---- the pages
        private inner class Page(val title: Say, val place: Place, val path: List<Int>, val expect: Int?, val shot: Boolean, val player: Boolean, /** how many times back until the first of the path is there again */ val levels: Int)
        private fun p(place: Place, vararg path: Int, title: Say = Say(path.lastOrNull() ?: place.label), expect: Int? = null, shot: Boolean = true, player: Boolean = false, levels: Int = path.size) = Page(title, place, path.toList(), expect, shot, player, levels)
        private fun pages(): List<Page> {
            val set = Place.SETTINGS; val tvSet = R.string.set_tv_about; val tvOn = c.user.tvTab.value; val any = c.tvChannels.channels.value.isNotEmpty(); val own = c.localFiles.files.value.isNotEmpty(); val wide = (window?.width ?: 0) >= 1_040
            return listOfNotNull(
                if (wide) p(Place.HOME, R.string.lyrics, player = true) else null, if (wide) p(Place.HOME, R.string.player_options, expect = R.string.eq_title, player = true) else null, if (wide) p(Place.HOME, R.string.player_options, R.string.player_look, expect = R.string.pic_row, player = true) else null, if (wide) p(Place.HOME, R.string.player_options, R.string.eq_title, player = true) else null, if (wide) p(Place.HOME, R.string.player_options, R.string.info_title, player = true) else null,
                p(Place.HOME), p(Place.RADIO, expect = R.string.countries), p(Place.RADIO, R.string.tab_guide, title = Say(R.string.ck_radio_guide)), if (tvOn) p(Place.TV) else null, if (tvOn) p(Place.GUIDE, title = Say(R.string.tv_guide)) else null,
                p(Place.MEDIA, expect = R.string.my_files), p(Place.MEDIA, R.string.my_files, shot = false), p(Place.MEDIA, R.string.recordings, shot = false), p(Place.MEDIA, R.string.my_songs, shot = !own), p(Place.MEDIA, R.string.my_songs, R.string.songs_heard_short, title = Say(R.string.my_listening), shot = !own, levels = 1), p(Place.MEDIA, R.string.my_songs, R.string.songs_artists_short, title = Say(R.string.followed_artists), levels = 1), p(Place.SEARCH),
                p(set, expect = R.string.set_player), p(set, R.string.set_player), p(set, R.string.set_player, R.string.player_look), p(set, R.string.set_look, expect = R.string.set_home), p(set, R.string.set_look, R.string.set_home), p(set, R.string.set_computer), p(set, R.string.set_backup, expect = R.string.backup_save), p(set, R.string.set_backup, R.string.help_wrong, expect = R.string.ck_title), p(set, R.string.set_backup, R.string.about_onair), p(set, R.string.news_all),
                p(set, tvSet, title = Say(R.string.tv_settings), expect = R.string.channel_lists), if (any) p(set, tvSet, R.string.watching) else null, if (any) p(set, tvSet, R.string.arrange_channels) else null, if (any) p(set, tvSet, R.string.check_channels) else null, p(set, tvSet, R.string.channel_lists, shot = false),
            )
        }
        private suspend fun page(p: Page, again: Boolean): Found {
            val from = System.nanoTime(); a.go(Place.HOME); delay(250); if (p.place != Place.HOME) { a.go(p.place); delay(150); if (p.place == Place.RADIO || p.place == Place.MEDIA || p.place == Place.TV) { a.go(p.place); delay(250) } }
            // How long the window can't answer: a page that takes too long to come.
            var longest = 0L; val beat = c.appScope.launch(Dispatchers.Main) { var t = System.nanoTime(); while (true) { delay(30); val n = System.nanoTime(); longest = maxOf(longest, (n - t) / 1_000_000 - 30); t = n } }
            try {
                for (x in p.path) { if (!press(word(x))) return Found(Verdict.PROBLEM, Say(R.string.ck_page_lost_fmt, Say(x)), "\"${english(x)}\" not found", true); delay(150) }
                val calm = settle(if (again) 1_500 else 3_500); val took = (System.nanoTime() - from) / 1_000_000; val here = p.expect == null || wait(2_500) { shows(word(p.expect)) }; val f = facts(private)
                val d = "opened in $took ms, calm after $calm ms; longest stop $longest ms; ${f.texts} texts, ${f.pressable} buttons, without a name ${f.nameless}${unnamed().ifEmpty { "" }}; cut off ${f.cut.size}: ${(if (p.shot) f.cut else emptyList()).take(6).joinToString(" | ") { it.take(40) }.ifEmpty { "-" }}"
                val pic = if (p.shot && !again && shoot) try { take(p.title.english()) } catch (e: Exception) { if (e is CancellationException) throw e; null } else null
                // Esc leads back, one page at a time.
                var backs = true; if (p.path.isNotEmpty() && !again) { repeat(p.levels) { back(); delay(350) }; backs = wait(1_500) { nodes().any { word(p.path[0]) in words(it) } && a.place.value == p.place } } else if (p.path.isEmpty() && p.place != Place.HOME && !again) { back(); delay(350); backs = a.place.value == Place.HOME }
                val short = ownCut(f.cut, app)
                fun found(v: Verdict, s: Say?) = Found(v, s, d + if (backs) "" else "; Esc did NOT lead back").also { taken = pic }
                return when { !here -> found(Verdict.PROBLEM, Say(R.string.ck_page_other_fmt, Say(p.expect!!))); f.texts == 0 -> found(Verdict.PROBLEM, Say(R.string.ck_page_empty)); !backs -> found(Verdict.PROBLEM, Say(R.string.ck_page_back)); longest > 1_500 -> found(Verdict.PROBLEM, Say(R.string.ck_page_stuck_fmt, "%.1f".format(Locale.ROOT, longest / 1000.0)))
                    f.nameless > 0 -> found(Verdict.PROBLEM, Say(R.string.ck_page_nameless_fmt, f.nameless)); short.isNotEmpty() -> found(Verdict.PROBLEM, Say(R.string.ck_page_cut_fmt, short.size, short.first().take(40))); else -> found(Verdict.OK, null) }
            } finally { beat.cancel() }
        }
        private fun memory(): Long = Runtime.getRuntime().let { System.gc(); (it.totalMemory() - it.freeMemory()) shr 20 }
    }
}
