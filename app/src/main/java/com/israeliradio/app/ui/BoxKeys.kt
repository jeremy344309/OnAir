package com.israeliradio.app.ui

import android.view.KeyEvent

/** The remote's keys, before anything on the screen sees them; the newest screen is asked first. */
class BoxKeys {
    private val handlers = ArrayList<(KeyEvent) -> Boolean>()
    fun push(h: (KeyEvent) -> Boolean) { handlers += h }
    fun pop(h: (KeyEvent) -> Boolean) { handlers -= h }
    fun dispatch(e: KeyEvent): Boolean = handlers.lastOrNull()?.invoke(e) == true
}
