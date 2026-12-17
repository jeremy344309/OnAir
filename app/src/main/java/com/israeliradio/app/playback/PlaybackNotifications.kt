package com.israeliradio.app.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationManagerCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.israeliradio.app.R

/** The "now playing" notification: what the notification shade and the lock screen show. */
object PlaybackNotifications {
    /**
     * "playing2" replaces the first "playing" channel, which was "silent" (low importance): phones
     * set to hide silent notifications on the lock screen hid the player there too. This one is
     * normal importance but makes no sound or vibration and shows no badge.
     */
    const val CHANNEL_ID = "playing2"
    private const val OLD_CHANNEL_ID = "playing"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching { if (nm.getNotificationChannel(OLD_CHANNEL_ID) != null) nm.deleteNotificationChannel(OLD_CHANNEL_ID) }
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.notification_channel_playing), NotificationManager.IMPORTANCE_DEFAULT).apply {
                // (The lock-screen setting of a channel is the user's; each notification is marked public instead.)
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
            },
        )
    }

    /** Notification and lock-screen settings that decide whether the player shows (for reports). */
    fun describe(context: Context): String {
        val nm = NotificationManagerCompat.from(context)
        val parts = mutableListOf("app notifications ${if (nm.areNotificationsEnabled()) "on" else "OFF"}")
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = context.getSystemService(NotificationManager::class.java)?.getNotificationChannel(CHANNEL_ID)
            parts += if (ch == null) "playing channel not created yet" else
                "playing channel importance=${ch.importance} lockscreen=${ch.lockscreenVisibility}"
        }
        val cr = context.contentResolver
        for (key in listOf("lock_screen_show_notifications", "lock_screen_allow_private_notifications", "lock_screen_show_silent_notifications", "media_controls_lock_screen")) {
            runCatching { android.provider.Settings.Secure.getInt(cr, key) }.getOrNull()?.let { parts += "$key=$it" }
        }
        return parts.joinToString(", ")
    }

    /** Media3's standard notification, posted as public so the lock screen shows its contents. */
    @androidx.annotation.OptIn(UnstableApi::class)
    class PublicProvider(private val inner: MediaNotification.Provider) : MediaNotification.Provider {
        override fun createNotification(
            mediaSession: MediaSession,
            mediaButtonPreferences: ImmutableList<CommandButton>,
            actionFactory: MediaNotification.ActionFactory,
            onNotificationChangedCallback: MediaNotification.Provider.Callback,
        ): MediaNotification {
            val n = inner.createNotification(mediaSession, mediaButtonPreferences, actionFactory) { updated ->
                onNotificationChangedCallback.onNotificationChanged(public(updated))
            }
            return public(n)
        }

        override fun handleCustomCommand(session: MediaSession, action: String, extras: Bundle): Boolean =
            inner.handleCustomCommand(session, action, extras)

        // (Media3 1.10+) The channel the notification is posted on: the wrapped provider's.
        override fun getNotificationChannelInfo() = inner.getNotificationChannelInfo()

        private fun public(n: MediaNotification): MediaNotification {
            n.notification.visibility = Notification.VISIBILITY_PUBLIC
            return n
        }
    }
}
