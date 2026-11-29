package com.zhchmmx.idutmaterial.notification

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.zhchmmx.idutmaterial.data.AppSettings
import com.zhchmmx.idutmaterial.data.MessageRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 消息模块没有官方推送可用，采用“应用内 60 秒 + 后台 15 分钟”的轮询兜底。
 * 后台用 AlarmManager 而不是 WorkManager，避免为了一个消息同步再引入一套依赖；
 * 15 分钟是系统对后台轮询比较友好的粒度，应用打开时会立即再同步一次。
 */
object MessagePollingScheduler {

    const val ACTION_POLL = "com.zhchmmx.idutmaterial.action.POLL_MESSAGES"
    private const val REQUEST_CODE = 5001
    private const val INTERVAL_MS = 15 * 60 * 1000L

    fun schedule(context: Context) {
        if (!AppSettings.isMessageBackgroundEnabled(context)) {
            cancel(context)
            return
        }
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = pendingIntent(context)
        runCatching {
            // 不用 setInexactRepeating：它在 Doze / 厂商省电策略下会被无限期推迟。
            // 改成一次性的 allow-while-idle，每次轮询结束后再排下一次。
            alarm.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + INTERVAL_MS,
                pending
            )
        }
    }

    fun cancel(context: Context) {
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching { alarm.cancel(pendingIntent(context)) }
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        if (enabled) schedule(context) else cancel(context)
    }

    private fun pendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            Intent(context, MessagePollingReceiver::class.java).setAction(ACTION_POLL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
}

class MessagePollingReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != MessagePollingScheduler.ACTION_POLL) return
        if (!AppSettings.isMessageBackgroundEnabled(context)) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                MessageRepository.poll(context.applicationContext, notifyNew = true)
            } catch (_: Exception) {
                // 后台同步失败时保持安静，下一轮继续。
            } finally {
                pending.finish()
                // 一次性闹钟触发后重新排下一次，保证后台轮询能持续。
                MessagePollingScheduler.schedule(context.applicationContext)
            }
        }
    }
}

class MessageBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            MessagePollingScheduler.schedule(context.applicationContext)
        }
    }
}
