package com.israeliradio.app.win

import com.israeliradio.app.Diag
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.KnownFolders
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.platform.win32.Shell32Util
import com.sun.jna.platform.win32.WinReg
import com.sun.jna.ptr.PointerByReference
import java.util.concurrent.ConcurrentHashMap

/** What the app asks of Windows itself. Everywhere else (the tests) the answers are plain ones. */
object Windows {
    val here = System.getProperty("os.name").orEmpty().startsWith("Windows")

    // ------------------------------------------------------------ awake
    private val reasons = ConcurrentHashMap<String, Long>(); private var set = 0
    /** While something plays the computer doesn't fall asleep; while a picture plays the screen stays on. [ms]: at most so long. */
    fun awake(why: String, on: Boolean, ms: Long = Long.MAX_VALUE / 4, screen: Boolean = false) { val k = if (screen) "screen:$why" else why; if (on) reasons[k] = System.currentTimeMillis() + ms else reasons.remove(k); wakeLoop }
    private val wakeLoop: Thread by lazy { Thread({ while (true) { runCatching { val t = System.currentTimeMillis(); reasons.entries.removeIf { it.value < t }; val want = if (reasons.isEmpty()) 0 else 1 or (if (reasons.keys.any { it.startsWith("screen:") }) 2 else 0); if (here && want != set) { Kernel32.INSTANCE.SetThreadExecutionState(0x80000000.toInt() or want); set = want } }; Thread.sleep(1_000) } }, "awake").apply { isDaemon = true; start() } }

    // ------------------------------------------------------------ the sound device
    private fun Pointer.call(i: Int, vararg a: Any?): Int = Function.getFunction(getPointer(0).getPointer(i * 8L)).invokeInt(arrayOf(this, *a))
    private fun Pointer.release() { runCatching { call(2) } }
    private var com = false
    /** "Headphones (WH-1000XM4)": where Windows sends the sound; null when it can't be told. */
    @Synchronized fun soundDevice(): String? {
        if (!here) return null; if (!com) { Ole32.INSTANCE.CoInitializeEx(null, 0); com = true }
        val e = PointerByReference(); if (Ole32.INSTANCE.CoCreateInstance(Guid.GUID("{BCDE0395-E52F-467C-8E3D-C4579291692E}"), null, 23, Guid.GUID("{A95664D2-9614-4F35-A746-DE8DB63617E6}"), e).toInt() != 0) return null
        val list = e.value; try {
            val d = PointerByReference(); if (list.call(4, 0, 1, d) != 0) return null; val dev = d.value
            try { val s = PointerByReference(); if (dev.call(4, 0, s) != 0) return null; val store = s.value
                try { val key = Memory(20); val g = Guid.GUID("{A45C254E-DF1C-4EFD-8020-67D146A850E0}").toByteArray(); key.setInt(0, java.nio.ByteBuffer.wrap(g, 0, 4).int); key.setShort(4, java.nio.ByteBuffer.wrap(g, 4, 2).short); key.setShort(6, java.nio.ByteBuffer.wrap(g, 6, 2).short); key.write(8, g, 8, 8); key.setInt(16, 14)
                    val v = Memory(24); v.clear(); if (store.call(5, key, v) != 0) return null; return if (v.getShort(0).toInt() == 31) v.getPointer(8)?.let { p -> p.getWideString(0).also { Ole32.INSTANCE.CoTaskMemFree(p) } } else null
                } finally { store.release() } } finally { dev.release() } } finally { list.release() }
    }

    // ------------------------------------------------------------ how Windows looks
    private fun number(root: WinReg.HKEY, path: String, name: String): Int? = if (!here) null else runCatching { if (Advapi32Util.registryValueExists(root, path, name)) Advapi32Util.registryGetIntValue(root, path, name) else null }.getOrNull()
    fun dark(): Boolean = number(WinReg.HKEY_CURRENT_USER, "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", "AppsUseLightTheme") == 0
    /** The accent color as 0xRRGGBB. */
    fun accent(): Int? = number(WinReg.HKEY_CURRENT_USER, "Software\\Microsoft\\Windows\\DWM", "AccentColor")?.let { v -> (v and 0xFF shl 16) or (v and 0xFF00) or (v shr 16 and 0xFF) }
    /** Settings → Accessibility → "Animation effects" is off. */
    fun still(): Boolean = if (!here || System.getProperty("onair.moves") != null) false else runCatching { val m = Memory(4); m.setInt(0, 1); Function.getFunction("user32", "SystemParametersInfoW").invokeInt(arrayOf<Any?>(0x1042, 0, m, 0)); m.getInt(0) == 0 }.getOrDefault(false)
    fun saving(): Boolean = if (!here) false else runCatching { val s = Memory(12); Function.getFunction("kernel32", "GetSystemPowerStatus").invokeInt(arrayOf<Any?>(s)); s.getByte(4).toInt() == 1 }.getOrDefault(false)
    /** The title bar takes the app's color (Windows 11) or at least its darkness (Windows 10). */
    fun titleBar(w: java.awt.Window, dark: Boolean, color: Int) { if (!here) return; runCatching {
        val h = Native.getWindowPointer(w) ?: return; val f = Function.getFunction("dwmapi", "DwmSetWindowAttribute"); fun set(k: Int, v: Int) { val m = Memory(4); m.setInt(0, v); f.invokeInt(arrayOf<Any?>(h, k, m, 4)) }
        set(20, if (dark) 1 else 0); val bgr = (color and 0xFF shl 16) or (color and 0xFF00) or (color shr 16 and 0xFF); set(35, bgr); set(34, bgr)
    } }

    // ------------------------------------------------------------ the connection
    /** Watches whether there is a connection, and whether the computer was asleep (the clock jumped). */
    fun watch(back: () -> Unit, woke: () -> Unit) { Thread({ var last = System.currentTimeMillis(); var n = 0; var seen: Boolean? = null; while (true) { Thread.sleep(3_000); val t = System.currentTimeMillis(); if (t - last > 25_000) { Diag.log("life", "the computer was asleep for ${(t - last) / 1000} s"); woke() }; last = t
        runCatching { val on = java.net.NetworkInterface.getNetworkInterfaces().asSequence().any { it.isUp && !it.isLoopback && !it.isVirtual && it.interfaceAddresses.any { a -> a.address is java.net.Inet4Address && !a.address.isLinkLocalAddress || a.address is java.net.Inet6Address && !a.address.isLinkLocalAddress && !a.address.isLoopbackAddress } }; if (on != android.net.ConnectivityManager.online) { android.net.ConnectivityManager.online = on; Diag.log("life", if (on) "connected" else "no connection"); if (on) back() } }
        if (++n % 10 == 1) { android.os.PowerManager.saving = saving(); WinCom.metered()?.let { if (it != android.net.ConnectivityManager.metered) { android.net.ConnectivityManager.metered = it; Diag.log("life", if (it) "the connection is counted" else "the connection isn't counted") } } }
        // (Computers with virtual networks always seem connected: what Windows says of the internet counts when it comes back.)
        val net = WinCom.internet(); if (net == true && seen == false) { Diag.log("life", "the internet is back"); back() }; if (net != null) seen = net
    } }, "watch").apply { isDaemon = true; start() } }

    /** "Music", "Downloads": where they really are (they can be moved, to another disk or into OneDrive). */
    fun folder(name: String): java.io.File { val id = when (name) { "Music" -> KnownFolders.FOLDERID_Music; else -> KnownFolders.FOLDERID_Downloads }; return runCatching { if (here) java.io.File(Shell32Util.getKnownFolderPath(id)) else null }.getOrNull() ?: java.io.File(System.getProperty("user.home"), name) }
    fun open(link: String) { runCatching { if (here) ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", link).start() else java.awt.Desktop.getDesktop().browse(java.net.URI(link)) }.onFailure { Diag.log("app", "couldn't open a link: ${it.javaClass.simpleName}") } }
    fun showFile(f: java.io.File) { runCatching { if (here) ProcessBuilder("explorer.exe", "/select,", f.absolutePath).start() else java.awt.Desktop.getDesktop().open(f.parentFile) } }
}
