package com.zhchmmx.idutmaterial.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.zhchmmx.idutmaterial.CardActivity
import com.zhchmmx.idutmaterial.R
import com.zhchmmx.idutmaterial.data.CardRepository
import java.util.Locale

/** 玉兰卡小部件（2×2）：余额大数字。只读本地缓存，点击进玉兰卡页。 */
class CardWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id -> manager.updateAppWidget(id, buildViews(context, manager, id)) }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        id: Int,
        newOptions: android.os.Bundle
    ) {
        manager.updateAppWidget(id, buildViews(context, manager, id))
    }

    private fun buildViews(context: Context, manager: AppWidgetManager, id: Int): RemoteViews {
        // 拖成 2×1 时换单行紧凑布局
        val minHeight = manager.getAppWidgetOptions(id)
            .getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
        val compact = minHeight in 1..79
        val views = RemoteViews(
            context.packageName,
            if (compact) R.layout.widget_card_compact else R.layout.widget_card
        )
        val cached = CardRepository.cached(context)
        if (cached != null) {
            val text = cached.balance.toDoubleOrNull()
                ?.let { String.format(Locale.US, "¥%.2f", it) }
                ?: "¥${cached.balance}"
            views.setTextViewText(R.id.widget_balance, text)
            if (!compact) {
                views.setTextViewText(R.id.widget_card_sub, "上次同步 · 点击刷新")
            }
        } else {
            views.setTextViewText(R.id.widget_balance, "¥ —")
            if (!compact) {
                views.setTextViewText(R.id.widget_card_sub, "打开 App 同步余额")
            }
        }
        views.setOnClickPendingIntent(
            R.id.widget_root,
            PendingIntent.getActivity(
                context,
                12,
                Intent(context, CardActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
        return views
    }
}
