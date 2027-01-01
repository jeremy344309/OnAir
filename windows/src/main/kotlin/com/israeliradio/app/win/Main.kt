package com.israeliradio.app.win

import androidx.activity.compose.BackStack
import androidx.activity.compose.LocalBackStack
import androidx.activity.result.contract.FileDialogs
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.material3.Button
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.israeliradio.app.Diag
import com.israeliradio.app.R
import com.israeliradio.app.RadioApp
import com.israeliradio.app.ui.OwnDrawingFetcher
import com.israeliradio.app.ui.PlayerViewModel
import com.israeliradio.app.ui.theme.OnAirTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.awt.Dimension
import java.io.File
import java.util.Locale

/** Where the app keeps its things, and the libraries that lie beside it. */
fun startApp(speaker: Speaker = LineSpeaker()): RadioApp {
    val dir = System.getProperty("onair.dir")?.let(::File) ?: File(System.getenv("APPDATA") ?: System.getProperty("user.home"), Own.NAME); dir.mkdirs()
    val beside = File(System.getProperty("compose.application.resources.dir") ?: System.getProperty("onair.beside") ?: ".")
    coil3.SingletonImageLoader.setSafe { c -> coil3.ImageLoader.Builder(c).components { add(OwnDrawingFetcher.Factory()); add(OwnDrawingFetcher.Key()); add(coil3.network.okhttp.OkHttpNetworkFetcherFactory(callFactory = { app!!.container.http })); add(coil3.svg.SvgDecoder.Factory()) }.memoryCache { coil3.memory.MemoryCache.Builder().maxSizeBytes(120L shl 20).build() }.diskCache { coil3.disk.DiskCache.Builder().directory(okio.Path.Companion.run { File(app!!.cacheDir, "pictures").absolutePath.toPath() }).maxSizeBytes(300L shl 20).build() }.build() }
    return RadioApp(DesktopContext(dir, File(beside, "models")), speaker).also { app = it; it.onCreate() }
}
private var app: RadioApp? = null

fun main(args: Array<String>) {
    System.setProperty("skiko.rendering.windows.direct3DSynchronousLiveResize", "true"); System.setProperty("nucleus.app.aumid", Own.ID)
    val dir = File(System.getProperty("onair.dir") ?: File(System.getenv("APPDATA") ?: System.getProperty("user.home"), Own.NAME).path).apply { mkdirs() }; val opened = kotlinx.coroutines.channels.Channel<List<File>>(8, kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST); val called = MutableStateFlow(0)
    fun files(l: List<String>) = l.filter { !it.startsWith("--") }.map(::File).filter { it.exists() }
    if (WinCom.reader) System.setProperty("javax.accessibility.assistive_technologies", "com.sun.java.accessibility.AccessBridge")
    val args = WinCom.arguments() ?: args.toList(); WinCom.letForward()
    if (!OnlyOne(dir).first(args) { l -> files(l).let { if (it.isNotEmpty()) opened.trySend(it) }; called.value++ }) return
    WinCom.sign(); files(args).let { if (it.isNotEmpty()) opened.trySend(it) }; val a = startApp(); Runtime.getRuntime().addShutdownHook(Thread { if (ended.compareAndSet(false, true)) runCatching { a.keep() } })
    application { OnAirWindow(a, onClose = { a.end(); exitApplication() }, quiet = "--quiet" in args, opened = opened, called = called) }
}
/** What was going on is brought to its end: a recording is whole, every place and setting is on the disk. */
fun RadioApp.end() { if (!ended.compareAndSet(false, true)) return; closing = true; player.end(); container.tv.stop(); keep() }
private val ended = java.util.concurrent.atomic.AtomicBoolean()
/** (Also when Windows shuts down and ends the program itself.) */
internal fun RadioApp.keep() { kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(3_000) { runCatching { container.recorder.finish() }; delay(250) } }; DesktopContext.root?.flush(); Diag.flush() }

/** The app's words, direction, colors and size for everything inside. */
@Composable
fun FrameWindowScope.Inside(a: RadioApp, vm: PlayerViewModel, state: WindowState, content: @Composable () -> Unit) {
    val chosen by AppCompatDelegate.now.collectAsState(); val locale = remember(chosen) { uiLocale(chosen) }
    val rtl = locale.language == "he" || locale.language == "iw"; val conf = remember(locale, state.size) { android.content.res.Configuration().apply { setLocale(locale); screenWidthDp = state.size.width.value.toInt(); screenHeightDp = state.size.height.value.toInt() } }
    val ctx = remember(a, locale) { a.createConfigurationContext(android.content.res.Configuration().apply { setLocale(locale) }) }; LaunchedEffect(rtl) { a.container.tvChannels.shownIn(rtl); vm.wordsChanged() }
    val theme by vm.theme.collectAsState(); val look by vm.look.collectAsState()
    CompositionLocalProvider(com.israeliradio.app.web.LocalOwnWindow provides window, LocalContext provides ctx, LocalConfiguration provides conf, LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        OnAirTheme(theme, look) { val bar = MaterialTheme.colorScheme.background.toArgb(); val dark = com.israeliradio.app.ui.theme.LocalOnAirStyle.current.dark; LaunchedEffect(bar, dark) { repeat(3) { Windows.titleBar(window, dark, bar and 0xFFFFFF); delay(300) } }; CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface, content = content) }
    }
}

@Composable
fun ApplicationScope.OnAirWindow(a: RadioApp, onClose: () -> Unit, quiet: Boolean = false, opened: kotlinx.coroutines.channels.Channel<List<File>> = kotlinx.coroutines.channels.Channel(), called: StateFlow<Int> = MutableStateFlow(0), onReady: (java.awt.Window, WindowActs, PlayerViewModel) -> Unit = { _, _, _ -> }) {
    val vm = remember { PlayerViewModel(a) }; val prefs = remember { a.getSharedPreferences("window", 0) }; val place = remember { mutableStateOf(Place.HOME) }; val scope = rememberCoroutineScope()
    var full by remember { mutableStateOf(false) }; var mini by remember { mutableStateOf(false) }; var away by remember { mutableStateOf(false) }; var asking by remember { mutableStateOf(false) }; val stack = remember { BackStack() }
    val screen = remember { java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration.let { it.bounds.width to it.bounds.height } }
    val state = rememberWindowState(size = DpSize(prefs.getInt("w", minOf(1380, screen.first * 9 / 10)).dp, prefs.getInt("h", minOf(860, screen.second * 9 / 10)).dp), position = if (prefs.contains("x") && onScreen(prefs.getInt("x", 0), prefs.getInt("y", 0))) WindowPosition(prefs.getInt("x", 0).dp, prefs.getInt("y", 0).dp) else WindowPosition(androidx.compose.ui.Alignment.Center), placement = if (prefs.getBoolean("max", false)) WindowPlacement.Maximized else WindowPlacement.Floating, isMinimized = quiet)
    val asks = remember { kotlinx.coroutines.flow.MutableSharedFlow<Place>(extraBufferCapacity = 8) }; val acts = WindowActs(full, { on -> full = on }, { mini = true }, place, { asks.tryEmit(it) }, asks)
    // The window's place and size are kept for the next time.
    LaunchedEffect(state.size, state.position, state.placement) { delay(600); if (state.placement == WindowPlacement.Floating) prefs.edit().putInt("w", state.size.width.value.toInt()).putInt("h", state.size.height.value.toInt()).putInt("x", state.position.x.value.takeIf { !it.isNaN() }?.toInt() ?: 0).putInt("y", state.position.y.value.takeIf { !it.isNaN() }?.toInt() ?: 0).apply(); prefs.edit().putBoolean("max", state.placement == WindowPlacement.Maximized).apply() }
    val icon = androidx.compose.ui.graphics.painter.BitmapPainter(remember { androidx.compose.ui.res.loadImageBitmap(RadioApp::class.java.getResourceAsStream("/icon.png")!!) })
    val ui by vm.ui.collectAsState(); val tv by a.container.tv.state.collectAsState(); val tray by WinPrefs.tray.collectAsState()
    val name = (if (tv.channel != null && !ui.wantsToPlay) tv.channel?.displayName(com.israeliradio.app.playback.isHebrewUi(a)) else ui.takeIf { it.wantsToPlay }?.title)?.let { "$it – ${Own.NAME}" } ?: Own.NAME
    // Closing: what plays goes on beside the clock, if that is what you chose.
    val plays = ui.wantsToPlay || tv.channel != null && tv.wantsToPlay; val rec by vm.recordingState.collectAsState()
    val closing = { full = false; if (!plays && rec == null || tray == false && rec == null) onClose() else if (tray == true) away = true else { state.isMinimized = false; asking = true } }
    val back = { away = false; mini = false; state.isMinimized = false }
    val open = remember { mutableStateOf<java.awt.Window?>(null) }; val front = { back(); scope.launch { delay(80); open.value?.let { w -> w.toFront(); w.requestFocus() } } }
    // Esc and F11 while a web page has the keys.
    val pageKeys by androidx.compose.runtime.rememberUpdatedState<(Int) -> Unit> { k -> val p = a.container.tv.web.player; val s = p.state.value
        if (k == 122) { if (!mini) full = !full } else if (p.leaveFull()) Unit else if (full) full = false else if (mini) mini = false else if (s.original && !s.byItself) p.original(false) else stack.back() }
    LaunchedEffect(Unit) { com.israeliradio.app.web.WebStage.key = { k -> pageKeys(k) } }
    LaunchedEffect(Unit) { called.collect { if (it > 0) front() } }; LaunchedEffect(Unit) { for (l in opened) dropped(a, acts, l) }
    remember { NowKeys(a.container, vm, a.player, scope) }; remember { Windows.watch({ scope.launch { a.player.retryNow(); a.container.tv.connectionBack() } }, { scope.launch { a.player.wokeUp(); a.container.tv.wokeUp() } }) }
    Window(onCloseRequest = closing, state = state, visible = !mini && !away, title = name, icon = icon, onPreviewKeyEvent = { e -> keys(e, a, vm, acts) }, onKeyEvent = { e -> plainKeys(e, a, vm, acts, stack) }) {
        LaunchedEffect(Unit) { open.value = window; window.minimumSize = Dimension(760, 560); a.container.wake(); vm.onForeground(); FileDialogs.show = { k, n, done -> choose(window, k, n, done) }; a.container.updates.close = onClose; onReady(window, acts, vm) }
        LaunchedEffect(state.position, state.size) { a.container.tv.screenHeight = window.graphicsConfiguration.device.displayMode.height; android.provider.Settings.still = Windows.still() }
        DropFiles(a, vm, acts); MouseBack(); androidx.compose.runtime.SideEffect { a.container.deviceCheck.let { it.window = window; it.acts = acts; it.back = stack::back } }
        CompositionLocalProvider(LocalBackStack provides stack) { Inside(a, vm, state) { com.israeliradio.app.ui.CheckHost(vm) { Shell(vm, acts) }; if (asking) CloseQuestion(rec != null, { asking = false }) { keep -> asking = false; if (rec == null || tray == null) WinPrefs.setTray(keep); if (keep) away = true else onClose() } } }
        if (full) FullWindow(a, vm, icon, window, acts, onGuide = { acts.go(Place.GUIDE) }, { e -> keys(e, a, vm, acts) }) { e, st -> plainKeys(e, a, vm, acts, st) }
    }
    if (mini) MiniWindow(a, vm, icon) { mini = false }
    if (away) { val r = remember(tray) { a.createConfigurationContext(android.content.res.Configuration().apply { setLocale(uiLocale()) }).resources }; val onTv = tv.channel != null && !ui.wantsToPlay
        ClockIcon(name, listOf(r.getString(R.string.tray_open) to { front(); Unit }, r.getString(if (plays) R.string.pause else R.string.play) to { if (onTv) a.container.tv.togglePlay() else vm.togglePlay() }, r.getString(R.string.next) to { if (onTv) a.container.tv.zap(1) else vm.next() }, null, r.getString(R.string.tray_quit) to { onClose() })) { front() }
    }
}
@Composable
private fun CloseQuestion(records: Boolean, onCancel: () -> Unit, answer: (Boolean) -> Unit) = androidx.compose.material3.AlertDialog(onCancel, title = { Text(stringResource(R.string.close_ask)) }, text = { Text((if (records) stringResource(R.string.close_records) + "\n\n" else "") + stringResource(R.string.close_ask_text)) }, confirmButton = { Button({ answer(true) }) { Text(stringResource(R.string.close_keep)) } }, dismissButton = { TextButton({ answer(false) }) { Text(stringResource(R.string.close_quit)) } })
/** The language chosen in the app, or the one Windows speaks. */
fun uiLocale(chosen: androidx.core.os.LocaleListCompat = AppCompatDelegate.now.value): Locale = if (chosen.isEmpty) Locale.getDefault().let { if (it.language == "he" || it.language == "iw") Locale.forLanguageTag("he") else Locale.ENGLISH } else Locale.forLanguageTag(chosen.toLanguageTags())
fun onScreen(x: Int, y: Int) = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.any { d -> d.defaultConfiguration.bounds.let { b -> x > b.x - 200 && x < b.x + b.width - 100 && y >= b.y - 10 && y < b.y + b.height - 80 } }

/** Keys with Ctrl, and those of their own: they work wherever the keys are (while writing, the ones for moving in the words stay there). */
fun keys(e: KeyEvent, a: RadioApp, vm: PlayerViewModel, acts: WindowActs): Boolean {
    if (e.type != KeyEventType.KeyDown) return false; val tv = a.container.tv; val onTv = tv.state.value.channel != null && !vm.ui.value.wantsToPlay; val p = a.player
    if (e.key == Key.F11) { if (onTv && (acts.full || acts.place.value == Place.TV)) acts.setFull(!acts.full); return true }
    // (AltGr says Ctrl and Alt: that is writing.)
    if (!e.isCtrlPressed || e.isAltPressed) return false
    fun go(x: Place): Boolean { if (acts.full) acts.setFull(false); acts.go(x); return true }
    when (e.key) { Key.F, Key.K -> return go(Place.SEARCH); Key.One -> return go(Place.HOME); Key.Two -> return go(Place.RADIO); Key.Three -> return go(Place.TV); Key.Four -> return go(Place.GUIDE); Key.Five -> return go(Place.MEDIA); Key.M -> { acts.setFull(false); acts.mini(); return true }; else -> Unit }
    if (writing()) return false
    when (e.key) { Key.DirectionRight -> if (onTv) tv.zap(1) else vm.next(); Key.DirectionLeft -> if (onTv) tv.zap(-1) else vm.previous(); Key.DirectionUp -> if (onTv) tv.volume += .05f else p.volume += .05f; Key.DirectionDown -> if (onTv) tv.volume -= .05f else p.volume -= .05f; else -> return false }
    return true
}
/** Single keys: only when nothing on the page, no open window and no field for writing wanted them. */
fun plainKeys(e: KeyEvent, a: RadioApp, vm: PlayerViewModel, acts: WindowActs, stack: BackStack): Boolean {
    if (e.type != KeyEventType.KeyDown || e.isCtrlPressed) return false; val tv = a.container.tv; val onTv = tv.state.value.channel != null && !vm.ui.value.wantsToPlay; val p = a.player
    if (e.key == Key.Escape || e.isAltPressed && e.key == Key.DirectionLeft) return stack.back()
    if (writing() || e.isAltPressed) return false
    return when (e.key) {
        Key.Spacebar, Key.MediaPlayPause -> { if (onTv) tv.togglePlay() else vm.togglePlay(); true }
        Key.F -> { if (onTv && (acts.full || acts.place.value == Place.TV)) acts.setFull(!acts.full); true }
        Key.M -> { if (onTv) tv.muted = !tv.muted else p.muted = !p.muted; true }
        Key.PageUp, Key.DirectionRight -> if (onTv && acts.full) { tv.zap(1); true } else false; Key.PageDown, Key.DirectionLeft -> if (onTv && acts.full) { tv.zap(-1); true } else false
        Key.DirectionUp -> if (acts.full) { tv.volume += .05f; true } else false; Key.DirectionDown -> if (acts.full) { tv.volume -= .05f; true } else false
        else -> false
    }
}
/** The mouse's side button does what Esc does, wherever the pointer is: it closes what is on top, or leads to the page before. */
@Composable
private fun MouseBack() = androidx.compose.runtime.DisposableEffect(Unit) {
    val l = java.awt.event.AWTEventListener { e -> if (e is java.awt.event.MouseEvent && e.id == java.awt.event.MouseEvent.MOUSE_PRESSED && e.button == 4) {
        e.consume(); val on = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner ?: e.component
        for (id in listOf(java.awt.event.KeyEvent.KEY_PRESSED, java.awt.event.KeyEvent.KEY_RELEASED)) java.awt.Toolkit.getDefaultToolkit().systemEventQueue.postEvent(java.awt.event.KeyEvent(on, id, System.currentTimeMillis(), 0, java.awt.event.KeyEvent.VK_ESCAPE, java.awt.event.KeyEvent.CHAR_UNDEFINED))
    } }
    if (Windows.here) java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(l, java.awt.AWTEvent.MOUSE_EVENT_MASK); onDispose { java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(l) }
}
/** The field for writing that has the keys now. */
@Volatile private var writer: Any? = null
fun writes(who: Any, on: Boolean) { if (on) writer = who else if (writer === who) writer = null }
private fun writing() = writer != null

/** Windows' own dialogs for files and folders. */
private fun choose(w: java.awt.Window, k: FileDialogs.Kind, name: String?, done: (File?) -> Unit) {
    if (k == FileDialogs.Kind.FOLDER && Windows.here) { WinCom.chooseFolder(w, Windows.folder("Music").takeIf { it.exists() }) { f -> javax.swing.SwingUtilities.invokeLater { done(f) } }; return }
    javax.swing.SwingUtilities.invokeLater { done(runCatching { java.awt.FileDialog(w as java.awt.Frame, null as String?, if (k == FileDialogs.Kind.SAVE) java.awt.FileDialog.SAVE else java.awt.FileDialog.LOAD).run { if (name != null) file = name; isVisible = true; val f = file; val d = directory; if (f != null && d != null) File(d, f) else null } }.onFailure { Diag.log("app", "dialog: ${it.javaClass.simpleName}") }.getOrNull()) }
}
