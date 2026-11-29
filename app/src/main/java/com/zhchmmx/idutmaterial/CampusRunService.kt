package com.zhchmmx.idutmaterial

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.zhchmmx.idutmaterial.data.CampusRunSnapshot
import com.zhchmmx.idutmaterial.data.SportsAuthExpiredException
import com.zhchmmx.idutmaterial.data.SportsNetworkException
import com.zhchmmx.idutmaterial.data.SportsRepository
import com.zhchmmx.idutmaterial.data.SportsServerException
import com.zhchmmx.idutmaterial.data.SportsSessionMissingException
import com.zhchmmx.idutmaterial.data.SportsSessionStore
import com.zhchmmx.idutmaterial.notification.CampusRunNotifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class CampusRunService : Service() {

    companion object {
        const val ACTION_STOP = "com.zhchmmx.idutmaterial.action.STOP_CAMPUS_RUN"
        const val ACTION_REFRESH = "com.zhchmmx.idutmaterial.action.REFRESH_CAMPUS_RUN"

        private const val ACTIVE_INTERVAL_MS = 10_000L
        private const val IDLE_INTERVAL_MS = 60_000L
        private const val FINISHED_LINGER_MS = 30_000L
        private const val MAX_MONITOR_MS = 4 * 60 * 60 * 1000L

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, CampusRunService::class.java)
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CampusRunService::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopJob: Job? = null
    private var startedAt = 0L
    private var lastWasRunning = false
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        CampusRunNotifications.ensureChannel(this)
        startedAt = SystemClock.elapsedRealtime()
        startAsForeground(
            CampusRunNotifications.buildIdle(
                context = this,
                message = "等待起跑，起跑后自动显示实时进度",
                contentIntent = contentIntent(),
                stopIntent = stopIntent()
            )
        )
        startLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopMonitoring()
            ACTION_REFRESH -> {
                loopJob?.cancel()
                startLoop()
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        loopJob?.cancel()
        releaseWakeLock()
        scope.cancel()
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    private fun startLoop() {
        loopJob = scope.launch { pollLoop() }
    }

    private suspend fun pollLoop() {
        while (currentCoroutineContext().isActive) {
            val snapshot = try {
                SportsRepository.load(this)
            } catch (e: Exception) {
                if (!handleFailure(e)) return
                continue
            }

            if (snapshot.isRunning) {
                lastWasRunning = true
                keepCpuAwake()
                updateNotification(
                    CampusRunNotifications.buildActive(
                        this, snapshot, contentIntent(), stopIntent()
                    )
                )
                delay(ACTIVE_INTERVAL_MS)
            } else {
                releaseWakeLock()
                if (lastWasRunning || snapshot.isCompleted) {
                    updateNotification(
                        CampusRunNotifications.buildFinished(
                            this, snapshot, contentIntent(), stopIntent()
                        )
                    )
                    SportsSessionStore.setMonitoring(this, false)
                    delay(FINISHED_LINGER_MS)
                    stopMonitoring()
                    return
                }
                updateNotification(
                    CampusRunNotifications.buildIdle(
                        this,
                        "监测中 · 未起跑",
                        contentIntent(),
                        stopIntent()
                    )
                )
                delay(IDLE_INTERVAL_MS)
            }

            if (SystemClock.elapsedRealtime() - startedAt > MAX_MONITOR_MS) {
                updateNotification(
                    CampusRunNotifications.buildIdle(
                        this,
                        "本次监测已结束",
                        contentIntent(),
                        stopIntent()
                    )
                )
                delay(2_000)
                stopMonitoring()
                return
            }
        }
    }

    /**
     * @return true 表示可以继续轮询，false 表示应该结束服务。
     */
    private suspend fun handleFailure(error: Exception): Boolean {
        val message = when (error) {
            is SportsSessionMissingException -> "需要先登录体育平台"
            is SportsAuthExpiredException -> {
                SportsSessionStore.clear(this)
                "登录已过期，请重新登录体育平台"
            }

            is SportsNetworkException, is SportsServerException -> "暂时无法获取校园跑状态"
            else -> "暂时无法获取校园跑状态"
        }
        updateNotification(
            CampusRunNotifications.buildIdle(
                this, message, contentIntent(), stopIntent()
            )
        )
        if (error is SportsSessionMissingException || error is SportsAuthExpiredException) {
            SportsSessionStore.setMonitoring(this, false)
            delay(3_000)
            stopMonitoring()
            return false
        }
        delay(60_000)
        return true
    }

    /**
     * 屏幕熄灭/系统打盹时，前台服务仍可能被冻结，导致实时活动停在旧数据。
     * 只在“确认为进行中”时持有部分唤醒锁，结束或失败即释放。
     */
    private fun keepCpuAwake() {
        if (wakeLock?.isHeld == true) return
        val power = getSystemService(PowerManager::class.java) ?: return
        wakeLock = power.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "MyDUT:CampusRun"
        ).apply {
            setReferenceCounted(false)
            acquire(MAX_MONITOR_MS + 60_000L)
        }
    }

    private fun releaseWakeLock() {
        if (wakeLock?.isHeld == true) wakeLock?.release()
        wakeLock = null
    }

    private fun updateNotification(notification: Notification) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(CampusRunNotifications.NOTIFICATION_ID, notification)
    }

    private fun startAsForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 29) {
            ServiceCompat.startForeground(
                this,
                CampusRunNotifications.NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(CampusRunNotifications.NOTIFICATION_ID, notification)
        }
    }

    private fun stopMonitoring() {
        SportsSessionStore.setMonitoring(this, false)
        loopJob?.cancel()
        releaseWakeLock()
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        stopSelf()
    }

    private fun contentIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, CampusRunActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun stopIntent(): PendingIntent = PendingIntent.getService(
        this,
        1,
        Intent(this, CampusRunService::class.java).setAction(ACTION_STOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}
