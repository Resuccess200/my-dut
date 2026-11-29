package com.zhchmmx.idutmaterial.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.zhchmmx.idutmaterial.ExamActivity
import com.zhchmmx.idutmaterial.R
import com.zhchmmx.idutmaterial.ScheduleActivity

object ReminderNotifications {

    const val CHANNEL_COURSE = "course_reminder_v1"
    const val CHANNEL_EXAM = "exam_reminder_v1"

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_COURSE) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_COURSE,
                    "上课提醒",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "课程开始前 15 分钟提醒"
                    enableVibration(true)
                    setShowBadge(true)
                }
            )
        }
        if (manager.getNotificationChannel(CHANNEL_EXAM) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_EXAM,
                    "考试提醒",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "考试开始前 15 分钟提醒"
                    enableVibration(true)
                    setShowBadge(true)
                }
            )
        }
    }

    fun notifyCourse(context: Context, title: String, detail: String, startText: String) {
        notify(
            context = context,
            channel = CHANNEL_COURSE,
            id = ("course:" + title + detail + startText).hashCode(),
            title = "上课提醒 · $title",
            text = "15 分钟后上课 · $startText" + if (detail.isBlank()) "" else " · $detail",
            target = ScheduleActivity::class.java,
            category = NotificationCompat.CATEGORY_REMINDER
        )
    }

    fun notifyExam(context: Context, title: String, detail: String, startText: String) {
        notify(
            context = context,
            channel = CHANNEL_EXAM,
            id = ("exam:" + title + detail + startText).hashCode(),
            title = "考试提醒 · $title",
            text = "15 分钟后考试 · $startText" + if (detail.isBlank()) "" else " · $detail",
            target = ExamActivity::class.java,
            category = NotificationCompat.CATEGORY_REMINDER
        )
    }

    fun notifyTest(context: Context) {
        notify(
            context = context,
            channel = CHANNEL_COURSE,
            id = 7001,
            title = "提醒功能测试",
            text = "如果你看到这条通知，课程和考试提醒通道正常。",
            target = ScheduleActivity::class.java,
            category = NotificationCompat.CATEGORY_REMINDER
        )
    }

    private fun notify(
        context: Context,
        channel: String,
        id: Int,
        title: String,
        text: String,
        target: Class<*>,
        category: String
    ) {
        ensureChannels(context)
        val intent = Intent(context, target).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_message)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(category)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.notify(id, notification)
    }
}
