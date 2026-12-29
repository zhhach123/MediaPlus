package com.zhhach.mediaplus.core.torrent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.zhhach.mediaplus.MainActivity
import com.zhhach.mediaplus.MediaPlusApp
import com.zhhach.mediaplus.R
import com.zhhach.mediaplus.core.util.FormatUtil
import com.zhhach.mediaplus.feature.movie.model.TorrentTask
import com.zhhach.mediaplus.feature.movie.model.TorrentTaskState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Lightweight foreground service that keeps BitTorrent downloads alive with a high-performance
 * Wi-Fi lock and partial WakeLock while screen is off or app is backgrounded.
 * Automatically stops itself as soon as no active BT tasks remain.
 */
class TorrentDownloadService : Service() {

    companion object {
        private const val CHANNEL_ID = "mediaplus_bt_download"
        private const val NOTIFICATION_ID = 4102
        private const val ACTION_START = "com.zhhach.mediaplus.action.BT_SERVICE_START"
        private const val ACTION_STOP = "com.zhhach.mediaplus.action.BT_SERVICE_STOP"

        fun start(context: Context) {
            runCatching {
                val intent = Intent(context, TorrentDownloadService::class.java).setAction(ACTION_START)
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                val intent = Intent(context, TorrentDownloadService::class.java).setAction(ACTION_STOP)
                context.startService(intent)
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var isForegroundStarted = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelfSafely()
            return START_NOT_STICKY
        }

        startForegroundWithNotification(
            buildNotification(
                title = "MediaPlus 磁力高速下载中",
                text = "正在连接节点并保持后台高速传输...",
                progressPercent = -1
            )
        )
        acquireLocks()
        observeTasks()
        return START_NOT_STICKY
    }

    private fun observeTasks() {
        if (collectJob?.isActive == true) return
        val engine = (application as? MediaPlusApp)?.torrentEngine ?: return
        collectJob = serviceScope.launch {
            engine.tasks.collectLatest { tasks ->
                val active = tasks.filter { isTaskActive(it) }
                if (active.isEmpty()) {
                    stopSelfSafely()
                    return@collectLatest
                }
                val totalSpeed = active.sumOf { it.downloadRateBps }
                val totalPeers = active.sumOf { it.numPeers }
                val leadTask = active.first()
                val title = if (active.size == 1) {
                    leadTask.videoFileName.ifBlank { leadTask.title }
                } else {
                    "正在下载 ${active.size} 个磁力任务"
                }
                val avgProgress = ((active.map { it.progress.coerceIn(0f, 1f) }.average()) * 100).toInt()
                val text = "${FormatUtil.formatSpeed(totalSpeed)} · $totalPeers 节点 · $avgProgress%"
                val nm = getSystemService(NotificationManager::class.java)
                nm?.notify(
                    NOTIFICATION_ID,
                    buildNotification(title = title, text = text, progressPercent = avgProgress)
                )
            }
        }
    }

    private fun isTaskActive(task: TorrentTask): Boolean = when (task.state) {
        TorrentTaskState.FETCHING_METADATA,
        TorrentTaskState.BUFFERING,
        TorrentTaskState.READY_TO_STREAM,
        TorrentTaskState.DOWNLOADING -> true
        else -> false
    }

    private fun startForegroundWithNotification(notification: Notification) {
        if (isForegroundStarted) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            isForegroundStarted = true
        }
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val existing = nm.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "磁力后台高速下载",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "保持磁力/BT 任务在后台和锁屏期间高速下载"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(title: String, text: String, progressPercent: Int): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (progressPercent in 0..100) {
            builder.setProgress(100, progressPercent, false)
        } else {
            builder.setProgress(100, 0, true)
        }
        return builder.build()
    }

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        runCatching {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(WIFI_SERVICE) as? WifiManager
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm?.createWifiLock(mode, "MediaPlus:BTWifiLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld == false) wifiLock?.acquire()
        }
        runCatching {
            if (wakeLock == null) {
                val pm = applicationContext.getSystemService(POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MediaPlus:BTWakeLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                // Safety timeout: 4 hours max per session
                wakeLock?.acquire(4L * 60L * 60L * 1000L)
            }
        }
    }

    private fun releaseLocks() {
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
    }

    private fun stopSelfSafely() {
        releaseLocks()
        collectJob?.cancel()
        runCatching {
            if (isForegroundStarted) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                isForegroundStarted = false
            }
        }
        stopSelf()
    }

    override fun onDestroy() {
        releaseLocks()
        serviceScope.cancel()
        super.onDestroy()
    }
}
