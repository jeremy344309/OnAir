package com.israeliradio.app.data

/**
 * While "Test this device" runs, nothing it does may stay: no favorites, recently played, song history,
 * listening statistics, positions or settings. Every place that saves asks here first. It is only in
 * memory, so an app that starts again always saves.
 */
object Quiet {
    @Volatile var on = false
}
