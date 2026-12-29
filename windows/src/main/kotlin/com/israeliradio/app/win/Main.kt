package com.israeliradio.app.win

import androidx.activity.compose.BackStack
import androidx.activity.compose.LocalBackStack
import androidx.activity.result.contract.FileDialogs
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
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
import java.awt.Dimension
import java.io.File
import java.util.Locale

/** Where the app keeps its things, and the libraries that lie beside it. */
fun startApp(speaker: Speaker = LineSpeaker()): RadioApp {
    val dir = System.getProperty("onair.dir")?.let(::File) ?: File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "OnAir"); dir.mkdirs()
    val beside = File(System.getProperty("compose.application.resources.dir") ?: System.getProperty("onair.beside") ?: ".")
    coil3.SingletonImageLoader.setSafe { c -> coil3.ImageLoader.Builder(c).components { add(OwnDrawingFetcher.Factory()); add(OwnDrawingFetcher.Key()); add(coil3.network.okhttp.OkHttpNetworkFetcherFactory(callFactory = { app!!.container.http })); add(coil3.svg.SvgDecoder.Factory()) }.memoryCache { coil3.memory.MemoryCache.Builder().maxSizeBytes(120L shl 20).build() }.diskCache { coil3.disk.DiskCache.Builder().directory(okio.Path.Companion.run { File(dir, "cache/pictures").absolutePath.let { p -> okio.Path.Companion.run { p.toPath() } } }).maxSizeBytes(300L shl 20).build() }.build() }
    return RadioApp(DesktopContext(dir, File(beside, "models"))).also { app = it; it.onCreate() }
}
private var app: RadioApp? = null

fun main(args: Array<String>) {
    System.setProperty("skiko.rendering.windows.direct3DSynchronousLiveResize", "true"); System.setProperty("compose.swing.render.on.graphics", "false")
    val a = startApp()
    application { OnAirWindow(a, onClose = { a.player.end(); a.container.tv.stop(); Diag.flush(); exitApplication() }) }
}

/** The app's words, direction, colors and size for everything inside. */
@Composable
fun FrameWindowScope.Inside(a: RadioApp, vm: PlayerViewModel, state: WindowState, content: @Composable () -> Unit) {
    val chosen by AppCompatDelegate.now.collectAsState(); val locale = remember(chosen) { if (chosen.isEmpty) Locale.getDefault().let { if (it.language == "he" || it.language == "iw") Locale.forLanguageTag("he") else Locale.ENGLISH } else Locale.forLanguageTag(chosen.toLanguageTags()) }
    val rtl = locale.language == "he" || locale.language == "iw"; val conf = remember(locale, state.size) { android.content.res.Configuration().apply { setLocale(locale); screenWidthDp = state.size.width.value.toInt(); screenHeightDp = state.size.height.value.toInt() } }
    val ctx = remember(a, locale) { a.createConfigurationContext(android.content.res.Configuration().apply { setLocale(locale) }) }; LaunchedEffect(rtl) { a.container.tvChannels.shownIn(rtl) }
    val theme by vm.theme.collectAsState(); val look by vm.look.collectAsState()
    CompositionLocalProvider(LocalContext provides ctx, LocalConfiguration provides conf, LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        OnAirTheme(theme, look) { val bar = MaterialTheme.colorScheme.background.toArgb(); val dark = com.israeliradio.app.ui.theme.LocalOnAirStyle.current.dark; LaunchedEffect(bar, dark) { repeat(3) { Windows.titleBar(window, dark, bar and 0xFFFFFF); delay(300) } }; content() }
    }
}

@Composable
fun OnAirWindow(a: RadioApp, onClose: () -> Unit, onReady: (java.awt.Window, WindowActs, PlayerViewModel) -> Unit = { _, _, _ -> }) {
    val vm = remember { PlayerViewModel(a) }; val prefs = remember { a.getSharedPreferences("window", 0) }; val place = remember { mutableStateOf(Place.HOME) }; var full by remember { mutableStateOf(false) }; var mini by remember { mutableStateOf(false) }; val stack = remember { BackStack() }
    val screen = remember { java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration.let { it.bounds.width to it.bounds.height } }
    val state = rememberWindowState(size = DpSize(prefs.getInt("w", minOf(1380, screen.first * 9 / 10)).dp, prefs.getInt("h", minOf(860, screen.second * 9 / 10)).dp), position = if (prefs.contains("x") && onScreen(prefs.getInt("x", 0), prefs.getInt("y", 0))) WindowPosition(prefs.getInt("x", 0).dp, prefs.getInt("y", 0).dp) else WindowPosition(androidx.compose.ui.Alignment.Center), placement = if (prefs.getBoolean("max", false)) WindowPlacement.Maximized else WindowPlacement.Floating)
    var before by remember { mutableStateOf(WindowPlacement.Floating) }
    val acts = WindowActs(full, { on -> if (on != full) { full = on; if (on) { before = state.placement; state.placement = WindowPlacement.Fullscreen } else state.placement = before } }, { mini = true }, place)
    // The window's place and size are kept for the next time.
    LaunchedEffect(state.size, state.position, state.placement) { delay(600); if (state.placement == WindowPlacement.Floating) prefs.edit().putInt("w", state.size.width.value.toInt()).putInt("h", state.size.height.value.toInt()).putInt("x", state.position.x.value.takeIf { !it.isNaN() }?.toInt() ?: 0).putInt("y", state.position.y.value.takeIf { !it.isNaN() }?.toInt() ?: 0).apply(); if (state.placement != WindowPlacement.Fullscreen) prefs.edit().putBoolean("max", state.placement == WindowPlacement.Maximized).apply() }
    val icon = androidx.compose.ui.graphics.painter.BitmapPainter(remember { androidx.compose.ui.res.loadImageBitmap(RadioApp::class.java.getResourceAsStream("/icon.png")!!) })
    val title by vm.ui.collectAsState(); val tv by a.container.tv.state.collectAsState()
    val name = (if (tv.channel != null && !title.wantsToPlay) tv.channel?.displayName(false) else title.takeIf { it.wantsToPlay }?.title)?.let { "$it – OnAir" } ?: "OnAir"
    Window(onCloseRequest = onClose, state = state, visible = !mini, title = name, icon = icon, onPreviewKeyEvent = { e -> keys(e, a, vm, acts, stack) }) {
        LaunchedEffect(Unit) { window.minimumSize = Dimension(760, 560); a.container.wake(); vm.onForeground(); FileDialogs.show = { k, n, done -> choose(window, k, n, done) }; a.container.updates.close = onClose; onReady(window, acts, vm) }
        LaunchedEffect(Unit) { a.container.tv.screenHeight = window.graphicsConfiguration.device.displayMode.height; android.provider.Settings.still = Windows.still() }
        DropFiles(a, vm, acts)
        CompositionLocalProvider(LocalBackStack provides stack) { Inside(a, vm, state) { Shell(vm, acts) } }
    }
    if (mini) MiniWindow(a, vm, icon) { mini = false }
}
private fun onScreen(x: Int, y: Int) = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.any { d -> d.defaultConfiguration.bounds.let { b -> x > b.x - 200 && x < b.x + b.width - 100 && y >= b.y - 10 && y < b.y + b.height - 80 } }

/** Keys that work everywhere, unless somebody is writing. */
private fun keys(e: KeyEvent, a: RadioApp, vm: PlayerViewModel, acts: WindowActs, stack: BackStack): Boolean {
    if (e.type != KeyEventType.KeyDown) return false; val tv = a.container.tv; val onTv = tv.state.value.channel != null && !vm.ui.value.wantsToPlay; val p = a.player
    if (e.isCtrlPressed) return when (e.key) { Key.F, Key.K -> { acts.place.value = Place.SEARCH; true }; Key.One -> { acts.place.value = Place.HOME; true }; Key.Two -> { acts.place.value = Place.RADIO; true }; Key.Three -> { acts.place.value = Place.TV; true }; Key.Four -> { acts.place.value = Place.GUIDE; true }; Key.Five -> { acts.place.value = Place.MEDIA; true }
        Key.DirectionRight -> { if (onTv) tv.zap(1) else vm.next(); true }; Key.DirectionLeft -> { if (onTv) tv.zap(-1) else vm.previous(); true }; Key.DirectionUp -> { if (onTv) tv.volume += .05f else p.volume += .05f; true }; Key.DirectionDown -> { if (onTv) tv.volume -= .05f else p.volume -= .05f; true }; Key.M -> { acts.mini(); true }; else -> false }
    if (e.key == Key.Escape || e.isAltPressed && e.key == Key.DirectionLeft) return stack.back()
    if (writing()) return false
    return when (e.key) {
        Key.Spacebar, Key.MediaPlayPause -> { if (onTv) tv.togglePlay() else vm.togglePlay(); true }
        Key.F, Key.F11 -> { if (onTv && acts.place.value == Place.TV) acts.setFull(!acts.full); true }
        Key.M -> { if (onTv) tv.muted = !tv.muted else p.muted = !p.muted; true }
        Key.PageUp -> if (onTv && acts.full) { tv.zap(1); true } else false; Key.PageDown -> if (onTv && acts.full) { tv.zap(-1); true } else false
        Key.DirectionUp -> if (acts.full) { tv.volume += .05f; true } else false; Key.DirectionDown -> if (acts.full) { tv.volume -= .05f; true } else false
        Key.DirectionRight -> if (acts.full) { tv.zap(1); true } else false; Key.DirectionLeft -> if (acts.full) { tv.zap(-1); true } else false
        else -> false
    }
}
/** Set while a field for writing has the keys. */
@Volatile var writingNow = false
private fun writing() = writingNow

/** Windows' own dialogs for files and folders. */
private fun choose(w: java.awt.Window, k: FileDialogs.Kind, name: String?, done: (File?) -> Unit) = javax.swing.SwingUtilities.invokeLater {
    val r = runCatching { if (k == FileDialogs.Kind.FOLDER) Folders.ask(w) else java.awt.FileDialog(w as java.awt.Frame, null as String?, if (k == FileDialogs.Kind.SAVE) java.awt.FileDialog.SAVE else java.awt.FileDialog.LOAD).run { if (name != null) file = name; isVisible = true; val f = file; val d = directory; if (f != null && d != null) File(d, f) else null } }.onFailure { Diag.log("app", "dialog: ${it.javaClass.simpleName}") }.getOrNull(); done(r)
}
object Folders { fun ask(w: java.awt.Window): File? { val f = javax.swing.JFileChooser(File(System.getProperty("user.home"), "Music").takeIf { it.exists() }); f.fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY; return if (f.showOpenDialog(w) == javax.swing.JFileChooser.APPROVE_OPTION) f.selectedFile else null } }
