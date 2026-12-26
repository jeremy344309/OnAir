package com.israeliradio.app.tv

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.playback.AppLanguage
import com.israeliradio.app.playback.PlaybackNotifications

/**
 * Keeps a TV channel's sound playing while the app isn't on the screen ("Sound only"), with a
 * notification of its own. The player itself belongs to [TvEngine]. (Not offered to other apps:
 * Android Auto and headset buttons know only the radio's service.)
 */
@OptIn(UnstableApi::class)
class TvService : MediaSessionService() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppLanguage.wrap(base))

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && nm != null && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.tv_notification_channel), NotificationManager.IMPORTANCE_DEFAULT).apply {
                setShowBadge(false); setSound(null, null); enableVibration(false)
            })
        }
        // (Android may refuse to let a service come to the front from the background: the log says so instead of a crash.)
        setListener(object : Listener { override fun onForegroundServiceStartNotAllowedException() { com.israeliradio.app.Diag.log("tv", "Android didn't let the sound go on in the background") } })
        setMediaNotificationProvider(
            PlaybackNotifications.PublicProvider(
                DefaultMediaNotificationProvider.Builder(this).setNotificationId(4102).setChannelId(CHANNEL).setChannelName(R.string.tv_notification_channel)
                    .build().apply { setSmallIcon(R.drawable.ic_stat_radio) },
            ),
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val s = applicationContext.container.tv.session
        if (s == null) { stopSelf(); return START_NOT_STICKY }
        if (!isSessionAdded(s)) addSession(s)
        super.onStartCommand(intent, flags, startId)
        return START_NOT_STICKY
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = applicationContext.container.tv.session

    /** The app was swiped away: TV stops with it. */
    override fun onTaskRemoved(rootIntent: Intent?) { applicationContext.container.tv.stop(); stopSelf() }

    override fun onDestroy() {
        for (s in sessions) removeSession(s)
        super.onDestroy()
    }

    private companion object { const val CHANNEL = "tv" }
}
