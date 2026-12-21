package com.israeliradio.app.playback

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
import com.israeliradio.app.MainActivity
import com.israeliradio.app.R
import com.israeliradio.app.container
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps a recording going when the app is in the background (Android would otherwise freeze it),
 * with a "Recording…" notification and a Stop button. It ends itself when the recording ends.
 */
class RecordingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watching = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android requires startForeground() soon after startForegroundService(), even when stopping.
        if (!goForeground()) {
            container.recorder.stop()
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP) {
            container.recorder.stop()
            stopSelf()
            return START_NOT_STICKY
        }
        if (!watching) {
            watching = true
            scope.launch {
                container.recorder.state.collect { s -> if (s == null || s.error != null) stopSelf() }
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15+: background "data sync" time is limited (6 h a day); stop cleanly when it runs out. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        com.israeliradio.app.Diag.log("record", "Android's background time limit reached; stopping")
        container.recorder.stop()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun goForeground(): Boolean = runCatching {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.recordings), NotificationManager.IMPORTANCE_LOW))
        val st = container.recorder.state.value
        val stop = PendingIntent.getService(
            this, 1, Intent(this, RecordingService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_record)
            .setContentTitle(getString(R.string.recording_now_fmt, st?.stationName ?: ""))
            .setContentText(getString(if (android.os.Build.VERSION.SDK_INT >= 29) R.string.recordings_where else R.string.recordings_where_old))
            .setOngoing(true)
            .setUsesChronometer(true)
            .setWhen(st?.startedAt ?: System.currentTimeMillis())
            .setContentIntent(open)
            .addAction(R.drawable.ic_stop, getString(R.string.stop), stop)
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(ID, n)
    }.onFailure { com.israeliradio.app.Diag.log("record", "couldn't run in the background: $it") }.isSuccess

    companion object {
        private const val CHANNEL = "recording"
        private const val ID = 7301
        private const val ACTION_STOP = "com.israeliradio.app.STOP_RECORDING"

        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, RecordingService::class.java)) }
                .onFailure { com.israeliradio.app.Diag.log("record", "couldn't keep running in the background: $it") }
        }
    }
}
