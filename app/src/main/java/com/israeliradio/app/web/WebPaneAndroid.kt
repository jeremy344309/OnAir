package com.israeliradio.app.web

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.MotionEvent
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
import kotlin.math.roundToInt

/** Android's WebView with one page in it. [app]: the application; the screen that shows it lends its activity ([showIn]). */
@SuppressLint("SetJavaScriptEnabled")
class AndroidPane(app: Context, private val ears: WebEvents) : WebPane {
    private val around = MutableContextWrapper(app)
    /** The view the page stands in. */
    val screen = FrameLayout(around).apply { setBackgroundColor(android.graphics.Color.BLACK) }
    private val main = Handler(Looper.getMainLooper())
    private val web: WebView = try { WebView(around) } catch (e: Throwable) { throw WebPlayer.NoBrowser(R.string.web_no_webview) }
    private val window = PictureWindow(around, web)
    private var gone = false; private var sample: ByteArray? = null; private var script = ""; private var original = false
    private var full: View? = null; private var fullDone: WebChromeClient.CustomViewCallback? = null
    override val mutes = runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO) }.getOrDefault(false)

    init {
        // From here on the report leaves out what Android's browser writes to the system's log.
        Diag.webPages = true
        val cookies = ownCorner(web)
        web.setBackgroundColor(android.graphics.Color.BLACK); web.isVerticalScrollBarEnabled = false; web.isHorizontalScrollBarEnabled = false
        web.isLongClickable = false; web.setOnLongClickListener { true }; web.setDownloadListener { _, _, _, _, _ -> }
        reachable(false); web.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        web.settings.apply {
            javaScriptEnabled = true; domStorageEnabled = true; mediaPlaybackRequiresUserGesture = false; useWideViewPort = false; textZoom = 100
            allowFileAccess = false; allowContentAccess = false; safeBrowsingEnabled = true; setGeolocationEnabled(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW; setSupportMultipleWindows(true); javaScriptCanOpenWindowsAutomatically = false
        }
        // (A player in a frame of another website may need its own website's cookies; they stay in this corner.)
        cookies.setAcceptThirdPartyCookies(web, apart())
        web.webChromeClient = Chrome(); web.webViewClient = Client()
        screen.addView(window, FrameLayout.LayoutParams(-1, -1))
    }

    /** The screen the page is shown on now (null: none). */
    fun showIn(a: Context?) { around.baseContext = a ?: around.applicationContext }

    private fun reachable(on: Boolean) {
        web.isFocusable = on; web.isFocusableInTouchMode = on
        web.importantForAccessibility = if (on) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    /** Cookies and what sites store: apart from the rest of the app where Android can do that. */
    private fun ownCorner(w: WebView): CookieManager = runCatching {
        if (!apart()) return@runCatching null
        val p = ProfileStore.getInstance().getOrCreateProfile(PROFILE); WebViewCompat.setProfile(w, PROFILE); p.cookieManager
    }.getOrNull() ?: CookieManager.getInstance()

    override fun load(url: String, script: String, sample: ByteArray?) {
        this.sample = sample; this.script = script
        // Into every frame before its own begins: the player may stand in a frame of another website.
        runCatching { if (!old()) WebViewCompat.addDocumentStartJavaScript(web, script, setOf("*")) }
        web.loadUrl(url)
    }
    override fun ask(js: String, then: (String?) -> Unit) { if (!gone) web.evaluateJavascript(js) { if (!gone) then(it) } }
    override fun mute(on: Boolean) { if (mutes && !gone) runCatching { WebViewCompat.setAudioMuted(web, on) } }
    override fun clean(on: Boolean, byItself: Boolean) { original = !on; window.setClean(on); reachable(!on); if (on) web.clearFocus() else if (!byItself || box) web.requestFocus() }
    /** (A remote has nothing else to press the page's button with.) */
    private val box = app.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
    override fun leaveFull(): Boolean = (full != null).also { if (it) endFull() }
    private fun endFull() { val v = full; val d = fullDone; full = null; fullDone = null; (v?.parent as? ViewGroup)?.removeView(v); runCatching { d?.onCustomViewHidden() } }
    override fun close() {
        if (gone) return; gone = true; main.removeCallbacksAndMessages(null); endFull(); screen.removeAllViews(); window.removeAllViews(); (screen.parent as? ViewGroup)?.removeView(screen)
        runCatching { web.stopLoading() }; runCatching { web.destroy() }; around.baseContext = around.applicationContext
    }
    /** (Told a moment later: a page isn't taken down from inside its own call.) */
    private fun later(f: () -> Unit) { main.post { if (!gone) f() } }

    private inner class Chrome : WebChromeClient() {
        override fun onCreateWindow(v: WebView, dialog: Boolean, gesture: Boolean, m: Message) = false
        /** No camera, no microphone, nothing of this device. */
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
            if (gone || !original || full != null) { done.onCustomViewHidden(); return }
            full = v; fullDone = done; screen.addView(v, FrameLayout.LayoutParams(-1, -1))
        }
        override fun onHideCustomView() { if (!gone) endFull() }
    }

    private inner class Client : WebViewClient() {
        /** The website the page was last allowed to go to: a slow one only begins when the time for being led elsewhere is over. */
        private var allowed = ""
        private fun siteOf(u: String) = android.net.Uri.parse(u).host.orEmpty()
        override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
            if (gone) return true; val to = r.url.toString()
            // (A frame may load what it likes, but only over https; the page itself stays where it is.)
            if (!r.isForMainFrame) return r.url.scheme != "https" && to !in OWN_FRAMES
            if (to.startsWith("http://", true)) { WebRules.tidy(to)?.takeIf(ears::mayGo)?.let { u -> allowed = siteOf(u); later { v.loadUrl(u) } }; return true }
            return !ears.mayGo(to).also { if (it) allowed = siteOf(to) }
        }
        override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
            val s = sample
            // (Tests: made-up pages, answered here, so that no real website is ever asked.)
            if (s == null) return WebPlayer.testPages?.let { t -> (t(r.url.toString()) ?: WebPlayer.Companion.Answer(ByteArray(0))).let { WebResourceResponse(it.type, "utf-8", it.code, if (it.code == 200) "OK" else "No", mapOf("Access-Control-Allow-Origin" to "*"), it.body.inputStream()) } }
            return if (r.url.toString() == WebPlayer.SAMPLE) WebResourceResponse("text/html", "utf-8", s.inputStream()) else WebResourceResponse("text/plain", "utf-8", ByteArray(0).inputStream())
        }
        override fun onPageStarted(v: WebView, url: String, icon: Bitmap?) {
            if (gone) return
            // (A form that the page sends off isn't asked about before: it is stopped here.)
            if (sample == null && url != "about:blank" && siteOf(url).let { it.isEmpty() || it != allowed } && !ears.mayGo(url)) { v.stopLoading(); later { ears.failed(R.string.web_page_error) }; return }
            if (url != "about:blank") allowed = siteOf(url)
            ears.begun()
        }
        override fun onPageFinished(v: WebView, url: String) { if (gone) return; v.evaluateJavascript(script, null); ears.done() }
        override fun onReceivedHttpError(v: WebView, r: WebResourceRequest, a: WebResourceResponse) {
            val code = a.statusCode
            if (r.isForMainFrame) later { ears.failed(R.string.web_page_error, code) } else r.url.path?.let { p -> later { ears.frameRefused(p, code) } }
        }
        override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) { if (r.isForMainFrame) later { ears.failed(R.string.web_not_reached) } }
        override fun onReceivedSslError(v: WebView, h: SslErrorHandler, e: SslError) { h.cancel(); val page = e.url == v.url; if (page) later { ears.failed(R.string.web_not_safe) } }
        override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean {
            // (Also for a page that was left already: otherwise Android would close the whole app.)
            if (gone) runCatching { v.destroy() } else ears.failed(R.string.web_crashed)
            return true
        }
    }

    companion object {
        const val PROFILE = "web-channels"
        private val OWN_FRAMES = setOf("about:blank", "about:srcdoc")
        /** Whether these pages keep their cookies apart from the rest of the app. */
        fun apart() = runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }.getOrDefault(false)
        /** Android's browser on this device is too old for players in frames: they can only be shown as they are. */
        fun old() = runCatching { !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) }.getOrDefault(true)

        /** Forgets what the pages stored: cookies, saved data, and their files. */
        fun clear(c: Context) = runCatching {
            val p = if (apart()) ProfileStore.getInstance().getOrCreateProfile(PROFILE) else null
            val w = WebView(c); if (p != null) WebViewCompat.setProfile(w, PROFILE)
            (p?.cookieManager ?: CookieManager.getInstance()).let { it.removeAllCookies(null); it.flush() }
            (p?.webStorage ?: WebStorage.getInstance()).deleteAllData()
            w.clearCache(true); w.destroy()
        }.isSuccess
    }
}

/** Holds the one web page of the player, also while the phone is turned. */
@SuppressLint("ViewConstructor")
class PictureWindow(context: Context, private val web: WebView) : ViewGroup(context) {
    private var clean = true
    private var g: PictureGeometry? = null
    /** A small picture (the bar at the bottom, a card) is a page of ordinary width drawn smaller: on one as narrow as that no website would have room for its player. */
    private var k = 1f
    init { setBackgroundColor(android.graphics.Color.BLACK); addView(web, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }

    fun setClean(on: Boolean) { if (clean != on) { clean = on; requestLayout(); invalidate() } }

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws); val h = MeasureSpec.getSize(hs); setMeasuredDimension(w, h)
        val least = PAGE_WIDTH * resources.displayMetrics.density; k = if (w > 0 && w < least) least / w else 1f
        val p = PictureGeometry((w * k).roundToInt(), (h * k).roundToInt(), (240 * resources.displayMetrics.density).roundToInt(), clean); g = p
        web.measure(MeasureSpec.makeMeasureSpec(p.width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(p.pageHeight, MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) { g?.let { if (web.parent !== this) return@let
        web.pivotX = 0f; web.pivotY = 0f; web.scaleX = 1 / k; web.scaleY = 1 / k; val x = (it.left / k).roundToInt(); val y = (it.pageTop / k).roundToInt()
        web.layout(x, y, x + it.width, y + it.pageHeight) } }

    override fun dispatchDraw(c: Canvas) {
        val p = g ?: return; val save = c.save()
        c.clipRect(p.left / k, p.top / k, (p.left + p.width) / k, (p.top + p.height) / k); super.dispatchDraw(c); c.restoreToCount(save)
    }

    /** Touches reach the page only while it is shown as it is, and only where it is seen. */
    override fun dispatchTouchEvent(e: MotionEvent): Boolean = if (clean || e.actionMasked == MotionEvent.ACTION_DOWN && g?.includes(e.x * k, e.y * k) != true) false else super.dispatchTouchEvent(e)
}

/** Forgets what the web channels' pages stored on this device. */
suspend fun clearWebData(c: Context): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { AndroidPane.clear(c) }
