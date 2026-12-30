package com.israeliradio.app.win

import android.content.Context
import com.israeliradio.app.Diag
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** Choices only a computer has. */
object WinPrefs {
    private val p get() = DesktopContext.app!!.getSharedPreferences("window", Context.MODE_PRIVATE)
    private val _tray by lazy { MutableStateFlow(if (p.contains("tray")) p.getBoolean("tray", true) else null) }
    /** Goes on playing after the window is closed; null: not asked yet. */
    val tray: StateFlow<Boolean?> get() = _tray
    fun setTray(on: Boolean) { p.edit().putBoolean("tray", on).apply(); _tray.value = on }
    private val _keys by lazy { MutableStateFlow(p.getBoolean("mediaKeys", true)) }
    val mediaKeys: StateFlow<Boolean> get() = _keys
    fun setMediaKeys(on: Boolean) { p.edit().putBoolean("mediaKeys", on).apply(); _keys.value = on }

    private const val RUN = "Software\\Microsoft\\Windows\\CurrentVersion\\Run"
    /** The installed program itself; null while it runs from its sources. */
    private val exe: String? get() = System.getProperty("jpackage.app-path")?.takeIf { File(it).exists() }
    private val _start by lazy { MutableStateFlow(runCatching { Windows.here && Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, RUN, Own.NAME) }.getOrDefault(false)) }
    val atStart: StateFlow<Boolean> get() = _start
    fun setAtStart(on: Boolean) {
        if (!Windows.here) return; val e = exe
        runCatching { if (!on) { if (Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, RUN, Own.NAME)) Advapi32Util.registryDeleteValue(WinReg.HKEY_CURRENT_USER, RUN, Own.NAME) } else if (e != null) Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, RUN, Own.NAME, "\"$e\" --quiet") else return }.onSuccess { _start.value = on }.onFailure { Diag.log("app", "opening with Windows: ${it.javaClass.simpleName}") }
    }
}
