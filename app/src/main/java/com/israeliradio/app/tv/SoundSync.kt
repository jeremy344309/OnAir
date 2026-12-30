package com.israeliradio.app.tv

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Sound and picture moved against each other, in milliseconds: more than 0 lets the sound come later, less lets it come earlier.
 * One value belongs to this device (a speaker or a TV that is late with every channel), another to a channel; they add up.
 */
class SoundSync(context: Context, private val repo: TvRepository) {
    private val prefs = context.getSharedPreferences("tv_sync", Context.MODE_PRIVATE)
    private val _device = MutableStateFlow(prefs.getInt("ms", 0)); val device = _device.asStateFlow()
    fun channel(id: String): Int = repo.memory(id).delay ?: 0
    fun of(id: String?): Int = (_device.value + (id?.let(::channel) ?: 0)).coerceIn(-MOST, MOST)
    fun setDevice(ms: Int) { _device.value = ms.coerceIn(-MOST, MOST); prefs.edit().putInt("ms", _device.value).apply() }
    fun setChannel(id: String, ms: Int) = repo.remember(id) { it.copy(delay = ms.coerceIn(-MOST, MOST).takeIf { x -> x != 0 }) }
    companion object { const val MOST = 5_000; const val STEP = 50 }
}
