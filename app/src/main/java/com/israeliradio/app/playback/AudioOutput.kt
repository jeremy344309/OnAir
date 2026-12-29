package com.israeliradio.app.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where the sound comes out. [key] is what its equalizer settings are saved under; [name] a Bluetooth device's own name. */
data class AudioOutput(val key: String, val kind: Kind, val name: String? = null) {
    enum class Kind { SPEAKER, WIRED, BLUETOOTH, CAR }
    companion object {
        val SPEAKER = AudioOutput("speaker", Kind.SPEAKER)
        val WIRED = AudioOutput("wired", Kind.WIRED)
        val CAR = AudioOutput("car", Kind.CAR)
        /** A car's own Bluetooth can't be told from headphones, so each Bluetooth device is remembered by itself. */
        fun bluetooth(name: String) = AudioOutput("bt:$name", Kind.BLUETOOTH, name)
        /** The ones to show settings for; [saved]: the marks of those that have their own. */
        fun known(saved: Collection<String>) = listOf(SPEAKER, WIRED, CAR) + saved.filter { it.startsWith("bt:") }.map { bluetooth(it.removePrefix("bt:")) }
    }
}

/**
 * Follows which speaker, headphones or car the phone plays to. Bluetooth names are used only on
 * the equalizer page and in its settings, never in diagnostic reports.
 */
class OutputWatcher(context: Context) {
    private val am = context.getSystemService(AudioManager::class.java)
    private val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    @Volatile private var car = false
    private val _output = MutableStateFlow(AudioOutput.SPEAKER)
    val output: StateFlow<AudioOutput> = _output.asStateFlow()

    init {
        runCatching {
            am.registerAudioDeviceCallback(object : AudioDeviceCallback() {
                // The new route is chosen a moment after a device appears.
                override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = later()
                override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = later()
            }, handler)
        }
        refresh()
    }

    private val handler get() = MAIN
    private fun later() { refresh(); handler.postDelayed({ refresh() }, 1_200) }

    /** Android Auto is connected: the sound goes to the car, over the cable or Wi-Fi. */
    fun setCar(on: Boolean) { car = on; refresh() }

    fun refresh() { _output.value = runCatching { find() }.getOrDefault(AudioOutput.SPEAKER) }

    private fun find(): AudioOutput {
        if (car) return AudioOutput.CAR
        if (Build.VERSION.SDK_INT >= 33) am.getAudioDevicesForAttributes(media).firstOrNull()?.let { return of(it) }
        val all = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map(::of)
        return all.firstOrNull { it.kind == AudioOutput.Kind.BLUETOOTH } ?: all.firstOrNull { it.kind == AudioOutput.Kind.WIRED } ?: AudioOutput.SPEAKER
    }

    private fun of(d: AudioDeviceInfo): AudioOutput = when (d.type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 26 /* BLE headset */, 27 /* BLE speaker */, 30 /* BLE broadcast */, AudioDeviceInfo.TYPE_HEARING_AID ->
            AudioOutput.bluetooth(d.productName?.toString()?.trim()?.take(60)?.takeIf { it.isNotEmpty() } ?: "Bluetooth")
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL, AudioDeviceInfo.TYPE_AUX_LINE, AudioDeviceInfo.TYPE_HDMI -> AudioOutput.WIRED
        else -> AudioOutput.SPEAKER
    }

    companion object { private val MAIN by lazy { Handler(Looper.getMainLooper()) } }
}
