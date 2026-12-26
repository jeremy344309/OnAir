package com.israeliradio.app.tv

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.israeliradio.app.Diag
import com.israeliradio.app.MainActivity
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.playback.AppLanguage
import com.israeliradio.app.playback.WakeHold
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/**
 * Keeps the channel check going while the app isn't on the screen (Android would cut its internet
 * otherwise, and every channel would look dead), with its progress in a notification and a Stop button.
 */
class ChannelCheckService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val wake by lazy { WakeHold(this, "check") }
    private var watching = false

    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppLanguage.wrap(base))
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val test = container.tvTest
        val fine = runCatching {
            getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.check_channels), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, note(test.state.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(ID, note(test.state.value))
        }.onFailure { Diag.log("tv", "the channel check can't go on in the background: ${it.javaClass.simpleName}") }.isSuccess
        if (intent?.action == ACTION_STOP) test.stop()
        if (!fine || !test.state.value.running) { stopSelf(); return START_NOT_STICKY }
        if (!watching) {
            watching = true
            scope.launch { test.state.conflate().collect { r ->
                if (!r.running) { stopSelf(); return@collect }
                wake.hold(60_000)
                runCatching { getSystemService(NotificationManager::class.java).notify(ID, note(r)) }
                delay(1_500)
            } }
        }
        return START_NOT_STICKY
    }

    /** Android 15+: the time for such work is limited (6 h a day, recordings included). */
    override fun onTimeout(startId: Int, fgsType: Int) { Diag.log("tv", "Android's background time limit reached; the channel check stops"); container.tvTest.stop(ChannelTest.Stopped.TOO_LONG); stopSelf() }

    override fun onDestroy() { scope.cancel(); wake.release(); super.onDestroy() }

    private fun note(r: ChannelTest.Run): android.app.Notification {
        val stop = PendingIntent.getService(this, 1, Intent(this, ChannelCheckService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 3, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_stat_radio).setContentTitle(getString(R.string.testing_fmt, r.done, r.total))
            .setContentText(getString(if (r.waiting) R.string.check_waits else R.string.check_goes_on)).setProgress(r.total, r.done, false).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open).addAction(R.drawable.ic_stop, getString(R.string.stop), stop).build()
    }

    companion object {
        private const val CHANNEL = "channel_check"
        private const val ID = 7302
        private const val ACTION_STOP = "com.israeliradio.app.STOP_CHECK"
        fun start(context: Context) { runCatching { ContextCompat.startForegroundService(context, Intent(context, ChannelCheckService::class.java)) }.onFailure { Diag.log("tv", "the channel check can't go on in the background: ${it.javaClass.simpleName}") } }
    }
}
