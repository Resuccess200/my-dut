package com.zhchmmx.idutmaterial.notification

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.zhchmmx.idutmaterial.data.AppSettings
import com.zhchmmx.idutmaterial.data.ExamData
import com.zhchmmx.idutmaterial.data.ExamRecord
import com.zhchmmx.idutmaterial.data.ScheduleRepository
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * 课程/考试提醒。
 *
 * 课表和考试数据本身来自已有模块，这里只保存“已经解析好的数据”，
 * 在每次首页/课表/考试页拿到新数据后重算未来 14 天的提醒；开机和每日凌晨
 * 再从缓存恢复一次闹钟，避免 App 被系统杀掉后提醒消失。
 */
object ReminderScheduler {

    private const val PREFS = "reminder_store"
    private const val KEY_SCHEDULE = "schedule"
    private const val KEY_EXAMS = "exams"
    private const val KEY_CODES = "scheduled_codes"
    private const val ACTION_REMIND = "com.zhchmmx.idutmaterial.action.REMIND"
    private const val ACTION_RESCHEDULE = "com.zhchmmx.idutmaterial.action.RESCHEDULE_REMINDERS"
    private const val RESCHEDULE_REQUEST = 6100
    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private const val LEAD_MINUTES = 15L
    private const val HORIZON_DAYS = 14L

    private data class CourseCache(
        val savedAt: Long,
        val currentWeek: Int,
        val timeSlots: Map<Int, String>,
        val courses: List<CourseRow>
    )

    private data class CourseRow(
        val name: String,
        val weekday: Int,
        val startUnit: Int,
        val endUnit: Int,
        val room: String,
        val teachers: String,
        val weeks: Set<Int>,
        val weeksAll: Boolean
    )

    private data class Event(
        val type: String,
        val title: String,
        val detail: String,
        val startText: String,
        val startAt: Long,
        val triggerAt: Long,
        val requestCode: Int
    )

    fun updateSchedule(context: Context, schedule: ScheduleRepository.Schedule) {
        saveSchedule(context, schedule)
        scheduleUpcoming(context)
    }

    fun updateExam(context: Context, data: ExamData) {
        saveExams(context, data.records)
        scheduleUpcoming(context)
    }

    fun onSettingsChanged(context: Context) {
        if (!AppSettings.anyReminderEnabled(context)) {
            cancelScheduled(context)
            cancelDailyReschedule(context)
            return
        }
        scheduleUpcoming(context)
    }

    fun scheduleUpcoming(context: Context) {
        ReminderNotifications.ensureChannels(context)
        if (!AppSettings.anyReminderEnabled(context)) {
            cancelScheduled(context)
            cancelDailyReschedule(context)
            return
        }
        val events = buildEvents(context)
        cancelScheduled(context)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val codes = JSONArray()
        val alarm = context.getSystemService(AlarmManager::class.java)
        events.forEach { event ->
            val pending = reminderPending(context, event)
            val scheduled = runCatching {
                if (Build.VERSION.SDK_INT >= 31 && alarm.canScheduleExactAlarms()) {
                    alarm.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        event.triggerAt,
                        pending
                    )
                } else {
                    alarm.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        event.triggerAt,
                        pending
                    )
                }
            }.isSuccess
            if (scheduled) codes.put(event.requestCode)
        }
        prefs.edit().putString(KEY_CODES, codes.toString()).apply()
        ensureDailyReschedule(context)
    }

    fun scheduleFromStored(context: Context) {
        scheduleUpcoming(context)
    }

    /** 应用启动或设置页改开关后调用，用已有缓存恢复闹钟。 */
    fun onAppStart(context: Context) {
        ReminderNotifications.ensureChannels(context)
        scheduleUpcoming(context)
    }

    private fun buildEvents(context: Context): List<Event> {
        val now = System.currentTimeMillis()
        val end = now + HORIZON_DAYS * DAY_MS
        val courseEvents = if (AppSettings.isCourseReminderEnabled(context)) {
            buildCourseEvents(context, now, end)
        } else emptyList()
        val examEvents = if (AppSettings.isExamReminderEnabled(context)) {
            buildExamEvents(context, now, end)
        } else emptyList()
        return (courseEvents + examEvents).sortedBy { it.triggerAt }
    }

    private fun buildCourseEvents(context: Context, now: Long, end: Long): List<Event> {
        val cache = loadSchedule(context) ?: return emptyList()
        val zone = ZoneId.systemDefault()
        val savedDate = Instant.ofEpochMilli(cache.savedAt).atZone(zone).toLocalDate()
        val baseMonday = savedDate
            .minusDays((savedDate.dayOfWeek.value - 1).toLong())
            .minusWeeks((cache.currentWeek - 1).toLong())
        val today = LocalDate.now(zone)
        val events = mutableListOf<Event>()
        for (course in cache.courses) {
            val startClock = cache.timeSlots[course.startUnit] ?: continue
            val startTime = parseClock(startClock) ?: continue
            val endClock = cache.timeSlots[course.endUnit]
            for (week in 1..40) {
                if (!course.weeksAll && course.weeks.isNotEmpty() && week !in course.weeks) continue
                val date = baseMonday.plusWeeks((week - 1).toLong())
                    .plusDays((course.weekday - 1).toLong())
                if (date < today || date > today.plusDays(HORIZON_DAYS)) continue
                val startAt = date.atTime(startTime).atZone(zone).toInstant().toEpochMilli()
                val triggerAt = startAt - LEAD_MINUTES * 60_000L
                if (triggerAt <= now || triggerAt > end) continue
                val detail = listOf(course.room, course.teachers)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                val startText = date.format(DateTimeFormatter.ofPattern("M月d日")) +
                    " " + startClock + if (endClock.isNullOrBlank()) "" else "-$endClock"
                val key = "course:${course.name}:${startAt}:${course.room}"
                events += Event(
                    type = "course",
                    title = course.name,
                    detail = detail,
                    startText = startText,
                    startAt = startAt,
                    triggerAt = triggerAt,
                    requestCode = stableCode(key)
                )
            }
        }
        return events.distinctBy { it.requestCode }
    }

    private fun buildExamEvents(context: Context, now: Long, end: Long): List<Event> {
        val records = loadExams(context)
        val zone = ZoneId.systemDefault()
        return records.mapNotNull { record ->
            val dateTime = ExamTimeParser.parse(record.examTime, LocalDate.now(zone)) ?: return@mapNotNull null
            val startAt = dateTime.atZone(zone).toInstant().toEpochMilli()
            val triggerAt = startAt - LEAD_MINUTES * 60_000L
            if (startAt <= now || triggerAt > end || triggerAt <= now) return@mapNotNull null
            val detail = listOf(record.place, record.seat?.let { "座位 $it" })
                .filter { !it.isNullOrBlank() }
                .joinToString(" · ")
            val startText = dateTime.format(
                DateTimeFormatter.ofPattern("M月d日 HH:mm")
            )
            Event(
                type = "exam",
                title = record.courseName,
                detail = detail,
                startText = startText,
                startAt = startAt,
                triggerAt = triggerAt,
                requestCode = stableCode("exam:${record.courseName}:$startAt:${record.place}")
            )
        }.distinctBy { it.requestCode }
    }

    private fun saveSchedule(context: Context, schedule: ScheduleRepository.Schedule) {
        val json = JSONObject().apply {
            put("savedAt", System.currentTimeMillis())
            put("currentWeek", schedule.currentWeek ?: 0)
            put("timeSlots", JSONArray().apply {
                schedule.timeSlots.forEach { slot ->
                    put(JSONObject().apply {
                        put("index", slot.indexNo)
                        put("start", slot.start)
                        put("end", slot.end)
                    })
                }
            })
            put("courses", JSONArray().apply {
                schedule.courses.forEach { course ->
                    put(JSONObject().apply {
                        put("name", course.name)
                        put("weekday", course.weekday)
                        put("startUnit", course.startUnit)
                        put("endUnit", course.endUnit)
                        put("room", course.room.orEmpty())
                        put("teachers", course.teachers.orEmpty())
                        put("weeksAll", course.weeksAll)
                        put("weeks", JSONArray(course.weeks.toList()))
                    })
                }
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_SCHEDULE, json.toString()).apply()
    }

    private fun loadSchedule(context: Context): CourseCache? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SCHEDULE, null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            val currentWeek = json.optInt("currentWeek", 0)
            if (currentWeek <= 0) return null
            val slots = mutableMapOf<Int, String>()
            json.optJSONArray("timeSlots")?.let { list ->
                for (i in 0 until list.length()) {
                    val item = list.optJSONObject(i) ?: continue
                    slots[item.optInt("index")] = item.optString("start")
                }
            }
            val courses = mutableListOf<CourseRow>()
            json.optJSONArray("courses")?.let { list ->
                for (i in 0 until list.length()) {
                    val item = list.optJSONObject(i) ?: continue
                    val weeks = mutableSetOf<Int>()
                    item.optJSONArray("weeks")?.let { array ->
                        for (j in 0 until array.length()) weeks += array.optInt(j)
                    }
                    courses += CourseRow(
                        name = item.optString("name"),
                        weekday = item.optInt("weekday"),
                        startUnit = item.optInt("startUnit"),
                        endUnit = item.optInt("endUnit"),
                        room = item.optString("room"),
                        teachers = item.optString("teachers"),
                        weeks = weeks,
                        weeksAll = item.optBoolean("weeksAll", false)
                    )
                }
            }
            CourseCache(
                savedAt = json.optLong("savedAt", 0L),
                currentWeek = currentWeek,
                timeSlots = slots,
                courses = courses
            )
        }.getOrNull()
    }

    private fun saveExams(context: Context, records: List<ExamRecord>) {
        val array = JSONArray()
        records.forEach { record ->
            array.put(JSONObject().apply {
                put("courseName", record.courseName)
                put("examTime", record.examTime)
                put("place", record.place)
                put("seat", record.seat.orEmpty())
                put("type", record.type.orEmpty())
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_EXAMS, array.toString()).apply()
    }

    private fun loadExams(context: Context): List<ExamRecord> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_EXAMS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                ExamRecord(
                    courseName = item.optString("courseName"),
                    courseCode = null,
                    examTime = item.optString("examTime"),
                    place = item.optString("place"),
                    seat = item.optString("seat").takeIf { it.isNotBlank() },
                    type = item.optString("type").takeIf { it.isNotBlank() },
                    status = null,
                    remark = null
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun reminderPending(context: Context, event: Event): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_REMIND
            putExtra("type", event.type)
            putExtra("title", event.title)
            putExtra("detail", event.detail)
            putExtra("startText", event.startText)
        }
        return PendingIntent.getBroadcast(
            context,
            event.requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun cancelScheduled(context: Context) {
        val alarm = context.getSystemService(AlarmManager::class.java)
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CODES, null) ?: return
        runCatching {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val code = array.optInt(i)
                val intent = Intent(context, ReminderReceiver::class.java).setAction(ACTION_REMIND)
                val pending = PendingIntent.getBroadcast(
                    context,
                    code,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                alarm.cancel(pending)
            }
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY_CODES).apply()
    }

    private fun ensureDailyReschedule(context: Context) {
        if (!AppSettings.anyReminderEnabled(context)) return
        val alarm = context.getSystemService(AlarmManager::class.java)
        val pending = dailyPending(context)
        val next = nextRescheduleMillis()
        runCatching {
            alarm.setInexactRepeating(
                AlarmManager.RTC_WAKEUP,
                next,
                DAY_MS,
                pending
            )
        }
    }

    private fun cancelDailyReschedule(context: Context) {
        val alarm = context.getSystemService(AlarmManager::class.java)
        runCatching { alarm.cancel(dailyPending(context)) }
    }

    private fun dailyPending(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            RESCHEDULE_REQUEST,
            Intent(context, ReminderReceiver::class.java).setAction(ACTION_RESCHEDULE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun nextRescheduleMillis(): Long {
        val zone = ZoneId.systemDefault()
        val now = ZonedDateTime.now(zone)
        var next = now.toLocalDate().plusDays(1).atTime(0, 5).atZone(zone)
        if (next.toInstant().toEpochMilli() <= System.currentTimeMillis()) {
            next = next.plusDays(1)
        }
        return next.toInstant().toEpochMilli()
    }

    private fun parseClock(value: String): LocalTime? =
        runCatching { LocalTime.parse(value.take(5)) }.getOrNull()

    private fun stableCode(key: String): Int {
        val code = abs(key.hashCode())
        return if (code == 0) 1 else code
    }

    fun openSchedule(context: Context) {
        context.startActivity(
            Intent(context, com.zhchmmx.idutmaterial.ScheduleActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun openExam(context: Context) {
        context.startActivity(
            Intent(context, com.zhchmmx.idutmaterial.ExamActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

/** 从教务考试时间字符串里找出日期和开始时间。 */
object ExamTimeParser {

    fun parse(raw: String, today: LocalDate): LocalDateTime? =
        parseRange(raw, today)?.first

    /**
     * 返回 [开始, 结束]；考试时间常见格式是 `09:00-11:00`。
     * 只有开始时间时结束为 null，由调用方决定是否按默认时长处理。
     */
    fun parseRange(raw: String, today: LocalDate): Pair<LocalDateTime, LocalDateTime?>? {
        if (raw.isBlank()) return null
        val normalized = raw
            .replace('：', ':')
            .replace('－', '-')
            .replace('—', '-')
            .replace('\u00A0', ' ')
            .replace(Regex("\\s+"), " ")

        val date = parseDate(normalized, today) ?: return null
        val range = Regex("(\\d{1,2})\\s*:\\s*(\\d{2})\\s*[-~～至到]\\s*(\\d{1,2})\\s*:\\s*(\\d{2})")
            .find(normalized)
        val startMatch = range
            ?: Regex("(\\d{1,2})\\s*:\\s*(\\d{2})").find(normalized)
            ?: return null
        val start = timeOf(startMatch.groupValues[1], startMatch.groupValues[2]) ?: return null
        val end = if (range != null) {
            timeOf(startMatch.groupValues[3], startMatch.groupValues[4])
        } else {
            null
        }
        return LocalDateTime.of(date, start) to end?.let { LocalDateTime.of(date, it) }
    }

    private fun timeOf(hourText: String, minuteText: String): LocalTime? {
        val hour = hourText.toIntOrNull() ?: return null
        val minute = minuteText.toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return LocalTime.of(hour, minute)
    }

    private fun parseDate(raw: String, today: LocalDate): LocalDate? {
        val full = Regex("(\\d{4})\\s*[年./-]\\s*(\\d{1,2})\\s*[月./-]\\s*(\\d{1,2})")
            .find(raw)
        if (full != null) {
            val year = full.groupValues[1].toIntOrNull() ?: return null
            val month = full.groupValues[2].toIntOrNull() ?: return null
            val day = full.groupValues[3].toIntOrNull() ?: return null
            return runCatching { LocalDate.of(year, month, day) }.getOrNull()
        }
        val short = Regex("(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*日")
            .find(raw)
            ?: Regex("(\\d{1,2})\\s*-\\s*(\\d{1,2})")
                .find(raw)
            ?: return null
        val month = short.groupValues[1].toIntOrNull() ?: return null
        val day = short.groupValues[2].toIntOrNull() ?: return null
        var date = runCatching { LocalDate.of(today.year, month, day) }.getOrNull() ?: return null
        if (date.isBefore(today.minusMonths(6))) {
            date = runCatching { LocalDate.of(today.year + 1, month, day) }.getOrNull() ?: date
        }
        return date
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            "com.zhchmmx.idutmaterial.action.REMIND" -> {
                val type = intent.getStringExtra("type").orEmpty()
                val title = intent.getStringExtra("title").orEmpty()
                val detail = intent.getStringExtra("detail").orEmpty()
                val startText = intent.getStringExtra("startText").orEmpty()
                if (title.isNotBlank()) {
                    if (type == "exam") {
                        ReminderNotifications.notifyExam(
                            context.applicationContext, title, detail, startText
                        )
                    } else {
                        ReminderNotifications.notifyCourse(
                            context.applicationContext, title, detail, startText
                        )
                    }
                }
            }

            "com.zhchmmx.idutmaterial.action.RESCHEDULE_REMINDERS" -> {
                ReminderScheduler.scheduleFromStored(context.applicationContext)
            }
        }
    }
}

class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED ||
            intent?.action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            ReminderScheduler.onAppStart(context.applicationContext)
            MessagePollingScheduler.schedule(context.applicationContext)
        }
    }
}
