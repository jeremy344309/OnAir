package com.israeliradio.app.web

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.israeliradio.app.Diag
import com.israeliradio.app.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** What the player's page shows. */
data class WebShow(
    val step: Step = Step.OPENING,
    /** Why it ended, or null. */
    val why: Int? = null, val code: Int = 0,
    val muted: Boolean = false,
    /** Whether this device can silence every page, also one that doesn't say anything about its sound. */
    val canMute: Boolean = true,
    /** What the page says about its sound; null: it doesn't say. */
    val heard: Boolean? = null,
    /** The page as its website shows it, to be used by hand. */
    val original: Boolean = false,
    /** Its player is on this website, which isn't allowed yet. */
    val asks: String? = null,
    val width: Int = 0, val height: Int = 0,
) { enum class Step { OPENING, WAITING, OFFER, SHOWN, RECONNECTING, PAUSED, FAILED } }

/**
 * Plays the video of one web page, only while its screen is open. It never holds two pages, starts nothing
 * by itself, and tells nobody (no log, no history) what was opened.
 */
@SuppressLint("SetJavaScriptEnabled")
class WebPlayer(private val activity: Activity, private val script: String) {
    private val _state = MutableStateFlow(WebShow()); val state: StateFlow<WebShow> = _state
    /** The view the page stands in. */
    val screen = FrameLayout(activity).apply { setBackgroundColor(android.graphics.Color.BLACK) }
    private val timer = Handler(Looper.getMainLooper())
    private var web: WebView? = null; private var window: PictureWindow? = null
    private var full: View? = null; private var fullDone: WebChromeClient.CustomViewCallback? = null
    private var channel: WebChannel? = null; private var sites: List<String> = emptyList(); private var players: List<String> = emptyList(); private var sample: ByteArray? = null
    /** The website the person said "not now" to: not asked again for this page. */
    private var refused = HashSet<String>()
    /** The websites this page asked something of: a player it names must be one of them. */
    private val asked: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    private var loaded = false; private var ready = false; private var shown = false; private var paused = false; private var asking = false; private var askedAt = 0L
    private var requests = 0; private var tries = 0; private var lastSeq = -1; private var moves = 0; private var lastMove = 0L; private var lastOpen = -1L; private var canOpen = false
    private var said = "waiting"; private var frameCode = 0; private var soundAt = 0L; private var retried = false; private var muteWorks = false; private var wanted: String? = null; private var wantedAt = 0L; private var ledAway = false; private var steadySince = 0L; private var startedAt = 0L

    private fun now() = SystemClock.elapsedRealtime()
    private inline fun set(block: (WebShow) -> WebShow) { _state.value = block(_state.value) }

    fun open(c: WebChannel, sites: List<String>, players: List<String>, muted: Boolean) { channel = c; this.sites = sites; this.players = players; sample = null; refused = HashSet(); tries = 0; _state.value = WebShow(muted = muted); load() }
    /** The app's own page with a moving picture and a soft beep: nothing goes online. */
    fun openSample(page: ByteArray, muted: Boolean) { channel = null; sites = listOf(SAMPLE_SITE); players = emptyList(); sample = page; tries = 0; _state.value = WebShow(muted = muted); load() }
    fun again() { val c = channel; val s = sample; val m = _state.value.muted; if (s != null) openSample(s, m) else if (c != null) open(c, sites, players, m) }
    /** [site] is allowed now: the page starts again with it. */
    fun allowed(site: String) { if (site !in players) players = players + site; val r = refused; again(); refused = r }
    fun notNow() { _state.value.asks?.let { refused += it }; set { it.copy(asks = null, step = if (canOpen) it.step else WebShow.Step.OFFER) } }

    private fun mayOpen(url: String): Boolean = if (sample != null) url == SAMPLE else channel?.let { WebRules.allows(it, sites, url) } == true

    private fun load() {
        drop(); tries++; asked.clear(); steadySince = 0; wanted = null; ledAway = false; startedAt = now()
        loaded = false; ready = false; shown = false; paused = false; asking = false; requests = 0; lastSeq = -1; moves = 0; lastMove = now(); lastOpen = -1; canOpen = false; said = "waiting"; frameCode = 0; retried = false
        set { it.copy(step = WebShow.Step.OPENING, why = null, code = 0, heard = null, original = false, asks = null, width = 0, height = 0) }
        val w = try { WebView(activity) } catch (e: Throwable) { fail(R.string.web_no_webview); return }
        // From here on the report leaves out what Android's browser writes to the system's log.
        Diag.webPages = true
        web = w
        val cookies = ownCorner(w)
        muteWorks = runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO).also { if (it) WebViewCompat.setAudioMuted(w, true) } }.getOrDefault(false)
        set { it.copy(canMute = muteWorks) }
        w.setBackgroundColor(android.graphics.Color.BLACK); w.isVerticalScrollBarEnabled = false; w.isHorizontalScrollBarEnabled = false
        w.isLongClickable = false; w.setOnLongClickListener { true }; w.setDownloadListener { _, _, _, _, _ -> }
        w.isFocusable = false; w.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS; w.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        w.settings.apply {
            javaScriptEnabled = true; domStorageEnabled = true; mediaPlaybackRequiresUserGesture = false; useWideViewPort = false; textZoom = 100
            allowFileAccess = false; allowContentAccess = false; safeBrowsingEnabled = true; setGeolocationEnabled(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW; setSupportMultipleWindows(true); javaScriptCanOpenWindowsAutomatically = false
        }
        cookies.setAcceptThirdPartyCookies(w, false)
        val own = JSONObject().put("sites", JSONArray((sites + players).distinct())).put("frame", if (sample != null) "" else channel?.frame.orEmpty()).toString()
        val js = script.replace("__OA_CONFIG__", own)
        w.webChromeClient = chrome(w); w.webViewClient = client(w, js)
        // The script goes only into pages of the allowed websites, before the page's own begins.
        runCatching { if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) WebViewCompat.addDocumentStartJavaScript(w, js, (sites + players).toSet()) }
        window = PictureWindow(activity, w).also { screen.addView(it, FrameLayout.LayoutParams(-1, -1)) }
        w.loadUrl(if (sample != null) SAMPLE else channel!!.url)
        timer.postDelayed(poll, 450)
    }

    /** Cookies and what sites store: apart from the rest of the app where Android can do that. */
    private fun ownCorner(w: WebView): CookieManager = runCatching {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return@runCatching null
        val p = ProfileStore.getInstance().getOrCreateProfile(PROFILE); WebViewCompat.setProfile(w, PROFILE); p.cookieManager
    }.getOrNull() ?: CookieManager.getInstance()

    private fun chrome(w: WebView) = object : WebChromeClient() {
        override fun onCreateWindow(v: WebView, dialog: Boolean, gesture: Boolean, m: Message) = false
        override fun onPermissionRequest(r: PermissionRequest) = r.deny()
        override fun onGeolocationPermissionsShowPrompt(o: String?, c: android.webkit.GeolocationPermissions.Callback?) { c?.invoke(o, false, false) }
        override fun onJsAlert(v: WebView, u: String?, t: String?, r: JsResult): Boolean { r.cancel(); return true }
        override fun onJsConfirm(v: WebView, u: String?, t: String?, r: JsResult): Boolean { r.cancel(); return true }
        override fun onJsPrompt(v: WebView, u: String?, t: String?, d: String?, r: JsPromptResult): Boolean { r.cancel(); return true }
        override fun onJsBeforeUnload(v: WebView, u: String?, t: String?, r: JsResult): Boolean { r.confirm(); return true }
        override fun onShowFileChooser(v: WebView, c: android.webkit.ValueCallback<Array<android.net.Uri>>?, p: FileChooserParams?) = false
        /** What a page writes to its console stays there: it can hold addresses. */
        override fun onConsoleMessage(m: android.webkit.ConsoleMessage?) = true
        override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        /** The site's own "full screen" button. */
        override fun onShowCustomView(v: View, done: CustomViewCallback) {
            if (web !== w || !_state.value.original || full != null) { done.onCustomViewHidden(); return }
            full = v; fullDone = done; screen.addView(v, FrameLayout.LayoutParams(-1, -1))
        }
        override fun onHideCustomView() { if (web === w) endFull() }
    }

    private fun client(w: WebView, js: String) = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
            if (v !== web) return true
            // (A frame may load what it likes, but only over https; the page itself stays where it is.)
            if (!r.isForMainFrame) return r.url.scheme != "https" && r.url.toString() !in OWN_FRAMES
            if (mayOpen(r.url.toString())) return false
            if (r.isRedirect && !loaded) timer.post { if (v === web) fail(R.string.web_moved) } else if (!ready) ledAway = true
            return true
        }
        override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
            if (sample == null && asked.size < 300 && r.url.scheme == "https") r.url.host?.let { asked += "https://" + it.lowercase(java.util.Locale.ROOT) }
            // (Tests: made-up pages, answered here, so that no real website is ever asked.)
            if (sample == null) testPages?.let { return page(it(r.url.toString())) }
            val s = sample ?: return null
            return if (r.url.toString() == SAMPLE) WebResourceResponse("text/html", "utf-8", s.inputStream()) else WebResourceResponse("text/plain", "utf-8", ByteArray(0).inputStream())
        }
        override fun onPageStarted(v: WebView, url: String, icon: Bitmap?) {
            if (v !== web) return
            if (!mayOpen(url)) { v.stopLoading(); timer.post { if (v === web) fail(R.string.web_moved) }; return }
            // The page starts over: so does what is known about it.
            loaded = false; canOpen = false; lastOpen = -1; if (shown && !ready) { shown = false; requests = 0; lastMove = now(); set { it.copy(step = WebShow.Step.OPENING, original = false) }; window?.setClean(true) }
        }
        override fun onPageFinished(v: WebView, url: String) { if (v === web && mayOpen(url)) { loaded = true; if (!ready) lastMove = now(); v.evaluateJavascript(js, null); again(v) } }
        /** A page that loaded itself anew hears again how things stand. */
        private fun again(v: WebView) { if (!shown && !ready) return; ask(v, "present") {}; ask(v, if (_state.value.muted) "mute" else "sound") {}; if (_state.value.original) ask(v, "bare") {} }
        override fun onReceivedHttpError(v: WebView, r: WebResourceRequest, a: WebResourceResponse) {
            if (v !== web) return
            if (r.isForMainFrame) { val code = a.statusCode; timer.post { if (v === web) fail(R.string.web_page_error, code) } }
            else if (channel?.frame?.isNotEmpty() == true && r.url.path?.removeSuffix("/") == channel?.frame) frameCode = a.statusCode
        }
        override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) { if (v === web && r.isForMainFrame) timer.post { if (v === web) fail(R.string.web_not_reached) } }
        override fun onReceivedSslError(v: WebView, h: SslErrorHandler, e: SslError) { h.cancel(); if (v === web && e.url == v.url) timer.post { if (v === web) fail(R.string.web_not_safe) } }
        override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean {
            // (Also for a page that was left already: otherwise Android would close the whole app.)
            if (v === web) { drop(); fail(R.string.web_crashed) } else runCatching { v.destroy() }
            return true
        }
    }

    private val poll = object : Runnable {
        override fun run() {
            val w = web ?: return
            val waited = now() - lastMove; val st = _state.value
            if (asking && now() - askedAt > 4_000) asking = false
            val frame = canOpen && lastOpen >= 0 && now() - lastOpen < 4_500
            // (A slow box may need long until the page is there: the wait for the player begins after that.)
            if (!loaded && !ready && !shown && now() - startedAt < 60_000 && waited > 20_000) lastMove = now() - 20_000
            if (ready && steadySince > 0 && now() - steadySince > 120_000) tries = 1
            // The website refused the player itself: said so, although its empty frame stands there.
            if (frameCode > 0 && !ready && !st.original && waited > 5_000) { fail(R.string.web_player_error, frameCode); return }
            if (st.asks != null) lastMove = now()
            else when (PlaybackGate.decide(waited, ready, paused, shown && !ready || st.original, frame, asking, requests)) {
                PlaybackGate.Action.OPEN -> openFrame()
                PlaybackGate.Action.OFFER -> if (waited > 3_500) set { it.copy(step = WebShow.Step.OFFER) }
                PlaybackGate.Action.TIMEOUT -> {
                    if (ready && tries < 2 && sample == null) { load(); return }
                    // (It may only have stopped telling: the page stays, and the choice is yours.)
                    if (ready) { if (st.step != WebShow.Step.OFFER) set { it.copy(step = WebShow.Step.OFFER, why = R.string.web_stopped) } }
                    // A page that is there but whose player wasn't found can still be used by hand.
                    else if (loaded && sample == null && said != "error" && frameCode == 0) { set { it.copy(step = WebShow.Step.OFFER, why = if (ledAway) R.string.web_moved else null) } }
                    else { fail(if (said == "error") R.string.web_video_error else R.string.web_no_video); return }
                }
                PlaybackGate.Action.WAIT -> if (ready && !paused && !st.original && waited > 5_000 && st.step != WebShow.Step.OFFER) set { it.copy(step = WebShow.Step.RECONNECTING) } else if (!ready && !shown && !st.original && !asking && waited > 3_500 && st.step == WebShow.Step.OPENING) set { it.copy(step = WebShow.Step.WAITING) }
            }
            ask(w, null) { told(it) }
            timer.postDelayed(this, 650)
        }
    }

    private fun ask(w: WebView, what: String?, then: (Any?) -> Unit) = w.evaluateJavascript("typeof window.__oaWeb==='function'?window.__oaWeb(${what?.let { JSONObject.quote(it) } ?: ""}):null") { v ->
        if (w === web && v != null && v.length < 2_048) then(runCatching { JSONTokener(v).nextValue() }.getOrNull())
    }
    private fun say(what: String) { web?.let { ask(it, what) {} } }

    /** The page's player is brought to the front, ready to be used. */
    private fun openFrame() {
        val w = web ?: return; requests++; asking = true; askedAt = now()
        ask(w, "open") { ok -> asking = false; if (ok == true && !ready) { present() } }
    }

    private fun present() {
        shown = true; lastMove = now(); setSound(_state.value.muted); set { it.copy(step = WebShow.Step.SHOWN) }
    }

    /** What the page says about itself. It is believed no more than any page: only known words and small numbers are used. */
    private fun told(o: Any?) {
        val s = o as? JSONObject ?: return
        val p = s.optString("phase").takeIf { it in PHASES } ?: return
        said = p; canOpen = s.optBoolean("open"); if (canOpen) lastOpen = now()
        val w = s.optInt("w").coerceIn(0, 16_384); val h = s.optInt("h").coerceIn(0, 16_384); val n = s.optInt("seq")
        val silent = s.optBoolean("muted", true)
        val needs = WebRules.site(s.optString("needs"))?.takeIf { it !in sites && it !in players && it !in refused && it in asked }
        if (needs != wanted) { wanted = needs; wantedAt = now() }
        // (Only when it lasts, and the page has no video of its own: a page may show many things while it loads.)
        if (needs != null && loaded && !s.optBoolean("video") && now() - wantedAt > 2_500 && !ready && _state.value.asks == null && players.size < WebRules.MAX_PLAYERS && sample == null && p != "playing") set { it.copy(asks = needs) }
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
                if (!ready) { ready = true; present() } else if (_state.value.step != WebShow.Step.SHOWN) set { it.copy(step = WebShow.Step.SHOWN, why = null) }
                set { it.copy(width = w, height = h, heard = if (silent && now() - soundAt < 2_500 && !it.muted) null else !silent, asks = null) }
                // The page muted itself again: once more, and then its own button decides.
                if (silent && !_state.value.muted && !retried && now() - soundAt > 2_200) { retried = true; say("sound") }
            }
        } else if (!ready) set { it.copy(heard = null) }
    }

    fun setSound(muted: Boolean) {
        soundAt = now(); set { it.copy(muted = muted) }
        val w = web ?: return
        if (muteWorks) runCatching { WebViewCompat.setAudioMuted(w, muted) }
        say(if (muted) "mute" else "sound")
    }
    fun soundAgain() { retried = false; setSound(false) }
    fun play() { lastMove = now(); say("play") }
    fun pause() { say("pause") }
    fun togglePlay() { if (paused) play() else pause() }

    /** The page as its website shows it, to press its own buttons; and back, without loading it again. */
    fun original(on: Boolean) {
        val w = web ?: return
        if (_state.value.original == on) return
        if (!on) endFull()
        window?.setClean(!on); say(if (on) "bare" else "clean")
        w.isFocusable = on; w.isFocusableInTouchMode = on
        w.importantForAccessibility = if (on) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        if (on) { w.requestFocus(); if (!shown && !ready) { shown = true; setSound(_state.value.muted) } } else w.clearFocus()
        lastMove = now(); set { it.copy(original = on, step = if (paused) WebShow.Step.PAUSED else WebShow.Step.SHOWN, asks = null) }
    }

    /** Back: first out of the site's own full screen. */
    fun leaveFull(): Boolean = (full != null).also { if (it) endFull() }
    private fun endFull() { val v = full; val d = fullDone; full = null; fullDone = null; (v?.parent as? ViewGroup)?.removeView(v); d?.onCustomViewHidden() }

    private fun fail(why: Int, code: Int = 0) { if (_state.value.step == WebShow.Step.FAILED) return; drop(); set { it.copy(step = WebShow.Step.FAILED, why = why, code = code, original = false, asks = null) } }

    /** The page ends, and its sound with it. */
    private fun drop() {
        timer.removeCallbacksAndMessages(null); endFull()
        val w = web; web = null; window = null; screen.removeAllViews()
        if (w != null) { (w.parent as? ViewGroup)?.removeView(w); runCatching { w.stopLoading() }; runCatching { w.destroy() } }
    }
    fun close() { drop(); channel = null; sample = null }

    private fun page(b: ByteArray?) = WebResourceResponse("text/html", "utf-8", (b ?: ByteArray(0)).inputStream())

    companion object {
        /** Tests only: answers every request instead of the internet. */
        @Volatile var testPages: ((String) -> ByteArray?)? = null
        const val PROFILE = "web-channels"
        private const val SAMPLE_SITE = "https://offline.invalid"
        private const val SAMPLE = "$SAMPLE_SITE/sample.html"
        private val PHASES = setOf("waiting", "buffering", "playing", "blocked", "error", "layout", "paused")
        private val OWN_FRAMES = setOf("about:blank", "about:srcdoc")

        /** The sample with its film inside, so nothing has to be fetched. */
        fun sample(a: android.content.res.AssetManager): ByteArray {
            val film = android.util.Base64.encodeToString(a.open("web/sample.webm").use { it.readBytes() }, android.util.Base64.NO_WRAP)
            return a.open("web/sample.html").use { it.readBytes() }.decodeToString().replace("$SAMPLE_SITE/sample.webm", "data:video/webm;base64,$film").toByteArray()
        }

        /** Whether these pages keep their cookies apart from the rest of the app. */
        fun apart() = runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }.getOrDefault(false)

        /** Android's browser on this device is too old for players in frames: they can only be shown as they are. */
        fun old() = runCatching { !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) }.getOrDefault(true)

        /** Forgets what the pages stored: cookies, saved data, and their files. */
        fun clear(activity: Activity) = runCatching {
            val p = if (apart()) ProfileStore.getInstance().getOrCreateProfile(PROFILE) else null
            val w = WebView(activity); if (p != null) WebViewCompat.setProfile(w, PROFILE)
            (p?.cookieManager ?: CookieManager.getInstance()).let { it.removeAllCookies(null); it.flush() }
            (p?.webStorage ?: WebStorage.getInstance()).deleteAllData()
            w.clearCache(true); w.destroy()
        }.isSuccess
    }
}
