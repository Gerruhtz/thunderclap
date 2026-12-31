package io.github.gerruhtz.thunderclap

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/** Keeps downloads going while a game has the screen or the device sleeps. */
class DownloadService : Service() {
    private val scope = MainScope()
    private var watching: Job? = null
    private var lastStart = 0
    private lateinit var wakeLock: PowerManager.WakeLock

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val channel = NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Thunderclap:download")
        wakeLock.acquire(LONGEST_MS)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        show(Home.downloadSummary)
        if (watching == null) watching = scope.launch { watch() }
        return START_NOT_STICKY
    }

    private suspend fun watch() = snapshotFlow { Home.downloadSummary }.conflate().collect { summary ->
        // By number, so a download that starts right now keeps us running.
        if (summary == null) stopSelf(lastStart) else show(summary)
        delay(UPDATE_MS)
    }

    private fun show(summary: String?) {
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloading from RomM")
            .setContentText(summary)
            .setOngoing(true)
            .build()
        startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    /** Newer Android versions limit how long we may run. */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        scope.cancel()
        if (wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val NOTIFICATION = 1
        private const val UPDATE_MS = 1000L
        private const val LONGEST_MS = 6 * 60 * 60 * 1000L

        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, DownloadService::class.java))
            } catch (e: ForegroundServiceStartNotAllowedException) {
                ProbeLog.add("Downloading without a service: ${e.message}")
            }
        }
    }
}
