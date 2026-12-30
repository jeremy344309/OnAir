package com.israeliradio.app.web

import android.os.SystemClock
import com.israeliradio.app.R
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive

/** What the player shows of a channel that is a web page. */
data class WebShow(
    val step: Step = Step.OPENING,
    /** Why it ended or stopped, or null. */
    val why: Int? = null, val code: Int = 0,
    val muted: Boolean = false,
    /** Whether this device can silence every page, also one that doesn't say anything about its sound. */
    val canMute: Boolean = true,
    /** What the page says about its sound; null: it doesn't say. */
    val heard: Boolean? = null,
    /** The page as its website shows it, to be used by hand. */
    val original: Boolean = false,
    /** The app turned to the website's own view because it found no player there. */
    val byItself: Boolean = false,
    val width: Int = 0, val height: Int = 0,
) { enum class Step { OPENING, WAITING, SHOWN, RECONNECTING, PAUSED, FAILED } }

/** The device's own browser, holding one page (Android's WebView, Microsoft's WebView2). Everything on the screen's thread. */
interface WebPane {
    /** False: it can't silence a page as a whole. */
    val mutes: Boolean
    /** Opens [url]; [script] runs in it and in its frames before their own begins. [sample]: the page itself, instead of the internet. */
    fun load(url: String, script: String, sample: ByteArray?)
    fun ask(js: String, then: (String?) -> Unit = {})
    fun mute(on: Boolean)
    /** The picture alone (the page is higher than its window), or the page as it is. */
    fun clean(on: Boolean, /** nobody pressed for it: the keys stay where they are */ byItself: Boolean = false)
    /** Out of the website's own full screen; false: it wasn't in it. */
    fun leaveFull(): Boolean
    fun close()
}

/** What the browser tells the player. */
interface WebEvents {
    /** Whether the page itself may go there. */
    fun mayGo(url: String): Boolean
    fun begun()
    fun done()
    fun failed(why: Int, code: Int = 0)
    /** A frame of the page wasn't given: its path and the answer. */
    fun frameRefused(path: String, code: Int)
    /** The window it stood in is gone, and the page with it. */
    fun lost() {}
}

/** When the player is shown, or given up. A page that can't tell whether its video moves is left alone once it is on the screen. */
object PlaybackGate {
    enum class Action { WAIT, OPEN, TIMEOUT }

    fun decide(waited: Long, playing: Boolean, paused: Boolean, shown: Boolean, frame: Boolean, asking: Boolean, requests: Int): Action = when {
        shown || paused || asking -> Action.WAIT
        playing -> if (waited > 18_000) Action.TIMEOUT else Action.WAIT
        frame && requests < 3 -> Action.OPEN
        else -> if (waited > (if (frame) 12_000 else 30_000)) Action.TIMEOUT else Action.WAIT
    }
}

/** No page is laid out narrower than this (in the pages' own pixels): a smaller picture is drawn smaller. */
const val PAGE_WIDTH = 360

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

/**
 * Plays the video of one web page, by the website's own player. It never holds two pages, takes nothing out of them,
 * and writes down nowhere what was opened. The same on every device; [browser] is the device's own part.
 */
class WebPlayer(private val scope: CoroutineScope, private val script: String, private val browser: (WebEvents) -> WebPane) {
    private val _state = MutableStateFlow(WebShow()); val state: StateFlow<WebShow> = _state
    private val _pane = MutableStateFlow<WebPane?>(null)
    /** The page that is open, for the screen that shows it. */
    val pane: StateFlow<WebPane?> = _pane
    private var watch: Job? = null
    private var url = ""; private var page = WebPage(); private var sample: ByteArray? = null; private var volume = 1f

    @Volatile private var loaded = false; @Volatile private var ready = false; private var shown = false; private var paused = false; /** you pressed Pause before the picture came: nothing begins until you say so */ private var held = false; private var asking = false; private var askedAt = 0L
    private var requests = 0; private var tries = 0; private var lastSeq = -1; private var moves = 0; private var lastMove = 0L; private var lastOpen = -1L; private var canOpen = false; private var lastAsk = 0L
    private var said = "waiting"; private var frameCode = 0; private var soundAt = 0L; private var retried = false; private var steadySince = 0L; private var errorSince = 0L; private var startedAt = 0L; @Volatile private var loadedAt = 0L

    private fun now() = SystemClock.elapsedRealtime()
    private inline fun set(block: (WebShow) -> WebShow) { _state.value = block(_state.value) }

    fun open(url: String, page: WebPage, muted: Boolean) { this.url = url; this.page = page; sample = null; tries = 0; _state.value = WebShow(muted = muted); load() }
    /** The app's own page with a moving picture and a soft beep: nothing goes online. */
    fun openSample(film: ByteArray, muted: Boolean) { url = SAMPLE; page = WebPage(); sample = film; tries = 0; _state.value = WebShow(muted = muted); load() }

    private fun load() {
        drop(); tries++; steadySince = 0; errorSince = 0; startedAt = now(); lastAsk = 0
        loaded = false; ready = false; shown = false; paused = false; held = false; asking = false; requests = 0; lastSeq = -1; moves = 0; lastMove = now(); lastOpen = -1; canOpen = false; said = "waiting"; frameCode = 0; retried = false
        set { WebShow(muted = it.muted) }
        val ears = Ears(); val p = try { browser(ears) } catch (e: Throwable) { fail(if (e is NoBrowser) e.why else R.string.web_no_webview); return }
        ears.of = p; _pane.value = p; set { it.copy(canMute = p.mutes) }
        // (Silent until its picture is there: no noise while the page builds itself.)
        p.mute(true)
        val own = JsonObject(mapOf("sites" to JsonArray(WebRules.sites(url, page).ifEmpty { listOf(SAMPLE_SITE) }.map(::JsonPrimitive)), "frame" to JsonPrimitive(page.frame), "any" to JsonPrimitive(sample == null))).toString()
        watch = scope.launch { delay(350); while (_pane.value === p) { look(); delay(400) } }
        runCatching { p.load(url, script.replace("__OA_CONFIG__", own), sample) }.onFailure { fail(R.string.web_no_webview) }
    }

    /** The device has no browser that could do it, or an old one. */
    class NoBrowser(val why: Int) : Exception()

    private inner class Ears : WebEvents {
        var of: WebPane? = null
        private val mine get() = of != null && _pane.value === of
        override fun mayGo(url: String): Boolean = if (sample != null) url == SAMPLE else WebRules.mayGo(this@WebPlayer.url, page, url, opening = !ready && (!loaded || now() - loadedAt < 1_500) && now() - startedAt < 60_000)
        override fun begun() {
            if (!mine) return
            // The page starts over: so does what is known about it.
            loaded = false; canOpen = false; lastOpen = -1; if (shown && !ready) { shown = false; requests = 0; lastMove = now(); set { it.copy(step = WebShow.Step.OPENING, original = false, byItself = false) }; of?.clean(true) }
        }
        override fun done() { if (!mine) return; loaded = true; loadedAt = now(); if (!ready) lastMove = now()
            // A page that loaded itself anew hears again how things stand.
            if (shown || ready) { say("present"); say(if (_state.value.muted) "mute" else "sound"); if (volume < 1f) say("volume:$volume"); if (_state.value.original) say("bare") }
            if (held) say("pause") }
        override fun failed(why: Int, code: Int) { if (mine) fail(why, code) }
        override fun lost() { if (!mine) return; if (tries < 3 && sample == null) load() else fail(R.string.web_crashed) }
        override fun frameRefused(path: String, code: Int) { if (mine && page.frame.isNotEmpty() && path.removeSuffix("/") == page.frame) frameCode = code }
    }

    private fun say(what: String, then: (JsonObject?) -> Unit = {}) { val p = _pane.value ?: return
        p.ask("window.__oaWeb?window.__oaWeb('$what'):null") { r -> if (_pane.value === p) then(read(r)) } }
    private fun read(r: String?): JsonObject? = r?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }

    /** Every 0.4 seconds: what does the page say, and what is to be done. */
    private fun look() {
        val p = _pane.value ?: return
        // (Asked once at a time: a page that is busy isn't buried in questions.)
        if (now() - lastAsk > 3_000) { lastAsk = now(); p.ask("window.__oaWeb?window.__oaWeb():null") { r -> lastAsk = 0; if (_pane.value === p) told(read(r)) } }
        if (held) { lastMove = now(); return }
        val waited = now() - lastMove; val st = _state.value
        if (asking && now() - askedAt > 4_000) asking = false
        val frame = canOpen && lastOpen >= 0 && now() - lastOpen < 4_500
        // (A slow box may need long until the page is there: the wait for the player begins after that.)
        if (!loaded && !ready && !shown && now() - startedAt < 60_000 && waited > 20_000) lastMove = now() - 20_000
        if (ready && steadySince > 0 && now() - steadySince > 120_000) tries = 1
        // The website refused the player itself: said so, although its empty frame stands there.
        if (frameCode > 0 && !ready && !st.original && waited > 5_000) { fail(R.string.web_player_error, frameCode); return }
        // Its player is there and says itself that it can't play: no use in waiting for it.
        if (errorSince > 0 && now() - errorSince > 20_000 && !ready && !st.original) { fail(R.string.web_video_error); return }
        when (PlaybackGate.decide(waited, ready, paused, shown && !ready || st.original, frame, asking, requests)) {
            PlaybackGate.Action.OPEN -> openFrame()
            PlaybackGate.Action.TIMEOUT -> {
                if (ready && tries < 3 && sample == null) { load(); return }
                if (ready) { fail(R.string.web_stopped); return }
                // The page is there but its player wasn't found: it is shown as its website shows it, to press play there.
                if (loaded && sample == null && said != "error" && frameCode == 0) { original(true, byItself = true) }
                else { fail(if (said == "error") R.string.web_video_error else R.string.web_no_video); return }
            }
            PlaybackGate.Action.WAIT -> if (ready && !paused && !st.original && waited > 5_000) set { it.copy(step = WebShow.Step.RECONNECTING) } else if (!ready && !shown && !st.original && !asking && waited > 1_500 && st.step == WebShow.Step.OPENING) set { it.copy(step = WebShow.Step.WAITING) }
        }
    }

    /** The player's frame takes the whole picture. */
    private fun openFrame() {
        val p = _pane.value ?: return; asking = true; askedAt = now(); requests++
        p.ask("window.__oaWeb?window.__oaWeb('open'):null") { r -> if (_pane.value === p && asking) { asking = false; if (r == "true" && !held) present() } }
    }

    private fun present() { shown = true; lastMove = now(); setSound(_state.value.muted); set { it.copy(step = WebShow.Step.SHOWN) } }

    /** What the page says about itself. It is believed no more than any page: only known words and small numbers are used. */
    private fun told(s: JsonObject?) {
        fun word(k: String) = (s?.get(k) as? JsonPrimitive)?.contentOrNull
        fun yes(k: String) = (s?.get(k) as? JsonPrimitive)?.booleanOrNull
        fun num(k: String, max: Int) = (s?.get(k) as? JsonPrimitive)?.doubleOrNull?.takeIf { !it.isNaN() }?.coerceIn(0.0, max.toDouble())?.toInt() ?: 0
        if (held) return
        val p = word("phase")?.takeIf { it in PHASES } ?: return
        errorSince = if (p != "error") 0 else if (errorSince == 0L) now() else errorSince
        said = p; canOpen = yes("open") == true; if (canOpen) lastOpen = now()
        val w = num("w", 16_384); val h = num("h", 16_384); val n = num("seq", 1_000_000); val silent = yes("muted") ?: true
        if (ready && p == "paused") {
            if (!paused && now() - lastMove > 1_300) { paused = true; set { it.copy(step = WebShow.Step.PAUSED) } }
            return
        }
        if (paused && p != "paused") { paused = false; lastMove = now(); set { it.copy(step = WebShow.Step.SHOWN) } }
        if (p == "playing" && w > 0 && h > 0 && n != lastSeq) {
            lastSeq = n
            if (++moves >= 2) {
                if (steadySince == 0L || now() - lastMove > 5_000) steadySince = now()
                lastMove = now()
                if (!ready) { ready = true; if (_state.value.byItself) original(false); present() } else if (_state.value.step != WebShow.Step.SHOWN) set { it.copy(step = WebShow.Step.SHOWN, why = null) }
                set { it.copy(width = w, height = h, heard = if (silent && now() - soundAt < 2_500 && !it.muted) null else !silent) }
                // The page muted itself again: once more, and then its own button decides.
                if (silent && !_state.value.muted && !retried && now() - soundAt > 2_200) { retried = true; say("sound") }
            }
        } else if (!ready) set { it.copy(heard = null) }
    }

    fun setSound(muted: Boolean) { soundAt = now(); retried = false; set { it.copy(muted = muted) }; _pane.value?.mute(muted); say(if (muted) "mute" else "sound") }
    /** 0..1: of the page's own player (a computer's app has a volume of its own). */
    fun volume(v: Float) { volume = v.coerceIn(0f, 1f); say("volume:${"%.3f".format(java.util.Locale.ROOT, volume)}") }
    fun play() { lastMove = now(); if (held) { held = false; if (shown) { setSound(_state.value.muted); set { it.copy(step = WebShow.Step.SHOWN) } } else set { it.copy(step = WebShow.Step.OPENING) } }; say("play") }
    fun pause() { say("pause"); if (!ready && !_state.value.original) { held = true; _pane.value?.mute(true); set { it.copy(step = WebShow.Step.PAUSED) } } }

    /** The page as its website shows it, to press its own buttons; and back, without loading it again. */
    fun original(on: Boolean, byItself: Boolean = false) {
        val p = _pane.value ?: return
        if (_state.value.original == on) return
        if (!on) p.leaveFull()
        p.clean(!on, byItself); say(if (on) "bare" else "clean")
        if (on && (held || !shown && !ready)) { held = false; shown = true; setSound(_state.value.muted) }
        lastMove = now(); set { it.copy(original = on, byItself = on && byItself, step = if (paused) WebShow.Step.PAUSED else WebShow.Step.SHOWN) }
    }
    /** Back: first out of the site's own full screen. */
    fun leaveFull(): Boolean = _pane.value?.leaveFull() == true

    private fun fail(why: Int, code: Int = 0) { if (_state.value.step == WebShow.Step.FAILED) return; drop(); set { it.copy(step = WebShow.Step.FAILED, why = why, code = code, original = false) } }
    /** The page ends, and its sound with it. */
    private fun drop() { watch?.cancel(); watch = null; val p = _pane.value; _pane.value = null; p?.close() }
    fun close() { drop(); url = ""; page = WebPage(); sample = null; _state.value = WebShow() }

    companion object {
        const val SAMPLE_SITE = "https://offline.invalid"
        const val SAMPLE = "$SAMPLE_SITE/sample.html"
        private val PHASES = setOf("waiting", "buffering", "playing", "blocked", "error", "layout", "paused")
        /** Tests only: answers every request instead of the internet (null: an empty page). */
        @Volatile var testPages: ((String) -> Answer?)? = null
        class Answer(val body: ByteArray, val type: String = "text/html", val code: Int = 200)

        /** The app's own page with its film inside, so nothing has to be fetched. */
        fun sample(html: ByteArray, film: ByteArray): ByteArray = html.decodeToString().replace("$SAMPLE_SITE/sample.webm", "data:video/webm;base64," + java.util.Base64.getEncoder().encodeToString(film)).toByteArray()
    }
}
