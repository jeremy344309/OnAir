package com.israeliradio.app.playback

import android.content.Context
import com.israeliradio.app.win.Windows
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where the sound comes out. [key] is what its equalizer settings are saved under; [name] the device's own name. */
data class AudioOutput(val key: String, val kind: Kind, val name: String? = null) {
    enum class Kind { SPEAKER, WIRED, BLUETOOTH, CAR }
    companion object { val SPEAKER = AudioOutput("speaker", Kind.SPEAKER)
        /** The ones to show settings for; [saved]: the marks of those that have their own. */
        fun known(saved: Collection<String>) = listOf(SPEAKER) + saved.filter { it != "speaker" && it != "wired" && it != "car" && ':' in it }.map { AudioOutput(it, if (it.startsWith("bt:")) Kind.BLUETOOTH else Kind.WIRED, it.substringAfter(':')) }
    }
}
/** Follows which speaker or headphones Windows plays to, by their names. (Asked every few seconds: Windows tells nobody by itself.) */
class OutputWatcher(context: Context) {
    private val _output = MutableStateFlow(AudioOutput.SPEAKER); val output: StateFlow<AudioOutput> = _output.asStateFlow()
    init { Thread({ while (true) { runCatching { refresh() }; Thread.sleep(4_000) } }, "outputs").apply { isDaemon = true; start() } }
    fun setCar(on: Boolean) {}
    fun refresh() { val n = Windows.soundDevice() ?: return; _output.value = of(n) }
    companion object {
        /** Windows says "Headphones (WH-1000XM4)" or "Speakers (Realtek Audio)". */
        fun of(n: String): AudioOutput = when { WIRELESS.containsMatchIn(n) -> AudioOutput("bt:$n", AudioOutput.Kind.BLUETOOTH, n.substringAfter('(').substringBeforeLast(')')); HEAD.containsMatchIn(n) -> AudioOutput("wired:$n", AudioOutput.Kind.WIRED, n); n.contains("Realtek", true) || n.contains("Speaker", true) && !n.contains("USB", true) -> AudioOutput.SPEAKER; else -> AudioOutput("out:$n", AudioOutput.Kind.WIRED, n) }
        private val HEAD = Regex("(?i)head(phone|set)|earphone|אוזני"); private val WIRELESS = Regex("(?i)bluetooth|hands-?free|buds|airpods|WH-|WF-|\\bBT\\b")
    }
}
/** Keeps the computer from going to sleep while something plays or is recorded. */
class WakeHold(context: Context, private val tag: String) { fun hold(ms: Long) = Windows.awake("hold:$tag", true, ms); fun expire() {}; fun release() = Windows.awake("hold:$tag", false); val held: Boolean get() = false }
/** (Named by the shared code only.) */
class PlaybackService
object RecordingService { fun start(c: Context) {} }
object PlaybackNotifications { fun describe(c: Context) = "Windows" }
