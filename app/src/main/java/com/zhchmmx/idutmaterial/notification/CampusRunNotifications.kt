package com.zhchmmx.idutmaterial.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import com.zhchmmx.idutmaterial.R
import com.zhchmmx.idutmaterial.data.CampusRunSnapshot
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object CampusRunNotifications {

    const val CHANNEL_ID = "campus_run_status_v2"
    const val NOTIFICATION_ID = 4102

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "校园跑实时状态",
            // 实时活动在部分系统上要求通道具备可展示级别；LOW 通道
            // 容易被系统当成普通静默通知，导致后台更新不醒目。
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "显示校园跑是否起跑、已跑距离和打卡倒计时"
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }

    fun buildIdle(
        context: Context,
        message: String,
        contentIntent: PendingIntent,
        stopIntent: PendingIntent,
        refreshIntent: PendingIntent
    ): Notification = standard(
        context = context,
        title = "校园跑监测中",
        text = message,
        contentIntent = contentIntent,
        stopIntent = stopIntent,
        refreshIntent = refreshIntent,
        progress = null
    )

    fun buildFinished(
        context: Context,
        snapshot: CampusRunSnapshot,
        contentIntent: PendingIntent,
        stopIntent: PendingIntent,
        refreshIntent: PendingIntent
    ): Notification = standard(
        context = context,
        title = "校园跑已结束",
        text = "${snapshot.statusLabel} · 本次 ${if (snapshot.distanceMeters > 0) snapshot.distanceMeters else snapshot.goalMeters} 米",
        contentIntent = contentIntent,
        stopIntent = stopIntent,
        refreshIntent = refreshIntent,
        progress = null
    )

    fun buildActive(
        context: Context,
        snapshot: CampusRunSnapshot,
        contentIntent: PendingIntent,
        stopIntent: PendingIntent,
        refreshIntent: PendingIntent
    ): Notification {
        return if (Build.VERSION.SDK_INT >= 36) {
            buildLiveUpdate(context, snapshot, contentIntent, stopIntent, refreshIntent)
        } else {
            standard(
                context = context,
                title = "校园跑进行中",
                text = standardRunningText(snapshot),
                contentIntent = contentIntent,
                stopIntent = stopIntent,
                refreshIntent = refreshIntent,
                progress = snapshot.goalMeters.coerceAtLeast(1) to
                    snapshot.distanceMeters.coerceAtLeast(0),
                subText = detailText(snapshot)
            )
        }
    }

    private fun standard(
        context: Context,
        title: String,
        text: String,
        contentIntent: PendingIntent,
        stopIntent: PendingIntent,
        refreshIntent: PendingIntent,
        progress: Pair<Int, Int>?,
        subText: String? = null
    ): Notification {
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_run)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setColorized(false)
            .setContentIntent(contentIntent)
            .setDeleteIntent(stopIntent)
            .addAction(0, "刷新", refreshIntent)
            .addAction(0, "停止监测", stopIntent)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        subText?.let { builder.setSubText(it) }
        progress?.let { (max, value) ->
            builder.setProgress(max.coerceAtLeast(1), value.coerceIn(0, max), false)
        }
        return builder.build()
    }

    @RequiresApi(36)
    private fun buildLiveUpdate(
        context: Context,
        snapshot: CampusRunSnapshot,
        contentIntent: PendingIntent,
        stopIntent: PendingIntent,
        refreshIntent: PendingIntent
    ): Notification {
        val goal = snapshot.goalMeters.coerceAtLeast(1)
        val distance = snapshot.distanceMeters.coerceIn(0, goal)
        // 展开态：大字是距离，副标题是状态，时刻放进正文；胶囊态仍用 shortCriticalText。
        val text = runningText(snapshot)
        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_run)
            .setContentTitle("${snapshot.distanceMeters} 米")
            .setContentText(text)
            .setSubText(detailText(snapshot))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setColorized(false)
            .setContentIntent(contentIntent)
            .setDeleteIntent(stopIntent)
            .setShortCriticalText("${snapshot.distanceMeters}米")
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(context, android.R.drawable.ic_menu_rotate),
                    "刷新",
                    refreshIntent
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(context, android.R.drawable.ic_menu_close_clear_cancel),
                    "停止监测",
                    stopIntent
                ).build()
            )

        val countdown = snapshot.countdownSeconds
        if (countdown != null) {
            builder
                .setWhen(System.currentTimeMillis() + countdown * 1000L)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setShowWhen(true)
        } else {
            builder.setShowWhen(false)
        }

        val style = Notification.ProgressStyle()
            .setProgress(distance)
            .addProgressSegment(Notification.ProgressStyle.Segment(goal))
            .setStyledByProgress(true)
            .setProgressTrackerIcon(Icon.createWithResource(context, R.drawable.ic_stat_run))

        builder.setStyle(style)
        builder.addExtras(
            Bundle().apply { putBoolean("android.requestPromotedOngoing", true) }
        )
        return builder.build()
    }

    /** 实时活动正文：状态 + 倒计时 + 当前时刻。 */
    /** 普通通知（Android 15 及以下）：标题是状态，正文带距离与倒计时。 */
    private fun standardRunningText(snapshot: CampusRunSnapshot): String = buildString {
        append("已跑 ").append(snapshot.distanceMeters).append(" 米")
        snapshot.countdownSeconds?.let {
            append(" · 距下一点 ").append(formatCountdown(it))
        }
        snapshot.timeText?.let {
            append(" · ").append(it)
        }
    }

    /** 实时活动正文：起跑状态 + 早晚操 + 距离进度 + 倒计时。 */
    private fun runningText(snapshot: CampusRunSnapshot): String = buildString {
        append(if (snapshot.isRunning) "校园跑已起跑" else snapshot.statusLabel)
        snapshot.period?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
        append(" · 已跑 ").append(snapshot.distanceMeters).append("/")
            .append(snapshot.goalMeters.coerceAtLeast(1)).append(" 米")
        snapshot.countdownSeconds?.let {
            append(" · 距下一点 ").append(formatCountdown(it))
        }
    }

    /** 实时活动副标题只放早晚操，不再显示「上次更新于」。 */
    private fun detailText(snapshot: CampusRunSnapshot): String = buildString {
        snapshot.period?.let { append(it) }
    }

    private fun clock(timestamp: Long): String = try {
        DateTimeFormatter.ofPattern("HH:mm:ss")
            .format(Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()))
    } catch (_: Exception) {
        ""
    }

    fun formatCountdown(seconds: Int): String {
        val safe = seconds.coerceAtLeast(0)
        return "%02d:%02d".format(safe / 60, safe % 60)
    }
}
