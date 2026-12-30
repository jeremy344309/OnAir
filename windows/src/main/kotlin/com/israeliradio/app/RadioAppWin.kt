package com.israeliradio.app

import android.app.Application
import android.content.Context
import androidx.media3.session.MediaController
import com.israeliradio.app.win.DesktopContext
import com.israeliradio.app.win.LineSpeaker
import com.israeliradio.app.win.RadioPlayer
import com.israeliradio.app.win.Speaker
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** The app without its window. */
class RadioApp(base: Context, private val speaker: Speaker = LineSpeaker()) : Application(base) {
    lateinit var container: AppContainer; private set
    lateinit var player: RadioPlayer; private set
    override fun onCreate() {
        DesktopContext.app = this; Diag.init(this); com.israeliradio.app.ui.VizMarker.checkAtStart(this)
        container = AppContainer(this); player = RadioPlayer(this, container, speaker); MediaController.provider = { player }; android.media.AudioManager.volume = object : android.media.AudioManager.Volume { override var level: Float get() = container.tv.volume; set(v) { container.tv.volume = v } }
        container.appScope.launch { runCatching { container.backup.recoverIfInterrupted() } }; container.appScope.launch { runCatching { container.user.applyOneTimeLookReset() } }
        val saved = com.israeliradio.app.playback.AppLanguage.saved(this); if (saved.isNotEmpty()) androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags(saved))
        container.onWake = { startWork() }
        container.appScope.launch { container.recorder.state.collect { if (it != null) container.tvTest.stop(com.israeliradio.app.tv.ChannelTest.Stopped.RECORDING) } }
    }
    /** What the app does by itself once someone uses it. */
    private fun startWork() {
        val c = container
        // New files in your folders are listened to while nothing plays.
        c.appScope.launch { delay(20_000); runCatching { c.localFiles.load() }; combine(c.localFiles.files, c.user.musicInsightsSaved) { _, on -> on }.collect { on -> if (!on) c.fileScanner.stop() } }
        c.appScope.launch { delay(120_000); while (true) { if (!c.isRadioPlaying() && !android.os.PowerManager.saving && c.tv.state.value.channel == null) runCatching { c.fileScanner.run() }; delay(15 * 60_000L) } }
        c.tvGuide.start()
        c.appScope.launch { c.tvTest.state.collect { com.israeliradio.app.win.Windows.awake("check", it.running) } }
        // (The app may stay beside the clock for weeks.)
        c.appScope.launch { while (true) { delay(6 * 3600_000L); runCatching { c.updates.checkIfDue() } } }
        c.appScope.launch { delay(8_000); while (true) { runCatching { c.lookForNewerLists() }; delay(3600_000L) } }
        c.tvChannels.onChannelsChanged.let { guide -> c.tvChannels.onChannelsChanged = { guide?.invoke(); c.tvThumbs.forgetGone(); c.appScope.launch { c.tvTest.stopped() } } }
        c.appScope.launch { delay(15_000); runCatching { com.israeliradio.app.data.StationCatalog.refreshOnline(this@RadioApp, c.http) } }
    }
}
val Context.container: AppContainer get() = (applicationContext as RadioApp).container
