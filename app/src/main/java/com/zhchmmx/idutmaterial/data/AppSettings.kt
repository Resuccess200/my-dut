package com.zhchmmx.idutmaterial.data

import android.content.Context

/**
 * 应用的全局开关。默认开启，设置页只负责持久化和即时生效。
 */
object AppSettings {

    private const val PREFS = "app_settings"
    private const val KEY_COURSE_REMINDER = "course_reminder"
    private const val KEY_EXAM_REMINDER = "exam_reminder"
    private const val KEY_MESSAGE_NOTIFY = "message_notify"
    private const val KEY_MESSAGE_BACKGROUND = "message_background"
    private const val KEY_CAMPUS_RUN_MONITORING = "campus_run_monitoring"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isCourseReminderEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_COURSE_REMINDER, true)

    fun setCourseReminderEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_COURSE_REMINDER, enabled).apply()
    }

    fun isExamReminderEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXAM_REMINDER, true)

    fun setExamReminderEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EXAM_REMINDER, enabled).apply()
    }

    fun isMessageNotifyEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MESSAGE_NOTIFY, true)

    fun setMessageNotifyEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_MESSAGE_NOTIFY, enabled).apply()
    }

    fun isMessageBackgroundEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MESSAGE_BACKGROUND, true)

    fun setMessageBackgroundEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_MESSAGE_BACKGROUND, enabled).apply()
    }

    fun isCampusRunMonitoringEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CAMPUS_RUN_MONITORING, true)

    fun setCampusRunMonitoringEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_CAMPUS_RUN_MONITORING, enabled).apply()
    }

    fun anyReminderEnabled(context: Context): Boolean =
        isCourseReminderEnabled(context) || isExamReminderEnabled(context)
}
