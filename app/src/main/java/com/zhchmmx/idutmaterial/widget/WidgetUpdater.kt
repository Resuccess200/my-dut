package com.zhchmmx.idutmaterial.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent

/** App 内数据刷新成功后，主动推一次小部件更新；平时靠 30 分钟的周期更新。 */
object WidgetUpdater {

    fun updateSchedule(context: Context) = notify(context, ScheduleWidgetProvider::class.java)

    fun updateCard(context: Context) = notify(context, CardWidgetProvider::class.java)

    private fun notify(context: Context, provider: Class<*>) {
        runCatching {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val component = ComponentName(context, provider)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            context.sendBroadcast(
                Intent(context, provider).apply {
                    action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                }
            )
        }
    }
}
