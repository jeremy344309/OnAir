package com.israeliradio.app.check

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodecList
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.view.FrameMetrics
import android.view.KeyEvent
import android.view.Window
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.israeliradio.app.AppContainer
import com.israeliradio.app.Diag
import com.israeliradio.app.R
import com.israeliradio.app.data.LocalFiles
import com.israeliradio.app.data.Quiet
import com.israeliradio.app.data.Station
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.ui.PlayerViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

/** Something to say in the app's language and, for the report, in English. */
private class Say(val res: Int, vararg val args: Any)

/** How far the test is; null: it doesn't run. */
data class CheckProgress(val step: String, val at: Int, val of: Int)

/**
 * "Test this device": goes through the app on the device it is installed on. It plays a station or two and
 * the TV channels you picked (one link each, one at a time, with a pause between them, and never again after
 * a refusal), opens every page, and writes down what it saw. Nothing it does is saved ([Quiet]), and what
 * played before goes on afterwards.
 */
class DeviceCheck(private val context: Context, private val c: AppContainer) {
    private val dir = File(context.filesDir, "device_test"); private val pictures = File(dir, "pictures"); private val file = File(dir, "run.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _progress = MutableStateFlow<CheckProgress?>(null); val progress = _progress.asStateFlow()
    private val _run = MutableStateFlow<CheckRun?>(null); /** the last test */ val run = _run.asStateFlow()
    /** A picture is being taken: the bar steps aside. */
    val shooting = MutableStateFlow(false)
    /** The page about the test is open. */
    val open = MutableStateFlow(false)
    /** The activity on the screen (set by itself). */
    @Volatile var activity: Activity? = null
    val walker = ScreenWalker { activity }
    /** Your own Back ends the test. The pages answer Back too, and the newest one is asked first: so this is put in again whenever something opens. */
    private val yourBack = object : androidx.activity.OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (!walker.goingBack) { stop(); return }
            // The test itself goes back: on to whoever would have been asked.
            isEnabled = false; try { (activity as? androidx.activity.ComponentActivity)?.onBackPressedDispatcher?.onBackPressed() } finally { isEnabled = true }
        }
    }
    private fun listen() { yourBack.remove(); if (running) (activity as? androidx.activity.ComponentActivity)?.onBackPressedDispatcher?.addCallback(yourBack) }
    /** Where the bar with "Stop" ends, in pixels from the top. */
    @Volatile var barBottom = 0f
    private var job: Job? = null; private var full = false
    @Volatile private var stopping: Say? = null
    val running: Boolean get() = _progress.value != null

    // ---------------------------------------------------------------- words

    private val inEnglish by lazy { context.createConfigurationContext(android.content.res.Configuration(context.resources.configuration).apply { setLocale(Locale.ENGLISH) }) }
    private fun word(res: Int, vararg args: Any): String = (activity ?: context).getString(res, *args)
    private fun english(res: Int, vararg args: Any): String = inEnglish.getString(res, *args)
    private fun Say.here() = word(res, *args.map { if (it is Say) word(it.res, *it.args) else it }.toTypedArray())
    private fun Say.english() = english(res, *args.map { if (it is Say) english(it.res, *it.args) else it }.toTypedArray())

    // (After the words above: this runs on another thread at once and needs them.)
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

    // ---------------------------------------------------------------- before it starts

    /** Why it can't start now; null: it can. */
    fun cannot(): Int? = when {
        c.recorder.state.value != null -> R.string.ck_no_recording
        c.tvTest.state.value.running || c.fileScanner.progress.value.running -> R.string.ck_no_busy
        lowBattery() -> R.string.ck_no_battery
        hot() -> R.string.ck_no_hot
        else -> null
    }
    private fun lowBattery(): Boolean = !c.isTvBox && runCatching { val b = context.getSystemService(BatteryManager::class.java); b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) in 1..14 && !b.isCharging }.getOrDefault(false)
    private fun hot(): Boolean = Build.VERSION.SDK_INT >= 29 && runCatching { context.getSystemService(PowerManager::class.java).currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE }.getOrDefault(false)

    // ---------------------------------------------------------------- the test

    /** From the page only (main thread). */
    fun start(vm: PlayerViewModel, full: Boolean, channels: List<TvChannel>, shoot: Boolean) {
        if (running || cannot() != null) return
        // Said before anything else happens: from here on it runs, whatever goes wrong.
        this.full = full; stopping = null; refused = false; leftApp = false; _progress.value = CheckProgress("", 0, 1); open.value = false
        job = c.appScope.launch(Dispatchers.Main, kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            val began = System.currentTimeMillis(); var before: PlayerViewModel.Before? = null; val tv = c.tv.state.value
            try {
                before = vm.beforeCheck(); walker.opened = ::listen; listen()
                withContext(Dispatchers.IO) { runCatching { dir.deleteRecursively(); pictures.mkdirs() } }
                _run.value = CheckRun(began, com.israeliradio.app.BuildConfig.VERSION_NAME, full)
                Diag.log("check", "test of this device started (${if (full) "full" else "quick"}, ${channels.size} channels)")
                // (Where you are in a file of yours is saved when it pauses: that still counts.)
                runCatching { c.tv.stop() }; if (vm.ui.value.wantsToPlay) vm.togglePlay(); delay(1_000)
                runCatching { c.localFiles.load() } // (Their names are to be covered.)
                Quiet.on = true; delay(2_500) // (The song you were listening to is written down in this time.)
                // A sheet lets fingers through from the moment it opens.
                val guard = c.appScope.launch(Dispatchers.Main) { while (true) { runCatching { walker.still() }; delay(16) } }
                try { Work(vm, channels.take(3), shoot).all() } finally { guard.cancel() }
            } catch (e: CancellationException) {
                if (stopping == null) stopping = Say(R.string.ck_stop_you)
            } catch (e: Throwable) {
                Diag.log("error", "device test: $e"); stopping = Say(R.string.ck_stop_error, e.javaClass.simpleName)
            } finally {
                withContext(kotlinx.coroutines.NonCancellable) { try { ended(vm, began, before, tv, channels.isNotEmpty()) } finally { Quiet.on = false; _progress.value = null; open.value = true } }
            }
        }
    }

    /** Everything as it was. */
    private suspend fun ended(vm: PlayerViewModel, began: Long, before: PlayerViewModel.Before?, tv: com.israeliradio.app.tv.TvState, tvPlayed: Boolean) {
        // (First of all: should Android close the app now, it didn't die in the middle of a step.)
        keep { it.copy(now = null, nowEn = null, finished = true) }
        for (i in 0 until 4) if (walker.covered) runCatching { walker.back() }
        yourBack.remove(); walker.opened = {}
        runCatching { c.tv.stop() }; runCatching { if (vm.ui.value.wantsToPlay) vm.togglePlay() }
        // Until the last of what it set off has asked whether to save.
        delay(1_500); Quiet.on = false
        if (before != null) runCatching { vm.afterCheck(before) }
        // The channel goes on too, after a pause like the ones between channels; not when a channel refused, and never out of sight.
        if (tv.channel != null && tv.wantsToPlay && !tv.gaveUp && !refused && (!leftApp || tv.soundOnly && !c.isTvBox)) c.appScope.launch(Dispatchers.Main) {
            if (tvPlayed) delay(10_000)
            if (c.tv.state.value.channel == null && !c.isRadioPlaying() && !running && (tv.soundOnly || inSight())) c.tv.play(tv.channel, tv.source, tv.soundOnly)
        }
        val s = stopping
        keep { it.copy(now = null, nowEn = null, finished = true, stopped = s?.here(), stoppedEn = s?.english(), seconds = ((System.currentTimeMillis() - began) / 1000).toInt()) }
        Diag.log("check", "test ended: ${_run.value?.count(Verdict.PROBLEM)} problems" + (s?.english()?.let { ", early: $it" } ?: ""))
    }
    private fun inSight() = (activity as? androidx.lifecycle.LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) == true
    private var refused = false; private var leftApp = false

    fun stop() { stopping = Say(R.string.ck_stop_you); job?.cancel() }
    /** The app is left while it runs. */
    fun left() { if (running) { leftApp = true; stopping = Say(R.string.ck_stop_left); job?.cancel() } }

    private suspend fun keep(change: (CheckRun) -> CheckRun) {
        val r = change(_run.value ?: return); _run.value = r
        withContext(Dispatchers.IO) { runCatching { dir.mkdirs(); val t = File(dir, "run.tmp"); java.io.FileOutputStream(t).use { it.write(json.encodeToString(CheckRun.serializer(), r).toByteArray()); it.fd.sync() }; t.renameTo(file) } }
    }

    // ---------------------------------------------------------------- pictures and the report

    fun picture(name: String): File = File(pictures, name)
    /** You took a picture out. */
    fun drop(name: String) { c.appScope.launch(Dispatchers.Main) { withContext(Dispatchers.IO) { picture(name).delete() }; keep { r -> r.copy(results = r.results.map { if (it.picture == name) it.copy(picture = null) else it }) } } }
    fun forget() { c.appScope.launch(Dispatchers.Main) { withContext(Dispatchers.IO) { dir.deleteRecursively() }; _run.value = null } }

    /** One file with everything: the results, the pictures that are left, and the diagnostic report. */
    suspend fun pack(vm: PlayerViewModel): File = withContext(Dispatchers.IO) {
        val r = _run.value ?: error("no test"); val diag = runCatching { vm.buildReport() }.getOrNull()
        val reports = File(context.cacheDir, "reports").apply { mkdirs() }; val stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))
        val out = File(reports, "OnAir-test-${r.version}-$stamp.zip")
        java.util.zip.ZipOutputStream(out.outputStream().buffered()).use { z ->
            fun put(name: String, bytes: ByteArray) { z.putNextEntry(java.util.zip.ZipEntry(name)); z.write(bytes); z.closeEntry() }
            put("test.txt", CheckReport.text(r, device(), Diag::scrubAll).toByteArray())
            for (p in r.results.mapNotNull { it.picture }) picture(p).takeIf { it.exists() }?.let { put("pictures/$p", it.readBytes()) }
            if (diag != null) { put("diagnostics.txt", diag.readBytes()); diag.delete() }
        }
        out
    }
    private fun device() = "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})" + if (c.isTvBox) " · TV" else ""

    // ----------------------------------------------------------------

    private inner class Work(val vm: PlayerViewModel, val channels: List<TvChannel>, val shoot: Boolean) {
        private val a get() = activity ?: throw CancellationException("no screen")
        private val density get() = a.resources.displayMetrics.density
        private var at = 0; private var shots = 0
        private val pages = if (c.isTvBox) boxPages() else phonePages()
        private val stations = pickStations()
        private val total = 2 + stations.size + maxOf(1, channels.size) + pages.size + playerPages().size + if (full) pages.size + 1 else 0
        private lateinit var private: PrivateWords
        /** Everything the app itself says, in the language it is in. */
        private val app: Set<String> = buildSet {
            val r = a.resources; val base = R.string.cancel and 0xffff.inv(); var gone = 0; var i = 0
            while (gone < 50 && i < 6_000) { val t = runCatching { r.getString(base + i) }.getOrNull(); if (t == null) gone++ else { gone = 0; if (t.isNotBlank()) add(t.trim()) }; i++ }
        }

        suspend fun all() {
            private = withContext(Dispatchers.Default) {
                val u = c.user.state.value; val lists = c.tvChannels.lists.value
                val files = c.localFiles.files.value; val mine = { x: Station -> x.kind == LocalFiles.KIND || x.kind == "recording" || x.id.startsWith(LocalFiles.PREFIX) }
                val known = (c.catalog.stations + (u.favorites + u.recents + u.myStreams).filterNot(mine)).flatMapTo(HashSet()) { listOfNotNull(it.name, it.nameHe) }
                val own = files.flatMap { listOf(it.title, it.name) + it.folder.split('/') } + (u.favorites + u.recents).filter(mine).map { it.name } + u.savedSongs.mapNotNull { it.stationName }.filter { it !in known } + runCatching { c.recorder.list().map { it.name } }.getOrDefault(emptyList())
                PrivateWords((lists.mapNotNull { it.url } + lists.flatMap { l -> l.guides + l.channels.flatMap { x -> x.sources.map { it.url } } } + (u.myStreams + u.favorites + u.recents).filter { x -> x.id.startsWith("custom:") || u.myStreams.any { it.id == x.id } }.flatMap { it.streams }).mapNotNull { runCatching { android.net.Uri.parse(it).host }.getOrNull() }.distinct(), own + lists.map { it.name }, known + app)
            }
            a.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            try {
                step(Say(R.string.ck_device)) { deviceItself() }
                step(Say(R.string.ck_internet)) { internet() }
                for ((i, s) in stations.withIndex()) step(Say(R.string.ck_station_fmt, s.displayName(hebrew()))) { radio(s, last = i == stations.lastIndex) }
                for (p in playerPages()) if (p.sheet && Build.VERSION.SDK_INT < 29) skip(p.title, Say(R.string.ck_old_android)) else step(p.title) { page(p) }
                leavePlayer()
                tv()
                goHome()
                val before = memory()
                for (p in pages) step(p.title) { page(p) }
                if (full) {
                    for (p in pages) step(Say(R.string.ck_again_fmt, p.title)) { page(p, again = true) }
                    step(Say(R.string.ck_memory)) { grown(before) }
                }
                goHome()
            } finally { activity?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }

        private fun hebrew() = a.resources.configuration.locales[0].language in setOf("he", "iw")

        /** What a step found. */
        private inner class Found(val verdict: Verdict, val say: Say? = null, val details: String = "", val shot: Boolean = false)
        private fun fine(details: String = "", shot: Boolean = false) = Found(Verdict.OK, null, details, shot)

        private suspend fun step(title: Say, work: suspend () -> Found) {
            // Never on when the device suffers.
            if (lowBattery()) { stopping = Say(R.string.ck_no_battery); throw CancellationException() }
            if (hot()) { stopping = Say(R.string.ck_no_hot); throw CancellationException() }
            a.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) // (Again: Android can make the screen anew in between.)
            val name = title.here(); val en = title.english(); at++
            _progress.value = CheckProgress(name, minOf(at, total), total); listen(); keep { it.copy(now = name, nowEn = en) }
            val f = try { work() } catch (e: CancellationException) { throw e } catch (e: Throwable) { Diag.log("check", "$en: $e"); Found(Verdict.UNSURE, Say(R.string.ck_broke), e.javaClass.simpleName) }
            val pic = if (f.shot && shoot) try { shot(en) } catch (e: CancellationException) { throw e } catch (e: Throwable) { Diag.log("check", "no picture: ${e.javaClass.simpleName}"); null } else null
            keep { it.copy(now = null, nowEn = null, results = it.results + CheckResult(name, en, f.verdict, f.say?.here().orEmpty(), f.say?.english().orEmpty(), f.details, pic)) }
        }
        private suspend fun skip(title: Say, why: Say) { at++; keep { it.copy(results = it.results + CheckResult(title.here(), title.english(), Verdict.SKIPPED, why.here(), why.english())) } }

        private suspend fun shot(name: String): String? {
            shooting.value = true; delay(120)
            val b: Bitmap = try { walker.picture(private) } finally { shooting.value = false } ?: return null
            val n = "%02d_%s_%s.jpg".format(Locale.ROOT, ++shots, name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_').take(40).ifEmpty { "screen" }, (_run.value?.startedAt ?: 0) / 1_000 % 100_000)
            return withContext(Dispatchers.IO) { runCatching { pictures.mkdirs(); picture(n).outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 82, it) }; n }.getOrNull() }
        }

        // ---- the device and the internet

        private fun deviceItself(): Found {
            val m = android.app.ActivityManager.MemoryInfo().also { context.getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(it) }
            val free = android.os.StatFs(context.filesDir.path).availableBytes / 1_000_000
            fun hw(mime: String) = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { i -> !i.isEncoder && i.supportedTypes.any { it.equals(mime, true) } && (Build.VERSION.SDK_INT < 29 || i.isHardwareAccelerated) } }.getOrDefault(false)
            val d = @Suppress("DEPRECATION") a.windowManager.defaultDisplay; val mode = d.mode
            val video = listOf("H.264" to "video/avc", "H.265" to "video/hevc", "AV1" to "video/av01", "MPEG-2" to "video/mpeg2").joinToString { (n, t) -> "$n ${if (Build.VERSION.SDK_INT < 29) "?" else if (hw(t)) "chip" else "no chip"}" }
            val u = c.user.state.value; val tp = c.tvChannels.prefs.value
            val state = "language ${a.resources.configuration.locales[0].language}, theme ${c.user.look.value}, player ${c.user.playerLayout.value}, moving picture ${c.user.visualizer.value} (last: ${com.israeliradio.app.viz.Painter.lately.ifEmpty { "-" }}; not working here: ${com.israeliradio.app.ui.VizMarker.broken(context).joinToString().ifEmpty { "none" }}), song search ${c.user.songIdMode.value}, quality ${c.user.quality.value}; ${u.favorites.size} favorites, ${u.myStreams.size} own stations, ${u.savedSongs.size} saved songs, ${c.localFiles.files.value.size} files; TV tab ${if (c.user.tvTab.value) "on" else "off"}, ${c.tvChannels.lists.value.size} lists, ${c.tvChannels.channels.value.size} channels, ${tp.favorites.size} TV favorites, order ${tp.sorting}, sound with the screen off ${if (tp.screenOffSound) "on" else "off"}"
            val details = "$state; ${m.totalMem / 1_000_000} MB memory, ${m.availMem / 1_000_000} free, app may use ${Runtime.getRuntime().maxMemory() / 1_000_000}; storage free $free MB; screen ${mode.physicalWidth}×${mode.physicalHeight} at ${"%.1f".format(Locale.ROOT, mode.refreshRate)} Hz, density $density, text ${a.resources.configuration.fontScale}; $video; sound to ${c.outputs.output.value.key.substringBefore(':')}; notifications ${if (androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) "on" else "off"}"
            return when { free < 200 -> Found(Verdict.PROBLEM, Say(R.string.ck_storage_fmt, free), details); m.lowMemory -> Found(Verdict.PROBLEM, Say(R.string.ck_low_memory), details); !hw("video/avc") -> Found(Verdict.PROBLEM, Say(R.string.ck_no_chip), details); else -> fine(details) }
        }

        private suspend fun internet(): Found {
            val cm = context.getSystemService(ConnectivityManager::class.java); val n = cm.getNetworkCapabilities(cm.activeNetwork)
            val kind = when { n == null -> "none"; n.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "cable"; n.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"; n.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile data"; else -> "other" }
            if (n == null) return Found(Verdict.PROBLEM, Say(R.string.ck_no_internet), kind)
            val from = System.currentTimeMillis()
            val list = withContext(Dispatchers.IO) { runCatching { c.directory.search("jazz") } }; val ms = System.currentTimeMillis() - from
            val details = "$kind, about ${n.linkDownstreamBandwidthKbps / 1000} Mbps by Android's estimate, VPN ${if (n.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) "yes" else "no"}; station directory: ${list.getOrNull()?.size ?: "no answer"} in $ms ms"
            val vpn = n.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            return if (list.getOrNull().isNullOrEmpty()) Found(Verdict.PROBLEM, Say(R.string.ck_directory), details) else if (ms > 8_000) Found(Verdict.PROBLEM, Say(R.string.ck_slow_fmt, ms / 1000), details)
            // (Only told: many people have one on, and it seldom does harm.)
            else if (vpn) Found(Verdict.OK, Say(R.string.ck_vpn), details) else fine(details)
        }

        // ---- radio

        private fun pickStations(): List<Station> {
            val u = c.user.state.value
            return ((u.favorites + u.recents).filter { it.kind != LocalFiles.KIND && !it.id.startsWith(LocalFiles.PREFIX) && it.streams.isNotEmpty() && it.streams.first().startsWith("http") } + c.catalog.stations.filter { it.streams.isNotEmpty() }).distinctBy { it.id }.take(if (full) 3 else 1)
        }
        private fun ui() = vm.ui.value
        private val samples = FloatArray(2_048)
        /** Something can be heard in what the player hands out (not whether the speaker is on). */
        private fun loud() = c.audioTap.recent(samples, .1) && samples.any { kotlin.math.abs(it) > .004f }

        private suspend fun radio(s: Station, last: Boolean): Found {
            val from = System.currentTimeMillis(); vm.play(s)
            if (!walker.wait(20_000) { ui().station?.id == s.id && ui().playing && !ui().buffering }) return Found(Verdict.PROBLEM, Say(if (ui().error != null) R.string.ck_radio_error else R.string.ck_radio_silent), "after 20 s; ${ui().error ?: "loading"}", shot = true)
            val start = System.currentTimeMillis() - from; val end = System.currentTimeMillis() + if (full) 60_000 else 12_000
            var waits = 0; var was = false; var loud = false
            while (System.currentTimeMillis() < end) { val b = ui().buffering; if (b && !was) waits++; was = b; if (loud()) loud = true; delay(200) }
            // Pause and go on.
            vm.togglePlay(); val paused = walker.wait(3_000) { !ui().playing }; delay(700); vm.togglePlay(); val on = walker.wait(12_000) { ui().playing && !ui().buffering }
            val i = c.streamInfo.value; val details = "started in $start ms; ${i?.summary ?: "format unknown"}; stopped to load $waits×; dropouts ${i?.dropouts ?: 0}; reconnects ${i?.reconnects ?: 0}; pause ${if (paused) "ok" else "NOT"}, on again ${if (on) "ok" else "NOT"}"
            val f = when {
                !paused || !on -> Found(Verdict.PROBLEM, Say(R.string.ck_radio_pause), details, last)
                waits > 1 -> Found(Verdict.PROBLEM, Say(R.string.ck_radio_waits_fmt, waits), details, last)
                start > 10_000 -> Found(Verdict.PROBLEM, Say(R.string.ck_radio_slow_fmt, start / 1000), details, last)
                !loud -> Found(Verdict.UNSURE, Say(R.string.ck_radio_quiet), details, last)
                else -> fine(details, last)
            }
            if (!last) { vm.togglePlay(); delay(500) }
            return f
        }

        // ---- TV

        private suspend fun tv() {
            if (!c.isTvBox && !c.user.tvTab.value) { skip(Say(R.string.ck_tv), Say(R.string.ck_tv_off)); return }
            if (channels.isEmpty()) { skip(Say(R.string.ck_tv), Say(if (c.tvChannels.channels.value.isEmpty()) R.string.ck_tv_none else R.string.ck_tv_not_picked)); return }
            var no = false
            for ((i, ch) in channels.withIndex()) {
                val title = Say(R.string.ck_channel_fmt, ch.displayName(hebrew()))
                if (no) { skip(title, Say(R.string.ck_tv_after_refusal)); continue }
                step(title) {
                    // (Services count connections: the one before is really gone by then.)
                    if (i > 0) delay(10_000)
                    channel(ch).also { no = c.tv.state.value.refused; if (no) refused = true }
                }
                c.tv.stop()
            }
        }

        @androidx.annotation.OptIn(UnstableApi::class)
        private suspend fun channel(ch: TvChannel): Found {
            val from = System.currentTimeMillis()
            // One link, the one the channel opens with: another one is never tried.
            c.tv.play(ch.copy(sources = listOfNotNull(ch.sources.getOrNull(c.tvChannels.opens(ch)) ?: ch.sources.firstOrNull())), 0, false); vm.openTv(); delay(600); listen()
            val st = { c.tv.state.value }
            walker.wait(25_000) { st().gaveUp || st().picture && st().playing }
            if (st().refused) return Found(Verdict.PROBLEM, Say(R.string.ck_tv_refused), "refused by the channel; nothing more was tried", true)
            if (!st().picture) return Found(Verdict.PROBLEM, Say(R.string.ck_tv_dark), "no picture after ${(System.currentTimeMillis() - from) / 1000} s", true)
            val start = System.currentTimeMillis() - from; val radioOff = !c.isRadioPlaying()
            var waits = 0; var was = false; var frames = 0; var seconds = 0.0; var still = 0; var worst = 0
            val end = System.currentTimeMillis() + if (full) 60_000 else 15_000
            var last = shown(); var lastAt = System.currentTimeMillis()
            while (System.currentTimeMillis() < end && !st().gaveUp) {
                delay(250); if (seconds < 6) listen(); val b = st().buffering; if (b && !was) waits++; was = b
                val t = System.currentTimeMillis(); if (t - lastAt >= 1_000) { val n = shown(); if (n != null && last != null) { val d = (n - last!!).coerceAtLeast(0); frames += d; seconds += (t - lastAt) / 1000.0; if (d == 0) { still++; worst = maxOf(worst, still) } else still = 0 }; last = n; lastAt = t }
            }
            // A sharper picture may still be on its way.
            val soft = { val m = a.windowManager.defaultDisplay.let { @Suppress("DEPRECATION") it.mode }; st().chosenHeight == null && !st().soundOnly && tooSoft(st().videoHeight, st().heights, minOf(m.physicalWidth, m.physicalHeight)) }
            if (soft()) walker.wait(20_000) { st().gaveUp || !soft() }
            val fps = if (seconds > 0) frames / seconds else null; val i = c.tv.info.value
            val screen = a.windowManager.defaultDisplay.let { @Suppress("DEPRECATION") it.mode }.let { minOf(it.physicalWidth, it.physicalHeight) }; val best = bestFor(st().heights, screen)
            val slow = i?.health == com.israeliradio.app.tv.TvStreamInfo.Health.WEAK && i.reason == com.israeliradio.app.tv.TvStreamInfo.Reason.SLOW_CONNECTION
            val details = "picture after $start ms; ${st().videoWidth}×${st().videoHeight} of ${st().heights.joinToString("/").ifEmpty { "one size" }}; connection measured ${i?.connection?.let { "%.1f Mbps".format(Locale.ROOT, it / 1e6) } ?: "?"}; ${fps?.let { "%.1f".format(Locale.ROOT, it) } ?: "?"} pictures a second${i?.fps?.let { " (the channel sends ${"%.0f".format(Locale.ROOT, it)})" } ?: ""}; ${i?.videoFormat ?: "?"} on ${when (i?.hardware) { true -> "the chip"; false -> "the processor"; else -> "?" }}; skipped ${i?.skipped ?: 0}; stopped to load $waits×; longest still $worst s; radio ${if (radioOff) "silent" else "STILL ON"}"
            return when {
                st().refused -> Found(Verdict.PROBLEM, Say(R.string.ck_tv_refused), details, true)
                st().gaveUp -> Found(Verdict.PROBLEM, Say(R.string.ck_tv_stopped), details, true)
                !radioOff -> Found(Verdict.PROBLEM, Say(R.string.ck_tv_radio), details, true)
                worst >= 3 -> Found(Verdict.PROBLEM, Say(R.string.ck_tv_froze_fmt, worst), details, true)
                waits > 1 -> Found(Verdict.PROBLEM, Say(R.string.ck_tv_waits_fmt, waits), details, true)
                start > 12_000 -> Found(Verdict.PROBLEM, Say(R.string.ck_tv_slow_fmt, start / 1000), details, true)
                slow -> Found(Verdict.PROBLEM, Say(R.string.ck_tv_slow_net), details, true)
                best != null && soft() -> Found(Verdict.PROBLEM, Say(R.string.ck_tv_soft_fmt, st().videoHeight, best), details, true)
                // (A web page counts no pictures; its own player says whether it goes on, and stops were counted above.)
                st().web != null -> fine(details, true)
                fps == null -> Found(Verdict.UNSURE, Say(R.string.ck_tv_unsure), details, true)
                else -> fine(details, true)
            }
        }
        @androidx.annotation.OptIn(UnstableApi::class)
        private fun shown(): Int? = (c.tv.player.value as? ExoPlayer)?.videoDecoderCounters?.let { it.ensureUpdated(); it.renderedOutputBufferCount }

        // ---- the pages

        /** How to get to a page from Home (or, in the player, from the player), and words that must be on it. */
        private inner class Page(val title: Say, val path: List<Int>, val expect: Int? = null, val shot: Boolean = true, val inPlayer: Boolean = false, /** opens over the app, in a window of its own */ val sheet: Boolean = false)
        private fun p(vararg path: Int, title: Say = Say(path.last()), expect: Int? = null, shot: Boolean = true) = Page(title, path.toList(), expect, shot)

        private fun phonePages(): List<Page> {
            val home = R.string.tab_home; val set = R.string.tab_settings; val media = R.string.tab_media; val tvOn = c.user.tvTab.value; val any = c.tvChannels.channels.value.isNotEmpty()
            // (The word is there twice: as a tab, and as a place in the settings.)
            val tvSet = R.string.set_tv_about
            // (Songs of your own files are on these two, by their names.)
            val ownFiles = c.localFiles.files.value.isNotEmpty()
            return listOfNotNull(
                p(home, expect = R.string.tab_settings), p(home, R.string.search_word, expect = R.string.search_every), p(R.string.tab_radio, expect = R.string.countries), p(R.string.tab_radio, R.string.tab_guide, title = Say(R.string.ck_radio_guide)),
                if (tvOn) p(R.string.tab_tv, expect = R.string.tab_tv) else null,
                if (tvOn && c.tvChannels.channels.value.isNotEmpty()) p(R.string.tab_tv, R.string.tab_guide, title = Say(R.string.tv_guide)) else null,
                p(media, expect = R.string.my_files), p(media, R.string.my_files, shot = false), p(media, R.string.recordings, shot = false), p(media, R.string.my_songs, shot = !ownFiles), p(media, R.string.my_songs, R.string.songs_heard_short, title = Say(R.string.my_listening), shot = !ownFiles), p(media, R.string.my_songs, R.string.songs_artists_short, title = Say(R.string.followed_artists)),
                p(home, set, expect = R.string.set_player), p(home, set, R.string.set_player), p(home, set, R.string.set_player, R.string.player_look), p(home, set, R.string.set_look, expect = R.string.set_home), p(home, set, R.string.set_look, R.string.set_home), p(home, set, R.string.set_car), p(home, set, R.string.set_backup, expect = R.string.backup_save), p(home, set, R.string.set_backup, R.string.help_wrong, expect = R.string.ck_title), p(home, set, R.string.set_backup, R.string.about_onair),
                p(home, set, tvSet, title = Say(R.string.tv_settings), expect = R.string.channel_lists), if (any) p(home, set, tvSet, R.string.watching) else null, if (any) p(home, set, tvSet, R.string.arrange_channels) else null,
                // (Names of your files, lists and guides are on these: they are opened, and no picture is taken.)
                p(home, set, tvSet, R.string.channel_lists, shot = false),
            )
        }
        private fun boxPages(): List<Page> {
            val set = R.string.tab_settings; val tvSet = R.string.set_tv_about; val tv = R.string.tab_tv; val any = c.tvChannels.channels.value.isNotEmpty()
            return listOfNotNull(
                p(R.string.tab_home), p(R.string.tab_radio), p(tv), if (any) p(tv, R.string.by_country) else null, if (any) p(tv, R.string.by_category) else null, if (any) p(tv, R.string.tab_guide, title = Say(R.string.tv_guide)) else null, p(R.string.tab_media), p(R.string.search_word),
                p(set, expect = R.string.set_player), p(set, R.string.set_player), p(set, tvSet, title = Say(R.string.tv_settings)), p(set, R.string.language_title), p(set, R.string.set_backup, expect = R.string.backup_save),
            )
        }
        private fun playerPages(): List<Page> = if (stations.isEmpty()) emptyList() else if (c.isTvBox) listOf(Page(Say(R.string.ck_player), emptyList(), R.string.ptab_song, inPlayer = true)) else listOf(
            Page(Say(R.string.ck_player), emptyList(), R.string.ptab_song, inPlayer = true), Page(Say(R.string.lyrics), listOf(R.string.lyrics), inPlayer = true),
            Page(Say(R.string.ck_more), listOf(R.string.ptab_song, R.string.player_options), R.string.eq_title, inPlayer = true, sheet = true), Page(Say(R.string.player_look), listOf(R.string.player_options, R.string.player_look), R.string.pic_row, inPlayer = true, sheet = true),
            Page(Say(R.string.eq_title), listOf(R.string.player_options, R.string.eq_title), R.string.eq_desc, inPlayer = true, sheet = true), Page(Say(R.string.info_title), listOf(R.string.player_options, R.string.info_title), R.string.tap_line, inPlayer = true, sheet = true),
        )

        private var frames = 0; private var slow = 0; private var longest = 0L
        private val metrics = Window.OnFrameMetricsAvailableListener { _, m, _ -> val ms = m.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000; frames++; if (ms > 50) slow++; if (ms > longest) longest = ms }

        private suspend fun page(p: Page, again: Boolean = false): Found {
            if (p.inPlayer) { if (!openPlayer()) return Found(Verdict.PROBLEM, Say(R.string.ck_page_lost_fmt, Say(R.string.open_player)), "", true) } else { up(); goHome() }
            frames = 0; slow = 0; longest = 0; val w = a.window; val h = android.os.Handler(android.os.Looper.getMainLooper())
            runCatching { w.addOnFrameMetricsAvailableListener(metrics, h) }
            try {
                val from = System.currentTimeMillis()
                // (A tab opens where it was left; pressed once more it shows its first page.)
                if (!c.isTvBox && !p.inPlayer && p.path[0] != R.string.tab_home) { walker.press(word(p.path[0]), menu = true); delay(250) }
                for ((i, x) in p.path.withIndex()) { if (walker.press(word(x), menu = i == 0 && !p.inPlayer, first = p.inPlayer)) deep = i else return Found(Verdict.PROBLEM, Say(R.string.ck_page_lost_fmt, Say(x)), "\"${english(x)}\" not found", true); delay(120) }
                walker.still(); val calm = walker.settle(if (again) 1_500 else 3_500); val took = System.currentTimeMillis() - from
                val here = p.expect == null || walker.wait(2_500) { walker.shows(word(p.expect)) }
                val f = walker.facts(density, private)
                // On a TV the remote must be somewhere, also after a few presses.
                var lost = false; val stood = ArrayList<String>()
                if (c.isTvBox && !again) for (k in listOf(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP)) { walker.key(k); if (!walker.wait(1_200) { walker.focused() != null }) lost = true else walker.focused()?.let { if (p.shot && !private.has(it)) stood += it.take(24) } }
                val details = "opened in $took ms, calm after $calm ms; $frames pictures drawn, $slow slow (over 50 ms), longest $longest ms; ${f.texts} texts, ${f.pressable} buttons, without a name ${f.nameless}, small ${f.small}; cut off ${f.cut.size}: ${(if (p.shot) f.cut else emptyList()).take(6).joinToString(" | ") { it.take(40) }.ifEmpty { "-" }}" + if (c.isTvBox && !again) "; remote on: ${stood.joinToString(" > ")}" else ""
                val ok = p.shot && !again; val short = ownCut(f.cut, app)
                return when {
                    !here -> Found(Verdict.PROBLEM, Say(R.string.ck_page_other_fmt, Say(p.expect!!)), details, p.shot)
                    f.texts == 0 -> Found(Verdict.PROBLEM, Say(R.string.ck_page_empty), details, p.shot)
                    lost -> Found(Verdict.PROBLEM, Say(R.string.ck_page_remote), details, p.shot)
                    longest > 1_500 -> Found(Verdict.PROBLEM, Say(R.string.ck_page_stuck_fmt, "%.1f".format(Locale.ROOT, longest / 1000.0)), details, ok)
                    f.nameless > 0 -> Found(Verdict.PROBLEM, Say(R.string.ck_page_nameless_fmt, f.nameless), details, ok)
                    short.isNotEmpty() -> Found(Verdict.PROBLEM, Say(R.string.ck_page_cut_fmt, short.size, short.first().take(40)), details, ok)
                    else -> fine(details, ok)
                }
            } finally { runCatching { w.removeOnFrameMetricsAvailableListener(metrics) } }
        }
        /** How many Backs lead from the last page to where it was opened from. (Phone: some places stay open for the next time.) */
        private var deep = 0
        private suspend fun up() { if (!c.isTvBox) repeat(deep) { walker.back() }; deep = 0 }

        /** The radio's player, with nothing over it. */
        private suspend fun openPlayer(): Boolean {
            val tab = word(R.string.ptab_song)
            for (i in 0 until 4) { for (k in 0 until 3) if (walker.covered) walker.back(); if (walker.find(tab) != null) return true; vm.showPlayer(); if (walker.wait(2_500) { walker.find(tab) != null }) { delay(400); return true } }
            return false
        }
        private suspend fun leavePlayer() { deep = 0; if (ui().wantsToPlay) vm.togglePlay(); for (i in 0 until 4) { if (walker.find(word(R.string.ptab_song)) == null) break; walker.back() } }

        /** Back to Home from anywhere, by the ways everybody has. */
        private suspend fun goHome() {
            val home = word(R.string.tab_home)
            for (i in 0 until 8) { if (walker.find(home) != null && walker.press(home, 500, menu = true)) { delay(200); return }; walker.back() }
        }

        private fun memory(): Long { Runtime.getRuntime().gc(); return android.os.Debug.getPss() / 1024 }
        private fun grown(before: Long): Found {
            val now = memory(); val d = "before $before MB, after two rounds $now MB"
            return if (now - before > 150 && now > before * 1.6) Found(Verdict.PROBLEM, Say(R.string.ck_grown_fmt, now - before), d) else fine(d)
        }
    }
}
