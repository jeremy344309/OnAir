package com.israeliradio.app.playback

import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager

/**
 * Keeps the phone (and Wi-Fi) awake for a while, with a timeout so a forgotten hold can never
 * drain the battery. Used while the player waits to reconnect and while recording, when the
 * player itself isn't holding its own lock.
 */
class WakeHold(context: Context, tag: String) {
    private val wake = runCatching {
        context.getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OnAir:$tag")?.apply { setReferenceCounted(false) }
    }.getOrNull()
    @Suppress("DEPRECATION")
    private val wifi = runCatching {
        context.applicationContext.getSystemService(WifiManager::class.java)
            ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "OnAir:$tag")?.apply { setReferenceCounted(false) }
    }.getOrNull()

    /** Holds for up to [ms] (renewing an existing hold). */
    fun hold(ms: Long) {
        runCatching { wake?.acquire(ms) }
        runCatching { if (wifi?.isHeld != true) wifi?.acquire() }
        wifiUntil = System.currentTimeMillis() + ms
    }

    @Volatile private var wifiUntil = 0L

    /** Wi-Fi locks have no timeout of their own: call this regularly (or [release]). */
    fun expire() { if (System.currentTimeMillis() > wifiUntil) release() }

    fun release() {
        runCatching { if (wake?.isHeld == true) wake.release() }
        runCatching { if (wifi?.isHeld == true) wifi.release() }
    }

    val held: Boolean get() = wake?.isHeld == true
}
