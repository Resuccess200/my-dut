package com.zhchmmx.idutmaterial

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationManagerCompat
import com.zhchmmx.idutmaterial.data.AppSettings
import com.zhchmmx.idutmaterial.data.SportsRepository
import com.zhchmmx.idutmaterial.data.SportsSessionStore
import com.zhchmmx.idutmaterial.notification.CampusRunNotifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 校园跑运行期间的“心跳”。
 *
 * ColorOS 在“智能限制后台活动”下会把后台进程整个冻结，前台服务的协程、
 * 网络请求、普通闹钟一起停摆，实时活动就卡在旧数据上。
 *
 * 这里做两层：
 * 1. 用 [AlarmManager.setAlarmClock] 排心跳。官方文档写明这类闹钟被系统视为
 *    最高优先级，必要时会退出低功耗模式，比 setExactAndAllowWhileIdle 更硬。
 * 2. 收到心跳后不再依赖“拉起前台服务”（Android 12+ 对后台启动 FGS 有额外
 *    限制），而是直接在广播里做一次网络请求并 notify，通知能刷新就达到了目的。
 */
object CampusRunHeartbeat {

    const val ACTION_HEARTBEAT =
        "com.zhchmmx.idutmaterial.action.CAMPUS_RUN_HEARTBEAT"
    const val ACTION_RESTART =
        "com.zhchmmx.idutmaterial.action.CAMPUS_RUN_RESTART"

    private const val HEARTBEAT_INTERVAL_MS = 60_000L
    private const val REQUEST_HEARTBEAT = 9101
    private const val REQUEST_RESTART = 9102
    private const val REQUEST_SHOW = 9103

    /** 运行中每分钟唤醒一次；重复调用会顺延到下一次，不会叠加。 */
    fun schedule(context: Context) {
        scheduleClock(context, HEARTBEAT_INTERVAL_MS)
    }

    /**
     * 闹钟级别的排队。代价是状态栏会常驻一个闹钟图标，只在起跑后使用。
     * 失败时退回普通的 allow-while-idle 闹钟。
     */
    private fun scheduleClock(context: Context, delayMs: Long) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val triggerAt = System.currentTimeMillis() + delayMs
        val showIntent = PendingIntent.getActivity(
            context,
            REQUEST_SHOW,
            Intent(context, CampusRunActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            manager.setAlarmClock(
                AlarmManager.AlarmClockInfo(triggerAt, showIntent),
                pendingIntent(context, ACTION_HEARTBEAT, REQUEST_HEARTBEAT)
            )
        } catch (_: Throwable) {
            setAllowWhileIdle(
                context,
                SystemClock.elapsedRealtime() + delayMs,
                ACTION_HEARTBEAT,
                REQUEST_HEARTBEAT
            )
        }
    }

    /** 只取消心跳，保留可能已经排好的“被清理后重启”闹钟。 */
    fun cancelHeartbeat(context: Context) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        manager.cancel(pendingIntent(context, ACTION_HEARTBEAT, REQUEST_HEARTBEAT))
    }

    fun cancelAll(context: Context) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        manager.cancel(pendingIntent(context, ACTION_HEARTBEAT, REQUEST_HEARTBEAT))
        manager.cancel(pendingIntent(context, ACTION_RESTART, REQUEST_RESTART))
    }

    /** 用户从最近任务里划掉应用后，尽快把监测服务拉回来。 */
    fun scheduleRestart(context: Context, delayMs: Long = 2_000L) {
        setAllowWhileIdle(
            context,
            SystemClock.elapsedRealtime() + delayMs,
            ACTION_RESTART,
            REQUEST_RESTART
        )
    }

    private fun setAllowWhileIdle(
        context: Context,
        triggerAt: Long,
        action: String,
        requestCode: Int
    ) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = pendingIntent(context, action, requestCode)
        try {
            val canExact = Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()
            if (canExact) {
                manager.setExactAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    pending
                )
            } else {
                manager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    pending
                )
            }
        } catch (_: Throwable) {
            try {
                manager.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pending)
            } catch (_: Throwable) {
                // 闹钟被系统拒绝时保持原有轮询，不影响前台服务本身。
            }
        }
    }

    private fun pendingIntent(
        context: Context,
        action: String,
        requestCode: Int
    ): PendingIntent = PendingIntent.getBroadcast(
        context,
        requestCode,
        Intent(context, CampusRunHeartbeatReceiver::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

class CampusRunHeartbeatReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val enabled = AppSettings.isCampusRunMonitoringEnabled(context) &&
            SportsSessionStore.get(context) != null
        if (!enabled) {
            CampusRunHeartbeat.cancelAll(context)
            return
        }
        if (action == CampusRunHeartbeat.ACTION_HEARTBEAT) {
            // 先把下一拍排上，避免本次刷新耗时或失败导致链条中断。
            CampusRunHeartbeat.schedule(context)
        }

        // 广播里直接做一次刷新。goAsync 给的时间足够一次 HTTPS 请求，
        // 而且不依赖“从后台启动前台服务”这个容易被系统拒掉的路径。
        val pending = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            var wakeLock: PowerManager.WakeLock? = null
            try {
                wakeLock = holdCpu(context)
                CampusRunQuickRefresh.refresh(context)
            } catch (_: Throwable) {
            } finally {
                try {
                    wakeLock?.let { if (it.isHeld) it.release() }
                } catch (_: Throwable) {
                }
                pending.finish()
            }
        }

        // 同时尝试把前台服务拉起来：能起来就恢复 10 秒轮询，起不来也不影响上面的刷新。
        try {
            CampusRunService.refresh(context)
        } catch (_: Throwable) {
        }
    }

    private fun holdCpu(context: Context): PowerManager.WakeLock? = try {
        context.getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MyDUT:CampusRunHeartbeat")
            ?.apply {
                setReferenceCounted(false)
                acquire(25_000L)
            }
    } catch (_: Throwable) {
        null
    }
}

/** 不经过前台服务，直接拉一次数据并更新通知。 */
object CampusRunQuickRefresh {

    suspend fun refresh(context: Context) {
        val snapshot = try {
            SportsRepository.load(context)
        } catch (_: Throwable) {
            return
        }
        // 空闲状态交给前台服务的 60 秒轮询，这里只在跑起来时抢更新。
        if (!snapshot.isRunning) return

        val contentIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, CampusRunActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            context,
            1,
            Intent(context, CampusRunService::class.java)
                .setAction(CampusRunService.ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val refreshIntent = PendingIntent.getService(
            context,
            2,
            Intent(context, CampusRunService::class.java)
                .setAction(CampusRunService.ACTION_REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = CampusRunNotifications.buildActive(
            context, snapshot, contentIntent, stopIntent, refreshIntent
        )
        NotificationManagerCompat.from(context)
            .notify(CampusRunNotifications.NOTIFICATION_ID, notification)
    }
}
