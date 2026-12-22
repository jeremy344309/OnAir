package com.israeliradio.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.israeliradio.app.R
import com.israeliradio.app.data.GENRES
import com.israeliradio.app.data.Station

/** Genres offered as filters above the map. */
private val MAP_FILTERS = listOf("pop", "hits", "rock", "news", "talk", "jazz", "classical", "dance", "oldies", "chill")

/** World map of stations (free OpenFreeMap tiles): tap a dot to see and play the station. */
@Composable
fun RadioMapScreen(vm: PlayerViewModel, player: PlayerUi, favoriteIds: Set<String>) {
    val hebrew = isHebrew()
    val (state, retry) = rememberLoad("geo") { vm.discover.geoStations() }
    var filter by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<Station?>(null) }
    val all = (state as? Load.Ready)?.value.orEmpty()
    val shown = remember(all, filter) {
        val g = GENRES.firstOrNull { it.id == filter }
        if (g == null) all else all.filter { st -> st.tags.any { t -> t.lowercase() in g.tags } }
    }
    val byId = remember(shown) { shown.associateBy { it.id } }
    val ctx = LocalContext.current
    // If the app died while the map was open last time, ask before loading it again.
    var askFirst by remember { mutableStateOf(MapMarker.crashedLastTime(ctx)) }
    if (askFirst) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            MessageBox(stringResource(R.string.map_crashed_before), onRetry = { askFirst = false })
        }
        return
    }
    // Several stations at (nearly) the same spot: shown as a list to pick from.
    var stack by remember { mutableStateOf<List<Station>>(emptyList()) }
    Box(Modifier.fillMaxSize()) {
        StationMap(
            shown, hebrew,
            onPick = { id -> selected = byId[id] },
            onEmpty = { selected = null },
            onList = { ids -> stack = ids.mapNotNull { byId[it] }; selected = null },
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
            val chipColors = FilterChipDefaults.filterChipColors(containerColor = MaterialTheme.colorScheme.surface)
            FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text(stringResource(R.string.all)) }, colors = chipColors)
            MAP_FILTERS.mapNotNull { id -> GENRES.firstOrNull { it.id == id } }.forEach { g ->
                Spacer(Modifier.width(8.dp))
                FilterChip(selected = filter == g.id, onClick = { filter = if (filter == g.id) null else g.id }, label = { Text(g.label(hebrew)) }, colors = chipColors)
            }
        }
        when (state) {
            Load.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            is Load.Error -> Box(Modifier.align(Alignment.Center)) { MessageBox(stringResource(R.string.load_error), onRetry = retry) }
            is Load.Ready -> Surface(
                shape = RoundedCornerShape(50), tonalElevation = 2.dp,
                modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
            ) { Text(androidx.compose.ui.res.pluralStringResource(R.plurals.map_stations_fmt, shown.size, shown.size), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) }
        }
        if (stack.isNotEmpty()) {
            StationStackSheet(stack, favoriteIds, player.station?.id, onDismiss = { stack = emptyList() },
                onPlay = { vm.play(it) }, onToggleFavorite = { vm.toggleFavorite(it) })
        }
        selected?.let { st ->
            Surface(
                shape = RoundedCornerShape(20.dp), tonalElevation = 3.dp, shadowElevation = 6.dp,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    StationLogo(st, 56.dp, corner = 12.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(st.displayName(hebrew), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(stationSubtitle(st), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { vm.toggleFavorite(st) }) {
                        Icon(painterResource(if (st.id in favoriteIds) R.drawable.ic_star else R.drawable.ic_star_border), stringResource(if (st.id in favoriteIds) R.string.remove_favorite else R.string.add_favorite))
                    }
                    FilledIconButton(onClick = { vm.play(st) }) {
                        Icon(painterResource(if (player.station?.id == st.id && player.wantsToPlay) R.drawable.ic_pause else R.drawable.ic_play), stringResource(if (player.station?.id == st.id && player.wantsToPlay) R.string.pause else R.string.play))
                    }
                }
            }
        }
    }
}

/** What the map page last reported (read by the device test and the diagnostic log). */
object MapStatus {
    @Volatile var ready = false
    @Volatile var shown = 0
    @Volatile var renderCrashes = 0
    @Volatile var lastError: String? = null
    /** Everything the page reported (newest last). */
    val events = java.util.concurrent.ConcurrentLinkedQueue<String>()
    /** Device test only: ask the page for drawing diagnostics. */
    @Volatile var diag = false
    /** Device test only: another way to draw the light map ("raw", "darkbase"). */
    @Volatile var variant = ""
}

/**
 * The map itself: a small web page (assets/map) drawn by MapLibre GL JS inside a WebView.
 * The drawing runs in Chrome's separate graphics process, so if the phone's graphics driver
 * fails, only the map stops (and can be reloaded) – the app and the music keep going.
 */
@Composable
private fun StationMap(stations: List<Station>, hebrew: Boolean, onPick: (String) -> Unit, onEmpty: () -> Unit, onList: (List<String>) -> Unit) {
    // The app's own theme decides (Night is dark also when the phone is light).
    val dark = com.israeliradio.app.ui.theme.LocalOnAirStyle.current.dark
    val primary = MaterialTheme.colorScheme.primary.toArgb()
    val dot = MaterialTheme.colorScheme.tertiary.toArgb()
    // Text on the bubbles: dark on the light bubbles of the dark theme, white on the dark ones of the light theme.
    val onPrimary = MaterialTheme.colorScheme.onPrimary.toArgb()
    var generation by remember { mutableStateOf(0) }
    var stopped by remember { mutableStateOf<String?>(null) }
    val pick by rememberUpdatedState(onPick)
    val empty by rememberUpdatedState(onEmpty)
    val listed by rememberUpdatedState(onList)
    val failedText = stringResource(R.string.map_stopped)
    Box(Modifier.fillMaxSize()) {
        if (stopped == null) key(generation, dark) {
            MapWebView(
                stations, hebrew, dark, primary, dot, onPrimary,
                onPick = { pick(it) }, onEmpty = { empty() }, onList = { listed(it) },
                onStopped = { why -> stopped = why },
            )
        } else {
            Box(Modifier.align(Alignment.Center).padding(24.dp)) {
                MessageBox(failedText, onRetry = { stopped = null; generation++ })
            }
        }
    }
}

private fun cssColor(argb: Int) = "#%06x".format(argb and 0xFFFFFF)

@android.annotation.SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
private fun MapWebView(
    stations: List<Station>,
    hebrew: Boolean,
    dark: Boolean,
    primary: Int,
    dot: Int,
    onPrimary: Int,
    onPick: (String) -> Unit,
    onEmpty: () -> Unit,
    onList: (List<String>) -> Unit,
    onStopped: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val main = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    var pageReady by remember { mutableStateOf(false) }
    val latestPick by rememberUpdatedState(onPick)
    val latestEmpty by rememberUpdatedState(onEmpty)
    val latestList by rememberUpdatedState(onList)
    // The page asks for logos by station id; this is the current list to look them up in.
    val stationsById = remember { java.util.concurrent.ConcurrentHashMap<String, Station>() }
    LaunchedEffect(stations) { stationsById.clear(); stations.forEach { stationsById[it.id] = it } }
    val latestStopped by rememberUpdatedState(onStopped)
    val web = remember {
        runCatching { android.webkit.WebView(context) }.onFailure {
            com.israeliradio.app.Diag.log("map", "WebView unavailable: $it")
        }.getOrNull()
    }
    if (web == null) {
        LaunchedEffect(Unit) { latestStopped("no WebView") }
        return
    }
    DisposableEffect(web) {
        MapStatus.ready = false
        MapMarker.opened(context)
        web.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = false
            setGeolocationEnabled(false)
            setSupportZoom(false)
            builtInZoomControls = false
            mediaPlaybackRequiresUserGesture = true
        }
        web.setBackgroundColor(if (dark) 0xFF1B1B1F.toInt() else 0xFFE9E9E9.toInt())
        web.addJavascriptInterface(object {
            @android.webkit.JavascriptInterface fun ready() = main.post {
                pageReady = true; MapStatus.ready = true
                com.israeliradio.app.Diag.log("map", "page ready (dark=$dark)")
            }.let { }
            @android.webkit.JavascriptInterface fun pick(id: String) = main.post { latestPick(id) }.let { }
            @android.webkit.JavascriptInterface fun empty() = main.post { latestEmpty() }.let { }
            @android.webkit.JavascriptInterface fun list(json: String) {
                val ids = runCatching { org.json.JSONArray(json).let { a -> List(a.length()) { a.getString(it) } } }.getOrDefault(emptyList())
                main.post { latestList(ids) }
            }
            @android.webkit.JavascriptInterface fun log(m: String) {
                if (MapStatus.events.size < 200) MapStatus.events.add(m.take(400))
                if (m.startsWith("step:") || m.startsWith("diag:")) { com.israeliradio.app.Diag.log("map", m.take(200)); return }
                MapStatus.lastError = m.take(300)
                com.israeliradio.app.Diag.log("map", m.take(300))
            }
            @android.webkit.JavascriptInterface fun failed(m: String) = main.post {
                com.israeliradio.app.Diag.log("map", "couldn't start: $m")
                latestStopped(m)
            }.let { }
        }, "Android")
        // The page's own error messages go to the diagnostic log (first few only).
        web.webChromeClient = object : android.webkit.WebChromeClient() {
            var n = 0
            override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR ||
                    m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.WARNING
                ) {
                    if (n++ < 30) {
                        val t = "console ${m.messageLevel().name.lowercase()}: ${m.message().take(300)} @${m.sourceId().substringAfterLast('/')}:${m.lineNumber()}"
                        if (MapStatus.events.size < 200) MapStatus.events.add(t)
                        com.israeliradio.app.Diag.log("map", t)
                    }
                }
                return true
            }
        }
        web.webViewClient = MapWebClient(context, { id -> stationsById[id] }) { why ->
            MapStatus.renderCrashes++
            com.israeliradio.app.Diag.log("map", "map drawing stopped ($why) – showing reload")
            latestStopped(why)
        }
        val url = "https://$MAP_HOST/map/index.html?dark=${if (dark) 1 else 0}" +
            "&primary=${android.net.Uri.encode(cssColor(primary))}&dot=${android.net.Uri.encode(cssColor(dot))}" +
            "&onPrimary=${android.net.Uri.encode(cssColor(onPrimary))}" + if (MapStatus.diag) "&diag=1&v=${MapStatus.variant}" else ""
        web.loadUrl(url)
        com.israeliradio.app.Diag.log("map", "opened (dark=$dark)")
        val observer = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> web.onResume()
                Lifecycle.Event.ON_PAUSE -> web.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            MapMarker.closed(context)
            com.israeliradio.app.Diag.log("map", "closed")
            runCatching {
                web.removeJavascriptInterface("Android")
                (web.parent as? android.view.ViewGroup)?.removeView(web)
                web.stopLoading()
                web.destroy()
            }
        }
    }
    AndroidView(modifier = Modifier.fillMaxSize(), factory = { web })
    LaunchedEffect(pageReady, stations) {
        if (!pageReady) return@LaunchedEffect
        // Built off the main thread (thousands of stations): the screen stays smooth meanwhile.
        val (js, count) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            // Popularity order decides which names win when labels would overlap (built-in stations first).
            val order = stations.sortedWith(compareByDescending<Station> { it.builtIn }.thenByDescending { it.votes + it.clicks * 5 })
                .withIndex().associate { (i, st) -> st.id to i }
            var n = 0
            val text = buildString {
                append("setStations([")
                stations.forEach { st ->
                    val la = st.lat ?: return@forEach
                    val lo = st.lon ?: return@forEach
                    if (n++ > 0) append(',')
                    append('[').append(org.json.JSONObject.quote(st.id)).append(',').append(lo).append(',').append(la)
                        .append(',').append(org.json.JSONObject.quote(st.displayName(hebrew).trim().take(40)))
                        .append(',').append(order[st.id] ?: 99999).append(']')
                }
                append("])")
            }
            text to n
        }
        MapStatus.shown = count
        web.evaluateJavascript(js, null)
        com.israeliradio.app.Diag.log("map", "showing ${MapStatus.shown} stations")
    }
}

const val MAP_HOST = "appassets.androidplatform.net"

/**
 * Serves the map page from the app's own files (assets/map), lets map tiles load from the
 * internet, opens other links (the map's credits) in the browser, and survives the map's
 * drawing process failing.
 */
private class MapWebClient(
    private val context: android.content.Context,
    private val station: (String) -> Station?,
    private val onGone: (String) -> Unit,
) : android.webkit.WebViewClient() {
    override fun shouldInterceptRequest(view: android.webkit.WebView, request: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? {
        val u = request.url
        if (u.host != MAP_HOST) {
            if (MapStatus.diag && MapStatus.events.size < 150) MapStatus.events.add("request ${u.host}${u.path?.take(50)}")
            return null
        }
        val path = u.path.orEmpty().removePrefix("/")
        if (path.startsWith("logo/")) {
            val st = station(android.net.Uri.decode(path.removePrefix("logo/"))) ?: return notFound()
            val png = MapLogos.png(context, st) ?: return notFound()
            return android.webkit.WebResourceResponse("image/png", null, java.io.ByteArrayInputStream(png)).apply {
                responseHeaders = mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "max-age=86400")
            }
        }
        if (!path.startsWith("map/") || path.contains("..")) return notFound()
        val mime = when (path.substringAfterLast('.')) {
            "html" -> "text/html"; "mjs", "js" -> "text/javascript"; "css" -> "text/css"; "txt" -> "text/plain"
            else -> "application/octet-stream"
        }
        return runCatching {
            android.webkit.WebResourceResponse(mime, "utf-8", context.assets.open(path)).apply {
                responseHeaders = mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "no-cache")
            }
        }.getOrElse { if (MapStatus.events.size < 200) MapStatus.events.add("missing file: $path"); notFound() }
    }

    private fun notFound() = android.webkit.WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))

    override fun shouldOverrideUrlLoading(view: android.webkit.WebView, request: android.webkit.WebResourceRequest): Boolean {
        val u = request.url
        if (u.host == MAP_HOST) return false
        // Links in the map's credits open in the browser, never inside the map.
        if (request.hasGesture() && (u.scheme == "https" || u.scheme == "http")) {
            runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, u).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        return true
    }

    override fun onRenderProcessGone(view: android.webkit.WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
        val why = if (detail.didCrash()) "crashed" else "closed by Android to save memory"
        runCatching {
            (view.parent as? android.view.ViewGroup)?.removeView(view)
            view.destroy()
        }
        onGone(why)
        return true // the app keeps running
    }

    override fun onReceivedError(view: android.webkit.WebView, request: android.webkit.WebResourceRequest, error: android.webkit.WebResourceError) {
        val t = "load error ${error.errorCode} ${error.description}: ${request.url.host}${request.url.path?.take(60)}"
        if (MapStatus.events.size < 200) MapStatus.events.add(t)
        if (request.isForMainFrame) com.israeliradio.app.Diag.log("map", t)
    }

    override fun onReceivedHttpError(view: android.webkit.WebView, request: android.webkit.WebResourceRequest, r: android.webkit.WebResourceResponse) {
        if (MapStatus.events.size < 200) MapStatus.events.add("HTTP ${r.statusCode}: ${request.url.host}${request.url.path?.take(60)}")
    }
}

/**
 * Remembers that the map is open. If the app then dies of a crash while it is open, the next
 * visit to the map first asks before loading it (see [MapMarker.crashedLastTime]).
 */
object MapMarker {
    private fun prefs(c: android.content.Context) = c.getSharedPreferences("map", android.content.Context.MODE_PRIVATE)
    fun opened(c: android.content.Context) = prefs(c).edit().putLong("open_since", System.currentTimeMillis()).commit().let { }
    fun closed(c: android.content.Context) = prefs(c).edit().remove("open_since").apply()

    @Volatile private var crashed = false

    /**
     * Called once when the app starts: did the last run end with a crash while the map was open?
     * (The mark is cleared now, so a later unrelated crash isn't blamed on the map.)
     */
    fun checkAtStart(c: android.content.Context) {
        val since = prefs(c).getLong("open_since", 0L)
        if (since == 0L) return
        prefs(c).edit().remove("open_since").apply()
        if (android.os.Build.VERSION.SDK_INT < 30) return
        val am = c.getSystemService(android.app.ActivityManager::class.java)
        val last = runCatching { am.getHistoricalProcessExitReasons(c.packageName, 0, 1).firstOrNull() }.getOrNull() ?: return
        crashed = last.timestamp >= since && (last.reason == android.app.ApplicationExitInfo.REASON_CRASH_NATIVE ||
            last.reason == android.app.ApplicationExitInfo.REASON_CRASH)
        if (crashed) com.israeliradio.app.Diag.log("map", "the app crashed while the map was open last time")
    }

    /** True (once) if the last run crashed while the map was open. */
    fun crashedLastTime(@Suppress("UNUSED_PARAMETER") c: android.content.Context): Boolean = crashed.also { crashed = false }
}

/**
 * Station logos for the map, as small PNGs: the official logo for built-in stations, otherwise
 * the directory's logo picture (any format Android can read). Kept in memory; misses remembered.
 * Runs on the WebView's loading threads, never the screen's.
 */
private object MapLogos {
    private val cache = object : android.util.LruCache<String, ByteArray>(2 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray) = value.size
    }
    private val missing = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    fun png(context: android.content.Context, st: Station): ByteArray? {
        cache.get(st.id)?.let { return it }
        if (st.id in missing) return null
        val bmp = runCatching { load(context, st) }.getOrNull()
        val out = bmp?.let { b ->
            val k = 128f / maxOf(b.width, b.height)
            val small = if (k < 1f) android.graphics.Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true) else b
            java.io.ByteArrayOutputStream().also { small.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        }
        if (out == null) missing += st.id else cache.put(st.id, out)
        return out
    }

    private fun load(context: android.content.Context, st: Station): android.graphics.Bitmap? {
        val c = (context.applicationContext as com.israeliradio.app.RadioApp).container
        if (st.builtIn) {
            c.logos.cachedFile(st)?.let { f -> android.graphics.BitmapFactory.decodeFile(f.path)?.let { return it } }
            val res = st.logoRes?.let { context.resources.getIdentifier(it, "drawable", context.packageName) }?.takeIf { it != 0 } ?: return null
            val d = androidx.core.content.ContextCompat.getDrawable(context, res) ?: return null
            return android.graphics.Bitmap.createBitmap(128, 128, android.graphics.Bitmap.Config.ARGB_8888).also { b ->
                d.setBounds(0, 0, 128, 128); d.draw(android.graphics.Canvas(b))
            }
        }
        val url = st.logo?.takeIf { it.startsWith("http") } ?: return null
        val req = okhttp3.Request.Builder().url(url).build()
        val bytes = c.http.newBuilder().callTimeout(8, java.util.concurrent.TimeUnit.SECONDS).build()
            .newCall(req).execute().use { r ->
                if (!r.isSuccessful) return null
                val body = r.body ?: return null
                if (body.contentLength() > 2_000_000) return null
                body.source().let { src -> src.request(2_000_001); if (src.buffer.size > 2_000_000) return null; src.buffer.readByteArray() }
            }
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 128 && bounds.outHeight / (sample * 2) >= 128) sample *= 2
        return android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
    }
}

/** Stations at (nearly) the same spot on the map, to pick from. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun StationStackSheet(
    stations: List<Station>,
    favoriteIds: Set<String>,
    currentId: String?,
    onDismiss: () -> Unit,
    onPlay: (Station) -> Unit,
    onToggleFavorite: (Station) -> Unit,
) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            androidx.compose.ui.res.pluralStringResource(R.plurals.map_stack_fmt, stations.size, stations.size),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            items(stations.size, key = { stations[it].id }) { i ->
                val st = stations[i]
                StationRow(st, st.id in favoriteIds, st.id == currentId, onClick = { onPlay(st) }, onToggleFavorite = { onToggleFavorite(st) })
            }
        }
    }
}
