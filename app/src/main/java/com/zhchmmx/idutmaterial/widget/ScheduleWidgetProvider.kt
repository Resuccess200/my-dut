package com.zhchmmx.idutmaterial.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.zhchmmx.idutmaterial.MainActivity
import com.zhchmmx.idutmaterial.R
import com.zhchmmx.idutmaterial.ScheduleActivity
import com.zhchmmx.idutmaterial.data.ScheduleRepository
import java.util.Calendar

/**
 * 一周课表小部件（固定 4×4）：七列按星期展示本周课程。
 * 只读本地缓存，不发网络请求；缓存由 App 打开首页/课表页时刷新。
 */
class ScheduleWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id -> manager.updateAppWidget(id, buildViews(context)) }
    }

    private fun buildViews(context: Context): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_schedule)
        val schedule = ScheduleRepository.cached(context)
        views.removeAllViews(R.id.widget_rows)

        if (schedule == null) {
            views.setTextViewText(R.id.widget_date, "一周课表")
            views.setTextViewText(R.id.widget_week, "")
            val empty = RemoteViews(context.packageName, R.layout.widget_schedule_item)
            empty.setTextViewText(R.id.item_title, "还没有课表缓存")
            empty.setTextViewText(R.id.item_sub, "打开 My大工 同步一次即可")
            views.addView(R.id.widget_rows, empty)
            views.setOnClickPendingIntent(R.id.widget_root, open(context, MainActivity::class.java, 10))
            return views
        }

        val week = schedule.currentWeek
        views.setTextViewText(R.id.widget_date, "一周课表")
        views.setTextViewText(R.id.widget_week, if (week != null) "第 $week 周" else "")

        val today = Calendar.getInstance()
        val todayWeekday = ((today.get(Calendar.DAY_OF_WEEK) + 5) % 7) + 1 // 周一=1
        val dayNames = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
        val accent = ContextCompat.getColor(context, R.color.widget_accent)
        val normal = ContextCompat.getColor(context, R.color.widget_sub)

        // 只展示昨天 / 今天 / 明天三列，字更大、格子更宽
        val days = listOf(
            Triple(((todayWeekday + 5) % 7) + 1, -1, "昨天"),
            Triple(todayWeekday, 0, "今天"),
            Triple((todayWeekday % 7) + 1, 1, "明天")
        )

        // 日历式定位：每天 12 个节次槽，课在第几节就放在第几格，
        // 跨节课程占对应格数，空节用等高空槽占位，下午的课不会顶到最上面。
        val totalUnits = 12
        val spanLayouts = intArrayOf(
            R.layout.widget_course_span1, R.layout.widget_course_span2,
            R.layout.widget_course_span3, R.layout.widget_course_span4,
            R.layout.widget_course_span5, R.layout.widget_course_span6
        )

        // 左侧节次索引列
        val indexCol = RemoteViews(context.packageName, R.layout.widget_schedule_indexcol)
        for (unit in 1..totalUnits) {
            val no = RemoteViews(context.packageName, R.layout.widget_schedule_unit)
            no.setTextViewText(R.id.unit_no, unit.toString())
            indexCol.addView(R.id.col_items, no)
        }
        views.addView(R.id.widget_rows, indexCol)

        for ((day, weekOffset, tag) in days) {
            val column = RemoteViews(context.packageName, R.layout.widget_schedule_column)
            column.setTextViewText(R.id.col_day, "$tag·${dayNames[day - 1]}")
            column.setTextColor(R.id.col_day, if (weekOffset == 0) accent else normal)

            // 跨周时（周日看明天、周一看昨天）按相邻周次过滤
            val dayWeek = if (week != null) week + weekOffset else null
            val courses = schedule.courses
                .filter { it.weekday == day && (it.weeksAll || dayWeek == null || dayWeek in it.weeks) }
                .sortedBy { it.startUnit }
            var unit = 1
            var courseIndex = 0
            while (unit <= totalUnits) {
                val course = courses.getOrNull(courseIndex)
                if (course != null && course.startUnit <= unit) {
                    // 同一时段重叠的课只画第一节，避免网格错位
                    if (course.startUnit < unit) {
                        courseIndex++
                        continue
                    }
                    val span = (course.endUnit - course.startUnit + 1)
                        .coerceIn(1, minOf(6, totalUnits - unit + 1))
                    val item = RemoteViews(context.packageName, spanLayouts[span - 1])
                    item.setTextViewText(R.id.course_name, course.name)
                    if (weekOffset == 0) {
                        item.setTextColor(R.id.course_name, accent)
                    }
                    column.addView(R.id.col_items, item)
                    unit += span
                    courseIndex++
                } else {
                    column.addView(
                        R.id.col_items,
                        RemoteViews(context.packageName, R.layout.widget_schedule_spacer)
                    )
                    unit++
                }
            }
            views.addView(R.id.widget_rows, column)
        }
        views.setOnClickPendingIntent(R.id.widget_root, open(context, ScheduleActivity::class.java, 11))
        return views
    }

    private fun open(context: Context, target: Class<*>, requestCode: Int): PendingIntent =
        PendingIntent.getActivity(
            context,
            requestCode,
            Intent(context, target),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
}
