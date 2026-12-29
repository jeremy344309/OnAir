package com.israeliradio.app

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import com.israeliradio.app.data.StationCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers

class RadioApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        Diag.init(this)
        com.israeliradio.app.ui.MapMarker.checkAtStart(this); com.israeliradio.app.ui.VizMarker.checkAtStart(this)
        container = AppContainer(this)
        // A backup restore the app was closed in the middle of: put the old data back.
        container.appScope.launch { runCatching { container.backup.recoverIfInterrupted() } }
        // Once: everyone moves to the new default theme (Night colour); later choices stay.
        container.appScope.launch { runCatching { container.user.applyOneTimeLookReset() } }
        // The app language for the player, the car and the widget (Android 8–12): the choice made in
        // an earlier version (kept by AppCompat) or brought back by a restored backup.
        runCatching {
            val chosen = androidx.appcompat.app.AppCompatDelegate.getApplicationLocales().toLanguageTags()
            val saved = com.israeliradio.app.playback.AppLanguage.saved(this)
            if (saved.isEmpty() && chosen.isNotEmpty()) com.israeliradio.app.playback.AppLanguage.save(this, chosen.substringBefore(','))
        }
        container.appScope.launch {
            runCatching {
                val stored = container.user.appLanguageSaved()
                if (stored.isNotEmpty() && androidx.appcompat.app.AppCompatDelegate.getApplicationLocales().isEmpty && com.israeliradio.app.playback.AppLanguage.saved(app0()).isEmpty()) {
                    com.israeliradio.app.playback.AppLanguage.save(app0(), stored)
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags(stored))
                    }
                }
            }
        }
        container.onWake = { startWork() }
        // A recording and the channel check share the little time Android gives such work, and the connection.
        container.appScope.launch { container.recorder.state.collect { if (it != null) container.tvTest.stop(com.israeliradio.app.tv.ChannelTest.Stopped.RECORDING) } }
    }

    /** What the app does by itself once someone uses it. (Android starts it now and then only to ask about the player: then nothing of this happens.) */
    private fun startWork() {
        // New files in your folders are listened to while the phone charges ("Sounds like this").
        container.appScope.launch {
            kotlinx.coroutines.delay(20_000)
            runCatching { container.localFiles.load() }
            kotlinx.coroutines.flow.combine(container.localFiles.files, container.user.musicInsightsSaved) { _, on -> on }.collect { on -> if (!on) container.fileScanner.stop(); runCatching { container.fileScanner.schedule() } }
        }
        com.israeliradio.app.playback.AppShortcuts.keepUpdated(this, container)
        container.tvGuide.start()
        // (After the guide has put in its own part.)
        container.tvChannels.onChannelsChanged.let { guide -> container.tvChannels.onChannelsChanged = { guide?.invoke(); container.tvThumbs.forgetGone(); container.appScope.launch { container.tvTest.stopped(); container.tvChannels.pruneLinks() } } }
        // Once a day, a little after start: fetch updated station links (used from the next start).
        val app = this
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            kotlinx.coroutines.delay(15_000)
            runCatching { com.israeliradio.app.data.StationCatalog.refreshOnline(app, container.http) }
        }
    }

    private fun app0(): android.content.Context = this

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { container.http }))
                add(SvgDecoder.Factory())
            }
            // Pictures fade in instead of popping up.
            .crossfade(220)
            .build()
}

/** Everything the app shares. */
val Context.container: AppContainer get() = (applicationContext as RadioApp).container
