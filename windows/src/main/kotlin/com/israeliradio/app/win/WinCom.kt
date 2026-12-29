package com.israeliradio.app.win

import com.israeliradio.app.Diag
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import java.io.File
import kotlin.concurrent.thread

/** Small things that Windows only answers through its component model. */
object WinCom {
    fun Pointer.call(i: Int, vararg a: Any?): Int = Function.getFunction(getPointer(0).getPointer(i * 8L)).invokeInt(arrayOf(this, *a))
    private fun make(cls: String, face: String): Pointer? { val p = PointerByReference(); return if (Ole32.INSTANCE.CoCreateInstance(Guid.GUID(cls), null, 23, Guid.GUID(face), p).toInt() == 0) p.value else null }

    /** Windows' own window for choosing a folder. Waits on a thread of its own; [done] gets the folder or null. */
    fun chooseFolder(owner: java.awt.Window, start: File?, done: (File?) -> Unit) = thread(isDaemon = true, name = "folder") {
        val r = runCatching { Ole32.INSTANCE.CoInitializeEx(null, 2); try { val d = make("{DC1C5A9C-E88A-4DDE-A5A1-60F82A20AEF7}", "{D57C7288-D4AD-4768-BE02-9D969532D960}") ?: error("no dialog")
            try {
                val o = IntByReference(); d.call(10, o); d.call(9, o.value or 0x20 or 0x40)
                if (start != null) { val item = PointerByReference(); val hr = Function.getFunction("shell32", "SHCreateItemFromParsingName").invokeInt(arrayOf<Any?>(WString(start.absolutePath), null, Guid.GUID("{43826D1E-E718-42EE-BC55-A1E261C37BFE}").apply { write() }.pointer, item)); if (hr == 0) { d.call(11, item.value); item.value.call(2) } }
                if (d.call(3, Native.getWindowPointer(owner)) != 0) null else { val item = PointerByReference(); if (d.call(20, item) != 0) null else try { val s = PointerByReference(); if (item.value.call(5, 0x80058000.toInt(), s) != 0) null else File(s.value.getWideString(0)).also { Ole32.INSTANCE.CoTaskMemFree(s.value) } } finally { item.value.call(2) } }
            } finally { d.call(2) } } finally { Ole32.INSTANCE.CoUninitialize() } }.onFailure { Diag.log("app", "choosing a folder: ${it.javaClass.simpleName}") }
        done(r.getOrNull())
    }

    /** Whether Windows sees the internet, and whether what is used of it is counted (a phone's hotspot). Null: it doesn't say. Always on the same thread. */
    fun internet(): Boolean? = runCatching { ready(); val m = make("{DCB00C01-570F-4A9B-8D69-199FDBA5723B}", "{DCB00000-570F-4A9B-8D69-199FDBA5723B}") ?: return null; try { val v = Memory(4); v.clear(); if (m.call(11, v) != 0) null else v.getShort(0).toInt() != 0 } finally { m.call(2) } }.getOrNull()
    fun metered(): Boolean? = runCatching { ready(); val m = make("{DCB00C01-570F-4A9B-8D69-199FDBA5723B}", "{DCB00008-570F-4A9B-8D69-199FDBA5723B}") ?: return null; try { val v = IntByReference(); if (m.call(3, v, null) != 0) null else v.value and 6 != 0 } finally { m.call(2) } }.getOrNull()
    private val begun = ThreadLocal.withInitial { false }
    private fun ready() { if (!begun.get()) { Ole32.INSTANCE.CoInitializeEx(null, 0); begun.set(true) } }

    /** What the program was started with, letter for letter (Java's own list loses Hebrew names on an English Windows). */
    fun arguments(): List<String>? = runCatching {
        if (!Windows.here || System.getProperty("jpackage.app-path") == null) return null
        val line = Function.getFunction("kernel32", "GetCommandLineW").invokePointer(emptyArray()); val n = IntByReference(); val a = Function.getFunction("shell32", "CommandLineToArgvW").invokePointer(arrayOf<Any?>(line, n)) ?: return null
        List(n.value) { a.getPointer(it * 8L).getWideString(0) }.drop(1).also { Function.getFunction("kernel32", "LocalFree").invokePointer(arrayOf<Any?>(a)) }
    }.getOrNull()
    /** A sign for the installer that the app runs. */
    fun sign() { if (Windows.here) runCatching { Function.getFunction("kernel32", "CreateMutexW").invokePointer(arrayOf<Any?>(null, 0, WString("OnAir.Player.Running"))) } }
    /** Lets the program that runs already come to the front when it is asked to. */
    fun letForward() { if (Windows.here) runCatching { Function.getFunction("user32", "AllowSetForegroundWindow").invokeInt(arrayOf<Any?>(-1)) } }
    /** Somebody has the screen read aloud. */
    val reader: Boolean by lazy { Windows.here && runCatching { val m = Memory(4); m.setInt(0, 0); Function.getFunction("user32", "SystemParametersInfoW").invokeInt(arrayOf<Any?>(0x46, 0, m, 0)); m.getInt(0) != 0 }.getOrDefault(false) }
}
